package com.furcord.screenshare

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.os.Build
import android.util.Rational
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.furcord.platform.ActivityBridge
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Sistem Picture-in-Picture: bir yayın izlenirken kullanıcı uygulamadan çıkarsa Activity PiP'e geçer.
 * Android 12+ `setAutoEnterEnabled`, öncesinde `onUserLeaveHint` ile.
 */
object AndroidPip {
    /** Activity şu an PiP penceresinde mi (MainActivity günceller). */
    val inPip = MutableStateFlow(false)

    @Volatile private var watchers = 0

    private fun params(): PictureInPictureParams {
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setAutoEnterEnabled(watchers > 0)
            b.setSeamlessResizeEnabled(false)
        }
        return b.build()
    }

    private fun refresh() {
        val a = ActivityBridge.activity ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { a.setPictureInPictureParams(params()) }
    }

    /** Oynatıcı ekrandayken çağır; PiP'e otomatik geçişe izin verir. */
    fun register() { watchers++; refresh() }
    fun unregister() { watchers = (watchers - 1).coerceAtLeast(0); refresh() }

    fun onUserLeaveHint() {
        if (watchers <= 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.O || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
        enter()
    }

    /** Elle PiP'e geç (oynatıcıdaki düğme). */
    fun enter() {
        val a = ActivityBridge.activity ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { a.enterPictureInPictureMode(params()) }
    }

    val isSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            (ActivityBridge.activity?.packageManager?.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) == true)
}

/** Oynatıcı bileşimdeyken sistem PiP'ini etkinleştirir. */
@Composable
internal fun PipWhileWatching() {
    DisposableEffect(Unit) {
        AndroidPip.register()
        onDispose { AndroidPip.unregister() }
    }
}

/** Tam ekran oynatıcı: yatay yön kilidi + sistem çubuklarını gizleme. */
internal object PlayerWindow {
    fun setLandscape(enabled: Boolean) {
        ActivityBridge.activity?.requestedOrientation =
            if (enabled) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    fun immersive(window: Window?, on: Boolean) {
        val w = window ?: return
        val c = WindowCompat.getInsetsController(w, w.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) c.hide(WindowInsetsCompat.Type.systemBars()) else c.show(WindowInsetsCompat.Type.systemBars())
    }
}
