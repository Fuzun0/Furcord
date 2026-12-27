package com.furcord.platform

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

private class Decoded(val mono: FloatArray, val rate: Int)

private const val MAX_SECONDS = 3.5

/** Mono 16-bit [targetRate] örnekler (en çok ~3.5 sn). WAV (16-bit PCM) doğrudan; mp3/ogg/m4a/flac MediaCodec ile. */
actual fun decodeAudioFileMono(file: File, targetRate: Int): ShortArray {
    val isWav = file.inputStream().use { s ->
        val h = ByteArray(12); s.read(h) == 12 && String(h, 0, 4) == "RIFF" && String(h, 8, 4) == "WAVE"
    }
    val d = if (isWav) decodeWav(file) else decodeCodec(file)
    return resample(d, targetRate)
}

private fun resample(d: Decoded, targetRate: Int): ShortArray {
    val frames = d.mono.size
    require(frames > 0) { "Ses dosyası boş" }
    val outLen = (frames.toLong() * targetRate / d.rate).toInt()
    val out = ShortArray(outLen)
    val step = d.rate.toFloat() / targetRate
    for (i in 0 until outLen) {
        val pos = i * step
        val i0 = pos.toInt().coerceAtMost(frames - 1)
        val i1 = (i0 + 1).coerceAtMost(frames - 1)
        val fr = pos - i0
        out[i] = Math.round(d.mono[i0] * (1 - fr) + d.mono[i1] * fr).coerceIn(-32768, 32767).toShort()
    }
    return out
}

private fun decodeWav(file: File): Decoded {
    val b = file.readBytes()
    val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
    var pos = 12
    var ch = 1; var rate = 0; var bits = 16; var fmtTag = 1
    var dataOff = -1; var dataLen = 0
    while (pos + 8 <= b.size) {
        val id = String(b, pos, 4)
        val len = bb.getInt(pos + 4).let { if (it < 0) b.size - pos - 8 else it }
        if (id == "fmt " && pos + 8 + 16 <= b.size) {
            fmtTag = bb.getShort(pos + 8).toInt() and 0xFFFF
            ch = bb.getShort(pos + 10).toInt().coerceAtLeast(1)
            rate = bb.getInt(pos + 12)
            bits = bb.getShort(pos + 22).toInt()
        } else if (id == "data") {
            dataOff = pos + 8; dataLen = minOf(len, b.size - dataOff); break
        }
        pos += 8 + len + (len and 1)
    }
    require(dataOff >= 0 && rate > 0) { "Desteklenmeyen ses biçimi" }
    require(bits == 16 && (fmtTag == 1 || fmtTag == 0xFFFE)) { "Yalnızca 16-bit WAV desteklenir" }
    val frames = minOf(dataLen / (ch * 2), (rate * MAX_SECONDS).toInt())
    val mono = FloatArray(frames)
    for (i in 0 until frames) {
        var sum = 0f
        for (c in 0 until ch) sum += bb.getShort(dataOff + (i * ch + c) * 2)
        mono[i] = sum / ch
    }
    return Decoded(mono, rate)
}

private fun decodeCodec(file: File): Decoded {
    val ex = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        ex.setDataSource(file.absolutePath)
        var idx = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { idx = i; fmt = f; break }
        }
        require(idx >= 0 && fmt != null) { "Ses akışı bulunamadı" }
        ex.selectTrack(idx)
        codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()

        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        var pcmEnc = AudioFormat.ENCODING_PCM_16BIT
        val out = ArrayList<FloatArray>()
        var total = 0
        val info = MediaCodec.BufferInfo()
        var inEos = false
        var outEos = false
        var guard = 0
        while (!outEos && guard++ < 20000) {
            if (!inEos) {
                val i = codec.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val buf = codec.getInputBuffer(i)!!
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true }
                    else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            when {
                o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val nf = codec.outputFormat
                    rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    if (nf.containsKey(MediaFormat.KEY_PCM_ENCODING)) pcmEnc = nf.getInteger(MediaFormat.KEY_PCM_ENCODING)
                }
                o >= 0 -> {
                    val ob = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                    ob.position(info.offset); ob.limit(info.offset + info.size)
                    val bytesPer = if (pcmEnc == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                    val frames = info.size / (bytesPer * ch)
                    val m = FloatArray(frames)
                    for (f in 0 until frames) {
                        var sum = 0f
                        for (c in 0 until ch) sum += if (bytesPer == 4) ob.getFloat() * 32768f else ob.getShort().toFloat()
                        m[f] = sum / ch
                    }
                    out.add(m); total += frames
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outEos = true
                    if (total >= (rate * MAX_SECONDS).toInt()) outEos = true
                }
            }
        }
        val limit = minOf(total, (rate * MAX_SECONDS).toInt())
        val mono = FloatArray(limit)
        var p = 0
        for (m in out) { val n = minOf(m.size, limit - p); if (n <= 0) break; System.arraycopy(m, 0, mono, p, n); p += n }
        return Decoded(mono, rate)
    } finally {
        runCatching { codec?.stop() }; runCatching { codec?.release() }; runCatching { ex.release() }
    }
}

actual fun validateJoinWav(bytes: ByteArray, maxSeconds: Double, maxSampleRate: Float): Boolean = runCatching {
    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val rate = bb.getInt(24)
    val blockAlign = bb.getShort(32).toInt().coerceAtLeast(1)
    val frames = (bytes.size - 44) / blockAlign
    frames in 1..(22050 * maxSeconds).toInt() && rate <= maxSampleRate
}.getOrDefault(false)
