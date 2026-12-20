package com.furcord.screenshare

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furcord.download.DownloadManager
import com.furcord.ui.Notifier
import io.github.jaredmdobson.concentus.OpusDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Director Cut: izleyici tarafında, alınan yayının son 30 saniyesini (JPEG kareler + Opus paketleri)
 * bellekte tutar; tıklanınca mp4 olarak "Furcord Medya" klasörüne kaydeder.
 * Yeni kodlama/ağ yok: zaten alınmış baytlar referansla tutulur, bellek [MAX_BYTES] ile sınırlıdır.
 */
internal object DirectorCut {
    private const val WINDOW_MS = 30_000L
    private const val MAX_BYTES = 60L shl 20
    private const val MAX_GAP_MS = 500L
    private const val FRAME = 960

    class VFrame(val tsMs: Long, val jpeg: ByteArray)
    class AFrame(val tsMs: Long, val seq: Int, val opus: ByteArray)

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

    fun saveClip() {
        if (busy) return
        val snap = snapshot()
        if (snap == null) { Notifier.notify("Director Cut", "Kaydedilecek yayın görüntüsü yok"); return }
        busy = true
        _state.value = ClipState.Saving
        scope.launch {
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss").format(java.util.Date())
            val key = DownloadManager.beginClip("Director Cut - $stamp.mp4")
            try {
                val out = render(snap.first, snap.second, "Director Cut - $stamp.mp4") { s -> DownloadManager.updateClip(key, s) }
                DownloadManager.finishClip(key, out.name, null)
                _state.value = ClipState.Saved(out.name)
                Notifier.notify("Director Cut kaydedildi", out.name)
            } catch (e: Throwable) {
                val m = e.message ?: "Kayıt başarısız"
                DownloadManager.finishClip(key, null, m)
                _state.value = ClipState.Failed(m)
                Notifier.notify("Director Cut başarısız", m)
            } finally {
                busy = false
            }
        }
    }

    private suspend fun render(v: List<VFrame>, a: List<AFrame>, name: String, status: (String) -> Unit): File {
        status("ffmpeg hazırlanıyor…")
        DownloadManager.ensureFfmpeg { status(it) }?.let { throw IllegalStateException(it) }
        val ffmpeg = DownloadManager.ffmpegExe.absolutePath
        status("Kodlanıyor…")
        val tmp = java.nio.file.Files.createTempDirectory("furcord-clip").toFile()
        val target = DownloadManager.newClipFile(name)
        val part = File(target.parentFile, target.name + ".part")
        try {
            val sb = StringBuilder()
            v.forEachIndexed { i, f ->
                val n = "f%06d.jpg".format(i)
                File(tmp, n).writeBytes(f.jpeg)
                val dur = if (i + 1 < v.size) minOf(v[i + 1].tsMs - f.tsMs, MAX_GAP_MS) else 33L
                sb.append("file '").append(n).append("'\n")
                sb.append("duration ").append(String.format(Locale.ROOT, "%.4f", maxOf(dur, 1L) / 1000.0)).append('\n')
            }
            sb.append("file '").append("f%06d.jpg".format(v.size - 1)).append("'\n")
            File(tmp, "concat.txt").writeText(sb.toString())

            var w = 1280; var h = 720
            runCatching {
                javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(v.last().jpeg))?.let { w = it.width; h = it.height }
            }
            w = w and 1.inv(); h = h and 1.inv()
            if (w < 2) w = 2; if (h < 2) h = 2

            // Ses: videonun başlangıcından sonraki paketler; boşluklar sessizlik/PLC ile doldurulur
            val t0 = v.first().tsMs
            val aud = a.filter { it.tsMs >= t0 }
            val hasAudio = aud.size >= 5
            if (hasAudio) {
                val dec = OpusDecoder(48_000, 2)
                val pcm = ShortArray(FRAME * 2)
                val buf = ByteArray(FRAME * 4)
                val zero = ByteArray(FRAME * 4)
                FileOutputStream(File(tmp, "a.pcm")).buffered().use { os ->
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
                                if (got > 0) writeLe(os, pcm, buf) else os.write(zero)
                            }
                        }
                        prev = p.seq
                        val n = runCatching { dec.decode(p.opus, 0, p.opus.size, pcm, 0, FRAME, false) }.getOrDefault(0)
                        if (n > 0) writeLe(os, pcm, buf) else os.write(zero)
                    }
                }
            }

            val cmd = mutableListOf(ffmpeg, "-hide_banner", "-loglevel", "error", "-y",
                "-f", "concat", "-safe", "0", "-i", File(tmp, "concat.txt").absolutePath.replace('\\', '/'))
            if (hasAudio) cmd += listOf("-f", "s16le", "-ar", "48000", "-ac", "2", "-i", File(tmp, "a.pcm").absolutePath.replace('\\', '/'))
            cmd += listOf("-vf", "scale=$w:$h:force_original_aspect_ratio=decrease,pad=$w:$h:(ow-iw)/2:(oh-ih)/2,fps=30,format=yuv420p",
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-movflags", "+faststart")
            if (hasAudio) cmd += listOf("-c:a", "aac", "-b:a", "128k", "-shortest")
            cmd += listOf("-f", "mp4", part.absolutePath)

            val logFile = File(tmp, "ffmpeg.log")
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(logFile).start()
            if (!proc.waitFor(120, TimeUnit.SECONDS)) { proc.destroyForcibly(); throw IllegalStateException("Kodlama zaman aşımına uğradı") }
            val log = runCatching { logFile.readText() }.getOrDefault("")
            if (proc.exitValue() != 0 || !part.exists() || part.length() == 0L) {
                part.delete()
                throw IllegalStateException("ffmpeg hatası: ${log.lines().firstOrNull { it.isNotBlank() } ?: proc.exitValue()}")
            }
            if (!part.renameTo(target)) { part.copyTo(target, overwrite = true); part.delete() }
            return target
        } finally {
            tmp.deleteRecursively()
            if (part.exists()) part.delete()
        }
    }

    private fun writeLe(os: java.io.OutputStream, pcm: ShortArray, buf: ByteArray) {
        for (i in 0 until FRAME * 2) {
            val s = pcm[i].toInt()
            buf[i * 2] = s.toByte(); buf[i * 2 + 1] = (s shr 8).toByte()
        }
        os.write(buf)
    }
}

/** Oynatıcıda "Director Cut" düğmesi: son 30 saniyeyi kaydeder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DirectorCutButton(size: Dp = 32.dp) {
    val st by DirectorCut.state.collectAsState()
    val saving = st is DirectorCut.ClipState.Saving
    IconButton(
        onClick  = { ScreenEngine.saveDirectorCut() },
        enabled  = !saving,
        modifier = Modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (saving) {
                CircularProgressIndicator(modifier = Modifier.size(size * 0.6f), strokeWidth = 2.dp, color = Color(0xFF5865F2))
            } else {
                Icon(Icons.Default.Movie, "Director Cut - son 30 sn", tint = Color(0xFFB5BAC1), modifier = Modifier.size(size * 0.55f))
                Text(
                    "30", color = Color.White, fontSize = 8.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).offset(x = 5.dp, y = 4.dp)
                        .background(Color(0xFF5865F2), RoundedCornerShape(4.dp)).padding(horizontal = 2.dp),
                )
            }
        }
    }
}
