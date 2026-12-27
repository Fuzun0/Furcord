package com.furcord.platform

import java.io.File
import javax.swing.filechooser.FileSystemView

actual val isDesktopPlatform: Boolean = true

actual fun appDataDir(): File = File(System.getProperty("user.home"))

actual fun mediaParentDir(): File =
    // OneDrive gibi taşınmış Masaüstü klasörlerini de doğru bulur
    runCatching { FileSystemView.getFileSystemView().homeDirectory }.getOrNull()
        ?.takeIf { it.isDirectory }
        ?: File(System.getProperty("user.home"), "Desktop")

actual fun toolsDir(): File = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "Furcord/bin")
actual fun discardRedirect(): ProcessBuilder.Redirect = ProcessBuilder.Redirect.DISCARD
