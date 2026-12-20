package com.fahadali.lumora.data.torrent

import java.io.File

/**
 * Who holds each torrent handle (W6-DLFIX, root cause 4). libtorrent keeps ONE torrent per
 * infohash: the stream and the downloads of a pack's files share it. They used to be tracked
 * apart (the stream in `active`, downloads per hash), so leaving the player removed a download's
 * torrent with DELETE_FILES (wiping Movies/Lumora/torrents/<pack>), a download joined the stream's
 * cache handle, and the episodes of a pack shared one Download. Pure bookkeeping, one record per
 * hash: [TorrentEngine] asks it before it adds, shares, pauses or removes a handle.
 *
 * - A handle made by the stream in the cache is the only one removed with its files.
 * - A stream joining a download's handle doesn't own it: leaving keeps the handle.
 * - Each download owns one file index; leaving drops only that file. The last owner leaving
 *   removes the handle without DELETE_FILES.
 * - A file the stream made on a download's handle that no download owns (another episode of the
 *   pack, in the downloads folder) is a leftover: it goes with the handle (deleting it under a
 *   live handle would leave libtorrent believing it has those pieces), unless a download takes
 *   that file meanwhile. [onLeftovers] gets every change, so a restart can delete what a process
 *   death left behind.
 */
class TorrentOwners(private val onLeftovers: (List<String>) -> Unit = {}) {
    private class Record(var savePath: String, var madeByStream: Boolean) {
        var stream = false
        var streamFile: Int? = null
        /** Download file index -> paused. */
        val files = LinkedHashMap<Int, Boolean>()
        /** Files the stream created on this (download's) handle that no download owns: index -> path. */
        val leftovers = LinkedHashMap<Int, String>()
        /** Downloads starting (metadata on its way): the record stays while they are. */
        var pending = 0
        val empty get() = !stream && files.isEmpty() && pending == 0
    }

    enum class StreamJoin {
        /** Nothing holds the hash: the stream makes the handle (in the cache) and owns it. */
        MADE,
        /** A download holds (or is getting) the handle: the stream shares it and doesn't own it. */
        JOINED,
    }

    enum class DownloadJoin {
        /** Nothing holds the hash: this download makes the handle. */
        MADE,
        /** Another download (or one on its way) holds it: share it. */
        SHARED,
        /** The stream made it in the cache (or is making it): wait until it is done. */
        STREAMING,
    }

    /** What to do with the handle when an owner leaves. */
    sealed interface Release {
        /** Others still use it: only the leaving owner's file / priority goes. */
        data object Keep : Release
        /**
         * Nobody is left: remove it. [deleteFiles] only for a handle the stream made in the cache;
         * [leftovers]: the files the stream created on a download's handle, deleted with it.
         */
        data class Remove(val deleteFiles: Boolean, val leftovers: List<String> = emptyList()) : Release
    }

    enum class Pause {
        /** Nothing else runs on the handle: pause it (auto-managed off first). */
        HANDLE,
        /** The stream or another download runs on it: only this file stops (IGNORE). */
        FILE,
        /** Not known here. */
        NONE,
    }

    private val records = HashMap<String, Record>()

    /** The stream starts on [hash] (before it fetches anything, so a download can't add a second handle). */
    @Synchronized fun streamStarts(hash: String, cacheDir: String): StreamJoin {
        val r = records[hash]
        if (r == null) {
            records[hash] = Record(cacheDir, madeByStream = true).also { it.stream = true }
            return StreamJoin.MADE
        }
        r.stream = true
        return if (r.madeByStream) StreamJoin.MADE else StreamJoin.JOINED
    }

    /** The downloads the stream waited for went away before a handle was there: the stream makes it after all. */
    @Synchronized fun streamTakesOver(hash: String, cacheDir: String) {
        val r = records[hash] ?: Record(cacheDir, true).also { records[hash] = it }
        r.stream = true
        r.madeByStream = true
        r.savePath = cacheDir
    }

    /**
     * The stream plays [file] of [hash]. [created]: its path when the stream is about to create it
     * (it wasn't on disk) on a download's handle and no download owns it: a leftover, deleted with
     * the handle ([Release.Remove.leftovers]).
     */
    @Synchronized fun streamFile(hash: String, file: Int, created: String? = null) {
        val r = records[hash] ?: return
        r.streamFile = file
        if (created != null && !r.madeByStream && file !in r.files && file !in r.leftovers) {
            r.leftovers[file] = created
            leftoversChanged()
        }
    }

    @Synchronized fun streamFileOf(hash: String): Int? = records[hash]?.takeIf { it.stream }?.streamFile

    @Synchronized fun streamOn(hash: String): Boolean = records[hash]?.stream == true

    /** The stream on [hash] stops. */
    @Synchronized fun streamLeaves(hash: String, cacheDir: String): Release {
        val r = records[hash] ?: return Release.Keep
        r.stream = false
        r.streamFile = null
        return releaseIfEmpty(hash, r, cacheDir)
    }

