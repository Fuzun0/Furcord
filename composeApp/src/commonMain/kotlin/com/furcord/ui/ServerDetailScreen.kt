package com.furcord.ui

import androidx.compose.foundation.background
import com.furcord.ui.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furcord.auth.ActiveUser
import com.furcord.auth.AuthUser
import com.furcord.auth.ChatMessage
import com.furcord.auth.FirestoreClient
import com.furcord.auth.MessageStore
import com.furcord.auth.VoicePeer
import com.furcord.auth.VoiceChannel
import com.furcord.voice.VoiceEngine
import com.furcord.voice.AudioDevices
import androidx.compose.material.icons.filled.ArrowDropDown
import com.furcord.auth.AppPrefs
import com.furcord.auth.TYPING_DISPLAY_TTL_MS
import com.furcord.auth.TYPING_HOT_WINDOW_MS
import com.furcord.platform.GameActivity
import com.furcord.screenshare.ScreenShareManager
import com.furcord.screenshare.StreamAudioPrefs
import com.furcord.screenshare.StreamViewerComposable
import com.furcord.screenshare.PiPStreamWindow
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Minimize
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.StopScreenShare
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Headset
import androidx.compose.material.icons.outlined.HeadsetOff
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.AddReaction
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headset as HeadsetFilled
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Poll
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.PersonAddAlt1
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Gavel
import com.furcord.platform.PlatformBackHandler


