package com.furcord.platform

import java.io.File

actual val isDesktopPlatform: Boolean = false

actual fun appDataDir(): File = AppContext.app.filesDir

actual fun mediaParentDir(): File = AppContext.app.getExternalFilesDir(null) ?: AppContext.app.filesDir

actual fun toolsDir(): File = File(AppContext.app.filesDir, "bin")
actual fun discardRedirect(): ProcessBuilder.Redirect = ProcessBuilder.Redirect.appendTo(File("/dev/null"))
