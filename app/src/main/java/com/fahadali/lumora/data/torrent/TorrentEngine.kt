package com.fahadali.lumora.data.torrent

import android.content.Context
import android.util.Log
import com.fahadali.lumora.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.libtorrent4j.FileStorage
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Plays torrent sources like Stremio does: libtorrent fetches the torrent's metadata, downloads
 * just the chosen video file in order (start and end first, so playback and container indexes are
 * ready quickly), and [TorrentStreamServer] serves it to the player over a local HTTP URL with
 * range support. One torrent at a time; its data is deleted when playback stops.
 *
 * Downloads use the same session. libtorrent keeps one torrent per infohash, so the stream and
 * the downloads of a pack's files share ONE handle, and [TorrentOwners] says who holds it
 * (W6-DLFIX): a stream joining a download's handle doesn't own it (leaving keeps it, its files
 * stay), each download owns its own file index (its own path, size and progress), and only a
 * handle the stream made in the cache is ever removed with its files. A file the stream created
 * on a download's handle (another episode of the pack, in the downloads folder) goes with that
 * handle, or at the next start after a process death ([leftoverStore]); paused downloads' files
 * stop while the stream runs the shared handle.
 */
class TorrentEngine(context: Context) {
    private val appContext = context.applicationContext

    /**
     * A reason the player shows ("Couldn't start this torrent: …"), in the app's language. Only the
     * stream's: a download's reasons become kinds (DirectFetch.kindOf reads "No peers" in the
     * message), so they stay as they are and are never shown.
     */
    private fun words(id: Int, vararg args: Any): String = appContext.getString(id, *args)
    private val dir = File(context.cacheDir, "torrents")
    private val session = SessionManager(false)
    @Volatile private var started = false
    private val server by lazy { TorrentStreamServer(this).also { it.start() } }

    /** One [prepare] at a time: two picks in quick succession raced over [active] and left a handle behind. */
    private val prepareLock = Mutex()

    /** The torrent being streamed. [owned]: the stream made its handle (in the cache) and removes it. */
    class Active(
        val hash: String,
        val info: TorrentInfo,
        /** Another one after each new start of a [window]. */
        @Volatile var handle: TorrentHandle,
        val fileIndex: Int,
        val file: File,
        val fileOffset: Long,
        val fileSize: Long,
        val pieceLength: Int,
        val owned: Boolean = true,
        /** Only a part of the file is on disk at a time (it doesn't fit); null: all of it is kept. */
        val window: TorrentWindow? = null,
    ) {
        /** Counts the new starts: the file under an open reader is another one then. */
        @Volatile var round = 0

        /** Between two starts nothing is there. */
        @Volatile var restarting = false

        /** The piece's SHA-1, where all of it lies in this file; null: it shares a piece with another file, or the torrent has none. */
        fun proof(piece: Int): ByteArray? {
            val from = piece.toLong() * pieceLength - fileOffset
            if (from < 0 || from + info.pieceSize(piece) > fileSize) return null
            return runCatching { hexBytes(info.hashForPiece(piece).toHex()) }.getOrNull()?.takeIf { h -> h.size == 20 && h.any { it != 0.toByte() } }
        }

        private fun hexBytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

        fun has(piece: Int): Boolean = !restarting && runCatching { handle.havePiece(piece) }.getOrDefault(false)

        /**
         * The newest request being served for this torrent. A seek opens a new connection while the
         * old one is still waiting for its piece; without this the old one kept pulling the
         * download's focus back and the seek never finished.
         */
        @Volatile var reader = 0

        fun pieceAt(filePos: Long): Int = ((fileOffset + filePos) / pieceLength).toInt()
        val lastPiece: Int get() = pieceAt(fileSize - 1)
    }

    @Volatile var active: Active? = null
        private set

    /** The live handles, one per hash (the stream and downloads share it). */
    private class Shared(val handle: TorrentHandle, val info: TorrentInfo)
    private val shared = ConcurrentHashMap<String, Shared>()

    /**
     * The files the stream created on downloads' handles that are still there (one path a line):
     * deleted at the next start when the process died before their handle went.
     */
    private val leftoverStore = File(appContext.filesDir, "torrent_stream_leftovers.txt")
    private val owners = TorrentOwners(onLeftovers = ::saveLeftovers)

    /** Called after the stream let go of a torrent: a download that waited for its hash may start. */
    @Volatile var onStreamStopped: (() -> Unit)? = null

