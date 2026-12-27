package com.furcord.platform

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.furcord.voice.VoiceEngine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

actual object SoundEffect {
    private const val SAMPLE_RATE = 44100
    private val busy = AtomicBoolean(false)
    private val clipBusy = AtomicBoolean(false)

    private fun effectiveJoinVol(): Float =
        if (com.furcord.auth.AppPrefs.muteJoinLeaveSounds) 0f else com.furcord.auth.AppPrefs.joinLeaveVolume

    private fun effectiveNotifyVol(): Float =
        if (com.furcord.auth.AppPrefs.muteNotificationSounds) 0f else com.furcord.auth.AppPrefs.notificationVolume

    actual fun playJoin() {
        val v = effectiveJoinVol()
        if (v <= 0.01f) return
        playNotes(listOf(659.0 to 90, 988.0 to 150), gain = 0.42f * v)
    }

    actual fun playLeave() {
        val v = effectiveJoinVol()
        if (v <= 0.01f) return
        playNotes(listOf(988.0 to 90, 659.0 to 150), gain = 0.36f * v)
    }

    actual fun playNotify() {
        val v = effectiveNotifyVol()
        if (v <= 0.01f) return
        playNotes(listOf(988.0 to 120, 1319.0 to 220), gain = 0.48f * v)
    }

    actual fun playClip(wav: java.io.File) {
        val v = effectiveJoinVol()
        if (v <= 0.01f) return
        if (!clipBusy.compareAndSet(false, true)) return
        Thread {
            try {
                val rate = 22050
                val pcm = decodeAudioFileMono(wav, rate)
                val trimmed = pcm.copyOf(minOf(pcm.size, (rate * 3.2).toInt()))
                if (v < 0.99f) {
                    for (i in trimmed.indices) {
                        trimmed[i] = (trimmed[i] * v).toInt().coerceIn(-32768, 32767).toShort()
                    }
                }
                playPcm(trimmed, rate)
            } catch (_: Throwable) {
            } finally { clipBusy.set(false) }
        }.also { it.isDaemon = true }.start()
    }

    private fun render(notes: List<Pair<Double, Int>>, gain: Float): ShortArray {
        val lead = SAMPLE_RATE * 40 / 1000
        val total = lead + notes.sumOf { SAMPLE_RATE * it.second / 1000 }
        val out = ShortArray(total)
        var pos = lead
        for ((hz, ms) in notes) {
            val n = SAMPLE_RATE * ms / 1000
            for (i in 0 until n) {
                val t = i.toDouble() / SAMPLE_RATE
                val attack = minOf(1.0, t / 0.005)
                val tail = minOf(1.0, (n - i).toDouble() / (SAMPLE_RATE * 0.01))
                val env = attack * exp(-t * 9.0 / (ms / 1000.0)).coerceAtLeast(0.0) * tail
                val w = 2 * PI * hz * t
                val s = sin(w) + 0.5 * sin(2 * w) + 0.25 * sin(3 * w)
                out[pos + i] = (tanh(s * env * gain * 1.2) * 0.9 * Short.MAX_VALUE).toInt().toShort()
            }
            pos += n
        }
        return out
    }

    private fun playNotes(notes: List<Pair<Double, Int>>, gain: Float) {
        if (!busy.compareAndSet(false, true)) return
        Thread {
            try { playPcm(render(notes, gain), SAMPLE_RATE) } catch (_: Throwable) {} finally { busy.set(false) }
        }.also { it.isDaemon = true }.start()
    }

    /** Ses kanalındayken konuşma akışıyla (seçili çıkışa), değilse bildirim akışıyla çalar. */
    private fun playPcm(pcm: ShortArray, rate: Int) {
        if (pcm.isEmpty()) return
        val usage = if (VoiceEngine.isActive) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_NOTIFICATION_EVENT
        val bytes = pcm.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            val deadline = System.currentTimeMillis() + pcm.size * 1000L / rate + 500
            while (track.playbackHeadPosition < pcm.size && System.currentTimeMillis() < deadline) Thread.sleep(15)
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }
}
