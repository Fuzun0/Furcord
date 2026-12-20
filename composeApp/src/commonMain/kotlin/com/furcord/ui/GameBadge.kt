package com.furcord.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val GAME_EMOJI = mapOf(
    "VALORANT" to "🎯", "Counter-Strike 2" to "🔫", "Counter-Strike: GO" to "🔫",
    "League of Legends" to "⚔️", "Dota 2" to "🛡️", "Fortnite" to "🏗️",
    "Grand Theft Auto V" to "🚗", "Roblox" to "🧱", "Minecraft" to "⛏️",
    "Overwatch 2" to "🦸", "Apex Legends" to "🪂", "Elden Ring" to "🗡️",
    "Rocket League" to "⚽", "EA FC" to "⚽", "Terraria" to "🌳", "Among Us" to "🚀",
    "Euro Truck Simulator 2" to "🚚", "Valheim" to "🪓", "Rust" to "🔧",
)

private val GAME_COLORS = listOf(
    Color(0xFF5865F2), Color(0xFF3BA55D), Color(0xFFED4245), Color(0xFFFAA61A),
    Color(0xFFEB459E), Color(0xFF1ABC9C),
)

/** Oyun adının yanında gösterilen küçük oyun simgesi (emoji + renkli zemin). Oyun boşsa hiçbir şey çizmez. */
@Composable
fun GameBadge(game: String, size: Dp = 14.dp) {
    if (game.isEmpty()) return
    val color = GAME_COLORS[(game.hashCode() and 0x7fffffff) % GAME_COLORS.size]
    Box(
        modifier = Modifier.size(size).clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center,
    ) {
        val emoji = GAME_EMOJI[game]
        if (emoji != null) Text(emoji, fontSize = (size.value * 0.65f).sp)
        else Text(game.first().uppercase(), fontSize = (size.value * 0.65f).sp,
            fontWeight = FontWeight.Bold, color = Color.White)
    }
}
