package com.furcord.platform

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.furcord.auth.applyExifOrientation
import java.util.Base64

actual fun decodeBase64ToBitmap(base64: String): ImageBitmap? = try {
    val bytes = Base64.getDecoder().decode(base64)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        ?.applyExifOrientation(readJpegExifOrientation(bytes))
        ?.asImageBitmap()
} catch (_: Exception) { null }
