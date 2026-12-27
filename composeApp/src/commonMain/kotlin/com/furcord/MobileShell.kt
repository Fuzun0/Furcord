package com.furcord

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Headset
import androidx.compose.material.icons.outlined.HeadsetOff
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.StopScreenShare
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furcord.auth.AuthUser
import com.furcord.auth.DmRepository
import com.furcord.auth.RecentServers
import com.furcord.auth.ServerUnreadRepository
import com.furcord.platform.PlatformBackHandler
import com.furcord.ui.*
import com.furcord.update.UpdateManager
import kotlinx.coroutines.launch

internal enum class MobileTab(val label: String, val icon: ImageVector) {
    Servers("Sunucular", Icons.Outlined.Forum),
    Messages("Mesajlar", Icons.Outlined.ChatBubbleOutline),
    Downloads("İndirmeler", Icons.Outlined.Download),
    Profile("Profil", Icons.Outlined.Person),
}

/**
 * Android (mobil) kabuk: alt gezinme çubuğu (tablet/geniş ekranda gezinme rayı), sunucu çekmecesi,
 * kalıcı mini ses çubuğu. Masaüstü düzeni etkilenmez — yalnız [App] mobil platformda bunu çağırır.
 *
 * Geri tuşu zinciri (en içten dışa): alt sayfa/diyalog → sohbet/ses ekranı → kanal listesi →
 * sunucu listesi (lobi) → diğer sekmeler → Sunucular sekmesi → (kök) uygulamadan çık.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileShell(
    currentUser: AuthUser,
    hasUpdate: Boolean,
    latestVersionNotes: String,
    latestVersionTag: String,
    windowFocused: Boolean,
    serverState: AppServerState,
    onServerState: (AppServerState) -> Unit,
    voiceServer: Pair<String, String>?,
    onVoiceServer: (Pair<String, String>?) -> Unit,
    dmTarget: DmTarget?,
    dmRequestToken: Int,
    onOpenDm: (uid: String, name: String) -> Unit,
    onUserUpdated: (String, String) -> Unit,
    onSignOut: () -> Unit,
) {
    val compact = LocalIsCompact.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(MobileTab.Servers) }
    var showNotifs by remember { mutableStateOf(false) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val notifCount = rememberNotificationCount(hasUpdate)
    val dmUnread by DmRepository.unreadCount.collectAsState()
    val unreadSrv by ServerUnreadRepository.unreadServers.collectAsState()

    // Zil (sağ üst) ↔ MobileChrome
    SideEffect { MobileChrome.notifCount = notifCount }
    DisposableEffect(Unit) {
        MobileChrome.openNotifications = { showNotifs = true }
        onDispose { MobileChrome.openNotifications = null; MobileChrome.notifCount = 0 }
    }

    // Çekmece ↔ MobileChrome
    DisposableEffect(drawerState) {
        MobileChrome.openDrawer = { scope.launch { drawerState.open() } }
        onDispose { MobileChrome.openDrawer = null; MobileChrome.drawerOpen = false }
    }
    LaunchedEffect(drawerState.currentValue) { MobileChrome.drawerOpen = drawerState.currentValue == DrawerValue.Open }

    // DM isteği (bildirim / "Mesaj gönder") → Mesajlar sekmesi
    LaunchedEffect(dmRequestToken) { if (dmRequestToken > 0) tab = MobileTab.Messages }
    // Sohbetten "İndir" → İndirmeler sekmesi (App DownloadManager.openPageRequest ile Downloader durumunu ayarlar)
    LaunchedEffect(serverState) {
        if (serverState is AppServerState.Downloader) { tab = MobileTab.Downloads; onServerState(AppServerState.None) }
    }
    // Hangi sunucu görünür: bildirimler yalnızca gerçekten görünürken bastırılır
    LaunchedEffect(tab, serverState) {
        Notifier.visibleServerId = if (tab == MobileTab.Servers) (serverState as? AppServerState.InServer)?.serverId else null
    }

    fun openServer(id: String, name: String) {
        RecentServers.save(id, name)
        showNotifs = false
        tab = MobileTab.Servers
        onServerState(AppServerState.InServer(id, name))
    }

    // ── Geri tuşu (en son kaydedilen en yüksek öncelikli) ────────────────────
    PlatformBackHandler(enabled = tab == MobileTab.Servers && serverState is AppServerState.InServer) {
        onServerState(AppServerState.None)           // kanal listesi → sunucu listesi
    }
    PlatformBackHandler(enabled = tab != MobileTab.Servers) { tab = MobileTab.Servers }
    PlatformBackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
    PlatformBackHandler(enabled = showNotifs) { showNotifs = false }   // en son kayıt = en yüksek öncelik

    val navVisible = !MobileChrome.hideNav
    val tabContentModifier =
        if (compact) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom))

    val onNavSelect: (MobileTab) -> Unit = { t ->
        if (t == tab) {
            // Aynı sekmeye tekrar basınca kök ekrana dön
            if (t == MobileTab.Servers && serverState is AppServerState.InServer) onServerState(AppServerState.None)
        } else { showNotifs = false; tab = t }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = (tab == MobileTab.Servers && navVisible) || drawerState.isOpen,
        drawerContent = {
            ServerDrawer(
                activeServerId = (serverState as? AppServerState.InServer)?.serverId,
                voiceServerId = voiceServer?.first,
                unreadIds = unreadSrv.map { it.serverId }.toSet(),
                idToken = currentUser.idToken,
                onHome = { tab = MobileTab.Servers; onServerState(AppServerState.None); scope.launch { drawerState.close() } },
                onServer = { id, name -> openServer(id, name); scope.launch { drawerState.close() } },
            )
        },
    ) {
        Row(Modifier.fillMaxSize().background(AppColors.BgMain)) {
            if (!compact) {
                NavigationRail(containerColor = AppColors.BgDeepest, header = { MobileBellButton() }) {
                    Spacer(Modifier.weight(1f))
                    MobileTab.entries.forEach { t ->
                        NavigationRailItem(
                            selected = tab == t,
                            onClick = { onNavSelect(t) },
                            icon = { TabIcon(t, notifCount, dmUnread) },
                            label = { Text(t.label, fontSize = 11.sp) },
                            colors = navRailColors(),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                containerColor = AppColors.BgMain,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    Column {
                        if (MobileVoice.connected && navVisible) {
                            MiniVoiceBar(
                                onExpand = {
                                    val sid = MobileVoice.serverId
                                    if (sid != null) {
                                        tab = MobileTab.Servers
                                        onServerState(AppServerState.InServer(sid, voiceServer?.second ?: MobileVoice.channelName))
                                        MobileVoice.openRequest++
                                    }
                                },
                            )
                        }
                        if (compact && navVisible) {
                            NavigationBar(containerColor = AppColors.BgDeepest, tonalElevation = 0.dp) {
                                MobileTab.entries.forEach { t ->
                                    NavigationBarItem(
                                        selected = tab == t,
                                        onClick = { onNavSelect(t) },
                                        icon = { TabIcon(t, notifCount, dmUnread) },
                                        label = { Text(t.label, fontSize = 11.sp, maxLines = 1) },
                                        colors = navBarColors(),
                                    )
                                }
                            }
                        }
                    }
                },
            ) { inner ->
                Box(Modifier.fillMaxSize().padding(inner).then(tabContentModifier)) {
                    when (tab) {
                        MobileTab.Servers -> if (serverState is AppServerState.None || serverState is AppServerState.Downloader) {
                            ServerLobbyScreen(
                                currentUser        = currentUser,
                                hasUpdate          = hasUpdate,
                                isWindowFocused    = windowFocused,
                                latestVersionNotes = latestVersionNotes,
                                latestVersionTag   = latestVersionTag,
                                onJoinServer       = { id, name -> openServer(id, name) },
                                onSignOut          = onSignOut,
                                onUserUpdated      = onUserUpdated,
                                onOpenDm           = onOpenDm,
                                onOpenDownloader   = { tab = MobileTab.Downloads },
                            )
                        }
                        MobileTab.Messages -> MobileDmScreen(
                            currentUser = currentUser,
                            initialUid = dmTarget?.uid, initialName = dmTarget?.name,
                            requestToken = dmRequestToken,
                        )
                        MobileTab.Downloads -> DownloaderScreen(onBack = { tab = MobileTab.Servers })
                        MobileTab.Profile -> Column(Modifier.fillMaxSize()) {
                            MobileTopBar(
                                title = currentUser.nickname.ifEmpty { currentUser.displayName.ifEmpty { currentUser.email.substringBefore("@") } },
                                subtitle = "Profil ve ayarlar · v${UpdateManager.currentVersion}",
                                actions = { MobileBellButton() },
                            )
                            HorizontalDivider(color = AppColors.Outline)
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                ProfileSettingsDialog(
                                    currentUser = currentUser,
                                    onDismiss = {},
                                    onSignOut = onSignOut,
                                    onSaved = { n, p -> onUserUpdated(n, p) },
                                    asScreen = true,
                                )
                            }
                        }
                    }

                    // Sunucu ekranları: görünen sunucu + (varsa) ses bağlantısı süren sunucu.
                    // Ses sunucusu başka sekmedeyken de kompozisyonda kalır (gizli) → bağlantı kesilmez.
                    val visibleServer = (serverState as? AppServerState.InServer)?.takeIf { tab == MobileTab.Servers }
                    val shown = listOfNotNull(
                        visibleServer?.let { it.serverId to it.serverName },
                        voiceServer,
                    ).distinctBy { it.first }
                    shown.forEach { (sid, sname) ->
                        key(sid) {
                            val isVisible = visibleServer?.serverId == sid
                            Box(if (isVisible) Modifier.fillMaxSize() else Modifier.size(0.dp)) {
                                ServerDetailScreen(
                                    serverId      = sid,
                                    serverName    = sname,
                                    currentUser   = currentUser,
                                    hasUpdate     = hasUpdate,
                                    onLeaveServer = { onServerState(AppServerState.None) },
                                    onUserUpdated = onUserUpdated,
                                    onOpenDm      = onOpenDm,
                                    onSignOut     = onSignOut,
                                    onJoinServer  = { id, name -> openServer(id, name) },
                                    onVoiceConnectedChange = { connected ->
                                        if (connected) onVoiceServer(sid to sname)
                                        else if (voiceServer?.first == sid) onVoiceServer(null)
                                    },
                                    isVisible = isVisible,
                                )
                            }
                        }
                    }

                    // Bildirim ekranı: tüm içeriğin üstünde tam ekran, geri okuyla kapanır
                    if (showNotifs) {
                        val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        Column(
                            Modifier.fillMaxSize().background(AppColors.BgSidebar)
                                .clickable(interactionSource = src, indication = null) {},
                        ) {
                            MobileTopBar(
                                title = "Bildirimler",
                                subtitle = if (notifCount > 0) "$notifCount yeni" else null,
                                onBack = { showNotifs = false },
                            )
                            HorizontalDivider(color = AppColors.Outline)
                            NotificationPanelContent(
                                currentUser = currentUser,
                                hasUpdate = hasUpdate,
                                onJoinServer = { sid, sname -> openServer(sid, sname) },
                                onOpenServer = { sid, sname -> openServer(sid, sname) },
                                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                fillHeight = true,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun navBarColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = Color.White,
    selectedTextColor = AppColors.TextPrimary,
    indicatorColor = AppColors.Accent.copy(alpha = 0.45f),
    unselectedIconColor = AppColors.TextMuted,
    unselectedTextColor = AppColors.TextMuted,
)

@Composable
private fun navRailColors() = NavigationRailItemDefaults.colors(
    selectedIconColor = Color.White,
    selectedTextColor = AppColors.TextPrimary,
    indicatorColor = AppColors.Accent.copy(alpha = 0.45f),
    unselectedIconColor = AppColors.TextMuted,
    unselectedTextColor = AppColors.TextMuted,
)

@Composable
private fun TabIcon(t: MobileTab, notifCount: Int, dmUnread: Int) {
    val count = when (t) {
        MobileTab.Messages -> dmUnread
        else -> 0
    }
    BadgedBox(badge = {
        if (count > 0) Badge(containerColor = AppColors.Danger) { Text(if (count > 99) "99+" else "$count", fontSize = 10.sp, color = Color.White) }
    }) { Icon(t.icon, t.label) }
}

/** Ses kanalına bağlıyken alt çubuğun üstünde kalıcı mini çubuk; dokununca tam ses ekranı açılır. */
@Composable
private fun MiniVoiceBar(onExpand: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(AppColors.BgDark)) {
        HorizontalDivider(color = AppColors.Outline)
        if (MobileVoice.error.isNotBlank()) {
            Text(
                "⚠ ${MobileVoice.error}", fontSize = 12.sp, color = AppColors.Danger,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onExpand).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(AppColors.Online))
                Column(Modifier.weight(1f)) {
                    Text("Ses Bağlantısı" + if (MobileVoice.timer.isNotEmpty()) " · ${MobileVoice.timer}" else "",
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AppColors.Online, maxLines = 1)
                    Text(MobileVoice.channelName, fontSize = 14.sp, color = AppColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            MiniBtn(if (MobileVoice.muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, "Mikrofon", MobileVoice.muted) { MobileVoice.toggleMute?.invoke() }
            MiniBtn(if (MobileVoice.deafened) Icons.Outlined.HeadsetOff else Icons.Outlined.Headset, "Kulaklık", MobileVoice.deafened) { MobileVoice.toggleDeafen?.invoke() }
            MiniBtn(if (MobileVoice.sharing) Icons.Outlined.StopScreenShare else Icons.Outlined.ScreenShare, "Ekran paylaş", MobileVoice.sharing, AppColors.Accent) { MobileVoice.toggleShare?.invoke() }
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(AppColors.Danger).clickable { MobileVoice.disconnect?.invoke() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.CallEnd, "Bağlantıyı kes", tint = Color.White, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(6.dp))
        }
    }
}

@Composable
private fun MiniBtn(icon: ImageVector, desc: String, active: Boolean, activeColor: Color = AppColors.Danger, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(if (active) activeColor.copy(alpha = 0.25f) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, desc, tint = if (active) activeColor else AppColors.TextSecondary, modifier = Modifier.size(22.dp)) }
    }
}

