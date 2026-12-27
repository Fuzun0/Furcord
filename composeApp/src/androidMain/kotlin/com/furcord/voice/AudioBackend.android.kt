package com.furcord.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.AcousticEchoCanceler
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.furcord.platform.ActivityBridge
import com.furcord.platform.AppContext
import kotlinx.coroutines.runBlocking

private const val RATE = 48_000

/**
 * Ses yönlendirme: MODE_IN_COMMUNICATION + ses odağı + iletişim aygıtı (hoparlör/ahize/Bluetooth/kablolu).
 * Açık hat sayısı sayılır; ilk hat açılınca kurulur, sonuncu kapanınca geri alınır.
 */
internal object AndroidAudioRouter {
    private val am: AudioManager get() = AppContext.app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val lock = Any()
    private var refs = 0
    private var prevMode = AudioManager.MODE_NORMAL
    private var focusReq: AudioFocusRequest? = null
    private var scoStarted = false
    private var prevSpeaker = false
    private var mutedByFocus = false
    private var prevMuted = false
    private var prevDeaf = false

    /** Seçili çıkış aygıtı (null = otomatik). */
    @Volatile var selectedOutput: AudioDeviceInfo? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // Telefon çağrısı vb.: mikrofonu ve sesi duraklat
                if (!mutedByFocus) {
                    mutedByFocus = true
                    prevMuted = VoiceEngine.isMuted; prevDeaf = VoiceEngine.isDeafened
                    VoiceEngine.isMuted = true; VoiceEngine.isDeafened = true
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (mutedByFocus) {
                mutedByFocus = false
                VoiceEngine.isMuted = prevMuted; VoiceEngine.isDeafened = prevDeaf
            }
        }
    }

    fun acquire() = synchronized(lock) {
        if (refs++ == 0) {
            prevMode = am.mode
            @Suppress("DEPRECATION") run { prevSpeaker = am.isSpeakerphoneOn }
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                .setOnAudioFocusChangeListener(focusListener, Handler(Looper.getMainLooper()))
                .build()
            focusReq = req
            runCatching { am.requestAudioFocus(req) }
            applyRoute(selectedOutput)
        }
    }

    fun release() = synchronized(lock) {
        if (refs > 0 && --refs == 0) {
            clearRoute()
            focusReq?.let { runCatching { am.abandonAudioFocusRequest(it) } }
            focusReq = null
            if (mutedByFocus) {
                mutedByFocus = false
                VoiceEngine.isMuted = prevMuted; VoiceEngine.isDeafened = prevDeaf
            }
            am.mode = prevMode
        }
    }

    /** Çıkış aygıtı seçimi değişti. */
    fun reroute(dev: AudioDeviceInfo?) = synchronized(lock) {
        selectedOutput = dev
        if (refs > 0) applyRoute(dev)
    }

    private fun isBluetooth(t: Int) = t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
        (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET)

    private fun applyRoute(dev: AudioDeviceInfo?) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val avail = am.availableCommunicationDevices
                val target = dev?.let { d -> avail.firstOrNull { it.id == d.id } }
                    ?: avail.firstOrNull { isBluetooth(it.type) }
                    ?: avail.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                            it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                    }
                    ?: avail.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (target != null) am.setCommunicationDevice(target) else am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                when {
                    dev != null && isBluetooth(dev.type) -> { am.isSpeakerphoneOn = false; startSco() }
                    dev != null && dev.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> { stopSco(); am.isSpeakerphoneOn = false }
                    dev != null && dev.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> { stopSco(); am.isSpeakerphoneOn = true }
                    dev != null -> { stopSco(); am.isSpeakerphoneOn = false }   // kablolu/USB: sistem yönlendirir
                    else -> {
                        // otomatik: kulaklık/BT varsa onlar, yoksa hoparlör
                        val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                        val hasWired = outs.any {
                            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                        }
                        val hasBt = outs.any { isBluetooth(it.type) }
                        if (hasBt) { am.isSpeakerphoneOn = false; startSco() }
                        else { stopSco(); am.isSpeakerphoneOn = !hasWired }
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun startSco() { if (!scoStarted) { am.startBluetoothSco(); am.isBluetoothScoOn = true; scoStarted = true } }

    @Suppress("DEPRECATION")
    private fun stopSco() { if (scoStarted) { runCatching { am.isBluetoothScoOn = false; am.stopBluetoothSco() }; scoStarted = false } }

    @Suppress("DEPRECATION")
    private fun clearRoute() {
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
            else { stopSco(); am.isSpeakerphoneOn = prevSpeaker }
        }
    }
}

private object AndroidAudioBackend : AudioBackend {
    private val am: AudioManager get() = AppContext.app.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun label(d: AudioDeviceInfo, output: Boolean): String? {
        val product = d.productName?.toString()?.trim().orEmpty()
        val base = when (d.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Telefon mikrofonu"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Hoparlör"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Ahize (kulaklık hoparlörü)"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Kablolu kulaklık"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Kablolu kulaklık"
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> if (output) "Bluetooth" else return null
            else -> if (Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET) "Bluetooth LE" else return null
        }
        val extra = when (d.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> ""
            else -> product
        }
        return if (extra.isNotEmpty()) "$base: $extra" else base
    }

