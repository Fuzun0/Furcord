package com.furcord.platform

import android.app.Activity
import android.app.Application
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Android'de uygulama Context'ini taşır (platform yardımcıları için). */
object AppContext {
    lateinit var app: Application
}

/**
 * MainActivity ↔ platform yardımcıları köprüsü: ActivityResult işlemleri (dosya seçici, izinler).
 * Sonraki fazlar (mikrofon izni, MediaProjection) aynı kaydı kullanır.
 */
object ActivityBridge {
    @Volatile var activity: Activity? = null
    @Volatile var launchOpenDocument: ((Array<String>) -> Unit)? = null
    @Volatile var launchPermission: ((String) -> Unit)? = null

    private var pendingDoc: CompletableDeferred<Uri?>? = null
    private var pendingPerm: CompletableDeferred<Boolean>? = null

    fun onDocumentPicked(uri: Uri?) { pendingDoc?.complete(uri); pendingDoc = null }
    fun onPermissionResult(granted: Boolean) { pendingPerm?.complete(granted); pendingPerm = null }

    /** SAF belge seçici; iptalde null. */
    suspend fun pickDocument(mimeTypes: Array<String>): Uri? {
        val launcher = launchOpenDocument ?: return null
        val d = CompletableDeferred<Uri?>()
        pendingDoc?.complete(null)
        pendingDoc = d
        withContext(Dispatchers.Main) { launcher(mimeTypes) }
        return d.await()
    }

    // ── Genel startActivityForResult (MediaProjection izni vb.) ──────────────
    @Volatile var launchActivityForResult: ((android.content.Intent) -> Unit)? = null
    private var pendingResult: CompletableDeferred<androidx.activity.result.ActivityResult?>? = null

    fun onActivityResult(result: androidx.activity.result.ActivityResult?) { pendingResult?.complete(result); pendingResult = null }

    /** Bir Intent'i başlatıp sonucunu bekler; Activity yoksa null. */
    suspend fun startActivityForResult(intent: android.content.Intent): androidx.activity.result.ActivityResult? {
        val launcher = launchActivityForResult ?: return null
        val d = CompletableDeferred<androidx.activity.result.ActivityResult?>()
        pendingResult?.complete(null)
        pendingResult = d
        withContext(Dispatchers.Main) { launcher(intent) }
        return d.await()
    }

    /** Çalışma zamanı izni ister (ör. RECORD_AUDIO); verildiyse true. */
    suspend fun requestPermission(permission: String): Boolean {
        val launcher = launchPermission ?: return false
        val d = CompletableDeferred<Boolean>()
        pendingPerm?.complete(false)
        pendingPerm = d
        withContext(Dispatchers.Main) { launcher(permission) }
        return d.await()
    }
}
