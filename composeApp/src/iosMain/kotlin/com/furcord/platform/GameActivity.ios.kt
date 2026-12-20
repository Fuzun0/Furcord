package com.furcord.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

actual object GameActivity {
    private val _current = MutableStateFlow("")
    actual val current: StateFlow<String> = _current
    actual fun start() = Unit
    actual fun stop() = Unit
}