    /** A download starts on [hash] into [saveDir] (its file index is known once the metadata is). */
    @Synchronized fun downloadStarts(hash: String, saveDir: String): DownloadJoin {
        val r = records[hash]
        if (r == null) {
            records[hash] = Record(saveDir, madeByStream = false).also { it.pending = 1 }
            return DownloadJoin.MADE
        }
        if (r.madeByStream) return DownloadJoin.STREAMING
        r.pending++
        return DownloadJoin.SHARED
    }

    /** The start of [downloadStarts] got its file: [file] is this download's from now on. */
    @Synchronized fun downloadFile(hash: String, file: Int) {
        val r = records[hash] ?: return
        if (r.pending > 0) r.pending--
        r.files[file] = false
        // The download keeps what the stream fetched of it: no longer a leftover.
        if (r.leftovers.remove(file) != null) leftoversChanged()
    }

    /** A start that never got its file (no metadata, no room): its reservation goes. */
    @Synchronized fun downloadFailed(hash: String, cacheDir: String): Release {
        val r = records[hash] ?: return Release.Keep
        if (r.pending > 0) r.pending--
        return releaseIfEmpty(hash, r, cacheDir)
    }

    /** The download of [file] leaves [hash] (finished, failed, deleted). */
    @Synchronized fun downloadLeaves(hash: String, file: Int, cacheDir: String): Release {
        val r = records[hash] ?: return Release.Keep
        r.files.remove(file)
        return releaseIfEmpty(hash, r, cacheDir)
    }

    @Synchronized fun hasDownloads(hash: String): Boolean = records[hash]?.let { it.files.isNotEmpty() || it.pending > 0 } == true

    @Synchronized fun downloadFiles(hash: String): Map<Int, Boolean> = records[hash]?.files?.toMap().orEmpty()

    /** [file]'s download pauses (Pause, the Wi-Fi hold, suspend). */
    @Synchronized fun pause(hash: String, file: Int): Pause {
        val r = records[hash] ?: return Pause.NONE
        if (file !in r.files) return Pause.NONE
        r.files[file] = true
        val othersRun = r.stream || r.pending > 0 || r.files.any { (f, paused) -> f != file && !paused }
        return if (othersRun) Pause.FILE else Pause.HANDLE
    }

    @Synchronized fun resume(hash: String, file: Int) {
        records[hash]?.files?.let { if (file in it) it[file] = false }
    }

    /**
     * The paused downloads' files of [hash] other than [except] (the stream's): the stream joining
     * or resuming a shared handle sets them to IGNORE first, or a paused or Wi-Fi-held episode
     * (Pause.HANDLE keeps its priority) downloads along with the stream, on mobile data too.
     */
    @Synchronized fun pausedFiles(hash: String, except: Int?): List<Int> =
        records[hash]?.files?.filter { (f, paused) -> paused && f != except }?.keys?.toList().orEmpty()

    /** Every leftover file now (see [streamFile]). */
    @Synchronized fun leftoverPaths(): List<String> = records.values.flatMap { it.leftovers.values }

    /** Only paused downloads hold [hash] now (the stream left): the handle pauses again. */
    @Synchronized fun allPaused(hash: String): Boolean =
        records[hash]?.let { !it.stream && it.pending == 0 && it.files.isNotEmpty() && it.files.values.all { p -> p } } == true

    /** The hash a stream holds (or is getting) in the cache: downloads of it wait ([Downloads.nextToRun]). */
    @Synchronized fun streamingFromCache(cacheDir: String): String? =
        records.entries.firstOrNull { (_, r) -> r.stream && r.madeByStream && samePath(r.savePath, cacheDir) }?.key

    private fun releaseIfEmpty(hash: String, r: Record, cacheDir: String): Release {
        if (!r.empty) return Release.Keep
        records.remove(hash)
        val leftovers = r.leftovers.values.toList()
        if (leftovers.isNotEmpty()) leftoversChanged()
        return Release.Remove(deleteFiles = r.madeByStream && samePath(r.savePath, cacheDir), leftovers = leftovers)
    }

    private fun leftoversChanged() {
        runCatching { onLeftovers(records.values.flatMap { it.leftovers.values }) }
    }

    /** One file of a torrent: its index, where it is written and its size. */
    data class PackFile(val index: Int, val path: String, val size: Long)

    companion object {
        val VIDEO_EXT = setOf("mkv", "mp4", "m4v", "avi", "mov", "webm", "ts", "m2ts", "wmv", "flv", "mpg", "mpeg")

        fun samePath(a: String, b: String): Boolean = File(a).absoluteFile.normalize() == File(b).absoluteFile.normalize()

        /**
         * The file [wanted] of a pack (its own index, path and size), or the largest video when it
         * isn't given; [anyFile]: the largest file when there is no video (the stream plays it).
         */
        fun pick(files: List<PackFile>, wanted: Int?, anyFile: Boolean = false): PackFile? {
            wanted?.let { w -> files.firstOrNull { it.index == w }?.let { return it } }
            return files.filter { it.path.substringAfterLast('.', "").lowercase() in VIDEO_EXT }.maxByOrNull { it.size }
                ?: if (anyFile) files.maxByOrNull { it.size } else null
        }
    }
}
