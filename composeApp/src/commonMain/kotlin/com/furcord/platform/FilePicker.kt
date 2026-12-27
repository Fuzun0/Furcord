package com.furcord.platform

import java.io.File

/**
 * Opens a native file picker, resizes the selected image to 128×128 and
 * returns it as a Base64-encoded JPEG string, or null if cancelled.
 */
expect fun pickImageAsBase64(): String?

/** Seçici türü: süzgeç ve (Android'de) MIME tipi. */
enum class PickKind { Any, Image, Audio }

/**
 * Tek dosya seçtirir; iptalde null. Masaüstü: AWT FileDialog (çağıran iş parçacığında bloklar —
 * Dispatchers.IO'dan çağırın). Android: SAF belge seçici; seçilen içerik uygulama önbelleğine kopyalanıp
 * `File` olarak döner.
 */
expect suspend fun pickFile(title: String, kind: PickKind = PickKind.Any): File?
