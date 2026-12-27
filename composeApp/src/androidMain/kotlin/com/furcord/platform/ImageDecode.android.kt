package com.furcord.platform

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.furcord.auth.applyExifOrientation
import java.io.InputStream

actual fun decodeImageBitmap(input: InputStream): ImageBitmap {
    val bytes = input.readBytes()
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Görsel çözülemedi")
    return bmp.applyExifOrientation(readJpegExifOrientation(bytes)).asImageBitmap()
}

// TODO(phase B+): animasyonlu GIF karelerini ImageDecoder/Movie ile çöz. Şimdilik statik ilk kare.
actual fun decodeAnimatedGif(bytes: ByteArray): Pair<List<ImageBitmap>, List<Int>>? = null
