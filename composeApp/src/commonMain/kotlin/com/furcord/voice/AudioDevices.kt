package com.furcord.voice

/** Mikrofon yakalama hattı (48 kHz, 16-bit, mono, little-endian PCM). */
interface CaptureLine {
    /** Bloklayarak okur; okunan bayt sayısını döner. */
    fun read(buf: ByteArray, off: Int, len: Int): Int
    fun stop()
    fun flush()
    fun close()
}

/** Hoparlör çalma hattı (48 kHz, 16-bit, mono, little-endian PCM). */
interface PlaybackLine {
    val bufferSize: Int
    fun available(): Int
    fun write(buf: ByteArray, off: Int, len: Int): Int
    /** Tamponun bitmesini bekler (yalnızca bitmiş çalmalarda kullanın). */
    fun drain()
    fun stop()
    fun flush()
    fun close()
}

/**
 * Platform ses arka ucu. Masaüstü: javax.sound (eski davranış). Android: TODO phase B (AudioRecord/AudioTrack) —
 * şu an yok → [isInputSupported]/[isOutputSupported] false döner.
 */
interface AudioBackend {
    fun inputNames(): List<String>
    fun outputNames(): List<String>
    fun isInputSupported(): Boolean
    fun isOutputSupported(): Boolean
    /** Seçili aygıttan (yoksa/başarısızsa varsayılandan) açılmış ve başlatılmış hat. [bufferBytes] 0 = varsayılan. */
    fun openInput(name: String, bufferBytes: Int): CaptureLine
    fun openOutput(name: String, bufferBytes: Int): PlaybackLine
}

expect fun platformAudioBackend(): AudioBackend

/** Giriş/çıkış ses aygıtı listeleme ve açma yardımcıları. */
object AudioDevices {
    private val backend: AudioBackend by lazy { platformAudioBackend() }

    /** Yavaş olabilir: Dispatchers.IO üzerinde çağırın. */
    fun inputs(): List<String>  = backend.inputNames()
    fun outputs(): List<String> = backend.outputNames()

    fun isInputSupported(): Boolean = backend.isInputSupported()
    fun isOutputSupported(): Boolean = backend.isOutputSupported()
    fun openInput(name: String, bufferBytes: Int = 0): CaptureLine = backend.openInput(name, bufferBytes)
    fun openOutput(name: String, bufferBytes: Int = 0): PlaybackLine = backend.openOutput(name, bufferBytes)
}
