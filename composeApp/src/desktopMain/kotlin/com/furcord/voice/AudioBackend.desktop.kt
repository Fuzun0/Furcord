package com.furcord.voice

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine

private val FORMAT = AudioFormat(48000f, 16, 1, true, false)

private class DesktopCapture(private val l: TargetDataLine) : CaptureLine {
    override fun read(buf: ByteArray, off: Int, len: Int) = l.read(buf, off, len)
    override fun stop() = l.stop()
    override fun flush() = l.flush()
    override fun close() = l.close()
}

private class DesktopPlayback(private val l: SourceDataLine) : PlaybackLine {
    override val bufferSize: Int get() = l.bufferSize
    override fun available() = l.available()
    override fun write(buf: ByteArray, off: Int, len: Int) = l.write(buf, off, len)
    override fun drain() = l.drain()
    override fun stop() = l.stop()
    override fun flush() = l.flush()
    override fun close() = l.close()
}

private object DesktopAudioBackend : AudioBackend {
    override fun inputNames() = DesktopAudioDevices.inputs()
    override fun outputNames() = DesktopAudioDevices.outputs()
    override fun isInputSupported() = AudioSystem.isLineSupported(DataLine.Info(TargetDataLine::class.java, FORMAT))
    override fun isOutputSupported() = AudioSystem.isLineSupported(DataLine.Info(SourceDataLine::class.java, FORMAT))

    private fun TargetDataLine.openStart(bytes: Int) = apply { if (bytes > 0) open(FORMAT, bytes) else open(FORMAT); start() }
    private fun SourceDataLine.openStart(bytes: Int) = apply { if (bytes > 0) open(FORMAT, bytes) else open(FORMAT); start() }

    /** Seçili aygıttan aç; başarısızsa sistem varsayılanına düş. */
    override fun openInput(name: String, bufferBytes: Int): CaptureLine {
        if (name.isNotBlank()) runCatching {
            return DesktopCapture(DesktopAudioDevices.inputLine(name, FORMAT).openStart(bufferBytes))
        }
        return DesktopCapture(
            (AudioSystem.getLine(DataLine.Info(TargetDataLine::class.java, FORMAT)) as TargetDataLine).openStart(bufferBytes)
        )
    }

    override fun openOutput(name: String, bufferBytes: Int): PlaybackLine {
        if (name.isNotBlank()) runCatching {
            return DesktopPlayback(DesktopAudioDevices.outputLine(name, FORMAT).openStart(bufferBytes))
        }
        return DesktopPlayback(
            (AudioSystem.getLine(DataLine.Info(SourceDataLine::class.java, FORMAT)) as SourceDataLine).openStart(bufferBytes)
        )
    }
}

actual fun platformAudioBackend(): AudioBackend = DesktopAudioBackend
