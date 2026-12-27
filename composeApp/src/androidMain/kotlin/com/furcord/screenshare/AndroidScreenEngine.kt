package com.furcord.screenshare

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import com.furcord.platform.ActivityBridge
import com.furcord.platform.AppContext
import com.furcord.voice.VoiceEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Android ekran paylaşımı motoru — masaüstü [ScreenEngine] ile AYNI tel biçimi (VoiceEngine UDP soketi):
 *
 * Ekran paketi başlığı (12 byte): [0-3] magic 0x53435200 · [4-7] frameSeq · [8] fragIdx · [9] totalFrags (0 = duyuru) · [10-11] rezerve.
 * Yük: bir JPEG karenin ≤1400 B'lık parçaları. Yayıncı yalnızca "watch" isteği gönderen izleyicilere kare yollar.
 *
 *  • Alım: parçaları birleştir → JPEG → BitmapFactory → ImageBitmap (+ DirectorCut ara belleği, + [StreamAudio]).
 *  • Yayın: MediaProjection (ön plan servisi [ScreenCaptureService]) → ImageReader/VirtualDisplay → JPEG → VoiceEngine.sendScreenPackets.
 *    Ses: AudioPlaybackCapture → Opus (bkz. [StreamAudio]).
 */
internal object AndroidScreenEngine {
    private const val HEADER_SIZE        = 12
    private const val MAX_PENDING_FRAMES = 16
    private const val VIEWER_TTL_MS      = 6_000L
    private const val MAX_FRAME_BYTES    = 300_000
    /** Mobil veri/ısınma için tavan: masaüstü profilleri 60 fps/28 Mbps'e çıkıyor. */
    private const val MAX_FPS            = 30
    private const val MAX_KBPS           = 8_000

    // ── Herkese açık durum ────────────────────────────────────────────────────
    private val _quality = MutableStateFlow(StreamQuality.MEDIUM)
    val quality: StateFlow<StreamQuality> = _quality
    fun setQuality(q: StreamQuality) { _quality.value = q }

    private val _sourceTitle = MutableStateFlow("")
    val sourceTitle: StateFlow<String> = _sourceTitle

    private val _localFrame = MutableStateFlow<ImageBitmap?>(null)
    val localFrame: StateFlow<ImageBitmap?> = _localFrame

    private val _receiverFrame = MutableStateFlow<ImageBitmap?>(null)
    val receiverFrame: StateFlow<ImageBitmap?> = _receiverFrame

    private val _broadcastingUidHash = MutableStateFlow(0)
    val broadcastingUidHash: StateFlow<Int> = _broadcastingUidHash

    @Volatile var isActive    = false; private set
    /** İzin penceresi / servis başlangıcı beklenirken true — arayüz yayını bitmiş sanmasın. */
    @Volatile var starting    = false; private set
    @Volatile var isReceiving = false; private set

    private val _paused = MutableStateFlow(false)
    /** İzleyici: yayın duraklatıldı (kare güncellenmez, ses çalmaz; Director Cut kaydı sürer). */
    val paused: StateFlow<Boolean> = _paused
    fun setPaused(p: Boolean) { _paused.value = p; StreamAudio.paused = p }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val seqCounter = AtomicInteger(0)
    private var watchJob: Job? = null
    @Volatile private var lastFrameMs = 0L

    // ── İzleyici durumu (yayıncı tarafı) ─────────────────────────────────────
    private val viewers = ConcurrentHashMap<Int, Long>()
    private val viewerHeights = ConcurrentHashMap<Int, Int>()

    internal fun activeViewers(): Set<Int> {
        val now = System.currentTimeMillis()
        return viewers.filterValues { now - it < VIEWER_TTL_MS }.keys
    }

    private val _viewerMaxHeight = MutableStateFlow(0)
    /** İzleyici tarafı: bu izleyicinin seçtiği çözünürlük sınırı (0 = otomatik). */
    val viewerMaxHeight: StateFlow<Int> = _viewerMaxHeight
    fun setViewerMaxHeight(h: Int) {
        _viewerMaxHeight.value = h
        scope.launch { VoiceEngine.sendViewQuality(_broadcastingUidHash.value, h) }
    }

