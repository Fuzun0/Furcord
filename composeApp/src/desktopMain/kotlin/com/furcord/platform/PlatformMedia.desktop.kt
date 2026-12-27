package com.furcord.platform

import androidx.compose.ui.graphics.ImageBitmap
import com.furcord.download.DownloadManager
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale
import kotlin.math.abs

actual object PlatformMedia {

    actual suspend fun downloadFromUrl(
        url: String,
        outDir: File,
        height: Int?,
        onProgress: (Float) -> Unit,
        onStatus: (String) -> Unit,
    ): String? = DownloadManager.downloadDesktop(url, outDir, height, onProgress, onStatus)

    actual suspend fun ensureTrimReady(onStatus: (String) -> Unit): String? =
        DownloadManager.ensureFfmpeg(onStatus)

    actual suspend fun probe(file: File): MediaProbe? = runCatching {
        val ffmpeg = DownloadManager.ffmpegExe.absolutePath
        val text = runProcess(
            listOf(ffmpeg, "-hide_banner", "-nostdin", "-i", file.absolutePath),
            configure = { it.redirectErrorStream(true) },
        ) { p -> p.inputStream.bufferedReader(Charsets.UTF_8).readText().also { p.waitFor() } }
        val m = Regex("""Duration:\s*(\d+):(\d{2}):(\d{2}(?:\.\d+)?)""").find(text) ?: return@runCatching null
        val d = m.groupValues[1].toInt() * 3600 + m.groupValues[2].toInt() * 60 + m.groupValues[3].toDouble()
        val hasVideo = text.lineSequence().any { it.contains("Stream #") && it.contains("Video:") && !it.contains("attached pic") }
        MediaProbe(d, hasVideo)
    }.getOrElse { if (it is CancellationException) throw it else null }

    actual suspend fun grabFrame(file: File, timeSec: Double, outFile: File, width: Int): ImageBitmap? = runCatching {
        val ffmpeg = DownloadManager.ffmpegExe.absolutePath
        outFile.delete()
        val code = runProcess(
            listOf(
                ffmpeg, "-hide_banner", "-nostdin", "-loglevel", "error",
                "-ss", ffTime(timeSec), "-i", file.absolutePath,
                "-frames:v", "1", "-an", "-sn", "-vf", "scale=$width:-2", "-q:v", "4", "-y", outFile.absolutePath,
            ),
            configure = { it.redirectOutput(discardRedirect()).redirectError(discardRedirect()) },
        ) { p -> p.waitFor() }
        if (code != 0 || !outFile.exists()) return@runCatching null
        withContext(Dispatchers.IO) { outFile.inputStream().buffered().use { decodeImageBitmap(it) } }
    }.getOrElse { if (it is CancellationException) throw it else null }

    actual suspend fun computePeaks(file: File, durationSec: Double, peakCount: Int): FloatArray? = runCatching {
        val ffmpeg = DownloadManager.ffmpegExe.absolutePath
        val expected = (durationSec * 8000).toLong().coerceAtLeast(1)
        val peaks = FloatArray(peakCount)
        runProcess(
            listOf(
                ffmpeg, "-hide_banner", "-nostdin", "-loglevel", "error", "-i", file.absolutePath,
                "-vn", "-ac", "1", "-ar", "8000", "-f", "s16le", "-",
            ),
            configure = { it.redirectError(discardRedirect()) },
        ) { p ->
            val input = p.inputStream.buffered(64 * 1024)
            val buf = ByteArray(32 * 1024)
            var sample = 0L
            var carry = -1
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                var i = 0
                if (carry >= 0 && n > 0) {
                    val v = (buf[0].toInt() shl 8) or (carry and 0xFF)
                    val idx = ((sample * peakCount) / expected).toInt().coerceIn(0, peakCount - 1)
                    val a = abs(v.toShort().toInt()) / 32768f
                    if (a > peaks[idx]) peaks[idx] = a
                    sample++; carry = -1; i = 1
                }
                while (i + 1 < n) {
                    val v = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)).toShort().toInt()
                    val idx = ((sample * peakCount) / expected).toInt().coerceIn(0, peakCount - 1)
                    val a = abs(v) / 32768f
                    if (a > peaks[idx]) peaks[idx] = a
                    sample++; i += 2
                }
                if (i < n) carry = buf[i].toInt()
            }
            p.waitFor()
        }
        val max = peaks.maxOrNull()?.takeIf { it > 0f } ?: 1f
        for (i in peaks.indices) peaks[i] = (peaks[i] / max).coerceIn(0f, 1f)
        peaks
    }.getOrElse { if (it is CancellationException) throw it else null }

    actual suspend fun trim(
        input: File,
        out: File,
        startSec: Double,
        endSec: Double,
        onProgress: (Float) -> Unit,
    ): String? {
        val ffmpeg = DownloadManager.ffmpegExe.absolutePath
        val len = (endSec - startSec).coerceAtLeast(0.001)
        val cmd = buildList {
            addAll(listOf(ffmpeg, "-hide_banner", "-nostdin", "-loglevel", "error", "-y"))
            addAll(listOf("-ss", ffTime(startSec), "-to", ffTime(endSec), "-i", input.absolutePath))
            addAll(listOf("-map_metadata", "0"))
            addAll(codecArgs(input.extension.lowercase()))
            addAll(listOf("-progress", "pipe:1", "-nostats", out.absolutePath))
        }
        val errLines = ArrayDeque<String>()
        val code = try {
            runProcess(cmd) { p ->
                val errThread = Thread {
                    runCatching {
                        p.errorStream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                            if (line.isNotBlank()) synchronized(errLines) {
                                errLines.addLast(line); if (errLines.size > 6) errLines.removeFirst()
                            }
                        }
                    }
                }.apply { isDaemon = true; start() }
                p.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                    val us = when {
                        line.startsWith("out_time_us=") -> line.substringAfter('=').toLongOrNull()
                        line.startsWith("out_time_ms=") -> line.substringAfter('=').toLongOrNull()
                        else -> null
                    }
                    if (us != null && us >= 0) onProgress((us / 1_000_000.0 / len).toFloat().coerceIn(0f, 1f))
                    if (line == "progress=end") onProgress(1f)
                }
                val c = p.waitFor()
                errThread.join(2000)
                c
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return "ffmpeg çalıştırılamadı: ${e.message}"
        }
        if (code != 0 || !out.exists() || out.length() == 0L) {
            val last = synchronized(errLines) { errLines.lastOrNull() }
            return "Kırpma başarısız" + (last?.let { ": $it" } ?: ".")
        }
        return null
    }

    actual suspend fun exportToPublicDownloads(file: File): String? = null

    private fun ffTime(sec: Double): String = String.format(Locale.US, "%.3f", sec.coerceAtLeast(0.0))

    private fun codecArgs(ext: String): List<String> = when (ext) {
        "mp4", "mov" -> listOf(
            "-map", "0:v:0?", "-map", "0:a?",
            "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart",
        )
        "mkv" -> listOf(
            "-map", "0:v:0?", "-map", "0:a?",
            "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "192k",
        )
        "webm" -> listOf(
            "-map", "0:v:0?", "-map", "0:a?",
            "-c:v", "libvpx-vp9", "-crf", "32", "-b:v", "0", "-deadline", "realtime", "-cpu-used", "8", "-row-mt", "1",
            "-c:a", "libopus", "-b:a", "128k",
        )
        "mp3"  -> listOf("-map", "0:a:0", "-vn", "-c:a", "libmp3lame", "-q:a", "2")
        "m4a"  -> listOf("-map", "0:a:0", "-vn", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart")
        "wav"  -> listOf("-map", "0:a:0", "-vn", "-c:a", "pcm_s16le")
        "ogg"  -> listOf("-map", "0:a:0", "-vn", "-c:a", "libvorbis", "-q:a", "5")
        "opus" -> listOf("-map", "0:a:0", "-vn", "-c:a", "libopus", "-b:a", "128k")
        "flac" -> listOf("-map", "0:a:0", "-vn", "-c:a", "flac")
        else   -> emptyList()
    }

    private suspend fun <T> runProcess(
        cmd: List<String>,
        configure: (ProcessBuilder) -> Unit = {},
        block: (Process) -> T,
    ): T = withContext(Dispatchers.IO) {
        val pb = ProcessBuilder(cmd)
        configure(pb)
        val p = pb.start()
        val killer = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { if (p.isAlive) p.destroyForcibly() }
        }
        try {
            val r = runInterruptible { block(p) }
            ensureActive()
            r
        } finally {
            killer.cancel()
            if (p.isAlive) p.destroyForcibly()
        }
    }
}
