package com.furcord.auth

/** "Yazıyor..." göstergesi yardımcıları. Yazma en fazla ~4 sn'de bir yapılır. */
const val TYPING_DISPLAY_TTL_MS = 8_000L
const val TYPING_HOT_WINDOW_MS = 120_000L

class TypingThrottle(private val intervalMs: Long = 4_000L) {
    private var last = 0L

    /** Metin boş değilse ve son yazmadan beri yeterli süre geçtiyse true döner (ve zamanı kaydeder). */
    fun shouldSend(text: String): Boolean {
        if (text.isBlank()) return false
        val now = System.currentTimeMillis()
        if (now - last < intervalMs) return false
        last = now
        return true
    }

    fun reset() { last = 0L }
}

fun typingLabel(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> "${names[0]} yazıyor..."
    2 -> "${names[0]} ve ${names[1]} yazıyor..."
    3 -> "${names[0]}, ${names[1]} ve ${names[2]} yazıyor..."
    else -> "Birkaç kişi yazıyor..."
}
