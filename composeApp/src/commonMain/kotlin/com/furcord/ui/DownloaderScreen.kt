package com.furcord.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import com.furcord.ui.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furcord.download.DownloadManager
import com.furcord.download.DownloadManager.Quality
import com.furcord.platform.PlatformMedia
import kotlinx.coroutines.launch

private val TealBtn = Color(0xFF1A7A78)
private val BlueBtn = Color(0xFF1877F2)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloaderScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val mobile = LocalIsMobile.current
    val sidePad = if (mobile) 16.dp else 32.dp
    var url      by remember { mutableStateOf("") }
    var quality  by remember { mutableStateOf(Quality.P720) }
    var busy     by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var status   by remember { mutableStateOf("") }
    var isError  by remember { mutableStateOf(false) }
    var files    by remember { mutableStateOf<List<DownloadManager.MediaFile>>(emptyList()) }
    var toDelete by remember { mutableStateOf<DownloadManager.MediaFile?>(null) }
    var toEdit   by remember { mutableStateOf<DownloadManager.MediaFile?>(null) }
    var exportNotice by remember { mutableStateOf("") }

    // Ekran açılınca klasördeki mevcut dosyaları listele
    LaunchedEffect(Unit) { files = DownloadManager.listMedia() }

    val chatDls = DownloadManager.attachmentDownloads
    LaunchedEffect(chatDls.count { it.done }) { files = DownloadManager.listMedia() }

    Column(Modifier.fillMaxSize().background(AppColors.BgDeepest)) {
        // Üst çubuk
        if (mobile) {
            MobileTopBar(
                title = "Video / MP3 İndirici",
                subtitle = "Linkten indir, kırp ve klipleri yönet",
                actions = { MobileBellButton() },
            )
        } else {
            Row(
                Modifier.fillMaxWidth().height(56.dp).background(AppColors.BgSidebar).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, "Geri", tint = AppColors.TextPrimary)
                }
                Text("Video / MP3 İndirici", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
            }
        }

        // Silme onayı
        toDelete?.let { m ->
            AlertDialog(
                onDismissRequest = { toDelete = null },
                containerColor = AppColors.BgSidebar,
                title = { Text("Dosyayı sil", color = AppColors.TextPrimary, fontSize = 17.sp) },
                text = {
                    Text(
                        if (mobile) "\"${m.file.name}\" kalıcı olarak silinecek. Emin misiniz?"
                        else "\"${m.file.name}\" Geri Dönüşüm Kutusu'na taşınacak. Emin misiniz?",
                        color = AppColors.TextMuted, fontSize = 13.sp,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            DownloadManager.deleteFile(m.file)
                            files = DownloadManager.listMedia()
                            toDelete = null
                        }
                    }) { Text("Sil", color = AppColors.Danger) }
                },
                dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Vazgeç") } },
            )
        }

        // Kırpma düzenleyicisi (masaüstü + mobil)
        toEdit?.let { m ->
            key(m.file.absolutePath) {
                MediaTrimDialog(
                    file = m.file,
                    onDismiss = { toEdit = null },
                    onSaved = {
                        toEdit = null
                        scope.launch { files = DownloadManager.listMedia() }
                    },
                )
            }
        }

        HorizontalDivider(color = AppColors.Outline)

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            // ── Linkten Video / MP3 İndirme Formu (Masaüstü + Mobil) ─────────
            item(key = "url-downloader-form") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = sidePad, vertical = if (mobile) 16.dp else 24.dp),
                    verticalArrangement = Arrangement.spacedBy(if (mobile) 12.dp else 16.dp),
                ) {
                    Text("Video / Ses Bağlantısı (URL)", fontSize = if (mobile) 14.sp else 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            placeholder = { Text("YouTube, TikTok, Instagram, X linki yapıştır…", color = AppColors.TextMuted, fontSize = 13.sp) },
                            singleLine = true,
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = AppColors.TextPrimary,
                                unfocusedTextColor = AppColors.TextPrimary,
                                focusedBorderColor = BlueBtn,
                                unfocusedBorderColor = AppColors.Outline,
                            ),
                        )
                        Button(
                            onClick = {
                                com.furcord.platform.readClipboardText()?.let { url = it.trim() }
                            },
                            enabled = !busy,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BlueBtn),
                            contentPadding = PaddingValues(horizontal = if (mobile) 12.dp else 16.dp),
                            modifier = Modifier.height(54.dp),
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            if (!mobile) {
                                Spacer(Modifier.width(6.dp))
                                Text("Yapıştır")
                            }
                        }
                    }

                    Text("Kalite Seçimi", fontSize = if (mobile) 14.sp else 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Quality.entries.forEach { q ->
                            val selected = q == quality
                            Button(
                                onClick = { quality = q },
                                enabled = !busy,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (selected) BlueBtn else TealBtn.copy(alpha = 0.7f),
                                    disabledContainerColor = TealBtn.copy(alpha = 0.35f),
                                ),
                                border = if (selected) BorderStroke(1.5.dp, Color.White.copy(alpha = 0.7f)) else null,
                                contentPadding = PaddingValues(horizontal = if (mobile) 12.dp else 16.dp, vertical = 8.dp),
                                modifier = Modifier.height(if (mobile) 40.dp else 44.dp),
                            ) {
                                Text(q.label, fontSize = if (mobile) 13.sp else 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = Color.White)
                            }
                        }
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                busy = true; isError = false; progress = 0f; status = "Hazırlanıyor…"; exportNotice = ""
                                val err = DownloadManager.download(url.trim(), quality, { progress = it }, { status = it })
                                if (err == null) {
                                    progress = 1f
                                    status = if (mobile) {
                                        "Tamamlandı — İndirilenler/Furcord klasörüne kaydedildi"
                                    } else {
                                        "Tamamlandı — Masaüstündeki \"Furcord Medya\" klasörüne kaydedildi"
                                    }
                                    files = DownloadManager.listMedia()
                                } else {
                                    isError = true; status = err
                                }
                                busy = false
                            }
                        },
                        enabled = !busy && url.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BlueBtn),
                        modifier = Modifier.fillMaxWidth().height(if (mobile) 48.dp else 52.dp),
                    ) {
                        Icon(Icons.Default.Download, null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("İndir", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }

                    if (busy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (progress > 0f) LinearProgressIndicator(progress = { progress }, Modifier.weight(1f))
                            else LinearProgressIndicator(Modifier.weight(1f))
                            Text("%${(progress * 100).toInt()}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                        }
                    }
                    if (status.isNotEmpty()) {
                        Text(status, fontSize = 13.sp, color = if (isError) AppColors.Danger else AppColors.Online)
                    }
                    if (exportNotice.isNotEmpty()) {
                        Text(exportNotice, fontSize = 12.sp, color = AppColors.Accent)
                    }
                }
                HorizontalDivider(color = AppColors.Outline)
            }

            // ── Sohbetten indirilen ekler (görsel / GIF / video / dosya) ─────
            if (chatDls.isNotEmpty()) {
                item(key = "chat-downloads") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = sidePad, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Sohbet İndirmeleri",
                                fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (chatDls.any { it.done }) {
                                TextButton(onClick = { DownloadManager.clearFinishedAttachmentDownloads() }) {
                                    Text("Temizle", fontSize = 12.sp, color = AppColors.TextMuted)
                                }
                            }
                        }
                        chatDls.forEach { d ->
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                    .background(AppColors.BgSidebar).padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(d.name, fontSize = 14.sp, color = AppColors.TextPrimary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!d.done) {
                                    if (d.progress > 0f) LinearProgressIndicator(progress = { d.progress }, Modifier.fillMaxWidth())
                                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                                Text(
                                    d.status, fontSize = 12.sp,
                                    color = when { d.error -> AppColors.Danger; d.done -> AppColors.Online; else -> AppColors.TextMuted },
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = AppColors.Outline)
                }
            }

            // ── İndirilenler listesi başlığı ─────────────────────────────────
            item(key = "files-header") {
                Text(
                    "İndirilenler (${files.size})",
                    fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = sidePad, vertical = 12.dp),
                )
                if (files.isEmpty()) {
                    Text(
                        "Henüz indirilen dosya yok. Yukarıdan link yapıştırarak video/MP3 indirebilir veya yayın kliplerini burada kırpabilirsin.",
                        fontSize = 13.sp, color = AppColors.TextMuted,
                        modifier = Modifier.padding(horizontal = sidePad),
                    )
                }
            }

            items(files, key = { it.file.absolutePath }) { m ->
                Box(Modifier.padding(horizontal = sidePad, vertical = 4.dp)) {
                    MediaRow(
                        m = m,
                        onDelete = { toDelete = m },
                        onEdit = { toEdit = m },
                        onExport = if (mobile) {
                            {
                                scope.launch {
                                    PlatformMedia.exportToPublicDownloads(m.file)?.let { exportNotice = it }
                                }
                            }
                        } else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaRow(
    m: DownloadManager.MediaFile,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onExport: (() -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val mobile = LocalIsMobile.current
    val canEdit = m.isTrimmable
    if (mobile && menuOpen) {
        ActionSheet(
            onDismiss = { menuOpen = false },
            title = m.file.name,
            actions = buildList {
                add(SheetAction("Aç / Oynat", Icons.Default.PlayArrow) { DownloadManager.openFile(m.file) })
                if (canEdit) {
                    add(SheetAction("Düzenle (Kırp)", Icons.Outlined.ContentCut) { onEdit() })
                }
                if (onExport != null) {
                    add(SheetAction("İndirilenler klasörüne kaydet", Icons.Outlined.SaveAlt) { onExport() })
                }
                add(SheetAction("Sil", Icons.Outlined.Delete, danger = true) { onDelete() })
            },
        )
    }

    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(AppColors.BgSidebar)
                .clickable { DownloadManager.openFile(m.file) }
                .onLongPress(m.file.absolutePath, mobile) { menuOpen = true }
                .pointerInput(m.file.absolutePath) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                menuOpen = true
                            }
                        }
                    }
                }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (m.isAudio) {
                Icon(Icons.Default.MusicNote, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(40.dp))
            } else {
                var thumb by remember(m.file.absolutePath) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
                LaunchedEffect(m.file.absolutePath) { thumb = MediaThumbs.forFile(m.file) }
                Box(
                    Modifier.size(72.dp, 44.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    val t = thumb
                    if (t != null) androidx.compose.foundation.Image(t, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    else Icon(Icons.Default.Movie, contentDescription = null, tint = AppColors.Accent)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    m.file.name,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = 14.sp, color = AppColors.TextPrimary,
                )
                Text("${m.sizeText}  ·  ${m.dateText}", fontSize = 11.sp, color = AppColors.TextMuted)
            }
            if (canEdit) {
                if (mobile) {
                    IconButton(onClick = { onEdit() }, modifier = Modifier.size(42.dp)) {
                        Icon(Icons.Outlined.ContentCut, "Kırp", tint = AppColors.Accent, modifier = Modifier.size(20.dp))
                    }
                } else {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(Radius.Small))
                            .background(AppColors.BgElevated)
                            .clickable(onClickLabel = "Düzenle") { onEdit() }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Outlined.ContentCut, contentDescription = null, tint = AppColors.TextSecondary, modifier = Modifier.size(15.dp))
                        Text("Düzenle", fontSize = 12.sp, color = AppColors.TextSecondary)
                    }
                }
            }
            if (mobile) {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Default.MoreVert, "Seçenekler", tint = AppColors.TextMuted)
                }
            }
        }

        DropdownMenu(
            expanded = menuOpen && !mobile,
            onDismissRequest = { menuOpen = false },
            containerColor = Color(0xFF111214),
        ) {
            if (canEdit) {
                DropdownMenuItem(
                    text = { Text("Düzenle (kırp)", color = AppColors.TextPrimary, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Outlined.ContentCut, null, tint = AppColors.TextMuted, modifier = Modifier.size(16.dp)) },
                    onClick = { menuOpen = false; onEdit() },
                )
            }
            DropdownMenuItem(
                text = { Text("🗑 Sil", color = AppColors.Danger, fontSize = 13.sp) },
                onClick = { menuOpen = false; onDelete() },
            )
        }
    }
}
