package com.fahadali.lumora.tv.kit

import android.content.Context
import android.util.AttributeSet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy

/**
 * A view that can put focus back where it was inside it (TV wave 1, W1-FOCUS). An overlay closing
 * onto its opener asks the opener's view first (`(opener as? TvFocusRestorable)?.restoreFocus()`)
 * and only falls back to a plain requestFocus when it says false.
 */
interface TvFocusRestorable {
    /**
     * Focus back onto the element this view's content registered ([TvRestoresTo]). True: it landed,
     * or its target is composed and it lands within a few frames (don't move focus elsewhere). False:
     * nothing registered, or its target isn't composed (nothing waits: the caller decides).
     */
    fun restoreFocus(): Boolean
}

/**
 * The TV's ComposeView (TV wave 1, W1-FOCUS): transparent (no background: the window's and the
 * root's stay null, CLAUDE.md TV GPU rules), disposed with its view tree's lifecycle
 * (DisposeOnViewTreeLifecycleDestroyed: a page hidden and shown again keeps its composition), and
 * [TvFocusRestorable] through the [FocusAsk] its content registers with [TvRestoresTo]. No theme of
 * its own: the content wears TvLumoraLightTheme / TvLumoraTitleTheme (W1-LOOK).
 */
class TvComposeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : AbstractComposeView(context, attrs, defStyleAttr), TvFocusRestorable {

    private val content = mutableStateOf<(@Composable () -> Unit)?>(null)
    private val targets = TvRestoreTargets()

    init {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        background = null
    }

    protected override var shouldCreateCompositionOnAttachedToWindow: Boolean = false
        private set

    /** The composable this view shows (as ComposeView.setContent). */
    fun setContent(content: @Composable () -> Unit) {
        shouldCreateCompositionOnAttachedToWindow = true
        this.content.value = content
        if (isAttachedToWindow) createComposition()
    }

    @Composable
    override fun Content() {
        CompositionLocalProvider(LocalTvRestoreTargets provides targets) {
            content.value?.invoke()
        }
    }

    override fun getAccessibilityClassName(): CharSequence = javaClass.name

    override fun restoreFocus(): Boolean = targets.restore()
}

/**
 * Registers [ask] as where its [TvComposeView] puts focus back ([TvFocusRestorable.restoreFocus]),
 * while this is composed. The latest registration wins (a page registers its last focused card's
 * ask; a sheet inside registers its own while it is up).
 */
@Composable
fun TvRestoresTo(ask: FocusAsk) {
    val targets = LocalTvRestoreTargets.current ?: return
    DisposableEffect(targets, ask) {
        targets.add(ask)
        onDispose { targets.remove(ask) }
    }
}

/** The asks a [TvComposeView] restores to, the latest last. */
internal class TvRestoreTargets {
    private val asks = ArrayList<FocusAsk>(2)

    fun add(ask: FocusAsk) {
        asks.remove(ask)
        asks.add(ask)
    }

    fun remove(ask: FocusAsk) {
        asks.remove(ask)
    }

    fun restore(): Boolean {
        val ask = asks.lastOrNull() ?: return false
        if (ask.request()) return true
        if (ask.attached) return true
        // Its target isn't composed: nothing may steal focus later.
        ask.cancel()
        return false
    }
}

/** The [TvComposeView] around this composition's restore targets (null outside one). */
internal val LocalTvRestoreTargets: ProvidableCompositionLocal<TvRestoreTargets?> = staticCompositionLocalOf { null }
