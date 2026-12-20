package com.furcord.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Poll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furcord.auth.ChatMessage

/** Sohbet girişindeki "+" menüsü: görsel yükle / anket oluştur. */
@Composable
fun AttachMenu(expanded: Boolean, onDismiss: () -> Unit, onUpload: () -> Unit, onPoll: () -> Unit) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF111214),
    ) {
        DropdownMenuItem(
            text = { Text("Görsel / dosya yükle", color = AppColors.TextPrimary) },
            leadingIcon = { Icon(Icons.Outlined.Image, null, tint = AppColors.TextMuted, modifier = Modifier.size(18.dp)) },
            onClick = { onDismiss(); onUpload() },
        )
        DropdownMenuItem(
            text = { Text("Anket oluştur", color = AppColors.TextPrimary) },
            leadingIcon = { Icon(Icons.Outlined.Poll, null, tint = AppColors.TextMuted, modifier = Modifier.size(18.dp)) },
            onClick = { onDismiss(); onPoll() },
        )
    }
}

private fun cleanPollText(s: String, max: Int) =
    s.replace('\n', ' ').replace('\r', ' ').replace('\u0001', ' ').replace('\u0002', ' ').trim().take(max)

private val POLL_DURATIONS = listOf(
    "1 saat" to 3_600_000L,
    "24 saat" to 86_400_000L,
    "3 gün" to 3 * 86_400_000L,
    "7 gün" to 7 * 86_400_000L,
    "Süresiz" to 0L,
)

/** Anket oluşturma penceresi. */
@Composable
fun CreatePollDialog(
    onDismiss: () -> Unit,
    onCreate: (question: String, options: List<String>, multi: Boolean, durationMs: Long) -> Unit,
) {
    var question by remember { mutableStateOf("") }
    val options = remember { mutableStateListOf("", "") }
    var multi by remember { mutableStateOf(false) }
    var durIdx by remember { mutableStateOf(1) }
    val cleaned = options.map { cleanPollText(it, 80) }.filter { it.isNotEmpty() }.distinct()
    val canSend = cleanPollText(question, 200).isNotEmpty() && cleaned.size >= 2

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.BgSidebar,
        title = { Text("Anket Oluştur", fontWeight = FontWeight.Bold, color = AppColors.TextPrimary) },
        text = {
            Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("SORU", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AppColors.TextMuted, letterSpacing = 0.8.sp)
                OutlinedTextField(
                    value = question, onValueChange = { question = it.take(200) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Ne sormak istiyorsun?", color = AppColors.TextSubtle) },
                )
                Text("SEÇENEKLER", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AppColors.TextMuted, letterSpacing = 0.8.sp)
                Column(Modifier.heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val scroll = androidx.compose.foundation.rememberScrollState()
                    Column(
                        Modifier.verticalScroll(scroll),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        options.forEachIndexed { i, v ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = v, onValueChange = { options[i] = it.take(80) },
                                    singleLine = true, modifier = Modifier.weight(1f),
                                    placeholder = { Text("Seçenek ${i + 1}", color = AppColors.TextSubtle) },
                                )
                                if (options.size > 2) {
                                    IconButton(onClick = { options.removeAt(i) }, Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Close, "Kaldır", tint = AppColors.TextMuted, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                TextButton(onClick = { if (options.size < 10) options.add("") }, enabled = options.size < 10) {
                    Text("+ Seçenek ekle", color = if (options.size < 10) AppColors.Accent else AppColors.TextSubtle)
                }
                Row(
                    Modifier.fillMaxWidth().clickable { multi = !multi },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    androidx.compose.material3.Checkbox(checked = multi, onCheckedChange = { multi = it })
                    Text("Birden fazla cevaba izin ver", fontSize = 13.sp, color = AppColors.TextPrimary)
                }
                Text("SÜRE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AppColors.TextMuted, letterSpacing = 0.8.sp)
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    POLL_DURATIONS.forEachIndexed { i, (label, _) ->
                        val sel = i == durIdx
                        Text(
                            label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            color = if (sel) AppColors.TextPrimary else AppColors.TextMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) AppColors.Accent.copy(alpha = 0.25f) else AppColors.BgElevated)
                                .border(1.dp, if (sel) AppColors.Accent else Color.Transparent, RoundedCornerShape(10.dp))
                                .clickable { durIdx = i }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSend,
                onClick = { onCreate(cleanPollText(question, 200), cleaned.take(10), multi, POLL_DURATIONS[durIdx].second) },
            ) { Text("Anketi Gönder", color = if (canSend) AppColors.Accent else AppColors.TextSubtle) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("İptal", color = AppColors.TextMuted) } },
    )
}

/** Mesajın altında gösterilen anket seçenekleri (soru MessageRow'da normal metin olarak görünür). */
@Composable
fun PollCard(msg: ChatMessage, myUid: String, onVote: (Int) -> Unit) {
    val counts = remember(msg.votes) { msg.votes.values.flatten().groupingBy { it }.eachCount() }
    val voters = msg.votes.count { it.value.isNotEmpty() }
    val now = System.currentTimeMillis()
    val closed = msg.pollEnds > 0 && now >= msg.pollEnds
    val mine = msg.votes[myUid].orEmpty()
    val denom = if (msg.pollMulti) voters.coerceAtLeast(1) else msg.votes.values.sumOf { it.size }.coerceAtLeast(1)
    Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        msg.pollOptions.forEachIndexed { i, label ->
            val c = counts[i] ?: 0
            val frac = (c.toFloat() / denom).coerceIn(0f, 1f)
            val isMine = i in mine
            val shape = RoundedCornerShape(Radius.Small)
            Box(
                Modifier.fillMaxWidth().clip(shape).background(AppColors.BgElevated)
                    .border(1.dp, if (isMine) AppColors.Accent else Color.Transparent, shape)
                    .then(if (closed) Modifier else Modifier.clickable { onVote(i) }),
            ) {
                if (frac > 0f) Box(Modifier.matchParentSize()) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(AppColors.Accent.copy(alpha = 0.25f)))
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isMine) Icon(Icons.Default.Check, null, tint = AppColors.Accent, modifier = Modifier.size(14.dp))
                    Text(label, fontSize = 13.sp, color = AppColors.TextPrimary, modifier = Modifier.weight(1f),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("$c oy · %${(frac * 100).toInt()}", fontSize = 11.sp, color = AppColors.TextMuted)
                }
            }
        }
        val remaining = if (msg.pollEnds <= 0) "Süresiz" else if (closed) "Sona erdi" else {
            val min = (msg.pollEnds - now) / 60_000
            when {
                min >= 1440 -> "${min / 1440} gün kaldı"
                min >= 60   -> "${min / 60} saat kaldı"
                else        -> "${min.coerceAtLeast(1)} dk kaldı"
            }
        }
        Text(
            "$voters oy · ${if (msg.pollMulti) "çoklu seçim" else "tek seçim"} · $remaining",
            fontSize = 11.sp, color = AppColors.TextSubtle,
        )
    }
}
