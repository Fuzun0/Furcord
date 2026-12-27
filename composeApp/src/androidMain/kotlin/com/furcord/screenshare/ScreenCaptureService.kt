package com.furcord.screenshare

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder

/**
 * Ekran yayını sırasında çalışan ön plan servisi (foregroundServiceType=mediaProjection).
 * Android 10+ MediaProjection'ın ön plan servisi içinde alınmasını şart koşar; bildirimde "Durdur" eylemi vardır.
 */
class ScreenCaptureService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                AndroidScreenEngine.stop()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                promoteToForeground()
                running = true
                val code = intent.getIntExtra(EXTRA_CODE, 0)
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
                if (data == null) { fail(); return START_NOT_STICKY }
                val mp = runCatching {
                    (getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).getMediaProjection(code, data)
                }.getOrNull()
                if (mp == null || !AndroidScreenEngine.onProjectionReady(mp)) { fail(); return START_NOT_STICKY }
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun fail() {
        AndroidScreenEngine.onProjectionFailed()
        stopSelf()
    }

    private fun promoteToForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Ekran paylaşımı", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Ekran paylaşımı sürerken gösterilir" }
            )
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stopPi = PendingIntent.getService(
            this, 1, Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP), flags,
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)
        val openPi = open?.let { PendingIntent.getActivity(this, 2, it, flags) }

        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID)
                else @Suppress("DEPRECATION") Notification.Builder(this)
        b.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Ekranını paylaşıyorsun")
            .setContentText("Furcord ekranını sesli kanaldaki izleyicilere yayınlıyor")
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .apply { if (openPi != null) setContentIntent(openPi) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            b.addAction(Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "Paylaşımı durdur", stopPi,
            ).build())
        }
        val n = b.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    override fun onDestroy() {
        running = false
        // Servis dışarıdan (bildirim/sistem) kapanırsa yayın da biter
        if (AndroidScreenEngine.isActive) AndroidScreenEngine.stop()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.furcord.screenshare.START"
        const val ACTION_STOP = "com.furcord.screenshare.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL_ID = "furcord_screen_share"
        private const val NOTIF_ID = 4711
        @Volatile var running = false
    }
}