// ─────────────────────────────────────────────────────────────────────────────
// Invite dialog
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun InviteDialog(
    serverId: String,
    serverName: String,
    currentUser: AuthUser,
    idToken: String,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var friends     by remember { mutableStateOf<List<com.furcord.auth.FriendEntry>?>(null) }
    var sentTo      by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sendingTo   by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(currentUser.uid) {
        friends = runCatching { FirestoreClient.listFriends(currentUser.uid, idToken) }.getOrDefault(emptyList())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor   = AppColors.BgSidebar,
        title = {
            Text("Sunucuya Davet Et", fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "Arkadaşlarına davet gönder; davet bildirimlerine düşer.",
                    fontSize = 13.sp,
                    color = Color(0xFFB5BAC1),
                )
                // ── Arkadaş listesi ──
                HorizontalDivider(color = Color(0xFF3F4147))
                Text(
                    text = "ARKADAŞLAR",
                    fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = AppColors.TextMuted, letterSpacing = 0.8.sp,
                )
                val fl = friends
                when {
                    fl == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    fl.isEmpty() -> Text("Henüz arkadaşın yok.", fontSize = 12.sp, color = AppColors.TextMuted)
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(fl, key = { it.uid }) { fr ->
                            val sent    = fr.uid in sentTo
                            val sending = fr.uid in sendingTo
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                UserAvatar(displayName = fr.displayName, photoURL = "", size = 30)
                                Text(
                                    text = fr.displayName,
                                    fontSize = 13.sp, color = AppColors.TextPrimary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    onClick = {
                                        sendingTo = sendingTo + fr.uid
                                        scope.launch {
                                            val ok = runCatching {
                                                FirestoreClient.sendServerInviteNotif(
                                                    toUid      = fr.uid,
                                                    serverId   = serverId,
                                                    serverName = serverName,
                                                    fromUid    = currentUser.uid,
                                                    fromName   = currentUser.nickname.ifEmpty { currentUser.displayName.ifEmpty { currentUser.email } },
                                                    idToken    = idToken,
                                                )
                                            }.isSuccess
                                            sendingTo = sendingTo - fr.uid
                                            if (ok) sentTo = sentTo + fr.uid
                                        }
                                    },
                                    enabled = !sent && !sending,
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier.height(30.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AppColors.Accent,
                                        disabledContainerColor = if (sent) AppColors.Online.copy(alpha = 0.3f) else AppColors.Accent.copy(alpha = 0.4f),
                                    ),
                                ) {
                                    Text(if (sent) "Gönderildi ✓" else if (sending) "…" else "Davet Et", fontSize = 12.sp, color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Kapat", color = AppColors.Accent)
            }
        },
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Small icon button
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun PanelIconBtn(
    label: String,
    tint: Color = Color(0xFFB5BAC1),
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(28.dp)) {
        Text(label, fontSize = 14.sp, color = tint)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
private val streamRequestCooldown = java.util.concurrent.ConcurrentHashMap<String, Long>()

// Unified user context menu (right-click on any user in grid or sidebar)
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun UserContextMenu(
    user: ActiveUser,
    isOwner: Boolean,
    volume: Float,
    showVolSlider: Boolean,
    onToggleVol: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit = {},
    onDismiss: () -> Unit,
    onMessage: () -> Unit,
    onAddFriend: () -> Unit,
    onKick: (() -> Unit)?,
    onWatchStream: (() -> Unit)? = null,
    onRequestStream: (() -> Unit)? = null,
) {
    DropdownMenu(
        expanded         = true,
        onDismissRequest = onDismiss,
        containerColor   = Color(0xFF111214),
    ) {
        DropdownMenuItem(
            text    = { Text("💬 Mesaj Gönder", color = AppColors.TextSecondary, fontSize = 13.sp) },
            onClick = onMessage,
        )
        HorizontalDivider(color = AppColors.BgSidebar)
        DropdownMenuItem(
            text    = { Text("➕ Arkadaş Ekle", color = AppColors.TextSecondary, fontSize = 13.sp) },
            onClick = onAddFriend,
        )
        if (onRequestStream != null) {
            HorizontalDivider(color = AppColors.BgSidebar)
            DropdownMenuItem(
                text    = { Text("📺 Yayın İste", color = AppColors.TextSecondary, fontSize = 13.sp) },
                onClick = onRequestStream,
            )
        }
        HorizontalDivider(color = AppColors.BgSidebar)
        // Ses seviyesi
        DropdownMenuItem(
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "🔊 Ses: ${(volume * 100).toInt()}%",
                        color = AppColors.TextSecondary, fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(if (showVolSlider) "▲" else "▼", color = AppColors.TextMuted, fontSize = 11.sp)
                }
            },
            onClick = onToggleVol,
        )
        if (showVolSlider) {
            DropdownMenuItem(
                text = {
                    Column(modifier = Modifier.width(200.dp)) {
                        Slider(
                            value          = volume,
                            onValueChange  = { v -> onVolumeChange(if (kotlin.math.abs(v - 1f) < 0.04f) 1f else v) },
                            onValueChangeFinished = onVolumeChangeFinished,
                            valueRange     = 0f..2f,
                            modifier       = Modifier.fillMaxWidth().height(28.dp),
                            colors         = SliderDefaults.colors(
                                thumbColor        = AppColors.Accent,
                                activeTrackColor  = AppColors.Accent,
                                inactiveTrackColor= Color(0xFF4E5058),
                            ),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("0%",   color = AppColors.TextMuted, fontSize = 10.sp)
                            Text("100%", color = AppColors.TextMuted, fontSize = 10.sp)
                            Text("200%", color = AppColors.TextMuted, fontSize = 10.sp)
                        }
                    }
                },
                onClick = {},
            )
        }
        if (onKick != null) {
            HorizontalDivider(color = AppColors.BgSidebar)
            DropdownMenuItem(
                text    = { Text("🔨 Sunucudan At", color = AppColors.Danger, fontSize = 13.sp) },
                onClick = onKick,
            )
        }
        if (onWatchStream != null) {
            HorizontalDivider(color = AppColors.BgSidebar)
            DropdownMenuItem(
                text    = { Text("📺 Yayını İzle", color = Color(0xFF00B8D4), fontSize = 13.sp) },
                onClick = onWatchStream,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// User avatar (initial letter)
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun UserInitialAvatar(username: String, size: Int = 20) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(AppColors.Accent),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text       = username.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
            fontSize   = (size * 0.4).sp,
            fontWeight = FontWeight.Bold,
            color      = Color.White,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Channel row
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun ChannelRow(
    channel: VoiceChannel,
    isConnected: Boolean,
    isSelected: Boolean,
    activeUsers: List<ActiveUser>,
    currentUid: String,
    onClick: () -> Unit,
    onUserRightClick: ((ActiveUser) -> Unit)? = null,
    onUserTap: ((ActiveUser) -> Unit)? = null,
    mobile: Boolean = false,
    speakingSet: Set<Int> = emptySet(),
    liveUids: Set<String> = emptySet(),
    onLiveClick: (ActiveUser) -> Unit = {},
    timerStr: String? = null,
    onChannelRightClick: (() -> Unit)? = null,
    isDropTarget: Boolean = false,
    onBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {},
    canDragUser: (ActiveUser) -> Boolean = { false },
    onUserDragStart: (ActiveUser, androidx.compose.ui.geometry.Offset) -> Unit = { _, _ -> },
    onUserDrag: (androidx.compose.ui.geometry.Offset) -> Unit = {},
    onUserDragEnd: () -> Unit = {},
) {
    val rowInteraction = remember { MutableInteractionSource() }
    val hovered by rowInteraction.collectIsHoveredAsState()

    // Bırakma hedefi: kanal başlığı + altındaki kullanıcılar
    Column(
        Modifier
            .onGloballyPositioned { onBounds(it.boundsInWindow()) }
            .clip(RoundedCornerShape(6.dp))
            .then(
                if (isDropTarget) Modifier
                    .background(AppColors.Accent.copy(alpha = 0.18f))
                    .border(1.dp, AppColors.Accent, RoundedCornerShape(6.dp))
                else Modifier
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .hoverable(rowInteraction)
                .background(
                    when {
                        isSelected && !isConnected -> AppColors.BgActive
                        isConnected               -> AppColors.Online.copy(alpha = 0.15f)
                        hovered                   -> AppColors.BgElevated
                        else                      -> Color.Transparent
                    }
                )
                .then(
                    if (onChannelRightClick != null) Modifier.pointerInput(channel.id) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                    event.changes.forEach { it.consume() }
                                    onChannelRightClick()
                                }
                            }
                        }
                    } else Modifier
                )
                .clickable(onClick = onClick)
                .onLongPress(channel.id, mobile && onChannelRightClick != null) { onChannelRightClick?.invoke() }
                .padding(horizontal = 8.dp, vertical = if (mobile) 13.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (isConnected) "🔊" else "🔈",
                fontSize = if (mobile) 20.sp else 16.sp,
                color = if (isConnected) AppColors.Online else AppColors.TextMuted,
            )
            Text(
                text = channel.name,
                fontSize = if (mobile) 16.sp else 15.sp,
                color = when {
                    isConnected -> AppColors.Online
                    isSelected  -> AppColors.TextPrimary
                    hovered     -> AppColors.TextSecondary
                    else        -> AppColors.TextMuted
                },
                fontWeight = if (isConnected || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!timerStr.isNullOrEmpty()) {
                Text(text = timerStr, fontSize = 11.sp, color = AppColors.Online)
            } else if (activeUsers.isNotEmpty()) {
                Text(text = "${activeUsers.size}", fontSize = 11.sp, color = AppColors.TextSubtle)
            }
        }

        // Active users beneath the channel row
        activeUsers.forEach { u ->
            key(u.uid) {
                val isSelf      = u.uid == currentUid
                val draggable   = canDragUser(u)
                var rowWinPos by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                val latestStart by rememberUpdatedState(onUserDragStart)
                val latestDrag  by rememberUpdatedState(onUserDrag)
                val latestEnd   by rememberUpdatedState(onUserDragEnd)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { rowWinPos = it.positionInWindow() }
                        .then(
                            if (mobile && !isSelf && onUserTap != null)
                                Modifier.clickable { onUserTap(u) }.heightIn(min = 48.dp)
                            else Modifier
                        )
                        .padding(start = 30.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)
                        .then(
                            if (!isSelf && onUserRightClick != null && !mobile) {
                                Modifier.pointerInput(u.uid) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            if (event.type == PointerEventType.Press &&
                                                event.buttons.isSecondaryPressed
                                            ) {
                                                event.changes.forEach { it.consume() }
                                                onUserRightClick(u)
                                            }
                                        }
                                    }
                                }
                            } else Modifier
                        )
                        // Basılı tut + sürükle: kullanıcıyı başka ses kanalına taşı
                        .then(
                            if (draggable) Modifier
                                .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)
                                .pointerInput(u.uid, "drag") {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart  = { off -> latestStart(u, rowWinPos + off) },
                                        onDrag       = { change, delta -> change.consume(); latestDrag(delta) },
                                        onDragEnd    = { latestEnd() },
                                        onDragCancel = { latestEnd() },
                                    )
                                }
                            else Modifier
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val isSpeaking = speakingSet.contains(u.uid.hashCode())
                    val av = if (mobile) 36 else 30
                    Box(modifier = Modifier.size((av + 8).dp), contentAlignment = Alignment.Center) {
                        if (isSpeaking) {
                            Box(Modifier.size((av + 8).dp).border(1.5.dp, AppColors.Online, CircleShape))
                        }
                        Box(modifier = Modifier.size(av.dp).clip(CircleShape)) {
                            UserAvatar(displayName = u.username, photoURL = u.photoURL, size = av)
                        }
                    }
                    Text(
                        text = if (isSelf) "${u.username} (sen)" else u.username,
                        fontSize = if (mobile) 14.sp else 12.sp,
                        color = when {
                            isSelf || isSpeaking -> AppColors.Online
                            else -> Color(0xFFB5BAC1)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    GameBadge(u.game, 13.dp)
                    if (u.uid in liveUids) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(AppColors.Danger)
                                .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)
                                .clickable { onLiveClick(u) }
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text("YAYINDA", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Voice connected bar
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun VoiceConnectedBar(channelName: String, onDisconnect: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 8.dp)
            .clip(RoundedCornerShape(Radius.Medium))
            .background(AppColors.BgDark)
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(AppColors.Online))
                Text(
                    text = "Ses Bağlantısı", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = AppColors.Online, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = channelName, fontSize = 11.sp, color = AppColors.TextMuted,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 14.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            actions()
            PanelIconButton(
                icon = Icons.Filled.CallEnd, contentDescription = "Bağlantıyı Kes", tooltip = "Bağlantıyı Kes",
                onClick = onDisconnect, tint = Color.White, activeBg = AppColors.Danger,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Chat message row — Discord-style grouping
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun MessageRow(
    msg: ChatMessage,
    isSelf: Boolean,
    isGrouped: Boolean = false,
    onReply: (ChatMessage) -> Unit = {},
    onCopy: (ChatMessage) -> Unit = {},
    idToken: String = "",
    onDownload: (ChatMessage) -> Unit = {},
    repliedMsg: ChatMessage? = null,
    myUid: String = "",
    onReact: (ChatMessage, String) -> Unit = { _, _ -> },
    onVote: (ChatMessage, Int) -> Unit = { _, _ -> },
) {
    var showEmoji by remember { mutableStateOf(false) }
    val mobile = LocalIsMobile.current
    var actionSheet by remember { mutableStateOf(false) }
    var emojiSheet by remember { mutableStateOf(false) }
    val sendable = !msg.id.startsWith("pending-") && !msg.id.startsWith("img-pending-")
    if (actionSheet) {
        ActionSheet(
            onDismiss = { actionSheet = false },
            header = { if (sendable) QuickReactionRow { actionSheet = false; onReact(msg, it) } },
            actions = buildList {
                add(SheetAction("Yanıtla", Icons.AutoMirrored.Outlined.Reply) { onReply(msg) })
                if (msg.text.isNotBlank()) add(SheetAction("Kopyala", Icons.Outlined.ContentCopy) { onCopy(msg) })
                if (sendable) add(SheetAction("Tepki ekle", Icons.Outlined.AddReaction) { emojiSheet = true })
                if (msg.imageUrl.isNotBlank() && sendable) add(SheetAction("İndir", Icons.Default.Download) { onDownload(msg) })
            },
        )
    }
    if (emojiSheet) EmojiPickerSheet({ emojiSheet = false }) { onReact(msg, it) }
    val timeStr = remember(msg.timestamp) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(msg.timestamp))
    }
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()

    var showContextMenu by remember { mutableStateOf(false) }
    var menuOffset by remember { mutableStateOf(androidx.compose.ui.unit.DpOffset.Zero) }
    val showHeader = !isGrouped || msg.replyToId.isNotBlank()

    // Dış Box: hover + arka plan + sağ tık. Eylem çubuğu bunun üstüne biner.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .hoverable(interactionSource)
            .background(if (hovered) Color.White.copy(alpha = 0.025f) else Color.Transparent)
            .onLongPress(msg.id, mobile) { actionSheet = true }
            .pointerInput(msg.id) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                            event.changes.firstOrNull()?.position?.let {
                                menuOffset = androidx.compose.ui.unit.DpOffset(
                                    (it.x / density).dp, (it.y / density).dp
                                )
                            }
                            showContextMenu = true
                        }
                    }
                }
            },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(
                start = if (mobile) 12.dp else 20.dp, end = if (mobile) 12.dp else 20.dp,
                top = if (showHeader) (if (mobile) 12.dp else 10.dp) else (if (mobile) 3.dp else 1.dp), bottom = if (mobile) 3.dp else 1.dp,
            )
        ) {
            // Yanıt alıntısı
            if (msg.replyToId.isNotBlank()) {
                Row(
                    Modifier
                        .padding(start = if (mobile) 48.dp else 52.dp, bottom = 4.dp)
                        .clip(RoundedCornerShape(Radius.Small))
                        .background(AppColors.BgSidebar)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.width(2.dp).height(22.dp).background(AppColors.Accent))
                    if (repliedMsg != null && repliedMsg.imageUrl.isNotBlank()) AttachmentThumb(repliedMsg.imageUrl, idToken, 28.dp)
                    Text(msg.replyToUser, fontSize = 12.sp, color = AppColors.Accent,
                        fontWeight = FontWeight.SemiBold)
                    Text(msg.replyToText.take(80), fontSize = 12.sp, color = AppColors.TextMuted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(if (mobile) 10.dp else 12.dp), verticalAlignment = Alignment.Top) {
                // Avatar sütunu (gruplanmış mesajda hover'da saat gösterir)
                Box(Modifier.width(if (mobile) 38.dp else 40.dp), contentAlignment = Alignment.TopCenter) {
                    if (showHeader) {
                        UserAvatar(displayName = msg.username, photoURL = msg.photoURL, size = if (mobile) 38 else 40)
                    } else if (hovered) {
                        Text(timeStr, fontSize = 10.sp, color = AppColors.TextTimestamp,
                            modifier = Modifier.padding(top = 3.dp))
                    }
                }

                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (showHeader) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom) {
                            Text(msg.username, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                color = if (isSelf) AppColors.SelfName else AppColors.TextPrimary)
                            Text(timeStr, fontSize = 11.sp, color = AppColors.TextTimestamp)
                        }
                    }
                    if (msg.type == "poll") {
                        Text("📊 ${msg.text}", fontSize = 14.sp, lineHeight = 20.sp,
                            fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                        Spacer(Modifier.height(2.dp))
                        PollCard(msg, myUid, onVote = { onVote(msg, it) })
                    } else if (msg.text.isNotBlank()) {
                        LinkifiedText(msg.text, fontSize = if (mobile) 15.sp else 14.sp, lineHeight = if (mobile) 21.sp else 20.sp,
                            color = AppColors.TextSecondary)
                        if (!msg.id.startsWith("pending-")) LinkPreviewCard(msg.text)
                    }
                    if (msg.imageUrl.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        AttachmentView(msg.imageUrl, idToken)
                    }
                    if (msg.reactions.isNotEmpty() && !msg.id.startsWith("pending-") && !msg.id.startsWith("img-pending-")) {
                        Spacer(Modifier.height(2.dp))
                        ReactionChips(msg.reactions, myUid, onToggle = { onReact(msg, it) })
                    }
                }
            }
        }

        // Hover eylem çubuğu
        if (hovered || showEmoji) {
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 16.dp, top = 2.dp)
                    .clip(RoundedCornerShape(Radius.Small))
                    .background(AppColors.BgElevated)
                    .padding(2.dp),
            ) {
                IconButton(onClick = { onReply(msg) }, Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Reply, "Yanıtla",
                        tint = AppColors.TextMuted, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { onCopy(msg) }, Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.ContentCopy, "Kopyala",
                        tint = AppColors.TextMuted, modifier = Modifier.size(16.dp))
                }
                if (!msg.id.startsWith("pending-") && !msg.id.startsWith("img-pending-")) {
                    Box {
                        IconButton(onClick = { showEmoji = true }, Modifier.size(28.dp)) {
                            Icon(Icons.Outlined.AddReaction, "Tepki ver",
                                tint = AppColors.TextMuted, modifier = Modifier.size(16.dp))
                        }
                        EmojiPickerMenu(showEmoji, { showEmoji = false }) { onReact(msg, it) }
                    }
                }
                if (msg.imageUrl.isNotBlank() && !msg.id.startsWith("img-pending-")) {
                    IconButton(onClick = { onDownload(msg) }, Modifier.size(28.dp)) {
                        Icon(Icons.Default.Download, "İndir",
                            tint = AppColors.TextMuted, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        DropdownMenu(
            expanded = showContextMenu && !mobile,
            onDismissRequest = { showContextMenu = false },
            offset = menuOffset,
        ) {
            DropdownMenuItem(text = { Text("Yanıtla") },
                onClick = { showContextMenu = false; onReply(msg) })
            DropdownMenuItem(text = { Text("Kopyala") },
                onClick = { showContextMenu = false; onCopy(msg) })
            if (msg.imageUrl.isNotBlank() && !msg.id.startsWith("img-pending-")) {
                DropdownMenuItem(text = { Text("İndir") },
                    onClick = { showContextMenu = false; onDownload(msg) })
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Disk + bellek önbellekli resim yükleyici
// ─────────────────────────────────────────────────────────────────────────────
private val imgCacheDir = java.io.File(com.furcord.platform.appDataDir(), ".furcord/img_cache")
    .also { it.mkdirs() }

@Composable
private fun AsyncChatImage(url: String) {
    val bmp = rememberCachedImage(url)
    if (bmp != null) {
        androidx.compose.foundation.Image(
            bitmap             = bmp!!,
            contentDescription = "Görsel",
            modifier           = Modifier.widthIn(max = 300.dp).heightIn(max = 250.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
            contentScale       = androidx.compose.ui.layout.ContentScale.Fit,
        )
    } else {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = AppColors.Accent)
    }
}

/**
 * Sunucu ikonu — imageUrl doluysa ağdan yükler (CircleShape), boşsa harf+renk fallback.
 */
@Composable
private fun AsyncServerIcon(imageUrl: String, name: String, size: androidx.compose.ui.unit.Dp) {
    if (imageUrl.isNotEmpty()) {
        val bmp = rememberCachedImage(imageUrl)
        Box(
            modifier = Modifier.size(size).clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (bmp != null) {
                androidx.compose.foundation.Image(
                    bitmap             = bmp!!,
                    contentDescription = name,
                    modifier           = Modifier.fillMaxSize(),
                    contentScale       = androidx.compose.ui.layout.ContentScale.Crop,
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize().background(AppColors.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text       = name.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                        fontSize   = (size.value * 0.4f).sp,
                        fontWeight = FontWeight.Bold,
                        color      = Color.White,
                    )
                }
            }
        }
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(AppColors.Accent),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text       = name.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                fontSize   = (size.value * 0.4f).sp,
                fontWeight = FontWeight.Bold,
                color      = Color.White,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Sunucu ayarları dialog (görsel URL güncelleme)
// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun ServerSettingsDialog(
    serverId: String,
    serverName: String,
    currentUser: AuthUser,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var saving   by remember { mutableStateOf(false) }
    var saved    by remember { mutableStateOf(false) }
    var error    by remember { mutableStateOf("") }
    var status   by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor   = AppColors.BgSidebar,
        title = { Text("Sunucu Ayarları", fontWeight = FontWeight.Bold, color = AppColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Sunucu: $serverName", fontSize = 13.sp, color = AppColors.TextMuted)
                // Dosya seç butonu
                Button(
                    enabled = !saving,
                    onClick = {
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            val selectedFile = com.furcord.platform.pickFile("Sunucu Görseli Seç", com.furcord.platform.PickKind.Image) ?: return@launch
                            if (!selectedFile.exists()) return@launch
                            withContext(kotlinx.coroutines.Dispatchers.Main) {
                                saving = true; error = ""; saved = false
                                status = "Yükleniyor..."
                            }
                            try {
                                // Storage yerine küçültülmüş görsel doğrudan Firestore'a yazılır
                                val dataUrl = com.furcord.auth.ImageData.toDataUrl(
                                    selectedFile.readBytes(), maxSide = 256, maxBytes = 120_000, square = true,
                                )
                                FirestoreClient.updateServerImage(serverId, dataUrl, currentUser.idToken)
                                ServerIcons.urls[serverId] = dataUrl
                                withContext(kotlinx.coroutines.Dispatchers.Main) { saved = true; status = "" }
                            } catch (e: Exception) {
                                withContext(kotlinx.coroutines.Dispatchers.Main) { error = "Hata: ${e.message}"; status = "" }
                            } finally {
                                withContext(kotlinx.coroutines.Dispatchers.Main) { saving = false }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (saving) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(status.ifEmpty { "Yükleniyor..." }, color = Color.White)
                    } else {
                        Text("📁 Görsel Seç ve Yükle", color = Color.White)
                    }
                }
                if (saved) Text("✅ Görsel güncellendi!", fontSize = 12.sp, color = AppColors.Online)
                if (error.isNotEmpty()) Text(error, fontSize = 12.sp, color = AppColors.Danger)
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { if (!saving) onDismiss() }) {
                Text("Kapat", color = AppColors.TextMuted)
            }
        },
    )
}

/**
 * Uygulama genelinde tek bir aktif ses oturumu vardır. Başka bir sunucunun ses kanalına
 * girilirken mevcut oturum buradaki [disconnect] ile temiz şekilde kapatılır.
 */
private object VoiceSession {
    @Volatile var ownerServerId: String? = null
    @Volatile var disconnect: (suspend () -> Unit)? = null
}

/** Dar (telefon) ekranda sunucu içi gezinme: kanal listesi → sohbet / ses ekranı. */
private enum class MobilePane { Channels, Chat, Voice }

// ─────────────────────────────────────────────────────────────────────────────
// Main screen
// ─────────────────────────────────────────────────────────────────────────────
@Composable
fun ServerDetailScreen(
    serverId: String,
    serverName: String,
    currentUser: AuthUser,
    hasUpdate: Boolean = false,
    onLeaveServer: () -> Unit,
    onUserUpdated: (newDisplayName: String, newPhotoURL: String) -> Unit = { _, _ -> },
    onOpenDm: ((uid: String, name: String) -> Unit)? = null,
    onSignOut: (() -> Unit)? = null,
    onVoiceConnectedChange: (Boolean) -> Unit = {},
    onJoinServer: ((serverId: String, serverName: String) -> Unit)? = null,
    /** Mobil kabuk: bu ekran şu an görünür mü (ses bağlantısı için gizli kompoze edilenler false). */
    isVisible: Boolean = true,
) {
    val isMobile = LocalIsMobile.current
    val compact  = LocalIsCompact.current
    var mobilePane by remember { mutableStateOf(MobilePane.Channels) }
    var showMembersSheet by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf("") }
    var channelSheetUser by remember { mutableStateOf<ActiveUser?>(null) }
    val scope = rememberCoroutineScope()
    // Token yenilenince uzun yaşayan coroutine'ler de güncel token'ı görsün (eski token → 401 → kullanıcı kaybolma)
    @Suppress("NAME_SHADOWING")
    val currentUser by rememberUpdatedState(currentUser)

    var streamMsgs by remember(serverId) { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var streamChatError by remember { mutableStateOf("") }
    // Yayın izleyici ses seviyesi: yalnızca yayıncının sesine uygulanır
    var streamVolume by remember { mutableStateOf(1f) }
    var channels         by remember { mutableStateOf(VoiceStateCache.channels[serverId] ?: emptyList()) }
    var channelUsers       by remember { mutableStateOf(VoiceStateCache.users[serverId] ?: emptyMap()) }
    var connectedChannelId by remember { mutableStateOf<String?>(null) }
    var joiningChannelId   by remember { mutableStateOf<String?>(null) }
    var selectedChannelId  by remember { mutableStateOf<String?>(null) }
    var showTextChannel    by remember { mutableStateOf(true) }   // true = # genel seçili
    var isMuted            by remember { mutableStateOf(false) }
    var isDeafened         by remember { mutableStateOf(false) }
    var loading            by remember { mutableStateOf(true) }

    // Chat state — önbellekten başla, re-entry'de mesajlar kaybolmasın
    var messages      by remember { mutableStateOf(MessageStore.get(serverId)) }
    var messageText   by remember { mutableStateOf("") }
    var typingNames   by remember(serverId) { mutableStateOf<List<String>>(emptyList()) }
    var typingUntil   by remember { mutableStateOf(0L) }
    var lastActivity  by remember { mutableStateOf(0L) }
    val typingThrottle = remember(serverId) { com.furcord.auth.TypingThrottle() }
    var replyingTo    by remember { mutableStateOf<ChatMessage?>(null) }
    var sendingMsg    by remember { mutableStateOf(false) }
    var sendingImage  by remember { mutableStateOf(false) }
    var attachError   by remember { mutableStateOf("") }
    var dropHover     by remember { mutableStateOf(false) }
    val listState     = rememberLazyListState()

    // Profile dialog
    var showProfileDialog by remember { mutableStateOf(false) }
    // Invite dialog
    var showInviteDialog  by remember { mutableStateOf(false) }
    // Sunucu ayarları dialog (sadece sahip görür)
    var showServerSettingsDialog by remember { mutableStateOf(false) }
    // Birleşik sağ tık menüsü (ses grid + sidebar her ikisinden de tetiklenir)
    var contextMenuUser   by remember { mutableStateOf<ActiveUser?>(null) }
    // Per-user ses seviyeleri (uid → 0.0-2.0, default 1.0)
    val peerVolumes       = remember { androidx.compose.runtime.snapshots.SnapshotStateMap<String, Float>() }
    // Ses seviyesi slider gösterilecek mi?
    var showVolumeSlider  by remember { mutableStateOf(false) }
    fun sendStreamChatMessage(text: String) {
        val nick = currentUser.nickname.ifEmpty { currentUser.displayName.ifEmpty { currentUser.email.substringBefore("@") } }
        streamMsgs = streamMsgs + ChatMessage(
            id = "pending-${System.currentTimeMillis()}", uid = currentUser.uid, username = nick, photoURL = "",
            text = text, timestamp = System.currentTimeMillis(),
        )
        scope.launch {
            runCatching {
                FirestoreClient.sendStreamChat(serverId, currentUser.uid, nick, "", text, currentUser.idToken)
            }.onFailure {
                streamMsgs = streamMsgs.filter { m -> !(m.id.startsWith("pending-") && m.text == text) }
                streamChatError = "Gönderilemedi"
            }
        }
    }
    fun setStreamVolume(v: Float) {
        streamVolume = v
        StreamAudioPrefs.volume.value = v   // yalnızca yayından gelen ses (bilgisayar sesi); sesli sohbeti etkilemez
    }
    // Sunucu sahibi mi?
    var isOwner           by remember { mutableStateOf(false) }
    var creatorUid        by remember { mutableStateOf<String?>(null) }
    // Sunucuya kayıtlı tüm üyeler (sağ panel)
    var members           by remember { mutableStateOf<List<ActiveUser>>(emptyList()) }
    // Kanal oluşturma / silme diyalogları
    var showCreateChannel by remember { mutableStateOf(false) }
    var showPollDialog by remember { mutableStateOf(false) }
    var channelToDelete   by remember { mutableStateOf<VoiceChannel?>(null) }
    var memberToKick      by remember { mutableStateOf<ActiveUser?>(null) }
    // Ses kanalları listesi sağ tık menüsü (sahip)
    var channelAreaMenu   by remember { mutableStateOf(false) }
    var channelAreaMenuAt by remember { mutableStateOf(androidx.compose.ui.unit.DpOffset.Zero) }
    var channelAreaHeightPx by remember { mutableStateOf(0) }
    var channelRowMenu    by remember { mutableStateOf<VoiceChannel?>(null) }
    // Sürükle-bırak: kanal satırlarının pencere içi konumları + sürüklenen kullanıcı
    val channelBounds     = remember { mutableMapOf<String, androidx.compose.ui.geometry.Rect>() }
    var dragUser          by remember { mutableStateOf<ActiveUser?>(null) }
    var dragFromChannel   by remember { mutableStateOf<String?>(null) }
    var dragPos           by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var rootOffset        by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val dragTargetId: String? = dragUser?.let {
        channelBounds.entries.firstOrNull { (_, r) -> r.contains(dragPos) }?.key
    }
    // Atıldı mı?
    var wasKicked         by remember { mutableStateOf(false) }
    // Çevrimiçi üyeler (presence)
    var presenceUsers     by remember { mutableStateOf<List<ActiveUser>>(emptyList()) }
    val myGame by GameActivity.current.collectAsState()
    // Sunucu kapak görseli URL'si
    val serverImageUrl = ServerIcons.urls[serverId] ?: ""
    // Konuşma göstergesi — uidHash kümesi
    var speakingSet       by remember { mutableStateOf<Set<Int>>(emptySet()) }
    // Ses kanalı kronometresi
    var connectedSinceMs  by remember { mutableStateOf<Long?>(null) }
    var voiceTimerStr     by remember { mutableStateOf("") }
    // Ekran paylaşımı
    var isScreenSharing      by remember { mutableStateOf(false) }
    var showSharePicker      by remember { mutableStateOf(false) }
    var showShareMenu        by remember { mutableStateOf(false) }
    var showPiP              by remember { mutableStateOf(false) }
    var isAttemptingReceive  by remember { mutableStateOf(false) }
    var remoteBroadcastingUids by remember { mutableStateOf<Set<String>>(emptySet()) }
    val broadcastingUidHash  by ScreenShareManager.broadcastingUidHash.collectAsState()
    // Yayın yapan kullanıcılar: Firestore sinyali + UDP duyuru hash'i + kendi açık yayınım
    val liveUids: Set<String> = channelUsers.values.flatten()
        .filter {
            it.uid in remoteBroadcastingUids ||
            (broadcastingUidHash != 0 && it.uid.hashCode() == broadcastingUidHash) ||
            (isScreenSharing && it.uid == currentUser.uid)
        }
        .map { it.uid }.toSet()

    // Yayın bittiğinde (hem UDP duyurusu hem Firestore sinyali kapandığında) izleme durumunu temizle
    LaunchedEffect(broadcastingUidHash, remoteBroadcastingUids) {
        if (broadcastingUidHash == 0 && remoteBroadcastingUids.isEmpty() && isAttemptingReceive) {
            isAttemptingReceive = false
            showPiP = false
        }
    }

    val latestConnectedId   by rememberUpdatedState(connectedChannelId)
    val latestChannelUsers  by rememberUpdatedState(channelUsers)

    val displayNickname = currentUser.nickname.ifEmpty { currentUser.displayName.ifEmpty { currentUser.email } }
    // "Yayın yap" isteği: hedef başına 60 sn bekleme (spam önleme)
    val requestStream: (ActiveUser, String) -> Unit = { target, game ->
        val now = System.currentTimeMillis()
        if (now - (streamRequestCooldown[target.uid] ?: 0L) >= 60_000L) {
            streamRequestCooldown[target.uid] = now
            scope.launch {
                runCatching {
                    FirestoreClient.sendStreamRequest(
                        toUid = target.uid, fromUid = currentUser.uid, fromName = displayNickname,
                        serverId = serverId, serverName = serverName, gameName = game,
                        idToken = currentUser.idToken,
                    )
                }.onFailure { streamRequestCooldown.remove(target.uid) }
            }
        }
    }

    // AppPrefs dosyadan okur: her recompose'ta değil, yalnızca ayarlar diyaloğu değişince yeniden oku
    val myJoinSoundId = remember(showProfileDialog, currentUser.uid) { AppPrefs.getJoinSoundId(currentUser.uid) }
    val userEntry = ActiveUser(
        uid      = currentUser.uid,
        username = displayNickname,
        color    = "#5865F2",
        photoURL = currentUser.photoURL,
        joinSound = myJoinSoundId,
    )

    // Profile settings dialog
    if (showProfileDialog) {
        ProfileSettingsDialog(
            currentUser = currentUser,
            onDismiss   = { showProfileDialog = false },
            onSignOut   = onSignOut?.let { so -> { showProfileDialog = false; so() } },
            onSaved     = { newName, newPhoto ->
                onUserUpdated(newName, newPhoto)
                showProfileDialog = false
            },
        )
    }

    if (attachError.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { attachError = "" },
            containerColor   = AppColors.BgSidebar,
            title = { Text("Dosya gönderilemedi", fontWeight = FontWeight.Bold, color = AppColors.Danger) },
            text  = { Text(attachError, color = AppColors.TextSecondary, fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { attachError = "" }) { Text("Tamam", color = AppColors.Accent) } },
        )
    }

    // Invite dialog
    if (showInviteDialog && isOwner) {
        InviteDialog(
            serverId   = serverId,
            serverName = serverName,
            currentUser = currentUser,
            idToken    = currentUser.idToken,
            onDismiss  = { showInviteDialog = false },
        )
    }

    // Sunucu ayarları dialog
    if (showServerSettingsDialog) {
        ServerSettingsDialog(
            serverId    = serverId,
            serverName  = serverName,
            currentUser = currentUser,
            onDismiss   = { showServerSettingsDialog = false },
        )
    }

    // Kicked dialog — sunucu sahibi tarafından atıldıysa
    if (wasKicked) {
        AlertDialog(
            onDismissRequest = {},
            containerColor   = AppColors.BgSidebar,
            title = { Text("Sunucudan Atıldın", fontWeight = FontWeight.Bold, color = AppColors.Danger) },
            text  = { Text("Sunucu sahibi seni bu sunucudan attı.", color = AppColors.TextSecondary, fontSize = 14.sp) },
            confirmButton = {
                Button(
                    onClick = { wasKicked = false; onLeaveServer() },
                    colors  = ButtonDefaults.buttonColors(containerColor = AppColors.Accent),
                ) { Text("Tamam", color = Color.White) }
            },
        )
    }

    // PiP (küçük yapışkan pencere) — yayın aktifken her iki sekme görünümünde de erişilebilir
    // Ekran paylaşımı kaynak/kalite seçici
    if (showSharePicker) {
        ScreenSharePickerDialog(
            onDismiss = { showSharePicker = false },
            onStart   = { src, q ->
                showSharePicker = false
                if (isScreenSharing) {
                    // Yayın açık: yalnızca kaynağı değiştir (yayın, izleyiciler ve sohbet korunur)
                    ScreenShareManager.switchSource(src, q)
                    return@ScreenSharePickerDialog
                }
                showTextChannel = false  // ses kanalı görünümüne geç
                // Önceki yayından kalan sohbeti temizle, yeni yayının sohbeti boş başlasın
                streamMsgs = emptyList()
                GlobalScope.launch { runCatching { FirestoreClient.clearStreamChat(serverId, currentUser.idToken) } }
                ScreenShareManager.start(src, q)
                isScreenSharing = true
                showPiP = true   // yayını gösteren küçük yüzen oynatıcı
            },
        )
    }

    // Yayın durumunu Firestore voicePeers kaydına da yaz (UDP ulaşmadan önce bile karşı taraf "YAYINDA" görsün)
    LaunchedEffect(isScreenSharing, connectedChannelId) {
        val cid = connectedChannelId ?: return@LaunchedEffect
        if (isScreenSharing) {
            // Android'de sistem ekran yakalama izni onaylanana dek bekle; reddedilirse yazma
            var waited = 0
            while (ScreenShareManager.isActive && ScreenShareManager.localFrame.value == null && waited < 15_000) {
                delay(250); waited += 250
            }
            if (ScreenShareManager.isActive && connectedChannelId == cid) {
                runCatching { FirestoreClient.setBroadcastingStatus(serverId, currentUser.uid, true, currentUser.idToken) }
            }
        } else {
            runCatching { FirestoreClient.setBroadcastingStatus(serverId, currentUser.uid, false, currentUser.idToken) }
        }
    }

    // Yayın bitince (her yolla) yayın sohbeti silinir ve Firestore yayın bayrağı kapatılır
    DisposableEffect(isScreenSharing) {
        val wasSharing = isScreenSharing
        val token = currentUser.idToken
        val myUid = currentUser.uid
        onDispose {
            if (wasSharing) GlobalScope.launch {
                runCatching { FirestoreClient.setBroadcastingStatus(serverId, myUid, false, token) }
                runCatching { FirestoreClient.clearStreamChat(serverId, token) }
            }
        }
    }

    // Yakalama kendiliğinden bittiyse (pencere kapandı vb.) paylaşım durumunu sıfırla
    LaunchedEffect(isScreenSharing) {
        while (isScreenSharing) {
            delay(1_000)
            if (!ScreenShareManager.isActive) {
                isScreenSharing = false
                showPiP = false
            }
        }
    }

    // ── Yayın sohbeti: durum + yoklama + gönderim ana pencerede; yayın penceresi yalnızca gösterir ──
    // Yoklama yalnızca yayın penceresi açıkken çalışır; pencere kapanınca coroutine iptal olur.
    // Bellekteki son mesajın zaman damgasından sonrasını sorar (önceki mesajlar yeniden okunmaz).
    LaunchedEffect(serverId, showPiP) {
        if (!showPiP) return@LaunchedEffect
        val chatBackoff = PollBackoff(baseMs = 3_000, maxMs = 15_000, unfocusedMs = 15_000)
        while (isActive) {
            var chatChanged = false
            runCatching {
                val real = streamMsgs.filter { !it.id.startsWith("pending-") }
                val last = real.maxOfOrNull { it.timestamp } ?: 0L
                val fresh = FirestoreClient.listStreamChat(serverId, last, currentUser.idToken)
                if (fresh.isNotEmpty()) {
                    chatChanged = true
                    val pend = streamMsgs.filter { p ->
                        p.id.startsWith("pending-") && fresh.none { it.uid == p.uid && it.text == p.text }
                    }
                    streamMsgs = ((real + fresh).distinctBy { it.id }.sortedBy { it.timestamp } + pend).takeLast(300)
                }
            }
            delay(chatBackoff.next(chatChanged))
        }
    }

    // Yayın oynatıcısını (yeniden) aç: yayıncı için önizleme, izleyici için yayını izle
    fun openStreamFor(u: ActiveUser) {
        if (u.uid != currentUser.uid) {
            ScreenShareManager.watchUser(u.uid.hashCode())
            isAttemptingReceive = true
        }
        showPiP = true
    }

    if (showPiP) {
        PiPStreamWindow(
            isSelfView       = isScreenSharing,
            startInFullscreen = !isScreenSharing,
            peerVolume     = streamVolume,
            onVolumeChange = { setStreamVolume(it) },
            onClose        = {
                showPiP = false
                // Yayıncının önizleme penceresini kapatması yayını bitirmez (uygulamadaki
                // "Paylaşımı Durdur" ile biter); izleyici için pencere kapanınca izleme biter.
                if (!isScreenSharing) {
                    ScreenShareManager.stopReceiver()
                    isAttemptingReceive = false
                }
            },
            chatPanel      = {
                StreamChatPanel(
                    messages     = streamMsgs,
                    onSend       = { sendStreamChatMessage(it) },
                    error        = streamChatError,
                    onErrorShown = { streamChatError = "" },
                    modifier     = Modifier.fillMaxSize(),
                )
            },
        )
    }

    // ── Sunucu görsel URL'si — tek seferlik çekme ────────────────────────────
    LaunchedEffect(serverId, "image") {
        runCatching {
            ServerIcons.urls[serverId] = FirestoreClient.getServerImageUrl(serverId, currentUser.idToken)
        }
    }

    // ── Poll channels + active users every 3 s ────────────────────────────────
    LaunchedEffect(serverId, "channels") {
        var prevUsers = mapOf<String, List<ActiveUser>>()
        var firstPoll = true
        // Boştayken 5 sn → 60 sn (odak dışında en az 30 sn). Ses kanalındayken odak ayrımı yok, en çok 10 sn.
        // "Yeni veri" = bir önceki ham sonuçtan FARKLI olması.
        var prevSnapshot: Pair<List<VoiceChannel>, Map<String, List<ActiveUser>>>? = null
        val idleBo  = PollBackoff(baseMs = 5_000, maxMs = 60_000, unfocusedMs = 30_000)
        val voiceBo = PollBackoff(baseMs = 5_000, maxMs = 10_000)
        fun nextDelay(changed: Boolean): Long =
            if (connectedChannelId != null) voiceBo.next(changed, ignoreFocus = true) else idleBo.next(changed)
        while (true) {
            var changedCh = false
            try {
                // Tek istek: kanallar + aktif kullanıcılar. Hata/kota → mevcut görünümü koru (boşaltma).
                val snapshot = FirestoreClient.listVoiceChannelsWithUsers(serverId, currentUser.idToken)
                if (snapshot == null || snapshot.first.isEmpty()) {
                    loading = false
                    delay(nextDelay(false))
                    continue
                }
                val fetched = snapshot.first
                changedCh = snapshot != prevSnapshot
                prevSnapshot = snapshot
                channels = fetched
                VoiceStateCache.channels[serverId] = fetched
                val newUsers = mutableMapOf<String, List<ActiveUser>>()
                for (ch in fetched) {
                    val fetchedUsers = snapshot.second[ch.id] ?: emptyList()
                    // Yeni yazımdan sonra kısa süre boş gelirse, bağlı olduğumuz kanalın listesini koru.
                    newUsers[ch.id] = if (fetchedUsers.isEmpty() && ch.id == connectedChannelId)
                        channelUsers[ch.id] ?: emptyList()
                    else
                        fetchedUsers
                }
                // Hayalet temizliği: bağlı olmadığım (veya geçiş yaptığım) kanallarda
                // adım kalmışsa (uygulama kapanışı, sunucu değişimi vb.) kendimi çıkar.
                val keepId = connectedChannelId ?: joiningChannelId
                for (ch in fetched) {
                    val list = newUsers[ch.id] ?: continue
                    if (ch.id != keepId && ch.id != joiningChannelId && list.any { it.uid == currentUser.uid }) {
                        val cleaned = list.filter { it.uid != currentUser.uid }
                        runCatching {
                            FirestoreClient.setChannelActiveUsers(serverId, ch.id, cleaned, currentUser.idToken)
                            newUsers[ch.id] = cleaned
                        }
                    }
                }
                // Kendi kendini onar: ses kanalına bağlıyım ama listede yoksam (yarış durumu,
                // başkasının üzerine yazması, geçici hata) kendimi geri ekle.
                val myCh = connectedChannelId
                if (myCh != null && joiningChannelId == null && fetched.any { it.id == myCh }) {
                    var list = newUsers[myCh] ?: emptyList()
                    if (list.none { it.uid == currentUser.uid }) {
                        // Bayat anlık görüntüyle başkalarının üstüne yazmamak için taze oku
                        // (bu poll, kanala katılmadan önce başlamış olabilir)
                        runCatching { list = FirestoreClient.getChannelActiveUsers(serverId, myCh, currentUser.idToken) }
                    }
                    if (list.any { it.uid == currentUser.uid }) newUsers[myCh] = list
                    else if (connectedChannelId == myCh) {
                        val restored = list + userEntry
                        runCatching {
                            FirestoreClient.setChannelActiveUsers(serverId, myCh, restored, currentUser.idToken)
                            newUsers[myCh] = restored
                        }
                    }
                }
                // Join/leave ses efektleri — ilk poll'da ses çalma
                if (!firstPoll) {
                    // Yalnızca bağlı olunan ses kanalı için (spam olmasın)
                    val chId = connectedChannelId
                    if (chId != null) {
                        val oldUids = (prevUsers[chId] ?: emptyList()).map { it.uid }.toSet()
                        val newUids = (newUsers[chId] ?: emptyList()).map { it.uid }.toSet()
                        val joined  = newUids - oldUids - currentUser.uid
                        val left    = oldUids - newUids - currentUser.uid
                        if (joined.isNotEmpty()) {
                            // Özel giriş sesi: en çok bir klip/poll, 3'ten fazla kişi birden girerse varsayılan çan (spam)
                            val custom = if (joined.size <= 3 && !AppPrefs.muteCustomJoinSounds)
                                (newUsers[chId] ?: emptyList()).firstOrNull {
                                    it.uid in joined && it.joinSound.isNotEmpty() && !AppPrefs.isJoinSoundMuted(it.uid)
                                }
                            else null
                            if (custom != null) {
                                val token = currentUser.idToken
                                launch(Dispatchers.IO) {
                                    val clip = com.furcord.voice.JoinSounds.fetchCached(custom.joinSound, token)
                                    if (clip != null) com.furcord.voice.JoinSounds.play(clip)
                                    else com.furcord.platform.SoundEffect.playJoin()
                                }
                            } else com.furcord.platform.SoundEffect.playJoin()
                        }
                        if (left.isNotEmpty())   com.furcord.platform.SoundEffect.playLeave()
                    }
                }
                prevUsers  = newUsers
                firstPoll  = false
                channelUsers = newUsers
                VoiceStateCache.users[serverId] = newUsers
                loading = false
            } catch (_: Exception) {
                loading = false
            }
            delay(nextDelay(changedCh))
        }
    }

    // ── Poll chat messages — timestamp cursor (kota tasarrufu) ───────────────
    LaunchedEffect(serverId, "messages") {
        val msgBackoff = PollBackoff(baseMs = 4_000, maxMs = 30_000, unfocusedMs = 30_000)
        while (true) {
            var newMsgsArrived = false
            try {
                // Son bilinen timestamp'ten sonrasını çek; 0L ise ilk yükleme (full fetch)
                val lastTs = messages.filter { !it.id.startsWith("pending-") && !it.id.startsWith("img-pending-") }
                    .maxOfOrNull { it.timestamp } ?: 0L
                val newMsgs = FirestoreClient.listMessagesSince(serverId, lastTs, currentUser.idToken)
                // Windows bildirimi: başkasından yeni mesaj geldi ve bu sohbet şu an görünmüyor
                if (lastTs > 0L) {
                    val known    = messages.map { it.id }.toSet()
                    val incoming = newMsgs.filter { it.uid != currentUser.uid && it.id !in known }
                    val visible  = com.furcord.ui.Notifier.windowFocused &&
                        com.furcord.ui.Notifier.visibleServerId == serverId && showTextChannel
                    if (incoming.isNotEmpty() && !visible) {
                        // Ekstra okuma yok: zaten çekilen mesajlar okunmamış özetine işlenir
                        com.furcord.auth.ServerUnreadRepository.onLocalIncoming(serverId, serverName, incoming)
                        val m = incoming.last()
                        val body = m.text.ifBlank { "📎 Bir dosya gönderdi" } +
                            if (incoming.size > 1) "  (+${incoming.size - 1} mesaj)" else ""
                        com.furcord.ui.Notifier.notifyServerMessage(serverName, m.username, body)
                    }
                }
                if (newMsgs.isNotEmpty()) {
                    newMsgsArrived = true
                    val hasPending = messages.any { it.id.startsWith("pending-") || it.id.startsWith("img-pending-") }
                    val wasAtBottom = messages.isEmpty() || listState.layoutInfo.let { info ->
                        val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                        last >= messages.size - 2
                    }
                    // Optimistic mesajları kaldır, gerçek mesajları birleştir
                    val confirmed = (messages.filter { !it.id.startsWith("pending-") && !it.id.startsWith("img-pending-") } + newMsgs)
                        .distinctBy { it.id }
                        .sortedBy { it.timestamp }
                    val withPending = if (hasPending)
                        confirmed + messages.filter { it.id.startsWith("pending-") || it.id.startsWith("img-pending-") }
                    else confirmed
                    messages = withPending
                    MessageStore.set(serverId, confirmed)
                    if (wasAtBottom) listState.animateScrollToItem(withPending.size - 1)
                }
            } catch (_: Exception) {}
            // Sohbet şu an görünüyorsa bu sunucu okundu sayılır (yalnızca değişimde yazar)
            if (com.furcord.ui.Notifier.windowFocused &&
                com.furcord.ui.Notifier.visibleServerId == serverId && showTextChannel) {
                com.furcord.auth.ServerUnreadRepository.markRead(serverId)
            }
            // "yazıyor..." okuması: yalnızca odaktayken, kanal görünürken ve başka çevrimiçi biri varken (+1 okuma/tur)
            val typingVisible = com.furcord.ui.Notifier.windowFocused &&
                com.furcord.ui.Notifier.visibleServerId == serverId && showTextChannel &&
                presenceUsers.any { it.uid != currentUser.uid }
            if (typingVisible) {
                val rows = runCatching { FirestoreClient.listServerTyping(serverId, currentUser.idToken) }.getOrDefault(emptyList())
                val nowMs = System.currentTimeMillis()
                val names = rows.filter { (uid, _, at) ->
                    uid != currentUser.uid && nowMs - at < TYPING_DISPLAY_TTL_MS &&
                        messages.none { it.uid == uid && it.timestamp >= at }
                }.map { it.second.ifBlank { "Birisi" } }
                typingNames = names
                typingUntil = nowMs + TYPING_DISPLAY_TTL_MS
                if (names.isNotEmpty()) lastActivity = nowMs
            } else if (typingNames.isNotEmpty()) {
                typingNames = emptyList()
            }
            if (newMsgsArrived) lastActivity = System.currentTimeMillis()
            val hot = System.currentTimeMillis() - lastActivity < TYPING_HOT_WINDOW_MS
            val next = msgBackoff.next(newMsgsArrived || typingNames.isNotEmpty())
            delay(if (hot) minOf(next, 4_000L) else next)
        }
    }

    // Ağ kullanmadan süre dolunca "yazıyor..." kaybolsun
    LaunchedEffect(typingUntil) {
        val w = typingUntil - System.currentTimeMillis()
        if (w > 0) delay(w)
        if (System.currentTimeMillis() >= typingUntil) typingNames = emptyList()
    }

    // ── Yukarı kaydırınca eski mesajlar (cursor tabanlı sayfalama: timestamp < en eski) ──
    LaunchedEffect(serverId, "olderMessages") {
        var exhausted = false
        var loadingOlder = false
        snapshotFlow { listState.firstVisibleItemIndex to messages.size }
            .collect { (first, size) ->
                if (first > 1 || size < 20 || exhausted || loadingOlder) return@collect
                val oldest = messages.firstOrNull { !it.id.startsWith("pending-") && !it.id.startsWith("img-pending-") }
                    ?: return@collect
                loadingOlder = true
                try {
                    val older = FirestoreClient.listMessagesBefore(serverId, oldest.timestamp, 30, currentUser.idToken)
                    if (older.isEmpty()) { exhausted = true } else {
                        val known = messages.map { it.id }.toSet()
                        val add = older.filter { it.id !in known }
                        if (add.isNotEmpty()) {
                            messages = (add + messages).sortedBy { it.timestamp }
                            listState.scrollToItem(add.size + first)   // görünür konumu koru
                        } else exhausted = true
                    }
                } catch (_: Exception) {
                } finally { loadingOlder = false }
            }
    }

    // ── Sunucuya girince en son mesajdan başla (görseller/yerleşim oturana dek birkaç kez sabitle) ──
    LaunchedEffect(serverId, "scrollToLatest") {
        snapshotFlow { messages.size }.first { it > 0 }
        repeat(4) {
            listState.scrollToItem((messages.size - 1).coerceAtLeast(0))
            delay(250)
        }
    }
    // ── Presence heartbeat — 30s'de bir yaz ─────────────────────────────────
    LaunchedEffect(serverId, currentUser.uid) {
        while (true) {
            runCatching {
                FirestoreClient.upsertPresence(serverId, currentUser.uid, displayNickname, currentUser.photoURL, currentUser.idToken,
                    game = if (AppPrefs.showGameActivity) GameActivity.current.value else "")
            }
            delay(30_000)
        }
    }

    // ── Presence poll — 5s'de bir oku ────────────────────────────────────────
    LaunchedEffect(serverId, "presence") {
        // Sunucu tarafında süzülen sorgu; sonuç öncekinden FARKLI değilse 15 sn → 60 sn, odak dışında 60 sn.
        // Karşılaştırmada kendi kullanıcım hariç tutulur (kendi kalp atışım "yeni veri" sayılmaz).
        val backoff = PollBackoff(baseMs = 15_000, maxMs = 60_000, unfocusedMs = 60_000)
        var prevOthers: List<ActiveUser>? = null
        while (true) {
            var changed = false
            runCatching {
                val fetched = FirestoreClient.listPresence(serverId, currentUser.idToken)
                val others = fetched.filter { it.uid != currentUser.uid }
                changed = others != prevOthers
                prevOthers = others
                if (fetched != presenceUsers) presenceUsers = fetched
            }
            delay(backoff.next(changed))
        }
    }

    // ── Konuşma göstergesi — her 100ms güncelle ─────────────────────────────
    LaunchedEffect(Unit, "speaking") {
        while (true) {
            delay(100L)
            val allHashSet = latestChannelUsers.values.flatten()
                .map { it.uid.hashCode() }
                .toMutableSet()
            allHashSet += currentUser.uid.hashCode()
            speakingSet = allHashSet.filter { VoiceEngine.isSpeaking(it) }.toSet()
        }
    }

    // ── Ses bağlantı durumunu üst katmana bildir (arka planda canlı tutmak için) ──
    LaunchedEffect(connectedChannelId) { onVoiceConnectedChange(connectedChannelId != null) }

    // ── Ses kanalı kronometresi ────────────────────────────────────────
    LaunchedEffect(connectedChannelId) {
        if (connectedChannelId != null) {
            connectedSinceMs = System.currentTimeMillis()
        } else {
            connectedSinceMs = null
            voiceTimerStr = ""
        }
    }
    LaunchedEffect(Unit, "voiceTimer") {
        while (true) {
            delay(1000L)
            val since = connectedSinceMs
            if (since != null) {
                val elapsed = (System.currentTimeMillis() - since) / 1000L
                voiceTimerStr = "%d:%02d".format(elapsed / 60, elapsed % 60)
            }
        }
    }

    // ── Cleanup on dispose ────────────────────────────────────────────────────
    DisposableEffect(Unit) {
        onDispose {
            val cid     = latestConnectedId
            val prev    = latestChannelUsers
            val uid     = currentUser.uid
            val token   = currentUser.idToken
            // Yalnızca bu ekran ses oturumunu tutuyorsa durdur (başka sunucu devralmış olabilir)
            if (cid != null) {
                ScreenShareManager.stop()
                ScreenShareManager.stopReceiverFull()
                VoiceEngine.stop()
                if (VoiceSession.ownerServerId == serverId) {
                    VoiceSession.ownerServerId = null
                    VoiceSession.disconnect = null
                }
            }
            // runBlocking kullanarak JVM kapanmadan önce cleanup tamamlansın
            kotlinx.coroutines.runBlocking {
                if (cid != null) {
                    runCatching {
                        FirestoreClient.setChannelActiveUsers(
                            serverId, cid,
                            (prev[cid] ?: emptyList()).filter { it.uid != uid },
                            token,
                        )
                    }
                    runCatching { FirestoreClient.removeVoicePeer(serverId, uid, token) }
                }
                runCatching { FirestoreClient.deletePresence(serverId, uid, token) }
            }
        }
    }

    // ── Voice peers polling ───────────────────────────────────────────────────
    LaunchedEffect(connectedChannelId) {
        val cid = connectedChannelId
        if (cid == null) {
            remoteBroadcastingUids = emptySet()
            VoiceEngine.updatePeers(emptyList())
            return@LaunchedEffect
        }
        // Katılımcı değiştiğinde hemen, kanalda başka kişi varken de yayın/IP güncellemeleri için 3.5 sn'de bir okunur.
        var lastUids: Set<String>? = null
        var lastFetchMs = 0L
        var lastPeerCount = 0
        var retries = 0
        while (true) {
            val uids = (channelUsers[cid] ?: emptyList()).map { it.uid }.filter { it != currentUser.uid }.toSet()
            val now = System.currentTimeMillis()
            val changed = uids != lastUids
            val retryDue = !changed && lastPeerCount < uids.size &&
                now - lastFetchMs >= (if (retries < 10) 2_000L else 10_000L)
            val periodicRefresh = !changed && uids.isNotEmpty() && now - lastFetchMs >= 3_500L
            if (changed || retryDue || periodicRefresh) {
                try {
                    val peers = FirestoreClient.getVoicePeers(serverId, cid, currentUser.idToken)
                        .filter { it.uid != currentUser.uid }
                    VoiceEngine.updatePeers(peers)
                    val liveFromFs = peers.filter { it.isBroadcasting }.map { it.uid }.toSet()
                    remoteBroadcastingUids = liveFromFs
                    liveFromFs.firstOrNull()?.let { ScreenShareManager.hintBroadcaster(it.hashCode()) }
                    lastUids = uids
                    lastPeerCount = peers.size
                    retries = if (changed) 0 else retries + 1
                } catch (_: Exception) {}
                lastFetchMs = now
            }
            delay(1_000)   // yalnızca bellekteki listeye bakar, ağ isteği yok
        }
    }

    // ── Sync mute/deafen state with VoiceEngine ───────────────────────────────
    // Yalnızca bu ekranın bağlı olduğu bir ses oturumu varken motora yazılır (başka sunucu ekranı açılınca
    // bağlı oturumun sessiz/sağır durumu sıfırlanmasın); bağlanınca arayüzdeki durum motora uygulanır.
    LaunchedEffect(isMuted, connectedChannelId)    { if (connectedChannelId != null) VoiceEngine.isMuted    = isMuted    }
    LaunchedEffect(isDeafened, connectedChannelId) { if (connectedChannelId != null) VoiceEngine.isDeafened = isDeafened }

    // VoiceEngine bayrakları arayüz dışında da değişebilir (Android ses odağı kaybı, bağlantı kopması):
    // arayüz düğmeleri gerçek durumu yansıtsın. Yalnızca motordaki DEĞİŞİKLİĞE tepki verir → kullanıcı
    // dokunuşuyla yarışmaz. Mobilde ayrıca son ses hatası (VoiceEngine.lastError) yüzeye çıkarılır.
    LaunchedEffect(Unit) {
        var lastM = VoiceEngine.isMuted
        var lastD = VoiceEngine.isDeafened
        while (isActive) {
            delay(300)
            val em = VoiceEngine.isMuted
            val ed = VoiceEngine.isDeafened
            if (em != lastM) { lastM = em; if (isMuted != em) isMuted = em }
            if (ed != lastD) { lastD = ed; if (isDeafened != ed) isDeafened = ed }
            if (isMobile && connectedChannelId != null) {
                val e = VoiceEngine.lastError
                if (e != voiceError) voiceError = e
            }
        }
    }

    // ── Sunucu sahipliğini yükle ──────────────────────────────────────────────
    LaunchedEffect(serverId) {
        runCatching {
            val cu = FirestoreClient.getServerCreatorUid(serverId, currentUser.idToken)
            creatorUid = cu
            isOwner = (cu == currentUser.uid)
        }
    }

    // ── Üye kaydı: sunucuya girince kendini üye listesine yaz (atıldıysa yazma) ──
    LaunchedEffect(serverId, currentUser.uid, displayNickname, currentUser.photoURL) {
        val kicked = runCatching { FirestoreClient.isKicked(serverId, currentUser.uid, currentUser.idToken) }
            .getOrDefault(false)
        if (!kicked) FirestoreClient.upsertMember(serverId, currentUser.uid, displayNickname, currentUser.photoURL, currentUser.idToken)
    }

    // ── Üye listesi — 20 sn'de bir ──────────────────────────────────────────
    LaunchedEffect(serverId, "members") {
        // Sonuç öncekinden FARKLI değilse aralık 20 sn → 60 sn'ye uzar; odak dışında 60 sn
        val backoff = PollBackoff(baseMs = 20_000, maxMs = 600_000, unfocusedMs = 60_000)
        var prev: List<ActiveUser>? = null
        while (true) {
            var changed = false
            runCatching {
                val fetched = FirestoreClient.listMembers(serverId, currentUser.idToken)
                changed = fetched != prev
                prev = fetched
                if (fetched.isNotEmpty() && fetched != members) members = fetched
            }
            delay(backoff.next(changed))
        }
    }

    // ── Sabit "Genel" ses kanalı: sahip, yoksa oluşturur ────────────────────
    LaunchedEffect(serverId, isOwner, loading) {
        if (!isOwner || loading) return@LaunchedEffect
        val hasGeneral = channels.any { it.id == FirestoreClient.DEFAULT_VOICE_CHANNEL_ID || it.name.equals("Genel", ignoreCase = true) }
        if (!hasGeneral) runCatching {
            FirestoreClient.ensureDefaultVoiceChannel(serverId, currentUser.idToken)
            channels = listOf(VoiceChannel(FirestoreClient.DEFAULT_VOICE_CHANNEL_ID, "Genel")) + channels
        }
    }

    /** Kullanıcıyı sunucudan atar: atıldı işareti + üyelikten çıkarma + ses kanallarından silme. */
    fun kickMember(targetUid: String) {
        if (targetUid == currentUser.uid || targetUid == creatorUid) return
        scope.launch {
            runCatching { FirestoreClient.kickUser(serverId, targetUid, currentUser.idToken) }
            runCatching { FirestoreClient.removeMember(serverId, targetUid, currentUser.idToken) }
            members = members.filter { it.uid != targetUid }
            presenceUsers = presenceUsers.filter { it.uid != targetUid }
            val affected = channelUsers.filterValues { list -> list.any { it.uid == targetUid } }.keys
            channelUsers = channelUsers.mapValues { (_, users) -> users.filter { it.uid != targetUid } }
            affected.forEach { cid ->
                runCatching {
                    FirestoreClient.setChannelActiveUsers(serverId, cid, channelUsers[cid] ?: emptyList(), currentUser.idToken)
                }
            }
            runCatching { FirestoreClient.removeVoicePeer(serverId, targetUid, currentUser.idToken) }
            runCatching { FirestoreClient.deletePresence(serverId, targetUid, currentUser.idToken) }
        }
    }

    // ── Kicked polling — 5s'de bir kontrol et ────────────────────────────────
    LaunchedEffect(serverId, currentUser.uid) {
        // Sonuç öncekinden FARKLI değilse 20 sn → 60 sn'ye uzar; odak dışında 60 sn
        val backoff = PollBackoff(baseMs = 20_000, maxMs = 60_000, unfocusedMs = 60_000)
        var prevKicked: Boolean? = null
        var changed = true   // ilk bekleme baz aralık (20 sn) olsun
        while (true) {
            delay(backoff.next(changed))
            changed = false
            if (!isOwner) {
                runCatching {
                    val kicked = FirestoreClient.isKicked(serverId, currentUser.uid, currentUser.idToken)
                    changed = kicked != prevKicked
                    prevKicked = kicked
                    if (kicked) {
                        // Kicked kaydını temizle, ses bırak, sunucudan çık
                        FirestoreClient.clearKickedFlag(serverId, currentUser.uid, currentUser.idToken)
                        com.furcord.auth.RecentServers.remove(serverId)
                        val cid = connectedChannelId
                        if (cid != null) {
                            runCatching {
                                FirestoreClient.setChannelActiveUsers(
                                    serverId, cid,
                                    (channelUsers[cid] ?: emptyList()).filter { it.uid != currentUser.uid },
                                    currentUser.idToken,
                                )
                                FirestoreClient.removeVoicePeer(serverId, currentUser.uid, currentUser.idToken)
                            }
                            ScreenShareManager.stop()
                            ScreenShareManager.stopReceiverFull()
                            isScreenSharing = false
                            showPiP = false
                            VoiceEngine.stop()
                            connectedChannelId = null
                        }
                        wasKicked = true
                    }
                }
            }
        }
    }

    // ── Leave channel (suspend) — hem manuel çıkış hem başka sunucuya geçişte kullanılır ──
    suspend fun leaveChannelSuspend() {
        val cid = connectedChannelId ?: return
        try {
            FirestoreClient.setChannelActiveUsers(
                serverId, cid,
                (channelUsers[cid] ?: emptyList()).filter { it.uid != currentUser.uid },
                currentUser.idToken,
            )
        } catch (_: Exception) {}
        runCatching { FirestoreClient.removeVoicePeer(serverId, currentUser.uid, currentUser.idToken) }
        ScreenShareManager.stop()
        ScreenShareManager.stopReceiverFull()
        isScreenSharing = false
        showPiP = false
        VoiceEngine.stop()
        connectedChannelId = null
        if (VoiceSession.ownerServerId == serverId) {
            VoiceSession.ownerServerId = null
            VoiceSession.disconnect = null
        }
    }

    // ── Join channel ──────────────────────────────────────────────────────────
    fun joinChannel(ch: VoiceChannel) {
        if (connectedChannelId == ch.id) {
            // Zaten bu ses kanalında bağlıyız — ses kanalı görünümüne geç
            showTextChannel = false
            selectedChannelId = ch.id
            return
        }
        joiningChannelId = ch.id
        scope.launch {
            // Başka bir sunucuda ses bağlantısı varsa önce onu kapat
            val otherOwner = VoiceSession.ownerServerId
            if (otherOwner != null && otherOwner != serverId) {
                runCatching { VoiceSession.disconnect?.invoke() }
                if (VoiceSession.ownerServerId == otherOwner) {
                    VoiceSession.ownerServerId = null
                    VoiceSession.disconnect = null
                }
            }
            val prevId = connectedChannelId
            if (prevId != null) {
                try {
                    val updatedPrev = (channelUsers[prevId] ?: emptyList()).filter { it.uid != currentUser.uid }
                    FirestoreClient.setChannelActiveUsers(serverId, prevId, updatedPrev, currentUser.idToken)
                    channelUsers = channelUsers + (prevId to updatedPrev)
                } catch (_: Exception) {}
                // Eski kanaldan ses bağlantısını kes
                runCatching { FirestoreClient.removeVoicePeer(serverId, currentUser.uid, currentUser.idToken) }
                ScreenShareManager.stop()
                ScreenShareManager.stopReceiverFull()
                VoiceEngine.stop()
            }
            try {
                val existing = (channelUsers[ch.id] ?: emptyList()).filter { it.uid != currentUser.uid }
                val updated  = existing + userEntry
                FirestoreClient.setChannelActiveUsers(serverId, ch.id, updated, currentUser.idToken)
                // Yerel state'i hemen güncelle — 3s poll'u bekleme
                channelUsers = channelUsers + (ch.id to updated)
            } catch (_: Exception) {}
            connectedChannelId = ch.id
            joiningChannelId   = null
            selectedChannelId  = ch.id
            showTextChannel    = false   // ses kanalına geçildiğinde # genel deselect
            VoiceSession.ownerServerId = serverId
            VoiceSession.disconnect    = { leaveChannelSuspend() }
            VoiceEngine.channelLabel   = ch.name
            VoiceEngine.externalDisconnect = { scope.launch { leaveChannelSuspend() } }
            // Opsiyonel relay: JVM argümanlarıyla verilebilir.
            val relayHost = com.furcord.platform.PlatformConfig.get("relay.host")?.trim().orEmpty()
            val relayPort = com.furcord.platform.PlatformConfig.get("relay.port")?.toIntOrNull()
            VoiceEngine.relayServer = if (relayHost.isNotEmpty() && relayPort != null) {
                relayHost to relayPort
            } else {
                null
            }
            // Ses motorunu başlat ve Firestore'a bağlantı bilgimizi yaz
            val started = VoiceEngine.start(currentUser.uid.hashCode(), ch.id)
            if (started) {
                runCatching {
                    FirestoreClient.setVoicePeer(
                        serverId       = serverId,
                        channelId      = ch.id,
                        uid            = currentUser.uid,
                        ip             = VoiceEngine.localPublicIp,
                        port           = VoiceEngine.localPort,
                        idToken        = currentUser.idToken,
                        lanIp          = VoiceEngine.localLanIp,
                        lanPort        = VoiceEngine.localLanPort,
                        isBroadcasting = isScreenSharing,
                    )
                }
            }
            // Ekran paylaşımı alıcısını başlat (yayın yoksa boşta kalır)
            ScreenShareManager.startReceiver()
        }
    }

    // ── Leave channel ─────────────────────────────────────────────────────────
    fun leaveChannel() {
        if (connectedChannelId == null) return
        scope.launch { leaveChannelSuspend() }
    }

    /** Sabit "Genel" kanal mı (silinemez)? */
    fun isDefaultChannel(ch: VoiceChannel): Boolean =
        ch.id == FirestoreClient.DEFAULT_VOICE_CHANNEL_ID ||
            (channels.none { it.id == FirestoreClient.DEFAULT_VOICE_CHANNEL_ID } &&
                channels.firstOrNull { it.name.equals("Genel", ignoreCase = true) }?.id == ch.id)

    // Bağlı olduğum kanal silindiyse Genel'e geç
    LaunchedEffect(channels, connectedChannelId) {
        val cid = connectedChannelId ?: return@LaunchedEffect
        if (channels.isNotEmpty() && channels.none { it.id == cid } && joiningChannelId == null) {
            channels.firstOrNull { isDefaultChannel(it) }?.let { joinChannel(it) } ?: leaveChannel()
        }
    }

    // Sunucu sahibi beni başka ses kanalına taşıdıysa geç (yalnızca ses kanalındayken)
    LaunchedEffect(connectedChannelId, "voiceMove") {
        if (connectedChannelId == null) return@LaunchedEffect
        while (true) {
            delay(10_000)   // ses kanalındayken odak ayrımı yok (küçültülmüşken de çalışır)
            val target = runCatching { FirestoreClient.getVoiceMove(serverId, currentUser.uid, currentUser.idToken) }.getOrNull()
                ?: continue
            FirestoreClient.clearVoiceMove(serverId, currentUser.uid, currentUser.idToken)
            val ch = channels.find { it.id == target }
            if (ch != null && ch.id != connectedChannelId && joiningChannelId == null) {
                joinChannel(ch)
            }
        }
    }

    /** Sürükle-bırak: [user]'ı [target] kanalına taşır. */
    fun moveUserTo(user: ActiveUser, target: VoiceChannel) {
        if (user.uid == currentUser.uid) { joinChannel(target); return }
        if (!isOwner) return
        // Anında görsel geri bildirim; kalıcı durum hedef kullanıcının istemcisi taşınınca yazılır
        channelUsers = channelUsers.mapValues { (cid, list) ->
            val without = list.filter { it.uid != user.uid }
            if (cid == target.id) without + user else without
        }.let { if (target.id !in it) it + (target.id to listOf(user)) else it }
        scope.launch {
            runCatching { FirestoreClient.requestVoiceMove(serverId, user.uid, target.id, currentUser.idToken) }
        }
    }

    fun createChannel(name: String) {
        val clean = name.trim().take(40)
        if (clean.isEmpty() || !isOwner) return
        scope.launch {
            runCatching {
                FirestoreClient.createVoiceChannel(serverId, clean, channels.size, currentUser.idToken)
                val fetched = FirestoreClient.listVoiceChannels(serverId, currentUser.idToken)
                if (fetched.isNotEmpty()) channels = fetched
            }
        }
    }

    fun deleteChannel(ch: VoiceChannel) {
        if (!isOwner || isDefaultChannel(ch)) return
        scope.launch {
            runCatching {
                FirestoreClient.deleteVoiceChannel(serverId, ch.id, currentUser.idToken)
                channels = channels.filter { it.id != ch.id }
                channelUsers = channelUsers - ch.id
                channelBounds.remove(ch.id)
            }
        }
    }

    // ── Send image ────────────────────────────────────────────────────────────
    suspend fun sendFilesSequential(files: List<File>) {
        withContext(Dispatchers.Main) { sendingImage = true }
        val pendingIds = mutableSetOf<String>()
        try {
            val base = System.currentTimeMillis()
            files.forEachIndexed { idx, f ->
                if (!f.exists() || f.isDirectory) return@forEachIndexed
                // Küçük görseller mesaja gömülür, video/büyük dosyalar parçalı yüklenir
                val attUrl = com.furcord.download.Attachments.prepare(f, currentUser.idToken)
                val pid = "img-pending-$base-$idx"
                val optimistic = ChatMessage(
                    id = pid,
                    uid = currentUser.uid, username = displayNickname,
                    photoURL = currentUser.photoURL, text = "",
                    timestamp = System.currentTimeMillis(), imageUrl = attUrl,
                )
                pendingIds += pid
                withContext(Dispatchers.Main) { messages = messages + optimistic }
                FirestoreClient.sendMessage(
                    serverId = serverId, uid = currentUser.uid,
                    username = displayNickname, photoURL = currentUser.photoURL,
                    text = "", idToken = currentUser.idToken,
                    imageUrl = attUrl,
                )
            }
            val fetched = FirestoreClient.listMessages(serverId, currentUser.idToken)
            withContext(Dispatchers.Main) {
                if (fetched.isNotEmpty()) { messages = fetched; MessageStore.set(serverId, fetched) }
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                messages = messages.filter { it.id !in pendingIds }
                attachError = e.message ?: "Dosya gönderilemedi."
            }
        }
        withContext(Dispatchers.Main) { sendingImage = false }
    }

    fun sendImage() {
        if (sendingImage) return
        scope.launch(Dispatchers.IO) {
            val selectedFile = com.furcord.platform.pickFile("Dosya Seç (görsel, GIF, video…)") ?: return@launch
            sendFilesSequential(listOf(selectedFile))
        }
    }

    fun sendDroppedFiles(files: List<File>) {
        if (sendingImage) { attachError = "Önceki dosya gönderiliyor, lütfen bekleyin."; return }
        if (files.any { it.isDirectory }) { attachError = "Klasörler gönderilemez."; return }
        val list = files.filter { it.exists() }
        if (list.isEmpty()) return
        if (list.size > 5) { attachError = "Bir seferde en fazla 5 dosya gönderilebilir."; return }
        sendingImage = true
        scope.launch(Dispatchers.IO) {
            try { sendFilesSequential(list) }
            finally { withContext(Dispatchers.Main) { sendingImage = false } }
        }
    }

    // ── Send message ──────────────────────────────────────────────────────────
    fun sendMessage() {
        val txt = messageText.trim()
        if (txt.isEmpty() || sendingMsg) return
        val reply = replyingTo
        // Optimistic: mesajı hemen listeye ekle
        val now = System.currentTimeMillis()
        val optimistic = ChatMessage(
            id          = "pending-$now",
            uid         = currentUser.uid,
            username    = displayNickname,
            photoURL    = currentUser.photoURL,
            text        = txt,
            timestamp   = now,
            replyToId   = reply?.id   ?: "",
            replyToUser = reply?.username ?: "",
            replyToText = quotePreviewText(reply?.text ?: "", reply?.imageUrl ?: ""),
        )
        messages = messages + optimistic
        messageText = ""
        typingThrottle.reset()
        lastActivity = now
        replyingTo  = null
        scope.launch { listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0)) }
        scope.launch {
            sendingMsg = true
            try {
                FirestoreClient.sendMessage(
                    serverId    = serverId,
                    uid         = currentUser.uid,
                    username    = displayNickname,
                    photoURL    = currentUser.photoURL,
                    text        = txt,
                    idToken     = currentUser.idToken,
                    replyToId   = reply?.id   ?: "",
                    replyToUser = reply?.username ?: "",
                    replyToText = quotePreviewText(reply?.text ?: "", reply?.imageUrl ?: "").take(120),
                )
                // @bahsetme: anılan üyelere bildirim yaz (alıcı başına 1 yazma, ek okuma yok)
                if (txt.contains('@')) {
                    val targets = members.filter { it.uid != currentUser.uid && it.username.isNotBlank() &&
                        com.furcord.auth.ServerUnreadRepository.mentions(txt, listOf(it.username)) }.map { it.uid }
                    if (targets.isNotEmpty()) runCatching {
                        FirestoreClient.sendMentionNotifs(targets, serverId, serverName, currentUser.uid,
                            displayNickname, txt, currentUser.idToken)
                    }
                }
                // Gönderim başarılı: cache'i hemen güncelle (optimistik mesaj dahil)
                // Kullanıcı Firestore fetch gelmeden önce ayrılırsa bile mesaj kaybolmaz
                MessageStore.set(serverId, messages)
                // Firestore'dan onaylı versiyonu almaya çalış
                val fetched = FirestoreClient.listMessages(serverId, currentUser.idToken)
                if (fetched.isNotEmpty()) {
                    messages = fetched
                    MessageStore.set(serverId, fetched)
                    listState.animateScrollToItem(fetched.size - 1)
                }
            } catch (_: Exception) {
                // Gönderim başarısız — optimistic mesajı kaldır
                messages = messages.filter { it.id != optimistic.id }
            }
            sendingMsg = false
        }
    }

    // ── Tepki (emoji) ekle / kaldır ──────────────────────────────────────────
    fun reactTo(msg: ChatMessage, emoji: String) {
        if (msg.id.startsWith("pending-") || msg.id.startsWith("img-pending-")) return
        // Anında göster; sunucu yanıtı gelince kesinleştir
        fun apply(id: String, r: Map<String, List<String>>) {
            messages = messages.map { if (it.id == id) it.copy(reactions = r) else it }
        }
        val users = msg.reactions[emoji].orEmpty()
        val optimistic = (if (currentUser.uid in users) msg.reactions + (emoji to users - currentUser.uid)
                          else msg.reactions + (emoji to users + currentUser.uid)).filterValues { it.isNotEmpty() }
        apply(msg.id, optimistic)
        scope.launch {
            runCatching { FirestoreClient.toggleServerReaction(serverId, msg.id, emoji, currentUser.uid, currentUser.idToken) }
                .onSuccess { apply(msg.id, it) }
                .onFailure { apply(msg.id, msg.reactions) }
        }
    }

    // ── Anket: gönder / oy ver ────────────────────────────────────────────────
    fun sendPoll(question: String, options: List<String>, multi: Boolean, durationMs: Long) {
        val now = System.currentTimeMillis()
        val ends = if (durationMs > 0) now + durationMs else 0L
        val optimistic = ChatMessage(
            id = "pending-$now", uid = currentUser.uid, username = displayNickname,
            photoURL = currentUser.photoURL, text = question, timestamp = now,
            type = "poll", pollOptions = options, pollMulti = multi, pollEnds = ends,
        )
        messages = messages + optimistic
        lastActivity = now
        scope.launch { listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0)) }
        scope.launch {
            try {
                FirestoreClient.sendMessage(
                    serverId = serverId, uid = currentUser.uid, username = displayNickname,
                    photoURL = currentUser.photoURL, text = question, idToken = currentUser.idToken,
                    pollOptions = options, pollMulti = multi, pollEnds = ends,
                )
                val fetched = FirestoreClient.listMessages(serverId, currentUser.idToken)
                if (fetched.isNotEmpty()) {
                    messages = fetched
                    MessageStore.set(serverId, fetched)
                    listState.animateScrollToItem(fetched.size - 1)
                }
            } catch (_: Exception) {
                messages = messages.filter { it.id != optimistic.id }
            }
        }
    }

    fun voteTo(msg: ChatMessage, idx: Int) {
        if (msg.id.startsWith("pending-")) return
        if (msg.pollEnds > 0 && System.currentTimeMillis() >= msg.pollEnds) return
        val cur = msg.votes[currentUser.uid].orEmpty()
        val next = if (msg.pollMulti) (if (idx in cur) cur - idx else (cur + idx).sorted())
                   else (if (cur == listOf(idx)) emptyList() else listOf(idx))
        fun apply(id: String, v: List<Int>) {
            messages = messages.map {
                if (it.id == id) it.copy(votes = if (v.isEmpty()) it.votes - currentUser.uid else it.votes + (currentUser.uid to v)) else it
            }
        }
        apply(msg.id, next)
        scope.launch {
            runCatching { FirestoreClient.votePoll(serverId, msg.id, currentUser.uid, next, currentUser.idToken) }
                .onFailure { apply(msg.id, cur) }
        }
    }

    if (showPollDialog) {
        CreatePollDialog(
            onDismiss = { showPollDialog = false },
            onCreate = { q, o, m, d -> showPollDialog = false; sendPoll(q, o, m, d) },
        )
    }

    // Başkalarının tepkilerini tazele (son 30 mesaj, yalnızca sohbet görünürken ve pencere odaktayken)
    LaunchedEffect(serverId, "reactionsRefresh") {
        while (true) {
            delay(8_000)
            if (!showTextChannel || !com.furcord.ui.Notifier.windowFocused) continue
            runCatching {
                val fresh = FirestoreClient.listRecentMessages(serverId, 30, currentUser.idToken).associateBy { it.id }
                if (fresh.isNotEmpty() && messages.any { m -> fresh[m.id]?.let { it.reactions != m.reactions || it.votes != m.votes } == true }) {
                    messages = messages.map { m -> fresh[m.id]?.let { m.copy(reactions = it.reactions, votes = it.votes) } ?: m }
                }
            }
        }
    }

    // ── Ses kanalı oluştur (sahip) ───────────────────────────────────────────
    if (showCreateChannel) {
        var newName by remember { mutableStateOf("") }
        val submit = { if (newName.isNotBlank()) { createChannel(newName); showCreateChannel = false } }
        AlertDialog(
            onDismissRequest = { showCreateChannel = false },
            containerColor   = AppColors.BgSidebar,
            title = { Text("Ses Kanalı Oluştur", fontWeight = FontWeight.Bold, color = AppColors.TextPrimary) },
            text  = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("KANAL ADI", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        color = AppColors.TextMuted, letterSpacing = 0.8.sp)
                    OutlinedTextField(
                        value         = newName,
                        onValueChange = { newName = it.take(40) },
                        singleLine    = true,
                        placeholder   = { Text("ör. Oyun", color = AppColors.TextSubtle) },
                        leadingIcon   = { Text("🔈", fontSize = 14.sp) },
                        modifier      = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                            if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) { submit(); true } else false
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor   = AppColors.Accent,
                            unfocusedBorderColor = AppColors.Outline,
                            focusedTextColor     = AppColors.TextPrimary,
                            unfocusedTextColor   = AppColors.TextPrimary,
                            cursorColor          = AppColors.Accent,
                        ),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { submit() },
                    enabled = newName.isNotBlank(),
                    colors  = ButtonDefaults.buttonColors(containerColor = AppColors.Accent),
                ) { Text("Oluştur", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateChannel = false }) { Text("İptal", color = AppColors.TextMuted) }
            },
        )
    }

    // ── Ses kanalı sil onayı ────────────────────────────────────────────────
    channelToDelete?.let { ch ->
        AlertDialog(
            onDismissRequest = { channelToDelete = null },
            containerColor   = AppColors.BgSidebar,
            title = { Text("Kanalı Sil", fontWeight = FontWeight.Bold, color = AppColors.TextPrimary) },
            text  = {
                Text("\"${ch.name}\" ses kanalı silinecek. İçindeki kullanıcılar Genel kanalına geçer.",
                    color = AppColors.TextSecondary, fontSize = 14.sp)
            },
            confirmButton = {
                Button(
                    onClick = { deleteChannel(ch); channelToDelete = null },
                    colors  = ButtonDefaults.buttonColors(containerColor = AppColors.Danger),
                ) { Text("Sil", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { channelToDelete = null }) { Text("İptal", color = AppColors.TextMuted) }
            },
        )
    }

    // ── Kullanıcıyı at onayı ────────────────────────────────────────────────
    memberToKick?.let { m ->
        AlertDialog(
            onDismissRequest = { memberToKick = null },
            containerColor   = AppColors.BgSidebar,
            title = { Text("${m.username} atılsın mı?", fontWeight = FontWeight.Bold, color = AppColors.TextPrimary) },
            text  = {
                Text("Kullanıcı sunucudan çıkarılır. Yeniden katılabilmesi için tekrar davet etmen gerekir.",
                    color = AppColors.TextSecondary, fontSize = 14.sp)
            },
            confirmButton = {
                Button(
                    onClick = { kickMember(m.uid); memberToKick = null },
                    colors  = ButtonDefaults.buttonColors(containerColor = AppColors.Danger),
                ) { Text("At", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { memberToKick = null }) { Text("İptal", color = AppColors.TextMuted) }
            },
        )
    }

    val connectedChannel = channels.find { it.id == connectedChannelId }
    val selectedChannel  = channels.find { it.id == selectedChannelId }
    val displayName      = displayNickname
    val initial          = displayName.firstOrNull()?.uppercaseChar() ?: '?'

    // ── Mobil: geri tuşu, tam ekran bayrağı, mini ses çubuğu aynası ──────────
    PlatformBackHandler(enabled = compact && isVisible && mobilePane != MobilePane.Channels && !MobileChrome.drawerOpen) {
        mobilePane = MobilePane.Channels
    }
    DisposableEffect(serverId, compact, isVisible, mobilePane) {
        MobileChrome.setImmersive("srv_$serverId", compact && isVisible && mobilePane != MobilePane.Channels)
        onDispose { MobileChrome.immersive.remove("srv_$serverId") }
    }
    if (isMobile) {
        val voiceReq = MobileVoice.openRequest
        LaunchedEffect(voiceReq) {
            if (voiceReq > 0 && isVisible && connectedChannelId != null) {
                selectedChannelId = connectedChannelId; showTextChannel = false; mobilePane = MobilePane.Voice
            }
        }
        LaunchedEffect(connectedChannelId, connectedChannel?.name) {
            if (connectedChannelId != null) {
                MobileVoice.connected = true
                MobileVoice.serverId = serverId
                MobileVoice.channelName = connectedChannel?.name.orEmpty()
                MobileVoice.toggleMute = { isMuted = !isMuted }
                MobileVoice.toggleDeafen = { isDeafened = !isDeafened }
                MobileVoice.toggleShare = {
                    if (isScreenSharing) { ScreenShareManager.stop(); isScreenSharing = false } else showSharePicker = true
                }
                MobileVoice.disconnect = { leaveChannel() }
            } else if (MobileVoice.serverId == serverId) {
                MobileVoice.clear()
                voiceError = ""
            }
        }
        LaunchedEffect(isMuted, isDeafened, isScreenSharing, voiceTimerStr, voiceError, connectedChannelId) {
            if (connectedChannelId != null) {
                MobileVoice.muted = isMuted; MobileVoice.deafened = isDeafened
                MobileVoice.sharing = isScreenSharing; MobileVoice.timer = voiceTimerStr
                MobileVoice.error = voiceError
            }
        }
        DisposableEffect(serverId) { onDispose { if (MobileVoice.serverId == serverId) MobileVoice.clear() } }
    }
    val showText = if (compact) mobilePane == MobilePane.Chat else showTextChannel

    var sidebarWidth by remember { mutableStateOf(AppPrefs.sidebarWidthDp) }
    val sidebarDensity = androidx.compose.ui.platform.LocalDensity.current.density
    Box(modifier = Modifier.fillMaxSize().onGloballyPositioned { rootOffset = it.positionInWindow() }) {
    Row(modifier = Modifier.fillMaxSize()) {

        // ── Left sidebar ──────────────────────────────────────────────────────
        if (!compact || mobilePane == MobilePane.Channels) {
        Box(if (compact) Modifier.weight(1f).fillMaxHeight() else Modifier) {
        Column(
            modifier = (if (compact) Modifier.fillMaxWidth() else Modifier.width(sidebarWidth.dp))
                .fillMaxHeight()
                .background(AppColors.BgSidebar),
        ) {
            // Server name header
            Row(
                modifier = Modifier.fillMaxWidth().height(if (isMobile) 60.dp else 52.dp).padding(horizontal = if (isMobile) 8.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Mobil: sunucu çekmecesini (sunucu listesi) açan menü düğmesi
                if (compact) {
                    IconButton(onClick = { MobileChrome.openDrawer?.invoke() }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Menu, "Sunucular", tint = AppColors.TextPrimary)
                    }
                }
                // Sunucu ikonu — görsel varsa daire, yoksa harf fallback
                AsyncServerIcon(
                    imageUrl = serverImageUrl,
                    name     = serverName,
                    size     = 30.dp,
                )
                Text(
                        text = serverName,
                        fontSize = if (isMobile) 17.sp else 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                )
                // Notification bell (mobilde sağ üstteki zil → tam ekran bildirim ekranı)
                if (isMobile) MobileBellButton()
                if (!isMobile) NotificationBell(
                    currentUser = currentUser,
                    hasUpdate = hasUpdate,
                    onJoinServer = { sid, sname ->
                        com.furcord.auth.RecentServers.save(sid, sname)
                        onJoinServer?.invoke(sid, sname)
                    },
                    onOpenServer = { sid, sname ->
                        if (sid != serverId) {
                            com.furcord.auth.RecentServers.save(sid, sname)
                            onJoinServer?.invoke(sid, sname)
                        }
                    },
                )
             
                // Invite button — yalnızca sunucu sahibi
                if (isOwner) {
                    IconButton(onClick = { showInviteDialog = true }, modifier = Modifier.size(if (isMobile) 48.dp else 28.dp)) {
                        Icon(Icons.Outlined.PersonAddAlt, "Davet", tint = AppColors.TextMuted, modifier = Modifier.size(if (isMobile) 24.dp else 18.dp))
                    }
                }
                // Server settings (only owner)
                if (isOwner) {
                    IconButton(onClick = { showServerSettingsDialog = true }, modifier = Modifier.size(if (isMobile) 48.dp else 28.dp)) {
                        Icon(Icons.Outlined.Settings, "Ayarlar", tint = AppColors.TextMuted, modifier = Modifier.size(if (isMobile) 24.dp else 18.dp))
                    }
                }
            }
            HorizontalDivider(color = AppColors.Outline)

            // "METIN KANALLARI" label
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "METİN KANALLARI",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.TextMuted,
                    modifier = Modifier.weight(1f),
                    letterSpacing = 0.8.sp,
                )
            }

            // # genel satırı
            val textChInteraction = remember { MutableInteractionSource() }
            val textChHovered by textChInteraction.collectIsHoveredAsState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .hoverable(textChInteraction)
                    .background(
                        when {
                            showTextChannel -> AppColors.BgActive
                            textChHovered   -> AppColors.BgElevated
                            else            -> Color.Transparent
                        }
                    )
                    .clickable { showTextChannel = true; if (compact) mobilePane = MobilePane.Chat }
                    .padding(horizontal = 8.dp, vertical = if (isMobile) 13.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "#",
                    fontSize = if (isMobile) 20.sp else 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (showTextChannel) AppColors.TextPrimary else AppColors.TextMuted,
                )
                Text(
                    text = "genel",
                    fontSize = if (isMobile) 16.sp else 15.sp,
                    color = if (showTextChannel) AppColors.TextPrimary else AppColors.TextMuted,
                    fontWeight = if (showTextChannel) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // "SES KANALLARI" label (+ sahip için kanal oluştur düğmesi)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "SES KANALLARI",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.TextMuted,
                    modifier = Modifier.weight(1f),
                    letterSpacing = 0.8.sp,
                )
                if (isOwner) {
                    Text(
                        "+",
                        fontSize = if (isMobile) 24.sp else 18.sp,
                        color = AppColors.TextMuted,
                        modifier = Modifier.clickable { showCreateChannel = true }
                            .then(if (isMobile) Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 40.dp) else Modifier)
                            .padding(horizontal = 6.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            if (loading) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                }
            }

            // Ses kanalları tepsisi — sahip boş bir yere sağ tıklayınca "Ses Kanalı Oluştur"
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { channelAreaHeightPx = it.height }
                    .onLongPress("chArea", isMobile && isOwner) { showCreateChannel = true }
                    .pointerInput(isOwner) {
                        if (!isOwner) return@pointerInput
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed &&
                                    event.changes.none { it.isConsumed }
                                ) {
                                    event.changes.firstOrNull()?.position?.let {
                                        channelAreaMenuAt = androidx.compose.ui.unit.DpOffset((it.x / density).dp, ((it.y - channelAreaHeightPx) / density).dp)
                                    }
                                    channelAreaMenu = true
                                }
                            }
                        }
                    },
            ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(channels, key = { it.id }) { ch ->
                    Box {
                        ChannelRow(
                            channel          = ch,
                            isConnected      = connectedChannelId == ch.id,
                            isSelected       = selectedChannelId == ch.id,
                            activeUsers      = (channelUsers[ch.id] ?: emptyList()).map { u ->
                                val g = if (u.uid == currentUser.uid) (if (AppPrefs.showGameActivity) myGame else "")
                                        else presenceUsers.firstOrNull { it.uid == u.uid }?.game.orEmpty()
                                if (g == u.game) u else u.copy(game = g)
                            },
                            currentUid       = currentUser.uid,
                            onClick          = {
                                if (compact) { selectedChannelId = ch.id; mobilePane = MobilePane.Voice }
                                joinChannel(ch)
                            },
                            onUserRightClick = { u -> contextMenuUser = u; showVolumeSlider = false },
                            onUserTap        = if (isMobile) { u -> if (u.uid != currentUser.uid) { contextMenuUser = u; showVolumeSlider = false } } else null,
                            mobile           = isMobile,
                            speakingSet      = speakingSet,
                            liveUids         = liveUids,
                            onLiveClick      = { u -> openStreamFor(u) },
                            timerStr        = if (connectedChannelId == ch.id) voiceTimerStr else null,
                            onChannelRightClick = if (isOwner) {{ channelRowMenu = ch }} else null,
                            isDropTarget     = dragUser != null && dragTargetId == ch.id && dragFromChannel != ch.id,
                            onBounds         = { r -> channelBounds[ch.id] = r },
                            canDragUser      = { u -> !isMobile && (isOwner || u.uid == currentUser.uid) },
                            onUserDragStart  = { u, pos -> dragUser = u; dragFromChannel = ch.id; dragPos = pos },
                            onUserDrag       = { delta -> dragPos += delta },
                            onUserDragEnd    = {
                                val u = dragUser
                                val target = dragTargetId?.let { id -> channels.find { it.id == id } }
                                if (u != null && target != null && target.id != dragFromChannel) moveUserTo(u, target)
                                dragUser = null; dragFromChannel = null
                            },
                        )
                        // Kanal sağ tık menüsü (sahip)
                        DropdownMenu(
                            expanded         = !isMobile && channelRowMenu?.id == ch.id,
                            onDismissRequest = { channelRowMenu = null },
                            containerColor   = Color(0xFF111214),
                        ) {
                            DropdownMenuItem(
                                text    = { Text("➕  Ses Kanalı Oluştur", color = AppColors.TextSecondary, fontSize = 13.sp) },
                                onClick = { channelRowMenu = null; showCreateChannel = true },
                            )
                            if (!isDefaultChannel(ch)) {
                                HorizontalDivider(color = AppColors.BgSidebar)
                                DropdownMenuItem(
                                    text    = { Text("🗑  Kanalı Sil", color = AppColors.Danger, fontSize = 13.sp) },
                                    onClick = { channelRowMenu = null; channelToDelete = ch },
                                )
                            }
                        }
                    }
                }
                if (channels.isEmpty() && !loading) {
                    item {
                        Text(
                            text = "Henüz kanal yok.",
                            fontSize = 13.sp,
                            color = AppColors.TextMuted,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }
            }
            DropdownMenu(
                expanded         = !isMobile && channelAreaMenu,
                onDismissRequest = { channelAreaMenu = false },
                offset           = channelAreaMenuAt,
                containerColor   = Color(0xFF111214),
            ) {
                DropdownMenuItem(
                    text    = { Text("➕  Ses Kanalı Oluştur", color = AppColors.TextSecondary, fontSize = 13.sp) },
                    onClick = { channelAreaMenu = false; showCreateChannel = true },
                )
            }
            }

            // Voice connected bar (mobilde kabuktaki mini ses çubuğu bunun yerine geçer)
            if (connectedChannel != null && !isMobile) {
                HorizontalDivider(color = AppColors.Outline)
                VoiceConnectedBar(
                    channelName  = connectedChannel.name,
                    onDisconnect = { leaveChannel() },
                    actions = {
                        Box {
                            PanelIconButton(
                                icon = if (isScreenSharing) Icons.Outlined.StopScreenShare else Icons.Outlined.ScreenShare,
                                contentDescription = if (isScreenSharing) "Yayın seçenekleri" else "Ekranı Paylaş",
                                tooltip = if (isScreenSharing) "Yayın Seçenekleri" else "Ekranı Paylaş",
                                onClick = { if (isScreenSharing) showShareMenu = true else showSharePicker = true },
                                tint = Color.White,
                                activeBg = if (isScreenSharing) AppColors.Danger else AppColors.Accent,
                            )
                            DropdownMenu(expanded = showShareMenu, onDismissRequest = { showShareMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Pencere değiştir") },
                                    onClick = { showShareMenu = false; showSharePicker = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Yayını durdur", color = AppColors.Danger) },
                                    onClick = {
                                        showShareMenu = false
                                        ScreenShareManager.stop()
                                        isScreenSharing = false
                                    },
                                )
                            }
                        }
                    },
                )
            }

            // Kullanıcı kartı
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .clip(RoundedCornerShape(Radius.Medium))
                .background(AppColors.BgDark)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            UserAvatar(
                displayName = displayName, photoURL = currentUser.photoURL, size = if (isMobile) 40 else 32,
                modifier = Modifier.clickable { showProfileDialog = true },
            )
            Column(Modifier.weight(1f).clickable { showProfileDialog = true }) {
                Text(displayName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Çevrimiçi", fontSize = 11.sp, color = AppColors.Online, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Mikrofon + cihaz oku tek hap
            Row(
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .background(if (isMuted) AppColors.Danger.copy(alpha = 0.15f) else Color.Transparent),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PanelIconButton(
                    icon = if (isMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                    contentDescription = "Mikrofon",
                    tooltip = if (isMuted) "Mikrofonu Aç" else "Mikrofonu Kapat",
                    onClick = { isMuted = !isMuted },
                    tint = if (isMuted) AppColors.Danger else AppColors.TextMuted,
                    size = if (isMobile) 48.dp else 32.dp,
                )
                if (!isMobile) AudioDeviceArrow(isInput = true)
            }
            Row(
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .background(if (isDeafened) AppColors.Danger.copy(alpha = 0.15f) else Color.Transparent),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PanelIconButton(
                    icon = if (isDeafened) Icons.Outlined.HeadsetOff else Icons.Outlined.Headset,
                    contentDescription = "Kulaklık",
                    tooltip = if (isDeafened) "Kulaklığı Aç" else "Kulaklığı Kapat",
                    onClick = { isDeafened = !isDeafened },
                    tint = if (isDeafened) AppColors.Danger else AppColors.TextMuted,
                    size = if (isMobile) 48.dp else 32.dp,
                )
                if (!isMobile) AudioDeviceArrow(isInput = false)
            }
        }
        }   // end sidebar Column

        // Sidebar context menu (sidebar'da sağ tıklandığında) — mobilde alt sayfa ekranın sonunda gösterilir
        val sidebarCtxUser = contextMenuUser
        if (sidebarCtxUser != null && !isMobile) {
            UserContextMenu(
                user          = sidebarCtxUser,
                isOwner       = isOwner,
                volume        = peerVolumes[sidebarCtxUser.uid] ?: AppPrefs.getPeerVolume(sidebarCtxUser.uid),
                showVolSlider = showVolumeSlider,
                onToggleVol   = { showVolumeSlider = !showVolumeSlider },
                onVolumeChange = { vol ->
                    peerVolumes[sidebarCtxUser.uid] = vol
                    VoiceEngine.setPeerVolume(sidebarCtxUser.uid, vol)
                },
                onVolumeChangeFinished = {
                    AppPrefs.setPeerVolume(sidebarCtxUser.uid, peerVolumes[sidebarCtxUser.uid] ?: 1f)
                },
                onDismiss   = { contextMenuUser = null },
                onMessage   = { contextMenuUser = null; onOpenDm?.invoke(sidebarCtxUser.uid, sidebarCtxUser.username) },
                onAddFriend = {
                    contextMenuUser = null
                    scope.launch {
                        runCatching {
                            FirestoreClient.sendFriendRequest(
                                toUid     = sidebarCtxUser.uid,
                                fromUid   = currentUser.uid,
                                fromName  = currentUser.displayName.ifEmpty { currentUser.email },
                                furcordId = currentUser.furcordId,
                                idToken   = currentUser.idToken,
                            )
                        }
                    }
                },
                onRequestStream = presenceUsers.firstOrNull { it.uid == sidebarCtxUser.uid }?.game?.takeIf { it.isNotBlank() }?.let { g ->
                    { contextMenuUser = null; requestStream(sidebarCtxUser, g) }
                },
                onKick = if (isOwner && sidebarCtxUser.uid != creatorUid) {{ contextMenuUser = null; memberToKick = sidebarCtxUser }} else null,
                onWatchStream = if (sidebarCtxUser.uid in liveUids) {{
                    contextMenuUser = null
                    ScreenShareManager.startReceiver()
                    isAttemptingReceive = true
                    showPiP = true
                }} else null,
            )
        }
        }   // end sidebar Box
        }   // end if (sidebar görünür)

        // ── Sidebar resize handle (mobilde yok) ───────────────────────────────
        if (!isMobile) run {
            var handleActive by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .background(AppColors.BgSidebar)
                    .pointerHoverIcon(com.furcord.platform.resizeHorizontalPointerIcon())
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart  = { handleActive = true },
                            onDragEnd    = { handleActive = false; AppPrefs.sidebarWidthDp = sidebarWidth },
                            onDragCancel = { handleActive = false; AppPrefs.sidebarWidthDp = sidebarWidth },
                        ) { change, dragAmount ->
                            change.consume()
                            sidebarWidth = (sidebarWidth + dragAmount / sidebarDensity).coerceIn(220f, 420f)
                        }
                    },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    Modifier.width(if (handleActive) 2.dp else 1.dp).fillMaxHeight()
                        .background(if (handleActive) AppColors.Accent else AppColors.Outline)
                )
            }
        }

        // ── Main content area ─────────────────────────────────────────────────
        if (!compact || mobilePane != MobilePane.Channels) {
        if (showText) {
            // ── # genel metin kanalı ─────────────────────────────────────────
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(AppColors.BgMain)
                    .then(if (isMobile) Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)) else Modifier),
            ) {
                if (compact) {
                    MobileTopBar(
                        title = "# genel", subtitle = serverName,
                        onBack = { mobilePane = MobilePane.Channels },
                        actions = {
                            if (connectedChannelId != null) {
                                IconButton(onClick = { selectedChannelId = connectedChannelId; showTextChannel = false; mobilePane = MobilePane.Voice }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Outlined.Headset, "Ses ekranına dön", tint = AppColors.Online)
                                }
                            }
                            IconButton(onClick = { showMembersSheet = true }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Default.Groups, "Üyeler", tint = AppColors.TextPrimary)
                            }
                        },
                    )
                } else
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("#", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppColors.TextMuted)
                    Text(
                        text = "genel",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.TextPrimary,
                    )
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .fileDropTarget(
                            enabled = true,
                            onHover = { dropHover = it },
                            onFiles = { sendDroppedFiles(it) },
                        )
                ) {
                ChatPanel(
                    serverId        = serverId,
                    messages        = messages,
                    currentUser     = currentUser,
                    listState       = listState,
                    messageText     = messageText,
                    onTextChange    = {
                        messageText = it
                        lastActivity = System.currentTimeMillis()
                        if (typingThrottle.shouldSend(it)) scope.launch {
                            FirestoreClient.setServerTyping(serverId, currentUser.uid, displayNickname, currentUser.idToken)
                        }
                    },
                    typingNames     = typingNames,
                    onSend          = { sendMessage() },
                    onSendImage     = { sendImage() },
                    sendingImage    = sendingImage,
                    replyingTo      = replyingTo,
                    onReply         = { replyingTo = it },
                    onReplyClear    = { replyingTo = null },
                    onReact         = { m, e -> reactTo(m, e) },
                    onVote          = { m, i -> voteTo(m, i) },
                    onCreatePoll    = { showPollDialog = true },
                    mobile          = isMobile,
                    modifier        = Modifier.fillMaxSize(),
                )
                if (dropHover) {
                    Box(
                        Modifier.fillMaxSize()
                            .background(AppColors.Accent.copy(alpha = 0.15f))
                            .border(2.dp, AppColors.Accent, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Göndermek için dosyayı buraya bırak", color = AppColors.TextPrimary,
                            fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
                }
            }
        } else {
            // ── Ses kanalı görünümü — sadece kullanıcı grid, mesaj yok ────────
            val viewChannelId = connectedChannelId ?: selectedChannelId
            val viewChannel   = channels.find { it.id == viewChannelId }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(AppColors.BgMain)
                    .then(if (isMobile) Modifier.navigationBarsPadding() else Modifier),
            ) {
                if (compact) {
                    MobileTopBar(
                        title = viewChannel?.name ?: "Ses kanalı",
                        subtitle = if (connectedChannelId != null && voiceTimerStr.isNotEmpty()) "Bağlı · $voiceTimerStr" else if (joiningChannelId != null) "Bağlanıyor…" else null,
                        onBack = { mobilePane = MobilePane.Channels },
                        actions = {
                            MobileDevicePickerButton()
                            IconButton(onClick = { showMembersSheet = true }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Default.Groups, "Üyeler", tint = AppColors.TextPrimary)
                            }
                        },
                    )
                } else
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("🔊", fontSize = 18.sp)
                    Text(
                        text = viewChannel?.name ?: "—",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider(color = AppColors.Outline)
                // Mobil: son ses hatası (VoiceEngine.lastError) görünür kalır
                if (isMobile && voiceError.isNotBlank()) {
                    Row(
                        Modifier.fillMaxWidth().background(AppColors.Danger.copy(alpha = 0.18f)).padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("⚠ $voiceError", fontSize = 14.sp, color = AppColors.TextPrimary, modifier = Modifier.weight(1f))
                    }
                }
                // ── Ekran paylaşımı görünümü (yayıncı ya da izleyici) ─────────
                // showPiP=true ise inline görünüm gizlenir, PiPStreamWindow devralır
                if (!showPiP && (isScreenSharing || isAttemptingReceive)) {
                    StreamViewerComposable(
                        isSelfView     = isScreenSharing,
                        peerVolume     = streamVolume,
                        onVolumeChange = { setStreamVolume(it) },
                        onStop        = {
                            if (isScreenSharing) {
                                ScreenShareManager.stop()
                                isScreenSharing = false
                            } else {
                                ScreenShareManager.stopReceiver()
                                isAttemptingReceive = false
                            }
                        },
                        onTogglePiP    = { showPiP = true },
                        modifier       = Modifier.weight(0.55f).fillMaxWidth(),
                    )
                    HorizontalDivider(color = AppColors.Outline)
                } else if (showPiP && isAttemptingReceive) {
                    // PiP modunda izleyici — inline view gizlenir, dönen daire gösterilmez
                }

                val active = channelUsers[viewChannelId] ?: emptyList()
                if (active.isEmpty()) {
                    Box(
                        modifier = if (isMobile) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Henüz kimse yok.\nSes kanalına katıl!",
                            fontSize = 14.sp,
                            color = AppColors.TextMuted,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = if (isMobile) 140.dp else 120.dp),
                        contentPadding = PaddingValues(if (isMobile) 16.dp else 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = if (isMobile) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxSize(),
                    ) {
                        items(active) { u ->
                            val isSelf = u.uid == currentUser.uid
                            Box {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = if (isMobile && !isSelf) Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { contextMenuUser = u; showVolumeSlider = false }
                                        .onLongPress(u.uid) { contextMenuUser = u; showVolumeSlider = false }
                                        .padding(8.dp)
                                    else if (!isSelf) Modifier.pointerInput(u.uid) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                if (event.type == PointerEventType.Press &&
                                                    event.buttons.isSecondaryPressed
                                                ) {
                                                    contextMenuUser = u
                                                    showVolumeSlider = false
                                                }
                                            }
                                        }
                                    } else Modifier,
                                ) {
                                    val isSpeakingUser = speakingSet.contains(u.uid.hashCode())
                                    Box(modifier = Modifier.size(82.dp), contentAlignment = Alignment.Center) {
                                        if (isSpeakingUser) {
                                            Box(
                                                modifier = Modifier
                                                    .size(82.dp)
                                                    .border(2.dp, AppColors.Online, CircleShape)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(72.dp)
                                                .clip(CircleShape)
                                                .then(
                                                    if (isSelf) Modifier.background(Color(0x4023A55A))
                                                    else Modifier
                                                ),
                                        ) {
                                            UserAvatar(
                                                displayName = u.username,
                                                photoURL    = u.photoURL,
                                                size        = 72,
                                            )
                                            if (isSelf) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(72.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(0x0023A55A))
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = if (isSelf) "${u.username} (sen)" else u.username,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isSelf) AppColors.Online else AppColors.TextPrimary,
                                        maxLines = 1,
                                        textAlign = TextAlign.Center,
                                    )
                                    // CANLI rozeti — bu kullanıcı ekran paylaşıyor
                                    if (u.uid in liveUids) {
                                        // Mini yayın kartı: yayını izle butonu
                                        Column(
                                            modifier = Modifier
                                                .width(150.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(AppColors.BgDark)
                                                .border(1.dp, AppColors.Danger.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                                .padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(AppColors.Danger)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            ) {
                                                Text("● YAYINDA", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = 0.5.sp)
                                            }
                                            if (isSelf) {
                                                Text("Ekranını paylaşıyorsun", fontSize = 11.sp, color = AppColors.TextMuted)
                                                if (!showPiP) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(AppColors.Accent)
                                                            .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)
                                                            .clickable { openStreamFor(u) }
                                                            .padding(vertical = 6.dp),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text("Önizlemeyi aç", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                                    }
                                                }
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(AppColors.Accent)
                                                        .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)
                                                        .clickable { openStreamFor(u) }
                                                        .padding(vertical = 6.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text("Yayını izle", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                                }
                                            }
                                        }
                                    }
                                }
                                // Sağ tık bağlam menüsü (grid) — mobilde alt sayfa kullanılır
                                if (!isMobile && !isSelf && contextMenuUser?.uid == u.uid) {
                                    UserContextMenu(
                                        user          = u,
                                        isOwner       = isOwner,
                                        volume        = peerVolumes[u.uid] ?: AppPrefs.getPeerVolume(u.uid),
                                        showVolSlider = showVolumeSlider,
                                        onToggleVol   = { showVolumeSlider = !showVolumeSlider },
                                        onVolumeChange = { vol ->
                                            peerVolumes[u.uid] = vol
                                            VoiceEngine.setPeerVolume(u.uid, vol)
                                        },
                                        onVolumeChangeFinished = {
                                            AppPrefs.setPeerVolume(u.uid, peerVolumes[u.uid] ?: 1f)
                                        },
                                        onDismiss     = { contextMenuUser = null },
                                        onMessage     = { contextMenuUser = null; onOpenDm?.invoke(u.uid, u.username) },
                                        onAddFriend   = {
                                            contextMenuUser = null
                                            scope.launch {
                                                runCatching {
                                                    FirestoreClient.sendFriendRequest(
                                                        toUid     = u.uid,
                                                        fromUid   = currentUser.uid,
                                                        fromName  = currentUser.displayName.ifEmpty { currentUser.email },
                                                        furcordId = currentUser.furcordId,
                                                        idToken   = currentUser.idToken,
                                                    )
                                                }
                                            }
                                        },
                                        onRequestStream = presenceUsers.firstOrNull { it.uid == u.uid }?.game?.takeIf { it.isNotBlank() }?.let { g ->
                                            { contextMenuUser = null; requestStream(u, g) }
                                        },
                                        onKick = if (isOwner && u.uid != creatorUid) {{ contextMenuUser = null; memberToKick = u }} else null,
                                        onWatchStream = if (u.uid in liveUids) {{
                                            contextMenuUser = null
                                            ScreenShareManager.startReceiver()
                                            isAttemptingReceive = true
                                            showPiP = true
                                        }} else null,
                                    )
                                }
                            }
                        }
                    }
                }
                // Mobil ses ekranı kontrolleri (mini çubuk bu ekranda gizli): mikrofon, kulaklık, yayın, ayrıl / katıl
                if (isMobile) {
                    HorizontalDivider(color = AppColors.Outline)
                    if (connectedChannelId == null) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            Button(
                                onClick = { viewChannel?.let { joinChannel(it) } },
                                enabled = viewChannel != null && joiningChannelId == null,
                                shape = RoundedCornerShape(24.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Online),
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                            ) { Text(if (joiningChannelId != null) "Bağlanıyor…" else "Kanala Katıl", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MobileRoundButton(
                                icon = if (isMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                                label = if (isMuted) "Sessiz" else "Mikrofon",
                                active = isMuted, activeColor = AppColors.Danger,
                            ) { isMuted = !isMuted }
                            MobileRoundButton(
                                icon = if (isDeafened) Icons.Outlined.HeadsetOff else Icons.Outlined.Headset,
                                label = if (isDeafened) "Sağır" else "Kulaklık",
                                active = isDeafened, activeColor = AppColors.Danger,
                            ) { isDeafened = !isDeafened }
                            MobileRoundButton(
                                icon = if (isScreenSharing) Icons.Outlined.StopScreenShare else Icons.Outlined.ScreenShare,
                                label = if (isScreenSharing) "Yayını durdur" else "Yayın",
                                active = isScreenSharing, activeColor = AppColors.Accent,
                            ) { if (isScreenSharing) { ScreenShareManager.stop(); isScreenSharing = false } else showSharePicker = true }
                            MobileRoundButton(
                                icon = Icons.Filled.CallEnd, label = "Ayrıl",
                                active = true, activeColor = AppColors.Danger,
                            ) { leaveChannel(); mobilePane = MobilePane.Channels }
                        }
                    }
                }
            }
        }
        }   // end if (ana içerik görünür)
        // ── Sağ panel: sunucuya kayıtlı üyeler (her iki görünümde; telefonda alt sayfa) ──────────
        if (!compact) MemberPanel(
            members     = members,
            online      = presenceUsers,
            currentUid  = currentUser.uid,
            creatorUid  = creatorUid,
            isOwner     = isOwner,
            onMessage   = { u -> onOpenDm?.invoke(u.uid, u.username) },
            onAddFriend = { u ->
                scope.launch {
                    runCatching {
                        FirestoreClient.sendFriendRequest(
                            toUid     = u.uid,
                            fromUid   = currentUser.uid,
                            fromName  = displayNickname,
                            furcordId = currentUser.furcordId,
                            idToken   = currentUser.idToken,
                        )
                    }
                }
            },
            onKick      = { u -> memberToKick = u },
            onRequestStream = { u -> requestStream(u, u.game) },
        )
    }   // end Row

    // ── Mobil alt sayfalar: kullanıcı eylemleri, üye listesi, kanal menüsü ─────────
    if (isMobile) {
        val ctxUser = contextMenuUser
        if (ctxUser != null) {
            UserActionSheet(
                user          = ctxUser,
                isOwner       = isOwner,
                isLive        = ctxUser.uid in liveUids,
                inVoice       = connectedChannelId != null,
                volume        = peerVolumes[ctxUser.uid] ?: AppPrefs.getPeerVolume(ctxUser.uid),
                onVolumeChange = { vol ->
                    peerVolumes[ctxUser.uid] = vol
                    VoiceEngine.setPeerVolume(ctxUser.uid, vol)
                },
                onVolumeChangeFinished = { AppPrefs.setPeerVolume(ctxUser.uid, peerVolumes[ctxUser.uid] ?: 1f) },
                onDismiss     = { contextMenuUser = null },
                onMessage     = { contextMenuUser = null; onOpenDm?.invoke(ctxUser.uid, ctxUser.username) },
                onAddFriend   = {
                    contextMenuUser = null
                    scope.launch {
                        runCatching {
                            FirestoreClient.sendFriendRequest(
                                toUid     = ctxUser.uid,
                                fromUid   = currentUser.uid,
                                fromName  = currentUser.displayName.ifEmpty { currentUser.email },
                                furcordId = currentUser.furcordId,
                                idToken   = currentUser.idToken,
                            )
                        }
                    }
                },
                onRequestStream = presenceUsers.firstOrNull { it.uid == ctxUser.uid }?.game?.takeIf { it.isNotBlank() }?.let { g ->
                    { contextMenuUser = null; requestStream(ctxUser, g) }
                },
                onKick = if (isOwner && ctxUser.uid != creatorUid) {{ contextMenuUser = null; memberToKick = ctxUser }} else null,
                onWatchStream = if (ctxUser.uid in liveUids) {{
                    contextMenuUser = null
                    openStreamFor(ctxUser)
                }} else null,
            )
        }
        if (showMembersSheet) {
            MobileSheet(onDismiss = { showMembersSheet = false }) {
                Text("Üyeler", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                MemberPanel(
                    members     = members,
                    online      = presenceUsers,
                    currentUid  = currentUser.uid,
                    creatorUid  = creatorUid,
                    isOwner     = isOwner,
                    onMessage   = { u -> showMembersSheet = false; onOpenDm?.invoke(u.uid, u.username) },
                    onAddFriend = { u ->
                        scope.launch {
                            runCatching {
                                FirestoreClient.sendFriendRequest(
                                    toUid = u.uid, fromUid = currentUser.uid, fromName = displayNickname,
                                    furcordId = currentUser.furcordId, idToken = currentUser.idToken,
                                )
                            }
                        }
                    },
                    onKick      = { u -> showMembersSheet = false; memberToKick = u },
                    onRequestStream = { u -> requestStream(u, u.game) },
                    modifier    = Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(horizontal = 12.dp),
                )
            }
        }
        val rowMenu = channelRowMenu
        if (rowMenu != null) {
            ActionSheet(
                onDismiss = { channelRowMenu = null },
                title = "🔈 ${rowMenu.name}",
                actions = buildList {
                    add(SheetAction("Ses Kanalı Oluştur", Icons.Default.Add) { showCreateChannel = true })
                    if (!isDefaultChannel(rowMenu)) add(SheetAction("Kanalı Sil", Icons.Outlined.Delete, danger = true) { channelToDelete = rowMenu })
                },
            )
        }
    }

    // Sürüklenen kullanıcının imleci takip eden hayaleti
    dragUser?.let { du ->
        Row(
            Modifier
                .offset { IntOffset((dragPos.x - rootOffset.x).toInt() + 12, (dragPos.y - rootOffset.y).toInt() - 16) }
                .zIndex(10f)
                .shadow(8.dp, RoundedCornerShape(8.dp))
                .clip(RoundedCornerShape(8.dp))
                .background(AppColors.BgElevated)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UserAvatar(displayName = du.username, photoURL = du.photoURL, size = 24)
            Text(du.username, fontSize = 13.sp, color = AppColors.TextPrimary, fontWeight = FontWeight.SemiBold)
            val target = dragTargetId?.let { id -> channels.find { it.id == id } }
            if (target != null && target.id != dragFromChannel) {
                Text("→ ${target.name}", fontSize = 12.sp, color = AppColors.Accent)
            }
        }
    }
    }   // end Box(fillMaxSize)
}