    private fun ensureStarted() {
        if (started) return
        synchronized(this) {
            if (started) return
            dir.deleteRecursively()
            dir.mkdirs()
            deleteOldLeftovers()
            val sp = SettingsPack()
                .activeDownloads(2)
                .connectionsLimit(200)
                .uploadRateLimit(uploadLimit())
            session.start(SessionParams(sp))
            started = true
        }
    }

    /**
     * We are a player, not a seedbox: a trickle up keeps peers trading with us without eating the
     * user's uplink, and nothing at all goes up on mobile data.
     */
    private fun uploadLimit(): Int {
        val metered = runCatching {
            appContext.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true
        }.getOrDefault(false)
        // Settings › Playback › Torrents › Upload while playing (0 = no limit in libtorrent).
        val mode = androidx.preference.PreferenceManager.getDefaultSharedPreferences(appContext)
            .getString(com.fahadali.lumora.data.stremio.SourcePrefs.KEY_TORRENT_UPLOAD, "limited")
        return when {
            metered || mode == "off" -> 1
            mode == "normal" -> 0
            else -> UPLOAD_LIMIT_BPS
        }
    }

    private fun saveLeftovers(paths: List<String>) {
        runCatching {
            if (paths.isEmpty()) leftoverStore.delete()
            else leftoverStore.writeText(paths.joinToString("\n"))
        }.onFailure { Log.w(TAG, "couldn't note the stream's leftovers", it) }
    }

    /** Before any handle exists: what a stream left on downloads' handles before the process died. */
    private fun deleteOldLeftovers() {
        runCatching {
            if (!leftoverStore.exists()) return@runCatching
            leftoverStore.readLines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { p ->
                val f = File(p)
                if (f.isFile && f.delete()) Log.i(TAG, "deleted the stream's leftover ${f.name} (from before a restart)")
            }
            leftoverStore.delete()
        }.onFailure { Log.w(TAG, "couldn't delete the stream's old leftovers", it) }
    }

    /** The network may have changed since the session started (wifi -> mobile). */
    private fun applyUploadLimit() {
        runCatching { session.applySettings(SettingsPack().uploadRateLimit(uploadLimit())) }
    }

    /**
     * Pause the streaming torrent while the player is away; its data and position are kept. A
     * handle a download shares keeps downloading: only the stream's urgency goes.
     */
    fun pauseStream() = runCatching {
        val a = active ?: return@runCatching
        if (!a.handle.isValid) return@runCatching
        if (a.owned && !owners.hasDownloads(a.hash)) a.handle.pause()
        else {
            a.handle.clearPieceDeadlines()
            a.handle.filePriority(a.fileIndex, restingPriority(a.hash, a.fileIndex))
        }
    }.let { }

    fun resumeStream() = runCatching {
        val a = active ?: return@runCatching
        if (!a.handle.isValid) return@runCatching
        if (!a.owned || owners.hasDownloads(a.hash)) {
            quietPaused(a.hash, a.handle, a.fileIndex)
            a.handle.filePriority(a.fileIndex, Priority.TOP_PRIORITY)
        }
        a.handle.resume()
    }.let { }

    /**
     * Before a shared handle is resumed (the stream joining or coming back, another download of
     * the pack resuming): the files of paused downloads (Pause, the Wi-Fi hold, the 6-hour stop;
     * Pause.HANDLE leaves their priority as it was) stop, or they downloaded along with it, on
     * mobile data too. [keep] and the file the stream plays stay; a download's own resume raises
     * its file again ([resumeFile]).
     */
    private fun quietPaused(hash: String, h: TorrentHandle, keep: Int?) {
        val streaming = owners.streamFileOf(hash)
        for (f in owners.pausedFiles(hash, except = keep)) if (f != streaming) h.filePriority(f, Priority.IGNORE)
    }

