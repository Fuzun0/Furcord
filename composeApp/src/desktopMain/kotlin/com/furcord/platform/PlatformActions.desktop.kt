package com.furcord.platform

import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI

actual fun copyToClipboard(text: String) {
    val cb = Toolkit.getDefaultToolkit().systemClipboard
    cb.setContents(StringSelection(text), null)
}

actual fun readClipboardText(): String? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
}.getOrNull()

actual fun openUrlInBrowser(url: String): Boolean = runCatching {
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(URI(url)); true
    } else false
}.getOrDefault(false)

actual fun openFileExternally(file: File) {
    runCatching {
        if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(file)
    }
}

actual fun moveToTrash(file: File): Boolean = runCatching {
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH))
        Desktop.getDesktop().moveToTrash(file)
    else
        file.delete()
}.getOrDefault(false)

actual fun bringAppToFront() {}

actual fun appReturnLink(): String? = null

actual fun authSessionBegin() {}

actual fun authSessionEnd() {}

actual fun installApk(file: File): String? = "APK kurulumu yalnızca Android sürümünde desteklenir."
