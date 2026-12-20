package com.furcord.platform

/** Platform-agnostic ses efekti çalma. */
expect object SoundEffect {
    /** Kullanıcı ses kanalına katıldığında çalınan yumuşak ding. */
    fun playJoin()
    /** Kullanıcı ses kanalından ayrıldığında çalınan yumuşak ding. */
    fun playLeave()
    /** Bildirim (yayın isteği vb.) sesi. */
    fun playNotify()
    /** Kısa (en çok ~3 sn) PCM WAV klibi çalar (özel giriş sesi). */
    fun playClip(wav: java.io.File)
}
