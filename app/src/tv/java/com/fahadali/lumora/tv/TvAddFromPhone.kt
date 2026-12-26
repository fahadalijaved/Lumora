package com.fahadali.lumora.tv

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.xtream.XtreamClient
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.IOException
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * R3-16 (T20): add an IPTV playlist from the phone instead of typing a login with the remote
 * (NuvioTV's QR set-up, as an idea). The TV opens a one-time page on the home Wi-Fi: a QR code that
 * opens it on the phone, and the address plus a 6-character code for typing it by hand. The phone
 * fills in an Xtream login or an M3U link there and sends it; the TV looks at the server first (as
 * the typed forms do), saves it the same way (repo.addXtream / addPlaylist, setEpgOverride,
 * RefreshScheduler.refreshNow, and it becomes the playlist in use), says "Added <name>" and closes.
 *
 * The page lives only while this panel is up: Cancel, Back, the TV going to sleep or another app
 * (onStop), ten minutes, five wrong codes or a playlist received all close it, and the port with it.
 * No new dependency: a plain ServerSocket on a random port, on all addresses, and the 128-bit token
 * in the QR code's path is what keeps the rest of the network out ([TvPhoneForm]). The phone app
 * isn't involved: any browser opens the page.
 */
object TvAddFromPhone {
    /**
     * [onAdded]: a playlist came and was saved (the panel has closed): its id. [onTyped]: the user
     * would rather type it with the remote: [TvPhoneForm.KIND_XTREAM], [TvPhoneForm.KIND_M3U], or
     * null for the choice of typed forms.
     */
    fun show(activity: ComponentActivity, onAdded: (Long) -> Unit, onTyped: (String?) -> Unit) {
        PhonePage(activity, onAdded, onTyped).open()
    }

    /**
     * The same page for one link: an addon, a plugin repository. Nobody types those with a remote. [title] and [steps] are the
     * TV's words, [pageTitle], [pageLead] and [field] the phone's. [take] tries it: the name of what was added, or why not
     * (said on the phone, which can send another). [onTyped]: typed after all.
     */
    class LinkAsk(val title: String, val steps: String, val pageTitle: String, val pageLead: String, val field: String, val photo: Boolean = false, val take: suspend (String) -> Result<String>)

    fun link(activity: ComponentActivity, ask: LinkAsk, onAdded: () -> Unit, onTyped: () -> Unit) {
        PhonePage(activity, { onAdded() }, { onTyped() }, ask).open()
    }
}

private class PhonePage(
    private val act: ComponentActivity,
    private val onAdded: (Long) -> Unit,
    private val onTyped: (String?) -> Unit,
    /** A link is asked for, not a playlist. */
    private val ask: TvAddFromPhone.LinkAsk? = null,
) {
    private enum class State { STARTING, READY, NO_NETWORK, CLOSED, ADDED }

    private val ctx: Context = act
    private val app = act.app
    private val main = Handler(Looper.getMainLooper())
    private val copy = pageCopy(act.applicationContext, ask)

    private var state = State.STARTING
    /** False once the panel is closing: the server's threads check it before saving anything. */
    @Volatile private var alive = true
    /** Bumped by Start again: what the old server says is dropped. */
    @Volatile private var session = 0
    private var server: PhoneServer? = null
    private var token = ""
    private var port = 0
    private val jobs = ArrayList<Job>()
    /** A playlist that came in, and its name (the panel closes on its own after "Added"). */
    private var added: Pair<Long, String>? = null

    private val stopWatch = LifecycleEventObserver { _, event ->
        // The TV went to sleep, Home, another app: the page closes with the panel.
        if (event == Lifecycle.Event.ON_STOP) close(animated = false)
    }

    // ── Views ──

    private val root = FrameLayout(ctx).apply {
        // Opaque: the screen behind isn't drawn while this is up (TvOverlay.hideBehind).
        setBackgroundColor(TvLight.deep)
        clipChildren = false
        isClickable = true
        // No screensaver while the phone is being filled in (it would stop the activity, and the page).
        keepScreenOn = true
    }
    /** The words and the QR code side by side, the buttons under both (three pills need the width). */
    private val body = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    private val row = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    private val steps = ctx.tvText(17f, TvColors.TEXT2, lines = 4).apply { setLineSpacing(ctx.dp(6).toFloat(), 1f) }
    private val orLine = ctx.tvText(15f, TvColors.TEXT2, lines = 2).apply { setText(R.string.tv_r3_shell_phone_or) }
    private val addressPill = pill(20f, letterSpacing = 0f)
    private val codeLabel = ctx.tvText(15f, TvColors.TEXT2).apply { setText(R.string.tv_r3_shell_phone_code) }
    private val codePill = pill(30f, letterSpacing = 0.3f)
    private val codeRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val wifiLine = ctx.tvText(15f, TvColors.TEXT2, lines = 2).apply {
        setText(R.string.tv_r3_shell_phone_same_wifi)
        val d = ContextCompat.getDrawable(ctx, R.drawable.tv_ic_wifi)?.mutate()
        d?.setBounds(0, 0, ctx.dp(20), ctx.dp(20))
        setCompoundDrawablesRelative(d, null, null, null)
        compoundDrawablePadding = ctx.dp(10)
        compoundDrawableTintList = ColorStateList.valueOf(TvColors.TEXT2)
    }
    private val status = ctx.tvText(16f, TvColors.TEXT, lines = 2)
    private val typed = ctx.tvPill(ctx.getString(R.string.tv_r3_shell_phone_type), R.drawable.tv_ic_keyboard)
    private val xtream = ctx.tvPill(ctx.getString(R.string.tv_r3_shell_page_tab_xtream), R.drawable.ic_source_iptv)
    private val m3u = ctx.tvPill(ctx.getString(R.string.source_m3u_link), R.drawable.tv_ic_list)
    private val again = ctx.tvPill(ctx.getString(R.string.tv_r3_shell_phone_again), R.drawable.tv_ic_refresh)
    private val cancel = ctx.tvPill(ctx.getString(R.string.cancel))
    private val qrSize = ctx.dp(300)
    private val qrPad = ctx.dp(10)
    private val qrCard = FrameLayout(ctx)
    private val qrCardBg = GradientDrawable().apply { cornerRadius = ctx.dp(28).toFloat(); setColor(0xFFFFFFFF.toInt()) }
    private val qrImage = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER }
    private val qrIcon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; imageTintList = ColorStateList.valueOf(TvColors.TEXT2) }

    private val overlay = TvOverlay(act, root)

    private fun pill(size: Float, letterSpacing: Float): TextView = ctx.tvText(size, bold = true).apply {
        typeface = TV_HEAVY
        this.letterSpacing = letterSpacing
        gravity = Gravity.CENTER
        setPadding(ctx.dp(20), ctx.dp(10), ctx.dp(20), ctx.dp(10))
        background = TvLit(TvLight::card).apply { cornerRadius = ctx.dp(16).toFloat() }
    }

    fun open() {
        root.addView(body, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        // As wide as it is, never as wide as the buttons under it: with Cancel alone there the code was pushed off the screen.
        body.addView(row, LinearLayout.LayoutParams(-2, -2))
        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        column.addView(ctx.tvText(36f, bold = true, lines = 2).apply { text = ask?.title ?: act.getString(R.string.tv_r3_shell_phone_title); typeface = TV_HEAVY })
        column.addView(steps, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(18) })
        column.addView(orLine, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(22) })
        column.addView(addressPill, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(10) })
        codeRow.addView(codeLabel)
        codeRow.addView(codePill, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ctx.dp(14) })
        column.addView(codeRow, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(10) })
        column.addView(wifiLine, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(18) })
        column.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(12) })
        row.addView(column, LinearLayout.LayoutParams(ctx.dp(500), -2))

        qrCard.background = qrCardBg
        qrCard.addView(qrImage, FrameLayout.LayoutParams(-1, -1))
        qrCard.addView(qrIcon, FrameLayout.LayoutParams(ctx.dp(96), ctx.dp(96), Gravity.CENTER))
        row.addView(qrCard, LinearLayout.LayoutParams(qrSize, qrSize).apply { marginStart = ctx.dp(72) })
        body.addView(ctx.tvButtonRow(typed, xtream, m3u, again, cancel), LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(28) })

        // OK pressed twice on "From your phone": the second press lands here and mustn't leave.
        val openedAt = SystemClock.uptimeMillis()
        fun click(v: View, action: () -> Unit) = v.setOnClickListener { if (SystemClock.uptimeMillis() - openedAt >= CLICK_GUARD_MS) action() }
        click(typed) { close { onTyped(null) } }
        click(xtream) { close { onTyped(TvPhoneForm.KIND_XTREAM) } }
        click(m3u) { close { onTyped(TvPhoneForm.KIND_M3U) } }
        click(again) { start() }
        click(cancel) { close() }

        overlay.onBack = { close() }
        overlay.open()
        overlay.hideBehind()
        act.lifecycle.addObserver(stopWatch)
        // In by movement only: no fade of a full-screen layer.
        body.translationY = ctx.dp(24).toFloat()
        body.animate().translationY(0f).setDuration(240).setInterpolator(Motion.DECELERATE).start()
        start()
    }

    // ── The page's life ──

    /** A fresh page: new token, new code, new port (an old page on the phone can't reach it). */
    private fun start() {
        stopServer()
        jobs.forEach { it.cancel() }
        jobs.clear()
        val my = ++session
        val token = TvPhoneForm.newToken()
        val code = TvPhoneForm.newCode()
        val gate = TvPhoneForm.Gate(token, code)
        codePill.text = "······"
        addressPill.text = "http://…"
        qrImage.setImageDrawable(null)
        show(State.STARTING)
        jobs += act.lifecycleScope.launch {
            val t0 = PerfLog.now()
            // A server made just as the panel closed (this job cancelled) is stopped, never left listening.
            var made: PhoneServer? = null
            val srv = try {
                withContext(Dispatchers.IO) { PhoneServer(gate, copy, listener(my)).also { made = it; it.start() } }
            } catch (e: CancellationException) {
                made?.stop()
                throw e
            } catch (e: IOException) {
                Log.w(TAG, "phone page: couldn't open a port", e)
                show(State.CLOSED, ctx.getString(R.string.tv_r3_shell_phone_failed, e.message ?: e.javaClass.simpleName))
                return@launch
            }
            if (!alive || my != session) {
                srv.stop()
                return@launch
            }
            server = srv
            this@PhonePage.token = token
            port = srv.port
            codePill.text = code
            PerfLog.log("tv phone page: listening on :${srv.port} after ${PerfLog.now() - t0} ms")
            followAddress(my)
        }
        jobs += act.lifecycleScope.launch {
            delay(LIFETIME_MS)
            if (alive && my == session && state != State.ADDED) {
                stopServer()
                show(State.CLOSED, ctx.getString(R.string.tv_r3_shell_phone_closed_time))
            }
        }
    }

    /**
     * The TV's address on the home network, looked at again every few seconds: the QR code follows
     * it (Wi-Fi back on, a new address), and with none the page says it needs the same Wi-Fi.
     */
    private suspend fun followAddress(my: Int) {
        var shown: String? = UNSET
        while (alive && my == session && (state == State.STARTING || state == State.READY || state == State.NO_NETWORK)) {
            val ip = withContext(Dispatchers.IO) { lanAddress() }
            if (ip != shown) {
                shown = ip
                if (ip == null) {
                    show(State.NO_NETWORK)
                } else {
                    val t0 = PerfLog.now()
                    val px = qrSize - 2 * qrPad
                    val bitmap = withContext(Dispatchers.Default) { qrBitmap(TvPhoneForm.pageUrl(ip, port, token), px) }
                    if (!alive || my != session) return
                    qrImage.setImageDrawable(BitmapDrawable(ctx.resources, bitmap).apply { isFilterBitmap = false })
                    addressPill.text = TvPhoneForm.typedUrl(ip, port)
                    PerfLog.log("tv phone page: QR ${bitmap.width}px in ${PerfLog.now() - t0} ms")
                    if (state != State.READY) show(State.READY)
                }
            }
            delay(ADDRESS_POLL_MS)
        }
    }

    private fun lanAddress(): String? = try {
        val list = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().map { ni ->
            TvPhoneForm.Iface(
                name = ni.name.orEmpty(),
                up = try { ni.isUp } catch (e: SocketException) { false },
                loopback = try { ni.isLoopback } catch (e: SocketException) { true },
                addresses = ni.inetAddresses?.toList().orEmpty(),
            )
        }
        TvPhoneForm.lanAddress(list) ?: outward() ?: demo()
    } catch (e: SocketException) {
        null
    } catch (e: SecurityException) {
        null
    }

    /** The address this TV would go out by, on one that doesn't list its networks to apps. Nothing is sent: a UDP socket only looks up the way. */
    private fun outward(): String? = try {
        java.net.DatagramSocket().use { s ->
            s.connect(java.net.InetSocketAddress("192.0.2.1", 9))
            (s.localAddress as? java.net.Inet4Address)?.takeIf { it.isSiteLocalAddress }?.hostAddress
        }
    } catch (_: Exception) {
        null
    }

    /** A test's address, where there is no home network (debug builds, `cache/lan-demo.txt`). */
    private fun demo(): String? = if (!com.fahadali.lumora.BuildConfig.DEBUG) null
    else java.io.File(ctx.cacheDir, "lan-demo.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }

    /** Black modules on white, a whole number of pixels each (drawn unfiltered: sharp edges). */
    private fun qrBitmap(text: String, maxPx: Int): Bitmap {
        val m = TvPhoneForm.qr(text)
        val n = m.size
        val k = (maxPx / n).coerceAtLeast(1)
        val side = n * k
        val pixels = IntArray(side * side)
        for (y in 0 until side) {
            val line = m[y / k]
            for (x in 0 until side) pixels[y * side + x] = if (line[x / k]) BLACK else WHITE
        }
        // No density: shown at exactly its pixels (CENTER), never rescaled into blur.
        return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).apply { density = Bitmap.DENSITY_NONE }
    }

    // ── What the server hears (its threads) ──

    private fun listener(my: Int) = object : PhoneServer.Listener {
        override fun opened() = ui(my) {
            if (state == State.READY) status.setText(R.string.tv_r3_shell_phone_opened)
        }

        override fun wrongCode(wrong: Int, closed: Boolean) = ui(my) {
            if (closed) {
                stopServer()
                show(State.CLOSED, ctx.getString(R.string.tv_r3_shell_phone_closed_codes))
            } else {
                status.text = ctx.getString(R.string.tv_r3_shell_phone_wrong_code, wrong, TvPhoneForm.MAX_WRONG)
            }
        }

        override fun submit(sent: TvPhoneForm.Parsed.Ok): TvPhoneForm.Reply = receive(my, sent)
    }

    /** Runs [block] on the main thread if this page (and this session of it) is still up. */
    private fun ui(my: Int, block: () -> Unit) {
        main.post { if (alive && my == session) block() }
    }

    /**
     * A valid playlist from the phone (a server thread waits on this for its reply): the TV looks
     * at the server first, unless the phone said "Send anyway", then saves it as the typed forms do.
     */
    private fun receive(my: Int, sent: TvPhoneForm.Parsed.Ok): TvPhoneForm.Reply = runBlocking {
        val p = sent.playlist
        if (p is TvPhoneForm.Link) return@runBlocking received(my, p)
        ui(my) { status.text = ctx.getString(R.string.tv_r3_shell_phone_checking, hostOf(p)) }
        if (!sent.force) {
            val failure = try {
                look(p)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val f = if (p is TvPhoneForm.XtreamLogin) TvPhoneForm.xtreamFailure(e) else TvPhoneForm.m3uFailure(e)
                f to e
            }
            if (failure != null) {
                // On the TV too: the phone's page may be gone by the time somebody asks why.
                val why = failureText(failure.first, failure.second)
                ui(my) { status.text = why }
                return@runBlocking TvPhoneForm.Reply(422, why, field = failure.first.field, retry = true)
            }
        }
        if (!alive || my != session) return@runBlocking TvPhoneForm.Reply(410, copy.closed, closed = true)
        // On the app's scope: a save already started finishes even if the panel goes meanwhile.
        val id = try {
            app.appScope.async { save(p) }.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "phone page: couldn't save the playlist", e)
            ui(my) { status.text = ctx.getString(R.string.tv_r3_shell_phone_save_failed) }
            return@runBlocking TvPhoneForm.Reply(500, copy.bad)
        }
        ui(my) { added(id, p.name) }
        TvPhoneForm.Reply(200, copy.sent, done = true)
    }

    private suspend fun received(my: Int, p: TvPhoneForm.Link): TvPhoneForm.Reply {
        ui(my) { status.text = ctx.getString(R.string.tv_r3_shell_phone_checking, p.name) }
        val got = app.appScope.async { ask?.take?.invoke(p.url) ?: Result.failure(IOException()) }.await()
        val name = got.getOrNull()
        if (name == null) {
            val why = got.exceptionOrNull()?.message ?: copy.bad
            ui(my) { status.text = why }
            return TvPhoneForm.Reply(422, why, field = TvPhoneForm.FIELD_URL)
        }
        ui(my) { added(-1L, name) }
        return TvPhoneForm.Reply(200, copy.sent, done = true)
    }

    private fun hostOf(p: TvPhoneForm.Playlist): String = when (p) {
        is TvPhoneForm.Link -> p.name
        is TvPhoneForm.XtreamLogin -> p.host.host
        is TvPhoneForm.M3uLink -> p.url.toHttpUrlOrNull()?.host ?: p.name
    }

    /** The typed forms' look at the server: an Xtream login answered, an M3U link that starts like a playlist. */
    private suspend fun look(p: TvPhoneForm.Playlist) = withContext(Dispatchers.IO) {
        val http = app.http.newBuilder().callTimeout(CHECK_TIMEOUT_S, TimeUnit.SECONDS).build()
        when (p) {
            is TvPhoneForm.Link -> Unit
            is TvPhoneForm.XtreamLogin -> {
                com.fahadali.lumora.data.xtream.PlainHttp.orPlain(p.host.toString(), everLoaded = false) { at ->
                    XtreamClient(http, at.toHttpUrlOrNull()!!, p.user, p.pass, PlaylistRepository.DEFAULT_USER_AGENT).account()
                }
            }
            is TvPhoneForm.M3uLink -> com.fahadali.lumora.data.xtream.PlainHttp.orPlain(p.url, everLoaded = false) { at ->
                if (com.fahadali.lumora.data.xtream.lookAtLogin(http, at, PlaylistRepository.DEFAULT_USER_AGENT)) return@orPlain
                val request = Request.Builder().url(at)
                    .header("User-Agent", PlaylistRepository.DEFAULT_USER_AGENT)
                    // Only the start is wanted (a server that ignores it sends it all: 512 bytes are read).
                    .header("Range", "bytes=0-2047")
                    .build()
                http.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val head = r.body?.source()?.let { src -> src.request(512); src.buffer.snapshot().utf8() }.orEmpty()
                    if (!TvPhoneForm.looksLikePlaylist(head)) throw TvPhoneForm.NotAPlaylist()
                }
            }
        }
        Unit
    }

    /** The same calls as the typed forms (PlaylistLoginDialogs): it becomes the playlist in use. */
    private suspend fun save(p: TvPhoneForm.Playlist): Long {
        val repo = app.repository
        val id = when (p) {
            is TvPhoneForm.XtreamLogin -> repo.addXtream(p.name, p.host.toString(), p.user, p.pass, null)
            is TvPhoneForm.M3uLink -> repo.addPlaylist(p.name, p.url, null)
            is TvPhoneForm.Link -> error("a link isn't a playlist")
        }
        repo.setEpgOverride(id, null)
        app.settings.activePlaylistId = id
        RefreshScheduler.refreshNow(app, id, replace = true)
        return id
    }

    private fun failureText(f: TvPhoneForm.Failure, e: Exception): String {
        if (f == TvPhoneForm.Failure.SERVER_SAID) return ctx.getString(R.string.tv_r3_shell_page_server_said, e.message.orEmpty())
        val said = ctx.getString(
            when (f) {
                TvPhoneForm.Failure.REFUSED, TvPhoneForm.Failure.LINK_REFUSED -> R.string.tv_r3_shell_page_refused
                TvPhoneForm.Failure.UNREACHABLE, TvPhoneForm.Failure.SERVER_SAID -> R.string.tv_r3_shell_page_unreachable_server
                TvPhoneForm.Failure.NOT_XTREAM -> R.string.tv_r3_shell_page_not_xtream
                TvPhoneForm.Failure.NOT_PLAYLIST -> R.string.tv_r3_shell_page_not_playlist
                TvPhoneForm.Failure.LINK_UNREACHABLE -> R.string.tv_r3_shell_page_unreachable_link
            },
        )
        val unreached = f == TvPhoneForm.Failure.UNREACHABLE || f == TvPhoneForm.Failure.LINK_UNREACHABLE
        return if (unreached) com.fahadali.lumora.data.xtream.LoginReason.after(said, e) else said
    }

    private fun added(id: Long, name: String) {
        added = id to name
        stopServer()
        show(State.ADDED, ctx.getString(R.string.tv_r3_shell_phone_added, name))
        // A moment to read it, then back, in the new playlist.
        root.postDelayed({ close() }, ADDED_HOLD_MS)
    }

    // ── On screen ──

    private fun show(next: State, line: String? = null) {
        state = next
        val ready = next == State.STARTING || next == State.READY
        steps.text = if (next == State.NO_NETWORK) ctx.getString(if (ask?.photo == true) R.string.tv_photo_no_network else if (ask != null) R.string.tv_link_no_network else R.string.tv_r3_shell_phone_no_network) else ask?.steps ?: ctx.getString(R.string.tv_r3_shell_phone_steps)
        orLine.isVisible = ready
        addressPill.isVisible = ready
        codeRow.isVisible = ready
        // (Without a network the line above says it.)
        wifiLine.isVisible = next != State.ADDED && next != State.NO_NETWORK
        status.text = line ?: when (next) {
            State.STARTING -> ctx.getString(R.string.tv_r3_shell_phone_starting)
            State.READY -> ctx.getString(R.string.tv_r3_shell_phone_waiting)
            else -> ""
        }
        status.isVisible = status.text.isNotEmpty()
        // The QR code on white while it works; a sign on the card's grey otherwise.
        val icon = when (next) {
            State.NO_NETWORK -> R.drawable.tv_ic_wifi
            State.CLOSED -> R.drawable.tv_ic_qr_code
            State.ADDED -> R.drawable.tv_ic_check
            else -> 0
        }
        qrCardBg.setColor(if (ready) 0xFFFFFFFF.toInt() else TvColors.SURFACE_HI)
        qrImage.isVisible = ready
        qrIcon.isVisible = icon != 0
        if (icon != 0) {
            qrIcon.setImageResource(icon)
            qrIcon.imageTintList = ColorStateList.valueOf(if (next == State.ADDED) TvColors.TEXT else TvColors.TEXT2)
        }
        // No page to open: no empty square where its code would be.
        qrCard.isVisible = next != State.NO_NETWORK
        // (Nobody types a photo.)
        typed.isVisible = ask?.photo != true && (ready || next == State.CLOSED || ask != null && next == State.NO_NETWORK)
        xtream.isVisible = next == State.NO_NETWORK && ask == null
        m3u.isVisible = next == State.NO_NETWORK && ask == null
        again.isVisible = next == State.CLOSED
        cancel.isVisible = next != State.ADDED
        val home = when (next) {
            State.NO_NETWORK -> if (ask?.photo == true) cancel else if (ask != null) typed else xtream
            State.CLOSED -> again
            State.ADDED -> null
            else -> typed
        }
        // Focus always has a home: the state's first button unless a shown one already has it, and
        // the panel itself while it says "Added" (no buttons then). Posted: this can run from a click.
        root.isFocusable = home == null
        root.post {
            if (!alive) return@post
            val f = root.findFocus()
            if (home == null) root.requestFocus()
            else if (f == null || f === root || !f.isShown) home.requestFocus()
        }
    }

    // ── Closing ──

    private fun stopServer() {
        server?.stop()
        server = null
    }

    fun close(animated: Boolean = true, then: () -> Unit = {}) {
        if (!alive) return
        alive = false
        session++
        jobs.forEach { it.cancel() }
        jobs.clear()
        main.removeCallbacksAndMessages(null)
        stopServer()
        act.lifecycle.removeObserver(stopWatch)
        val got = added
        val after = {
            // However it closes after a playlist came (on its own, Back, the TV going to sleep).
            if (got != null) {
                TvNotice.show(act, ctx.getString(R.string.tv_r3_shell_phone_added, got.second))
                onAdded(got.first)
            }
            then()
        }
        if (!animated) {
            overlay.close()
            after()
            return
        }
        overlay.close { done ->
            body.animate().translationY(ctx.dp(16).toFloat()).setDuration(160).setInterpolator(Motion.ACCELERATE).withEndAction {
                done()
                after()
            }.start()
        }
    }

    private companion object {
        const val TAG = "Lumora"
        const val LIFETIME_MS = 10 * 60 * 1000L
        const val ADDRESS_POLL_MS = 4000L
        const val CHECK_TIMEOUT_S = 15L
        const val ADDED_HOLD_MS = 1400L
        const val CLICK_GUARD_MS = 400L
        const val UNSET = "\u0000"
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}

