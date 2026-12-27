package com.furcord.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.io.File

@Composable
actual fun Modifier.fileDropTarget(
    enabled: Boolean,
    onHover: (Boolean) -> Unit,
    onFiles: (List<File>) -> Unit,
): Modifier = this