// ─────────────────────────────────────────────────────────────────────────────
@Composable
private fun ChatPanel(
    serverId: String,
    messages: List<ChatMessage>,
    currentUser: AuthUser,
    listState: androidx.compose.foundation.lazy.LazyListState,
    messageText: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onSendImage: () -> Unit = {},
    sendingImage: Boolean = false,
    replyingTo: ChatMessage? = null,
    onReply: (ChatMessage) -> Unit = {},
    onReplyClear: () -> Unit = {},
    onReact: (ChatMessage, String) -> Unit = { _, _ -> },
    onVote: (ChatMessage, Int) -> Unit = { _, _ -> },
    onCreatePoll: () -> Unit = {},
    typingNames: List<String> = emptyList(),
    mobile: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var showAttach by remember { mutableStateOf(false) }
    // Klavye açılınca son mesaj görünür kalsın
    if (mobile) {
        val imeOpen = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        LaunchedEffect(imeOpen) {
            if (imeOpen && messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
        }
    }
    Column(modifier = modifier) {
        // Message list
        Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(
            state   = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillParentMaxWidth().padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Henüz mesaj yok. İlk mesajı sen gönder!",
                            fontSize = 14.sp,
                            color = AppColors.TextMuted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            itemsIndexed(messages) { index, msg ->
                val prev = messages.getOrNull(index - 1)
                val isGrouped = prev != null &&
                    prev.uid == msg.uid &&
                    (msg.timestamp - prev.timestamp) < 5 * 60_000L &&
                    msg.replyToId.isBlank()
                MessageRow(
                    msg       = msg,
                    isSelf    = msg.uid == currentUser.uid,
                    isGrouped = isGrouped,
                    onReply   = { onReply(it) },
                    onCopy    = { m ->
                        com.furcord.platform.copyToClipboard(m.text)
                    },
                    idToken    = currentUser.idToken,
                    onDownload = { m -> com.furcord.download.DownloadManager.downloadAttachment(m.imageUrl, currentUser.idToken) },
                    repliedMsg = if (msg.replyToId.isNotBlank()) messages.firstOrNull { it.id == msg.replyToId } else null,
                    myUid      = currentUser.uid,
                    onReact    = onReact,
                    onVote     = onVote,
                )
            }
        }
        // Mobil: en alta kaydır düğmesi
        if (mobile) {
            val canScrollDown by remember { derivedStateOf { listState.canScrollForward } }
            val fabScope = rememberCoroutineScope()
            if (canScrollDown && messages.isNotEmpty()) {
                SmallFloatingActionButton(
                    onClick = { fabScope.launch { listState.animateScrollToItem(messages.lastIndex) } },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                    containerColor = AppColors.BgElevated,
                    contentColor = AppColors.TextPrimary,
                ) { Icon(androidx.compose.material.icons.Icons.Default.KeyboardArrowDown, "En alta kaydır") }
            }
        }
        }


        // ── Reply önizleme barı ───────────────────────────────────────────────
        if (replyingTo != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.BgSidebar)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(32.dp)
                        .background(AppColors.Accent),
                )
                Spacer(Modifier.width(8.dp))
                if (replyingTo!!.imageUrl.isNotBlank()) {
                    AttachmentThumb(replyingTo!!.imageUrl, currentUser.idToken, 40.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text       = replyingTo!!.username,
                        fontSize   = 11.sp,
                        color      = AppColors.Accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text     = quotePreviewText(replyingTo!!.text, replyingTo!!.imageUrl).take(60),
                        fontSize = 12.sp,
                        color    = AppColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onReplyClear, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector        = androidx.compose.material.icons.Icons.Default.Close,
                        contentDescription = "Yanıtı iptal et",
                        tint               = AppColors.TextMuted,
                        modifier           = Modifier.size(16.dp),
                    )
                }
            }
        }

        TypingLine(typingNames, AppColors.TextMuted)

        // ── Modern pill input ──────────────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(AppColors.BgMain)
                .padding(
                    start = if (mobile) 8.dp else 20.dp, end = if (mobile) 8.dp else 20.dp,
                    bottom = if (mobile) 8.dp else 16.dp, top = 8.dp,
                ),
            verticalAlignment = Alignment.Bottom,
        ) {
            // Pill-shaped input container
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.Large))
                    .background(AppColors.BgInput)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Resim ekleme butonu (input içinde solda)
                Box {
                    IconButton(
                        onClick  = { showAttach = true },
                        enabled  = !sendingImage,
                        modifier = Modifier.size(if (mobile) 48.dp else 36.dp),
                    ) {
                        if (sendingImage) {
                            CircularProgressIndicator(Modifier.size(14.dp), color = AppColors.Accent, strokeWidth = 2.dp)
                        } else {
                            Box(
                                Modifier.size(if (mobile) 32.dp else 24.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(AppColors.BgElevated),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Default.Add, "Ekle", tint = AppColors.TextMuted, modifier = Modifier.size(if (mobile) 20.dp else 16.dp))
                            }
                        }
                    }
                    if (mobile) {
                        if (showAttach) ActionSheet(
                            onDismiss = { showAttach = false },
                            actions = listOf(
                                SheetAction("Görsel / dosya yükle", Icons.Outlined.Image) { onSendImage() },
                                SheetAction("Anket oluştur", Icons.Outlined.Poll) { onCreatePoll() },
                            ),
                        )
                    } else AttachMenu(showAttach, { showAttach = false }, onUpload = onSendImage, onPoll = onCreatePoll)
                }

                BasicTextField(
                    value         = messageText,
                    onValueChange = onTextChange,
                    modifier      = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown &&
                                event.key == Key.Enter &&
                                !event.isShiftPressed
                            ) {
                                onSend(); true
                            } else false
                        },
                    maxLines      = 4,
                    textStyle     = androidx.compose.ui.text.TextStyle(
                        color    = AppColors.TextPrimary,
                        fontSize = if (mobile) 16.sp else 14.sp,
                    ),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColors.Accent),
                    decorationBox = { inner ->
                        Box {
                            if (messageText.isEmpty()) {
                                Text(
                                    text     = "#genel kanalına mesaj gönder",
                                    fontSize = if (mobile) 16.sp else 14.sp,
                                    color    = AppColors.TextSubtle,
                                )
                            }
                            inner()
                        }
                    },
                )

                // Gönder butonu (input içinde sağda)
                IconButton(
                    onClick  = onSend,
                    enabled  = messageText.isNotBlank(),
                    modifier = Modifier
                        .size(if (mobile) 44.dp else 32.dp)
                        .clip(CircleShape)
                        .background(
                            if (messageText.isNotBlank()) AppColors.Accent
                            else AppColors.BgElevated
                        ),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Send, "Gönder",
                        tint = if (messageText.isNotBlank()) Color.White else AppColors.TextMuted,
                        modifier = Modifier.size(if (mobile) 22.dp else 16.dp),
                    )
                }
            }
        }
    }
}
/**
 * Sağ panel: sunucuya kayıtlı tüm üyeler — çevrimiçi olanlar üstte, çevrimdışılar soluk.
 * Sağ tık: Mesaj Gönder / Arkadaş Ekle; sunucu sahibi için "Sunucudan At".
 */
