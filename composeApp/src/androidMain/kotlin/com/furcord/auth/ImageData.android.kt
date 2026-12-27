package com.furcord.auth

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.furcord.platform.readJpegExifOrientation
import java.io.ByteArrayOutputStream
import java.util.Base64

internal fun Bitmap.applyExifOrientation(orientation: Int): Bitmap {
    if (orientation <= 1 || orientation > 8) return this
    val m = Matrix()
    when (orientation) {
        2 -> m.setScale(-1f, 1f)
        3 -> m.setRotate(180f)
        4 -> { m.setRotate(180f); m.postScale(-1f, 1f) }
        5 -> { m.setRotate(90f); m.postScale(-1f, 1f) }
        6 -> m.setRotate(90f)
        7 -> { m.setRotate(-90f); m.postScale(-1f, 1f) }
        8 -> m.setRotate(-90f)
    }
    return runCatching { Bitmap.createBitmap(this, 0, 0, width, height, m, true) }.getOrDefault(this)
}

actual object ImageData {

    actual fun toDataUrl(raw: ByteArray, maxSide: Int, maxBytes: Int, square: Boolean): String {
        // Önce yalnızca boyutları oku, sonra bellek dostu örnekleyerek çöz.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0)
            throw Exception("Görsel okunamadı. Desteklenen biçimler: JPG, PNG, GIF.")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide * 2) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw Exception("Görsel okunamadı. Desteklenen biçimler: JPG, PNG, GIF.")
        val original = decoded.applyExifOrientation(readJpegExifOrientation(raw))

        var img = original
        if (square) {
            val side = minOf(img.width, img.height)
            img = Bitmap.createBitmap(img, (img.width - side) / 2, (img.height - side) / 2, side, side)
        }
        var scaled = scale(img, maxSide)

        // Saydam PNG (ikon vb.) → PNG tut; diğerleri JPEG
        if (scaled.hasAlpha() && square) {
            val png = encode(scaled, Bitmap.CompressFormat.PNG, 100)
            if (png.size <= maxBytes) return "data:image/png;base64," + Base64.getEncoder().encodeToString(png)
        }

        var quality = 0.85f
        var side = maxSide
        while (true) {
            val jpg = encode(flatten(scaled), Bitmap.CompressFormat.JPEG, (quality * 100).toInt())
            if (jpg.size <= maxBytes || (quality <= 0.4f && side <= 256)) {
                return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpg)
            }
            if (quality > 0.5f) {
                quality -= 0.15f
            } else {
                side = (side * 0.8f).toInt().coerceAtLeast(256)
                scaled = scale(img, side)
                quality = 0.7f
            }
        }
    }

    actual fun loadBytes(url: String): ByteArray {
        if (url.startsWith("data:")) {
            val comma = url.indexOf(',')
            if (comma < 0) throw Exception("Geçersiz data URL")
            return Base64.getDecoder().decode(url.substring(comma + 1))
        }
        return java.net.URI.create(url).toURL().readBytes()
    }

    private fun scale(src: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxSide) return src
        val ratio = maxSide.toDouble() / longest
        return Bitmap.createScaledBitmap(
            src, (src.width * ratio).toInt().coerceAtLeast(1), (src.height * ratio).toInt().coerceAtLeast(1), true,
        )
    }

    /** JPEG alfa kanalını desteklemez → koyu zemine çiz (masaüstüyle aynı renk). */
    private fun flatten(img: Bitmap): Bitmap {
        if (!img.hasAlpha()) return img
        val out = Bitmap.createBitmap(img.width, img.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.rgb(0x1E, 0x1F, 0x24))
        c.drawBitmap(img, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun encode(img: Bitmap, fmt: Bitmap.CompressFormat, quality: Int): ByteArray {
        val bos = ByteArrayOutputStream()
        img.compress(fmt, quality, bos)
        return bos.toByteArray()
    }
}
