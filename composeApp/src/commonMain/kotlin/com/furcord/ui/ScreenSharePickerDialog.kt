package com.furcord.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.furcord.ui.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Window
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.furcord.screenshare.ScreenShareManager
import com.furcord.screenshare.ShareSource
import com.furcord.screenshare.StreamAudioPrefs
import com.furcord.screenshare.StreamQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Geniş ve kullanışlı "Yayın Aç / Ekranını Paylaş" penceresi (Masaüstü + Mobil).
 *
 * Not: `usePlatformDefaultWidth = false` ile varsayılan ~520dp genişlik kısıtı kaldırılmıştır;
 * masaüstünde büyük önizleme ızgarası ve pencere arama çubuğu, mobilde ise 2x2 dokunmatik kalite
 * kartları ve net yerleşim sunar.
 */
@Composable
fun ScreenSharePickerDialog(
    onDismiss: () -> Unit,
    onStart: (ShareSource, StreamQuality) -> Unit,
) {
    val mobile = LocalIsMobile.current
    val isDesktop = com.furcord.platform.isDesktopPlatform
    val scope = rememberCoroutineScope()

    var sources by remember { mutableStateOf<List<ShareSource>?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) } // 0 = Ekranlar, 1 = Uygulama pencereleri
    var searchQuery by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<ShareSource?>(null) }
    var quality by remember { mutableStateOf(ScreenShareManager.quality.value) }
    var refreshTick by remember { mutableIntStateOf(0) }

    fun reloadSources() {
        scope.launch {
            refreshing = true
            val list = withContext(Dispatchers.IO) { ScreenShareManager.listSources() }
            sources = list
            val cur = selected
            selected = if (cur != null && list.any { it.id == cur.id && it.isScreen == cur.isScreen }) {
                list.first { it.id == cur.id && it.isScreen == cur.isScreen }
            } else {
                list.firstOrNull { it.isScreen == (tab == 0) } ?: list.firstOrNull()
            }
            refreshTick++
            refreshing = false
        }
    }

    LaunchedEffect(Unit) { reloadSources() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        if (mobile || !isDesktop) {
            MobileSharePickerContent(
                selected = selected,
                quality = quality,
                onQualityChange = { quality = it },
                onDismiss = onDismiss,
                onStart = {
                    val src = selected ?: ShareSource(0, "Tüm ekran", isScreen = true)
                    onStart(src, quality)
                },
            )
        } else {
            DesktopSharePickerContent(
                sources = sources,
                refreshing = refreshing,
                refreshTick = refreshTick,
                tab = tab,
                onTabChange = { newTab ->
                    tab = newTab
                    searchQuery = ""
                    val list = sources
                    if (list != null && selected?.isScreen != (newTab == 0)) {
                        selected = list.firstOrNull { it.isScreen == (newTab == 0) }
                    }
                },
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                selected = selected,
                onSelect = { selected = it },
                quality = quality,
                onQualityChange = { quality = it },
                onRefresh = { reloadSources() },
                onDismiss = onDismiss,
                onStart = { selected?.let { onStart(it, quality) } },
            )
        }
    }
}

