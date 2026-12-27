package com.furcord.platform

import androidx.compose.ui.input.pointer.PointerIcon

actual fun resizeHorizontalPointerIcon(): PointerIcon =
    PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR))
