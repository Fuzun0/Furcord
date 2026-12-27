package com.furcord.download

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.URI
import java.util.zip.ZipInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


object DownloadManager {
    val mediaDir: File
        get() = File(com.furcord.platform.mediaParentDir(), "Furcord Medya").apply { mkdirs() }

    private val AUDIO_EXT = setOf("mp3", "m4a", "opus", "wav", "ogg", "flac")

    /** Kırpma düzenleyicisinin desteklediği video uzantıları. */
    val TRIM_VIDEO_EXT = setOf("mp4", "mkv", "webm", "mov")
    /** Kırpma düzenleyicisinin desteklediği ses uzantıları. */
    val TRIM_AUDIO_EXT = setOf("mp3", "m4a", "wav", "ogg", "opus", "flac")

    // ── Sohbetten indirilen ekler ─────────────────────────────────────────────
    data class AttachmentDownload(
        val key: String,
        val name: String,
        val progress: Float = 0f,
        val status: String = "Başlıyor…",
        val error: Boolean = false,
        val done: Boolean = false,
    )

    /** İndirme sayfasında gösterilen sohbet indirmeleri (en yenisi başta). */
    var attachmentDownloads by androidx.compose.runtime.mutableStateOf<List<AttachmentDownload>>(emptyList())
        private set

    /** Artınca uygulama indirme sayfasına geçer. */
    var openPageRequest by androidx.compose.runtime.mutableStateOf(0)
        private set

    private val dlScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    private fun updateDownload(key: String, f: (AttachmentDownload) -> AttachmentDownload) {
        attachmentDownloads = attachmentDownloads.map { if (it.key == key) f(it) else it }
    }

    private fun uniqueFile(dir: File, name: String): File {
        val safe = Attachments.sanitize(name)
        var f = File(dir, safe)
        if (!f.exists()) return f
        val base = safe.substringBeforeLast('.', safe)
        val ext  = safe.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        var i = 1
        while (f.exists()) { f = File(dir, "$base ($i)$ext"); i++ }
        return f
    }

    /**
     * Sohbetteki bir eki (görsel/GIF/video/dosya) "Furcord Medya" klasörüne indirir
     * ve indirme sayfasına geçilmesini ister.
     */
    fun downloadAttachment(url: String, idToken: String) {
        val info = Attachments.parse(url)
        val key  = "${System.nanoTime()}"
        attachmentDownloads = listOf(AttachmentDownload(key, info.name)) + attachmentDownloads
        openPageRequest++
        dlScope.launch {
            try {
                updateDownload(key) { it.copy(status = "İndiriliyor…") }
                val data = Attachments.bytes(info, idToken) { p ->
                    updateDownload(key) { it.copy(progress = p, status = "İndiriliyor… %${(p * 100).toInt()}") }
                }
                val target = uniqueFile(mediaDir, info.name)
                target.writeBytes(data)
                runCatching { com.furcord.platform.PlatformMedia.exportToPublicDownloads(target) }
                updateDownload(key) { it.copy(progress = 1f, done = true, status = "Tamamlandı — ${target.name}") }
            } catch (e: Exception) {
                updateDownload(key) { it.copy(error = true, done = true, status = e.message ?: "İndirme başarısız") }
            }
        }
    }

    /** Director Cut klibi için indirme kartı açar (sayfaya geçirmez). */
    fun beginClip(name: String): String {
        val key = "clip-${System.nanoTime()}"
        attachmentDownloads = listOf(AttachmentDownload(key, name, status = "Hazırlanıyor…")) + attachmentDownloads
        return key
    }
    fun updateClip(key: String, status: String) = updateDownload(key) { it.copy(status = status) }
    fun finishClip(key: String, fileName: String?, error: String?) = updateDownload(key) {
        if (error != null) it.copy(error = true, done = true, status = error)
        else it.copy(progress = 1f, done = true, status = "Tamamlandı — $fileName")
    }
    fun newClipFile(name: String): File = uniqueFile(mediaDir, name)

    fun clearFinishedAttachmentDownloads() {
        attachmentDownloads = attachmentDownloads.filter { !it.done }
    }

