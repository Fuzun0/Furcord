package com.furcord.auth

import java.io.File

/**
 * Basit anahtar-değer kalıcı ayar deposu.
 * Dosya: ~/.furcord_prefs  (her satır key=value)
 */
object AppPrefs {

    private val file: File
        get() = File(com.furcord.platform.appDataDir(), ".furcord_prefs")

    private val lock = Any()

    /** Kişiye özel ses seviyesi (0..2, 1 = normal). Anahtar: peerVol_<uid>. */
    fun getPeerVolume(uid: String): Float =
        (get("peerVol_$uid").toFloatOrNull() ?: 1f).coerceIn(0f, 2f)

    fun setPeerVolume(uid: String, v: Float) {
        val key = "peerVol_$uid"
        val vol = v.coerceIn(0f, 2f)
        synchronized(lock) {
            val map = readAll()
            if (kotlin.math.abs(vol - 1f) < 0.02f) map.remove(key) else map[key] = vol.toString()
            writeAll(map)
        }
    }

    /** Kullanıcının kendi özel giriş sesi kimliği (boş = yok). Anahtar: joinSoundId_<uid>. */
    fun getJoinSoundId(uid: String): String = get("joinSoundId_$uid")

    fun setJoinSoundId(uid: String, id: String) {
        val key = "joinSoundId_$uid"
        synchronized(lock) {
            val map = readAll()
            if (id.isEmpty()) map.remove(key) else map[key] = id
            writeAll(map)
        }
    }

    /** Belirli bir kişinin özel giriş sesini kapat. Anahtar: muteJoin_<uid>. */
    fun isJoinSoundMuted(uid: String): Boolean = get("muteJoin_$uid") == "1"

    fun setJoinSoundMuted(uid: String, muted: Boolean) {
        val key = "muteJoin_$uid"
        synchronized(lock) {
            val map = readAll()
            if (muted) map[key] = "1" else map.remove(key)
            writeAll(map)
        }
    }

    private fun readAll(): MutableMap<String, String> {
        val map = mutableMapOf<String, String>()
        runCatching {
            file.readLines().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) map[line.substring(0, idx)] = line.substring(idx + 1)
            }
        }
        return map
    }

    private fun writeAll(map: Map<String, String>) {
        runCatching {
            file.writeText(map.entries.joinToString("\n") { "${it.key}=${it.value}" })
        }
    }

    fun get(key: String, default: String = ""): String = synchronized(lock) { readAll()[key] } ?: default

    fun set(key: String, value: String) {
        synchronized(lock) {
            val map = readAll()
            map[key] = value
            writeAll(map)
        }
    }

    // ── Typed helpers ─────────────────────────────────────────────────────────
    fun getFloat(key: String, default: Float = 1f): Float =
        get(key).toFloatOrNull() ?: default

    fun setFloat(key: String, value: Float) = set(key, value.toString())

    // ── Well-known keys ───────────────────────────────────────────────────────
    var micGain: Float
        get()      = getFloat("micGain", 1f).coerceIn(0f, 4f)
        set(value) { setFloat("micGain", value.coerceIn(0f, 4f)) }

    /** Oynanan oyunun başkalarına gösterilmesi (gizlilik). */
    var showGameActivity: Boolean
        get()      = get("showGameActivity", "true") != "false"
        set(value) = set("showGameActivity", value.toString())

    /** Başkalarının özel giriş seslerini kapat. */
    var muteCustomJoinSounds: Boolean
        get()      = get("muteCustomJoinSounds", "false") == "true"
        set(value) = set("muteCustomJoinSounds", value.toString())

    /** Sohbetteki bağlantı önizlemelerini göster (kapalıysa hiçbir siteye istek atılmaz). */
    var linkPreviewsEnabled: Boolean
        get()      = get("linkPreviewsEnabled", "true") != "false"
        set(value) = set("linkPreviewsEnabled", value.toString())

    /** Seçili giriş/çıkış ses aygıtı adı (boş = sistem varsayılanı). */
    var micDevice: String
        get()      = get("micDevice", "")
        set(value) = set("micDevice", value)
    var sidebarWidthDp: Float
        get()      = getFloat("sidebarWidthDp", 240f).coerceIn(220f, 420f)
        set(value) = setFloat("sidebarWidthDp", value.coerceIn(220f, 420f))

    var speakerDevice: String
        get()      = get("speakerDevice", "")
        set(value) = set("speakerDevice", value)

    /** Kanal giriş/çıkış ses seviyesi (0.0..1.0; varsayılan 0.45 — eskisine göre çok daha yumuşak). */
    var joinLeaveVolume: Float
        get()      = getFloat("joinLeaveVolume", 0.45f).coerceIn(0f, 1f)
        set(value) { setFloat("joinLeaveVolume", value.coerceIn(0f, 1f)) }

    /** Kanal giriş ve çıkış seslerini tamamen kapat. */
    var muteJoinLeaveSounds: Boolean
        get()      = get("muteJoinLeaveSounds", "false") == "true"
        set(value) = set("muteJoinLeaveSounds", value.toString())

    /** Bildirim ses seviyesi (0.0..1.0; varsayılan 0.55). */
    var notificationVolume: Float
        get()      = getFloat("notificationVolume", 0.55f).coerceIn(0f, 1f)
        set(value) { setFloat("notificationVolume", value.coerceIn(0f, 1f)) }

    /** Bildirim seslerini tamamen kapat. */
    var muteNotificationSounds: Boolean
        get()      = get("muteNotificationSounds", "false") == "true"
        set(value) = set("muteNotificationSounds", value.toString())
}
