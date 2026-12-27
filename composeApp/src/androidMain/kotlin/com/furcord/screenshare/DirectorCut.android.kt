package com.furcord.screenshare

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furcord.download.DownloadManager
import com.furcord.platform.AppContext
import io.github.jaredmdobson.concentus.OpusDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Director Cut (Android): alınan yayının son 30 saniyesini (JPEG kareler + Opus paketleri) bellekte tutar;
 * tıklanınca MediaCodec (H.264 + AAC) + MediaMuxer ile mp4'e yazar. ffmpeg gerekmez.
 * Dosya "Furcord Medya" klasörüne (indirme sayfasında listelenir) kaydedilir ve MediaStore/Movies'e de kopyalanır.
 */
internal object DirectorCut {
    private const val WINDOW_MS = 30_000L
    private const val MAX_BYTES = 60L shl 20
    private const val MAX_GAP_MS = 500L
    private const val FRAME = 960
    private const val TIMEOUT_US = 10_000L

    class VFrame(val tsMs: Long, val jpeg: ByteArray)
    class AFrame(val tsMs: Long, val seq: Int, val opus: ByteArray)
    private class Sample(val data: ByteArray, val ptsUs: Long, val flags: Int)

    sealed interface ClipState {
        data object Idle : ClipState
        data object Saving : ClipState
        data class Saved(val name: String) : ClipState
        data class Failed(val msg: String) : ClipState
    }

    private val lock = Any()
    private val video = ArrayDeque<VFrame>()
    private val audio = ArrayDeque<AFrame>()
    private var bytes = 0L

    private val _state = MutableStateFlow<ClipState>(ClipState.Idle)
    val state: StateFlow<ClipState> = _state
    @Volatile private var busy = false
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private fun nowMs() = System.nanoTime() / 1_000_000

    fun addVideo(jpeg: ByteArray) {
        val now = nowMs()
        synchronized(lock) {
            video.addLast(VFrame(now, jpeg)); bytes += jpeg.size
            prune(now)
            while (bytes > MAX_BYTES && video.size > 1) bytes -= video.removeFirst().jpeg.size
        }
    }

    fun addAudio(opus: ByteArray, seq: Int) {
        val now = nowMs()
        synchronized(lock) { audio.addLast(AFrame(now, seq, opus)); prune(now) }
    }

    private fun prune(now: Long) {
        val min = now - WINDOW_MS
        while (video.isNotEmpty() && video.first().tsMs < min) bytes -= video.removeFirst().jpeg.size
        while (audio.isNotEmpty() && audio.first().tsMs < min) audio.removeFirst()
    }

    fun clear() = synchronized(lock) { video.clear(); audio.clear(); bytes = 0 }

    private fun snapshot(): Pair<List<VFrame>, List<AFrame>>? = synchronized(lock) {
        prune(nowMs())
        if (video.size < 5 || nowMs() - video.last().tsMs > 4_000) return null
        video.toList() to audio.toList()
    }

    private fun toast(msg: String) {
        Handler(Looper.getMainLooper()).post { runCatching { Toast.makeText(AppContext.app, msg, Toast.LENGTH_SHORT).show() } }
    }

    fun saveClip() {
        if (busy) return
        val snap = snapshot()
        if (snap == null) { toast("Kaydedilecek yayın görüntüsü yok"); return }
        busy = true
        _state.value = ClipState.Saving
        scope.launch {
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss").format(java.util.Date())
            val name = "Director Cut - $stamp.mp4"
            val key = DownloadManager.beginClip(name)
            try {
                val out = render(snap.first, snap.second, name) { s -> DownloadManager.updateClip(key, s) }
                runCatching { copyToMediaStore(out) }
                DownloadManager.finishClip(key, out.name, null)
                _state.value = ClipState.Saved(out.name)
                toast("Director Cut kaydedildi: ${out.name}")
            } catch (e: Throwable) {
                val m = e.message ?: "Kayıt başarısız"
                DownloadManager.finishClip(key, null, m)
                _state.value = ClipState.Failed(m)
                toast("Director Cut başarısız: $m")
            } finally {
                busy = false
            }
        }
    }

    /** Galeride de görünsün (API 29+: Movies/Furcord). Eski sürümlerde atlanır; dosya zaten medya klasöründe. */
    private fun copyToMediaStore(file: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val resolver = AppContext.app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Furcord")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return
        try {
            resolver.openOutputStream(uri)?.use { os -> file.inputStream().use { it.copyTo(os) } }
            values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
        }
    }

