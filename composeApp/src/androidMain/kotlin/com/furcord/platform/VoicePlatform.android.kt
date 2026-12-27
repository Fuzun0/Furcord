package com.furcord.platform

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.furcord.voice.VoiceService

actual object VoicePlatform {
    @Volatile private var serviceUp = false

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(AppContext.app, p) == PackageManager.PERMISSION_GRANTED

    private fun toast(msg: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(AppContext.app, msg, Toast.LENGTH_LONG).show() }
    }

    actual suspend fun prepare(): String? {
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            val ok = ActivityBridge.requestPermission(Manifest.permission.RECORD_AUDIO)
            if (!ok) {
                val msg = "Ses kanalına katılmak için mikrofon izni gerekli. Ayarlar → Uygulamalar → Furcord → İzinler'den verebilirsin."
                toast(msg)
                return msg
            }
        }
        // Bildirim izni (Android 13+): reddedilse de servis çalışır, yalnızca bildirim görünmez.
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            runCatching { ActivityBridge.requestPermission(Manifest.permission.POST_NOTIFICATIONS) }
        }
        return null
    }

    actual fun onJoined(channelLabel: String) {
        runCatching {
            val i = Intent(AppContext.app, VoiceService::class.java).putExtra(VoiceService.EXTRA_LABEL, channelLabel)
            ContextCompat.startForegroundService(AppContext.app, i)
            serviceUp = true
        }
    }

    actual fun onLeft() {
        if (!serviceUp) return
        serviceUp = false
        runCatching { AppContext.app.stopService(Intent(AppContext.app, VoiceService::class.java)) }
    }
}
