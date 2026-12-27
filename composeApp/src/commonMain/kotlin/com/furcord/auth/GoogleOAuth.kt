package com.furcord.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import kotlin.random.Random

/**
 * Google OAuth2 PKCE flow for the Desktop app.
 *
 * How to get the Client ID:
 *  1. Firebase Console → Authentication → Sign-in method → Google
 *  2. "Web SDK yapılandırması" bölümünü genişlet → "Web istemci kimliği"ni kopyala
 *     (formatı: <sayılar>-<hash>.apps.googleusercontent.com)
 *  3. Aşağıdaki GOOGLE_CLIENT_ID sabitini bu değerle değiştir.
 *
 *  Ayrıca Google Cloud Console → APIs & Services → Credentials →
 *  ilgili OAuth istemcisi → "Yetkili yeniden yönlendirme URI'leri" bölümüne
 *  http://127.0.0.1 eklemen gerekebilir (tüm portlara izin verir).
 */

object GoogleOAuth {

    private const val AUTH_URL  = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val TOKEN_URL = "https://oauth2.googleapis.com/token"

    private fun clientId(): String =
        com.furcord.platform.PlatformConfig.get("google.clientId")
            ?: System.getenv("FURCORD_GOOGLE_CLIENT_ID")
            ?: throw IllegalStateException(
                "Google Client ID yapılandırması eksik. " +
                "Lütfen GitHub Releases'tan güncel sürümü indirin."
            )

    private fun clientSecret(): String =
        com.furcord.platform.PlatformConfig.get("google.clientSecret")
            ?: System.getenv("FURCORD_GOOGLE_CLIENT_SECRET")
            ?: throw IllegalStateException(
                "Google Client Secret yapılandırması eksik. " +
                "Lütfen GitHub Releases'tan güncel sürümü indirin."
            )