/**
 * The page's server: one accept thread and up to three answering threads; each connection is one
 * request and one reply (Connection: close), read with a 10 s timeout. A playlist received (or the
 * fifth wrong code) stops it after the reply is written.
 */
private class PhoneServer(
    private val gate: TvPhoneForm.Gate,
    private val copy: TvPhoneForm.Copy,
    private val listener: Listener,
) {
    interface Listener {
        fun opened()
        fun wrongCode(wrong: Int, closed: Boolean)
        /** Blocks this server thread while the TV looks and saves. */
        fun submit(sent: TvPhoneForm.Parsed.Ok): TvPhoneForm.Reply
    }

    private val socket = ServerSocket(0, 16)
    val port: Int = socket.localPort
    private val pool = ThreadPoolExecutor(0, 3, 15, TimeUnit.SECONDS, SynchronousQueue()) { r ->
        Thread(r, "lumora-phone-page").apply { isDaemon = true }
    }
    /** One playlist at a time (a double tap on Send). */
    private val sending = AtomicBoolean(false)
    @Volatile private var stopped = false

    fun start() {
        thread(name = "lumora-phone-accept", isDaemon = true) {
            while (!stopped) {
                val client = try {
                    socket.accept()
                } catch (e: IOException) {
                    break
                }
                try {
                    pool.execute { serve(client) }
                } catch (e: RejectedExecutionException) {
                    // Three answering already (or stopping): this one is turned away.
                    try { client.close() } catch (_: IOException) { }
                }
            }
        }
    }

    fun stop() {
        if (stopped) return
        stopped = true
        gate.close()
        try { socket.close() } catch (_: IOException) { }
        pool.shutdownNow()
    }

    private fun serve(client: Socket) {
        var stopAfter = false
        try {
            client.use { s ->
                s.soTimeout = READ_TIMEOUT_MS
                s.tcpNoDelay = true
                val (bytes, last) = answer(TvPhoneForm.read(BufferedInputStream(s.getInputStream()), maxBody = if (copy.photo) TvPhoneForm.MAX_PHOTO_BODY else TvPhoneForm.MAX_BODY))
                stopAfter = last
                s.getOutputStream().apply {
                    write(bytes)
                    flush()
                }
            }
        } catch (e: Exception) {
            // A phone that went away, a timeout, the page closing. Never what was sent.
            if (e !is SocketException && e !is SocketTimeoutException && e !is InterruptedException && e !is CancellationException) {
                Log.w("Lumora", "phone page: ${e.javaClass.simpleName}")
            }
        }
        if (stopAfter) stop()
    }

    /** The bytes to send back, and whether the page closes after them. */
    private fun answer(read: TvPhoneForm.Read): Pair<ByteArray, Boolean> {
        val req = when (read) {
            TvPhoneForm.Read.Bad -> return TvPhoneForm.plain(400, "Bad request") to false
            // Only the page's script sends big bodies: it reads JSON.
            TvPhoneForm.Read.TooLarge -> return TvPhoneForm.encode(TvPhoneForm.Reply(413, copy.tooLarge), copy, script = true) to false
            is TvPhoneForm.Read.Ok -> read.request
        }
        val script = req.fromScript
        return when (val route = gate.route(req)) {
            is TvPhoneForm.Route.Page -> {
                listener.opened()
                TvPhoneForm.pageResponse(copy, route) to false
            }
            is TvPhoneForm.Route.Submit -> submit(route.fields, script)
            is TvPhoneForm.Route.WrongCode -> {
                val closed = route.left == 0
                listener.wrongCode(gate.wrong, closed)
                val reply = TvPhoneForm.Reply(403, if (closed) copy.tooMany else copy.wrongCode(route.left), field = TvPhoneForm.FIELD_CODE, closed = closed)
                TvPhoneForm.encode(reply, copy, script) to closed
            }
            TvPhoneForm.Route.MissingCode ->
                TvPhoneForm.encode(TvPhoneForm.Reply(403, copy.codeMissing, field = TvPhoneForm.FIELD_CODE), copy, script) to false
            TvPhoneForm.Route.Closed -> TvPhoneForm.encode(TvPhoneForm.Reply(410, copy.closed, closed = true), copy, script) to false
            TvPhoneForm.Route.NotFound -> TvPhoneForm.plain(404, "Not found") to false
            TvPhoneForm.Route.BadRequest -> TvPhoneForm.encode(TvPhoneForm.Reply(400, copy.bad), copy, script) to false
            TvPhoneForm.Route.NotAllowed -> TvPhoneForm.plain(405, "Method not allowed") to false
        }
    }

    private fun submit(fields: Map<String, String>, script: Boolean): Pair<ByteArray, Boolean> {
        val sent = when (val parsed = TvPhoneForm.parse(fields)) {
            is TvPhoneForm.Parsed.Invalid -> {
                val reply = TvPhoneForm.Reply(422, copy.problem(parsed.problem), field = parsed.problem.field)
                return TvPhoneForm.encode(reply, copy, script) to false
            }
            is TvPhoneForm.Parsed.Ok -> parsed
        }
        if (!sending.compareAndSet(false, true)) return TvPhoneForm.encode(TvPhoneForm.Reply(409, copy.busy), copy, script) to false
        val reply = try {
            listener.submit(sent)
        } finally {
            sending.set(false)
        }
        if (reply.done) gate.close()
        return TvPhoneForm.encode(reply, copy, script) to reply.done
    }

    private companion object {
        const val READ_TIMEOUT_MS = 10_000
    }
}

