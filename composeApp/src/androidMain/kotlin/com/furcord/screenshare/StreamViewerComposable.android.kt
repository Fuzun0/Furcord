package com.furcord.screenshare

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Android: sunucu ekranına gömülü mobil oynatıcı. Tam ekran düğmesi [onTogglePiP]'i çağırır
 * (ServerDetailScreen → [PiPStreamWindow] = sohbetli tam ekran oynatıcı). Uygulamadan çıkınca sistem PiP'i devreye girer;
 * PiP penceresinde yalnızca yayın karesi gösterilir.
 */
@Composable
actual fun StreamViewerComposable(
    isSelfView:     Boolean,
    peerVolume:     Float,
    onVolumeChange: (Float) -> Unit,
    onStop:         () -> Unit,
    isPiPMode:      Boolean,
    onTogglePiP:    (() -> Unit)?,
    modifier:       Modifier,
) {
    if (!isSelfView) PipWhileWatching()
    val inPip by AndroidPip.inPip.collectAsState()

    MobilePlayer(
        isSelfView         = isSelfView,
        peerVolume         = peerVolume,
        onVolumeChange     = onVolumeChange,
        onDismiss          = onStop,
        onStopBroadcast    = onStop,
        isFullscreen       = false,
        onToggleFullscreen = onTogglePiP,
        modifier           = modifier,
    )

    // Sistem PiP'inde tüm uygulama küçülür; üstte yalnızca yayını gösteren tam pencere aç.
    if (inPip && !isSelfView) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnBackPress = false, dismissOnClickOutside = false),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                MobilePlayer(
                    isSelfView = false, peerVolume = peerVolume, onVolumeChange = onVolumeChange,
                    onDismiss = onStop, onStopBroadcast = onStop, isFullscreen = false, onToggleFullscreen = null,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
