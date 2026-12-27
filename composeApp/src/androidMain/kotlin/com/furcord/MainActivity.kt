package com.furcord

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Color
import com.furcord.platform.ActivityBridge

class MainActivity : ComponentActivity() {

    // Launcher'lar STARTED durumundan önce (onCreate) kaydedilmek zorunda.
    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        ActivityBridge.onDocumentPicked(uri)
    }

    private val requestPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        ActivityBridge.onPermissionResult(granted)
    }

    private val startForResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ActivityBridge.onActivityResult(r)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        ActivityBridge.activity = this
        ActivityBridge.launchOpenDocument = { mimes -> openDocument.launch(mimes) }
        ActivityBridge.launchPermission = { perm -> requestPermission.launch(perm) }
        ActivityBridge.launchActivityForResult = { intent -> startForResult.launch(intent) }
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) requestPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        setContent { App() }
    }

    // Ön plan/arka plan: yoklama döngüleri arka planda seyrelsin (pencere odağı Android'de diyaloglarla da kaybolur)
    override fun onStart() {
        super.onStart()
        com.furcord.platform.AppLifecycle.foreground = true
    }

    override fun onStop() {
        super.onStop()
        com.furcord.platform.AppLifecycle.foreground = false
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // Bildirime tıklandı: son DM bildirimiyse o sohbeti aç
        if (intent.getBooleanExtra(com.furcord.platform.AndroidNotifier.EXTRA_FROM_NOTIFICATION, false)) com.furcord.ui.Notifier.onActivated()
    }

    // Yayın izlerken uygulamadan çıkınca Picture-in-Picture'a geç (Android 12+ otomatik, öncesi burada)
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        com.furcord.screenshare.AndroidPip.onUserLeaveHint()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        com.furcord.screenshare.AndroidPip.inPip.value = isInPictureInPictureMode
    }

    override fun onDestroy() {
        if (ActivityBridge.activity === this) {
            ActivityBridge.activity = null
            ActivityBridge.launchOpenDocument = null
            ActivityBridge.launchPermission = null
            ActivityBridge.launchActivityForResult = null
        }
        super.onDestroy()
    }
}
