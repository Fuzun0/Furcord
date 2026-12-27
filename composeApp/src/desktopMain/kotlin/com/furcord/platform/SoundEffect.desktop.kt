package com.furcord.platform

import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

actual object SoundEffect {
    private const val SAMPLE_RATE = 44100
    private val fmt = AudioFormat(SAMPLE_RATE.toFloat(), 16, 1, true, false)
    private val busy = AtomicBoolean(false)

    private fun effectiveJoinVol(): Float =
        if (com.furcord.auth.AppPrefs.muteJoinLeaveSounds) 0f else com.furcord.auth.AppPrefs.joinLeaveVolume

    private fun effectiveNotifyVol(): Float =
        if (com.furcord.auth.AppPrefs.muteNotificationSounds) 0f else com.furcord.auth.AppPrefs.notificationVolume

    /** Katılma sesi: yükselen iki notalı yumuşak çan (E5 -> B5). */
    actual fun playJoin() {
        val v = effectiveJoinVol()
        if (v <= 0.01f) return
        playNotes(listOf(659.0 to 90, 988.0 to 150), gain = 0.42f * v)
    }

    /** Ayrılma sesi: alçalan iki notalı yumuşak çan (B5 -> E5). */
    actual fun playLeave() {
        val v = effectiveJoinVol()
        if (v <= 0.01f) return
        playNotes(listOf(988.0 to 90, 659.0 to 150), gain = 0.36f * v)
    }

    /** Bildirim sesi: belirgin iki notalı çan (B5 -> E6). */
    actual fun playNotify() {
        val v = effectiveNotifyVol()
        if (v <= 0.01f) return
        playNotes(listOf(988.0 to 120, 1319.0 to 220), gain = 0.48f * v)
    }

    private val clipBusy = AtomicBoolean(false)

    actual fun playClip(wav: java.io.File) {
        val v = effectiveJoinVol()
        if (v <= 0.01f) return
        if (!clipBusy.compareAndSet(false, true)) return
        Thread {
            try {
                val target = AudioFormat(22050f, 16, 1, true, false)
                val raw = AudioSystem.getAudioInputStream(wav)
                val pcm = AudioSystem.getAudioInputStream(target, raw)
                val maxBytes = (22050 * 2 * 3.2).toInt()
                val bytes = pcm.use { it.readNBytes(maxBytes) }
                if (v < 0.99f) {
                    var i = 0
                    while (i + 1 < bytes.size) {
                        val s = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort().toInt()
                        val scaled = (s * v).toInt().coerceIn(-32768, 32767)
                        bytes[i] = (scaled and 0xFF).toByte()
                        bytes[i + 1] = ((scaled shr 8) and 0xFF).toByte()
                        i += 2
                    }
                }
                val line = com.furcord.voice.DesktopAudioDevices.outputLine(com.furcord.auth.AppPrefs.speakerDevice, target)
                line.open(target, 8192)
                line.start()
                line.write(bytes, 0, bytes.size)
                line.drain()
                line.close()
            } catch (_: Exception) {
            } finally {
                clipBusy.set(false)
            }
        }.also { it.isDaemon = true }.start()
    }

    private fun render(notes: List<Pair<Double, Int>>, gain: Float): ByteArray {
        val lead = SAMPLE_RATE * 40 / 1000 // başı kırpılmasın diye sessizlik
        val total = lead + notes.sumOf { SAMPLE_RATE * it.second / 1000 }
        val bytes = ByteArray(total * 2)
        var pos = lead
        for ((hz, ms) in notes) {
            val n = SAMPLE_RATE * ms / 1000
            for (i in 0 until n) {
                val t = i.toDouble() / SAMPLE_RATE
                val attack = minOf(1.0, t / 0.005)
                val tail = minOf(1.0, (n - i).toDouble() / (SAMPLE_RATE * 0.01))
                val env = attack * exp(-t * 9.0 / (ms / 1000.0)) .coerceAtLeast(0.0) * tail
                val w = 2 * PI * hz * t
                val s = sin(w) + 0.5 * sin(2 * w) + 0.25 * sin(3 * w)
                val v = (tanh(s * env * gain * 1.2) * 0.9 * Short.MAX_VALUE).toInt()
                bytes[(pos + i) * 2] = (v and 0xFF).toByte()
                bytes[(pos + i) * 2 + 1] = (v shr 8 and 0xFF).toByte()
            }
            pos += n
        }
        return bytes
    }

    private fun playNotes(notes: List<Pair<Double, Int>>, gain: Float) {
        if (!busy.compareAndSet(false, true)) return
        Thread {
            try {
                val bytes = render(notes, gain)
                val info = DataLine.Info(SourceDataLine::class.java, fmt)
                val line = com.furcord.voice.DesktopAudioDevices.outputLine(com.furcord.auth.AppPrefs.speakerDevice, fmt)
                line.open(fmt, 8192)
                line.start()
                line.write(bytes, 0, bytes.size)
                line.drain()
                line.close()
            } catch (_: Exception) {
            } finally {
                busy.set(false)
            }
        }.also { it.isDaemon = true }.start()
    }
}
