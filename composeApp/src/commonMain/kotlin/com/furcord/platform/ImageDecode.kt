package com.furcord.platform

import androidx.compose.ui.graphics.ImageBitmap
import java.io.InputStream

/** Görseli (PNG/JPEG/WebP/GIF ilk kare…) çözer; başarısızsa istisna fırlatır. */
expect fun decodeImageBitmap(input: InputStream): ImageBitmap

/**
 * Animasyonlu GIF karelerini çözer: (kareler, her karenin süresi ms). Tek kareliyse veya platform desteklemiyorsa
 * null döner (çağıran statik yola düşer). Android: TODO — şimdilik null (ilk kare statik gösterilir).
 */
expect fun decodeAnimatedGif(bytes: ByteArray): Pair<List<ImageBitmap>, List<Int>>?
