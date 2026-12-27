package com.furcord.platform

/**
 * Derleme zamanı gizli/yapılandırma değerleri (Google OAuth, LiveKit, relay).
 * Masaüstü: `-Dfurcord.<key>` JVM sistem özellikleri. Android: BuildConfig alanları.
 *
 * Anahtarlar: google.clientId, google.clientSecret, livekit.url, livekit.apiKey, livekit.apiSecret,
 *             relay.host, relay.port
 */
expect object PlatformConfig {
    fun get(key: String): String?
}
