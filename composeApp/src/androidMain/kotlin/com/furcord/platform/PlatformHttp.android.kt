package com.furcord.platform

import java.net.HttpURLConnection
import java.net.URL

/** Android'de java.net.http yok → HttpURLConnection. */
actual object PlatformHttp {
    actual fun send(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
        connectTimeoutSec: Long,
        timeoutSec: Long,
        followRedirects: Boolean,
    ): HttpResult {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = (connectTimeoutSec * 1000).toInt()
        c.readTimeout = (timeoutSec * 1000).toInt()
        c.instanceFollowRedirects = followRedirects
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.doOutput = true
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val stream = (if (code >= 400) c.errorStream else c.inputStream) ?: java.io.ByteArrayInputStream(ByteArray(0))
        return HttpResult(code, stream) { name -> c.getHeaderField(name) }
    }
}
