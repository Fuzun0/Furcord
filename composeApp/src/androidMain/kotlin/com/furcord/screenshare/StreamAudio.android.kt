package com.furcord.screenshare

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Process
import com.furcord.voice.VoiceEngine
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Android yayın sesi — masaüstü StreamAudio ile aynı tel biçimi (Opus, 48 kHz stereo, 20 ms, VoiceEngine.sendStreamAudio).
 *  • Yayıncı: AudioPlaybackCapture (API 29+, MediaProjection) → Opus → yalnızca izleyenlere. Furcord'un kendi sesi hariç.
 *  • İzleyici: Opus çöz → AudioTrack (USAGE_MEDIA); seviye [StreamAudioPrefs.volume].
 */
internal object StreamAudio {
    private const val RATE = 48_000
    private const val FRAME = 960            // 20 ms
    private const val BITRATE = 96_000

    // ── Yayıncı ───────────────────────────────────────────────────────────────
    @Volatile private var capturing = false
    private var captureThread: Thread? = null
    private var record: AudioRecord? = null

    /** API 29 altında veya izin yoksa sessizce false döner (yayın sessiz devam eder). */
    @SuppressLint("MissingPermission")
    fun startCapture(mp: MediaProjection, activeViewers: () -> Set<Int>): Boolean {
        stopCapture()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val enc = runCatching {
            OpusEncoder(RATE, 2, OpusApplication.OPUS_APPLICATION_AUDIO).apply {
                setBitrate(BITRATE); setUseVBR(true); setComplexity(5)
            }
        }.getOrNull() ?: return false
        val rec = runCatching {
            val cfg = AudioPlaybackCaptureConfiguration.Builder(mp)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .excludeUid(Process.myUid())      // sesli sohbet / kendi sesimiz karışmasın
                .build()
            val fmt = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()
            AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(cfg)
                .setAudioFormat(fmt)
                .setBufferSizeInBytes(FRAME * 4 * 8)
                .build()
        }.getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) { runCatching { rec.release() }; return false }

        record = rec
        capturing = true
        captureThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val pcm = ShortArray(FRAME * 2)
            val out = ByteArray(4000)
            var seq = 0
            try {
                rec.startRecording()
                while (capturing) {
                    var got = 0
                    while (capturing && got < pcm.size) {
                        val n = rec.read(pcm, got, pcm.size - got, AudioRecord.READ_BLOCKING)
                        if (n <= 0) { Thread.sleep(5); continue }
                        got += n
                    }
                    if (got < pcm.size) break
                    val targets = activeViewers()
                    if (targets.isEmpty()) continue            // izleyen yoksa kodlama/gönderme yok
                    runCatching {
                        val n = enc.encode(pcm, 0, FRAME, out, 0, out.size)
                        if (n > 0) VoiceEngine.sendStreamAudio(out, n, ++seq, targets)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { rec.stop() }
                runCatching { rec.release() }
            }
        }, "furcord-stream-capture").apply { isDaemon = true; start() }
        return true
    }

    fun stopCapture() {
        capturing = false
        val t = captureThread; captureThread = null
        if (t != null && t !== Thread.currentThread()) runCatching { t.join(500) }
        record = null
    }

    // ── İzleyici ──────────────────────────────────────────────────────────────
    private val queue = ArrayBlockingQueue<ShortArray>(40)
    @Volatile private var playing = false
    @Volatile var paused = false
    private var playThread: Thread? = null
    private var decoder: OpusDecoder? = null
    private var lastSeq = Int.MIN_VALUE

    fun startPlayback() {
        if (playing) return
        playing = true
        queue.clear(); lastSeq = Int.MIN_VALUE
        decoder = runCatching { OpusDecoder(RATE, 2) }.getOrNull()
        VoiceEngine.onStreamAudio = ::onPacket
        playThread = Thread({ runCatching { playLoop() }; playing = false }, "furcord-stream-audio").apply { isDaemon = true; start() }
    }

    fun stopPlayback() {
        playing = false
        VoiceEngine.onStreamAudio = null
        playThread?.let { if (it !== Thread.currentThread()) it.interrupt() }
        playThread = null
        queue.clear()
    }

    private fun onPacket(opus: ByteArray, seqNo: Int, senderHash: Int) {
        if (!playing) return
        val b = AndroidScreenEngine.broadcastingUidHash.value
        if (b == 0 || senderHash != b) return                 // yalnızca izlediğimiz yayıncı
        DirectorCut.addAudio(opus, seqNo)
        if (paused) return
        val dec = decoder ?: return
        if (lastSeq != Int.MIN_VALUE && seqNo - lastSeq <= 0 && seqNo - lastSeq > -200) return   // eski/yinelenen
        lastSeq = seqNo
        val pcm = ShortArray(FRAME * 2)
        val n = runCatching { dec.decode(opus, 0, opus.size, pcm, 0, FRAME, false) }.getOrDefault(0)
        if (n <= 0) return
        while (!queue.offer(pcm)) queue.poll()               // dolduysa en eskiyi at (gecikme birikmesin)
    }

    private fun playLoop() {
        val fmt = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()
        val minBuf = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(fmt)
            .setBufferSizeInBytes(maxOf(minBuf, FRAME * 4 * 10))      // ~200 ms
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        val buf = ShortArray(FRAME * 2)
        try {
            track.play()
            while (playing && queue.size < 3) Thread.sleep(10)        // önce birkaç kare biriksin
            while (playing) {
                val pcm = queue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                if (queue.size > 12) { while (queue.size > 4) queue.poll() }   // gecikme sınırı
                val vol = StreamAudioPrefs.volume.value
                for (i in pcm.indices) buf[i] = (pcm[i] * vol).toInt().coerceIn(-32768, 32767).toShort()
                track.write(buf, 0, buf.size)
            }
        } catch (_: InterruptedException) {
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}
