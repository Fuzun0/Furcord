package com.furcord.platform

import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

actual fun decodeAudioFileMono(file: File, targetRate: Int): ShortArray {
    val RATE = targetRate
    val raw = AudioSystem.getAudioInputStream(file)
    raw.use {
        val sf = raw.format
        val ch = sf.channels.coerceAtLeast(1)
        val srcRate = sf.sampleRate.takeIf { it > 0 } ?: RATE.toFloat()
        val pcmFmt = AudioFormat(srcRate, 16, ch, true, false)
        val pcm = AudioSystem.getAudioInputStream(pcmFmt, raw)
        val maxFrames = (srcRate * 3.5).toInt()
        val bytes = pcm.readNBytes(maxFrames * ch * 2)
        val frames = bytes.size / (ch * 2)
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val mono = FloatArray(frames)
        for (i in 0 until frames) {
            var sum = 0f
            for (c in 0 until ch) sum += bb.getShort((i * ch + c) * 2)
            mono[i] = sum / ch
        }
        val outLen = (frames.toLong() * RATE / srcRate).toInt()
        val out = ShortArray(outLen)
        val step = srcRate / RATE
        for (i in 0 until outLen) {
            val pos = i * step
            val i0 = pos.toInt().coerceAtMost(frames - 1)
            val i1 = (i0 + 1).coerceAtMost(frames - 1)
            val fr = pos - i0
            out[i] = (mono[i0] * (1 - fr) + mono[i1] * fr).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }
}

actual fun validateJoinWav(bytes: ByteArray, maxSeconds: Double, maxSampleRate: Float): Boolean = runCatching {
    AudioSystem.getAudioInputStream(java.io.ByteArrayInputStream(bytes)).use {
        it.frameLength in 1..(22050 * maxSeconds).toLong() && it.format.sampleRate <= maxSampleRate
    }
}.getOrDefault(false)
