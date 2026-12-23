package com.fahadali.lumora.tv.player

import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import com.fahadali.lumora.R
import com.fahadali.lumora.tv.fadesWhole
import com.fahadali.lumora.tv.RemoteFocus
import com.fahadali.lumora.tv.TvColors
import com.fahadali.lumora.tv.dp
import com.fahadali.lumora.tv.tvPill
import com.fahadali.lumora.tv.tvText
import com.fahadali.lumora.ui.common.Motion

/**
 * "Are you still watching?" on TV (R3-09, T52; Netflix TV). R3-11 asks it at an episode's end when
 * [TvPlayerRules.askStillWatching] says so, with the next episode HELD (playWhenReady false:
 * CLAUDE.md's holds rule, only a choice here starts it).
 *
 * LOOK (check on the emulator; R3-11 wires it): a centred OPAQUE card ([TvColors.SURFACE], up to
 * 600dp wide, 24dp corners, no shadow, no scrim behind it): "Are you still watching?" in 24sp TEXT,
 * the title under it in 16sp TEXT2 (two lines at most), then three pills in a row (TvFocus.pill:
 * translucent at rest, white with dark text when focused): Continue, Back to details (only with an
 * onDetails), Stop. It rises 24dp into place over 220 ms (a card-sized layer, never the screen).
 *
 * FOCUS: Continue has it at once; focus is trapped in the card (RemoteFocus.trap, and arrows that
 * would leave it are eaten) and goes back to where it was when the card goes. Back = Stop (it
 * leaves the player, as Back does today). After [TvPlayerRules.STILL_GIVE_UP_MS] with no key on the
 * card: Stop. Nothing here ever starts playback by itself.
 *
 * BACK reaches it through the activity's OnBackPressedDispatcher (it adds its own callback while
 * shown, newest first): the player must not eat KEYCODE_BACK in onKeyDown while [isShown]. Its
 * pills have the remote, so OK and the arrows never reach the player's own rules.
 *
 * Each choice hides the card first, then calls its callback. Its view goes into [host] when
 * constructed (on top of what is there). Safe in any order: show twice (new callbacks), hide twice.
 */
class TvStillWatching(private val activity: ComponentActivity, private val host: FrameLayout) {
    private val ctx = host.context
    private val handler = Handler(Looper.getMainLooper())
    private var up = false
    private var onContinue: (() -> Unit)? = null
    private var onDetails: (() -> Unit)? = null
    private var onStop: (() -> Unit)? = null
    private var opener: View? = null
    private var releaseTrap: (() -> Unit)? = null

    val isShown: Boolean get() = up

    private val heading: TextView = ctx.tvText(24f, TvColors.TEXT, bold = true).apply {
        text = ctx.getString(R.string.tv_r3pp_still_watching)
    }
    private val title: TextView = ctx.tvText(16f, TvColors.TEXT2, lines = 2)
    private val btnContinue = ctx.tvPill(ctx.getString(R.string.tv_r3pp_continue), R.drawable.tv_ic_play)
    private val btnDetails = ctx.tvPill(ctx.getString(R.string.tv_r3pp_back_to_details), R.drawable.tv_ic_info)
    private val btnStop = ctx.tvPill(ctx.getString(R.string.tv_r3pp_stop), R.drawable.tv_ic_stop)

