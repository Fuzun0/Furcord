package com.furcord.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.furcord.auth.typingLabel

/** Sabit yükseklikli "<isim> yazıyor..." satırı (liste zıplamasın diye yer her zaman ayrılır). */
@Composable
fun TypingLine(names: List<String>, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(18.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
        if (names.isNotEmpty()) {
            Text(
                typingLabel(names), color = color, fontSize = 12.sp,
                fontStyle = FontStyle.Italic, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
