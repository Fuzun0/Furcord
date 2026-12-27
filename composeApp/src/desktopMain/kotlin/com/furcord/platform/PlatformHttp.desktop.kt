package com.furcord.platform

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

actual object PlatformHttp {
    private val clients = ConcurrentHashMap<Pair<Long, Boolean>, HttpClient>()

    private fun client(connectSec: Long, follow: Boolean): HttpClient =
        clients.getOrPut(connectSec to follow) {
            HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectSec))
                .apply { if (follow) followRedirects(HttpClient.Redirect.ALWAYS) }
                .build()
        }

    actual fun send(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
        connectTimeoutSec: Long,
        timeoutSec: Long,
        followRedirects: Boolean,
    ): HttpResult {
        val b = HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofSeconds(timeoutSec))
        headers.forEach { (k, v) -> b.header(k, v) }
        b.method(
            method,
            if (body != null) HttpRequest.BodyPublishers.ofByteArray(body) else HttpRequest.BodyPublishers.noBody(),
        )
        val resp = client(connectTimeoutSec, followRedirects).send(b.build(), HttpResponse.BodyHandlers.ofInputStream())
        return HttpResult(resp.statusCode(), resp.body()) { name -> resp.headers().firstValue(name).orElse(null) }
    }
}