    data class MediaFile(val file: File, val sizeBytes: Long, val modified: Long) {
        val isAudio: Boolean get() = file.extension.lowercase() in AUDIO_EXT
        /** "Düzenle" (kırp) butonu gösterilsin mi? */
        val isTrimmable: Boolean
            get() = file.extension.lowercase().let { it in TRIM_VIDEO_EXT || it in TRIM_AUDIO_EXT }
        val sizeText: String
            get() = when {
                sizeBytes >= 1L shl 30 -> "%.2f GB".format(sizeBytes / (1L shl 30).toDouble())
                sizeBytes >= 1L shl 20 -> "%.1f MB".format(sizeBytes / (1L shl 20).toDouble())
                else                   -> "%d KB".format(sizeBytes / 1024)
            }
        val dateText: String
            get() = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr")).format(Date(modified))
    }

    /** Klasördeki medya dosyalarını en yeniden eskiye döndürür. */
    suspend fun listMedia(): List<MediaFile> = withContext(Dispatchers.IO) {
        mediaDir.listFiles { f -> f.isFile && !f.name.endsWith(".part") && !f.name.endsWith(".ytdl") }
            ?.map { MediaFile(it, it.length(), it.lastModified()) }
            ?.sortedByDescending { it.modified }
            ?: emptyList()
    }

    /** Dosyayı Windows'un varsayılan medya oynatıcısında açar. */
    fun openFile(file: File) = com.furcord.platform.openFileExternally(file)
    suspend fun deleteFile(file: File): Boolean = withContext(Dispatchers.IO) {
        com.furcord.platform.moveToTrash(file)
    }


    enum class Quality(val label: String, val height: Int?) {
        P360("360p", 360), P480("480p", 480), P720("720p", 720), P1080("1080p", 1080),
        MP3("MP3 Audio", null),
    }

    private const val YTDLP_URL = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe"
    private const val FFMPEG_URL =
        "https://github.com/BtbN/FFmpeg-Builds/releases/latest/download/ffmpeg-master-latest-win64-gpl.zip"

    private val binDir = com.furcord.platform.toolsDir()
    private val ytDlp = File(binDir, "yt-dlp.exe")
    private val ffmpeg = File(binDir, "ffmpeg.exe")

    /** ffmpeg.exe yolu (var olduğu garanti değil; önce [ensureFfmpeg] çağırın). */
    val ffmpegExe: File get() = ffmpeg

    /** Aynı anda iki yerden araç indirilmesini önler (indirici + kırpma düzenleyicisi). */
    private val toolsLock = kotlinx.coroutines.sync.Mutex()

    private fun open(url: String): java.io.InputStream? {
        val r = com.furcord.platform.PlatformHttp.send(
            "GET", url, connectTimeoutSec = 30, timeoutSec = 120, followRedirects = true,
        )
        if (r.statusCode !in 200..299) { r.close(); return null }
        return r.body
    }

    /** yt-dlp ve ffmpeg yoksa indirir. Hata mesajı döner, başarıda null. */
    private suspend fun ensureTools(onStatus: (String) -> Unit): String? = withContext(Dispatchers.IO) {
        if (!com.furcord.platform.isDesktopPlatform) return@withContext "Bu özellik yalnızca masaüstü sürümünde kullanılabilir."
        toolsLock.withLock { try {
            binDir.mkdirs()
            if (!ytDlp.exists()) {
                onStatus("yt-dlp indiriliyor…")
                val input = open(YTDLP_URL) ?: return@withContext "yt-dlp indirilemedi"
                input.use { i -> ytDlp.outputStream().use { i.copyTo(it) } }
            }
            installFfmpeg(onStatus)
        } catch (e: Exception) {
            "Araçlar hazırlanamadı: ${e.message}"
        } }
    }

