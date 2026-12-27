package com.furcord.screenshare

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

private val Accent = Color(0xFF5865F2)
private val Tint = Color(0xFFE3E5E8)

/**
 * Yayın karesini çizen yüzey: sığdır (letterbox), iki parmakla yakınlaştır/kaydır, çift dokun = 2× / sıfırla, tek dokun = [onTap].
 * Kare yalnızca çizim aşamasında okunur (her karede yeniden kompozisyon olmaz).
 */
@Composable
internal fun ZoomableFrame(frameFlow: StateFlow<ImageBitmap?>, modifier: Modifier = Modifier, onTap: () -> Unit = {}) {
    val frameState = frameFlow.collectAsState()
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier
            .clipToBounds()
            .onSizeChanged { size = it; AndroidScreenEngine.setViewSize(it.width, it.height) }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { if (scale > 1.05f) { scale = 1f; offset = Offset.Zero } else scale = 2f },
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val ns = (scale * zoom).coerceIn(1f, 5f)
                    val maxX = size.width * (ns - 1f) / 2f
                    val maxY = size.height * (ns - 1f) / 2f
                    offset = Offset((offset.x + pan.x).coerceIn(-maxX, maxX), (offset.y + pan.y).coerceIn(-maxY, maxY))
                    scale = ns
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }
    ) {
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val img = frameState.value ?: return@drawBehind
                val iw = img.width.toFloat(); val ih = img.height.toFloat()
                if (iw <= 0f || ih <= 0f || size.width <= 0f || size.height <= 0f) return@drawBehind
                val s = minOf(this.size.width / iw, this.size.height / ih)
                val dw = (iw * s).toInt().coerceAtLeast(1)
                val dh = (ih * s).toInt().coerceAtLeast(1)
                drawImage(
                    image = img,
                    dstOffset = IntOffset(((this.size.width - dw) / 2).toInt(), ((this.size.height - dh) / 2).toInt()),
                    dstSize = IntSize(dw, dh),
                    filterQuality = FilterQuality.Low,
                )
            },
        )
    }
}

/**
 * Mobil oynatıcı: kare yüzeyi + dokununca açılan üst/alt kontrol çubukları.
 * Alt çubuk: oynat/duraklat · ses · çözünürlük · Director Cut · PiP · tam ekran (+ [extraActions]).
 * Yayıncı önizlemesinde (isSelfView) kalite menüsü yayın kalitesidir ve "Durdur" düğmesi bulunur.
 */
@Composable
internal fun MobilePlayer(
    isSelfView:         Boolean,
    peerVolume:         Float,
    onVolumeChange:     (Float) -> Unit,
    onDismiss:          () -> Unit,
    onStopBroadcast:    () -> Unit,
    isFullscreen:       Boolean,
    onToggleFullscreen: (() -> Unit)?,
    modifier:           Modifier = Modifier,
    extraActions:       @Composable RowScope.() -> Unit = {},
) {
    val frameFlow = if (isSelfView) AndroidScreenEngine.localFrame else AndroidScreenEngine.receiverFrame
    val frameState = frameFlow.collectAsState()
    val hasFrame by remember(frameState) { derivedStateOf { frameState.value != null } }
    val inPip by AndroidPip.inPip.collectAsState()
    val paused by AndroidScreenEngine.paused.collectAsState()
    val currentQuality by AndroidScreenEngine.quality.collectAsState()
    val viewerHeight by AndroidScreenEngine.viewerMaxHeight.collectAsState()

    var controls by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableStateOf(0L) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(controls, lastTouch, menu) {
        if (controls && !menu && hasFrame) { delay(3_500); controls = false }
    }
    val showControls = (controls || !hasFrame || menu) && !inPip

    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        ZoomableFrame(frameFlow, Modifier.fillMaxSize(), onTap = { controls = !controls; lastTouch = System.nanoTime() })

        if (!hasFrame) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
                if (!inPip) Text(
                    if (isSelfView) "Ekran önizlemesi başlatılıyor…" else "Yayın bekleniyor…",
                    color = Color(0xFFB5BAC1), fontSize = 13.sp,
                )
            }
        }

        if (showControls) {
            // ── Üst çubuk ──
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(
                        if (isSelfView) "CANLI" else if (paused) "DURAKLATILDI" else "İZLİYORSUN",
                        color = if (isSelfView) Color(0xFFED4245) else Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.Close, if (isSelfView) "Önizlemeyi kapat" else "İzlemeyi durdur", tint = Color.White)
                }
            }

            // ── Alt çubuk ──
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isSelfView) {
                    IconButton(onClick = { AndroidScreenEngine.setPaused(!paused); lastTouch = System.nanoTime() }, modifier = Modifier.size(44.dp)) {
                        Icon(if (paused) Icons.Default.PlayArrow else Icons.Default.Pause, if (paused) "Oynat" else "Duraklat", tint = Tint)
                    }
                }
                var lastNonZero by remember { mutableFloatStateOf(1f) }
                if (peerVolume > 0f) lastNonZero = peerVolume
                IconButton(onClick = { onVolumeChange(if (peerVolume == 0f) lastNonZero else 0f); lastTouch = System.nanoTime() }, modifier = Modifier.size(44.dp)) {
                    Icon(
                        when {
                            peerVolume == 0f  -> Icons.Default.VolumeOff
                            peerVolume < 0.5f -> Icons.Default.VolumeDown
                            else              -> Icons.Default.VolumeUp
                        },
                        "Ses", tint = Tint,
                    )
                }
                Slider(
                    value = peerVolume,
                    onValueChange = { onVolumeChange(it); lastTouch = System.nanoTime() },
                    valueRange = 0f..2f,
                    modifier = Modifier.weight(1f).widthIn(min = 56.dp).height(32.dp),
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = Color(0xFF4E5058)),
                )
                // Çözünürlük: yayıncıda yayın kalitesi, izleyicide kendine özel izleme çözünürlüğü
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Default.Settings, "Çözünürlük", tint = Tint)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (isSelfView) {
                            StreamQuality.entries.forEach { q ->
                                DropdownMenuItem(
                                    text = { Text("${q.label}  ·  ${q.desc}", color = if (currentQuality == q) Accent else Color.Unspecified) },
                                    onClick = { AndroidScreenEngine.setQuality(q); menu = false },
                                )
                            }
                        } else {
                            listOf(0 to "Otomatik (kaynak)", 1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p").forEach { (h, label) ->
                                DropdownMenuItem(
                                    text = { Text(label, color = if (viewerHeight == h) Accent else Color.Unspecified) },
                                    onClick = { AndroidScreenEngine.setViewerMaxHeight(h); menu = false },
                                )
                            }
                        }
                    }
                }
                if (!isSelfView) DirectorCutButton(size = 44.dp, tint = Tint)
                extraActions()
                if (!isSelfView && AndroidPip.isSupported) {
                    IconButton(onClick = { AndroidPip.enter() }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Default.PictureInPictureAlt, "Küçük pencere (PiP)", tint = Tint)
                    }
                }
                if (onToggleFullscreen != null) {
                    IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(44.dp)) {
                        Icon(if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            if (isFullscreen) "Küçült" else "Tam ekran", tint = Tint)
                    }
                }
                if (isSelfView) {
                    FilledTonalButton(
                        onClick = onStopBroadcast,
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFF3A2022), contentColor = Color(0xFFED4245)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) { Text("Durdur", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}
