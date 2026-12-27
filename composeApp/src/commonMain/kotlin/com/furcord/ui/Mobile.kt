package com.furcord.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Android (masaüstü olmayan) platformda true: dokunmatik davranışlar (uzun basma menüleri, bottom sheet'ler). */
val LocalIsMobile = staticCompositionLocalOf { false }

/** Android ve genişlik < 840dp: tek bölmeli (telefon) yerleşim. Tablet/geniş ekranda false → 2 bölmeli yerleşim. */
val LocalIsCompact = staticCompositionLocalOf { false }

/**
 * Mobil kabuk ↔ ekranlar arası küçük paylaşılan durum.
 * - [immersive]: tam ekran sohbet/ses ekranları alt gezinme çubuğunu gizler (anahtar başına bir bayrak).
 * - [drawerOpen]/[openDrawer]: sunucu çekmecesi.
 */
object MobileChrome {
    val immersive: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val hideNav: Boolean get() = immersive.values.any { it }
    var drawerOpen by mutableStateOf(false)
    var openDrawer: (() -> Unit)? = null
    /** Bildirim ekranı (sağ üst zil): sayı rozeti ve açma eylemi kabuk tarafından ayarlanır. */
    var notifCount by mutableIntStateOf(0)
    var openNotifications: (() -> Unit)? = null
    fun setImmersive(key: String, value: Boolean) { if (immersive[key] != value) immersive[key] = value }
}

/**
 * Sesli kanal durumunun mobil kabuğa yansıması (mini ses çubuğu). [com.furcord.ui.ServerDetailScreen]
 * yazar; kabuk okur. Eylemler ServerDetailScreen'in yerel durumunu çalıştırır.
 */
object MobileVoice {
    var connected by mutableStateOf(false)
    var serverId by mutableStateOf<String?>(null)
    var channelName by mutableStateOf("")
    var muted by mutableStateOf(false)
    var deafened by mutableStateOf(false)
    var sharing by mutableStateOf(false)
    var timer by mutableStateOf("")
    var error by mutableStateOf("")

    var toggleMute: (() -> Unit)? = null
    var toggleDeafen: (() -> Unit)? = null
    var toggleShare: (() -> Unit)? = null
    var disconnect: (() -> Unit)? = null

    /** Mini çubuk "genişlet"e basınca artar; ilgili sunucu ekranı ses bölmesini açar. */
    var openRequest by mutableIntStateOf(0)

    fun clear() {
        connected = false; serverId = null; channelName = ""; muted = false; deafened = false
        sharing = false; timer = ""; error = ""
        toggleMute = null; toggleDeafen = null; toggleShare = null; disconnect = null
    }
}

/**
 * Sağ tık yerine mobilde uzun basma. Alt öğelerin tıklamasını bozmaz: uzun basma tetiklenirse
 * dokunuş tüketilir (satırın onClick'i çalışmaz), tetiklenmezse hiçbir şey tüketilmez.
 */
fun Modifier.onLongPress(key: Any?, enabled: Boolean = true, action: () -> Unit): Modifier =
    if (!enabled) this else composed {
        val haptic = LocalHapticFeedback.current
        val latest by rememberUpdatedState(action)
        val vc = LocalViewConfiguration.current
        pointerInput(key) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var fired = false
                try {
                    withTimeout(vc.longPressTimeoutMillis) {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeout
                            if (!c.pressed) return@withTimeout
                            if ((c.position - down.position).getDistance() > vc.touchSlop) return@withTimeout
                        }
                    }
                } catch (_: PointerEventTimeoutCancellationException) {
                    fired = true
                }
                if (fired) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    latest()
                    // Parmak kalkana dek dokunuşu tüket → alttaki clickable tetiklenmesin
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        ev.changes.forEach { it.consume() }
                        if (ev.changes.none { it.pressed }) break
                    }
                }
            }
        }
    }

class SheetAction(
    val label: String,
    val icon: ImageVector? = null,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)

/** Alt sayfa (bottom sheet) kabuğu: koyu zemin, tutamaç, gezinme çubuğu boşluğu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AppColors.BgSidebar,
        contentColor = AppColors.TextPrimary,
        dragHandle = { BottomSheetDefaults.DragHandle(color = AppColors.TextSubtle) },
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) { content() }
    }
}

/** Uzun basma eylem menüsü: isteğe bağlı başlık/üst içerik + 52dp'lik satırlar. */
@Composable
fun ActionSheet(
    onDismiss: () -> Unit,
    title: String? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    actions: List<SheetAction>,
) {
    MobileSheet(onDismiss) {
        if (title != null) {
            Text(
                title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextMuted,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        header?.invoke(this)
        actions.forEach { a ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .clickable { onDismiss(); a.onClick() }
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (a.icon != null) {
                    Icon(a.icon, null, tint = if (a.danger) AppColors.Danger else AppColors.TextMuted, modifier = Modifier.size(22.dp))
                }
                Text(a.label, fontSize = 16.sp, color = if (a.danger) AppColors.Danger else AppColors.TextPrimary)
            }
        }
    }
}

/** Ortak mobil üst çubuk (48dp+ dokunma hedefleri). [onBack] null ise geri oku çıkmaz. */
@Composable
fun MobileTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().background(AppColors.BgSidebar).heightIn(min = 56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri", tint = AppColors.TextPrimary)
            }
        } else if (leading != null) leading() else Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = AppColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** Mobil üst çubukların sağındaki bildirim zili (okunmamış sayı rozetiyle); bildirim ekranını açar. */
@Composable
fun MobileBellButton() {
    val count = MobileChrome.notifCount
    IconButton(onClick = { MobileChrome.openNotifications?.invoke() }, modifier = Modifier.size(48.dp)) {
        BadgedBox(badge = {
            if (count > 0) Badge(containerColor = AppColors.Danger) {
                Text(if (count > 99) "99+" else "$count", fontSize = 10.sp, color = Color.White)
            }
        }) { Icon(Icons.Outlined.Notifications, "Bildirimler", tint = AppColors.TextPrimary) }
    }
}

/** Basit tepki/emoji hızlı satırı (uzun basma menüsünün üstünde). */
@Composable
fun QuickReactionRow(onPick: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        listOf("👍", "❤️", "😂", "😮", "😢", "🙏", "🔥").forEach { e ->
            Box(
                Modifier.size(46.dp).clickable { onPick(e) },
                contentAlignment = Alignment.Center,
            ) { Text(e, fontSize = 26.sp) }
        }
    }
}

/** Tam emoji ızgarası (bottom sheet içinde). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmojiPickerSheet(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    MobileSheet(onDismiss) {
        Column(
            Modifier.heightIn(max = 420.dp)
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            emojiGroups().forEach { (title, list) ->
                Text(title.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AppColors.TextMuted, letterSpacing = 0.8.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    list.forEach { e ->
                        Box(
                            Modifier.size(46.dp).clickable { onPick(e); onDismiss() },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 26.sp) }
                    }
                }
            }
        }
    }
}

/** Sürüm/uygulama bilgisi için küçük rozet (okunmamış sayacı). */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier, color: Color = AppColors.Danger) {
    if (count <= 0) return
    Box(
        modifier.defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
            .background(color, androidx.compose.foundation.shape.CircleShape)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 99) "99+" else "$count", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}