    /**
     * Gets the torrent ready to stream and returns its local URL. [onStatus] gets human-readable
     * progress ("Finding peers…", "12 peers · 2.3 MB/s · 4%"). Throws with a readable message.
     */
    suspend fun prepare(
        infoHash: String,
        fileIdx: Int?,
        trackers: List<String>,
        onStatus: suspend (Status) -> Unit,
    ): String = prepareLock.withLock {
        withContext(Dispatchers.IO) {
        ensureStarted()
        applyUploadLimit()
        val hash = infoHash.lowercase()
        active?.takeIf { it.hash == hash && (fileIdx == null || it.fileIndex == fileIdx) }?.let { return@withContext url(it) }
        stop()

        onStatus(Status.FindingPeers)
        // Claimed before anything is fetched: a download starting meanwhile waits for us instead
        // of adding the same torrent a second time (libtorrent would mix their priorities).
        var join = owners.streamStarts(hash, dir.absolutePath)
        var a: Active? = null
        var made: TorrentHandle? = null
        try {
            var sh: Shared? = null
            if (join == TorrentOwners.StreamJoin.JOINED) {
                // A download holds this torrent (or is fetching its metadata): share its handle.
                val until = System.currentTimeMillis() + (METADATA_TIMEOUT_S + 10) * 1000L
                while (true) {
                    sh = shared[hash]?.takeIf { it.handle.isValid }
                    if (sh != null || !owners.hasDownloads(hash) || System.currentTimeMillis() > until) break
                    ensureActive()
                    delay(200)
                }
                if (sh == null) {
                    owners.streamTakesOver(hash, dir.absolutePath)
                    join = TorrentOwners.StreamJoin.MADE
                }
            }
            if (sh != null) {
                val th = sh.handle
                val ti = sh.info
                val files = ti.files()
                val save = th.savePath()
                val pick = TorrentOwners.pick(packFiles(files, save), fileIdx, anyFile = true)
                    ?: throw IOException(words(R.string.torrent_no_files))
                // A file the stream creates here (in the downloads folder) that no download owns
                // goes with the handle; one already on disk (a finished episode) is never touched.
                owners.streamFile(hash, pick.index, created = pick.path.takeIf { !File(it).exists() })
                // Not auto-managed while it plays (the queue could pause it under the player).
                th.unsetFlags(TorrentFlags.AUTO_MANAGED)
                // Paused or Wi-Fi-held episodes don't download along with the stream.
                quietPaused(hash, th, pick.index)
                th.filePriority(pick.index, Priority.TOP_PRIORITY)
                th.resume()
                a = Active(
                    hash = hash, info = ti, handle = th, fileIndex = pick.index, file = File(pick.path),
                    fileOffset = files.fileOffset(pick.index), fileSize = pick.size, pieceLength = ti.pieceLength(), owned = false,
                )
                Log.i(TAG, "stream shares the download's torrent $hash (file ${pick.index}, $save)")
            } else {
                val magnet = magnet(hash, trackers)
                val bytes = session.fetchMagnet(magnet, METADATA_TIMEOUT_S, dir)
                    ?: throw IOException(words(R.string.torrent_no_peers))
                // fetchMagnet blocks for up to a minute and ignores cancellation: if the user picked another
                // source meanwhile, stop here rather than start a torrent nobody is waiting for.
                ensureActive()
                val ti = TorrentInfo(bytes)
                val files = ti.files()
                val pick = TorrentOwners.pick(packFiles(files, dir.absolutePath), fileIdx, anyFile = true)
                    ?: throw IOException(words(R.string.torrent_no_files))
                val index = pick.index
                val size = pick.size
                // Debug builds only: a small device played in a test ("<free MB> <budget MB>").
                val small = if (com.fahadali.lumora.BuildConfig.DEBUG) runCatching {
                    File(appContext.filesDir, "small-device.txt").readText().trim().split(' ').map { it.toLong() shl 20 }
                }.getOrNull() else null
                val free = small?.getOrNull(0) ?: dir.usableSpace
                val window = if (TorrentWindow.fitsWhole(size, free)) null else {
                    val budget = small?.getOrNull(1) ?: TorrentWindow.budget(free)
                        ?: throw IOException(words(R.string.torrent_no_space, android.text.format.Formatter.formatShortFileSize(appContext, size)))
                    Log.i(TAG, "stream $hash through a window of ${budget shr 20} MB (${size shr 20} MB, ${free shr 20} MB free)")
                    TorrentWindow((files.fileOffset(index) / ti.pieceLength()).toInt(), ((files.fileOffset(index) + size - 1) / ti.pieceLength()).toInt(), ti.pieceLength(), budget)
                }
                owners.streamFile(hash, index)

                val priorities = Array(files.numFiles()) { if (it == index) Priority.TOP_PRIORITY else Priority.IGNORE }
                session.download(ti, dir, null, priorities, null, TorrentFlags.SEQUENTIAL_DOWNLOAD)
                val th = found(ti) ?: throw IOException(words(R.string.torrent_couldnt_start))
                window?.let { ask(th, ti, it.wanted((files.fileOffset(index) / ti.pieceLength()).toInt())) }
                made = th
                shared[hash] = Shared(th, ti)
                a = Active(
                    hash = hash, info = ti, handle = th, fileIndex = index,
                    file = File(pick.path),
                    fileOffset = files.fileOffset(index), fileSize = size, pieceLength = ti.pieceLength(), owned = true, window = window,
                )
            }
            active = a
            val th = a.handle
            // Start and end first: the first seconds, and the index (moov / cues) many containers keep at the end.
            val first = a.pieceAt(0)
            val headPieces = ((HEAD_BYTES / a.pieceLength) + 1).toInt()
            for (i in 0 until headPieces) if (first + i <= a.lastPiece) th.setPieceDeadline(first + i, 1000 + i * 200)
            th.setPieceDeadline(a.lastPiece, 1500)
            if (a.lastPiece - 1 > first) th.setPieceDeadline(a.lastPiece - 1, 1800)

            // Wait until the opening is downloaded so the player doesn't time out on an empty stream.
            val need = (first until minOf(first + minOf(headPieces, 3), a.lastPiece + 1)).toList()
            val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
            while (need.any { !th.havePiece(it) }) {
                if (active !== a) throw IOException("Stopped")
                if (System.currentTimeMillis() > deadline) throw IOException(words(R.string.torrent_too_slow))
                val st = th.status()
                onStatus(Status.Downloading(st.numPeers(), st.downloadPayloadRate().toLong(), need.count { th.havePiece(it) } * 100 / need.size))
                delay(500)
            }
            url(a)
        } catch (t: Throwable) {
            // Never leave a torrent downloading that nothing is going to play: a timeout, a source
            // the user replaced, or backing out of the player while it looked for peers. But never
            // remove one a download holds (its files and the other episodes stay).
            if (a != null && active === a) stop()
            else if (a == null || active == null) releaseStream(hash, null, made, "prepare failed")
            throw t
        }
        }
    }

