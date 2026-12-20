package com.furcord.voice

import com.furcord.auth.AppPrefs
import com.furcord.auth.FirestoreClient
import com.furcord.download.DownloadManager
import com.furcord.platform.SoundEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Özel giriş sesi: 3 sn'ye kadar, mono 16-bit 22050 Hz WAV (en çok ~132 KB).
 * Firestore'da servers/_files/attachments/{id}_0 belgesine BİR kez yazılır, kimliği (id) ActiveUser
 * girdisiyle (zaten yoklanan belge) akraba olur; eşler yalnızca yeni bir kimlik gördüğünde 1 okuma yapar
 * ve diskte önbelleğe alır. Kimlik içeriğe göre adreslendiği için önbellek asla eskimez.
 */
object JoinSounds {
    const val MAX_SECONDS = 3.0
    private const val RATE = 22050
    private const val MAX_SAMPLES = (RATE * MAX_SECONDS).toInt()
    private const val MAX_WAV_BYTES = 140_000
    private const val MAX_SOURCE_BYTES = 50L * 1024 * 1024
    private const val CACHE_KEEP = 50
    private const val FAIL_TTL_MS = 10 * 60 * 1000L

    class Prepared(val wav: ByteArray, val seconds: Float, val truncated: Boolean)

    private val cacheDir: File get() = File(System.getProperty("user.home"), ".furcord/joinsounds").also { it.mkdirs() }
    private val idRegex = Regex("^js_[A-Za-z0-9_\\-]{1,8}_[0-9a-f]{12}_\\d{1,7}$")
    private val failed = ConcurrentHashMap<String, Long>()
    private val fetchLock = Mutex()

    fun cacheFile(id: String): File = File(cacheDir, "$id.wav")

    // ── Hazırlama (seç → 3 sn WAV) ───────────────────────────────────────────

    suspend fun prepareClip(src: File, onStatus: (String) -> Unit): Result<Prepared> = withContext(Dispatchers.IO) {
        runCatching {
            if (!src.isFile) error("Dosya bulunamadı")
            if (src.length() > MAX_SOURCE_BYTES) error("Dosya çok büyük (en çok 50 MB)")
            var samples = runCatching { decode(src) }.getOrNull()
            if (samples == null) {
                // WAV/AIFF/AU dışındaki biçimler (mp3, ogg, m4a, flac…) ffmpeg ister
                val err = DownloadManager.ensureFfmpeg(onStatus)
                if (err != null) error(err)
                onStatus("Ses dönüştürülüyor…")
                val tmp = File.createTempFile("joinsound", ".wav")
                try {
                    val p = ProcessBuilder(
                        DownloadManager.ffmpegExe.absolutePath, "-y", "-i", src.absolutePath,
                        "-t", "3.5", "-vn", "-ac", "1", "-ar", RATE.toString(), "-c:a", "pcm_s16le", tmp.absolutePath,
                    ).redirectErrorStream(true).start()
                    p.inputStream.use { it.readBytes() }
                    if (p.waitFor() != 0) error("Ses dosyası okunamadı")
                    samples = decode(tmp)
                } finally { tmp.delete() }
            }
            val s = samples ?: error("Ses dosyası okunamadı")
            if (s.isEmpty()) error("Ses dosyası boş")
            val truncated = s.size > MAX_SAMPLES
            val out = s.copyOf(minOf(s.size, MAX_SAMPLES))
            postProcess(out)
            Prepared(toWav(out), out.size.toFloat() / RATE, truncated)
        }
    }