    /**
     * Runs the full PKCE flow:
     *  1. Opens a local HTTP server on a random port.
     *  2. Launches the browser to Google's auth page.
     *  3. Waits for the redirect carrying the auth code.
     *  4. Exchanges the code for a Google ID token.
     *  Returns the Google ID token string.
     */
    suspend fun getAccessToken(): String = withContext(Dispatchers.IO) {
        val clientId     = clientId()
        val clientSecret = clientSecret()
        val port         = 8085   // sabit port – Google Console'a eklenmeli
        val server = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 4)
            }
        } catch (e: java.net.BindException) {
            throw Exception("Giriş için $port portu kullanımda. Uygulamayı kapatıp tekrar aç ve yeniden dene.")
        }
        // Sürücü korutin iptal edilirse (ekran yeniden oluşturma vb.) accept() beklemesi bitsin, port serbest kalsın
        val cancelHook = currentCoroutineContext()[Job]?.invokeOnCompletion { runCatching { server.close() } }
        // Android: tarayıcı gezisi boyunca süreç canlı kalsın (ön plan servisi)
        com.furcord.platform.authSessionBegin()
        try {
            server.use {
                val deadline    = System.currentTimeMillis() + 180_000L
                val redirectUri = "http://127.0.0.1:$port"
                val verifier    = randomBase64(32)
                val challenge   = sha256Base64(verifier)
                val state       = randomBase64(16)

                val authUrl = buildString {
                    append(AUTH_URL); append("?")
                    append(enc("client_id",             clientId))
                    append("&"); append(enc("redirect_uri",  redirectUri))
                    append("&response_type=code")
                    append("&scope=openid%20email%20profile")
                    append("&"); append(enc("code_challenge", challenge))
                    append("&code_challenge_method=S256")
                    append("&"); append(enc("state",          state))
                    append("&access_type=online")
                    append("&prompt=select_account")   // hesap seçimi/onayı her seferinde gösterilsin
                }

                // Cihazın varsayılan tarayıcısında aç (Android: ACTION_VIEW)
                if (!com.furcord.platform.openUrlInBrowser(authUrl)) throw IllegalStateException("Tarayıcı açılamadı.")

                // Google kodla geri yönlendirene kadar bekle (tarayıcı boş/favicon bağlantıları açabilir → döngü)
                var code: String? = null
                while (code == null) {
                    val remaining = (deadline - System.currentTimeMillis()).toInt()
                    if (remaining <= 0) throw Exception("Giriş zaman aşımına uğradı. Tekrar dene.")
                    server.soTimeout = remaining
                    val socket = try { server.accept() }
                    catch (e: java.net.SocketTimeoutException) { throw Exception("Giriş zaman aşımına uğradı. Tekrar dene.") }
                    catch (e: java.net.SocketException) {
                        currentCoroutineContext().ensureActive()
                        throw Exception("Giriş iptal edildi.")
                    }
                    code = socket.use { handleConnection(it, state) }
                }
                exchangeCodeForIdToken(code, verifier, redirectUri, clientId, clientSecret)
            }
        } finally {
            cancelHook?.dispose()
            com.furcord.platform.authSessionEnd()
        }
    }

    /** Tek bağlantıyı işler. Kod geldiyse döner, yok sayılacak istekse (favicon/boş) null; hata/iptalde istisna. */
    private fun handleConnection(socket: java.net.Socket, state: String): String? {
        socket.soTimeout = 5_000
        val firstLine = try { socket.inputStream.bufferedReader().readLine() } catch (_: Exception) { null } ?: return null
        if (!firstLine.contains("code=") && !firstLine.contains("error=")) {
            // favicon vb.: boş yanıtla geç, beklemeye devam
            runCatching {
                socket.outputStream.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                socket.outputStream.flush()
            }
            return null
        }
        val query  = firstLine.substringAfter("?", "").substringBefore(" HTTP")
        val params = query.split("&").filter { it.isNotEmpty() }.associate {
            it.substringBefore("=") to URLDecoder.decode(it.substringAfter("=", ""), "UTF-8")
        }
        val err = params["error"]
        val ok  = err == null && params["state"] == state && params["code"] != null

        // Android: tarayıcı sayfasından uygulamaya otomatik dönüş + yedek buton (furcord://auth-done; masaüstünde null)
        val back = com.furcord.platform.appReturnLink()?.let {
            val autoJump = if (ok) """<script>setTimeout(function(){window.location.replace("$it");},150);</script>""" else ""
            """$autoJump<p><a href="$it" style="display:inline-block;margin-top:12px;padding:14px 28px;border-radius:10px;background:#7c5cf6;color:#fff;text-decoration:none;font-size:18px">Furcord'a dön</a></p>"""
        } ?: ""
        val title = if (ok) "✅ Furcord giriş başarılı!" else "⚠️ Giriş tamamlanamadı"
        val hint  = if (ok) "Bu sekmeyi kapatabilirsiniz." else "Furcord'a dönüp tekrar deneyebilirsiniz."
        val html  = """
            <html><head><meta name="viewport" content="width=device-width, initial-scale=1"><meta charset="utf-8"></head><body style="font-family:sans-serif;text-align:center;padding:60px;background:#1e1e2e;color:#cdd6f4">
            <h2>$title</h2>
            <p style="color:#a6adc8">$hint</p>
            $back
            </body></html>
        """.trimIndent()
        val bytes = html.toByteArray(Charsets.UTF_8)
        val head  = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=UTF-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        socket.outputStream.write(head.toByteArray() + bytes)
        socket.outputStream.flush()
        // Android: tarayıcıdan uygulamayı ön plana getirmeyi dene (kısıtlanırsa sayfadaki bağlantı kalır)
        com.furcord.platform.bringAppToFront()

        if (err != null) {
            throw Exception(if (err == "access_denied") "Google girişi iptal edildi." else "Google girişi başarısız: $err")
        }
        if (params["state"] != state) throw Exception("Güvenlik hatası: state uyuşmuyor.")
        return params["code"] ?: throw Exception("Google'dan auth kodu alınamadı.")
    }

    private fun exchangeCodeForIdToken(
        code: String,
        verifier: String,
        redirectUri: String,
        clientId: String,
        clientSecret: String,
    ): String {
        val body = listOf(
            enc("code",          code),
            enc("client_id",     clientId),
            enc("client_secret", clientSecret),
            enc("redirect_uri",  redirectUri),
            "grant_type=authorization_code",
            enc("code_verifier", verifier),
        ).joinToString("&")

        val conn = URL(TOKEN_URL).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.connectTimeout = 15_000
        conn.readTimeout    = 15_000
        conn.doOutput = true
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

        val httpCode = conn.responseCode
        val text     = if (httpCode in 200..299)
            conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
        else
            conn.errorStream.bufferedReader(Charsets.UTF_8).readText()
                .also { throw Exception("Token alınamadı ($httpCode): $it") }

        return Regex(""""access_token"\s*:\s*"([^"]+)"""")
            .find(text)?.groupValues?.get(1)
            ?: throw Exception("Google access token bulunamadı.")
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun randomBase64(byteCount: Int): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(byteCount).also { Random.nextBytes(it) })

    private fun sha256Base64(input: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(
                MessageDigest.getInstance("SHA-256")
                    .digest(input.toByteArray(Charsets.US_ASCII))
            )

    private fun enc(key: String, value: String): String =
        "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
}