    private fun url(a: Active): String {
        val name = URLEncoder.encode(a.info.files().fileName(a.fileIndex), "UTF-8").replace("+", "%20")
        return "http://127.0.0.1:${server.port}/${a.hash}/$name"
    }

    /** Live numbers for the player's loading line. */
    fun status(): Status.Downloading? = active?.handle?.takeIf { it.isValid }?.status()?.let {
        Status.Downloading(it.numPeers(), it.downloadPayloadRate().toLong(), (it.progress() * 100).toInt())
    }

    /**
     * Stops the current torrent. Its data is deleted when the stream made it (the cache); a
     * torrent a download holds keeps running for the download.
     */
    fun stop() {
        val a = active ?: return
        active = null
        releaseStream(a.hash, a.fileIndex, a.handle, "stop")
        runCatching { onStreamStopped?.invoke() }
    }

    /** The stream lets go of [hash]: the handle goes when nobody else holds it, else only the stream's urgency. */
    private fun releaseStream(hash: String, file: Int?, handle: TorrentHandle?, caller: String) {
        when (val r = owners.streamLeaves(hash, dir.absolutePath)) {
            is TorrentOwners.Release.Remove -> remove(hash, shared[hash]?.handle ?: handle, r.deleteFiles, caller, r.leftovers)
            TorrentOwners.Release.Keep -> {
                val h = (shared[hash]?.handle ?: handle)?.takeIf { it.isValid } ?: return
                runCatching {
                    h.clearPieceDeadlines()
                    if (file != null) h.filePriority(file, restingPriority(hash, file))
                    settle(hash, h)
                }.onFailure { Log.w(TAG, "release $hash failed", it) }
            }
        }
    }

    /** A file the stream no longer plays: a download's own (and not paused) keeps downloading, others don't. */
    private fun restingPriority(hash: String, file: Int): Priority =
        if (owners.downloadFiles(hash)[file] == false) Priority.DEFAULT else Priority.IGNORE

    /** After the stream left a shared handle: back to the queue, or paused again when every download on it is paused. */
    private fun settle(hash: String, h: TorrentHandle) {
        if (owners.streamOn(hash)) return
        if (owners.allPaused(hash)) {
            h.unsetFlags(TorrentFlags.AUTO_MANAGED)
            h.pause()
        } else if (owners.hasDownloads(hash)) {
            h.setFlags(TorrentFlags.AUTO_MANAGED)
        }
    }