/** Sol kenardan kaydırınca açılan sunucu çekmecesi (sunucu rayının mobil karşılığı). */
@Composable
private fun ServerDrawer(
    activeServerId: String?,
    voiceServerId: String?,
    unreadIds: Set<String>,
    idToken: String,
    onHome: () -> Unit,
    onServer: (String, String) -> Unit,
) {
    val listVersion by RecentServers.version.collectAsState()
    val servers = remember(activeServerId, listVersion) { RecentServers.load() }
    // Görseli bilinmeyen sunucu simgelerini çek (ortak harita)
    LaunchedEffect(servers, idToken) {
        servers.forEach { (sid, _) ->
            if (ServerIcons.urls[sid].isNullOrEmpty() && idToken.isNotBlank()) {
                runCatching { com.furcord.auth.FirestoreClient.getServerImageUrl(sid, idToken) }
                    .getOrNull()?.takeIf { it.isNotEmpty() }?.let { ServerIcons.urls[sid] = it }
            }
        }
    }
    ModalDrawerSheet(drawerContainerColor = AppColors.BgSidebar, modifier = Modifier.widthIn(max = 320.dp)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom))) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FurcordLogoIcon(size = 32.dp)
                Column {
                    Text("Furcord", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                    Text("v${UpdateManager.currentVersion}", fontSize = 12.sp, color = AppColors.TextMuted)
                }
            }
            HorizontalDivider(color = AppColors.Outline)
            DrawerRow(selected = activeServerId == null, title = "Ana sayfa (sunucularım)", onClick = onHome) {
                FurcordLogoIcon(size = 26.dp)
            }
            Text("SUNUCULAR", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AppColors.TextMuted, letterSpacing = 0.8.sp,
                modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp))
            LazyColumn(Modifier.weight(1f)) {
                items(servers, key = { it.first }) { (id, name) ->
                    val bmp = rememberCachedImage(ServerIcons.urls[id] ?: "")
                    DrawerRow(
                        selected = id == activeServerId,
                        title = name,
                        subtitle = if (id == voiceServerId) "Ses bağlantısı aktif" else null,
                        dot = id != activeServerId && id in unreadIds,
                        onClick = { onServer(id, name) },
                    ) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(AppColors.Accent), contentAlignment = Alignment.Center) {
                            if (bmp != null) androidx.compose.foundation.Image(bmp, name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            else Text(name.take(1).uppercase(), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerRow(
    selected: Boolean,
    title: String,
    subtitle: String? = null,
    dot: Boolean = false,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) AppColors.BgActive else Color.Transparent)
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { icon() }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = AppColors.TextPrimary, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = AppColors.Online, maxLines = 1)
        }
        if (dot) Box(Modifier.size(10.dp).clip(CircleShape).background(AppColors.Danger))
    }
}
