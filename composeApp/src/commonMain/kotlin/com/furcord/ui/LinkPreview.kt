package com.furcord.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furcord.auth.AppPrefs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

// ─────────────────────────────────────────────────────────────────────────────
//  Bağlantı önizleme (YouTube, X/Twitter, OpenGraph). Tamamen istemci tarafı; Firestore kullanmaz.
// ─────────────────────────────────────────────────────────────────────────────

enum class LinkKind { GENERIC, YOUTUBE, TWITTER }

data class LinkPreviewData(
    val url: String,
    val title: String,
    val description: String,
    val siteName: String,
    val thumbnailUrl: String,
    val kind: LinkKind,
)

private val URL_REGEX = Regex("""https?://[^\s<>"]+""")

/** Metindeki ilk http(s) bağlantısı (sondaki noktalama kırpılır). */
fun firstUrl(text: String): String? =
    URL_REGEX.find(text)?.value?.trimEnd('.', ',', ')', '!', '?', ';', ':')
        ?.takeIf { it.length > 10 && !it.contains("firebasestorage.googleapis.com") }

private fun openInBrowser(url: String) {
    runCatching {
        val d = java.awt.Desktop.getDesktop()
        if (java.awt.Desktop.isDesktopSupported() && d.isSupported(java.awt.Desktop.Action.BROWSE)) d.browse(URI(url))
    }
}

object LinkPreviewCache {
    private const val MAX_ENTRIES = 150
    private const val MAX_HTML = 256 * 1024
    private const val MAX_THUMB = 3 * 1024 * 1024
    private val NONE = LinkPreviewData("", "", "", "", "", LinkKind.GENERIC)