    // ── mp4 üretimi ──────────────────────────────────────────────────────────

    private fun render(v: List<VFrame>, a: List<AFrame>, name: String, status: (String) -> Unit): File {
        status("Hazırlanıyor…")
        val target = DownloadManager.newClipFile(name)
        val part = File(target.parentFile, target.name + ".part")

        // Çıktı boyutu: son karenin boyutu, 1280x720 (veya dikeyde 720x1280) kutusuna sığdır, 16'nın katına yuvarla
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(v.last().jpeg, 0, v.last().jpeg.size, bounds)
        val srcW = bounds.outWidth.coerceAtLeast(2); val srcH = bounds.outHeight.coerceAtLeast(2)
        val boxW = if (srcW >= srcH) 1280 else 720; val boxH = if (srcW >= srcH) 720 else 1280
        val r = minOf(boxW.toDouble() / srcW, boxH.toDouble() / srcH, 1.0)
        val w = (((srcW * r).toInt()) / 16 * 16).coerceAtLeast(16)
        val h = (((srcH * r).toInt()) / 16 * 16).coerceAtLeast(16)

        // ── Ses: PCM (48 kHz stereo) ────────────────────────────────────────
        val t0 = v.first().tsMs
        val aud = a.filter { it.tsMs >= t0 }
        val pcmBytes: ByteArray? = if (aud.size >= 5) decodeAudio(aud, t0) else null

        // ── Video kodlayıcı ─────────────────────────────────────────────────
        val vFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, (w * h * 30 / 7).coerceIn(1_000_000, 8_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val vEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var aEnc: MediaCodec? = null
        val vSamples = ArrayList<Sample>()
        val aSamples = ArrayList<Sample>()
        var vOutFmt: MediaFormat? = null
        var aOutFmt: MediaFormat? = null
        val info = MediaCodec.BufferInfo()
        var vEos = false
        var aEos = false

        fun drain(enc: MediaCodec, isVideo: Boolean, waitEos: Boolean) {
            while (true) {
                val idx = enc.dequeueOutputBuffer(info, if (waitEos) TIMEOUT_US else 0)
                when {
                    idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!waitEos) return
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> if (isVideo) vOutFmt = enc.outputFormat else aOutFmt = enc.outputFormat
                    idx >= 0 -> {
                        val buf = enc.getOutputBuffer(idx)
                        if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            val data = ByteArray(info.size)
                            buf.position(info.offset); buf.limit(info.offset + info.size); buf.get(data)
                            (if (isVideo) vSamples else aSamples).add(Sample(data, info.presentationTimeUs, info.flags))
                        }
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        enc.releaseOutputBuffer(idx, false)
                        if (eos) { if (isVideo) vEos = true else aEos = true; return }
                    }
                }
            }
        }

