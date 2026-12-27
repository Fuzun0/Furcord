package com.furcord.screenshare

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Android: "yüzen pencere" yerine sohbetli tam ekran oynatıcı (Dialog).
 *  • Dikey: üstte yayın (16:9), altta yayın sohbeti. Yatay/tam ekran: solda yayın, sağda sohbet paneli (gizlenebilir).
 *  • Tam ekran düğmesi etkinliği yatay yöne kilitler ve sistem çubuklarını gizler; geri tuşu izlemeyi bitirir.
 *  • Uygulamadan çıkınca sistem PiP'ine geçilir (bkz. [AndroidPip]); PiP'te yalnızca yayın kare gösterilir.
 * Yayıncı önizlemesi (isSelfView) için pencere açılmaz: kullanıcı kendi ekranındadır; durdurma bildirimden/uygulamadan yapılır.
 */
@Composable
actual fun PiPStreamWindow(
    isSelfView:        Boolean,
    startInFullscreen: Boolean,
    peerVolume:        Float,
    onVolumeChange:    (Float) -> Unit,
    onClose:           () -> Unit,
    chatPanel:         (@Composable () -> Unit)?,
) {
    if (isSelfView) return

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        var landscapeLock by remember { mutableStateOf(false) }
        var chatOpen by remember { mutableStateOf(true) }
        val inPip by AndroidPip.inPip.collectAsState()

        PipWhileWatching()
        DisposableEffect(landscapeLock, window) {
            PlayerWindow.setLandscape(landscapeLock)
            PlayerWindow.immersive(window, landscapeLock)
            onDispose { }
        }
        DisposableEffect(Unit) {
            onDispose { PlayerWindow.setLandscape(false); PlayerWindow.immersive(window, false) }
        }

        BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0B0C0E)).imePadding()) {
            val landscape = maxWidth > maxHeight
            val player: @Composable (Modifier) -> Unit = { m ->
                MobilePlayer(
                    isSelfView = false,
                    peerVolume = peerVolume,
                    onVolumeChange = onVolumeChange,
                    onDismiss = onClose,
                    onStopBroadcast = onClose,
                    isFullscreen = landscapeLock,
                    onToggleFullscreen = { landscapeLock = !landscapeLock },
                    modifier = m,
                    extraActions = {
                        if (landscape && chatPanel != null) {
                            IconButton(onClick = { chatOpen = !chatOpen }, modifier = Modifier.size(44.dp)) {
                                Icon(Icons.Default.Chat, if (chatOpen) "Sohbeti gizle" else "Sohbeti göster", tint = Color(0xFFE3E5E8))
                            }
                        }
                    },
                )
            }
            when {
                inPip -> player(Modifier.fillMaxSize())
                landscape -> Row(Modifier.fillMaxSize()) {
                    player(Modifier.weight(1f).fillMaxHeight())
                    if (chatPanel != null && chatOpen) {
                        Box(Modifier.width(320.dp).fillMaxHeight().navigationBarsPadding()) { chatPanel() }
                    }
                }
                else -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding()) {
                        player(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    }
                    if (chatPanel != null) {
                        Box(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding()) { chatPanel() }
                    }
                }
            }
        }
    }
}
