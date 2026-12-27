package com.furcord.platform

import android.content.ContentValues
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs

actual object PlatformMedia {

    private val initLock = Mutex()
    @Volatile private var initialized = false
    @Volatile private var ytdlpUpdatedOnce = false

    private suspend fun ensureEngines(onStatus: (String) -> Unit): String? = withContext(Dispatchers.IO) {
        if (initialized) return@withContext null
        initLock.withLock {
            if (initialized) return@withLock null
            try {
                onStatus("Medya motoru hazırlanıyor…")
                val app = AppContext.app
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
                initialized = true
                null
            } catch (e: Throwable) {
                "Medya motoru başlatılamadı: ${e.message}"
            }
        }
    }

    // ── Linkten Video / MP3 İndirme (yt-dlp + ffmpeg Android) ───────────────

    actual suspend fun downloadFromUrl(
        url: String,
        outDir: File,
        height: Int?,
        onProgress: (Float) -> Unit,
        onStatus: (String) -> Unit,
    ): String? = withContext(Dispatchers.IO) {
        ensureEngines(onStatus)?.let { return@withContext it }
        outDir.mkdirs()
        val before = outDir.listFiles()?.map { it.absolutePath }?.toSet() ?: emptySet()

        suspend fun runOnce(): Result<Unit> = runCatching {
            val pid = "dl-${System.nanoTime()}"
            val req = YoutubeDLRequest(url).apply {
                addOption("--no-playlist")
                addOption("--newline")
                addOption("-o", "${outDir.absolutePath}/%(title)s.%(ext)s")
                if (height == null) {
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                } else {
                    addOption("-f", "bv*[height<=$height]+ba/b[height<=$height]/b")
                    addOption("--merge-output-format", "mp4")
                }
            }
            val killer = launch(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally {
                    runCatching { YoutubeDL.getInstance().destroyProcessById(pid) }
                }
            }
            try {
                onStatus("İndiriliyor…")
                runInterruptible {
                    YoutubeDL.getInstance().execute(req, pid) { progress, etaSec, line ->
                        if (progress >= 0f) {
                            onProgress((progress / 100f).coerceIn(0f, 1f))
                        }
                        when {
                            line.contains("[Merger]") || line.contains("[ExtractAudio]") ->
                                onStatus("Dönüştürülüyor…")
                            progress >= 0f -> {
                                val etaTxt = if (etaSec > 0) " · ~${etaSec} sn" else ""
                                onStatus("İndiriliyor… %${progress.toInt()}$etaTxt")
                            }
                        }
                    }
                }
                ensureActive()
            } finally {
                killer.cancel()
            }
        }

        var res = runOnce()
        // YouTube imza güncellemesi vb. gerektiğinde bir kez yt-dlp çekirdeğini güncelleyip tekrar dene
        if (res.isFailure && res.exceptionOrNull() !is CancellationException && !ytdlpUpdatedOnce) {
            ytdlpUpdatedOnce = true
            runCatching {
                onStatus("İndirme motoru güncelleniyor…")
                YoutubeDL.getInstance().updateYoutubeDL(AppContext.app, YoutubeDL.UpdateChannel.STABLE)
            }
            res = runOnce()
        }

        val err = res.exceptionOrNull()
        if (err is CancellationException) throw err
        if (err != null) {
            val msg = err.message?.lineSequence()
                ?.lastOrNull { it.isNotBlank() }
                ?.removePrefix("ERROR:")
                ?.trim()
                .orEmpty()
            return@withContext msg.ifEmpty { "İndirme başarısız." }
        }

        // Yeni inen dosyayı genel "İndirilenler/Furcord" klasörüne de kopyala (Dosyalar / Galeri'de görünsün)
        runCatching {
            outDir.listFiles()
                ?.filter { it.isFile && it.absolutePath !in before && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.forEach { exportToPublicDownloads(it) }
        }
        null
    }

    // ── Kırpma / Önizleme / Dalga Formu ─────────────────────────────────────

    actual suspend fun ensureTrimReady(onStatus: (String) -> Unit): String? {
        // Donanım MediaMetadataRetriever + MediaMuxer her zaman hazır; ffmpeg de varsa arka planda hazırlanır.
        runCatching { ensureEngines(onStatus) }
        return null
    }

    actual suspend fun probe(file: File): MediaProbe? = withContext(Dispatchers.IO) {
        // 1) Android donanım MediaMetadataRetriever (milisaniyeler içinde döner)
        val mmr = MediaMetadataRetriever()
        val nativeProbe = try {
            mmr.setDataSource(file.absolutePath)
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val hasVid = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)?.equals("yes", ignoreCase = true) == true ||
                (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0) > 0
            if (durMs > 0L) MediaProbe(durMs / 1000.0, hasVid) else null
        } catch (_: Throwable) { null } finally {
            runCatching { mmr.release() }
        }
        if (nativeProbe != null) return@withContext nativeProbe

        // 2) Yedek: gömülü ffmpeg ile oku (örn. bazı MKV/OPUS kapsayıcıları)
        probeWithFfmpeg(file)
    }

    actual suspend fun grabFrame(file: File, timeSec: Double, outFile: File, width: Int): ImageBitmap? =
        withContext(Dispatchers.IO) {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(file.absolutePath)
                val timeUs = (timeSec.coerceAtLeast(0.0) * 1_000_000.0).toLong()
                val rawBmp: Bitmap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    val vw = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val vh = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    val dispW = if (rot == 90 || rot == 270) vh else vw
                    val dispH = if (rot == 90 || rot == 270) vw else vh
                    if (dispW > 0 && dispH > 0) {
                        val targetW = minOf(width, dispW).coerceAtLeast(32)
                        val targetH = (dispH.toLong() * targetW / dispW).toInt().coerceAtLeast(32)
                        mmr.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetW, targetH)
                            ?: mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } else {
                        mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                } else {
                    mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
                if (rawBmp != null) {
                    val scaled = if (rawBmp.width > width && width > 0) {
                        val h = (rawBmp.height.toLong() * width / rawBmp.width).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(rawBmp, width, h, true)
                    } else rawBmp
                    runCatching {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().buffered().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    }
                    return@withContext scaled.asImageBitmap()
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { mmr.release() }
            }
            grabFrameWithFfmpeg(file, timeSec, outFile, width)
        }

    actual suspend fun computePeaks(file: File, durationSec: Double, peakCount: Int): FloatArray? =
        withContext(Dispatchers.IO) {
            // 1) Gömülü ffmpeg varsa hızlı PCM borusu
            computePeaksWithFfmpeg(file, durationSec, peakCount)?.let { return@withContext it }

            // 2) Yedek: Android MediaExtractor + MediaCodec ile akış halinde tepe taraması
            runCatching {
                val peaks = FloatArray(peakCount)
                val durUs = (durationSec * 1_000_000.0).toLong().coerceAtLeast(1L)
                val ex = MediaExtractor()
                var codec: MediaCodec? = null
                try {
                    ex.setDataSource(file.absolutePath)
                    var trackIdx = -1
                    var fmt: MediaFormat? = null
                    for (i in 0 until ex.trackCount) {
                        val f = ex.getTrackFormat(i)
                        if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                            trackIdx = i; fmt = f; break
                        }
                    }
                    if (trackIdx < 0 || fmt == null) return@runCatching null
                    ex.selectTrack(trackIdx)
                    codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
                    codec.configure(fmt, null, null, 0)
                    codec.start()

                    var pcmEnc = AudioFormat.ENCODING_PCM_16BIT
                    val info = MediaCodec.BufferInfo()
                    var inEos = false
                    var outEos = false
                    while (!outEos) {
                        ensureActive()
                        if (!inEos) {
                            val inIdx = codec.dequeueInputBuffer(5_000)
                            if (inIdx >= 0) {
                                val buf = codec.getInputBuffer(inIdx)!!
                                val n = ex.readSampleData(buf, 0)
                                if (n < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inEos = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, n, ex.sampleTime, 0)
                                    ex.advance()
                                }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 5_000)
                        when {
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                val nf = codec.outputFormat
                                if (nf.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                    pcmEnc = nf.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                }
                            }
                            outIdx >= 0 -> {
                                val ob = codec.getOutputBuffer(outIdx)!!.order(ByteOrder.LITTLE_ENDIAN)
                                ob.position(info.offset); ob.limit(info.offset + info.size)
                                val idx = ((info.presentationTimeUs.coerceAtLeast(0L) * peakCount) / durUs)
                                    .toInt().coerceIn(0, peakCount - 1)
                                var localPeak = 0f
                                if (pcmEnc == AudioFormat.ENCODING_PCM_FLOAT) {
                                    while (ob.remaining() >= 4) {
                                        val a = abs(ob.float)
                                        if (a > localPeak) localPeak = a
                                    }
                                } else {
                                    while (ob.remaining() >= 2) {
                                        val a = abs(ob.short.toInt()) / 32768f
                                        if (a > localPeak) localPeak = a
                                    }
                                }
                                if (localPeak > peaks[idx]) peaks[idx] = localPeak
                                codec.releaseOutputBuffer(outIdx, false)
                                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outEos = true
                            }
                        }
                    }
                    val max = peaks.maxOrNull()?.takeIf { it > 0f } ?: 1f
                    for (i in peaks.indices) peaks[i] = (peaks[i] / max).coerceIn(0f, 1f)
                    peaks
                } finally {
                    runCatching { codec?.stop() }
                    runCatching { codec?.release() }
                    runCatching { ex.release() }
                }
            }.getOrElse { if (it is CancellationException) throw it else null }
        }

    actual suspend fun trim(
        input: File,
        out: File,
        startSec: Double,
        endSec: Double,
        onProgress: (Float) -> Unit,
    ): String? = withContext(Dispatchers.IO) {
        // 1) Önce gömülü ffmpeg ikilisi ile kare-doğruluğunda kesim dene (tüm uzantıları destekler)
        val ffErr = trimWithBundledFfmpeg(input, out, startSec, endSec, onProgress)
        if (ffErr == null && out.exists() && out.length() > 0L) return@withContext null

        // 2) Yedek: Android donanım MediaExtractor + MediaMuxer / MP3-WAV kesici
        out.delete()
        val ext = input.extension.lowercase()
        when (ext) {
            "mp4", "mov", "m4a", "webm", "mkv", "ogg" -> trimWithMediaMuxer(input, out, ext, startSec, endSec, onProgress)
            "mp3" -> trimMp3Frames(input, out, startSec, endSec, onProgress)
            "wav" -> trimWavPcm(input, out, startSec, endSec, onProgress)
            else -> ffErr ?: "Bu dosya biçimi (${ext}) bu cihazda kırpılamadı."
        }
    }

    // ── Cihazın genel "İndirilenler/Furcord" klasörüne dışa aktarma ─────────

    actual suspend fun exportToPublicDownloads(file: File): String? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext "Dosya bulunamadı."
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: "application/octet-stream"
        try {
            val ctx = AppContext.app
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = ctx.contentResolver
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Furcord")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                    ?: return@withContext "İndirilenler klasörüne kayıt açılamadı."
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                } ?: return@withContext "Dosya yazılamadı."
                cv.clear()
                cv.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, cv, null, null)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Furcord").apply { mkdirs() }
                val dst = File(dir, file.name)
                file.copyTo(dst, overwrite = true)
                MediaScannerConnection.scanFile(ctx, arrayOf(dst.absolutePath), arrayOf(mime), null)
            }
            "Telefonun \"İndirilenler/Furcord\" klasörüne kaydedildi."
        } catch (e: Throwable) {
            "Kaydedilemedi: ${e.message}"
        }
    }

    // ── Gömülü FFmpeg süreç çalıştırıcısı (youtubedl-android:ffmpeg paketi) ──

    private class FfmpegEnv(val exe: String, val ldLibraryPath: String)

    private suspend fun resolveBundledFfmpeg(): FfmpegEnv? {
        ensureEngines {}
        val app = AppContext.app
        val nativeDir = app.applicationInfo.nativeLibraryDir
        val pkgsDir = File(app.noBackupFilesDir, "youtubedl-android/packages")
        val candidates = listOf(
            File(nativeDir, "libffmpeg.so"),
            File(pkgsDir, "ffmpeg/usr/bin/ffmpeg"),
        )
        val exe = candidates.firstOrNull { it.exists() && it.canExecute() } ?: return null
        val libDirs = listOf(
            File(pkgsDir, "ffmpeg/usr/lib"),
            File(pkgsDir, "python/usr/lib"),
            File(nativeDir),
        ).filter { it.exists() }.joinToString(":") { it.absolutePath }
        return FfmpegEnv(exe.absolutePath, libDirs)
    }

    private suspend fun <T> runFfmpeg(args: List<String>, block: (Process) -> T): T? {
        val env = resolveBundledFfmpeg() ?: return null
        return withContext(Dispatchers.IO) {
            val pb = ProcessBuilder(listOf(env.exe) + args)
            pb.environment()["LD_LIBRARY_PATH"] = env.ldLibraryPath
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

    private fun ffTime(sec: Double): String = String.format(Locale.US, "%.3f", sec.coerceAtLeast(0.0))

    private suspend fun probeWithFfmpeg(file: File): MediaProbe? = runCatching {
        val text = runFfmpeg(listOf("-hide_banner", "-nostdin", "-i", file.absolutePath)) { p ->
            val errTxt = p.errorStream.bufferedReader(Charsets.UTF_8).readText()
            p.waitFor()
            errTxt
        } ?: return@runCatching null
        val m = Regex("""Duration:\s*(\d+):(\d{2}):(\d{2}(?:\.\d+)?)""").find(text) ?: return@runCatching null
        val d = m.groupValues[1].toInt() * 3600 + m.groupValues[2].toInt() * 60 + m.groupValues[3].toDouble()
        val hasVideo = text.lineSequence().any { it.contains("Stream #") && it.contains("Video:") && !it.contains("attached pic") }
        MediaProbe(d, hasVideo)
    }.getOrElse { if (it is CancellationException) throw it else null }

    private suspend fun grabFrameWithFfmpeg(file: File, timeSec: Double, outFile: File, width: Int): ImageBitmap? = runCatching {
        outFile.delete()
        val code = runFfmpeg(
            listOf(
                "-hide_banner", "-nostdin", "-loglevel", "error",
                "-ss", ffTime(timeSec), "-i", file.absolutePath,
                "-frames:v", "1", "-an", "-sn", "-vf", "scale=$width:-2", "-q:v", "4", "-y", outFile.absolutePath,
            )
        ) { p ->
            p.errorStream.readBytes()
            p.waitFor()
        } ?: return@runCatching null
        if (code != 0 || !outFile.exists()) return@runCatching null
        outFile.inputStream().buffered().use { decodeImageBitmap(it) }
    }.getOrElse { if (it is CancellationException) throw it else null }

    private suspend fun computePeaksWithFfmpeg(file: File, durationSec: Double, peakCount: Int): FloatArray? = runCatching {
        val expected = (durationSec * 8000).toLong().coerceAtLeast(1)
        val peaks = FloatArray(peakCount)
        val ok = runFfmpeg(
            listOf("-hide_banner", "-nostdin", "-loglevel", "error", "-i", file.absolutePath, "-vn", "-ac", "1", "-ar", "8000", "-f", "s16le", "-")
        ) { p ->
            val errDrain = Thread { runCatching { p.errorStream.readBytes() } }.apply { isDaemon = true; start() }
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
            val code = p.waitFor()
            errDrain.join(1000)
            code == 0 && sample > 0
        } ?: false
        if (!ok) return@runCatching null
        val max = peaks.maxOrNull()?.takeIf { it > 0f } ?: 1f
        for (i in peaks.indices) peaks[i] = (peaks[i] / max).coerceIn(0f, 1f)
        peaks
    }.getOrElse { if (it is CancellationException) throw it else null }

    private fun codecArgs(ext: String): List<String> = when (ext) {
        "mp4", "mov" -> listOf(
            "-map", "0:v:0?", "-map", "0:a?",
            "-c:v", "libx264", "-preset", "ultrafast", "-crf", "21", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart",
        )
        "mkv" -> listOf(
            "-map", "0:v:0?", "-map", "0:a?",
            "-c:v", "libx264", "-preset", "ultrafast", "-crf", "21", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "192k",
        )
        "webm" -> listOf("-map", "0:v:0?", "-map", "0:a?", "-c", "copy")
        "mp3"  -> listOf("-map", "0:a:0", "-vn", "-c:a", "libmp3lame", "-q:a", "2")
        "m4a"  -> listOf("-map", "0:a:0", "-vn", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart")
        "wav"  -> listOf("-map", "0:a:0", "-vn", "-c:a", "pcm_s16le")
        "ogg"  -> listOf("-map", "0:a:0", "-vn", "-c:a", "libvorbis", "-q:a", "5")
        "opus" -> listOf("-map", "0:a:0", "-vn", "-c:a", "libopus", "-b:a", "128k")
        "flac" -> listOf("-map", "0:a:0", "-vn", "-c:a", "flac")
        else   -> emptyList()
    }

    private suspend fun trimWithBundledFfmpeg(
        input: File,
        out: File,
        startSec: Double,
        endSec: Double,
        onProgress: (Float) -> Unit,
    ): String? {
        val len = (endSec - startSec).coerceAtLeast(0.001)
        val args = buildList {
            addAll(listOf("-hide_banner", "-nostdin", "-loglevel", "error", "-y"))
            addAll(listOf("-ss", ffTime(startSec), "-to", ffTime(endSec), "-i", input.absolutePath))
            addAll(listOf("-map_metadata", "0"))
            addAll(codecArgs(input.extension.lowercase()))
            addAll(listOf("-progress", "pipe:1", "-nostats", out.absolutePath))
        }
        val errLines = ArrayDeque<String>()
        val code = try {
            runFfmpeg(args) { p ->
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
        } catch (e: Throwable) {
            return e.message ?: "ffmpeg çalıştırılamadı"
        } ?: return "ffmpeg bulunamadı"
        if (code != 0 || !out.exists() || out.length() == 0L) {
            val last = synchronized(errLines) { errLines.lastOrNull() }
            return "Kırpma başarısız" + (last?.let { ": $it" } ?: ".")
        }
        return null
    }

    // ── Donanım Yedek Kesicileri (MediaMuxer / MP3 / WAV) ───────────────────

    private suspend fun trimWithMediaMuxer(
        input: File,
        out: File,
        ext: String,
        startSec: Double,
        endSec: Double,
        onProgress: (Float) -> Unit,
    ): String? {
        val startUs = (startSec * 1_000_000.0).toLong().coerceAtLeast(0L)
        val endUs = (endSec * 1_000_000.0).toLong()
        val spanUs = (endUs - startUs).coerceAtLeast(1_000L)
        val muxFmt = when {
            ext == "webm" || ext == "mkv" -> MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            ext == "ogg" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG
            else -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        }
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            extractor.setDataSource(input.absolutePath)
            muxer = MediaMuxer(out.absolutePath, muxFmt)
            // Video yön etiketini koru
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(input.absolutePath)
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()?.let {
                    if (it in listOf(90, 180, 270)) runCatching { muxer.setOrientationHint(it) }
                }
            } catch (_: Throwable) {} finally { runCatching { mmr.release() } }

            val indexMap = HashMap<Int, Int>()
            var maxBuf = 1024 * 1024
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    val dstIdx = runCatching { muxer.addTrack(fmt) }.getOrNull() ?: continue
                    extractor.selectTrack(i)
                    indexMap[i] = dstIdx
                    if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBuf = maxOf(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }
            if (indexMap.isEmpty()) return "Desteklenen ses/video akışı bulunamadı."
            muxer.start()
            started = true
            if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val buf = ByteBuffer.allocate(maxBuf)
            val info = MediaCodec.BufferInfo()
            var basePts = -1L
            while (true) {
                currentCoroutineContext().ensureActive()
                val trackIdx = extractor.sampleTrackIndex
                if (trackIdx < 0) break
                val sampleTime = extractor.sampleTime
                if (sampleTime > endUs) break
                val dstTrack = indexMap[trackIdx]
                if (dstTrack != null && sampleTime >= 0L) {
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) break
                    if (basePts < 0L) basePts = sampleTime
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = (sampleTime - basePts).coerceAtLeast(0L)
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(dstTrack, buf, info)
                    onProgress(((sampleTime - startUs).toDouble() / spanUs).toFloat().coerceIn(0f, 1f))
                }
                extractor.advance()
            }
            onProgress(1f)
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return "Kırpma başarısız: ${e.message}"
        } finally {
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /** Kayıpsız MP3 kare kesici (MPEG-1/2/2.5 Layer III paket sınırlarında doğrudan dilimler). */
    private fun trimMp3Frames(input: File, out: File, startSec: Double, endSec: Double, onProgress: (Float) -> Unit): String? {
        return try {
            val data = input.readBytes()
            var pos = 0
            // ID3v2 etiketini atla
            if (data.size >= 10 && data[0] == 'I'.code.toByte() && data[1] == 'D'.code.toByte() && data[2] == '3'.code.toByte()) {
                val tagSize = ((data[6].toInt() and 0x7F) shl 21) or ((data[7].toInt() and 0x7F) shl 14) or
                    ((data[8].toInt() and 0x7F) shl 7) or (data[9].toInt() and 0x7F)
                pos = (10 + tagSize).coerceAtMost(data.size)
            }
            val bitratesV1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
            val bitratesV2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
            val ratesV1 = intArrayOf(44100, 48000, 32000, 0)
            val ratesV2 = intArrayOf(22050, 24000, 16000, 0)
            val ratesV25 = intArrayOf(11025, 12000, 8000, 0)

            val bos = ByteArrayOutputStream()
            var curSec = 0.0
            val span = (endSec - startSec).coerceAtLeast(0.001)
            while (pos + 4 <= data.size) {
                val b0 = data[pos].toInt() and 0xFF
                val b1 = data[pos + 1].toInt() and 0xFF
                if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) { pos++; continue }
                val verBits = (b1 shr 3) and 0x03
                val layerBits = (b1 shr 1) and 0x03
                if (verBits == 1 || layerBits != 1) { pos++; continue } // Layer III
                val b2 = data[pos + 2].toInt() and 0xFF
                val brIdx = (b2 shr 4) and 0x0F
                val srIdx = (b2 shr 2) and 0x03
                val pad = (b2 shr 1) and 0x01
                val bitrate = (if (verBits == 3) bitratesV1[brIdx] else bitratesV2[brIdx]) * 1000
                val rate = when (verBits) { 3 -> ratesV1[srIdx]; 2 -> ratesV2[srIdx]; else -> ratesV25[srIdx] }
                if (bitrate <= 0 || rate <= 0) { pos++; continue }
                val samples = if (verBits == 3) 1152 else 576
                val frameLen = (if (verBits == 3) 144 else 72) * bitrate / rate + pad
                if (frameLen <= 4 || pos + frameLen > data.size) break
                val dur = samples.toDouble() / rate
                if (curSec + dur > startSec && curSec < endSec) {
                    bos.write(data, pos, frameLen)
                    onProgress(((curSec - startSec) / span).toFloat().coerceIn(0f, 1f))
                }
                curSec += dur
                if (curSec >= endSec) break
                pos += frameLen
            }
            val bytes = bos.toByteArray()
            if (bytes.isEmpty()) return "MP3 kareleri kesilemedi."
            out.writeBytes(bytes)
            onProgress(1f)
            null
        } catch (e: Throwable) {
            "MP3 kırpılamadı: ${e.message}"
        }
    }

    private fun trimWavPcm(input: File, out: File, startSec: Double, endSec: Double, onProgress: (Float) -> Unit): String? {
        return try {
            val b = input.readBytes()
            val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            var pos = 12
            var ch = 1; var rate = 44100; var bits = 16
            var dataOff = -1; var dataLen = 0
            while (pos + 8 <= b.size) {
                val id = String(b, pos, 4)
                val len = bb.getInt(pos + 4).let { if (it < 0) b.size - pos - 8 else it }
                if (id == "fmt " && pos + 24 <= b.size) {
                    ch = bb.getShort(pos + 10).toInt().coerceAtLeast(1)
                    rate = bb.getInt(pos + 12)
                    bits = bb.getShort(pos + 22).toInt()
                } else if (id == "data") {
                    dataOff = pos + 8; dataLen = minOf(len, b.size - dataOff); break
                }
                pos += 8 + len + (len and 1)
            }
            if (dataOff < 0 || rate <= 0) return "WAV başlığı okunamadı."
            val frameSize = ch * (bits / 8).coerceAtLeast(1)
            val totalFrames = dataLen / frameSize
            val f0 = (startSec * rate).toInt().coerceIn(0, totalFrames)
            val f1 = (endSec * rate).toInt().coerceIn(f0, totalFrames)
            val sliceLen = (f1 - f0) * frameSize
            if (sliceLen <= 0) return "Seçilen aralık boş."
            val outBuf = ByteBuffer.allocate(44 + sliceLen).order(ByteOrder.LITTLE_ENDIAN)
            outBuf.put("RIFF".toByteArray()).putInt(36 + sliceLen).put("WAVE".toByteArray())
            outBuf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(ch.toShort())
                .putInt(rate).putInt(rate * frameSize).putShort(frameSize.toShort()).putShort(bits.toShort())
            outBuf.put("data".toByteArray()).putInt(sliceLen)
            outBuf.put(b, dataOff + f0 * frameSize, sliceLen)
            out.writeBytes(outBuf.array())
            onProgress(1f)
            null
        } catch (e: Throwable) {
            "WAV kırpılamadı: ${e.message}"
        }
    }
}