    private val mem = object : LinkedHashMap<String, LinkPreviewData>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LinkPreviewData>?) = size > MAX_ENTRIES
    }
    private val inflight = HashMap<String, CompletableDeferred<LinkPreviewData?>>()
    private val gate = Semaphore(3)

    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    /** Önbellekte sonuç varsa (null = henüz yok; başarısızlıklar da "yok" döner ama [isKnown] true olur). */
    fun peek(url: String): LinkPreviewData? = synchronized(mem) { mem[url] }?.takeIf { it !== NONE }
    fun isKnown(url: String): Boolean = synchronized(mem) { mem.containsKey(url) }

    suspend fun get(url: String): LinkPreviewData? {
        if (!AppPrefs.linkPreviewsEnabled) return null   // kapalıyken "yok" diye önbelleğe yazma
        synchronized(mem) { mem[url] }?.let { return it.takeIf { d -> d !== NONE } }
        var mine: CompletableDeferred<LinkPreviewData?>? = null
        val existing = synchronized(inflight) {
            inflight[url] ?: CompletableDeferred<LinkPreviewData?>().also { inflight[url] = it; mine = it }
        }
        if (mine == null) return existing.await()
        val result = try {
            gate.withPermit { withContext(Dispatchers.IO) { runCatching { fetch(url) }.getOrNull() } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            synchronized(inflight) { inflight.remove(url) }
            mine!!.complete(null)
            throw e
        }
        synchronized(mem) { mem[url] = result ?: NONE }
        synchronized(inflight) { inflight.remove(url) }
        mine!!.complete(result)
        return result
    }

    // ── Güvenlik ────────────────────────────────────────────────────────────
    private fun isSafe(uri: URI): Boolean {
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host ?: return false
        if (host.equals("localhost", true) || host.endsWith(".local", true) || host.endsWith(".internal", true)) return false
        return runCatching {
            InetAddress.getAllByName(host).none {
                it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress || it.isSiteLocalAddress ||
                    it.isMulticastAddress || (it.address.size == 16 && (it.address[0].toInt() and 0xFE) == 0xFC)
            }
        }.getOrDefault(false)
    }

    private fun request(uri: URI, accept: String): HttpRequest =
        HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(6))
            .header("User-Agent", "Mozilla/5.0 (compatible; Discordbot/2.0; +https://discordapp.com)")
            .header("Accept", accept).GET().build()

    /** Yönlendirmeleri elle (en çok 3) ve her adımda doğrulayarak izler. */
    private fun open(url: String, accept: String): HttpResponse<InputStream>? {
        var cur = URI(url)
        repeat(4) {
            if (!isSafe(cur)) return null
            val resp = client.send(request(cur, accept), HttpResponse.BodyHandlers.ofInputStream())
            val code = resp.statusCode()
            if (code in 300..399) {
                val loc = resp.headers().firstValue("Location").orElse(null) ?: return null
                runCatching { resp.body().close() }
                cur = cur.resolve(loc)
                return@repeat
            }
            if (code !in 200..299) { runCatching { resp.body().close() }; return null }
            return resp
        }
        return null
    }

    private fun readBounded(ins: InputStream, max: Int, stopAt: String? = null): ByteArray {
        ins.use {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (out.size() < max) {
                val n = it.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (stopAt != null && out.size() > 2048) {
                    val tail = String(buf, 0, n, Charsets.ISO_8859_1)
                    if (tail.contains(stopAt, ignoreCase = true)) break
                }
            }
            return out.toByteArray()
        }
    }

    private fun getText(url: String, accept: String = "application/json", max: Int = 128 * 1024): String? {
        val r = open(url, accept) ?: return null
        return String(readBounded(r.body(), max), Charsets.UTF_8)
    }

    // ── Çekme ───────────────────────────────────────────────────────────────
    private fun fetch(url: String): LinkPreviewData? {
        if (!AppPrefs.linkPreviewsEnabled) return null
        val uri = URI(url)
        if (!isSafe(uri)) return null
        val host = (uri.host ?: return null).lowercase().removePrefix("www.")
        val data = when {
            host == "youtu.be" || host.endsWith("youtube.com") -> fetchYoutube(url, host, uri)
            host == "twitter.com" || host == "x.com" || host.endsWith(".twitter.com") || host == "fxtwitter.com" || host == "vxtwitter.com" ->
                fetchTwitter(url, uri)
            else -> fetchOpenGraph(url, host)
        } ?: return null
        if (data.title.isBlank() && data.thumbnailUrl.isBlank()) return null
        if (data.thumbnailUrl.isNotBlank()) prefetchThumb(data.thumbnailUrl)
        return data
    }

    private fun prefetchThumb(url: String) {
        if (ImageCache.peek(url) != null) return
        runCatching {
            val r = open(url, "image/*") ?: return
            val ct = r.headers().firstValue("Content-Type").orElse("")
            if (ct.isNotEmpty() && !ct.startsWith("image/")) { r.body().close(); return }
            val len = r.headers().firstValueAsLong("Content-Length").orElse(0)
            if (len > MAX_THUMB) { r.body().close(); return }
            val bytes = readBounded(r.body(), MAX_THUMB)
            if (bytes.size >= MAX_THUMB) return
            ImageCache.put(url, loadImageBitmap(bytes.inputStream()))
        }
    }

    private val YT_ID = Regex("""(?:v=|youtu\.be/|/shorts/|/live/|/embed/)([A-Za-z0-9_-]{11})""")
    private fun fetchYoutube(url: String, host: String, uri: URI): LinkPreviewData? {
        val id = YT_ID.find(url)?.groupValues?.get(1) ?: return null
        var title = ""; var author = ""
        runCatching {
            val j = getText("https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode(url, "UTF-8"))
            if (j != null) { title = jsonField(j, "title"); author = jsonField(j, "author_name") }
        }
        return LinkPreviewData(url, title.ifBlank { "YouTube videosu" }.take(100), author, "YouTube",
            "https://i.ytimg.com/vi/$id/hqdefault.jpg", LinkKind.YOUTUBE)
    }

    private val TW_STATUS = Regex("""^/([A-Za-z0-9_]+)/status/(\d+)""")
    private fun fetchTwitter(url: String, uri: URI): LinkPreviewData? {
        val m = TW_STATUS.find(uri.path ?: "") ?: return null
        val user = m.groupValues[1]; val id = m.groupValues[2]
        runCatching {
            val canon = "https://twitter.com/$user/status/$id"
            val j = getText("https://publish.twitter.com/oembed?omit_script=1&url=" + URLEncoder.encode(canon, "UTF-8"))
            if (j != null) {
                val html = jsonField(j, "html")
                val p = Regex("""(?is)<p[^>]*>(.*?)</p>""").find(html)?.groupValues?.get(1) ?: ""
                val text = unescape(p.replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")).trim()
                val author = jsonField(j, "author_name")
                if (text.isNotBlank()) return LinkPreviewData(url, "$author (@$user)".take(100), text.take(280), "X", "", LinkKind.TWITTER)
            }
        }
        runCatching {
            val j = getText("https://api.fxtwitter.com/$user/status/$id")
            if (j != null) {
                val text = jsonField(j, "text")
                val photo = Regex(""""photos"\s*:\s*\[\s*\{[^}]*?"url"\s*:\s*"([^"]+)"""").find(j)?.groupValues?.get(1)?.replace("\\/", "/") ?: ""
                val name = jsonField(j, "name")
                if (text.isNotBlank()) return LinkPreviewData(url, "$name (@$user)".take(100), text.take(280), "X", photo, LinkKind.TWITTER)
            }
        }
        return null
    }

    private fun fetchOpenGraph(url: String, host: String): LinkPreviewData? {
        val r = open(url, "text/html,image/*;q=0.8") ?: return null
        val ct = r.headers().firstValue("Content-Type").orElse("").lowercase()
        if (ct.startsWith("image/")) {
            r.body().close()
            return LinkPreviewData(url, url.substringAfterLast('/').substringBefore('?').take(100), "", host, url, LinkKind.GENERIC)
        }
        if (!ct.contains("text/html") && !ct.contains("application/xhtml")) { r.body().close(); return null }
        val cs = Regex("charset=([\\w-]+)").find(ct)?.groupValues?.get(1)
            ?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
        val html = String(readBounded(r.body(), MAX_HTML, "</head>"), cs)
        val metas = HashMap<String, String>()
        for (tag in Regex("(?is)<meta\\s+[^>]*>").findAll(html)) {
            val t = tag.value
            val key = attr(t, "property") ?: attr(t, "name") ?: continue
            val content = attr(t, "content") ?: continue
            metas.putIfAbsent(key.lowercase(), content)
        }
        val title = metas["og:title"] ?: metas["twitter:title"]
            ?: Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1) ?: ""
        val desc = metas["og:description"] ?: metas["twitter:description"] ?: metas["description"] ?: ""
        val site = metas["og:site_name"] ?: host
        var img = metas["og:image"] ?: metas["og:image:url"] ?: metas["twitter:image"] ?: ""
        if (img.isNotBlank()) img = runCatching { URI(url).resolve(unescape(img).trim()).toString() }.getOrDefault("")
        val t = unescape(title).trim().replace(Regex("\\s+"), " ")
        if (t.isBlank() && img.isBlank()) return null
        return LinkPreviewData(url, t.take(100), unescape(desc).trim().take(200), unescape(site).take(40), img, LinkKind.GENERIC)
    }

    private fun attr(tag: String, name: String): String? {
        val m = Regex("""(?is)\b$name\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""").find(tag) ?: return null
        return m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
    }

    private fun jsonField(json: String, field: String): String {
        val m = Regex(""""$field"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(json) ?: return ""
        return unescapeJson(m.groupValues[1])
    }

    private fun unescapeJson(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n' -> { sb.append('\n'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'r' -> { i += 2 }
                    'u' -> if (i + 5 < s.length + 0 && i + 6 <= s.length) {
                        sb.append(s.substring(i + 2, i + 6).toIntOrNull(16)?.toChar() ?: '?'); i += 6
                    } else { i += 2 }
                    else -> { sb.append(n); i += 2 }
                }
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    private fun unescape(s: String): String {
        var r = Regex("&#x([0-9a-fA-F]+);").replace(s) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value }
        r = Regex("&#(\\d+);").replace(r) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
        return r.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&apos;", "'").replace("&nbsp;", " ").replace("&amp;", "&")
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  UI
// ─────────────────────────────────────────────────────────────────────────────

private val dismissedLinks = mutableStateListOf<String>()

@Composable
fun LinkPreviewCard(text: String, maxWidth: Dp = 420.dp, compact: Boolean = false) {
    val url = remember(text) { firstUrl(text) } ?: return
    if (url in dismissedLinks) return
    var data by remember(url) { mutableStateOf(LinkPreviewCache.peek(url)) }
    var enabled by remember { mutableStateOf(AppPrefs.linkPreviewsEnabled) }
    LaunchedEffect(url) {
        enabled = AppPrefs.linkPreviewsEnabled
        if (data == null && enabled && !LinkPreviewCache.isKnown(url)) {
            delay(250)
            data = LinkPreviewCache.get(url)
        }
    }
    val d = data ?: return
    if (!enabled) return
    val thumb = if (d.thumbnailUrl.isNotBlank()) rememberCachedImage(d.thumbnailUrl) else null

    Spacer(Modifier.height(4.dp))
    Row(
        Modifier.widthIn(max = maxWidth)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
            .background(AppColors.BgSidebar)
            .clickable { openInBrowser(d.url) }
            .handCursor()
            .height(IntrinsicSize.Min)
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(AppColors.Accent))
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (d.siteName.isNotBlank()) Text(d.siteName, fontSize = 11.sp, color = AppColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (d.title.isNotBlank()) Text(d.title, fontSize = if (compact) 13.sp else 14.sp, fontWeight = FontWeight.SemiBold,
                color = Color(0xFF8AB4FF), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (d.description.isNotBlank()) Text(d.description, fontSize = 12.sp, color = AppColors.TextSecondary,
                maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
            if (thumb != null) {
                Spacer(Modifier.height(3.dp))
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))) {
                    Image(thumb, d.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (d.kind == LinkKind.YOUTUBE) {
                        Box(Modifier.align(Alignment.Center).size(44.dp).clip(CircleShape).background(Color(0x99000000)),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PlayArrow, "Oynat", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Bağlantıları tıklanabilir ve altı çizili gösteren metin. */
@Composable
fun LinkifiedText(
    text: String,
    fontSize: TextUnit,
    color: Color,
    lineHeight: TextUnit = TextUnit.Unspecified,
    linkColor: Color = Color(0xFF8AB4FF),
) {
    if (!text.contains("http")) {
        Text(text, fontSize = fontSize, lineHeight = lineHeight, color = color)
        return
    }
    val annotated = remember(text, linkColor) {
        buildAnnotatedString {
            var last = 0
            for (m in URL_REGEX.findAll(text)) {
                val raw = m.value
                val trimmed = raw.trimEnd('.', ',', ')', '!', '?', ';', ':')
                append(text.substring(last, m.range.first))
                pushStringAnnotation("URL", trimmed)
                withStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)) { append(trimmed) }
                pop()
                append(raw.substring(trimmed.length))
                last = m.range.last + 1
            }
            append(text.substring(last))
        }
    }
    ClickableText(
        text = annotated,
        style = TextStyle(color = color, fontSize = fontSize, lineHeight = lineHeight),
        onClick = { off ->
            annotated.getStringAnnotations("URL", off, off).firstOrNull()?.let { openInBrowser(it.item) }
        },
    )
}