    // ── Alım ─────────────────────────────────────────────────────────────────
    @Suppress("DEPRECATION")
    private val decodeChannel = Channel<ByteArray>(Channel.CONFLATED)
    private val fragments   = ConcurrentHashMap<Int, Array<ByteArray?>>()
    private val pendingSeqs = ArrayDeque<Int>()
    @Volatile private var lastCompletedSeq = -1

    @Volatile private var viewW = 0
    @Volatile private var viewH = 0
    fun setViewSize(w: Int, h: Int) { viewW = w; viewH = h }

    private fun decodeFrame(jpeg: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val tw = viewW; val th = viewH
        var sample = 1
        if (tw > 0 && th > 0) {
            val f = minOf(bounds.outWidth / tw, bounds.outHeight / th)
            while (sample * 2 <= f) sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts)
    }

    init {
        scope.launch {
            for (jpeg in decodeChannel) {
                if (_paused.value) continue
                runCatching { decodeFrame(jpeg)?.asImageBitmap() }.getOrNull()?.let { _receiverFrame.value = it }
            }
        }
        // Yayın zaman aşımı: 5 sn paket/duyuru gelmezse yayın bitti say
        scope.launch {
            while (true) {
                delay(1_000)
                val last = lastFrameMs
                if (last > 0 && System.currentTimeMillis() - last > 5_000) {
                    _broadcastingUidHash.value = 0
                    lastFrameMs = 0
                }
            }
        }
    }

    // ══ Yayıncı ══════════════════════════════════════════════════════════════

    private var projection: MediaProjection? = null
    private var captureThread: HandlerThread? = null
    private var handler: Handler? = null
    private var reader: ImageReader? = null
    private var vdisplay: VirtualDisplay? = null
    private var curW = 0
    private var curH = 0
    private var padded: Bitmap? = null
    private var lastFrame: Bitmap? = null
    private var lastEncodeMs = 0L
    private var lastAnnounceMs = 0L
    private var lastFrameT = 0L
    private var lastPreviewT = 0L
    private val jpegQs = HashMap<Int, Float>()

    /** Ekran yakalamayı başlatır: önce MediaProjection izni, sonra ön plan servisi. Kaynak her zaman "Tüm ekran". */
    fun start(q: StreamQuality) {
        if (isActive || starting) return
        _quality.value = q
        _sourceTitle.value = "Tüm ekran"
        starting = true
        scope.launch {
            val ok = try { requestProjectionAndStartService() } catch (_: Throwable) { false }
            if (!ok) abortStart()
        }
    }

    private fun abortStart() {
        if (isActive) return
        starting = false
        _sourceTitle.value = ""
    }

    private suspend fun requestProjectionAndStartService(): Boolean {
        val app = AppContext.app
        // Sistem sesi yakalama için mikrofon (RECORD_AUDIO) izni gerekir; reddedilirse yayın sessiz sürer.
        if (StreamAudioPrefs.shareSystemAudio.value && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(app, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) ActivityBridge.requestPermission(android.Manifest.permission.RECORD_AUDIO)

        val mpm = app.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val res = ActivityBridge.startActivityForResult(mpm.createScreenCaptureIntent()) ?: return false
        val data = res.data
        if (res.resultCode != Activity.RESULT_OK || data == null) return false
        val i = Intent(app, ScreenCaptureService::class.java)
            .setAction(ScreenCaptureService.ACTION_START)
            .putExtra(ScreenCaptureService.EXTRA_CODE, res.resultCode)
            .putExtra(ScreenCaptureService.EXTRA_DATA, data)
        ContextCompat.startForegroundService(app, i)
        return true
    }

    /** [ScreenCaptureService] ön plana geçince çağırır. Başarısızsa false. */
    fun onProjectionReady(mp: MediaProjection): Boolean {
        return try {
            projection = mp
            viewers.clear(); viewerHeights.clear(); jpegQs.clear()
            VoiceEngine.onScreenFrame = ::onPacketReceived
            VoiceEngine.onWatchRequest = { hash -> viewers[hash] = System.currentTimeMillis() }
            VoiceEngine.onQualityRequest = { hash, h -> viewerHeights[hash] = h }

            val ht = HandlerThread("furcord-screen-capture").also { it.start() }
            captureThread = ht
            val hd = Handler(ht.looper)
            handler = hd
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stop() }              // sistem çipinden / bildirimden durduruldu
            }, hd)