    private val card = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = com.fahadali.lumora.tv.TvLit(com.fahadali.lumora.tv.TvLight::sheet).apply { cornerRadius = ctx.dp(24).toFloat() }
        setPadding(ctx.dp(40), ctx.dp(34), ctx.dp(40), ctx.dp(36))
        clipChildren = false
        clipToPadding = false
        isClickable = true
        visibility = View.GONE
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        addView(heading)
        addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(10) })
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            listOf(btnContinue, btnDetails, btnStop).forEachIndexed { i, b ->
                addView(b, LinearLayout.LayoutParams(-2, ctx.dp(52)).apply { if (i > 0) marginStart = ctx.dp(14) })
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(28) })
    }

    private val back = TvParts.BackKey(activity) { choose(onStop) }
    private val giveUp = Runnable { if (up) choose(onStop) }

    init {
        host.addView(card, FrameLayout.LayoutParams(ctx.dp(CARD_W_DP), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        btnContinue.setOnClickListener { choose(onContinue) }
        btnDetails.setOnClickListener { choose(onDetails) }
        btnStop.setOnClickListener { choose(onStop) }
        TvParts.watchLifecycle(activity, onDestroy = { handler.removeCallbacksAndMessages(null) })
        for (b in listOf(btnContinue, btnDetails, btnStop)) b.setOnKeyListener { v, code, e ->
            // Any key on the card: someone is there (the give-up waits again).
            if (e.action == KeyEvent.ACTION_DOWN && up) restartGiveUp()
            TvParts.edge(v, code, e, card)
        }
    }

    /**
     * Asks about [title] (the show, or "S2 E5 · Title"): Continue -> [onContinue], Back to details
     * -> [onDetails] (no pill when null), Stop, Back or the give-up -> [onStop].
     */
    fun show(title: CharSequence, onContinue: () -> Unit, onDetails: (() -> Unit)?, onStop: () -> Unit) {
        this.onContinue = onContinue
        this.onDetails = onDetails
        this.onStop = onStop
        this.title.text = title
        this.title.isVisible = title.isNotBlank()
        btnDetails.isVisible = onDetails != null
        restartGiveUp()
        if (up) return
        up = true
        opener = host.findFocus()?.takeIf { !TvParts.inside(it, card) }
        releaseTrap?.invoke()
        releaseTrap = RemoteFocus.trap(host, card)
        back.arm()
        // Width from the screen (host may not be laid out yet).
        val screen = host.width.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels
        val lp = card.layoutParams as FrameLayout.LayoutParams
        lp.width = minOf(ctx.dp(CARD_W_DP), screen - ctx.dp(96))
        card.layoutParams = lp
        card.animate().cancel()
        card.descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
        card.visibility = View.VISIBLE
        card.fadesWhole()
        card.alpha = 0f
        card.translationY = ctx.dp(24).toFloat()
        card.animate().alpha(1f).translationY(0f).setDuration(TvParts.SLIDE_IN_MS)
            .setInterpolator(Motion.DECELERATE).withLayer().start()
        // Continue at once (the card is visible and the rest of the player is blocked by now).
        if (!btnContinue.requestFocus()) card.post { if (up) btnContinue.requestFocus() }
    }

    /** Takes the card away with no choice made (no callback). Safe when not shown. */
    fun hide() {
        if (!up) return
        up = false
        handler.removeCallbacks(giveUp)
        back.disarm()
        releaseTrap?.invoke()
        releaseTrap = null
        val o = opener
        opener = null
        // Focus leaves the card before it goes: out of reach first (it is still on screen while it
        // fades), then back where it was, or anywhere but here (a cleared focus goes to the first focusable).
        card.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        if (o != null && o.isShown) o.requestFocus() else card.findFocus()?.clearFocus()
        card.animate().cancel()
        card.animate().alpha(0f).translationY(ctx.dp(16).toFloat()).setDuration(TvParts.SLIDE_OUT_MS)
            .setInterpolator(Motion.ACCELERATE).withLayer().withEndAction {
                if (up) return@withEndAction
                card.visibility = View.GONE
                card.alpha = 1f
                card.translationY = 0f
            }.start()
    }

    private fun choose(callback: (() -> Unit)?) {
        if (!up) return
        hide()
        callback?.invoke()
    }

    private fun restartGiveUp() {
        handler.removeCallbacks(giveUp)
        handler.postDelayed(giveUp, TvPlayerRules.STILL_GIVE_UP_MS)
    }

    private companion object {
        const val CARD_W_DP = 600
    }
}