    /** ffmpeg yoksa indirir (IO iş parçacığında, [toolsLock] altında çağrılır). Hata mesajı döner, başarıda null. */
    private fun installFfmpeg(onStatus: (String) -> Unit): String? {
        if (ffmpeg.exists()) return null
        binDir.mkdirs()
        onStatus("ffmpeg indiriliyor (ilk seferde ~100 MB)…")
        val input = open(FFMPEG_URL) ?: return "ffmpeg indirilemedi"
        // Önce geçici dosyaya yaz: yarıda kesilen indirme bozuk bir ffmpeg.exe bırakmasın
        val tmp = File(binDir, "ffmpeg.exe.part")
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name.endsWith("/bin/ffmpeg.exe")) {
                    tmp.outputStream().use { zip.copyTo(it) }
                    break
                }
            }
        }
        if (!tmp.exists() || tmp.length() == 0L) { tmp.delete(); return "ffmpeg arşivi açılamadı" }
        if (!tmp.renameTo(ffmpeg)) { tmp.delete(); if (!ffmpeg.exists()) return "ffmpeg kurulamadı" }
        return null
    }

    /**
     * Yalnızca ffmpeg'i hazırlar (yoksa indirir). Kırpma düzenleyicisi kullanır.
     * Başarıda null, hatada kullanıcıya gösterilecek mesajı döner.
     */
    suspend fun ensureFfmpeg(onStatus: (String) -> Unit): String? = withContext(Dispatchers.IO) {
        if (!com.furcord.platform.isDesktopPlatform) return@withContext "Bu özellik yalnızca masaüstü sürümünde kullanılabilir."
        toolsLock.withLock {
            try {
                installFfmpeg(onStatus)
            } catch (e: Exception) {
                "ffmpeg hazırlanamadı: ${e.message}"
            }
        }
    }

    /**
     * Videoyu/sesi İndirilenler klasörüne indirir (masaüstünde yt-dlp.exe + ffmpeg.exe, mobilde youtubedl-android + ffmpeg).
     * Başarıda null, hatada kullanıcıya gösterilecek mesajı döner.
     */
    suspend fun download(
        url: String,
        quality: Quality,
        onProgress: (Float) -> Unit,
        onStatus: (String) -> Unit,
    ): String? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return "Geçerli bir bağlantı girin (http:// veya https://)"
        return com.furcord.platform.PlatformMedia.downloadFromUrl(url, mediaDir, quality.height, onProgress, onStatus)
    }

    internal suspend fun downloadDesktop(
        url: String,
        outDir: File,
        height: Int?,
        onProgress: (Float) -> Unit,
        onStatus: (String) -> Unit,
    ): String? {
        ensureTools(onStatus)?.let { return it }

        return withContext(Dispatchers.IO) {
            try {
                val cmd = mutableListOf(
                    ytDlp.absolutePath, "--newline", "--no-playlist",
                    "--ffmpeg-location", binDir.absolutePath,
                    "-o", "${outDir.absolutePath}\\%(title)s.%(ext)s",
                )
                if (height == null) {
                    cmd += listOf("-x", "--audio-format", "mp3")
                } else {
                    cmd += listOf("-f", "bv*[height<=$height]+ba/b[height<=$height]", "--merge-output-format", "mp4")
                }
                cmd += listOf("--", url)   // "--" : url bir seçenek gibi yorumlanmasın

                onStatus("İndiriliyor…")
                val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
                val pct = Regex("""\[download]\s+(\d+(?:\.\d+)?)%\s+of\s+~?\s*(\d+(?:\.\d+)?)([KMGT]?i?B)(?:.*?at\s+(\S+))?""")
                var last = ""
                var part = 0   // video ve ses ayrı ayrı iner: 1. parça video, 2. parça ses

                process.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                    if (line.isNotBlank()) last = line
                    if (line.startsWith("[download] Destination:")) part++
                    pct.find(line)?.let { m ->
                        val p     = m.groupValues[1].toFloat()
                        val total = m.groupValues[2].toFloat()
                        val unit  = m.groupValues[3]
                        val speed = m.groupValues[4].takeIf { it.isNotBlank() && !it.startsWith("Unknown") }
                        onProgress(p / 100f)
                        onStatus(buildString {
                            if (height != null) append(if (part <= 1) "Video · " else "Ses · ")
                            append("%.1f / %.1f %s".format(total * p / 100f, total, unit))
                            if (speed != null) append(" · $speed")
                        })
                    }
                    if (line.contains("[Merger]") || line.contains("[ExtractAudio]")) onStatus("Dönüştürülüyor…")
                }

                if (process.waitFor() == 0) null else last.ifBlank { "İndirme başarısız" }
            } catch (e: Exception) {
                "Hata: ${e.message}"
            }
        }
    }
}
