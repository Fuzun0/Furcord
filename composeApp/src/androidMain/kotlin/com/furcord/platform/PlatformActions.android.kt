package com.furcord.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

actual fun copyToClipboard(text: String) {
    val cm = AppContext.app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Furcord", text))
}

actual fun readClipboardText(): String? = runCatching {
    val cm = AppContext.app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(AppContext.app)?.toString()
}.getOrNull()

actual fun openUrlInBrowser(url: String): Boolean = runCatching {
    val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    AppContext.app.startActivity(i)
    true
}.getOrDefault(false)

actual fun openFileExternally(file: File) {
    runCatching {
        val ctx = AppContext.app
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(i)
    }
}

actual fun moveToTrash(file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)

actual fun bringAppToFront() {
    runCatching {
        val ctx = AppContext.app
        val i = Intent(ctx, com.furcord.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        ctx.startActivity(i)
    }
}

actual fun appReturnLink(): String? =
    "furcord://auth-done"   // MainActivity manifest'te BROWSABLE olarak kayıtlı; her tarayıcıda çalışır

actual fun authSessionBegin() {
    runCatching {
        val i = Intent(AppContext.app, com.furcord.auth.AuthKeepAliveService::class.java)
        androidx.core.content.ContextCompat.startForegroundService(AppContext.app, i)
    }
}

actual fun authSessionEnd() {
    runCatching { AppContext.app.stopService(Intent(AppContext.app, com.furcord.auth.AuthKeepAliveService::class.java)) }
}

actual fun installApk(file: File): String? {
    val ctx = AppContext.app
    return try {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${ctx.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(settings)
            return "Güncellemeyi kurmak için açılan ayarlarda Furcord'a \"Bu kaynaktan izin ver\" (bilinmeyen uygulamaları yükleme) iznini verin, sonra geri dönüp Güncelle'ye tekrar basın."
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(i)
        null
    } catch (e: Exception) {
        "Kurulum başlatılamadı: ${e.message ?: "bilinmeyen hata"}"
    }
}