    /**
     * Removes [hash]'s handle (nobody holds it any more). Its files go only when the stream made it
     * in the cache ([deleteFiles]); otherwise only libtorrent's .parts file goes, and the files the
     * stream created on it that no download took ([leftovers]). Every removal is logged: hash, save
     * path, deleteFiles, caller.
     */
    private fun remove(hash: String, handle: TorrentHandle?, deleteFiles: Boolean, caller: String, leftovers: List<String> = emptyList()) {
        shared.remove(hash)
        val h = handle?.takeIf { it.isValid }
        if (h == null) {
            Log.i(TAG, "remove $hash: no live handle (caller=$caller)")
        } else {
            val save = runCatching { h.savePath() }.getOrNull()
            val delete = deleteFiles && save != null && TorrentOwners.samePath(save, dir.absolutePath)
            Log.i(TAG, "remove $hash savePath=$save deleteFiles=$delete leftovers=${leftovers.size} caller=$caller")
            runCatching { session.remove(h, if (delete) SessionHandle.DELETE_FILES else SessionHandle.DELETE_PARTFILE) }
                .onFailure { Log.w(TAG, "remove $hash failed", it) }
        }
        for (p in leftovers) {
            val f = File(p)
            if (f.isFile && f.delete()) Log.i(TAG, "deleted the stream's leftover ${f.name} of $hash (caller=$caller)")
        }
    }

    // ── Downloads (whole file, kept). Keyed by (hash, file index): a pack's episodes are separate. ──

    class Download(val handle: TorrentHandle, val file: File, val size: Long, val index: Int)

    private val downloads = ConcurrentHashMap<String, Download>()

    private fun key(hash: String, index: Int) = "$hash:$index"

    /** The hash a stream holds in the cache right now (a download of it waits, see Downloads.nextToRun). */
    fun streamingFromCache(): String? = owners.streamingFromCache(dir.absolutePath)

