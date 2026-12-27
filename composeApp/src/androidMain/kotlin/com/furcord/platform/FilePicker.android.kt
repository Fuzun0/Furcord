package com.furcord.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64

actual suspend fun pickFile(title: String, kind: PickKind): File? {
    val mimes = when (kind) {
        PickKind.Image -> arrayOf("image/*")
        PickKind.Audio -> arrayOf("audio/*")
        PickKind.Any -> arrayOf("*/*")
    }
    val uri = ActivityBridge.pickDocument(mimes) ?: return null
    return withContext(Dispatchers.IO) { copyToCache(uri) }
}

/** SAF içeriğini uygulama önbelleğine, orijinal ad/uzantıyla kopyalar. */
private fun copyToCache(uri: Uri): File? = runCatching {
    val ctx = AppContext.app
    var name = "dosya"
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0)?.let { n -> name = n }
    }
    name = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
    val dir = File(ctx.cacheDir, "picked").apply { mkdirs() }
    val out = File(dir, "${System.currentTimeMillis()}_$name")
    ctx.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { i.copyTo(it) } } ?: return@runCatching null
    out
}.getOrNull()

actual fun pickImageAsBase64(): String? {
    // Eski senkron arayüz: Android'de çağıran iş parçacığını bloklayarak seçtirir (IO iş parçacığından çağrılmalı).
    val file = kotlinx.coroutines.runBlocking { pickFile("Profil fotoğrafı seç", PickKind.Image) } ?: return null
    return runCatching {
        val src = BitmapFactory.decodeFile(file.absolutePath) ?: return null
        val out = Bitmap.createScaledBitmap(src, 128, 128, true)
        val baos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, 90, baos)
        Base64.getEncoder().encodeToString(baos.toByteArray())
    }.getOrNull()
}
