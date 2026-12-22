package com.fahadali.lumora.ui.lumen

import android.content.Context
import android.graphics.Bitmap
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import com.fahadali.lumora.app
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.stremio.Stremio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The palettes of titles (docs/DESIGN_IDENTITY.md "As built" B.2, B.6): extracted ONCE per title,
 * from art already in Coil's cache (never a fetch), and kept in memory (300) and on disk
 * (`cacheDir/lumen/palettes-v1.tsv`, 2,000 titles).
 *
 * - [keyFor]: a Stremio title's "type:id", an episode cut to its show; anything else its url.
 * - [cached]: synchronous, main-thread safe: memory, then what [preload] read from disk.
 * - [of]: memory, disk, then a small decode from Coil's cache on Dispatchers.Default (at most 2 at
 *   a time); null when neither picture is cached. The host asks again from its own image load's
 *   onSuccess.
 * - A palette made from a poster is upgraded once from the backdrop when the backdrop is cached; the
 *   new one is stored for the NEXT time the title is shown: [cached] keeps answering what this
 *   session already handed out (first good artwork wins).
 * - Only real answers are cached; cancellation is rethrown (CLAUDE.md, Coroutines).
 */
object PaletteStore {

    private const val MEMORY_MAX = 300
    private const val WRITE_DEBOUNCE_MS = 3_000L
    private const val PARALLEL = 2

    /** Decode sizes (B.2): a backdrop 48 x 27, a poster 24 x 36. */
    private const val BACKDROP_W = 48
    private const val BACKDROP_H = 27
    private const val POSTER_W = 24
    private const val POSTER_H = 36

    private val lock = Any()