    /**
     * Starts (or re-attaches to) a full download of one file of a torrent into [saveDir]. On a
     * handle that is already there (another episode of the pack, the stream) only this file is
     * raised, and the Download is this file's own: its path in the handle's save path, its size.
     */
    suspend fun startDownload(infoHash: String, fileIdx: Int?, trackers: List<String>, saveDir: File): Download = withContext(Dispatchers.IO) {
        ensureStarted()
        val hash = infoHash.lowercase()
        fileIdx?.let { downloads[key(hash, it)] }?.takeIf { it.handle.isValid }?.let { resumeFile(hash, it); return@withContext it }
        when (owners.downloadStarts(hash, saveDir.absolutePath)) {
            TorrentOwners.DownloadJoin.STREAMING -> throw IOException(BUSY_STREAMING)
            TorrentOwners.DownloadJoin.SHARED -> {
                var ok = false
                try {
                    // Another download of this pack may still be fetching the metadata.
                    val until = System.currentTimeMillis() + (METADATA_TIMEOUT_S + 10) * 1000L
                    var sh: Shared? = null
                    while (System.currentTimeMillis() < until) {
                        sh = shared[hash]?.takeIf { it.handle.isValid }
                        if (sh != null) break
                        ensureActive()
                        delay(200)
                    }
                    val s = sh ?: throw IOException("Couldn't start the torrent")
                    val th = s.handle
                    val pick = TorrentOwners.pick(packFiles(s.info.files(), th.savePath()), fileIdx)
                        ?: throw IOException("This torrent has no video file")
                    downloads[key(hash, pick.index)]?.takeIf { it.handle.isValid }?.let { d ->
                        owners.downloadFailed(hash, dir.absolutePath)
                        ok = true
                        resumeFile(hash, d)
                        return@withContext d
                    }
                    owners.downloadFile(hash, pick.index)
                    ok = true
                    val d = Download(th, File(pick.path), pick.size, pick.index)
                    downloads[key(hash, pick.index)] = d
                    resumeFile(hash, d)
                    Log.i(TAG, "download of file ${pick.index} shares torrent $hash (${th.savePath()})")
                    d
                } finally {
                    if (!ok) {
                        // The last one holding it gave up: nothing is left on the handle (nor its leftovers).
                        val r = owners.downloadFailed(hash, dir.absolutePath)
                        if (r is TorrentOwners.Release.Remove) remove(hash, shared[hash]?.handle, deleteFiles = false, caller = "startDownload failed", leftovers = r.leftovers)
                    }
                }
            }
            TorrentOwners.DownloadJoin.MADE -> {
                var ok = false
                try {
                    saveDir.mkdirs()
                    val bytes = session.fetchMagnet(magnet(hash, trackers), METADATA_TIMEOUT_S, saveDir)
                        ?: throw IOException("No peers answered for this torrent")
                    // fetchMagnet ignores cancellation: paused or deleted meanwhile, add nothing.
                    ensureActive()
                    val ti = TorrentInfo(bytes)
                    val files = ti.files()
                    val pick = TorrentOwners.pick(packFiles(files, saveDir.absolutePath), fileIdx)
                        ?: throw IOException("This torrent has no video file")
                    if (pick.size > saveDir.usableSpace) throw IOException("Not enough free space (${pick.size / 1_000_000_000.0} GB needed)")
                    val priorities = Array(files.numFiles()) { if (it == pick.index) Priority.DEFAULT else Priority.IGNORE }
                    session.download(ti, saveDir, null, priorities, null, TorrentFlags.AUTO_MANAGED)
                    var handle: TorrentHandle? = null
                    for (i in 0 until 50) {
                        handle = session.find(ti.infoHash())
                        if (handle?.isValid == true) break
                        delay(100)
                    }
                    val th = handle?.takeIf { it.isValid } ?: throw IOException("Couldn't start the torrent")
                    shared[hash] = Shared(th, ti)
                    // Paused or deleted while it started: the handle goes again (finally), no owner left running.
                    ensureActive()
                    owners.downloadFile(hash, pick.index)
                    ok = true
                    Download(th, File(pick.path), pick.size, pick.index).also { downloads[key(hash, pick.index)] = it }
                } finally {
                    if (!ok) {
                        val r = owners.downloadFailed(hash, dir.absolutePath)
                        // Failed starts leave no live handle (one that showed up late included).
                        if (r is TorrentOwners.Release.Remove) {
                            val late = shared[hash]?.handle ?: runCatching { session.find(org.libtorrent4j.Sha1Hash.parseHex(hash)) }.getOrNull()
                            remove(hash, late, deleteFiles = false, caller = "startDownload failed", leftovers = r.leftovers)
                        }
                    }
                }
            }
        }
    }

    /** A download carries on: its file back to normal priority, the handle running (queued by libtorrent unless the stream holds it). */
    private fun resumeFile(hash: String, d: Download) {
        owners.resume(hash, d.index)
        runCatching {
            // The pack's other paused episodes stay paused when the handle runs again.
            quietPaused(hash, d.handle, d.index)
            if (owners.streamFileOf(hash) != d.index) d.handle.filePriority(d.index, Priority.DEFAULT)
            if (!owners.streamOn(hash)) d.handle.setFlags(TorrentFlags.AUTO_MANAGED)
            d.handle.resume()
            // A pause drops every peer, and on its own libtorrent then waits out the tracker's
            // announce interval (often many minutes) before it looks for them again: a resumed
            // download sat at 0 B/s and read as stuck (the owner, 2026-12-20). Ask the trackers
            // again the moment it carries on.
            runCatching { d.handle.forceReannounce() }
        }.onFailure { Log.w(TAG, "resume $hash:${d.index} failed", it) }
    }

    /**
     * [fileIdx]'s download of [hash]. No index: none (a download gets its index the moment it
     * starts, so a row without one never started; guessing took another episode of the pack).
     */
    private fun downloadOf(hash: String, fileIdx: Int?): Download? =
        fileIdx?.let { downloads[key(hash.lowercase(), it)] }

    /** Bytes done / total / speed of one file's download (that file's own progress, not the pack's). */
    fun downloadProgress(infoHash: String, fileIdx: Int?): Triple<Long, Long, Long>? {
        val d = downloadOf(infoHash, fileIdx)?.takeIf { it.handle.isValid } ?: return null
        return runCatching {
            val done = d.handle.fileProgress(TorrentHandle.PIECE_GRANULARITY).getOrNull(d.index) ?: 0L
            Triple(done.coerceAtMost(d.size), d.size, d.handle.status().downloadPayloadRate().toLong())
        }.getOrNull()
    }