@Composable
private fun MemberPanel(
    members: List<ActiveUser>,
    online: List<ActiveUser>,
    currentUid: String,
    creatorUid: String?,
    isOwner: Boolean,
    onMessage: (ActiveUser) -> Unit,
    onAddFriend: (ActiveUser) -> Unit,
    onKick: (ActiveUser) -> Unit,
    onRequestStream: (ActiveUser) -> Unit = {},
    modifier: Modifier = Modifier.width(240.dp).fillMaxHeight()
        .background(AppColors.BgSidebar)
        .padding(top = 16.dp, start = 12.dp, end = 12.dp),
) {
    val onlineIds = remember(online) { online.map { it.uid }.toSet() }
    val gameByUid = remember(online) { online.associate { it.uid to it.game } }
    // Kayıtlı üyeler + (henüz kayda geçmemiş) çevrimiçi kullanıcılar
    val all = remember(members, online) {
        (members + online.filter { o -> members.none { it.uid == o.uid } }).distinctBy { it.uid }
    }
    val onlineList  = remember(all, onlineIds) { all.filter { it.uid in onlineIds }.sortedBy { it.username.lowercase() } }
    val offlineList = remember(all, onlineIds) { all.filter { it.uid !in onlineIds }.sortedBy { it.username.lowercase() } }

    Column(modifier) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item(key = "hdr_on") { MemberHeader("ÇEVRİMİÇİ — ${onlineList.size}") }
            items(onlineList, key = { "on_" + it.uid }) { u ->
                MemberRow(u.copy(game = gameByUid[u.uid] ?: ""), true, u.uid == currentUid, u.uid == creatorUid, isOwner, onMessage, onAddFriend, onKick, onRequestStream)
            }
            if (offlineList.isNotEmpty()) {
                item(key = "hdr_off") {
                    Spacer(Modifier.height(12.dp))
                    MemberHeader("ÇEVRİMDIŞI — ${offlineList.size}")
                }
                items(offlineList, key = { "off_" + it.uid }) { u ->
                    MemberRow(u, false, u.uid == currentUid, u.uid == creatorUid, isOwner, onMessage, onAddFriend, onKick)
                }
            }
        }
    }
}

