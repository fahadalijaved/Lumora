package com.fahadali.lumora.ui.lumen.moments

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.ui.common.Motion
import java.lang.ref.WeakReference

/**
 * One muted trailer in YouTube's official IFrame player (docs/DESIGN_IDENTITY.md "As built" F.4,
 * G.6): a FrameLayout holding the one WebView. ExoPlayer can't play YouTube, and pulling stream
 * URLs out of it is against YouTube's terms, so this is the only inline trailer player.
 *
 * - The page is res/raw/lumora_yt_player.html, loaded with the base `https://com.fahadali.lumora`
 *   (YouTube now requires a Referer: without it the embed answers error 152 / 153).
 * - Every navigation out of the frame is blocked, except YouTube's embed and its CDNs; no new windows.
 * - Reveal: the WebView stays at alpha 0 until YouTube reports PLAYING plus 800 ms, so its own
 *   loading spinner, title and logo never show; then it fades in over 400 ms on DECELERATE.
 * - Failure: an onError, or no PLAYING within 8 s, is [State.FAILED], and the id is not tried again
 *   this session (MomentPolicy.markFailed).
 * - Nothing of ours is drawn over the video (YouTube's terms): this view has no background,
 *   foreground or overlay of its own, and touches inside it go to the player. It refuses to play
 *   below 200 x 200 px.
 * - It never takes focus and never sees Back (FOCUS_BLOCK_DESCENDANTS, not focusable).
 *
 * Moments owns the instances (one per activity, moved between hosts) and sets [onState]; a page
 * that got this clip from Moments.stage reads [state], [positionMs] and [muted] and calls
 * [setMuted], but leaves [onState] to Moments.
 */
@SuppressLint("ViewConstructor")
class TrailerClip(context: Context) : FrameLayout(context) {

    enum class State { LOADING, PLAYING, PAUSED, ENDED, FAILED }

    /** Called on the main thread on every change of [state] (not for [stop], which is silent). */
    var onState: ((State) -> Unit)? = null

    /** What the clip is doing; ENDED before the first [play] and after [stop]. */
    var state: State = State.ENDED
        private set

    /** The trailer loaded now (null after [stop]). */
    var ytId: String? = null
        private set

    /** Whether the sound is off (it always starts muted for the stage and Moments). */
    var muted: Boolean = true
        private set

    /** The position from the last poll (every 1 s while playing), in ms. */
    val positionMs: Long get() = lastPositionMs

    /** The trailer's length from onReady (s); 0 when YouTube didn't say. */
    var durationS: Double = 0.0
        private set

    private val web: WebView
    private val main = Handler(Looper.getMainLooper())

    /** Bumped by every load and stop: answers from an older page are dropped. */
    private var gen = 0
    private var lastPositionMs = 0L
    private var wantPlaying = false
    private var played = false
    private var revealed = false
    private var revealPending = false
    private var destroyed = false
    private var loadStartedAt = 0L