            isActive = true
            starting = false
            hd.post { reconfigure(force = true); tick() }
            if (StreamAudioPrefs.shareSystemAudio.value) StreamAudio.startCapture(mp) { activeViewers() }
            true
        } catch (_: Throwable) {
            stop(); false
        }
    }

    fun onProjectionFailed() { abortStart(); stop() }

    /** Hedef çözünürlük: ekranı kalite kutusuna (yönüne göre) sığdırır, 16'nın katı. */
    private fun targetSize(q: StreamQuality): IntArray {
        val dm = DisplayMetrics()
        val dmgr = AppContext.app.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        @Suppress("DEPRECATION")
        dmgr.getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(dm)
        val sw = dm.widthPixels.coerceAtLeast(2); val sh = dm.heightPixels.coerceAtLeast(2)
        val long = maxOf(q.maxWidth, q.maxHeight); val short = minOf(q.maxWidth, q.maxHeight)
        val boxW = if (sw >= sh) long else short
        val boxH = if (sw >= sh) short else long
        val r = minOf(boxW.toDouble() / sw, boxH.toDouble() / sh, 1.0)
        val w = ((sw * r).toInt() / 16 * 16).coerceAtLeast(16)
        val h = ((sh * r).toInt() / 16 * 16).coerceAtLeast(16)
        return intArrayOf(w, h, dm.densityDpi)
    }

    /** Boyut/yön/kalite değiştiyse VirtualDisplay + ImageReader'ı yeniden boyutlandırır (yakalama thread'i). */
    private fun reconfigure(force: Boolean = false) {
        val mp = projection ?: return
        val hd = handler ?: return
        val (w, h, dpi) = targetSize(_quality.value).let { Triple(it[0], it[1], it[2]) }
        if (!force && w == curW && h == curH) return
        val old = reader
        val nr = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        nr.setOnImageAvailableListener({ r -> onImage(r) }, hd)
        val vd = vdisplay
        if (vd == null) {
            vdisplay = mp.createVirtualDisplay(
                "furcord-screen", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                nr.surface, null, hd,
            )
        } else {
            vd.resize(w, h, dpi)
            vd.surface = nr.surface
        }
        reader = nr
        old?.close()
        curW = w; curH = h
        padded = null
    }

    /** Her 500 ms: boyut denetimi, duyuru, durağan ekranda kareyi yeniden gönderme. */
    private fun tick() {
        val hd = handler ?: return
        if (!isActive) return
        runCatching { reconfigure() }
        val now = SystemClock.elapsedRealtime()
        if (now - lastAnnounceMs >= 1_000) {
            lastAnnounceMs = now
            VoiceEngine.sendScreenAnnounce(seqCounter.get())
        }
        // Ekran durağansa ImageReader yeni kare üretmez; izleyen varsa sonuncuyu tazele (geç katılan da görsün)
        val lf = lastFrame
        if (lf != null && now - lastEncodeMs >= 1_000 && activeViewers().isNotEmpty()) {
            runCatching { encodeAndSend(lf) }
        }
        hd.postDelayed({ tick() }, 500)
    }

    private fun onImage(r: ImageReader) {
        var img: Image? = null
        try {
            img = r.acquireLatestImage() ?: return
            val q = _quality.value
            val interval = 1000L / minOf(q.fps, MAX_FPS)
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameT < interval) return
            lastFrameT = now

            val plane = img.planes[0]
            val pixelStride = plane.pixelStride
            val pw = plane.rowStride / pixelStride
            var bmp = padded
            if (bmp == null || bmp.width != pw || bmp.height != img.height) {
                bmp = Bitmap.createBitmap(pw, img.height, Bitmap.Config.ARGB_8888)
                padded = bmp
            }
            val buf: ByteBuffer = plane.buffer
            buf.rewind()
            bmp!!.copyPixelsFromBuffer(buf)
            val frame = if (pw == img.width) bmp else Bitmap.createBitmap(bmp, 0, 0, img.width, img.height)
            lastFrame = frame

            // Yerel önizleme ~10 fps, küçültülmüş
            if (now - lastPreviewT >= 100) {
                lastPreviewT = now
                val pw2 = minOf(frame.width, 640)
                val ph2 = (frame.height.toLong() * pw2 / frame.width).toInt().coerceAtLeast(1)
                runCatching { _localFrame.value = Bitmap.createScaledBitmap(frame, pw2, ph2, true).asImageBitmap() }
            }
            encodeAndSend(frame)
        } catch (_: Throwable) {
        } finally {
            img?.close()
        }
    }

    private fun encodeAndSend(frame: Bitmap) {
        val now = SystemClock.elapsedRealtime()
        val targets = activeViewers()
        if (targets.isEmpty()) return
        lastEncodeMs = now
        val q = _quality.value
        val fps = minOf(q.fps, MAX_FPS)
        val kbps = minOf(q.kbps, MAX_KBPS)
        val fullPixels = (q.maxWidth.toLong() * q.maxHeight).coerceAtLeast(1)
        for ((h, group) in targets.groupBy { viewerHeights[it] ?: 0 }) {
            val src = if (h in 1 until frame.height) {
                val w = ((frame.width.toLong() * h / frame.height).toInt() and 1.inv()).coerceAtLeast(2)
                Bitmap.createScaledBitmap(frame, w, h, true)
            } else frame
            val ratio = (src.width.toLong() * src.height / fullPixels.toFloat()).coerceIn(0.05f, 1f)
            val budget = (kbps * 1000L / 8 / fps * ratio).toInt().coerceIn(6_000, MAX_FRAME_BYTES)
            var jq = jpegQs[h] ?: 0.6f
            val bos = ByteArrayOutputStream(64_000)
            src.compress(Bitmap.CompressFormat.JPEG, (jq * 100).toInt(), bos)
            val jpeg = bos.toByteArray()
            if (src !== frame) src.recycle()
            jq = when {
                jpeg.size > budget * 1.15f -> (jq - 0.06f).coerceAtLeast(0.25f)
                jpeg.size < budget * 0.6f  -> (jq + 0.03f).coerceAtMost(0.9f)
                else -> jq
            }
            jpegQs[h] = jq
            if (jpeg.size <= MAX_FRAME_BYTES) VoiceEngine.sendScreenPackets(jpeg, seqCounter.incrementAndGet(), group.toSet())
        }
    }

    /** Yayını durdurur ve kaynakları serbest bırakır (servis dahil). */
    fun stop() {
        val wasActive = isActive
        isActive = false
        starting = false
        StreamAudio.stopCapture()
        val hd = handler; val ht = captureThread; val mp = projection; val vd = vdisplay; val rd = reader
        handler = null; captureThread = null; projection = null; vdisplay = null; reader = null
        hd?.removeCallbacksAndMessages(null)
        runCatching { vd?.release() }
        runCatching { rd?.close() }
        runCatching { mp?.stop() }
        runCatching { ht?.quitSafely() }
        padded = null; lastFrame = null; curW = 0; curH = 0
        _localFrame.value = null
        _sourceTitle.value = ""
        viewers.clear(); viewerHeights.clear()
        VoiceEngine.onWatchRequest = null; VoiceEngine.onQualityRequest = null
        if (!isReceiving) VoiceEngine.onScreenFrame = null
        if (wasActive || ScreenCaptureService.running) {
            runCatching { AppContext.app.stopService(Intent(AppContext.app, ScreenCaptureService::class.java)) }
        }
    }

    // ══ İzleyici ═════════════════════════════════════════════════════════════

    fun startReceiver() {
        VoiceEngine.onScreenFrame = ::onPacketReceived
        if (!isReceiving) {
            isReceiving = true
            setPaused(false)
            StreamAudio.startPlayback()
        }
        if (watchJob?.isActive != true) {
            watchJob = scope.launch {
                while (currentCoroutineContext().isActive && isReceiving) {
                    val hash = _broadcastingUidHash.value
                    if (hash != 0) {
                        VoiceEngine.sendWatchRequest(hash)
                        VoiceEngine.sendViewQuality(hash, _viewerMaxHeight.value)
                    }
                    delay(if (hash != 0) 1_500 else 400)
                }
            }
        }
        val hash = _broadcastingUidHash.value
        if (hash != 0) {
            scope.launch {
                VoiceEngine.sendWatchRequest(hash)
                VoiceEngine.sendViewQuality(hash, _viewerMaxHeight.value)
            }
        }
    }

    fun watchUser(uidHash: Int) {
        if (uidHash != 0 && uidHash != _broadcastingUidHash.value) {
            fragments.clear(); synchronized(pendingSeqs) { pendingSeqs.clear() }
            lastCompletedSeq = -1
            DirectorCut.clear()
            _broadcastingUidHash.value = uidHash
        }
        if (uidHash != 0) lastFrameMs = System.currentTimeMillis() + 4_000L
        startReceiver()
    }

    fun hintBroadcaster(uidHash: Int) {
        if (uidHash != 0) {
            if (_broadcastingUidHash.value == 0) _broadcastingUidHash.value = uidHash
            if (lastFrameMs == 0L) lastFrameMs = System.currentTimeMillis()
        }
    }

    fun saveDirectorCut() = DirectorCut.saveClip()

    fun stopReceiver() {
        isReceiving = false
        setPaused(false)
        DirectorCut.clear()
        StreamAudio.stopPlayback()
        watchJob?.cancel(); watchJob = null
        _receiverFrame.value = null
    }

    fun stopReceiverFull() {
        DirectorCut.clear()
        isReceiving = false
        setPaused(false)
        StreamAudio.stopPlayback()
        watchJob?.cancel(); watchJob = null
        _receiverFrame.value = null
        _broadcastingUidHash.value = 0
        lastFrameMs = 0
        fragments.clear(); synchronized(pendingSeqs) { pendingSeqs.clear() }
        lastCompletedSeq = -1
        if (!isActive) VoiceEngine.onScreenFrame = null
    }

    fun onPacketReceived(raw: ByteArray, senderUidHash: Int = 0) {
        lastFrameMs = System.currentTimeMillis()
        if (senderUidHash != 0 && senderUidHash != _broadcastingUidHash.value) {
            fragments.clear(); synchronized(pendingSeqs) { pendingSeqs.clear() }
            lastCompletedSeq = -1
            DirectorCut.clear()
            _broadcastingUidHash.value = senderUidHash
        }
        if (!isReceiving) return
        if (raw.size < HEADER_SIZE) return

        val seq        = ByteBuffer.wrap(raw).getInt(4)
        val fragIdx    = raw[8].toInt() and 0xFF
        val totalFrags = raw[9].toInt() and 0xFF
        if (totalFrags == 0) return
        if (seq <= lastCompletedSeq) return
        if (fragIdx >= totalFrags) return

        val payload = raw.copyOfRange(HEADER_SIZE, raw.size)
        if (totalFrags == 1) { complete(seq, payload); return }

        val frags = fragments.getOrPut(seq) { arrayOfNulls(totalFrags) }
        if (frags.size != totalFrags) return
        frags[fragIdx] = payload

        if (frags.none { it == null }) {
            fragments.remove(seq)
            synchronized(pendingSeqs) { pendingSeqs.remove(seq) }
            val bos = ByteArrayOutputStream(frags.sumOf { it!!.size })
            frags.forEach { bos.write(it!!) }
            complete(seq, bos.toByteArray())
        } else {
            synchronized(pendingSeqs) {
                if (seq !in pendingSeqs) {
                    while (pendingSeqs.size >= MAX_PENDING_FRAMES) fragments.remove(pendingSeqs.removeFirst())
                    pendingSeqs.addLast(seq)
                }
            }
        }
    }

    private fun complete(seq: Int, jpeg: ByteArray) {
        lastCompletedSeq = seq
        synchronized(pendingSeqs) {
            val it = pendingSeqs.iterator()
            while (it.hasNext()) { val s = it.next(); if (s < seq) { fragments.remove(s); it.remove() } }
        }
        DirectorCut.addVideo(jpeg)
        decodeChannel.trySend(jpeg)
    }
}