@Composable
private fun MemberHeader(text: String) {
    Text(
        text, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        color = AppColors.TextSubtle, letterSpacing = 0.8.sp,
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp),
    )
}

@Composable
private fun MemberRow(
    u: ActiveUser,
    isOnline: Boolean,
    isSelf: Boolean,
    isCreator: Boolean,
    viewerIsOwner: Boolean,
    onMessage: (ActiveUser) -> Unit,
    onAddFriend: (ActiveUser) -> Unit,
    onKick: (ActiveUser) -> Unit,
    onRequestStream: (ActiveUser) -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var menuAt   by remember { mutableStateOf(androidx.compose.ui.unit.DpOffset.Zero) }
    val mobile = LocalIsMobile.current

    if (mobile && menuOpen) {
        ActionSheet(
            onDismiss = { menuOpen = false },
            title = u.username,
            actions = buildList {
                add(SheetAction("Mesaj Gönder", Icons.Outlined.Chat) { onMessage(u) })
                add(SheetAction("Arkadaş Ekle", Icons.Outlined.PersonAddAlt1) { onAddFriend(u) })
                if (isOnline && u.game.isNotBlank()) add(SheetAction("Yayın İste", Icons.Outlined.Tv) { onRequestStream(u) })
                if (viewerIsOwner && !isCreator) add(SheetAction("Kullanıcıyı At", Icons.Outlined.Gavel, danger = true) { onKick(u) })
            },
        )
    }

    Box {
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(Radius.Small))
                .hoverable(interaction)
                .background(if (hovered || menuOpen) AppColors.BgElevated else Color.Transparent)
                .then(if (mobile && !isSelf) Modifier.clickable { menuOpen = true } else Modifier)
                .then(if (mobile) Modifier.heightIn(min = 52.dp) else Modifier)
                .then(
                    if (!isSelf) Modifier.pointerInput(u.uid) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                    event.changes.firstOrNull()?.position?.let {
                                        menuAt = androidx.compose.ui.unit.DpOffset((it.x / density).dp, 0.dp)
                                    }
                                    menuOpen = true
                                }
                            }
                        }
                    } else Modifier
                )
                .padding(horizontal = 6.dp, vertical = 5.dp)
                .graphicsLayerAlpha(if (isOnline) 1f else 0.45f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box {
                UserAvatar(displayName = u.username, photoURL = u.photoURL, size = 30)
                if (isOnline) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).size(10.dp)
                            .clip(CircleShape).background(AppColors.BgSidebar).padding(2.dp)
                            .clip(CircleShape).background(AppColors.Online)
                    )
                }
            }
            Text(
                if (isSelf) "${u.username} (sen)" else u.username,
                fontSize = if (mobile) 15.sp else 13.sp,
                color = if (isSelf) AppColors.Online else AppColors.TextSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isOnline) GameBadge(u.game)
            if (isCreator) Text("👑", fontSize = 12.sp)
        }
        DropdownMenu(
            expanded         = menuOpen && !mobile,
            onDismissRequest = { menuOpen = false },
            offset           = menuAt,
            containerColor   = Color(0xFF111214),
        ) {
            DropdownMenuItem(
                text    = { Text("💬  Mesaj Gönder", color = AppColors.TextSecondary, fontSize = 13.sp) },
                onClick = { menuOpen = false; onMessage(u) },
            )
            DropdownMenuItem(
                text    = { Text("➕  Arkadaş Ekle", color = AppColors.TextSecondary, fontSize = 13.sp) },
                onClick = { menuOpen = false; onAddFriend(u) },
            )
            if (isOnline && u.game.isNotBlank()) {
                DropdownMenuItem(
                    text    = { Text("📺  Yayın İste", color = AppColors.TextSecondary, fontSize = 13.sp) },
                    onClick = { menuOpen = false; onRequestStream(u) },
                )
            }
            if (viewerIsOwner && !isCreator) {
                HorizontalDivider(color = AppColors.BgSidebar)
                DropdownMenuItem(
                    text    = { Text("🔨  Kullanıcıyı At", color = AppColors.Danger, fontSize = 13.sp) },
                    onClick = { menuOpen = false; onKick(u) },
                )
            }
        }
    }
}

