package com.furcord.auth

import com.furcord.ui.PollBackoff
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * `users/{uid}/notifications` için TEK yoklama. Bildirim çanı (arkadaşlık/sunucu daveti/katılma isteği)
 * ve DM gelen kutusu aynı çağrıyı paylaşır. Çağrılar zaman damgası imleciyle yalnızca yeni belgeleri
 * okur; 10 dakikada bir tam yenileme güvenlik ağı olarak çalışır.
 */
object NotificationPoller {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var token = ""

    private val _friendRequests = MutableStateFlow<List<FriendRequest>>(emptyList())
    private val _serverInvites  = MutableStateFlow<List<ServerInviteNotif>>(emptyList())
    private val _joinRequests   = MutableStateFlow<List<JoinRequestNotif>>(emptyList())
    val friendRequests: StateFlow<List<FriendRequest>>     = _friendRequests
    val serverInvites:  StateFlow<List<ServerInviteNotif>> = _serverInvites
    val joinRequests:   StateFlow<List<JoinRequestNotif>>  = _joinRequests
    private val _mentions = MutableStateFlow<List<MentionNotif>>(emptyList())
    val mentions: StateFlow<List<MentionNotif>> = _mentions
    private val _streamRequests = MutableStateFlow<List<StreamRequestNotif>>(emptyList())
    val streamRequests: StateFlow<List<StreamRequestNotif>> = _streamRequests
    private val announcedStream: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val droppedStream: MutableMap<String, Long> = java.util.concurrent.ConcurrentHashMap()
    private const val STREAM_REQ_TTL_MS = 10 * 60_000L

    /** Yeni "yayın yap" isteği geldiğinde çağrılır (toast + ses). */
    @Volatile var streamRequestHandler: ((StreamRequestNotif) -> Unit)? = null

    /** Yeni @bahsetme bildirimlerini işleyen kanca (Windows bildirimi). */
    @Volatile var mentionHandler: ((List<MentionNotif>) -> Unit)? = null

    /** DM bildirimlerini işleyen kanca (DmRepository). */
    @Volatile var dmHandler: (suspend (List<FirestoreClient.DmNotif>) -> Unit)? = null

    fun updateToken(t: String) { token = t }

