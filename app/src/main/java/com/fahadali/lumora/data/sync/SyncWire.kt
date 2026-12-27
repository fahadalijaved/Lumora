package com.fahadali.lumora.data.sync

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Who this device is to the others. The id sorts a phone over a TV (SyncLedger: where both had something, the phone's stays). */
data class SyncMe(val id: String, val name: String)

/**
 * A TV asks for a profile's PIN ([owner]: what the profile is called between the devices), and a paired phone may open it instead.
 * [proof] is of the lock the TV has: only a phone that keeps the same lock offers itself.
 */
data class SyncAsk(val id: String, val owner: String, val proof: String) {
    companion object {
        val NONE = SyncAsk("", "", "")
        fun proof(id: String, lock: String) = SyncPeers.hex(MessageDigest.getInstance("SHA-256").digest("$id:$lock".toByteArray()))
    }
}

/** Nobody answers at the address at all: off, or another network. */
class SyncUnreached(cause: IOException) : IOException("not reached", cause)

/** What two devices say over the network: the TV listens ([SyncListener]) while Lumora is open there, the phone calls ([SyncCaller]). */
internal object SyncWire {
    val HELLO = "LUMORA1\n".toByteArray()
    const val BY_NUMBER = 'N'.code
    const val BY_QR = 'Q'.code
    const val TALK = 'T'.code
    const val ID = 33
    const val WAIT_MS = 15_000
    /** The first talk of a long list, or a plugin that takes its time. */
    const val WORK_MS = 120_000
    /** How long a TV keeps a phone's "wait" open when nothing is asked. */
    const val HOLD_MS = 25_000L

    fun say(what: String, more: JsonObject.() -> Unit = {}) = JsonObject().apply { addProperty("do", what); more() }.toString().toByteArray()
    fun SyncChannel.heard(): JsonObject = JsonParser.parseString(String(take())).asJsonObject
    fun JsonObject.text(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
}

/**
 * The TV's side. It answers paired phones only, and pairs only while its page with the code is open ([invite]). A number is good
 * for one try, five wrong ones close the page's door.
 */
class SyncListener(
    private val me: SyncMe, private val peers: SyncPeers, private val talk: SyncTalk, private val now: () -> Long = System::currentTimeMillis,
    private val events: Events,
) {
    interface Events {
        /** A new number to show, or null: too many wrong ones, the door is closed. */
        fun number(number: String?) {}
        fun paired(peer: SyncPeer) {}
        fun synced(peer: SyncPeer) {}
        /** Play this here ([what]: Play on that device); false: not now. */
        fun play(what: JsonObject): Boolean = false
        /** What this device is doing, for the phone's list ("" nothing). */
        fun playing(): String = ""
        /** A phone opens the profile that is asked for ([id]: which question; [lock]: the lock it keeps for it). */
        fun unlock(id: String, lock: String): Boolean = false
    }

    private class Door(val secret: ByteArray, @Volatile var number: String, @Volatile var wrong: Int = 0)

    private val random = SecureRandom()
    private val one = Mutex()
    @Volatile private var door: Door? = null
    @Volatile private var socket: ServerSocket? = null
    private val lines: MutableSet<Socket> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Hangs up on whoever hasn't proven who they are in time, however slowly they talk. */
    private val watch by lazy { java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "lumora-sync-watch").apply { isDaemon = true } } }
    private var pool: ThreadPoolExecutor? = null

    /** The PIN this TV is asking for right now: phones that wait hear of it at once. */
    val asks = MutableStateFlow(SyncAsk.NONE)
    /** One wait per phone: a newer one, or the end of listening, lets the older go. */
    private val turns = MutableStateFlow<Map<String, Int>>(emptyMap())

    val port: Int get() = socket?.localPort ?: 0

    @Synchronized fun start(wanted: Int = PORT) {
        if (socket != null) return
        val s = runCatching { ServerSocket(wanted, 8) }.getOrElse { ServerSocket(0, 8) }
        val p = ThreadPoolExecutor(0, 12, 15, TimeUnit.SECONDS, SynchronousQueue()) { r -> Thread(r, "lumora-sync").apply { isDaemon = true } }
        socket = s
        pool = p
        Thread({
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: IOException) { break }
                try { p.execute { c.use(::answer) } } catch (e: RejectedExecutionException) { runCatching { c.close() } }
            }
        }, "lumora-sync-door").apply { isDaemon = true }.start()
    }

    @Synchronized fun stop() {
        door = null
        runCatching { socket?.close() }
        socket = null
        turns.value = emptyMap()
        // Hung up, never interrupted: what is just being put in place gets done.
        lines.forEach { runCatching { it.close() } }
        pool?.shutdown()
        pool = null
    }

    /** The page with the code is open: the QR code's secret and the number to show. */
    fun invite(): Pair<ByteArray, String> = Door(ByteArray(16).also(random::nextBytes), newNumber()).let { door = it; it.secret to it.number }

    fun uninvite() { door = null }

    private fun newNumber() = "%06d".format(java.util.Locale.ROOT, random.nextInt(1_000_000))

    private fun answer(c: Socket) {
        lines += c
        val late = watch.schedule({ runCatching { c.close() } }, PROOF_MS, TimeUnit.MILLISECONDS)
        try {
            c.soTimeout = SyncWire.WAIT_MS
            val input = c.getInputStream()
            val hello = ByteArray(SyncWire.HELLO.size)
            java.io.DataInputStream(input).readFully(hello)
            if (!hello.contentEquals(SyncWire.HELLO)) return
            when (input.read()) {
                SyncWire.BY_QR -> pair(c, late) { d, p -> p.bySecret(d.secret) }
                SyncWire.BY_NUMBER -> pair(c, late) { d, p ->
                    if (d.wrong >= MOST_WRONG) throw NotPaired("no more numbers")
                    // Used up by being tried: two at once can't both have it.
                    val number = synchronized(d) { d.number.also { d.number = newNumber() } }
                    try {
                        p.byNumber(number)
                    } catch (e: IOException) {
                        val over = synchronized(d) { ++d.wrong >= MOST_WRONG }
                        // The QR code's secret can't be guessed: that way stays open.
                        if (door === d) events.number(if (over) null else d.number)
                        throw e
                    }
                }
                SyncWire.TALK -> {
                    val id = ByteArray(SyncWire.ID).also { java.io.DataInputStream(input).readFully(it) }
                    val peer = peers.get(String(id)) ?: return
                    val channel = SyncPairing(input, c.getOutputStream(), phone = false).byKey(peer.key)
                    late.cancel(false)
                    serve(c, peer, channel)
                }
            }
        } catch (e: IOException) {
            // Hung up, a stranger, or a wrong number: nothing was given away, nothing to say.
        } catch (e: Exception) {
            // Something that isn't Lumora talked nonsense: a thread's end is the app's end on Android.
            if (e is InterruptedException) Thread.currentThread().interrupt()
        } finally {
            late.cancel(false)
            lines -= c
        }
    }

    private fun pair(c: Socket, late: java.util.concurrent.ScheduledFuture<*>, how: (Door, SyncPairing) -> ByteArray) {
        val d = door ?: return
        val key = how(d, SyncPairing(c.getInputStream(), c.getOutputStream(), phone = false))
        val channel = SyncPairing(c.getInputStream(), c.getOutputStream(), phone = false).byKey(key)
        val who = with(SyncWire) { channel.heard() }
        val peer = with(SyncWire) { SyncPeer(who.text("id"), who.text("name"), key, tv = false) }
        if (peer.id.length != SyncWire.ID || door !== d) return
        channel.send(SyncWire.say("hello") { addProperty("id", me.id); addProperty("name", me.name) })
        late.cancel(false)
        door = null
        peers.put(peer)
        events.paired(peer)
        serve(c, peer, channel)
    }

    private fun serve(c: Socket, peer: SyncPeer, channel: SyncChannel): Unit = with(SyncWire) {
        while (true) {
            val m = channel.heard()
            // Removed here while the line was open.
            val known = peers.get(peer.id) ?: return
            when (m.text("do")) {
                "sync" -> {
                    c.soTimeout = WORK_MS
                    val share = m.getAsJsonArray("share").map { it.asString }.toSet() intersect SyncPeer.AREAS
                    val first = m.get("first")?.asBoolean == true
                    val mine = runBlocking { one.withLock { talk.told(share).also { talk.hear(m.text("told"), share, first) } } }
                    channel.send(say("synced") { addProperty("told", mine) })
                    peers.change(known.id) { it.copy(share = share, syncedAt = now(), met = true, name = m.text("name").ifEmpty { it.name }) }
                    events.synced(known)
                    c.soTimeout = WAIT_MS
                }
                "play" -> channel.send(say("play") { addProperty("ok", events.play(m)) })
                "how" -> channel.send(say("how") { addProperty("playing", events.playing()) })
                "wait" -> {
                    val ask = hold(known.id, m.text("seen"))
                    if (peers.get(peer.id) == null) return
                    channel.send(say("ask") { addProperty("id", ask.id); addProperty("owner", ask.owner); addProperty("proof", ask.proof) })
                }
                "unlock" -> channel.send(say("unlock") { addProperty("ok", events.unlock(m.text("id"), m.text("lock"))) })
                "bye" -> { peers.remove(known.id); return }
                else -> return
            }
        }
    }

    /** What is asked, as soon as it isn't [seen] any more; after a while in any case. */
    private fun hold(phone: String, seen: String): SyncAsk = runBlocking {
        val mine = random.nextInt()
        turns.update { it + (phone to mine) }
        withTimeoutOrNull(SyncWire.HOLD_MS) {
            combine(asks, turns) { a, t -> a.takeIf { it.id != seen || t[phone] != mine } }.first { it != null }
        } ?: asks.value
    }

    companion object {
        /** Asked for first, so a phone finds it again where it was; any other when it is taken. */
        const val PORT = 47_823
        private const val MOST_WRONG = 5
        private const val PROOF_MS = 15_000L
    }
}

