@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.furcord.ui

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import java.awt.datatransfer.DataFlavor
import java.io.File

/**
 * Masaüstü: dışarıdan sürüklenen dosyaları kabul eder.
 * Hedef nesne ve lambda'lar recomposition boyunca sabit tutulur; aksi halde Compose
 * sürükleme sırasında drag-drop düğümünü yeniden oluşturur ve bırakma reddedilir.
 */
@Composable
actual fun Modifier.fileDropTarget(
    enabled: Boolean,
    onHover: (Boolean) -> Unit,
    onFiles: (List<File>) -> Unit,
): Modifier {
    val hoverCb by rememberUpdatedState(onHover)
    val filesCb by rememberUpdatedState(onFiles)
    val shouldStart = remember {
        { ev: DragAndDropEvent ->
            runCatching { ev.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) }.getOrDefault(false)
        }
    }
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { hoverCb(true) }
            override fun onExited(event: DragAndDropEvent) { hoverCb(false) }
            override fun onEnded(event: DragAndDropEvent) { hoverCb(false) }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val files = try {
                    (event.awtTransferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*>)
                        .filterIsInstance<File>()
                } catch (e: Throwable) {
                    println("[FileDrop] getTransferData basarisiz: ${e.message}")
                    emptyList()
                }
                hoverCb(false)
                if (files.isEmpty()) return false
                filesCb(files)
                return true
            }
        }
    }
    if (!enabled) return this
    return this.dragAndDropTarget(shouldStartDragAndDrop = shouldStart, target = target)
}
