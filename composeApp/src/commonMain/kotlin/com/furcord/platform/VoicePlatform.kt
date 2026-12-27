package com.furcord.platform

/**
 * Ses kanalı yaşam döngüsünün platforma özgü kısmı.
 * Masaüstü: hiçbir şey yapmaz. Android: mikrofon/bildirim izni, ön plan servisi (ekran kapalıyken de çalışsın),
 * ses odağı ve wake lock.
 */
expect object VoicePlatform {
    /** Kanala girmeden önce çağrılır (izinler). Hata varsa kullanıcıya gösterilecek mesaj, yoksa null. */
    suspend fun prepare(): String?

    /** Ses motoru başarıyla açıldıktan sonra çağrılır. [channelLabel] bildirimde gösterilir. */
    fun onJoined(channelLabel: String)

    /** Ses motoru durduğunda çağrılır (birden çok kez çağrılabilir; idempotent olmalı). */
    fun onLeft()
}
