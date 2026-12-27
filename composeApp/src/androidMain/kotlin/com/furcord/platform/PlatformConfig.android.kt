package com.furcord.platform

import com.furcord.BuildConfig

actual object PlatformConfig {
    actual fun get(key: String): String? = when (key) {
        "google.clientId"     -> BuildConfig.GOOGLE_CLIENT_ID
        "google.clientSecret" -> BuildConfig.GOOGLE_CLIENT_SECRET
        "livekit.url"         -> BuildConfig.LIVEKIT_URL
        "livekit.apiKey"      -> BuildConfig.LIVEKIT_API_KEY
        "livekit.apiSecret"   -> BuildConfig.LIVEKIT_API_SECRET
        "relay.host"          -> BuildConfig.RELAY_HOST
        "relay.port"          -> BuildConfig.RELAY_PORT
        "app.version"         -> BuildConfig.VERSION_NAME
        else -> null
    }?.takeIf { it.isNotBlank() }
}
