package com.furcord.auth

import com.furcord.ui.Notifier
import com.furcord.ui.PollBackoff
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * Sunucular için okunmamış mesaj takibi (Firestore kotası dostu).
 *
 * - Gönderici her mesajdan sonra `servers/{id}` belgesine son mesaj özetini yazar (lastMsg*).
 * - Bu depo, rayda görünen sunucuların özetlerini TEK `batchGet` ile (en çok 10 okuma) uzun aralıklı
 *   yoklar (taban 60 sn, en çok 10 dk, odak dışında 10 dk). Açık/gizli sunucu ekranı zaten mesaj
 *   yoklar; onun bulduğu yeni mesajlar [onLocalIncoming] ile EK OKUMA OLMADAN özete işlenir.
 * - Okunmamış SAYISI bilinmez (özet tek mesajdır): sunucu başına en çok 1 sayılır.
 * - @bahsetmeler [NotificationPoller.mentions] üzerinden gelir (ek okuma yok).
 */
object ServerUnreadRepository {
    private val repoScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var job: Job? = null

    @Volatile private var myUid = ""
    @Volatile private var token = ""

    private val _summaries = MutableStateFlow<Map<String, ServerSummary>>(emptyMap())
    /** serverId -> okundu zaman damgası (bellekte; diskten yalnızca yoklama döngüsünde yüklenir). */
    private val _readAt = MutableStateFlow<Map<String, Long>>(emptyMap())

    val unreadServers: StateFlow<List<ServerSummary>> =
        combine(_summaries, _readAt) { sums, read ->
            sums.values.filter {
                it.lastUid.isNotEmpty() && it.lastUid != myUid && it.lastAt > 0L &&
                    it.lastAt > (read[it.serverId] ?: Long.MAX_VALUE)
            }.sortedByDescending { it.lastAt }
        }.stateIn(repoScope, SharingStarted.Eagerly, emptyList())

    fun updateToken(t: String) { token = t }

    fun start(uid: String, idToken: String) {
        myUid = uid; token = idToken
        _summaries.value = emptyMap(); _readAt.value = emptyMap()
        NotificationPoller.mentionHandler = { list -> notifyMentions(list) }
        job?.cancel()
        job = repoScope.launch {
            val backoff = PollBackoff(baseMs = 60_000, maxMs = 10 * 60_000, unfocusedMs = 10 * 60_000)
            // Girişten kısa süre sonra ilk tur (DM/çan yoklamasıyla çakışmasın)
            delay(3_000)
            while (isActive) {
                val ids = RecentServers.load().map { it.first }
                var changed = false
                if (ids.isNotEmpty()) {
                    val fetched = runCatching { FirestoreClient.listServerSummaries(ids, token) }.getOrNull()
                    if (fetched != null) {
                        val old = _summaries.value
                        // Yerel (ekran yoklamasından) daha yeni özet varsa onu koru
                        val merged = fetched.associateBy { it.serverId }.mapValues { (k, v) ->
                            val local = old[k]
                            if (local != null && local.lastAt > v.lastAt) local else v
                        }
                        // Okundu zamanı hiç yoksa (yeni kurulum) mevcut son mesajı okunmuş say
                        val read = _readAt.value.toMutableMap()
                        for ((sid, s) in merged) if (sid !in read) {
                            val stored = AppPrefs.get("srvRead_$sid").toLongOrNull()
                            if (stored != null) read[sid] = stored
                            else { read[sid] = maxOf(s.lastAt, 1L); AppPrefs.set("srvRead_$sid", read[sid].toString()) }
                        }
                        _readAt.value = read
                        changed = merged != old
                        _summaries.value = merged
                    }
                }
                delay(backoff.next(changed))
            }
        }
    }

    fun stop() {
        job?.cancel(); job = null
        NotificationPoller.mentionHandler = null
        _summaries.value = emptyMap(); _readAt.value = emptyMap()
    }

    /** Sunucu ekranı zaten çektiği yeni mesajları özete işler (ek Firestore okuması yok). */
    fun onLocalIncoming(serverId: String, serverName: String, msgs: List<ChatMessage>) {
        val m = msgs.maxByOrNull { it.timestamp } ?: return
        val cur = _summaries.value[serverId]
        if (cur != null && cur.lastAt >= m.timestamp) return
        val text = m.text.trim().take(80).ifEmpty { "📎 Görsel" }
        val name = cur?.serverName?.ifEmpty { null } ?: serverName
        _summaries.value = _summaries.value + (serverId to ServerSummary(serverId, name, m.timestamp, m.uid, m.username, text))
        if (serverId !in _readAt.value) {
            // Bilinen bir okundu zamanı yok: bu mesajdan hemen önce
            _readAt.value = _readAt.value + (serverId to (AppPrefs.get("srvRead_$serverId").toLongOrNull() ?: (m.timestamp - 1)))
        }
    }

    /** Sunucuyu okundu say ve o sunucuya ait @bahsetme bildirimlerini temizle. */
    fun markRead(serverId: String) {
        val sum = _summaries.value[serverId]
        val prev = _readAt.value[serverId] ?: 0L
        val target = maxOf(System.currentTimeMillis(), sum?.lastAt ?: 0L)
        val needsWrite = sum != null && sum.lastAt > prev
        if (needsWrite) {
            _readAt.value = _readAt.value + (serverId to target)
            repoScope.launch { AppPrefs.set("srvRead_$serverId", target.toString()) }
        }
        val gone = NotificationPoller.dropMentionsOf(serverId)
        if (gone.isNotEmpty()) deleteMentionDocs(gone)
    }

    fun markAllRead() {
        val now = System.currentTimeMillis()
        val list = unreadServers.value
        if (list.isNotEmpty()) {
            _readAt.value = _readAt.value + list.associate { it.serverId to maxOf(now, it.lastAt) }
            repoScope.launch { list.forEach { AppPrefs.set("srvRead_${it.serverId}", maxOf(now, it.lastAt).toString()) } }
        }
        val gone = NotificationPoller.mentions.value
        gone.forEach { NotificationPoller.dropMention(it.docId) }
        if (gone.isNotEmpty()) deleteMentionDocs(gone)
    }

    /** Tek bir bahsetmeyi kapat (belgeyi de sil). */
    fun dismissMention(n: MentionNotif) {
        NotificationPoller.dropMention(n.docId)
        deleteMentionDocs(listOf(n))
    }

    private fun deleteMentionDocs(list: List<MentionNotif>) {
        val uid = myUid; val t = token
        if (uid.isEmpty()) return
        repoScope.launch { list.forEach { runCatching { FirestoreClient.deleteNotification(uid, it.docId, t) } } }
    }

    private fun notifyMentions(list: List<MentionNotif>) {
        for (n in list) {
            // Bu sunucu şu an açık ve odaktaysa bildirim gösterme; doğrudan temizlenir
            if (Notifier.windowFocused && Notifier.visibleServerId == n.serverId) {
                NotificationPoller.dropMention(n.docId); deleteMentionDocs(listOf(n))
            } else {
                Notifier.notifyMention(n.serverName, n.fromName, n.text)
            }
        }
    }

    /** `@Ad` biçiminde (sözcük sınırıyla) anılan adlardan biri metinde geçiyor mu. */
    fun mentions(text: String, names: List<String>): Boolean = names.any { name ->
        name.isNotBlank() && Regex(
            "(?<![\\p{L}\\p{N}_])@" + Regex.escape(name) + "(?![\\p{L}\\p{N}_])",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(text)
    }
}
