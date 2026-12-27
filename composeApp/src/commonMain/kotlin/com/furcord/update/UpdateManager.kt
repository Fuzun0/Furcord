package com.furcord.update

import com.furcord.auth.AppVersionInfo
import com.furcord.platform.PlatformConfig
import com.furcord.platform.PlatformHttp
import com.furcord.platform.appDataDir
import com.furcord.platform.isDesktopPlatform
import com.furcord.platform.openUrlInBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Bulut güncelleme yöneticisi (GitHub Releases):
 *  • Masaüstü: en son `.msi` paketini indirir, bağımsız güncelleyici betiğiyle sessizce kurup anında yeniden açar.
 *  • Android : en son `.apk` paketini indirir, sistem paket yükleyicisini açarak günceller.
 */
object UpdateManager {

    /** Şu an çalışan sürüm. jpackage tarafından sistem property olarak set edilir (Android: BuildConfig.VERSION_NAME). */
    val currentVersion: String
        get() = System.getProperty("jpackage.app-version") ?: PlatformConfig.get("app.version") ?: "1.0.0"

    /**
     * GitHub Releases API'sinden en son sürüm bilgisini getirir (masaüstünde .msi, mobilde .apk arar).
     * Kimlik doğrulaması gerektirmez — uygulama ilk açıldığında çalışır.
     */
    suspend fun checkPublicVersion(): AppVersionInfo? = withContext(Dispatchers.IO) {
        try {
            val ua = if (isDesktopPlatform) "Furcord-Desktop/$currentVersion" else "Furcord-Android/$currentVersion"
            val resp = PlatformHttp.send(
                "GET", "https://api.github.com/repos/Fuzun0/Furcord/releases/latest",
                mapOf("Accept" to "application/vnd.github+json", "User-Agent" to ua),
                connectTimeoutSec = 10, timeoutSec = 10, followRedirects = true,
            )
            if (resp.statusCode !in 200..299) { resp.close(); return@withContext null }
            val body = resp.text()
            val tag = Regex(""""tag_name"\s*:\s*"v?([^"]+)"""").find(body)
                ?.groupValues?.get(1) ?: return@withContext null
            val ext = if (isDesktopPlatform) "msi" else "apk"
            val dlUrl = Regex(""""browser_download_url"\s*:\s*"([^"]+\.$ext)"""").find(body)
                ?.groupValues?.get(1) ?: return@withContext null
            val releaseBody = Regex(""""body"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(body)
                ?.groupValues?.get(1)
                ?.replace("\\r\\n", "\n")?.replace("\\n", "\n")?.replace("\\\"", "\"")
                ?: ""
            AppVersionInfo(latestVersion = tag, downloadUrl = dlUrl, releaseNotes = releaseBody)
        } catch (_: Exception) { null }
    }

    /** Kullanıcının varsayılan tarayıcısında indirme sayfasını açar. */
    fun openDownloadPage(url: String) {
        openUrlInBrowser(url)
    }

    private fun resolveAppExecutableCandidates(): List<String> {
        val list = mutableListOf<String>()
        val jpackagePath = System.getProperty("jpackage.app-path")
        if (!jpackagePath.isNullOrBlank()) list += jpackagePath
        val local = System.getenv("LOCALAPPDATA").orEmpty()
        if (local.isNotBlank()) {
            list += File(local, "Furcord\\Furcord.exe").absolutePath
            list += File(local, "Programs\\Furcord\\Furcord.exe").absolutePath
        }
        return list.distinct()
    }

    /**
     * latest > current ise true döner.
     * Semver karşılaştırması: "1.2.0" vs "1.1.5"
     */
    fun isNewerVersion(latest: String, current: String = currentVersion): Boolean {
        val lParts = latest.split(".").mapNotNull { it.toIntOrNull() }
        val cParts = current.split(".").mapNotNull { it.toIntOrNull() }
        val len = maxOf(lParts.size, cParts.size)
        for (i in 0 until len) {
            val l = lParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    /**
     * Güncelleme dosyasını indirir (masaüstünde %TEMP%, Android'de FileProvider uyumlu appDataDir/updates).
     * onProgress: 0f..1f arası indirme ilerlemesi. Başarısızsa null döner.
     */
    suspend fun downloadInstaller(
        downloadUrl: String,
        onProgress: (Float) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        try {
            val ext = when {
                downloadUrl.endsWith(".apk", ignoreCase = true) -> ".apk"
                downloadUrl.endsWith(".msi", ignoreCase = true) -> ".msi"
                else -> ".exe"
            }
            val destFile = if (isDesktopPlatform) {
                File(System.getProperty("java.io.tmpdir"), "Furcord-update$ext")
            } else {
                val dir = File(appDataDir(), "updates").apply { mkdirs() }
                File(dir, "Furcord-update$ext")
            }
            val partFile = File(destFile.parentFile, destFile.name + ".part")
            val resp = PlatformHttp.send(
                "GET", downloadUrl, connectTimeoutSec = 30, timeoutSec = 180, followRedirects = true,
            )
            if (resp.statusCode !in 200..299) { resp.close(); return@withContext null }
            val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            resp.body.use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (contentLength > 0) {
                            onProgress(downloaded.toFloat() / contentLength.toFloat())
                        }
                    }
                }
            }
            if (!partFile.exists() || partFile.length() <= 0L) {
                partFile.delete()
                return@withContext null
            }
            destFile.delete()
            if (!partFile.renameTo(destFile)) {
                partFile.copyTo(destFile, overwrite = true)
                partFile.delete()
            }
            onProgress(1f)
            destFile
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Masaüstü MSI güncellemesini bağımsız süreçte kurup kurulum biter bitmez uygulamayı yeniden açar.
     *
     * Önceki sürümde `msiexec` uygulama içinden beklenirken Windows Installer açık olan `Furcord.exe`
     * sürecini dosya kilidi nedeniyle sonlandırıyor ve `restartApp()` satırına hiç ulaşılamıyordu.
     * Bu yöntemde dış VBScript önce Furcord'un kapanmasını bekler, `msiexec /quiet /norestart` bitene
     * kadar bekler ve hemen ardından yeni `Furcord.exe`'yi başlatır.
     */
    suspend fun installMsiAndRestart(file: File): Boolean = withContext(Dispatchers.IO) {
        try {
            val candidates = resolveAppExecutableCandidates()
            val vbs = File(System.getProperty("java.io.tmpdir"), "furcord_update_restart.vbs")
            fun escVbs(s: String) = s.replace("\"", "\"\"")
            vbs.writeText(buildString {
                appendLine("On Error Resume Next")
                appendLine("Set wsh = CreateObject(\"WScript.Shell\")")
                appendLine("Set fso = CreateObject(\"Scripting.FileSystemObject\")")
                // Eski Furcord sürecinin tamamen kapanıp dosya kilitlerini bırakması için kısa bekleme
                appendLine("WScript.Sleep 1200")
                appendLine("msiCmd = \"msiexec.exe /i \"\"${escVbs(file.absolutePath)}\"\" /quiet /norestart\"")
                appendLine("rc = wsh.Run(msiCmd, 0, True)")
                appendLine("WScript.Sleep 500")
                appendLine("launched = False")
                for (exe in candidates) {
                    appendLine("If (Not launched) And fso.FileExists(\"${escVbs(exe)}\") Then")
                    appendLine("    wsh.Run \"\"\"${escVbs(exe)}\"\"\", 1, False")
                    appendLine("    launched = True")
                    appendLine("End If")
                }
            })
            ProcessBuilder("wscript.exe", "//b", "//nologo", vbs.absolutePath).start()
            // Hemen çık ki msiexec dosya kilidine takılmadan birkaç saniyede kurulumu bitirip uygulamayı açsın
            Thread {
                try { Thread.sleep(250) } catch (_: InterruptedException) {}
                kotlin.system.exitProcess(0)
            }.apply { isDaemon = false; start() }
            true
        } catch (_: Exception) {
            // Yedek: eski davranış
            val ok = installMsi(file)
            if (ok) restartApp()
            ok
        }
    }

    suspend fun installMsi(file: File): Boolean = withContext(Dispatchers.IO) {
        try {
            val process = ProcessBuilder(
                "msiexec", "/i", file.absolutePath,
                "/quiet", "/norestart"
            ).start()
            process.waitFor(10, TimeUnit.MINUTES)
            process.exitValue() == 0
        } catch (_: Exception) {
            false
        }
    }

    fun restartApp() {
        val candidates = resolveAppExecutableCandidates()
        val appExe = candidates.firstOrNull { File(it).exists() } ?: candidates.firstOrNull().orEmpty()
        if (appExe.isBlank()) kotlin.system.exitProcess(0)
        val vbs = File(System.getProperty("java.io.tmpdir"), "furcord_restart.vbs")
        val esc = appExe.replace("\"", "\"\"")
        vbs.writeText(buildString {
            appendLine("WScript.Sleep 800")
            appendLine("Set wsh = CreateObject(\"WScript.Shell\")")
            appendLine("If CreateObject(\"Scripting.FileSystemObject\").FileExists(\"$esc\") Then")
            appendLine("    wsh.Run \"\"\"$esc\"\"\", 1, False")
            appendLine("End If")
        })
        ProcessBuilder("wscript.exe", "//b", "//nologo", vbs.absolutePath).start()
        kotlin.system.exitProcess(0)
    }
}