    private val timeout = Runnable { fail("no PLAYING in ${TIMEOUT_MS}ms", mark = false) }
    private val reveal = Runnable { revealNow() }
    private val poll = object : Runnable {
        override fun run() {
            readPosition()
            if (state == State.PLAYING && !destroyed) main.postDelayed(this, POLL_MS)
        }
    }

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = true
        contentDescription = context.getString(R.string.lumora_moment_playing)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        web = buildWebView(context)
        web.alpha = 0f
        addView(web, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView(context: Context): WebView = WebView(context).apply {
        isFocusable = false
        isFocusableInTouchMode = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        isHapticFeedbackEnabled = false
        isLongClickable = false
        setOnLongClickListener { true } // no text-selection or link menus over the video
        setBackgroundColor(Color.TRANSPARENT)
        settings.apply {
            javaScriptEnabled = true
            mediaPlaybackRequiresUserGesture = false
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            loadWithOverviewMode = false
            useWideViewPort = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !allowed(request.url)

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                !allowed(Uri.parse(url))
        }
        webChromeClient = object : WebChromeClient() {
            // The grey "play" picture WebView shows for a video with no poster: never ours to show.
            override fun getDefaultVideoPoster(): Bitmap? = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
    }

    /**
     * Plays [ytId], muted unless [muted] is false: from [startS] (s) or the start, to [endS] (s) or
     * the end. [fromFraction]: start at that fraction of the trailer once YouTube gives its length
     * (20 s in when it doesn't), and [lengthS]: stop that many seconds after the start (Moments:
     * 0.30 and 6). Loads a fresh page each time (the IFrame API is in the WebView's HTTP cache).
     */
    fun play(
        ytId: String,
        startS: Int?,
        endS: Int?,
        fromFraction: Float? = null,
        muted: Boolean = true,
        lengthS: Int? = null,
    ) {
        if (destroyed) return
        val id = ytId.trim()
        resetLoad()
        this.ytId = id
        this.muted = muted
        wantPlaying = true
        durationS = 0.0
        lastPositionMs = (startS ?: 0).coerceAtLeast(0) * 1000L
        loadStartedAt = SystemClock.elapsedRealtime()
        if (!ID.matches(id)) {
            fail("bad id", mark = true)
            return
        }
        if (isLaidOut && tooSmall(width, height)) {
            refuseSmall(width, height)
            return
        }
        setState(State.LOADING)
        val html = template(context)
            .replace("__ID__", id)
            .replace("__START__", (startS?.coerceAtLeast(0) ?: -1).toString())
            .replace("__END__", (endS?.takeIf { it > 0 } ?: -1).toString())
            .replace("__FRACTION__", (fromFraction?.coerceIn(0f, 0.95f) ?: -1f).toString())
            .replace("__LENGTH__", (lengthS?.takeIf { it > 0 } ?: -1).toString())
            .replace("__MUTED__", if (muted) "1" else "0")
        // A new bridge per page (it takes effect on the next load): a late call from the old page
        // carries the old generation and is dropped.
        web.removeJavascriptInterface(BRIDGE)
        web.addJavascriptInterface(Bridge(this, gen), BRIDGE)
        web.loadDataWithBaseURL(BASE_URL, html, "text/html", "utf-8", null)
        main.postDelayed(timeout, TIMEOUT_MS)
    }

    /** Pauses (it stays paused even if YouTube starts it late). */
    fun pause() {
        if (destroyed) return
        wantPlaying = false
        cancelReveal()
        main.removeCallbacks(poll)
        readPosition()
        js("pause()")
        if (state == State.PLAYING) setState(State.PAUSED)
    }

    /** Plays on after [pause]; nothing after an end, a failure or [stop]. */
    fun resume() {
        if (destroyed || state == State.ENDED || state == State.FAILED) return
        wantPlaying = true
        js("play()")
    }

    /** Stops and empties the page (frees the video decoder). Silent: [onState] is not called. */
    fun stop() {
        if (destroyed) return
        resetLoad()
        wantPlaying = false
        ytId = null
        state = State.ENDED
        web.stopLoading()
        web.loadUrl("about:blank")
    }

    /** Sound off ([on] true) or on, for what plays now. */
    fun setMuted(on: Boolean) {
        muted = on
        if (!destroyed) js(if (on) "mute()" else "unmute()")
    }

    /** Seeks to [ms] (the stage's restart from the beginning). */
    internal fun seekTo(ms: Long) {
        lastPositionMs = ms.coerceAtLeast(0L)
        js("seek(" + (lastPositionMs / 1000.0) + ")")
    }

    /** Frees the WebView for good (Moments, on the activity's ON_DESTROY). */
    internal fun destroy() {
        if (destroyed) return
        resetLoad()
        destroyed = true
        onState = null
        state = State.ENDED
        (parent as? ViewGroup)?.removeView(this)
        web.stopLoading()
        web.loadUrl("about:blank")
        web.removeJavascriptInterface(BRIDGE)
        web.webChromeClient = null
        removeView(web)
        web.removeAllViews()
        web.destroy()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (tooSmall(w, h) && (state == State.LOADING || state == State.PLAYING || state == State.PAUSED)) refuseSmall(w, h)
    }

    // ---- From the page (through Bridge, on the main thread) ----

    private fun jsReady(g: Int, duration: Double) {
        if (g != gen || destroyed) return
        if (duration > 0 && !duration.isNaN()) durationS = duration
        log("ready ${"%.0f".format(java.util.Locale.US, durationS)}s")
    }

    private fun jsState(g: Int, s: Int) {
        if (g != gen || destroyed) return
        when (s) {
            YT_PLAYING -> {
                main.removeCallbacks(timeout)
                if (!wantPlaying) {
                    js("pause()")
                    if (played) setState(State.PAUSED)
                    return
                }
                if (!played) log("playing")
                played = true
                if (!revealed && !revealPending) {
                    revealPending = true
                    main.postDelayed(reveal, REVEAL_DELAY_MS)
                }
                main.removeCallbacks(poll)
                main.postDelayed(poll, POLL_MS)
                setState(State.PLAYING)
            }
            YT_PAUSED -> {
                cancelReveal()
                main.removeCallbacks(poll)
                if (played) setState(State.PAUSED)
            }
            YT_ENDED -> {
                cancelReveal()
                main.removeCallbacks(poll)
                main.removeCallbacks(timeout)
                readPosition()
                setState(State.ENDED)
            }
            // Buffering before the reveal: YouTube's spinner would show, so the reveal waits for PLAYING again.
            YT_BUFFERING -> cancelReveal()
            else -> Unit // unstarted, cued
        }
    }

    private fun jsError(g: Int, code: Int) {
        if (g != gen || destroyed) return
        fail("error $code", mark = true)
    }

    // ---- Inside ----

    private fun revealNow() {
        revealPending = false
        if (destroyed || state != State.PLAYING || revealed) return
        revealed = true
        log("shown")
        web.animate().cancel()
        web.animate().alpha(1f).setDuration(REVEAL_FADE_MS).setInterpolator(Motion.DECELERATE).start()
    }

    private fun cancelReveal() {
        if (!revealPending) return
        revealPending = false
        main.removeCallbacks(reveal)
    }

    private fun resetLoad() {
        gen++
        main.removeCallbacks(timeout)
        main.removeCallbacks(poll)
        cancelReveal()
        played = false
        revealed = false
        web.animate().cancel()
        web.alpha = 0f
    }

    private fun fail(why: String, mark: Boolean) {
        if (destroyed || state == State.FAILED) return
        val id = ytId
        log("failed: $why")
        if (mark && id != null) MomentPolicy.markFailed(id)
        resetLoad()
        wantPlaying = false
        web.stopLoading()
        web.loadUrl("about:blank")
        setState(State.FAILED)
    }

    /** YouTube's terms: the player is at least 200 x 200 px. Smaller is refused (not marked failed). */
    private fun refuseSmall(w: Int, h: Int) {
        if (BuildConfig.DEBUG) Log.e(TAG, "TrailerClip refused: ${w}x$h px is under the ${MIN_PX}px minimum")
        fail("too small ${w}x$h", mark = false)
    }

    private fun readPosition() {
        if (destroyed || !played) return
        val g = gen
        web.evaluateJavascript("getCurrentTime()") { r ->
            if (g != gen || destroyed) return@evaluateJavascript
            val s = r?.toDoubleOrNull() ?: return@evaluateJavascript
            if (s >= 0 && !s.isNaN()) lastPositionMs = (s * 1000).toLong()
        }
    }

    private fun js(call: String) {
        if (destroyed) return
        web.evaluateJavascript("if (typeof $FN_GUARD === 'function') { $call }", null)
    }

    private fun setState(s: State) {
        if (state == s) return
        state = s
        onState?.invoke(s)
    }

    private fun log(what: String) {
        val ms = if (loadStartedAt == 0L) 0 else SystemClock.elapsedRealtime() - loadStartedAt
        PerfLog.log("moment clip ${ytId ?: "-"} $what +${ms}ms")
    }

    /** The bridge the page calls (named Lumora); only these three methods are exposed. */
    private class Bridge(clip: TrailerClip, private val gen: Int) {
        private val ref = WeakReference(clip)
        private val main = Handler(Looper.getMainLooper())

        @JavascriptInterface
        fun onReady(durationSeconds: Double) {
            main.post { ref.get()?.jsReady(gen, durationSeconds) }
        }

        @JavascriptInterface
        fun onState(state: Int) {
            main.post { ref.get()?.jsState(gen, state) }
        }

        @JavascriptInterface
        fun onError(code: Int) {
            main.post { ref.get()?.jsError(gen, code) }
        }
    }

    companion object {
        private const val TAG = "TrailerClip"

        /** The page's origin: YouTube's Referer and the player's origin / widget_referrer. */
        const val BASE_URL = "https://com.fahadali.lumora"
        private const val BRIDGE = "Lumora"

        /** YouTube's terms: the player is at least 200 x 200 px. */
        const val MIN_PX = 200

        const val TIMEOUT_MS = 8_000L
        const val REVEAL_DELAY_MS = 800L
        const val REVEAL_FADE_MS = 400L
        private const val POLL_MS = 1_000L

        // YT.PlayerState
        private const val YT_ENDED = 0
        private const val YT_PLAYING = 1
        private const val YT_PAUSED = 2
        private const val YT_BUFFERING = 3

        /** A function the page defines: calls before the page has loaded do nothing. */
        private const val FN_GUARD = "getCurrentTime"

        /** A YouTube video id (11 characters today; a little room either side). Nothing else goes into the page. */
        private val ID = Regex("^[A-Za-z0-9_-]{6,20}$")

        @Volatile
        private var html: String? = null

        private fun template(context: Context): String =
            html ?: context.resources.openRawResource(R.raw.lumora_yt_player).bufferedReader().use { it.readText() }
                .also { html = it }

        internal fun tooSmall(w: Int, h: Int): Boolean = w in 1 until MIN_PX || h in 1 until MIN_PX

        /**
         * Navigations the frame may make: YouTube's embed and its CDNs (the player, thumbnails and
         * the video). Everything else (the YouTube logo, "Watch on YouTube", ads' landing pages) is
         * blocked and nothing opens.
         */
        internal fun allowed(url: Uri?): Boolean {
            if (url == null) return false
            val scheme = url.scheme?.lowercase()
            if (scheme == "about" || scheme == "data") return true
            if (scheme != "https") return false
            val host = url.host?.lowercase() ?: return false
            val path = url.path.orEmpty()
            return when {
                host == "www.youtube.com" || host == "youtube.com" || host == "m.youtube.com" ->
                    path.startsWith("/embed/") || path == "/iframe_api" || path.startsWith("/s/player/")
                host == "www.youtube-nocookie.com" || host == "youtube-nocookie.com" -> true
                host == "ytimg.com" || host.endsWith(".ytimg.com") -> true
                host.endsWith(".googlevideo.com") -> true
                else -> false
            }
        }
    }
}