    private fun devices(output: Boolean): List<Pair<String, AudioDeviceInfo>> {
        val flag = if (output) AudioManager.GET_DEVICES_OUTPUTS else AudioManager.GET_DEVICES_INPUTS
        val seen = HashSet<String>()
        return am.getDevices(flag).mapNotNull { d ->
            val n = label(d, output) ?: return@mapNotNull null
            // aynı adlı (ör. birden çok yerleşik mikrofon) aygıtlardan ilkini tut
            if (seen.add(n)) n to d else null
        }
    }

    /** Kayıtlı ad → aygıt (tam eşleşme, yoksa ön ek eşleşmesi). */
    private fun find(name: String, output: Boolean): AudioDeviceInfo? {
        if (name.isBlank()) return null
        val list = devices(output)
        return (list.firstOrNull { it.first == name } ?: list.firstOrNull { it.first.startsWith(name) || name.startsWith(it.first) })?.second
    }

    override fun inputNames() = devices(false).map { it.first }
    override fun outputNames() = devices(true).map { it.first }
    override fun isInputSupported() = AppContext.app.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
    override fun isOutputSupported() = true

    private fun ensureMicPermission() {
        val ctx = AppContext.app
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return
        val ok = runBlocking { ActivityBridge.requestPermission(Manifest.permission.RECORD_AUDIO) }
        if (!ok) throw SecurityException("Mikrofon izni verilmedi")
    }

    override fun openInput(name: String, bufferBytes: Int): CaptureLine {
        ensureMicPermission()
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val size = maxOf(min, bufferBytes, 3840)
        @Suppress("MissingPermission")
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size,
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); throw IllegalStateException("Mikrofon başlatılamadı") }
        find(name, false)?.let { rec.setPreferredDevice(it) }
        var aec: AcousticEchoCanceler? = null
        var ns: NoiseSuppressor? = null
        runCatching { if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(rec.audioSessionId)?.also { it.enabled = true } }
        runCatching { if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(rec.audioSessionId)?.also { it.enabled = true } }
        AndroidAudioRouter.acquire()
        try { rec.startRecording() } catch (e: Exception) { AndroidAudioRouter.release(); runCatching { rec.release() }; throw e }
        return AndroidCapture(rec, aec, ns)
    }

    override fun openOutput(name: String, bufferBytes: Int): PlaybackLine {
        val min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val size = maxOf(min, bufferBytes, 7680)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setBufferSizeInBytes(size)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        if (track.state != AudioTrack.STATE_INITIALIZED) { track.release(); throw IllegalStateException("Hoparlör başlatılamadı") }
        val dev = find(name, true)
        AndroidAudioRouter.acquire()
        AndroidAudioRouter.reroute(dev)
        if (dev != null) track.setPreferredDevice(dev)
        track.play()
        return AndroidPlayback(track)
    }
}

private class AndroidCapture(
    private val rec: AudioRecord, private val aec: AcousticEchoCanceler?, private val ns: NoiseSuppressor?,
) : CaptureLine {
    @Volatile private var closed = false
    override fun read(buf: ByteArray, off: Int, len: Int): Int {
        if (closed) return -1
        return rec.read(buf, off, len)
    }
    override fun stop() { if (!closed) runCatching { rec.stop() } }
    override fun flush() = Unit
    override fun close() {
        if (closed) return
        closed = true
        runCatching { rec.stop() }
        runCatching { aec?.release() }; runCatching { ns?.release() }
        runCatching { rec.release() }
        AndroidAudioRouter.release()
    }
}

private class AndroidPlayback(private val track: AudioTrack) : PlaybackLine {
    @Volatile private var closed = false
    @Volatile private var writtenFrames = 0L
    override val bufferSize: Int = track.bufferSizeInFrames * 2

    private fun queuedBytes(): Int {
        val head = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        val q = ((writtenFrames and 0xFFFFFFFFL) - head) and 0xFFFFFFFFL
        return (q * 2).coerceIn(0L, bufferSize.toLong()).toInt()
    }

    override fun available(): Int {
        if (closed) throw IllegalStateException("closed")
        return bufferSize - queuedBytes()
    }

    override fun write(buf: ByteArray, off: Int, len: Int): Int {
        if (closed) return 0
        val n = track.write(buf, off, len)
        if (n > 0) writtenFrames += n / 2
        return maxOf(n, 0)
    }

    override fun drain() {
        val deadline = System.currentTimeMillis() + 15_000
        while (!closed && queuedBytes() > 0 && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(10) } catch (_: InterruptedException) { return }
        }
    }

    override fun stop() { if (!closed) runCatching { track.pause() } }

    override fun flush() {
        if (closed) return
        runCatching { track.pause(); track.flush() }
        writtenFrames = 0
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { track.pause(); track.flush() }
        runCatching { track.release() }
        AndroidAudioRouter.release()
    }
}

actual fun platformAudioBackend(): AudioBackend = AndroidAudioBackend