@Composable
private fun DesktopSharePickerContent(
    sources: List<ShareSource>?,
    refreshing: Boolean,
    refreshTick: Int,
    tab: Int,
    onTabChange: (Int) -> Unit,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    selected: ShareSource?,
    onSelect: (ShareSource) -> Unit,
    quality: StreamQuality,
    onQualityChange: (StreamQuality) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onStart: () -> Unit,
) {
    val screenCount = sources?.count { it.isScreen } ?: 0
    val windowCount = sources?.count { !it.isScreen } ?: 0
    val shareAudio by StreamAudioPrefs.shareSystemAudio.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxWidth(0.90f)
            .widthIn(min = 780.dp, max = 1040.dp)
            .fillMaxHeight(0.88f)
            .heightIn(min = 580.dp, max = 840.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.BgSidebar)
            .border(1.dp, AppColors.Outline, RoundedCornerShape(16.dp))
            .padding(horizontal = 26.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ── Üst Başlık Çubuğu ────────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.Accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.ScreenShare, null, tint = AppColors.Accent, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Ekranını Paylaş", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                Text(
                    "Paylaşmak istediğin monitörü veya açık uygulama penceresini seç",
                    fontSize = 12.sp,
                    color = AppColors.TextMuted,
                )
            }
            OutlinedButton(
                onClick = onRefresh,
                enabled = !refreshing,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.TextSecondary),
            ) {
                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Yenile", fontSize = 12.sp)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Close, "Kapat", tint = AppColors.TextMuted)
            }
        }

        // ── Sekme Seçici (Segment Butonlar) + Pencere Arama ──────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.BgDeepest)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SourceTabPill(
                    selected = tab == 0,
                    icon = Icons.Outlined.DesktopWindows,
                    label = "Ekranlar",
                    badge = if (sources != null) "$screenCount" else null,
                    onClick = { onTabChange(0) },
                )
                SourceTabPill(
                    selected = tab == 1,
                    icon = Icons.Outlined.Window,
                    label = "Uygulama Pencereleri",
                    badge = if (sources != null) "$windowCount" else null,
                    onClick = { onTabChange(1) },
                )
            }

            Spacer(Modifier.weight(1f))

            if (tab == 1) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Pencere ara…", fontSize = 12.sp, color = AppColors.TextMuted) },
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = AppColors.TextMuted, modifier = Modifier.size(18.dp)) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { onSearchChange("") }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, "Temizle", tint = AppColors.TextMuted, modifier = Modifier.size(14.dp))
                            }
                        }
                    } else null,
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(fontSize = 13.sp, color = AppColors.TextPrimary),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.width(260.dp).height(46.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AppColors.Accent,
                        unfocusedBorderColor = AppColors.Outline,
                    ),
                )
            }
        }

        // ── Büyük Kaynak Önizleme Izgarası (kesilmeyen esnek alan) ───────────
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.BgDeepest.copy(alpha = 0.7f))
                .border(1.dp, AppColors.Outline, RoundedCornerShape(12.dp))
                .padding(14.dp),
        ) {
            val list = sources
            if (list == null) {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(32.dp), color = AppColors.Accent, strokeWidth = 3.dp)
                    Text("Ekran ve pencereler taranıyor…", fontSize = 13.sp, color = AppColors.TextMuted)
                }
            } else {
                val filtered = list
                    .filter { it.isScreen == (tab == 0) }
                    .filter { searchQuery.isBlank() || it.title.contains(searchQuery.trim(), ignoreCase = true) }
                if (filtered.isEmpty()) {
                    Column(
                        Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            if (tab == 0) Icons.Outlined.DesktopWindows else Icons.Outlined.Window,
                            null,
                            tint = AppColors.TextSubtle,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            when {
                                searchQuery.isNotBlank() -> "\"$searchQuery\" ile eşleşen pencere bulunamadı."
                                tab == 0 -> "Paylaşılabilir ekran bulunamadı."
                                else -> "Paylaşılabilir açık uygulama penceresi bulunamadı."
                            },
                            color = AppColors.TextMuted,
                            fontSize = 13.sp,
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(if (tab == 0) 310.dp else 240.dp),
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(filtered, key = { "${it.isScreen}-${it.id}" }) { src ->
                            SourceCard(
                                source = src,
                                refreshTick = refreshTick,
                                selected = selected?.id == src.id && selected?.isScreen == src.isScreen,
                                onClick = { onSelect(src) },
                            )
                        }
                    }
                }
            }
        }

        if (tab == 1) {
            Text(
                "İpucu: Tam ekran (özel mod) çalışan bazı oyunlar pencere listesinde siyah görünebilir; bu durumda “Ekranlar” sekmesinden monitörünü paylaş.",
                fontSize = 11.sp,
                color = AppColors.TextSubtle,
            )
        }

        // ── Alt Ayar Şeridi: Yayın Kalitesi + Sistem Sesi Yan Yana ───────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Kalite seçimi (sol blok)
            Column(
                modifier = Modifier
                    .weight(1.35f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.BgElevated)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "YAYIN KALİTESİ",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.TextMuted,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text("Yayın sırasında da değiştirilebilir", fontSize = 11.sp, color = AppColors.TextSubtle)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StreamQuality.entries.forEach { q ->
                        QualityOptionCard(
                            q = q,
                            selected = q == quality,
                            onClick = { onQualityChange(q) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Bilgisayar sesi kartı (sağ blok)
            Row(
                modifier = Modifier
                    .weight(0.9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.BgElevated)
                    .clickable { StreamAudioPrefs.shareSystemAudio.value = !shareAudio }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (shareAudio) AppColors.Accent.copy(alpha = 0.18f) else AppColors.BgDeepest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (shareAudio) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff,
                        null,
                        tint = if (shareAudio) AppColors.Accent else AppColors.TextMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Bilgisayar sesini paylaş", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                    Text(
                        "Oyun ve medya sesleri yayına gider (Furcord konuşma sesleri hariç).",
                        fontSize = 11.sp,
                        color = AppColors.TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = shareAudio,
                    onCheckedChange = { StreamAudioPrefs.shareSystemAudio.value = it },
                )
            }
        }

        // ── Alt Aksiyon Çubuğu (Seçili kaynak özeti + Büyük Butonlar) ────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val sel = selected
            if (sel != null) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppColors.BgDeepest)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        if (sel.isScreen) Icons.Outlined.DesktopWindows else Icons.Outlined.Window,
                        null,
                        tint = AppColors.Accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        "Seçili: ${sel.title}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = AppColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(46.dp).widthIn(min = 105.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.TextSecondary),
            ) {
                Text("İptal", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }

            Button(
                enabled = selected != null,
                onClick = onStart,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(46.dp).widthIn(min = 175.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Accent),
            ) {
                Icon(Icons.Outlined.ScreenShare, null, modifier = Modifier.size(18.dp), tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text("Yayına Başla", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

@Composable
private fun MobileSharePickerContent(
    selected: ShareSource?,
    quality: StreamQuality,
    onQualityChange: (StreamQuality) -> Unit,
    onDismiss: () -> Unit,
    onStart: () -> Unit,
) {
    val shareAudio by StreamAudioPrefs.shareSystemAudio.collectAsState()
    val qualities = StreamQuality.entries

    Column(
        modifier = Modifier
            .fillMaxWidth(0.95f)
            .widthIn(max = 520.dp)
            .heightIn(max = 680.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(AppColors.BgSidebar)
            .border(1.dp, AppColors.Outline, RoundedCornerShape(20.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Başlık
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.Accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.ScreenShare, null, tint = AppColors.Accent, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Ekranını Paylaş", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                Text("Ses kanalındaki kişilere canlı yayın başlat", fontSize = 12.sp, color = AppColors.TextMuted)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Close, "Kapat", tint = AppColors.TextMuted)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Mobil Ekran Kaynağı Kartı
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppColors.Accent.copy(alpha = 0.12f))
                    .border(1.5.dp, AppColors.Accent, RoundedCornerShape(14.dp))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColors.BgDeepest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.PhoneAndroid, null, tint = AppColors.Accent, modifier = Modifier.size(28.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        selected?.title ?: "Telefon Ekranı / Tek Uygulama",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.TextPrimary,
                    )
                    Text(
                        "“Yayına Başla”ya dokunduğunda Android izin ekranından tek bir uygulamayı ya da tüm ekranı seçebilirsin.",
                        fontSize = 12.sp,
                        color = AppColors.TextSecondary,
                    )
                }
            }

            // 2x2 Büyük Dokunmatik Kalite Izgarası
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "YAYIN KALİTESİ",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.TextMuted,
                    letterSpacing = 0.7.sp,
                )
                for (rowItems in qualities.chunked(2)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (q in rowItems) {
                            val sel = q == quality
                            val mobileDesc = "${q.maxHeight}p • 30 fps"
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(64.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) AppColors.Accent.copy(alpha = 0.18f) else AppColors.BgElevated)
                                    .border(1.5.dp, if (sel) AppColors.Accent else AppColors.Outline, RoundedCornerShape(12.dp))
                                    .clickable { onQualityChange(q) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        q.label,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (sel) AppColors.Accent else AppColors.TextPrimary,
                                    )
                                    Text(mobileDesc, fontSize = 12.sp, color = AppColors.TextMuted)
                                }
                                if (sel) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(AppColors.Accent),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Telefon sesini paylaş kartı
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppColors.BgElevated)
                    .clickable { StreamAudioPrefs.shareSystemAudio.value = !shareAudio }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    if (shareAudio) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff,
                    null,
                    tint = if (shareAudio) AppColors.Accent else AppColors.TextMuted,
                    modifier = Modifier.size(24.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Cihaz sesini paylaş", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                    Text(
                        "Oyun ve video sesleri izleyicilere iletilir (sesli sohbet hariç).",
                        fontSize = 12.sp,
                        color = AppColors.TextMuted,
                    )
                }
                Switch(
                    checked = shareAudio,
                    onCheckedChange = { StreamAudioPrefs.shareSystemAudio.value = it },
                )
            }
        }

        // Alt Butonlar (büyük ve eşit dokunma alanı)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(0.9f).height(50.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.TextSecondary),
            ) {
                Text("İptal", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = onStart,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1.3f).height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Accent),
            ) {
                Icon(Icons.Outlined.ScreenShare, null, modifier = Modifier.size(18.dp), tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text("Yayına Başla", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

@Composable
private fun SourceTabPill(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    badge: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AppColors.Accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            icon,
            null,
            tint = if (selected) Color.White else AppColors.TextMuted,
            modifier = Modifier.size(16.dp),
        )
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else AppColors.TextSecondary,
        )
        if (badge != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) Color.White.copy(alpha = 0.22f) else AppColors.BgElevated)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(
                    badge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) Color.White else AppColors.TextMuted,
                )
            }
        }
    }
}

