package com.furcord.voice

import com.furcord.auth.VoicePeer
import com.furcord.auth.AppPrefs
import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import io.github.jaredmdobson.concentus.OpusSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Gerçek zamanlı çok kullanıcılı ses motoru.
 *
 *  • Codec : Opus (48 kHz, mono, VBR ~48 kbps, in-band FEC + paket kaybı gizleme).
 *            Eski sürümdeki ham 16 kHz PCM'e göre hem çok daha net hem ~5 kat daha az bant genişliği.
 *  • Ağ    : UDP (STUN + hole punching); simetrik NAT'ta TCP relay.
 *  • Alım  : sıra numarasıyla yeniden sıralama, kayıp kareyi FEC/PLC ile kurtarma,
 *            kısa jitter tamponu; hoparlör saatine kilitli mixer (20 ms'lik Thread.sleep kayması yok).
 * ⚠ Eko önleme yok — kulaklık zorunludur.
 */
object VoiceEngine {

    private const val SAMPLE_RATE         = 48_000
    private const val SAMPLES_FRAME       = 960                 // 20 ms @ 48 kHz
    private const val FRAME_BYTES         = SAMPLES_FRAME * 2
    private const val HEADER_BYTES        = 8                   // [seq:4][uidHash:4]
    private const val MAX_OPUS_BYTES      = 400
    private const val BUFFER_FRAMES       = 12                  // en fazla 240 ms jitter tamponu
    private const val PRIME_FRAMES        = 2                   // tampon boşaldıktan sonra 40 ms birikince çal
    private const val MAX_PLC_FRAMES      = 5                   // mixer: veri yoksa en fazla ~100 ms tekrar
    private const val SPEAKER_QUEUE_FRAMES = 3                  // hoparlör hattında tutulacak ~60 ms
    private const val OPUS_BITRATE        = 48_000
    private const val VAD_MIN_RMS         = 300.0               // bunun altı asla konuşma sayılmaz
    private const val VAD_ONSET_FRAMES    = 3                   // 60 ms sürekli yüksek enerji → konuşma (klavye tıkı elenir)
    private const val VAD_HANGOVER_FRAMES = 15                  // konuşma bitince 300 ms daha gönder
    private const val RELAY_SEQ           = Int.MIN_VALUE       // relay (TCP, sıralı) paketlerinde seq yok

    private const val SCREEN_CHUNK_SIZE   = 1_400  // MTU altı (1500B) — IP fragmantasyonu önlenir
    private const val SCREEN_MAGIC        = 0x53435200.toInt() // "SCR\0" — ScreenEngine ile eşleşmeli
    private const val WATCH_MAGIC         = 0x57415443         // "WATC" — izleyici → yayıncı isteği
    private const val QUAL_MAGIC          = 0x5155414C         // "QUAL" — izleyici → yayıncı: istenen çözünürlük (8 bayt; eski sürümler yok sayar)
    private const val SAUD_MAGIC          = 0x53415544         // "SAUD" — yayın sesi (Opus stereo): [magic:4][seq:4][opus]
    private const val PING_MAGIC          = 0x50494E47         // "PING" — LAN/NAT delik açma + uç nokta öğrenme: [magic:4][uidHash:4]
    private const val LEARNED_TTL_MS      = 12_000L
    private const val MAX_UDP_PAYLOAD     = 65_507 // RFC 768 maks. UDP yükü

    private val STUN_SERVERS = listOf(
        "stun.l.google.com"   to 19302,
        "stun1.l.google.com"  to 19302,
        "stun.cloudflare.com" to 3478,
    )

    /**
     * Relay sunucusu adresi. null ise relay devre dışı.
     * relay-server/RelayServer.kt dosyasını bir VPS'e deploy edin.
     */
    var relayServer: Pair<String, Int>? = null

    /** Ekran paylaşımı paketi geldiğinde ScreenEngine tarafından atanır. Bloklayan iş yapma. */
    var onScreenFrame: ((ByteArray, Int) -> Unit)? = null

    /** Bir izleyici "izliyorum" isteği gönderdiğinde (yayıncı tarafında) çağrılır. Parametre: izleyici uidHash. */
    var onWatchRequest: ((Int) -> Unit)? = null
    var onQualityRequest: ((Int, Int) -> Unit)? = null   // (izleyici uidHash, istenen yükseklik; 0 = otomatik)
    var onStreamAudio: ((ByteArray, Int, Int) -> Unit)? = null   // (opus yükü, seq, gönderen uidHash)

    @Volatile var isMuted      = false
    @Volatile var isDeafened   = false
    @Volatile var isActive     = false; private set
    @Volatile var isRelayMode  = false; private set
    /** Mikrofon giriş kazanç: 0.0 = sessiz, 1.0 = normal, 2.0 = 2x. Disk'e kaydedilir. */
    @Volatile var micGain: Float = AppPrefs.micGain

    /**
     * Ses kanalındayken mikrofon hattı motor tarafından tutulur; ikinci kez açılamaz.
     * Mikrofon testi bu kancayla ham 16-bit PCM karelerini (little-endian, 48 kHz mono) dinler.
     * Capture thread'inde çağrılır — hızlı tut.
     */
    @Volatile var micTap: ((ByteArray, Int) -> Unit)? = null

    var localPublicIp: String = ""; private set
    var localPort: Int = 0;         private set
    var localLanIp: String = "";    private set
    var localLanPort: Int = 0;      private set
    @Volatile private var selfUidHashCurrent: Int = 0

    private var socket:        DatagramSocket? = null
    @Volatile private var micLine:       CaptureLine? = null
    @Volatile private var speakerLine:   PlaybackLine? = null
    private var engineScope:   CoroutineScope? = null
    private var relayClient:   RelayClient?    = null
    private var shutdownLatch: CountDownLatch? = null
    private var channelIdHash: Int = 0
    private var encoder:       OpusEncoder?    = null

    private val peers        = ConcurrentHashMap<String, VoicePeer>()
    private val peerAddrs    = ConcurrentHashMap<String, InetSocketAddress>()   // uid → WAN adres
    private val peerLanAddrs = ConcurrentHashMap<String, InetSocketAddress>()   // uid → LAN adres (aynı Wi-Fi için)
    private val learnedAddrs = ConcurrentHashMap<Int, InetSocketAddress>()      // uidHash → gelen paketten doğrulanan canlı adres
    private val learnedAt    = ConcurrentHashMap<Int, Long>()
    private val peerBuffers  = ConcurrentHashMap<Int, PeerBuffer>()
    private val decoders     = ConcurrentHashMap<Int, OpusDecoder>()            // yalnızca receive thread kullanır
    private val lastSeqs     = ConcurrentHashMap<Int, Int>()
    private val peerVolumes  = ConcurrentHashMap<Int, Float>()      // uidHash → 0.0-2.0 (1.0 = normal)
    private val prevPeerVols = ConcurrentHashMap<Int, Float>()      // smooth ramp: previous-frame volume
    private val seqCounter        = AtomicInteger(0)
    private val speakingTimestamps = ConcurrentHashMap<Int, Long>()       // uidHash → son ms
    private val lastGoodFrames    = ConcurrentHashMap<Int, IntArray>()    // PLC: son iyi frame
    private val plcCountMap       = ConcurrentHashMap<Int, Int>()         // PLC: tekrar sayısı

    // ── Per-peer jitter buffer ────────────────────────────────────────────────

    private class PeerBuffer(capacity: Int = SAMPLES_FRAME * BUFFER_FRAMES) {
        private val ring = ShortArray(capacity)
        private var wPos  = 0
        private var count = 0
        private var primed = false

        @Synchronized
        fun writeShorts(src: ShortArray, off: Int, n: Int) {
            for (i in 0 until n) {
                if (count < ring.size) { ring[wPos] = src[off + i]; wPos = (wPos + 1) % ring.size; count++ }
            }
        }

        @Synchronized
        fun read(dst: IntArray, dstOffset: Int, length: Int) {
            val rPos  = (wPos - count + ring.size * 2) % ring.size
            var p     = rPos
            val avail = minOf(count, length)
            for (i in 0 until avail) { dst[dstOffset + i] += ring[p].toInt(); p = (p + 1) % ring.size }
            count -= avail
            if (count < SAMPLES_FRAME) primed = false   // boşaldı → tekrar tampon biriktir
        }

        /** Tampon boşaldıktan sonra PRIME_FRAMES kare birikmeden çalmaya başlama (kesik kesik ses önleme). */
        @Synchronized
        fun hasData(): Boolean {
            if (!primed) {
                if (count >= SAMPLES_FRAME * PRIME_FRAMES) primed = true else return false
            }
            return count >= SAMPLES_FRAME
        }
    }

    // ── Start / Stop ──────────────────────────────────────────────────────────

    /** Platform bildirimlerinde (Android ön plan servisi) gösterilecek kanal adı. */
    @Volatile var channelLabel: String = ""
    /** Dışarıdan (ör. Android bildirimindeki "Bağlantıyı kes") tam çıkış isteği; UI bağlar. */
    @Volatile var externalDisconnect: (() -> Unit)? = null
    /** Son [start] başarısızlığının nedeni (kullanıcıya gösterilebilir). */
    @Volatile var lastError: String = ""

    suspend fun start(selfUidHash: Int, channelId: String = ""): Boolean = withContext(Dispatchers.IO) {
        // Kanal değiştirirken önceki oturum tamamen kapatılır.
        if (isActive) stop()
        lastError = ""
        com.furcord.platform.VoicePlatform.prepare()?.let { lastError = it; return@withContext false }
        channelIdHash = if (channelId.isNotBlank()) channelId.hashCode() else selfUidHash
        selfUidHashCurrent = selfUidHash
        try {
            socket = DatagramSocket().apply {
                // Büyük tamponlar: ekran paylaşımı kareleri onlarca paket halinde patlar; varsayılan
                // 64 KB tampon bu patlamada paket düşürür (hem ekran hem ses bozulur).
                runCatching { receiveBufferSize = 4 * 1024 * 1024 }
                runCatching { sendBufferSize    = 2 * 1024 * 1024 }
            }
            localLanIp   = discoverLanIp()
            localLanPort = socket!!.localPort
            val stun = stunDiscover()
            if (stun != null) {
                localPublicIp = stun.first; localPort = stun.second
            } else {
                localPublicIp = localLanIp.ifEmpty {
                    runCatching { InetAddress.getLocalHost().hostAddress }.getOrDefault("127.0.0.1")
                }
                localPort = localLanPort
            }

            // Simetrik NAT tespiti: yalnızca relay sunucusu tanımlıysa TCP relay'e geç
            val rs = relayServer
            val isSymmetricNat = rs != null && detectSymmetricNat()
            if (isSymmetricNat && rs != null) {
                isRelayMode = true
                val rc = RelayClient(
                    host          = rs.first,
                    port          = rs.second,
                    channelIdHash = channelIdHash,
                    selfUidHash   = selfUidHash,
                    onFrame       = { fromUidHash, data ->
                        handleVoicePacket(fromUidHash, RELAY_SEQ, data, 0, data.size)
                    },
                )
                rc.connect()
                relayClient = rc
            }

            encoder = OpusEncoder(SAMPLE_RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP).apply {
                setBitrate(OPUS_BITRATE)
                setUseVBR(true)
                setComplexity(5)
                setSignalType(OpusSignal.OPUS_SIGNAL_VOICE)
                setUseInbandFEC(true)        // kayıp paketi bir sonraki paketten kurtar
                setPacketLossPercent(8)
            }

            if (!AudioDevices.isInputSupported()) { stop(); return@withContext false }
            micLine = openMic(AppPrefs.micDevice)

            if (!AudioDevices.isOutputSupported()) { stop(); return@withContext false }
            // Hat tamponu küçük tutulur → gecikme düşük; mixer hattın doluluğuna göre üretir.
            speakerLine = openSpeaker(AppPrefs.speakerDevice)

            isActive    = true
            val latch   = CountDownLatch(3)
            shutdownLatch = latch
            engineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            engineScope!!.launch { try { captureLoop(selfUidHash) } finally { latch.countDown() } }
            engineScope!!.launch { try { receiveLoop()            } finally { latch.countDown() } }
            engineScope!!.launch { try { mixerLoop()              } finally { latch.countDown() } }
            engineScope!!.launch { keepAliveLoop(selfUidHash) }
            com.furcord.platform.VoicePlatform.onJoined(channelLabel.ifBlank { "Ses kanalı" })
            true
        } catch (_: Exception) { stop(); false }
    }

    /** Seçili aygıttan aç; başarısızsa sistem varsayılanına düş. */
    private fun openMic(name: String): CaptureLine = AudioDevices.openInput(name, FRAME_BYTES * 4)

    private fun openSpeaker(name: String): PlaybackLine = AudioDevices.openOutput(name, FRAME_BYTES * 8)

    /** Mikrofon aygıtını kaydet; ses oturumu açıksa anında değiştir. */
    fun switchInput(name: String) {
        AppPrefs.micDevice = name
        if (!isActive) return
        val nl = runCatching { openMic(name) }.getOrNull() ?: return
        val old = micLine; micLine = nl
        runCatching { old?.stop(); old?.flush(); old?.close() }
    }

    /** Hoparlör aygıtını kaydet; ses oturumu açıksa anında değiştir. */
    fun switchOutput(name: String) {
        AppPrefs.speakerDevice = name
        if (!isActive) return
        val nl = runCatching { openSpeaker(name) }.getOrNull() ?: return
        val old = speakerLine; speakerLine = nl
        runCatching { old?.stop(); old?.flush(); old?.close() }
    }

    fun stop() {
        isActive = false
        com.furcord.platform.VoicePlatform.onLeft()

        // 1) Soketi kapat → receiveLoop'taki bloklu receive() SocketException ile çıkar.
        val sock = socket; socket = null
        runCatching { sock?.close() }

        // 2) Hoparlör hattı: stop → flush → close (drain() asla — mixer durmuşsa sonsuza dek bloklar).
        val sl = speakerLine; speakerLine = null
        runCatching { sl?.stop(); sl?.flush(); sl?.close() }

        // 3) Mikrofon hattı: close() captureLoop'taki bloklu read()'i serbest bırakır.
        val ml = micLine; micLine = null
        runCatching { ml?.stop(); ml?.flush(); ml?.close() }

        // 4) Üç döngünün bitmesini bekle (donanımın serbest kaldığından emin ol).
        runCatching { shutdownLatch?.await(300, TimeUnit.MILLISECONDS) }
        shutdownLatch = null

        // 5) Coroutine scope'u iptal et.
        engineScope?.cancel(); engineScope = null

        relayClient?.disconnect(); relayClient = null
        encoder = null
        peers.clear(); peerAddrs.clear(); peerLanAddrs.clear(); learnedAddrs.clear(); learnedAt.clear()
        peerBuffers.clear(); decoders.clear(); lastSeqs.clear()
        peerVolumes.clear(); prevPeerVols.clear()
        speakingTimestamps.clear(); lastGoodFrames.clear(); plcCountMap.clear()
        seqCounter.set(0)
        localPort = 0; localPublicIp = ""; localLanPort = 0; localLanIp = ""
        selfUidHashCurrent = 0
        isMuted = false; isDeafened = false; isRelayMode = false
    }

    /** Belirli bir kullanıcının ses seviyesini ayarla. 0.0 = sessiz, 1.0 = normal, 2.0 = 2x */
    fun setPeerVolume(uid: String, volume: Float) {
        peerVolumes[uid.hashCode()] = volume.coerceIn(0f, 2f)
    }

    fun getPeerVolume(uid: String): Float = peerVolumes[uid.hashCode()] ?: 1f

    // ── Ekran paylaşımı taşıma (ses soketini paylaşır) ───────────────────────

    /**
     * Bir eşe paket gönderilecek hedef adres(ler):
     *  • Yakın zamanda o eşten doğrulanmış paket geldiyse öğrenilen canlı adres (LAN veya gerçek CGNAT portu).
     *  • Henüz paket gelmediyse: aynı genel IP'deysek (aynı ev Wi-Fi / modem!) LAN adresi önce olmak üzere
     *    hem LAN hem WAN adresine yollanır — modem NAT hairpinning desteklemese bile bağlantı kurulur.
     */
    private fun targetAddrsForPeer(peer: VoicePeer): List<InetSocketAddress> {
        val h = peer.uid.hashCode()
        val learned = learnedAddrs[h]
        val at = learnedAt[h] ?: 0L
        if (learned != null && System.currentTimeMillis() - at < LEARNED_TTL_MS) {
            return listOf(learned)
        }
        val wan = peerAddrs[peer.uid]
        val lan = peerLanAddrs[peer.uid]
        val sameRouter = localPublicIp.isNotEmpty() && peer.ip == localPublicIp
        val list = if (sameRouter) listOfNotNull(lan, wan) else listOfNotNull(wan, lan)
        return list.distinct()
    }

    private fun allProbeAddrsForPeer(peer: VoicePeer): List<InetSocketAddress> =
        listOfNotNull(learnedAddrs[peer.uid.hashCode()], peerLanAddrs[peer.uid], peerAddrs[peer.uid]).distinct()

    /** JPEG karesini parçalara bölerek [targetUidHashes] içindeki peer'lara gönderir. */
    fun sendScreenPackets(jpegBytes: ByteArray, seq: Int, targetUidHashes: Set<Int>) {
        if (!isActive) return
        val targets = peers.values.filter { it.uid.hashCode() in targetUidHashes }
            .flatMap { targetAddrsForPeer(it) }
            .distinct()
        if (targets.isEmpty()) return
        val sock = socket ?: return
        val totalFrags = ((jpegBytes.size - 1) / SCREEN_CHUNK_SIZE + 1)
        if (totalFrags > 255) return
        val hint16 = (selfUidHashCurrent and 0xFFFF).toShort()
        var offset = 0
        var fragIdx = 0
        while (offset < jpegBytes.size) {
            val chunkLen = minOf(SCREEN_CHUNK_SIZE, jpegBytes.size - offset)
            val pkt = ByteArray(12 + chunkLen)
            ByteBuffer.wrap(pkt).apply {
                putInt(SCREEN_MAGIC)
                putInt(seq)
                put(fragIdx.toByte())
                put(totalFrags.toByte())
                putShort(hint16)
            }
            System.arraycopy(jpegBytes, offset, pkt, 12, chunkLen)
            for (addr in targets) runCatching { sock.send(DatagramPacket(pkt, pkt.size, addr)) }
            offset  += chunkLen
            fragIdx++
        }
    }

    /** "Yayın var" duyurusu (16 B: başlık + selfUidHash) — tüm peer'ların hem LAN hem WAN uçlarına gider. */
    fun sendScreenAnnounce(seq: Int) {
        if (!isActive) return
        val sock = socket ?: return
        val hint16 = (selfUidHashCurrent and 0xFFFF).toShort()
        val pkt = ByteBuffer.allocate(16).apply {
            putInt(SCREEN_MAGIC)
            putInt(seq)
            put(0)
            put(0) // totalFrags = 0 → duyuru
            putShort(hint16)
            putInt(selfUidHashCurrent)
        }.array()
        val addrs = peers.values.flatMap { allProbeAddrsForPeer(it) }.distinct()
        for (addr in addrs) runCatching { sock.send(DatagramPacket(pkt, pkt.size, addr)) }
    }

    /** Yayıncıya "bu yayını izliyorum" isteği gönderir (ikinci 4 baytta izleyici uidHash taşır; 8 bayt geriye uyumlu). */
    fun sendWatchRequest(broadcasterUidHash: Int) {
        if (!isActive) return
        val sock = socket ?: return
        val peer = peers.values.find { it.uid.hashCode() == broadcasterUidHash } ?: return
        val addrs = allProbeAddrsForPeer(peer)
        val pkt = ByteBuffer.allocate(8).apply {
            putInt(WATCH_MAGIC)
            putInt(selfUidHashCurrent)
        }.array()
        for (addr in addrs) runCatching { sock.send(DatagramPacket(pkt, pkt.size, addr)) }
    }

    /** Yayıncıya bu izleyicinin istediği en büyük yüksekliği bildirir (0 = otomatik/kaynak). */
    fun sendViewQuality(broadcasterUidHash: Int, maxHeight: Int) {
        if (!isActive) return
        val sock = socket ?: return
        val peer = peers.values.find { it.uid.hashCode() == broadcasterUidHash } ?: return
        val addrs = targetAddrsForPeer(peer)
        val pkt = ByteBuffer.allocate(8).apply { putInt(QUAL_MAGIC); putInt(maxHeight) }.array()
        for (addr in addrs) runCatching { sock.send(DatagramPacket(pkt, pkt.size, addr)) }
    }

    /** Yayın sesini (Opus) yalnızca [targetUidHashes] içindeki izleyicilere gönderir. */
    fun sendStreamAudio(opus: ByteArray, len: Int, seq: Int, targetUidHashes: Set<Int>) {
        if (!isActive) return
        val sock = socket ?: return
        val targets = peers.values.filter { it.uid.hashCode() in targetUidHashes }
            .flatMap { targetAddrsForPeer(it) }
            .distinct()
        if (targets.isEmpty()) return
        val pkt = ByteArray(8 + len)
        ByteBuffer.wrap(pkt).putInt(SAUD_MAGIC).putInt(seq)
        System.arraycopy(opus, 0, pkt, 8, len)
        for (addr in targets) runCatching { sock.send(DatagramPacket(pkt, pkt.size, addr)) }
    }

    /** Yayıncının sesini (uidHash ile) ayarla. */
    fun setPeerVolumeByHash(hash: Int, volume: Float) { if (hash != 0) peerVolumes[hash] = volume.coerceIn(0f, 2f) }

    /** uidHash bazlı konuşma göstergesi — son 500ms içinde ses alındıysa true */
    fun isSpeaking(uidHash: Int): Boolean =
        (System.currentTimeMillis() - (speakingTimestamps[uidHash] ?: 0L)) < 500L

    // ── Peer management ───────────────────────────────────────────────────────

    fun updatePeers(newPeers: List<VoicePeer>) {
        val newHashSet = newPeers.map { it.uid.hashCode() }.toSet()
        peerBuffers.keys.filter        { it !in newHashSet }.forEach { peerBuffers.remove(it) }
        decoders.keys.filter           { it !in newHashSet }.forEach { decoders.remove(it) }
        lastSeqs.keys.filter           { it !in newHashSet }.forEach { lastSeqs.remove(it) }
        prevPeerVols.keys.filter       { it !in newHashSet }.forEach { prevPeerVols.remove(it) }
        lastGoodFrames.keys.filter     { it !in newHashSet }.forEach { lastGoodFrames.remove(it) }
        plcCountMap.keys.filter        { it !in newHashSet }.forEach { plcCountMap.remove(it) }
        speakingTimestamps.keys.filter { it !in newHashSet }.forEach { speakingTimestamps.remove(it) }
        learnedAddrs.keys.filter       { it !in newHashSet }.forEach { learnedAddrs.remove(it); learnedAt.remove(it) }
        val added = newPeers.filter { !peers.containsKey(it.uid) }
        peers.clear(); peerAddrs.clear(); peerLanAddrs.clear()
        newPeers.forEach {
            peers[it.uid] = it
            peerBuffers.getOrPut(it.uid.hashCode()) { PeerBuffer() }
            runCatching { peerAddrs[it.uid] = InetSocketAddress(InetAddress.getByName(it.ip), it.port) }
            if (it.lanIp.isNotEmpty() && it.lanPort > 0) {
                runCatching { peerLanAddrs[it.uid] = InetSocketAddress(InetAddress.getByName(it.lanIp), it.lanPort) }
            }
        }
        // Kaydedilmiş kişiye özel ses seviyelerini uygula
        newPeers.forEach {
            val h = it.uid.hashCode()
            if (!peerVolumes.containsKey(h)) {
                val saved = runCatching { com.furcord.auth.AppPrefs.getPeerVolume(it.uid) }.getOrDefault(1f)
                peerVolumes[h] = saved   // 1f de yazilir: bir daha disk okunmasin
            }
        }
        val pingPkt = if (selfUidHashCurrent != 0) {
            ByteBuffer.allocate(8).putInt(PING_MAGIC).putInt(selfUidHashCurrent).array()
        } else ByteArray(1)
        for (peer in added) {
            for (addr in allProbeAddrsForPeer(peer)) {
                runCatching { socket?.send(DatagramPacket(pingPkt, pingPkt.size, addr)) }
            }
        }
    }

    // ── Loops ─────────────────────────────────────────────────────────────────

    private fun captureLoop(selfUidHash: Int) {
        val pcmBuf  = ByteArray(FRAME_BYTES)
        val pcm     = ShortArray(SAMPLES_FRAME)
        val pktBuf  = ByteArray(HEADER_BYTES + MAX_OPUS_BYTES)
        val pcmBB   = ByteBuffer.wrap(pcmBuf).order(ByteOrder.LITTLE_ENDIAN)
        selfHashForVad = selfUidHash
        noiseFloor = 100.0; aboveCount = 0; hangover = 0; vadOpen = false; preRoll.clear()
        while (isActive) {
            val ml = micLine
            if (ml == null) { if (!isActive) break; try { Thread.sleep(10) } catch (_: InterruptedException) { break }; continue }
            val read = try { ml.read(pcmBuf, 0, FRAME_BYTES) } catch (_: Exception) {
                if (!isActive) break
                try { Thread.sleep(10) } catch (_: InterruptedException) { break }
                continue   // aygıt değişimi sırasında eski hat kapandı → yeni hattı oku
            }
            if (read < FRAME_BYTES) { if (read <= 0) { try { Thread.sleep(5) } catch (_: InterruptedException) { break } }; continue }
            micTap?.let { runCatching { it(pcmBuf, FRAME_BYTES) } }   // mikrofon testi (hat zaten açık)
            if (isMuted) { vadOpen = false; aboveCount = 0; hangover = 0; preRoll.clear(); continue }

            // Mikrofon kazancı + yumuşak sınırlayıcı (hard clip yerine tepe normalizasyonu)
            val gain = micGain
            var peak = 0
            for (i in 0 until SAMPLES_FRAME) {
                val v = (pcmBB.getShort(i * 2) * (if (gain != 1f) gain else 1f)).toInt()
                pcm[i] = v.coerceIn(-32768, 32767).toShort()
                if (gain != 1f) {
                    val av = if (v < 0) -v else v
                    if (av > peak) peak = av
                }
            }
            if (gain != 1f && peak > 32767) {
                val scale = 32767f / peak.toFloat()
                for (i in 0 until SAMPLES_FRAME) {
                    pcm[i] = (pcmBB.getShort(i * 2) * gain * scale).toInt().coerceIn(-32768, 32767).toShort()
                }
            }

            // ── VAD: yalnızca konuşma varken gönder ─────────────────────────────
            // Ham (kazançsız) kare enerjisi; gürültü tabanı uyarlanır → sabit fan/uğultu konuşma sayılmaz.
            var sumSq = 0.0
            for (i in 0 until SAMPLES_FRAME) { val s = pcmBB.getShort(i * 2).toDouble(); sumSq += s * s }
            val rms = Math.sqrt(sumSq / SAMPLES_FRAME)
            if (rms < noiseFloor) noiseFloor = noiseFloor * 0.9 + rms * 0.1
            else if (!vadOpen)    noiseFloor += (rms - noiseFloor) * 0.003
            val threshold = maxOf(noiseFloor * 3.0, VAD_MIN_RMS)
            val loud = rms > threshold

            if (loud) { aboveCount++; hangover = VAD_HANGOVER_FRAMES } else { aboveCount = 0; if (hangover > 0) hangover-- }

            if (!vadOpen) {
                // Kapalıyken son kareleri ön-tamponda tut; konuşma başlayınca baştan gönder (ilk hece kesilmesin)
                preRoll.addLast(pcm.copyOf())
                while (preRoll.size > VAD_ONSET_FRAMES) preRoll.removeFirst()
                if (aboveCount >= VAD_ONSET_FRAMES) {
                    vadOpen = true
                    while (preRoll.isNotEmpty()) { if (!encodeAndSend(preRoll.removeFirst())) return }
                }
                continue
            }
            // Açık: konuşma + hangover süresince gönder
            if (!loud && hangover == 0) { vadOpen = false; preRoll.clear(); continue }
            if (!encodeAndSend(pcm)) return
        }
    }

    // VAD durumu (capture thread'ine özel)
    private var noiseFloor = 100.0
    private var aboveCount = 0
    private var hangover   = 0
    private var vadOpen    = false
    private val preRoll    = java.util.ArrayDeque<ShortArray>()
    private val pktBufV    = ByteArray(HEADER_BYTES + MAX_OPUS_BYTES)

    /** Bir PCM karesini Opus'a çevirip eşlere (veya relay'e) yollar; kalıcı hata olursa false. */
    private fun encodeAndSend(frame: ShortArray): Boolean {
        val enc  = encoder ?: return false
        val seq  = seqCounter.incrementAndGet()
        val n = try { enc.encode(frame, 0, SAMPLES_FRAME, pktBufV, HEADER_BYTES, MAX_OPUS_BYTES) }
                catch (_: Exception) { return true }
        if (n <= 0) return true
        speakingTimestamps[selfHashForVad] = System.currentTimeMillis()

        val rc = relayClient
        if (isRelayMode && rc != null) {
            rc.sendFrame(pktBufV.copyOfRange(HEADER_BYTES, HEADER_BYTES + n))
        } else {
            ByteBuffer.wrap(pktBufV, 0, HEADER_BYTES).putInt(seq).putInt(selfHashForVad)
            val sock = socket ?: return false
            val len = HEADER_BYTES + n
            val addrs = peers.values.flatMap { targetAddrsForPeer(it) }.distinct()
            for (addr in addrs) {
                runCatching { sock.send(DatagramPacket(pktBufV, len, addr)) }
            }
        }
        return true
    }
    @Volatile private var selfHashForVad = 0

    private fun receiveLoop() {
        // Ses paketleri küçük, ekran paylaşımı parçaları ≤ ~1.4 KB; yine de tam UDP boyutunda tampon
        val buf = ByteArray(MAX_UDP_PAYLOAD)
        while (isActive) {
            val dp = DatagramPacket(buf, buf.size)
            try {
                socket?.receive(dp) ?: break
            } catch (_: SocketException) {
                break   // stop() soketi kapattı — normal çıkış
            } catch (_: Exception) {
                if (!isActive) break
                continue
            }
            if (dp.length >= 8) {
                val magic = ByteBuffer.wrap(buf, 0, 4).int
                // LAN/NAT delik açma ve canlı uç nokta öğrenme
                if (magic == PING_MAGIC && dp.length == 8) {
                    val h = ByteBuffer.wrap(buf, 4, 4).int
                    learnEndpoint(h, dp)
                    continue
                }
                // Ekran paylaşımı → ScreenEngine
                if (dp.length >= 12 && magic == SCREEN_MAGIC) {
                    val totalFrags = buf[9].toInt() and 0xFF
                    val explicitHash = if (totalFrags == 0 && dp.length >= 16) ByteBuffer.wrap(buf, 12, 4).int else 0
                    val hint16 = ByteBuffer.wrap(buf, 10, 2).short.toInt() and 0xFFFF
                    if (explicitHash != 0) learnEndpoint(explicitHash, dp)
                    val h = if (explicitHash != 0) explicitHash else senderHashOf(dp, hint16)
                    if (h != 0) learnEndpoint(h, dp)
                    onScreenFrame?.invoke(buf.copyOfRange(0, dp.length), h)
                    continue
                }
                // Yayın sesi → StreamAudio
                if (magic == SAUD_MAGIC && dp.length > 8) {
                    onStreamAudio?.invoke(buf.copyOfRange(8, dp.length), ByteBuffer.wrap(buf, 4, 4).int, senderHashOf(dp))
                    continue
                }
                // İzleyici çözünürlük isteği → yayıncı tarafı
                if (magic == QUAL_MAGIC && dp.length == 8) {
                    val h = senderHashOf(dp)
                    if (h != 0) onQualityRequest?.invoke(h, ByteBuffer.wrap(buf, 4, 4).int)
                    continue
                }
                // İzleyici isteği → yayıncı tarafı
                if (magic == WATCH_MAGIC && dp.length == 8) {
                    val arg = ByteBuffer.wrap(buf, 4, 4).int
                    val knownPeerHash = peers.values.any { it.uid.hashCode() == arg }
                    val h = if (knownPeerHash && arg != 0) {
                        learnEndpoint(arg, dp)
                        arg
                    } else senderHashOf(dp)
                    if (h != 0) onWatchRequest?.invoke(h)
                    continue
                }
            }
            if (dp.length <= HEADER_BYTES) continue
            val uidHash = ByteBuffer.wrap(buf, 4, 4).int
            learnEndpoint(uidHash, dp)
            speakingTimestamps[uidHash] = System.currentTimeMillis()
            if (isDeafened) continue
            val seq = ByteBuffer.wrap(buf, 0, 4).int
            handleVoicePacket(uidHash, seq, buf, HEADER_BYTES, dp.length - HEADER_BYTES)
        }
    }

    private fun learnEndpoint(uidHash: Int, dp: DatagramPacket) {
        if (uidHash == 0 || uidHash == selfUidHashCurrent) return
        val addr = dp.address ?: return
        if (peers.values.none { it.uid.hashCode() == uidHash }) return
        val isa = InetSocketAddress(addr, dp.port)
        learnedAddrs[uidHash] = isa
        learnedAt[uidHash] = System.currentTimeMillis()
    }

    private fun senderHashOf(dp: DatagramPacket, hint16: Int = 0): Int {
        val addr = dp.address ?: return 0
        val ip = addr.hostAddress; val port = dp.port
        // 1) Canlı öğrenilmiş uç nokta (LAN veya CGNAT gerçek port)
        learnedAddrs.entries.firstOrNull { (_, a) -> a.address?.hostAddress == ip && a.port == port }
            ?.key?.let { return it }
        // 2) Kayıtlı WAN ya da LAN (ip, port) tam eşleşme
        peers.values.firstOrNull {
            (it.ip == ip && it.port == port) || (it.lanIp.isNotEmpty() && it.lanIp == ip && it.lanPort == port)
        }?.let { return it.uid.hashCode() }
        // 3) Paket başlığındaki 16-bit uidHash ipucu (port CGNAT tarafından değişmişse bile eşleştirir)
        if (hint16 != 0) {
            val matches = peers.values.filter { (it.uid.hashCode() and 0xFFFF) == hint16 }
            if (matches.size == 1) return matches[0].uid.hashCode()
        }
        // 4) Aynı IP'de tek uzak eş varsa (ör. aynı IP'den port kayması veya kanalda tek kişi)
        val byIp = peers.values.filter { it.ip == ip || (it.lanIp.isNotEmpty() && it.lanIp == ip) }
        if (byIp.size == 1) return byIp[0].uid.hashCode()
        if (peers.size == 1) return peers.values.first().uid.hashCode()
        return 0
    }

    /** Sessizlikte de LAN/NAT deliklerini canlı tutan hafif PING döngüsü (1.5 sn'de bir 8 bayt). */
    private suspend fun keepAliveLoop(selfUidHash: Int) {
        val pkt = ByteBuffer.allocate(8).putInt(PING_MAGIC).putInt(selfUidHash).array()
        while (isActive) {
            val sock = socket
            if (sock != null) {
                val addrs = peers.values.flatMap { allProbeAddrsForPeer(it) }.distinct()
                for (addr in addrs) {
                    runCatching { sock.send(DatagramPacket(pkt, pkt.size, addr)) }
                }
            }
            kotlinx.coroutines.delay(1_500)
        }
    }

    /** Varsayılan ağ arayüzünün yerel (LAN) IPv4 adresini paket göndermeden bulur. */
    private fun discoverLanIp(): String = runCatching {
        DatagramSocket().use { s ->
            s.connect(InetAddress.getByName("8.8.8.8"), 80)
            s.localAddress?.hostAddress?.takeIf { it != "0.0.0.0" && !it.startsWith("127.") } ?: ""
        }
    }.getOrDefault("")

    /**
     * Bir Opus paketini çözüp peer'ın jitter tamponuna yazar.
     * Sıra dışı/yinelenen paketler atılır; 1-3 paketlik kayıplar FEC/PLC ile doldurulur.
     */
    private fun handleVoicePacket(uidHash: Int, seq: Int, data: ByteArray, off: Int, len: Int) {
        val pbuf = peerBuffers[uidHash] ?: return
        if (len <= 0) return
        val dec = decoders.getOrPut(uidHash) { OpusDecoder(SAMPLE_RATE, 1) }
        val pcm = ShortArray(SAMPLES_FRAME)
        try {
            val last = lastSeqs[uidHash]
            if (seq != RELAY_SEQ && last != null) {
                val diff = seq - last
                if (diff <= 0 && diff > -200) return          // eski ya da yinelenen paket
                if (diff in 3..4) {                           // 2+ kare kayıp: önce saf PLC
                    repeat(diff - 2) {
                        val n = dec.decode(null, 0, 0, pcm, 0, SAMPLES_FRAME, false)
                        pbuf.writeShorts(pcm, 0, n)
                    }
                }
                if (diff in 2..4) {                           // bir önceki kare: bu paketteki FEC'ten kurtar
                    val n = dec.decode(data, off, len, pcm, 0, SAMPLES_FRAME, true)
                    pbuf.writeShorts(pcm, 0, n)
                }
            }
            if (seq != RELAY_SEQ) lastSeqs[uidHash] = seq
            val n = dec.decode(data, off, len, pcm, 0, SAMPLES_FRAME, false)
            pbuf.writeShorts(pcm, 0, n)
        } catch (_: Exception) {
            decoders.remove(uidHash)    // bozuk durum → decoder'ı yeniden oluştur
            lastSeqs.remove(uidHash)
        }
    }

    private fun mixerLoop() {
        val mixBuf  = IntArray(SAMPLES_FRAME)
        val tempBuf = IntArray(SAMPLES_FRAME)
        val outBuf  = ByteArray(FRAME_BYTES)
        val outBB   = ByteBuffer.wrap(outBuf).order(ByteOrder.LITTLE_ENDIAN)
        var outputFade = 1f
        while (isActive) {
            // Hoparlör saatine kilitli üretim: hat boşalmaya yaklaşınca bir kare üret.
            val sl = speakerLine
            if (sl == null) { if (!isActive) break; try { Thread.sleep(10) } catch (_: InterruptedException) { break }; continue }
            val queued = try { sl.bufferSize - sl.available() } catch (_: Exception) {
                if (!isActive) break
                try { Thread.sleep(10) } catch (_: InterruptedException) { break }
                continue
            }
            if (queued >= FRAME_BYTES * SPEAKER_QUEUE_FRAMES) {
                try { Thread.sleep(3) } catch (_: InterruptedException) { break }
                continue
            }

            // Smooth deafen fade (≈40ms ramp)
            val targetFade = if (isDeafened) 0f else 1f
            outputFade     = outputFade + (targetFade - outputFade) * 0.5f

            if (outputFade < 0.005f) {
                outBuf.fill(0)
                runCatching { sl.write(outBuf, 0, FRAME_BYTES) }
                continue
            }

            // PLC: veri varsa al+kaydet, yoksa son kareyi yavaşça tekrar et
            var hasVoice = false
            mixBuf.fill(0)
            for ((hash, pbuf) in peerBuffers) {
                tempBuf.fill(0)
                if (pbuf.hasData()) {
                    pbuf.read(tempBuf, 0, SAMPLES_FRAME)
                    lastGoodFrames[hash] = tempBuf.copyOf()
                    plcCountMap[hash] = 0
                    hasVoice = true
                } else {
                    val lf = lastGoodFrames[hash]
                    val pc = plcCountMap.getOrDefault(hash, MAX_PLC_FRAMES)
                    if (lf != null && pc < MAX_PLC_FRAMES) {
                        val fade = 1f - pc.toFloat() / MAX_PLC_FRAMES
                        for (i in 0 until SAMPLES_FRAME) tempBuf[i] = (lf[i] * fade).toInt()
                        plcCountMap[hash] = pc + 1
                        hasVoice = true
                    } else {
                        continue
                    }
                }

                // Peer başına yumuşak ses seviyesi geçişi (ses ayarı değişince "pop" olmasın)
                val targetVol = peerVolumes[hash] ?: 1f
                val prevVol   = prevPeerVols.getOrDefault(hash, targetVol)
                prevPeerVols[hash] = targetVol

                if (prevVol == targetVol) {
                    if (targetVol == 1f) {
                        for (i in 0 until SAMPLES_FRAME) mixBuf[i] += tempBuf[i]
                    } else {
                        for (i in 0 until SAMPLES_FRAME) mixBuf[i] += (tempBuf[i] * targetVol).toInt()
                    }
                } else {
                    val last = SAMPLES_FRAME - 1
                    for (i in 0 until SAMPLES_FRAME) {
                        val t   = i.toFloat() / last
                        val vol = prevVol + (targetVol - prevVol) * t
                        mixBuf[i] += (tempBuf[i] * vol).toInt()
                    }
                }
            }

            if (!hasVoice) {
                outBuf.fill(0)
                runCatching { sl.write(outBuf, 0, FRAME_BYTES) }
                continue
            }

            // Birden çok konuşmacı / yüksek ses seviyesinde patlamayı önlemek için tepe normalizasyonu
            var peak = 0
            for (v in mixBuf) { val av = if (v < 0) -v else v; if (av > peak) peak = av }
            val normScale = if (peak > 32767) 32767f / peak.toFloat() else 1f

            outBB.rewind()
            for (i in 0 until SAMPLES_FRAME) {
                val s = (mixBuf[i] * outputFade * normScale).toInt().coerceIn(-32768, 32767)
                outBB.putShort(s.toShort())
            }
            runCatching { sl.write(outBuf, 0, FRAME_BYTES) }
        }
    }

    // ── NAT tespiti ───────────────────────────────────────────────────────────

    /**
     * İki farklı STUN sunucusundan alınan harici port farklıysa simetrik NAT.
     * Simetrik NAT'ta UDP hole punching başarısız olur; relay gerekir.
     */
    private fun detectSymmetricNat(): Boolean {
        if (STUN_SERVERS.size < 2) return false
        val sock = socket ?: return false
        val r1 = stunDiscoverFrom(sock, STUN_SERVERS[0])
        val r2 = stunDiscoverFrom(sock, STUN_SERVERS[1])
        if (r1 == null || r2 == null) return false
        return r1.second != r2.second // farklı port → simetrik NAT
    }

    // ── STUN (RFC 5389) ───────────────────────────────────────────────────────

    private fun stunDiscover(): Pair<String, Int>? {
        val sock = socket ?: return null
        for (server in STUN_SERVERS) {
            stunDiscoverFrom(sock, server)?.let { return it }
        }
        return null
    }

    private fun stunDiscoverFrom(sock: DatagramSocket, server: Pair<String, Int>): Pair<String, Int>? {
        val (host, stunPort) = server
        val txId = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val req  = ByteBuffer.allocate(20).apply {
            putShort(0x0001); putShort(0); putInt(0x2112A442.toInt()); put(txId)
        }.array()
        return try {
            val addr  = InetAddress.getByName(host)
            val saved = sock.soTimeout; sock.soTimeout = 3_000
            sock.send(DatagramPacket(req, req.size, addr, stunPort))
            val resp = ByteArray(512); val dp = DatagramPacket(resp, resp.size)
            sock.receive(dp); sock.soTimeout = saved
            parseStunResponse(resp, dp.length)
        } catch (_: Exception) { null }
    }

    private fun parseStunResponse(resp: ByteArray, len: Int): Pair<String, Int>? {
        if (len < 20) return null
        val buf = ByteBuffer.wrap(resp)
        if ((buf.short.toInt() and 0xFFFF) != 0x0101) return null
        val msgLen = buf.short.toInt() and 0xFFFF
        buf.int; buf.get(ByteArray(12))
        var pos = 20; val end = minOf(20 + msgLen, len)
        while (pos + 4 <= end) {
            val aType = ((resp[pos].toInt() and 0xFF) shl 8) or (resp[pos + 1].toInt() and 0xFF)
            val aLen  = ((resp[pos + 2].toInt() and 0xFF) shl 8) or (resp[pos + 3].toInt() and 0xFF)
            pos += 4
            if (aType == 0x0020 && pos + 8 <= end) {
                val port = (((resp[pos+2].toInt() and 0xFF) shl 8) or (resp[pos+3].toInt() and 0xFF)) xor 0x2112
                val ip   = buildString {
                    append((resp[pos+4].toInt() and 0xFF) xor 0x21); append('.')
                    append((resp[pos+5].toInt() and 0xFF) xor 0x12); append('.')
                    append((resp[pos+6].toInt() and 0xFF) xor 0xA4); append('.')
                    append((resp[pos+7].toInt() and 0xFF) xor 0x42)
                }
                return ip to port
            }
            pos += aLen + if (aLen % 4 != 0) 4 - aLen % 4 else 0
        }
        return null
    }
}
