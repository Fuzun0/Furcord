package com.furcord.ui

import androidx.compose.runtime.Composable

/** Dokunmatik ekranda fare ipucu yok; yalnızca içerik çizilir. */
@Composable
actual fun PanelTooltip(text: String, content: @Composable () -> Unit) = content()
