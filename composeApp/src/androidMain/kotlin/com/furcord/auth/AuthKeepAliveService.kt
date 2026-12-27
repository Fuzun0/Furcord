package com.furcord.auth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Google girişi için tarayıcıya gidilirken süreci canlı tutan kısa ömürlü ön plan servisi:
 * 127.0.0.1:8085 dinleyicisi kullanıcı dönene kadar açık kalır. Giriş bitince/iptalinde durdurulur;
 * ne olursa olsun 4 dk sonra kendini kapatır.
 */
class AuthKeepAliveService : Service() {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Giriş", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this))
            .setContentTitle("Furcord")
            .setContentText("Google girişi bekleniyor…")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setOngoing(true)
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(NOTIF_ID, n)
        }.onFailure { stopSelf(); return START_NOT_STICKY }
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ stopSelf() }, 240_000)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "furcord_auth"
        const val NOTIF_ID = 4107
    }
}