    fun start(uid: String, idToken: String) {
        token = idToken
        job?.cancel()
        _friendRequests.value = emptyList(); _serverInvites.value = emptyList(); _joinRequests.value = emptyList(); _mentions.value = emptyList()
        _streamRequests.value = emptyList(); announcedStream.clear(); droppedStream.clear()
        val startedAt = System.currentTimeMillis()
        job = scope.launch {
            var cursor = 0L
            var lastFull = 0L
            // Odakta 5 sn → sonuç öncekinden FARKLI değilse 60 sn'ye kadar; odak dışında en az 45 sn (tamamen durmaz)
            val backoff = PollBackoff(baseMs = 5_000, maxMs = 60_000, unfocusedMs = 45_000)
            var prevDmIds = emptySet<String>()
            var firstLoad = true
            while (isActive) {
                val now = System.currentTimeMillis()
                val full = cursor <= 0L || now - lastFull > 10 * 60_000L
                val batch = runCatching {
                    FirestoreClient.fetchNotifications(uid, if (full) 0L else cursor - 120_000L, token)
                }.getOrNull()
                var changed = false
                if (batch != null) {
                    // Yeni bahsetmeler (daha önce bilinmeyen belgeler); ilk tam yüklemede eski olanlar bildirim yapmaz
                    val knownMentions = _mentions.value.map { it.docId }.toSet() + droppedMentions
                    val fresh = batch.mentions.filter { it.docId !in droppedMentions }
                    val newMentions = fresh.filter { it.docId !in knownMentions }
                    val mergedMentions = (if (full) fresh else fresh + _mentions.value)
                        .distinctBy { it.docId }.sortedByDescending { it.timestamp }.take(50)
                    if (mergedMentions != _mentions.value) { changed = true; _mentions.value = mergedMentions }
                    if (newMentions.isNotEmpty() && !firstLoad) runCatching { mentionHandler?.invoke(newMentions) }
                    firstLoad = false
                    if (full) {
                        changed = changed || batch.friendRequests != _friendRequests.value ||
                            batch.serverInvites != _serverInvites.value || batch.joinRequests != _joinRequests.value
                        _friendRequests.value = batch.friendRequests
                        _serverInvites.value  = batch.serverInvites
                        _joinRequests.value   = batch.joinRequests
                        lastFull = now
                    } else {
                        // Önce sırala, sonra karşılaştır: sıra farkı "yeni veri" sayılmasın
                        val fr = (batch.friendRequests + _friendRequests.value).distinctBy { it.fromUid }.sortedByDescending { it.timestamp }
                        val si = (batch.serverInvites + _serverInvites.value).distinctBy { it.serverId }.sortedByDescending { it.timestamp }
                        val jr = (batch.joinRequests + _joinRequests.value).distinctBy { "${it.serverId}_${it.fromUid}" }.sortedByDescending { it.timestamp }
                        changed = changed || fr != _friendRequests.value || si != _serverInvites.value || jr != _joinRequests.value
                        _friendRequests.value = fr
                        _serverInvites.value  = si
                        _joinRequests.value   = jr
                    }
                    // Yayın istekleri: eskiyenler ve yoksayılanlar elenir; yalnızca yeni gelenler toast+ses yapar
                    run {
                        val cutoff = now - STREAM_REQ_TTL_MS
                        val live = batch.streamRequests.filter { it.timestamp > cutoff && droppedStream[it.fromUid] != it.timestamp }
                        val merged = (live + _streamRequests.value).distinctBy { it.fromUid }
                            .filter { it.timestamp > cutoff }.sortedByDescending { it.timestamp }
                        if (merged != _streamRequests.value) { changed = true; _streamRequests.value = merged }
                        for (r in live) {
                            if (r.timestamp > startedAt - 30_000L && announcedStream.add("${r.fromUid}_${r.timestamp}")) {
                                runCatching { streamRequestHandler?.invoke(r) }
                            }
                        }
                    }
                    cursor = maxOf(cursor, batch.maxTimestamp, 1L)
                    // Zaman damgası imleci örtüşmesi aynı DM'leri tekrar getirir: kimlikler öncekinden farklıysa yeni say
                    val dmIds = batch.dms.map { it.docId }.toSet()
                    if (dmIds != prevDmIds) changed = true
                    prevDmIds = dmIds
                    if (batch.dms.isNotEmpty()) {
                        runCatching { dmHandler?.invoke(batch.dms) }
                    }
                }
                delay(backoff.next(changed))
            }
        }
    }

    fun stop() { job?.cancel(); job = null }

    // Çan eylemleri sonrası yerel kaldırma (yoklama bir sonraki turda zaten tutarlı kalır)
    private val droppedMentions: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    fun dropMention(docId: String) { droppedMentions += docId; _mentions.value = _mentions.value.filter { it.docId != docId } }
    fun dropMentionsOf(serverId: String): List<MentionNotif> {
        val gone = _mentions.value.filter { it.serverId == serverId }
        droppedMentions += gone.map { it.docId }
        if (gone.isNotEmpty()) _mentions.value = _mentions.value.filter { it.serverId != serverId }
        return gone
    }
    fun dropStreamRequest(fromUid: String) {
        _streamRequests.value.firstOrNull { it.fromUid == fromUid }?.let { droppedStream[fromUid] = it.timestamp }
        _streamRequests.value = _streamRequests.value.filter { it.fromUid != fromUid }
    }
    fun dropFriendRequest(fromUid: String) { _friendRequests.value = _friendRequests.value.filter { it.fromUid != fromUid } }
    fun dropServerInvite(serverId: String) { _serverInvites.value = _serverInvites.value.filter { it.serverId != serverId } }
    fun dropJoinRequest(r: JoinRequestNotif) { _joinRequests.value = _joinRequests.value.filter { it != r } }
}
