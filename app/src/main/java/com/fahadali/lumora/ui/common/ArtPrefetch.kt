package com.fahadali.lumora.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.LruCache
import coil3.BitmapImage
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.network.HttpException
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.fahadali.lumora.data.stremio.TitleArt as StremioArt

/**
 * Warms Coil's caches with a title's logo and backdrop before a page asks for them, so the logo is
 * there with the page's first frame instead of replacing the text title seconds later.
 *
 *  - [logo]: into the memory cache, requested exactly like [LogoView] does (same data,
 *    allowHardware(false), no size, no transformations), so LogoView's own load (and the details
 *    page's check) hits the same memory-cache key and answers at once. Small files, few of them
 *    (hero, Continue watching, the title just tapped): fetched right away.
 *  - [backdrop], [cardLogo] and [poster]: to the disk cache only (decoded tiny). The page's own load
 *    then skips the network. Dozens of full-size bitmaps held in memory would push the posters out.
 *    Queued, at most [PARALLEL] at a time: artwork has [LumoraApp]'s own connection budget to one host,
 *    and speculative warm-ups may only ever use a small part of it, so a logo the user is waiting for
 *    always finds a free slot. [urgent] work (the title just tapped, the hero on screen) skips the queue.
 *
 * Every url is asked for at most once per process (bounded) unless it fell out of memory; titles
 * without a logo (MetaHub 404s) are remembered and not asked again; IPTV titles have no art here
 * (TitleArt gives null) and cost nothing. Never blocks: all fire-and-forget except [awaitLogos].
 */
object ArtPrefetch {

    /**
     * Speculative warm-ups in flight, in two lanes. There used to be ONE queue, 3 wide, for
     * everything: Home queued up to 60 posters and 10 hero backdrops (~200 KB each) at startup, and
     * each card's LOGO joined the back of that line - on a weak connection about ten seconds before
     * the first card logo was even asked for, so tapping a title then found its logo cold.
     * Logos (10-40 KB, the thing the user actually watches arrive) get their own lane; posters and
     * backdrops get theirs. 4 + 2 of LumoraApp's 12 artwork slots to one host: 6 always stay free for
     * what is on screen and for urgent work.
     */
    private const val LOGO_PARALLEL = 4
    private const val PARALLEL = 2
    private const val REMEMBER = 512
    private const val DISK_SIZE_PX = 64
    private const val METERED_CHECK_MS = 30_000L

