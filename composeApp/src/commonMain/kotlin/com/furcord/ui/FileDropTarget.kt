package com.furcord.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.io.File

/**
 * Masaüstü: dışarıdan sürüklenen dosyaları kabul eder. Android: sürükle-bırak yok → değiştirmeden döner.
 */
@Composable
expect fun Modifier.fileDropTarget(
    enabled: Boolean,
    onHover: (Boolean) -> Unit,
    onFiles: (List<File>) -> Unit,
): Modifier