/** The phone's side: calls a TV, for one thing at a time. */
class SyncCaller(private val me: SyncMe, private val peers: SyncPeers, private val talk: SyncTalk, private val now: () -> Long = System::currentTimeMillis) {
    private val one = Mutex()

    suspend fun pair(invite: SyncInvite): SyncPeer = pair(invite.host, invite.port, SyncWire.BY_QR) { it.bySecret(invite.secret) }

    suspend fun pair(host: String, port: Int, number: String): SyncPeer = pair(host, port, SyncWire.BY_NUMBER) { it.byNumber(number) }

    private suspend fun pair(host: String, port: Int, by: Int, how: (SyncPairing) -> ByteArray): SyncPeer = call(host, port) { c ->
        c.getOutputStream().write(SyncWire.HELLO + by.toByte())
        val key = how(SyncPairing(c.getInputStream(), c.getOutputStream(), phone = true))
        val channel = SyncPairing(c.getInputStream(), c.getOutputStream(), phone = true).byKey(key)
        channel.send(SyncWire.say("hello") { addProperty("id", me.id); addProperty("name", me.name) })
        val who = with(SyncWire) { channel.heard() }
        with(SyncWire) { SyncPeer(who.text("id"), who.text("name"), key, tv = true, host = host, port = port) }.also(peers::put)
    }

