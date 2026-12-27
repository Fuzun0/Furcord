package com.furcord.platform

import java.io.InputStream

/** Platformdan bağımsız HTTP yanıtı. [body] tüketildikten sonra kapatılmalı. */
class HttpResult(
    val statusCode: Int,
    val body: InputStream,
    private val headerLookup: (String) -> String?,
) {
    fun header(name: String): String? = headerLookup(name)
    fun text(): String = body.use { String(it.readBytes(), Charsets.UTF_8) }
    fun close() { runCatching { body.close() } }
}

/**
 * Basit HTTP istemcisi. Masaüstü: java.net.http (eski davranış aynen). Android: HttpURLConnection
 * (Android'de java.net.http yoktur).
 */
expect object PlatformHttp {
    fun send(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        connectTimeoutSec: Long = 15,
        timeoutSec: Long = 15,
        followRedirects: Boolean = false,
    ): HttpResult
}
