package com.furcord.platform

import androidx.compose.runtime.Composable

/**
 * Sistem "geri" tuşu/hareketi. Android'de androidx BackHandler; masaüstünde etkisiz.
 * Aynı anda birden çok etkin işleyici varsa EN SON kompoze edilen (en içteki) çalışır.
 */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)
