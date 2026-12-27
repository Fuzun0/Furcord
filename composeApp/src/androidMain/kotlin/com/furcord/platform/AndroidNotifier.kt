package com.furcord.platform

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.furcord.MainActivity
import com.furcord.ui.Notifier
import java.util.concurrent.atomic.AtomicInteger

/** Common [Notifier.sink] köprüsü: DM / bahsetme / yayın isteği için sistem bildirimleri. */
object AndroidNotifier {
    const val EXTRA_FROM_NOTIFICATION = "furcord_from_notification"
    private const val CHANNEL = "messages"
    private const val CHANNEL_SILENT = "messages_silent"
    private val ids = AtomicInteger(5000)

    fun install(app: Application) {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Mesajlar ve bildirimler", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Özel mesajlar, bahsetmeler ve yayın istekleri"
                    enableVibration(true)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_SILENT, "Sessiz bildirimler", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Bildirim sesleri kapatıldığında kullanılır"
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
        Notifier.sink = { title, body -> show(app, nm, title, body) }
    }

    private fun show(app: Application, nm: NotificationManager, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val silent = com.furcord.auth.AppPrefs.muteNotificationSounds || com.furcord.auth.AppPrefs.notificationVolume <= 0.01f
        val ch = if (silent) CHANNEL_SILENT else CHANNEL
        val intent = Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(EXTRA_FROM_NOTIFICATION, true)
        val pi = PendingIntent.getActivity(app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(app, ch)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(ids.incrementAndGet(), n) }
    }
}
