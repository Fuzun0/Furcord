package com.furcord.platform

import androidx.compose.ui.input.pointer.PointerIcon

/** Yatay yeniden boyutlandırma imleci (masaüstü: E_RESIZE). Android'de imleç yoktur → varsayılan. */
expect fun resizeHorizontalPointerIcon(): PointerIcon
