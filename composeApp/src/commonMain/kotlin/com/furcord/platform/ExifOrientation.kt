package com.furcord.platform

/**
 * JPEG baytlarından EXIF Orientation (TIFF tag 0x0112) değerini okur (1..8; yoksa veya JPEG değilse 1).
 *
 * Mobil kameralar dikey çekilen fotoğrafları sensör yönünde (yatay) kaydedip EXIF Orientation = 6 (90° CW)
 * veya 8 (270° CW) yazar. Android BitmapFactory ve masaüstü ImageIO bu etiketi yok saydığından, hem yükleme
 * hem çözme aşamasında pikselleri düzeltmek için kullanılır.
 */
fun readJpegExifOrientation(bytes: ByteArray): Int {
    if (bytes.size < 14) return 1
    if ((bytes[0].toInt() and 0xFF) != 0xFF || (bytes[1].toInt() and 0xFF) != 0xD8) return 1
    var pos = 2
    while (pos + 4 <= bytes.size) {
        if ((bytes[pos].toInt() and 0xFF) != 0xFF) return 1
        val marker = bytes[pos + 1].toInt() and 0xFF
        pos += 2
        if (marker == 0xFF) { pos--; continue }
        if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) continue
        if (marker == 0xDA || marker == 0xD9) break // SOS veya EOI
        if (pos + 2 > bytes.size) break
        val segLen = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
        if (segLen < 2 || pos + segLen > bytes.size) break

        // APP1 (0xE1) ve "Exif\0\0" başlığı
        if (marker == 0xE1 && segLen >= 16 &&
            bytes[pos + 2] == 'E'.code.toByte() &&
            bytes[pos + 3] == 'x'.code.toByte() &&
            bytes[pos + 4] == 'i'.code.toByte() &&
            bytes[pos + 5] == 'f'.code.toByte() &&
            bytes[pos + 6] == 0.toByte() &&
            bytes[pos + 7] == 0.toByte()
        ) {
            val tiffStart = pos + 8
            val segEnd = pos + segLen
            val little = when {
                bytes[tiffStart] == 'I'.code.toByte() && bytes[tiffStart + 1] == 'I'.code.toByte() -> true
                bytes[tiffStart] == 'M'.code.toByte() && bytes[tiffStart + 1] == 'M'.code.toByte() -> false
                else -> return 1
            }
            fun u16(o: Int): Int {
                if (o + 2 > segEnd) return -1
                val b0 = bytes[o].toInt() and 0xFF
                val b1 = bytes[o + 1].toInt() and 0xFF
                return if (little) (b1 shl 8) or b0 else (b0 shl 8) or b1
            }
            fun u32(o: Int): Int {
                if (o + 4 > segEnd) return -1
                val b0 = bytes[o].toInt() and 0xFF
                val b1 = bytes[o + 1].toInt() and 0xFF
                val b2 = bytes[o + 2].toInt() and 0xFF
                val b3 = bytes[o + 3].toInt() and 0xFF
                return if (little) (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
                else (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
            }
            if (u16(tiffStart + 2) != 0x002A) return 1
            val ifdOffset = u32(tiffStart + 4)
            if (ifdOffset < 8) return 1
            var entryPos = tiffStart + ifdOffset
            val count = u16(entryPos)
            if (count <= 0) return 1
            entryPos += 2
            for (i in 0 until count) {
                if (entryPos + 12 > segEnd) break
                val tag = u16(entryPos)
                if (tag == 0x0112) {
                    val value = u16(entryPos + 8)
                    return if (value in 1..8) value else 1
                }
                entryPos += 12
            }
            return 1
        }
        pos += segLen
    }
    return 1
}