/** The page's words, from the TV app's strings (read on the server's threads: resources are thread-safe). */
private fun pageCopy(ctx: Context, ask: TvAddFromPhone.LinkAsk?) = TvPhoneForm.Copy(
    title = ask?.pageTitle ?: ctx.getString(R.string.tv_r3_shell_page_title),
    lead = ask?.pageLead ?: ctx.getString(R.string.tv_r3_shell_page_lead),
    code = ctx.getString(R.string.tv_r3_shell_page_code),
    codeMissing = ctx.getString(R.string.tv_r3_shell_page_code_missing),
    tabXtream = ctx.getString(R.string.tv_r3_shell_page_tab_xtream),
    tabM3u = ctx.getString(R.string.tv_r3_shell_page_tab_m3u),
    server = ctx.getString(R.string.tv_r3_shell_page_server),
    username = ctx.getString(R.string.tv_r3_shell_page_username),
    password = ctx.getString(R.string.tv_r3_shell_page_password),
    show = ctx.getString(R.string.tv_r3_shell_page_show),
    hide = ctx.getString(R.string.tv_r3_shell_page_hide),
    url = ask?.field ?: ctx.getString(R.string.tv_r3_shell_page_url),
    name = ctx.getString(R.string.tv_r3_shell_page_name),
    send = ctx.getString(R.string.tv_r3_shell_page_send),
    sendAnyway = ctx.getString(R.string.tv_r3_shell_page_send_anyway),
    sending = ctx.getString(R.string.tv_r3_shell_page_sending),
    sent = ctx.getString(R.string.tv_r3_shell_page_sent),
    sentMore = ctx.getString(R.string.tv_r3_shell_page_sent_more),
    closed = ctx.getString(R.string.tv_r3_shell_page_closed),
    unreachable = ctx.getString(R.string.tv_r3_shell_page_unreachable),
    foot = ctx.getString(if (ask != null) R.string.tv_link_page_foot else R.string.tv_r3_shell_page_foot),
    linkOnly = ask != null,
    photo = ask?.photo == true,
    tooMany = ctx.getString(R.string.tv_r3_shell_page_too_many),
    busy = ctx.getString(R.string.tv_r3_shell_page_busy),
    tooLarge = ctx.getString(R.string.tv_r3_shell_page_too_large),
    bad = ctx.getString(R.string.tv_r3_shell_page_bad),
    wrongCode = { left -> ctx.resources.getQuantityString(R.plurals.tv_r3_shell_page_wrong_code, left, left) },
    problem = { p ->
        ctx.getString(
            when (p) {
                TvPhoneForm.Problem.KIND -> R.string.tv_r3_shell_page_kind
                TvPhoneForm.Problem.SERVER_MISSING -> R.string.tv_r3_shell_page_server_missing
                TvPhoneForm.Problem.SERVER_INVALID -> R.string.tv_r3_shell_page_server_invalid
                TvPhoneForm.Problem.SERVER_SCHEME, TvPhoneForm.Problem.URL_SCHEME -> R.string.tv_r3_shell_page_scheme
                TvPhoneForm.Problem.USER_MISSING -> R.string.tv_r3_shell_page_user_missing
                TvPhoneForm.Problem.PASS_MISSING -> R.string.tv_r3_shell_page_pass_missing
                TvPhoneForm.Problem.URL_MISSING -> R.string.tv_r3_shell_page_url_missing
                TvPhoneForm.Problem.URL_INVALID -> R.string.tv_r3_shell_page_url_invalid
            },
        )
    },
    lang = ctx.resources.configuration.locales[0].language,
)