    /** This session's palettes, by key (access order: an LRU of 300). Guarded by [lock]. */
    private val memory = object : LinkedHashMap<String, ArtPalette>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ArtPalette>?) = size > MEMORY_MAX
    }

    /** The disk file's records, by key (all of them, at most 2,000 once written). Guarded by [lock]. */
    private val records = HashMap<String, PaletteRecord>()

    /** Keys whose poster -> backdrop upgrade was started this session. Guarded by [lock]. */
    private val upgrades = HashSet<String>()

    /** One extraction per key at a time; every caller awaits the same one. Guarded by [lock]. */
    private val inFlight = HashMap<String, Deferred<ArtPalette?>>()

    @Volatile
    private var loaded: CompletableDeferred<Unit>? = null
    private var file: File? = null
    private var writeJob: Job? = null
    private val writeLock = Any()
    private val gate = Semaphore(PARALLEL)

    /** The palette key of a title's [url] (B.6). */
    fun keyFor(url: String): String = PaletteKeys.keyFor(url)

    /** The palette this session uses for [key], or yesterday's from disk once [preload] has read it; null: not known. */
    fun cached(key: String): ArtPalette? {
        // A fixed App colour stands in for every title's own.
        AppColour.palette?.let { return it }
        synchronized(lock) {
            memory[key]?.let { return it }
            if (loaded?.isCompleted != true) return null
            val r = records[key] ?: return null
            val p = r.palette()
            memory[key] = p
            return p
        }
    }

    /**
     * Reads the disk file once, on IO (idempotent). MainActivity kicks it at start so [cached]
     * knows yesterday's titles on the first frame; the first [of] awaits it.
     */
    fun preload(context: Context) {
        val app = context.applicationContext
        val gateDone: CompletableDeferred<Unit>
        synchronized(lock) {
            if (loaded != null) return
            gateDone = CompletableDeferred()
            loaded = gateDone
            file = File(app.cacheDir, "lumen/palettes-v1.tsv")
        }
        app.app.appScope.launch(Dispatchers.IO) {
            try {
                val read = file?.let { PaletteLine.readAll(it) } ?: emptyList()
                synchronized(lock) {
                    // A record made this session (before the file was read) is newer: keep it.
                    for (r in read) if (!records.containsKey(r.key)) records[r.key] = r
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // An unreadable file is a cold cache; the next write replaces it.
            } finally {
                gateDone.complete(Unit)
            }
        }
    }

    /**
     * [key]'s palette: memory, disk, then a decode of [backdrop] (else [poster]) from Coil's cache,
     * never the network. Null when neither picture is cached. Logs "lumen palette <key> <ms>ms
     * memory|disk|decode" to Lumora-Perf, or "none (...)" when it found nothing to read.
     */
    suspend fun of(context: Context, key: String, backdrop: String?, poster: String?): ArtPalette? {
        AppColour.palette?.let { return it }
        val t0 = PerfLog.now()
        val app = context.applicationContext
        val bd = backdrop?.trim()?.takeIf { it.isNotEmpty() }
        val ps = poster?.trim()?.takeIf { it.isNotEmpty() }

        synchronized(lock) { memory[key] }?.let { p ->
            if (p.source == ArtPalette.Source.POSTER) maybeUpgrade(app, key, bd)
            PerfLog.log("lumen palette $key ${PerfLog.now() - t0}ms memory")
            return p
        }

        preload(app)
        loaded?.await()

        val fromDisk = synchronized(lock) {
            memory[key] ?: records[key]?.palette()?.also { memory[key] = it }
        }
        if (fromDisk != null) {
            if (fromDisk.source == ArtPalette.Source.POSTER) maybeUpgrade(app, key, bd)
            PerfLog.log("lumen palette $key ${PerfLog.now() - t0}ms disk")
            return fromDisk
        }
        if (bd == null && ps == null) {
            PerfLog.log("lumen palette $key ${PerfLog.now() - t0}ms none (no art)")
            return null
        }

        val job = synchronized(lock) {
            inFlight[key] ?: app.app.appScope.async(Dispatchers.Default, start = CoroutineStart.LAZY) {
                try {
                    extract(app, key, bd, ps)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } finally {
                    synchronized(lock) { inFlight.remove(key) }
                }
            }.also {
                inFlight[key] = it
                it.start()
            }
        }
        val made = job.await() ?: run {
            // Neither picture in Coil's cache yet (or no colour in it): the caller asks again later.
            PerfLog.log("lumen palette $key ${PerfLog.now() - t0}ms none (${if (bd != null) "backdrop" else ""}${if (bd != null && ps != null) "+" else ""}${if (ps != null) "poster" else ""} not cached)")
            return null
        }
        val shown = synchronized(lock) {
            // First good artwork wins: something shown meanwhile stays.
            memory[key] ?: made.also { memory[key] = it }
        }
        PerfLog.log("lumen palette $key ${PerfLog.now() - t0}ms decode")
        return shown
    }

    /** Decodes and quantises; stores the record on disk. Null: neither picture cached. */
    private suspend fun extract(app: Context, key: String, backdrop: String?, poster: String?): ArtPalette? {
        val rec = gate.withPermit {
            backdrop?.let { recordFrom(app, key, it, fromPoster = false) }
                ?: poster?.let { recordFrom(app, key, it, fromPoster = true) }
        } ?: return null
        remember(app, rec)
        return rec.palette()
    }

    private suspend fun recordFrom(app: Context, key: String, url: String, fromPoster: Boolean): PaletteRecord? {
        val px = if (fromPoster) ArtPixels.cached(app, url, POSTER_W, POSTER_H)
        else ArtPixels.cached(app, url, BACKDROP_W, BACKDROP_H)
        px ?: return null
        val swatches = PaletteQuantizer.quantize(px.argb, px.width, px.height, poster = fromPoster)
        val pick = PaletteQuantizer.pick(swatches) ?: return null
        return PaletteRecord(
            key = key,
            urlHash = PaletteLine.hashOf(url),
            fromPoster = fromPoster,
            dominant = pick.dominant.lab,
            dominantShare = pick.dominant.share,
            vivid = pick.vivid.lab,
            vividShare = pick.vivid.share,
            neutral = pick.neutral,
            savedAt = System.currentTimeMillis(),
        )
    }

    /** B.6: a poster palette is replaced once by the backdrop's, on disk only (the next show uses it). */
    private fun maybeUpgrade(app: Context, key: String, backdrop: String?) {
        backdrop ?: return
        synchronized(lock) {
            if (!upgrades.add(key)) return
        }
        app.app.appScope.launch(Dispatchers.Default) {
            val rec = try {
                gate.withPermit { recordFrom(app, key, backdrop, fromPoster = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (rec == null) {
                // Not cached yet: try again the next time the title is asked for.
                synchronized(lock) { upgrades.remove(key) }
                return@launch
            }
            remember(app, rec)
        }
    }

    private fun remember(app: Context, rec: PaletteRecord) {
        if (!PaletteLine.storable(rec.key)) return
        synchronized(lock) { records[rec.key] = rec }
        scheduleWrite(app)
    }

    /** Debounced 3 s on app.appScope; the write itself is atomic (a temp file, then Files.move). */
    private fun scheduleWrite(app: Context) {
        synchronized(lock) {
            writeJob?.cancel()
            writeJob = app.app.appScope.launch {
                delay(WRITE_DEBOUNCE_MS)
                withContext(Dispatchers.IO) { writeNow() }
            }
        }
    }

    private fun writeNow() {
        val target = synchronized(lock) { file } ?: return
        val snapshot = synchronized(lock) {
            val kept = PaletteLine.cap(records.values)
            if (kept.size < records.size) {
                val keep = kept.mapTo(HashSet()) { it.key }
                records.keys.retainAll(keep)
            }
            kept
        }
        synchronized(writeLock) {
            try {
                PaletteLine.writeAtomic(target, snapshot)
            } catch (_: IOException) {
                // Disk full or the cache cleared under us: the next change writes again.
            }
        }
    }
}

/** The palette key rules (B.6), pure. */
internal object PaletteKeys {
    /** "stremio:series:tt123:1:2" -> "series:tt123"; "stremio:movie:tt1" -> "movie:tt1"; else the url. */
    fun keyFor(url: String): String {
        val (type, id) = Stremio.parseKey(url) ?: return url
        return "$type:${Stremio.showIdOf(id)}"
    }
}

/** What the disk file keeps for one title: the two swatches, not the roles (B.2 step 5). */
internal class PaletteRecord(
    val key: String,
    val urlHash: String,
    val fromPoster: Boolean,
    val dominant: FloatArray,
    val dominantShare: Float,
    val vivid: FloatArray,
    val vividShare: Float,
    val neutral: Boolean,
    val savedAt: Long,
) {
    fun palette(): ArtPalette = ArtPalette.fromSwatches(
        key, dominant, dominantShare, vivid, vividShare, neutral,
        if (fromPoster) ArtPalette.Source.POSTER else ArtPalette.Source.BACKDROP,
    )

    override fun equals(other: Any?): Boolean = other is PaletteRecord &&
        key == other.key && urlHash == other.urlHash && fromPoster == other.fromPoster &&
        dominant.contentEquals(other.dominant) && dominantShare == other.dominantShare &&
        vivid.contentEquals(other.vivid) && vividShare == other.vividShare &&
        neutral == other.neutral && savedAt == other.savedAt

    override fun hashCode(): Int = key.hashCode() * 31 + savedAt.hashCode()
}

/**
 * The disk format, `palettes-v1.tsv` (B.6), pure so it is tested on the JVM. One line per title,
 * tab-separated: key, url-hash, fromPoster (0/1), dominant L a b share, vivid L a b share, neutral
 * (0/1), savedAt (epoch ms). A new algorithm bumps the file name (-v2) and starts again.
 */
internal object PaletteLine {

    const val MAX_LINES = 2_000
    private const val FIELDS = 13

    fun hashOf(url: String): String = Integer.toHexString(url.hashCode())

    /** A key the line format can hold (no tab or line break). */
    fun storable(key: String): Boolean = key.isNotEmpty() && key.none { it == '\t' || it == '\n' || it == '\r' }

    fun encode(r: PaletteRecord): String = buildString {
        append(r.key).append('\t')
        append(r.urlHash).append('\t')
        append(if (r.fromPoster) '1' else '0').append('\t')
        for (v in r.dominant) append(v.toString()).append('\t')
        append(r.dominantShare.toString()).append('\t')
        for (v in r.vivid) append(v.toString()).append('\t')
        append(r.vividShare.toString()).append('\t')
        append(if (r.neutral) '1' else '0').append('\t')
        append(r.savedAt.toString())
    }

    /** One line back; null when it is corrupt (wrong field count, a bad number). */
    fun decode(line: String): PaletteRecord? {
        val f = line.split('\t')
        if (f.size != FIELDS) return null
        if (!storable(f[0])) return null
        fun num(i: Int): Float? = f[i].toFloatOrNull()?.takeIf { it.isFinite() }
        fun flag(i: Int): Boolean? = when (f[i]) {
            "1" -> true
            "0" -> false
            else -> null
        }
        val fromPoster = flag(2) ?: return null
        val d = floatArrayOf(num(3) ?: return null, num(4) ?: return null, num(5) ?: return null)
        val ds = num(6) ?: return null
        val v = floatArrayOf(num(7) ?: return null, num(8) ?: return null, num(9) ?: return null)
        val vs = num(10) ?: return null
        val neutral = flag(11) ?: return null
        val at = f[12].toLongOrNull() ?: return null
        return PaletteRecord(f[0], f[1], fromPoster, d, ds, v, vs, neutral, at)
    }

    /** The newest [max] records, oldest first (the order they are written in). */
    fun cap(records: Collection<PaletteRecord>, max: Int = MAX_LINES): List<PaletteRecord> {
        val sorted = records.sortedBy { it.savedAt }
        return if (sorted.size <= max) sorted else sorted.subList(sorted.size - max, sorted.size)
    }

    /** Every good line of [file] (corrupt ones skipped; a later line for the same key wins), capped. */
    fun readAll(file: File): List<PaletteRecord> {
        if (!file.isFile) return emptyList()
        val byKey = LinkedHashMap<String, PaletteRecord>()
        file.forEachLine(Charsets.UTF_8) { line ->
            decode(line)?.let { byKey[it.key] = it }
        }
        return cap(byKey.values)
    }

    /**
     * Writes [records] to [file] atomically: a temp file in the same folder, then
     * Files.move(REPLACE_EXISTING) (File.renameTo won't replace a file on Windows, CLAUDE.md).
     */
    fun writeAtomic(file: File, records: List<PaletteRecord>) {
        val dir = file.absoluteFile.parentFile ?: throw IOException("no folder for $file")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("can't create $dir")
        val tmp = File.createTempFile(file.name, ".tmp", dir)
        try {
            tmp.bufferedWriter(Charsets.UTF_8).use { w ->
                for (r in records) {
                    w.write(encode(r))
                    w.write("\n")
                }
            }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}

/** A small decode's pixels, row-major ARGB. */
internal class Pixels(val argb: IntArray, val width: Int, val height: Int)

/**
 * Small decodes of art that is ALREADY in Coil's memory or disk cache (AmbientColor.of's pattern):
 * networkCachePolicy DISABLED, memory and disk READ_ONLY, allowHardware(false), Scale.FILL,
 * Precision.EXACT. Never a fetch: null when the picture isn't cached.
 */
internal object ArtPixels {

    suspend fun cached(context: Context, url: String?, width: Int, height: Int): Pixels? {
        val u = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val app = context.applicationContext
        val request = ImageRequest.Builder(app).data(u)
            .size(width, height)
            .scale(Scale.FILL)
            .precision(Precision.EXACT)
            .allowHardware(false)
            .networkCachePolicy(CachePolicy.DISABLED)
            .memoryCachePolicy(CachePolicy.READ_ONLY)
            .diskCachePolicy(CachePolicy.READ_ONLY)
            .build()
        val bmp = try {
            (app.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        return withContext(Dispatchers.Default) { pixelsOf(bmp, width, height) }
    }

    private fun pixelsOf(src: Bitmap, width: Int, height: Int): Pixels? {
        if (src.isRecycled || src.width <= 0 || src.height <= 0) return null
        return try {
            var b = src
            if (b.config == Bitmap.Config.HARDWARE) b = b.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            // A memory-cache hit can be bigger than asked for: bring it to about the asked area.
            val area = width * height
            if (b.width * b.height > area * 2) {
                val s = sqrt(area.toDouble() / (b.width * b.height))
                b = Bitmap.createScaledBitmap(b, max(1, (b.width * s).roundToInt()), max(1, (b.height * s).roundToInt()), true)
            }
            val out = IntArray(b.width * b.height)
            b.getPixels(out, 0, b.width, 0, 0, b.width, b.height)
            Pixels(out, b.width, b.height)
        } catch (_: Exception) {
            null
        }
    }
}