@Composable
private fun QualityOptionCard(
    q: StreamQuality,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) AppColors.Accent.copy(alpha = 0.18f) else AppColors.BgDeepest)
            .border(1.5.dp, if (selected) AppColors.Accent else AppColors.Outline, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                q.label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) AppColors.Accent else AppColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Icon(Icons.Default.Check, null, tint = AppColors.Accent, modifier = Modifier.size(14.dp))
            }
        }
        Text(q.desc, fontSize = 11.sp, color = AppColors.TextMuted, maxLines = 1)
    }
}

@Composable
private fun SourceCard(
    source: ShareSource,
    refreshTick: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val thumb by produceState<ImageBitmap?>(null, source.id, source.isScreen, refreshTick) {
        value = withContext(Dispatchers.IO) { ScreenShareManager.thumbnail(source) }
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) AppColors.Accent.copy(alpha = 0.16f) else AppColors.BgElevated)
            .border(2.dp, if (selected) AppColors.Accent else AppColors.Outline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(AppColors.BgDeepest),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = thumb
            if (bmp != null) {
                Image(bmp, source.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else {
                Icon(
                    if (source.isScreen) Icons.Outlined.DesktopWindows else Icons.Outlined.Window,
                    null,
                    tint = AppColors.TextSubtle,
                    modifier = Modifier.size(34.dp),
                )
            }
            if (selected) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(AppColors.Accent)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                    Text("Seçili", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                if (source.isScreen) Icons.Outlined.DesktopWindows else Icons.Outlined.Window,
                null,
                tint = if (selected) AppColors.Accent else AppColors.TextMuted,
                modifier = Modifier.size(15.dp),
            )
            Text(
                source.title,
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = AppColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