    /** That file is complete (every piece of it is here). */
    fun isDownloadComplete(infoHash: String, fileIdx: Int?): Boolean {
        val d = downloadOf(infoHash, fileIdx)?.takeIf { it.handle.isValid } ?: return false
        return runCatching { d.size > 0 && (d.handle.fileProgress(TorrentHandle.PIECE_GRANULARITY).getOrNull(d.index) ?: 0L) >= d.size }
            .getOrDefault(false)
    }

    /**
     * One file's download leaves its torrent (finished, failed, cancelled). [deleteFiles]: only
     * that file is deleted (never the pack's other episodes). The file stops downloading; the
     * handle is removed (without DELETE_FILES) only when nobody else holds it.
     */
    fun stopDownload(infoHash: String, fileIdx: Int?, deleteFiles: Boolean, caller: String = "downloads") {
        val hash = infoHash.lowercase()
        val d = downloadOf(hash, fileIdx)
        val index = d?.index ?: fileIdx ?: return
        downloads.remove(key(hash, index))
        val sh = shared[hash]
        val file = d?.file ?: sh?.let { s -> runCatching { File(s.info.files().filePath(index, s.handle.savePath())) }.getOrNull() }
        // The stream may be playing this very file: it stays until the stream lets go.
        if (deleteFiles && file != null && owners.streamFileOf(hash) != index) {
            if (file.delete()) Log.i(TAG, "deleted ${file.name} of $hash (caller=$caller)")
        }
        when (val r = owners.downloadLeaves(hash, index, dir.absolutePath)) {
            is TorrentOwners.Release.Remove -> remove(hash, sh?.handle ?: d?.handle, deleteFiles = false, caller = caller, leftovers = r.leftovers)
            TorrentOwners.Release.Keep -> sh?.handle?.takeIf { it.isValid }?.let { h ->
                runCatching {
                    if (owners.streamFileOf(hash) != index) h.filePriority(index, Priority.IGNORE)
                    settle(hash, h)
                }
            }
        }
    }

    /**
     * Pauses one file's download (Pause, the Wi-Fi hold, the 6-hour stop): the whole handle when
     * nothing else runs on it (auto-managed off first, or libtorrent's queue resumes it), else
     * only that file.
     */
    fun pauseDownload(infoHash: String, fileIdx: Int?) {
        val hash = infoHash.lowercase()
        val d = downloadOf(hash, fileIdx)?.takeIf { it.handle.isValid } ?: return
        runCatching {
            when (owners.pause(hash, d.index)) {
                TorrentOwners.Pause.HANDLE -> {
                    d.handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                    d.handle.pause()
                }
                TorrentOwners.Pause.FILE -> if (owners.streamFileOf(hash) != d.index) d.handle.filePriority(d.index, Priority.IGNORE)
                TorrentOwners.Pause.NONE -> Unit
            }
        }.onFailure { Log.w(TAG, "pause $hash:${d.index} failed", it) }
    }

    /** The handle libtorrent makes for [ti] a moment after it was added. */
    private fun found(ti: TorrentInfo): TorrentHandle? {
        repeat(50) {
            session.find(ti.infoHash())?.takeIf { it.isValid }?.let { return it }
            Thread.sleep(100)
        }
        return null
    }

    /** Only the pieces that are [wanted] are asked for. */
    private fun ask(h: TorrentHandle, ti: TorrentInfo, wanted: (Int) -> Boolean) = runCatching {
        h.prioritizePieces(Array(ti.numPieces()) { if (wanted(it)) Priority.DEFAULT else Priority.IGNORE })
    }.onFailure { Log.w(TAG, "window: the pieces couldn't be asked for", it) }

    /**
     * The server is at [filePos] of a film that is streamed through a [TorrentWindow]: the window goes with it, and when
     * it is full the torrent starts again there, empty. On the server's thread: it has nothing to send meanwhile anyway,
     * and the player plays on from its buffer.
     */
    internal fun advance(a: Active, filePos: Long) {
        val w = a.window ?: return
        val piece = a.pieceAt(filePos)
        if (!w.moved(piece)) return
        val onDisk = runCatching { a.handle.status().totalDone() }.getOrDefault(0L)
        if (w.full(onDisk, dir.usableSpace)) restart(a, piece, onDisk) else ask(a.handle, a.info, w.wanted(piece))
    }