        try {
            vEnc.configure(vFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            vEnc.start()

            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val px = IntArray(w * h)
            val yArr = ByteArray(w * h)
            val uArr = ByteArray(w * h / 4)
            val vArr = ByteArray(w * h / 4)

            status("Kodlanıyor…")
            var ptsUs = 0L
            for ((i, f) in v.withIndex()) {
                val bmp = BitmapFactory.decodeByteArray(f.jpeg, 0, f.jpeg.size) ?: continue
                canvas.drawColor(AColor.BLACK)
                val s = minOf(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
                val dw = (bmp.width * s).toInt(); val dh = (bmp.height * s).toInt()
                val dl = (w - dw) / 2; val dt = (h - dh) / 2
                canvas.drawBitmap(bmp, null, Rect(dl, dt, dl + dw, dt + dh), null)
                bmp.recycle()
                out.getPixels(px, 0, w, 0, 0, w, h)
                argbToYuv420(px, w, h, yArr, uArr, vArr)

                var inIdx = vEnc.dequeueInputBuffer(TIMEOUT_US)
                while (inIdx < 0) { drain(vEnc, true, false); inIdx = vEnc.dequeueInputBuffer(TIMEOUT_US) }
                val img = vEnc.getInputImage(inIdx) ?: throw IllegalStateException("Kodlayıcı girişi alınamadı")
                fillImage(img, w, h, yArr, uArr, vArr)
                vEnc.queueInputBuffer(inIdx, 0, w * h * 3 / 2, ptsUs, 0)
                drain(vEnc, true, false)

                if (i + 1 < v.size) ptsUs += minOf(v[i + 1].tsMs - f.tsMs, MAX_GAP_MS).coerceAtLeast(1L) * 1000L
                if (i % 60 == 0) status("Kodlanıyor… %${i * 100 / v.size}")
            }
            // Video sonu
            var eosIdx = vEnc.dequeueInputBuffer(TIMEOUT_US)
            while (eosIdx < 0) { drain(vEnc, true, false); eosIdx = vEnc.dequeueInputBuffer(TIMEOUT_US) }
            vEnc.queueInputBuffer(eosIdx, 0, 0, ptsUs + 33_000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            var guard = 0
            while (!vEos && guard++ < 500) drain(vEnc, true, true)

            // ── Ses kodlayıcı (AAC) ─────────────────────────────────────────
            if (pcmBytes != null) {
                status("Ses kodlanıyor…")
                val aFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 48_000, 2).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
                }
                val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                aEnc = enc
                enc.configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                enc.start()
                var off = 0
                while (off < pcmBytes.size) {
                    var idx = enc.dequeueInputBuffer(TIMEOUT_US)
                    while (idx < 0) { drain(enc, false, false); idx = enc.dequeueInputBuffer(TIMEOUT_US) }
                    val ib = enc.getInputBuffer(idx)!!
                    ib.clear()
                    val n = minOf(ib.remaining(), pcmBytes.size - off, 8192)
                    ib.put(pcmBytes, off, n)
                    val pts = (off / 4L) * 1_000_000L / 48_000L
                    enc.queueInputBuffer(idx, 0, n, pts, 0)
                    off += n
                    drain(enc, false, false)
                }
                var ei = enc.dequeueInputBuffer(TIMEOUT_US)
                while (ei < 0) { drain(enc, false, false); ei = enc.dequeueInputBuffer(TIMEOUT_US) }
                enc.queueInputBuffer(ei, 0, 0, (pcmBytes.size / 4L) * 1_000_000L / 48_000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                guard = 0
                while (!aEos && guard++ < 500) drain(enc, false, true)
            }

            // ── Muxer ───────────────────────────────────────────────────────
            status("Yazılıyor…")
            val vf = vOutFmt ?: throw IllegalStateException("Video kodlanamadı")
            if (vSamples.isEmpty()) throw IllegalStateException("Video kodlanamadı")
            part.delete()
            val muxer = MediaMuxer(part.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val vTrack = muxer.addTrack(vf)
                val af = aOutFmt
                val aTrack = if (af != null && aSamples.isNotEmpty()) muxer.addTrack(af) else -1
                muxer.start()
                val bi = MediaCodec.BufferInfo()
                var vi = 0; var ai = 0
                while (vi < vSamples.size || (aTrack >= 0 && ai < aSamples.size)) {
                    val takeVideo = vi < vSamples.size && (aTrack < 0 || ai >= aSamples.size || vSamples[vi].ptsUs <= aSamples[ai].ptsUs)
                    val s = if (takeVideo) vSamples[vi++] else aSamples[ai++]
                    bi.set(0, s.data.size, s.ptsUs, s.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                    muxer.writeSampleData(if (takeVideo) vTrack else aTrack, java.nio.ByteBuffer.wrap(s.data), bi)
                }
                muxer.stop()
            } finally {
                runCatching { muxer.release() }
            }
            if (!part.renameTo(target)) { part.copyTo(target, overwrite = true); part.delete() }
            return target
        } catch (e: Throwable) {
            part.delete()
            throw e
        } finally {
            runCatching { vEnc.stop() }; runCatching { vEnc.release() }
            aEnc?.let { runCatching { it.stop() }; runCatching { it.release() } }
            if (part.exists()) part.delete()
        }
    }

    /** Opus paketlerini 48 kHz stereo PCM16 (little-endian) bayt dizisine çözer; boşluklar PLC/sessizlikle dolar. */
    private fun decodeAudio(aud: List<AFrame>, t0: Long): ByteArray {
        val dec = OpusDecoder(48_000, 2)
        val pcm = ShortArray(FRAME * 2)
        val buf = ByteArray(FRAME * 4)
        val zero = ByteArray(FRAME * 4)
        val os = ByteArrayOutputStream(aud.size * FRAME * 4)
        fun writeLe() {
            for (i in 0 until FRAME * 2) {
                val s = pcm[i].toInt()
                buf[i * 2] = s.toByte(); buf[i * 2 + 1] = (s shr 8).toByte()
            }
            os.write(buf)
        }
        val leadFrames = ((aud.first().tsMs - t0) / 20).coerceIn(0, 1500).toInt()
        repeat(leadFrames) { os.write(zero) }
        var prev = aud.first().seq - 1
        for (p in aud) {
            val diff = p.seq - prev
            if (diff <= 0) continue
            if (diff > 1) {
                val miss = minOf(diff - 1, 50)
                for (k in 0 until miss) {
                    val got = if (diff - 1 <= 3) runCatching { dec.decode(null, 0, 0, pcm, 0, FRAME, false) }.getOrDefault(0) else 0
                    if (got > 0) writeLe() else os.write(zero)
                }
            }
            prev = p.seq
            val n = runCatching { dec.decode(p.opus, 0, p.opus.size, pcm, 0, FRAME, false) }.getOrDefault(0)
            if (n > 0) writeLe() else os.write(zero)
        }
        return os.toByteArray()
    }

    /** ARGB → planar I420 (BT.601, limited range). */
    private fun argbToYuv420(px: IntArray, w: Int, h: Int, y: ByteArray, u: ByteArray, v: ByteArray) {
        var yi = 0
        for (j in 0 until h) {
            val row = j * w
            for (i in 0 until w) {
                val c = px[row + i]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                y[yi++] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(16, 235).toByte()
            }
        }
        var ci = 0
        var j = 0
        while (j < h) {
            var i = 0
            while (i < w) {
                var rs = 0; var gs = 0; var bs = 0
                for (dj in 0..1) for (di in 0..1) {
                    val c = px[(j + dj) * w + i + di]
                    rs += (c shr 16) and 0xFF; gs += (c shr 8) and 0xFF; bs += c and 0xFF
                }
                val r = rs shr 2; val g = gs shr 2; val b = bs shr 2
                u[ci] = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(16, 240).toByte()
                v[ci] = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(16, 240).toByte()
                ci++
                i += 2
            }
            j += 2
        }
    }

    /** I420 dizilerini kodlayıcının giriş görüntüsüne (satır/piksel adımına uyarak) yazar. */
    private fun fillImage(img: android.media.Image, w: Int, h: Int, y: ByteArray, u: ByteArray, v: ByteArray) {
        val planes = img.planes
        copyPlane(planes[0], w, h, y, w)
        copyPlane(planes[1], w / 2, h / 2, u, w / 2)
        copyPlane(planes[2], w / 2, h / 2, v, w / 2)
    }

    private fun copyPlane(p: android.media.Image.Plane, pw: Int, ph: Int, src: ByteArray, srcStride: Int) {
        val buf = p.buffer
        val rs = p.rowStride
        val ps = p.pixelStride
        for (row in 0 until ph) {
            val base = row * rs
            if (ps == 1) {
                buf.position(base)
                buf.put(src, row * srcStride, pw)
            } else {
                for (col in 0 until pw) buf.put(base + col * ps, src[row * srcStride + col])
            }
        }
    }
}

/** Oynatıcıda "Director Cut" düğmesi: son 30 saniyeyi kaydeder. */
@Composable
internal fun DirectorCutButton(size: Dp = 40.dp, tint: Color = Color(0xFFD4D6DA)) {
    val st by DirectorCut.state.collectAsState()
    val saving = st is DirectorCut.ClipState.Saving
    IconButton(
        onClick  = { AndroidScreenEngine.saveDirectorCut() },
        enabled  = !saving,
        modifier = Modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (saving) {
                CircularProgressIndicator(modifier = Modifier.size(size * 0.5f), strokeWidth = 2.dp, color = Color(0xFF5865F2))
            } else {
                Icon(Icons.Default.Movie, "Director Cut - son 30 sn", tint = tint, modifier = Modifier.size(size * 0.55f))
                Text(
                    "30", color = Color.White, fontSize = 8.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).offset(x = 5.dp, y = 4.dp)
                        .background(Color(0xFF5865F2), RoundedCornerShape(4.dp)).padding(horizontal = 2.dp),
                )
            }
        }
    }
}
