package com.furcord.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import java.io.InputStream

/** Skia Image.makeFromEncoded JPEG EXIF Orientation etiketini otomatik olarak uygular. */
actual fun decodeImageBitmap(input: InputStream): ImageBitmap =
    SkiaImage.makeFromEncoded(input.readBytes()).toComposeImageBitmap()

/** GIF karelerini tek tek çözer; tek kareliyse null döner (statik yol kullanılır). */
actual fun decodeAnimatedGif(bytes: ByteArray): Pair<List<ImageBitmap>, List<Int>>? {
    val codec = Codec.makeFromData(Data.makeFromBytes(bytes))
    try {
        val n = codec.frameCount
        if (n <= 1) return null
        val w = codec.width
        val h = codec.height
        val perFrame = w.toLong() * h * 4
        val maxFrames = (160L * 1024 * 1024 / perFrame).toInt().coerceIn(1, n)
        val infos = codec.framesInfo
        val bitmaps = ArrayList<Bitmap>(maxFrames)
        for (i in 0 until maxFrames) {
            val prior = infos[i].requiredFrame
            val bmp = if (prior in 0 until bitmaps.size) bitmaps[prior].makeClone()
            else Bitmap().apply { allocPixels(ImageInfo.makeN32Premul(w, h)) }
            if (prior in 0 until bitmaps.size) codec.readPixels(bmp, i, prior) else codec.readPixels(bmp, i)
            bitmaps += bmp
        }
        val frames = bitmaps.map { it.asComposeImageBitmap() }
        val durs = (0 until maxFrames).map { i -> infos[i].duration.let { if (it <= 10) 100 else it } }
        return frames to durs
    } finally {
        codec.close()
    }
}