    private fun restart(a: Active, piece: Int, onDisk: Long) {
        synchronized(a) {
            if (active !== a) return
            val t = System.currentTimeMillis()
            a.restarting = true
            try {
                val old = a.handle
                // The peers it had: asked again at once instead of being looked for.
                val peers = runCatching {
                    old.peerInfo().mapNotNull { p ->
                        val ip = p.ip().substringBeforeLast(':').trim('[', ']')
                        p.ip().substringAfterLast(':').toIntOrNull()?.let { org.libtorrent4j.TcpEndpoint(ip, it) }
                    }
                }.onFailure { Log.w(TAG, "window: its peers aren't known", it) }.getOrDefault(emptyList())
                session.remove(old, SessionHandle.DELETE_FILES)
                // Its file is deleted a moment later, on libtorrent's own thread: never while the new one is written there.
                val until = t + 8_000
                while ((a.file.exists() || session.find(a.info.infoHash())?.isValid == true) && System.currentTimeMillis() < until) Thread.sleep(30)
                if (active !== a) return
                val priorities = Array(a.info.files().numFiles()) { if (it == a.fileIndex) Priority.TOP_PRIORITY else Priority.IGNORE }
                session.download(a.info, dir, null, priorities, peers.ifEmpty { null }, TorrentFlags.SEQUENTIAL_DOWNLOAD)
                val fresh = found(a.info)
                if (fresh == null) {
                    Log.w(TAG, "window: ${a.hash} didn't start again")
                    return
                }
                // Stopped meanwhile: nobody else knows this handle.
                if (active !== a) {
                    runCatching { session.remove(fresh, SessionHandle.DELETE_FILES) }
                    return
                }
                a.window?.let { ask(fresh, a.info, it.wanted(piece)) }
                shared[a.hash] = Shared(fresh, a.info)
                a.handle = fresh
                a.round++
                Log.i(TAG, "window: ${a.hash} started again at piece $piece, ${onDisk shr 20} MB let go, ${peers.size} peers, ${System.currentTimeMillis() - t} ms")
            } finally {
                a.restarting = false
            }
        }
        focus(a, piece.toLong() * a.pieceLength - a.fileOffset)
    }

    /** The streaming server asks for a position: make the pieces around it urgent. */
    internal fun focus(a: Active, filePos: Long) {
        val p = a.pieceAt(filePos.coerceIn(0, a.fileSize - 1))
        val ahead = ((READ_AHEAD_BYTES / a.pieceLength) + 1).toInt()
        runCatching {
            a.handle.clearPieceDeadlines()
            for (i in 0 until ahead) if (p + i <= a.lastPiece) a.handle.setPieceDeadline(p + i, 500 + i * 150)
        }
    }

    private fun magnet(hash: String, trackers: List<String>) = buildString {
        append("magnet:?xt=urn:btih:").append(hash)
        (trackers + DEFAULT_TRACKERS).distinct().forEach { append("&tr=").append(URLEncoder.encode(it, "UTF-8")) }
    }

    private fun packFiles(files: FileStorage, savePath: String): List<TorrentOwners.PackFile> =
        (0 until files.numFiles()).map { TorrentOwners.PackFile(it, files.filePath(it, savePath), files.fileSize(it)) }

    sealed interface Status {
        data object FindingPeers : Status
        data class Downloading(val peers: Int, val bytesPerSecond: Long, val percent: Int) : Status
    }

    companion object {
        private const val TAG = "Lumora-Torrent"
        private const val METADATA_TIMEOUT_S = 60
        /** ~50 KB/s up: enough to keep peers trading with us, not enough to hurt the connection. */
        private const val UPLOAD_LIMIT_BPS = 50 * 1024
        private const val START_TIMEOUT_MS = 180_000L
        private const val HEAD_BYTES = 6L * 1024 * 1024
        private const val READ_AHEAD_BYTES = 24L * 1024 * 1024

        /** A download of a torrent the player is streaming from the cache: it waits (a retry, not a failure). */
        const val BUSY_STREAMING = "This torrent is playing right now; it downloads after"

        /** Well-known public trackers, added to every magnet (as Stremio's engine does). */
        val DEFAULT_TRACKERS = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://exodus.desync.com:6969/announce",
            "udp://tracker.openbittorrent.com:6969/announce",
            "udp://open.demonii.com:1337/announce",
        )
    }
}
