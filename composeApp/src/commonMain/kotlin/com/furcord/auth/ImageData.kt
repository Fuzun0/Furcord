package com.furcord.auth

/**
 * Görselleri Firebase Storage yerine doğrudan Firestore alanına (data URL) gömmek için yardımcılar.
 * Storage faturalandırması kapalı/kullanılamıyorken de çalışır.
 *
 * Firestore alan limiti ~1 MB olduğundan görseller küçültülüp sıkıştırılır.
 * Masaüstü: ImageIO/AWT. Android: BitmapFactory/Bitmap.compress.
 */
expect object ImageData {
    /**
     * Ham görsel baytlarını küçültüp `data:image/...;base64,...` biçimine çevirir.
     *
     * @param maxSide  En uzun kenarın üst sınırı (px)
     * @param maxBytes Üretilen görselin (base64 öncesi) hedef üst boyutu
     * @param square   true ise ortadan kare kırpar (sunucu ikonu için)
     */
    fun toDataUrl(raw: ByteArray, maxSide: Int, maxBytes: Int = 450_000, square: Boolean = false): String

    /** `data:` URL ise doğrudan çözer, değilse ağdan indirir. */
    fun loadBytes(url: String): ByteArray
}