    /** Decoded logos kept in memory (bytes); see [decoded]. */
    private const val DECODED_LOGO_BYTES = 24 * 1024 * 1024
    /**
     * The most a logo is drawn at (the details title: 480dp x 96dp unfolded, ~1350 x 270 px). TMDB's
     * "original" logos run to 3973 x 1281 px - 19 MB decoded - which took up to ~0.5 s to decode
     * even from disk, made the halo blur crawl, and pushed a screenful of posters out of memory.
     */
    private const val LOGO_MAX_W = 1280
    private const val LOGO_MAX_H = 480

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Decoded logos, url -> bitmap. Ours rather than the image loader's memory cache: logos are
     * decoded at a fixed size now, the loader's key for a sized request isn't one we can build to
     * look it up, and this lookup is exact and synchronous - usable before a frame is drawn.
     */
    private val decoded = object : LruCache<String, Bitmap>(DECODED_LOGO_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** THE way every logo is asked for (cards, hero, details, player cover): one size, one look-up. */
    fun logoRequest(context: Context, url: String): ImageRequest.Builder =
        ImageRequest.Builder(context).data(url)
            .size(LOGO_MAX_W, LOGO_MAX_H)
            .scale(coil3.size.Scale.FIT)
            .precision(coil3.size.Precision.INEXACT)
            // Drawn and read (luminance, halo) on a software canvas.
            .allowHardware(false)
            // Kept in [decoded]; the file itself stays in the disk cache as before.
            .memoryCachePolicy(CachePolicy.DISABLED)

    /** A logo just decoded somewhere: keep it for everyone else. */
    fun remember(url: String, bitmap: Bitmap) {
        decoded.put(url, bitmap)
    }
    private val gate = Semaphore(PARALLEL)
    private val logoGate = Semaphore(LOGO_PARALLEL)
    private val lock = Any()

    /** Urls already sent to (at least) the disk cache this process. */
    private val requested = LruCache<String, Boolean>(REMEMBER)

    /** Urls that failed for good (no logo for this title): not asked again this process. */
    private val missing = LruCache<String, Boolean>(REMEMBER)

    /** Memory warm-ups in flight (what [awaitLogos] waits for). */
    private val pending = HashMap<String, Job>()

    /**
     * Disk warm-ups still waiting for a [gate] permit. An urgent ask for one of them (the title was
     * just tapped) starts it at once instead of leaving it behind dozens of row cards.
     */
    private val queued = HashSet<String>()

    private var metered = false
    private var meteredAt = 0L

    /**
     * A title's logo into the memory cache, ready for LogoView. Null / blank: nothing.
     * [urgent]: it is on screen or about to be (the hero, the title just tapped) — straight out,
     * ahead of the speculative queue. Otherwise it waits its turn with the other warm-ups.
     */
    fun logo(context: Context, url: String?, urgent: Boolean = false) {
        if (url.isNullOrBlank()) return
        val app = context.applicationContext
        if (inMemory(app, url)) return
        synchronized(lock) {
            if (missing.get(url) != null || pending.containsKey(url)) return
            requested.put(url, true)
        }
        val job = scope.launch {
            // Loaded by the page itself meanwhile: nothing to do.
            if (inMemory(app, url)) return@launch
            val request = logoRequest(app, url).build()
            val result = if (urgent) app.imageLoader.execute(request) else logoGate.withPermit {
                // Loaded while it waited for its turn.
                if (inMemory(app, url)) return@launch
                app.imageLoader.execute(request)
            }
            if (result is ErrorResult) failed(url, result.throwable)
            (result as? coil3.request.SuccessResult)?.image
                ?.let { runCatching { it.toBitmap() }.getOrNull() }?.let { remember(url, it) }
        }
        synchronized(lock) { pending[url] = job }
        // Runs at once if the job already finished (it's on another thread).
        job.invokeOnCompletion { synchronized(lock) { pending.remove(url, job) } }
    }

    /**
     * A wide backdrop to the disk cache (the details page / player cover / hero load it at their own
     * size). [urgent]: the title was just tapped, skip the queue.
     */
    fun backdrop(context: Context, url: String?, urgent: Boolean = false) = toDisk(context, url, urgent, lane = gate)

    /** A row card's poster to the disk cache: speculative, so it waits its turn. */
    fun poster(context: Context, url: String?) = toDisk(context, url, urgent = false, lane = gate)

    /**
     * A row card's title logo to the disk cache while the user browses, so opening it shows the logo
     * at once instead of the text title first. Logos only: a backdrop is ~200 KB, and warming one per
     * card ate the connection, so the hero's own artwork turned up late (Fahad, 2026-10-19). The
     * backdrop of a title is fetched when it is actually wanted — on the tap ([forItem] urgent), for
     * the hero, and for Continue watching.
     */
    fun card(context: Context, channelUrl: String?) = cardLogo(context, channelUrl)

    /**
     * A title's logo to the disk cache only: a Home row card (for the details page it may open) or a
     * hero item further along (decoded from disk when its turn comes). Cheap (10-40 KB) but
     * speculative: skipped on metered networks.
     */
    fun cardLogo(context: Context, channelUrl: String?) {
        val url = StremioArt.logo(channelUrl) ?: return
        if (isMetered(context)) return
        toDisk(context, url, urgent = false, lane = logoGate)
    }

    /** Logo (memory) + backdrop (disk) of a title / episode url (a Stremio key; IPTV has neither). */
    fun forItem(
        context: Context,
        channelUrl: String?,
        metaLogo: String? = null,
        metaBackground: String? = null,
        urgent: Boolean = false,
    ) {
        logo(context, StremioArt.logo(channelUrl, metaLogo), urgent)
        backdrop(context, StremioArt.backdrop(channelUrl, metaBackground), urgent)
    }

    /**
     * Starts [logo] for each of [urls] and waits until every one is in memory or has failed.
     * Cancellable; callers cap it with a timeout.
     */
    suspend fun awaitLogos(context: Context, urls: List<String>) {
        urls.forEach { logo(context, it, urgent = true) }
        val jobs = synchronized(lock) { urls.mapNotNull { pending[it] } }
        jobs.joinAll()
    }

    /** The decoded logo if it is in memory right now (synchronous: usable before a frame is drawn). */
    fun memoryBitmap(context: Context, url: String?): Bitmap? = url?.let { decoded.get(it) }

    /**
     * The decoded logo for [url], waiting for the fetch that is ALREADY running when there is one.
     * Tapping a title starts that fetch (Navigator, urgent); the details page used to start a second,
     * identical one beside it, and the image loader doesn't merge the two. Null: no logo.
     */
    suspend fun awaitLogo(context: Context, url: String): Bitmap? {
        val app = context.applicationContext
        memoryBitmap(app, url)?.let { trace("logo $url: memory"); return it }
        if (synchronized(lock) { missing.get(url) != null }) { trace("logo $url: known missing"); return null }
        val running = synchronized(lock) { pending[url] }
        if (running != null) {
            val t = android.os.SystemClock.uptimeMillis()
            running.join()
            memoryBitmap(app, url)?.let {
                trace("logo $url: joined the tap's fetch, +${android.os.SystemClock.uptimeMillis() - t}ms")
                return it
            }
        }
        val t = android.os.SystemClock.uptimeMillis()
        val result = app.imageLoader.execute(logoRequest(app, url).build())
        if (result is ErrorResult) {
            failed(url, result.throwable)
            trace("logo $url: failed (${result.throwable.javaClass.simpleName})")
            return null
        }
        val ok = result as? coil3.request.SuccessResult
        val bmp = ok?.image?.let { runCatching { it.toBitmap() }.getOrNull() }
        trace("logo $url: ${ok?.dataSource}, +${android.os.SystemClock.uptimeMillis() - t}ms, ${bmp?.width}x${bmp?.height}")
        bmp?.let { remember(url, it) }
        return bmp
    }

    /** Debug builds: the artwork timeline, in the same stream as the pages (`adb logcat -s Lumora-Perf`). */
    fun trace(message: String) = com.fahadali.lumora.data.PerfLog.log(message)

    /** Whether the logo for [url] is decoded and ready right now. */
    fun inMemory(context: Context, url: String?): Boolean = url != null && decoded.get(url) != null

    private fun toDisk(context: Context, url: String?, urgent: Boolean, lane: Semaphore) {
        if (url.isNullOrBlank()) return
        synchronized(lock) {
            if (missing.get(url) != null) return
            // Asked for already (done, running, or queued). Still queued and now urgent: start it now;
            // the queued one then finds it gone from [queued] and skips.
            if (requested.get(url) != null && !(urgent && queued.remove(url))) return
            requested.put(url, true)
            if (!urgent) queued.add(url)
        }
        val app = context.applicationContext
        val request = ImageRequest.Builder(app).data(url)
            // Only the file matters (the disk cache keeps the original): decode tiny, keep no bitmap.
            .memoryCachePolicy(CachePolicy.DISABLED)
            .size(DISK_SIZE_PX)
            .build()
        scope.launch {
            val result = if (urgent) app.imageLoader.execute(request)
            else lane.withPermit {
                // Taken over by an urgent ask while it waited: nothing left to do.
                if (!synchronized(lock) { queued.remove(url) }) return@launch
                app.imageLoader.execute(request)
            }
            if (result is ErrorResult) failed(url, result.throwable)
        }
    }

    private fun failed(url: String, error: Throwable) {
        // No connection, a timeout or a server hiccup (5xx, 408, 429): may work later. Anything else
        // (a 404: the title has no logo; an image that doesn't decode) is final for this process.
        val retry = error is java.io.IOException ||
            (error is HttpException && error.response.code.let { it >= 500 || it == 408 || it == 429 })
        synchronized(lock) {
            if (retry) requested.remove(url) else missing.put(url, true)
        }
    }

    /** Checked at most every [METERED_CHECK_MS] (called on every card bind). */
    private fun isMetered(context: Context): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (meteredAt == 0L || now - meteredAt > METERED_CHECK_MS) {
            metered = runCatching {
                context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true
            }.getOrDefault(false)
            meteredAt = now
        }
        return metered
    }
}
