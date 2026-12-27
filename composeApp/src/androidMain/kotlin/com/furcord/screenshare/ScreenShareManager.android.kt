package com.furcord.screenshare

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.StateFlow

/**
 * Android actual — [AndroidScreenEngine]'i sarar. Kaynak olarak yalnızca "Tüm ekran" sunulur
 * (MediaProjection); sistemin kendi izin penceresi ayrıca açılır.
 */
actual object ScreenShareManager {
    private val allScreen = ShareSource(0, "Tüm ekran", isScreen = true)

    actual fun setPeers(peers: List<Pair<String, Int>>) = Unit   // eşler VoiceEngine'den okunur

    actual fun start() = AndroidScreenEngine.start(AndroidScreenEngine.quality.value)
    actual fun start(source: ShareSource, quality: StreamQuality) = AndroidScreenEngine.start(quality)
    /** Tek kaynak olduğundan yalnızca kaliteyi günceller; yayın kesilmez. */
    actual fun switchSource(source: ShareSource, quality: StreamQuality) {
        if (!isActive) AndroidScreenEngine.start(quality) else AndroidScreenEngine.setQuality(quality)
    }
    actual fun stop() = AndroidScreenEngine.stop()

    actual val isActive: Boolean
        get() = AndroidScreenEngine.isActive || AndroidScreenEngine.starting

    actual fun listSources(): List<ShareSource> = listOf(allScreen)
    actual fun thumbnail(source: ShareSource): ImageBitmap? = null

    actual val quality: StateFlow<StreamQuality>
        get() = AndroidScreenEngine.quality
    actual fun setQuality(q: StreamQuality) = AndroidScreenEngine.setQuality(q)

    actual val sourceTitle: StateFlow<String>
        get() = AndroidScreenEngine.sourceTitle

    actual val localFrame: StateFlow<ImageBitmap?>
        get() = AndroidScreenEngine.localFrame

    actual val receiverFrame: StateFlow<ImageBitmap?>
        get() = AndroidScreenEngine.receiverFrame

    actual fun startReceiver() = AndroidScreenEngine.startReceiver()
    actual fun watchUser(uidHash: Int) = AndroidScreenEngine.watchUser(uidHash)
    actual fun hintBroadcaster(uidHash: Int) = AndroidScreenEngine.hintBroadcaster(uidHash)
    actual fun stopReceiver() = AndroidScreenEngine.stopReceiver()
    actual fun stopReceiverFull() = AndroidScreenEngine.stopReceiverFull()

    actual val broadcastingUidHash: StateFlow<Int>
        get() = AndroidScreenEngine.broadcastingUidHash
}
