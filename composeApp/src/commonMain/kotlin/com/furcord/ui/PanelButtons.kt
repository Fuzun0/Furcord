package com.furcord.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Fare üstüne gelince küçük bir ipucu balonu gösterir. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PanelTooltip(text: String, content: @Composable () -> Unit) {
    TooltipArea(
        tooltip = {
            Surface(color = Color(0xFF111214), shape = RoundedCornerShape(6.dp)) {
                Text(
                    text, fontSize = 12.sp, color = AppColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        },
        delayMillis = 400,
        tooltipPlacement = TooltipPlacement.ComponentRect(
            anchor = Alignment.TopCenter,
            alignment = Alignment.TopCenter,
            offset = DpOffset(0.dp, (-6).dp),
        ),
        content = content,
    )
}

/**
 * Alt paneldeki tutarlı boyutlu ikon düğmesi: hover/basılı efekti, ipucu, el imleci.
 * [activeBg] verilirse düğme dolu renkli zeminle çizilir (ör. yayın / bağlantıyı kes).
 */
@Composable
fun PanelIconButton(
    icon: ImageVector,
    contentDescription: String,
    tooltip: String,
    onClick: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier,
    activeBg: Color? = null,
    size: Dp = 32.dp,
) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val pressed by src.collectIsPressedAsState()
    val target = when {
        activeBg != null -> activeBg.copy(alpha = if (pressed) 0.75f else if (hovered) 0.9f else 1f)
        pressed -> Color(0x33FFFFFF)
        hovered -> Color(0x1AFFFFFF)
        else -> Color.Transparent
    }
    val bg by animateColorAsState(target, tween(120))
    PanelTooltip(tooltip) {
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp))
                .background(bg)
                .hoverable(src)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = src, indication = null, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(18.dp))
        }
    }
}