private fun Modifier.graphicsLayerAlpha(a: Float): Modifier =
    if (a >= 1f) this else this.then(Modifier.alpha(a))

/** Firestore okuma kotasını korumak için: pencere odakta değilse yoklamayı seyrelt. */
private fun pollMs(focusedMs: Long, unfocusedMs: Long): Long =
    if (com.furcord.ui.Notifier.windowFocused) focusedMs else unfocusedMs

/** Sunucu değiştirirken kanal/kullanıcı listesini bellekte tutar; ekran anında dolar, ilk okuma beklenmez. */
private object VoiceStateCache {
    val channels = java.util.concurrent.ConcurrentHashMap<String, List<VoiceChannel>>()
    val users    = java.util.concurrent.ConcurrentHashMap<String, Map<String, List<ActiveUser>>>()
}

/** Mikrofon/kulaklık düğmesinin yanındaki minik ok + cihaz seçme menüsü. */
@Composable
private fun AudioDeviceArrow(isInput: Boolean) {
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf(emptyList<String>()) }
    var selected by remember { mutableStateOf("") }
    Box {
        val arrowSrc = remember { MutableInteractionSource() }
        val arrowHover by arrowSrc.collectIsHoveredAsState()
        PanelTooltip(if (isInput) "Giriş Aygıtı Seç" else "Çıkış Aygıtı Seç") {
            Box(
                modifier = Modifier
                    .size(width = 18.dp, height = 32.dp)
                    .background(if (arrowHover) Color(0x1AFFFFFF) else Color.Transparent)
                    .hoverable(arrowSrc)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(interactionSource = arrowSrc, indication = null) {
                        scope.launch {
                            selected = if (isInput) AppPrefs.micDevice else AppPrefs.speakerDevice
                            devices = withContext(Dispatchers.IO) { if (isInput) AudioDevices.inputs() else AudioDevices.outputs() }
                            expanded = true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    androidx.compose.material.icons.Icons.Filled.ArrowDropDown,
                    if (isInput) "Giriş aygıtı seç" else "Çıkış aygıtı seç",
                    tint = AppColors.TextMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = Color(0xFF111214),
        ) {
            Text(
                if (isInput) "Giriş Aygıtı (Mikrofon)" else "Çıkış Aygıtı (Hoparlör)",
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextMuted,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            (listOf("") + devices).forEach { name ->
                val isSel = name == selected || (selected.isNotBlank() && name.isNotBlank() &&
                    (name.startsWith(selected) || selected.startsWith(name)))
                DropdownMenuItem(
                    text = {
                        Text(
                            if (name.isEmpty()) "Varsayılan (Sistem)" else name,
                            color = if (isSel) AppColors.Accent else AppColors.TextPrimary,
                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = {
                        expanded = false
                        selected = name
                        scope.launch(Dispatchers.IO) {
                            if (isInput) VoiceEngine.switchInput(name) else VoiceEngine.switchOutput(name)
                        }
                    },
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Mobil yardımcılar: kullanıcı eylem sayfası, cihaz seçici sayfası, yuvarlak ses düğmesi
// ─────────────────────────────────────────────────────────────────────────────

/** Ses kanalındaki / üye listesindeki bir kullanıcıya uzun basma/dokunma → alt sayfa (sağ tık menüsünün karşılığı). */
@Composable
private fun UserActionSheet(
    user: ActiveUser,
    isOwner: Boolean,
    isLive: Boolean,
    inVoice: Boolean,
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit,
    onDismiss: () -> Unit,
    onMessage: () -> Unit,
    onAddFriend: () -> Unit,
    onKick: (() -> Unit)?,
    onWatchStream: (() -> Unit)?,
    onRequestStream: (() -> Unit)?,
) {
    ActionSheet(
        onDismiss = onDismiss,
        header = {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                UserAvatar(displayName = user.username, photoURL = user.photoURL, size = 48)
                Column(Modifier.weight(1f)) {
                    Text(user.username, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (user.game.isNotBlank()) Text("🎮 ${user.game}", fontSize = 13.sp, color = AppColors.TextMuted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (inVoice) {
                // Kişi başı ses seviyesi (0–200%)
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Text("🔊 Ses seviyesi: ${(volume * 100).toInt()}%", fontSize = 15.sp, color = AppColors.TextSecondary)
                    Slider(
                        value = volume,
                        onValueChange = { v -> onVolumeChange(if (kotlin.math.abs(v - 1f) < 0.04f) 1f else v) },
                        onValueChangeFinished = onVolumeChangeFinished,
                        valueRange = 0f..2f,
                        colors = SliderDefaults.colors(
                            thumbColor = AppColors.Accent, activeTrackColor = AppColors.Accent,
                            inactiveTrackColor = Color(0xFF4E5058),
                        ),
                    )
                }
            }
        },
        actions = buildList {
            if (onWatchStream != null) add(SheetAction("Yayını İzle", Icons.Outlined.Tv) { onWatchStream() })
            add(SheetAction("Mesaj Gönder", Icons.Outlined.Chat) { onMessage() })
            add(SheetAction("Arkadaş Ekle", Icons.Outlined.PersonAddAlt1) { onAddFriend() })
            if (onRequestStream != null) add(SheetAction("Yayın İste", Icons.Outlined.Tv) { onRequestStream() })
            if (onKick != null) add(SheetAction("Sunucudan At", Icons.Outlined.Gavel, danger = true) { onKick() })
        },
    )
}

/** Ses ekranı üst çubuğundaki "cihazlar" düğmesi → giriş/çıkış aygıtı seçimi alt sayfası. */
@Composable
private fun MobileDevicePickerButton() {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Default.HeadsetFilled, "Ses cihazları", tint = AppColors.TextPrimary)
    }
    if (open) MobileDeviceSheet { open = false }
}

@Composable
private fun MobileDeviceSheet(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var inputs by remember { mutableStateOf(emptyList<String>()) }
    var outputs by remember { mutableStateOf(emptyList<String>()) }
    var selIn by remember { mutableStateOf(AppPrefs.micDevice) }
    var selOut by remember { mutableStateOf(AppPrefs.speakerDevice) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            inputs = runCatching { AudioDevices.inputs() }.getOrDefault(emptyList())
            outputs = runCatching { AudioDevices.outputs() }.getOrDefault(emptyList())
        }
    }
    MobileSheet(onDismiss) {
        Column(Modifier.heightIn(max = 560.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            @Composable fun section(title: String, list: List<String>, selected: String, pick: (String) -> Unit) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AppColors.TextMuted, letterSpacing = 0.6.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                (listOf("") + list).forEach { name ->
                    val isSel = name == selected || (selected.isNotBlank() && name.isNotBlank() &&
                        (name.startsWith(selected) || selected.startsWith(name)))
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { pick(name) }.padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (name.isEmpty()) "Varsayılan (Sistem)" else name, fontSize = 16.sp,
                            color = if (isSel) AppColors.Accent else AppColors.TextPrimary,
                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        if (isSel) Text("✓", fontSize = 18.sp, color = AppColors.Accent)
                    }
                }
            }
            section("GİRİŞ AYGITI (MİKROFON)", inputs, selIn) { n ->
                selIn = n
                scope.launch(Dispatchers.IO) { VoiceEngine.switchInput(n) }
            }
            section("ÇIKIŞ AYGITI (HOPARLÖR / KULAKLIK)", outputs, selOut) { n ->
                selOut = n
                scope.launch(Dispatchers.IO) { VoiceEngine.switchOutput(n) }
            }
        }
    }
}

/** Ses ekranındaki büyük yuvarlak eylem düğmesi (etiketli, 56dp). */
@Composable
private fun MobileRoundButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.size(56.dp).clip(CircleShape)
                .background(if (active) activeColor else AppColors.BgElevated)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(26.dp)) }
        Text(label, fontSize = 12.sp, color = AppColors.TextMuted, maxLines = 1)
    }
}