    /** Kaynağı en çok ~3.5 sn okuyup mono 22050 Hz örneklere çevirir (javax.sound: WAV/AIFF/AU). */
    private fun decode(file: File): ShortArray {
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

    private fun postProcess(s: ShortArray) {
        var peak = 0
        for (v in s) peak = maxOf(peak, abs(v.toInt()))
        if (peak > 0) {
            val gain = (0.8f * 32767f / peak).coerceAtMost(8f)
            for (i in s.indices) s[i] = (s[i] * gain).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        val fade = (RATE * 0.03).toInt().coerceAtMost(s.size)
        for (i in 0 until fade) {
            val idx = s.size - fade + i
            s[idx] = (s[idx] * (1f - (i + 1f) / fade)).roundToInt().toShort()
        }
    }

    private fun toWav(s: ShortArray): ByteArray {
        val dataLen = s.size * 2
        val bb = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()).putInt(36 + dataLen).put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        bb.put("data".toByteArray()).putInt(dataLen)
        for (v in s) bb.putShort(v)
        return bb.array()
    }

    private fun sha12(b: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }.take(12)

    // ── Yükleme / kaldırma ───────────────────────────────────────────────────

    /** Klibi bir kez Firestore'a yazar, kullanıcı belgesine ve yerel ayara işler. Yeni kimliği döner. */
    suspend fun upload(uid: String, idToken: String, clip: Prepared): String = withContext(Dispatchers.IO) {
        val id = "js_${uid.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(8)}_${sha12(clip.wav)}_${clip.wav.size}"
        val old = AppPrefs.getJoinSoundId(uid)
        if (old != id) {
            FirestoreClient.uploadAttachment(id, clip.wav, idToken)
            FirestoreClient.setUserJoinSound(uid, id, idToken)
        }
        runCatching { cacheFile(id).writeBytes(clip.wav) }
        AppPrefs.setJoinSoundId(uid, id)
        if (old.isNotEmpty() && old != id) FirestoreClient.deleteAttachment(old, idToken)
        id
    }

    suspend fun remove(uid: String, idToken: String) = withContext(Dispatchers.IO) {
        val old = AppPrefs.getJoinSoundId(uid)
        FirestoreClient.setUserJoinSound(uid, "", idToken)
        AppPrefs.setJoinSoundId(uid, "")
        if (old.isNotEmpty()) {
            FirestoreClient.deleteAttachment(old, idToken)
            runCatching { cacheFile(old).delete() }
        }
    }

    // ── Eş tarafı: indir + önbellek ──────────────────────────────────────────

    /** Önbellekte yoksa 1 kez indirir ve doğrular; başarısızlıkta null (10 dk negatif önbellek). */
    suspend fun fetchCached(id: String, idToken: String): File? = withContext(Dispatchers.IO) {
        if (!idRegex.matches(id)) return@withContext null
        val f = cacheFile(id)
        if (f.isFile) return@withContext f
        val failAt = failed[id]
        if (failAt != null && System.currentTimeMillis() - failAt < FAIL_TTL_MS) return@withContext null
        fetchLock.withLock {
            if (f.isFile) return@withLock f
            val size = id.substringAfterLast('_').toLongOrNull() ?: return@withLock null
            val hash = id.substringBeforeLast('_').substringAfterLast('_')
            if (size <= 44 || size > MAX_WAV_BYTES) { failed[id] = System.currentTimeMillis(); return@withLock null }
            val bytes = runCatching { FirestoreClient.downloadAttachment(id, size, idToken) }.getOrNull()
            val ok = bytes != null && bytes.size.toLong() == size && sha12(bytes) == hash && validWav(bytes)
            if (!ok) { failed[id] = System.currentTimeMillis(); return@withLock null }
            val tmp = File(f.parentFile, "$id.part")
            runCatching {
                tmp.writeBytes(bytes!!)
                if (!tmp.renameTo(f)) { f.writeBytes(bytes); tmp.delete() }
                trimCache()
            }
            f.takeIf { it.isFile }
        }
    }

    private fun validWav(b: ByteArray): Boolean {
        if (b.size < 44 || b.size > MAX_WAV_BYTES) return false
        if (String(b, 0, 4) != "RIFF" || String(b, 8, 4) != "WAVE") return false
        return runCatching {
            AudioSystem.getAudioInputStream(java.io.ByteArrayInputStream(b)).use {
                it.frameLength in 1..(RATE * 3.2).toLong() && it.format.sampleRate <= 48000f
            }
        }.getOrDefault(false)
    }

    private fun trimCache() {
        val files = cacheDir.listFiles { x -> x.extension == "wav" } ?: return
        if (files.size <= CACHE_KEEP) return
        files.sortedBy { it.lastModified() }.take(files.size - CACHE_KEEP).forEach { it.delete() }
    }

    fun play(file: File) = SoundEffect.playClip(file)
}
