package com.furcord.platform

actual object VoicePlatform {
    actual suspend fun prepare(): String? = null
    actual fun onJoined(channelLabel: String) = Unit
    actual fun onLeft() = Unit
}