    /** Both the same again. Returns how many things could not be put in place here yet. */
    suspend fun sync(id: String): Int = one.withLock {
        val peer = peers.get(id) ?: throw IOException("not paired")
        val mine = talk.told(peer.share)
        val theirs = ask(peer, SyncWire.WORK_MS, SyncWire.say("sync") {
            add("share", Gson().toJsonTree(peer.share)); addProperty("told", mine); addProperty("first", !peer.met); addProperty("name", me.name)
        })
        val left = talk.hear(with(SyncWire) { theirs.text("told") }, peer.share, first = !peer.met)
        peers.change(id) { it.copy(syncedAt = now(), met = true) }
        left
    }

    /** True: it plays there. */
    suspend fun play(id: String, what: JsonObject): Boolean =
        ask(peers.get(id) ?: throw IOException("not paired"), SyncWire.WAIT_MS, what.deepCopy().apply { addProperty("do", "play") }.toString().toByteArray()).get("ok")?.asBoolean == true

    /** What it is playing ("" nothing); null: off, or not at home. */
    suspend fun playing(id: String): String? = try {
        with(SyncWire) { ask(peers.get(id) ?: return null, QUICK_MS, say("how")).text("playing") }
    } catch (e: IOException) {
        null
    }

    /** What the TV asks for, once it isn't [seen] any more ([SyncAsk.NONE]: nothing). It takes its time. */
    suspend fun waits(id: String, seen: String): SyncAsk = with(SyncWire) {
        val m = ask(peers.get(id) ?: throw IOException("not paired"), HOLD_MS.toInt() + WAIT_MS, say("wait") { addProperty("seen", seen) })
        SyncAsk(m.text("id"), m.text("owner"), m.text("proof"))
    }

    /** True: the profile is open there. */
    suspend fun unlock(id: String, ask: String, lock: String): Boolean =
        ask(peers.get(id) ?: throw IOException("not paired"), SyncWire.WAIT_MS, SyncWire.say("unlock") { addProperty("id", ask); addProperty("lock", lock) }).get("ok")?.asBoolean == true

    /** Forgotten here in any case, and there when it can be told. */
    suspend fun remove(id: String) {
        val peer = peers.get(id) ?: return
        peers.remove(id)
        try {
            talkTo(peer, QUICK_MS) { it.send(SyncWire.say("bye")) }
        } catch (e: IOException) {
            // It is off: it asks nobody by itself, so nothing is kept the same any more either way.
        }
    }

    private suspend fun ask(peer: SyncPeer, wait: Int, what: ByteArray): JsonObject = talkTo(peer, wait) { it.send(what); with(SyncWire) { it.heard() } }

    private suspend fun <T> talkTo(peer: SyncPeer, wait: Int, block: (SyncChannel) -> T): T = call(peer.host ?: throw IOException("no address"), peer.port) { c ->
        c.getOutputStream().write(SyncWire.HELLO + SyncWire.TALK.toByte() + me.id.toByteArray())
        val channel = SyncPairing(c.getInputStream(), c.getOutputStream(), phone = true).byKey(peer.key)
        c.soTimeout = wait
        block(channel)
    }

    private suspend fun <T> call(host: String, port: Int, block: (Socket) -> T): T = withContext(Dispatchers.IO) {
        try {
            Socket().use { c ->
                try { c.connect(InetSocketAddress(host, port), CONNECT_MS) } catch (e: IOException) { throw SyncUnreached(e) }
                c.soTimeout = SyncWire.WAIT_MS
                block(c)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            throw IOException("not understood", e)
        } catch (e: java.security.GeneralSecurityException) {
            throw IOException("not understood", e)
        }
    }

    private companion object {
        const val CONNECT_MS = 4_000
        const val QUICK_MS = 5_000
    }
}
