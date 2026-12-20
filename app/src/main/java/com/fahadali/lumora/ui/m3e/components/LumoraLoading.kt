@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import android.content.Context
import android.util.AttributeSet
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.findActivity

/**
 * Lumora's one loading indicator (docs/M3E_MIGRATION.md "Loading"): Material 3 Expressive's
 * morphing shapes. [contained] (the default): [ContainedLoadingIndicator], the bright shapes on a
 * dark tonal disc, for a wait that owns the screen or a block of it; false: the bare
 * [LoadingIndicator], for a small wait inside a row, a field or a button. Colours come from
 * [LumoraTheme] (the title on show), never a SESL or stock spinner.
 *
 * It animates for as long as it is composed: hosts only compose it while something loads
 * ([LoadingIndicatorView] does that by itself from its visibility).
 */
@Composable
fun LumoraLoading(modifier: Modifier = Modifier, contained: Boolean = true, size: Dp = 48.dp) {
    if (contained) LumoraContainedIndicator(modifier.size(size)) else LoadingIndicator(modifier.size(size))
}

/**
 * The contained form in Lumora's dark: a DARK tonal disc (the theme's primary over its high
 * surface container) with the shapes in the bright primary. The stock colours (primaryContainer /
 * onPrimaryContainer) came out as a light disc with a near-black hole on the 2025 dark spec: an
 * inverted donut, not a loader.
 */
@Composable
private fun LumoraContainedIndicator(modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    ContainedLoadingIndicator(
        modifier,
        containerColor = cs.primary.copy(alpha = CONTAINER_TINT).compositeOver(cs.surfaceContainerHigh),
        indicatorColor = cs.primary,
    )
}

/** How much of the primary tints the contained disc (on the high surface container). */
private const val CONTAINER_TINT = 0.22f

/**
 * [LumoraLoading] for View screens: drop it in where a ProgressBar spinner was (XML
 * `<com.fahadali.lumora.ui.m3e.components.LoadingIndicatorView app:lumoraContained="false" />`, or in code).
 *
 * - Size: what the layout gives it; wrap_content is 48dp (24dp for a bare one would be too small to
 *   read the shapes, so 36dp).
 * - It composes the indicator only while the view is really visible (visibility aggregated up the
 *   tree): hidden, GONE, or under a GONE parent, nothing animates and no frame is asked for.
 * - Works anywhere a ProgressBar did: a dialog or a popup without view-tree owners borrows the
 *   activity's (the composition needs a lifecycle).
 * - Only visibility, alpha and layout are View API here: code that set a ProgressBar's progress or
 *   tint has to change (it is an indeterminate indicator only).
 */
class LoadingIndicatorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : AbstractComposeView(context, attrs, defStyleAttr) {

    /** The contained (disc) form; false: the bare shapes. */
    var contained by mutableStateOf(true)

    private var shown by mutableStateOf(false)

    init {
        if (attrs != null) {
            val a = context.obtainStyledAttributes(attrs, R.styleable.LoadingIndicatorView, defStyleAttr, 0)
            contained = a.getBoolean(R.styleable.LoadingIndicatorView_lumoraContained, true)
            a.recycle()
        }
        contentDescription = context.getString(R.string.r3_nav_curtain_loading)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
    }

    override fun onAttachedToWindow() {
        borrowOwners()
        super.onAttachedToWindow()
    }

    /** A dialog / popup window without view-tree owners: the activity's (else the composition throws). */
    private fun borrowOwners() {
        if (findViewTreeLifecycleOwner() != null && findViewTreeSavedStateRegistryOwner() != null) return
        val activity = context.findActivity() as? ComponentActivity ?: return
        setViewTreeLifecycleOwner(activity)
        setViewTreeSavedStateRegistryOwner(activity)
        setViewTreeViewModelStoreOwner(activity)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (shown != isVisible) shown = isVisible
    }

    @Composable
    override fun Content() {
        // wrap_content: 48dp (a bare one 36dp); a set size: that size.
        val def = (if (contained) DEFAULT_DP else BARE_DP).dp
        val lp = layoutParams
        val wrapW = lp == null || lp.width == android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        val wrapH = lp == null || lp.height == android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        val box = Modifier
            .then(if (wrapW) Modifier.width(def) else Modifier.fillMaxWidth())
            .then(if (wrapH) Modifier.height(def) else Modifier.fillMaxHeight())
        LumoraTheme {
            Box(box, contentAlignment = Alignment.Center) {
                if (shown) {
                    if (contained) LumoraContainedIndicator(Modifier.fillMaxSize()) else LoadingIndicator(Modifier.fillMaxSize())
                }
            }
        }
    }

    private companion object {
        const val DEFAULT_DP = 48
        const val BARE_DP = 36
    }
}
