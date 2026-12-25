package com.fahadali.lumora.ui.main

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.wordmark

/**
 * LUMORA at the top of Home, Movies and Series, in the shell: over the pages and their top fade, so it stays while the page scrolls
 * (the owner, 2026-12-25: "our logo is slightly small and it goes away when we scroll up"). It stands exactly where the page's own
 * header has it ([page] says whose it stands for: that page leaves its own out), and goes with that page when tabs slide.
 */
class ShellMark(private val strip: FrameLayout, private val pageOf: (Int) -> View?) {
    /** The section it stands for (0: none). Compose state: the pages read it where they draw. */
    var page by mutableIntStateOf(0)
        private set
    private var scale by mutableFloatStateOf(1f)
    private var insetPx = 0

    /** Where its middle is in the shell (px), and half its width (0: not there): told before every frame. */
    var onSpot: ((x: Float, y: Float, halfWidth: Float) -> Unit)? = null

    private val text = ComposeView(strip.context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setContent {
            LumoraTheme {
                val style = MaterialTheme.typography.wordmark
                Box(Modifier.height(LINE_DP.dp), contentAlignment = Alignment.CenterStart) {
                    Text(
                        stringResource(R.string.lumora_home_wordmark),
                        style = style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }
            }
        }
    }

    /** With the page it stands for, wherever that slides or however it fades in. */
    private val follow = ViewTreeObserver.OnPreDrawListener {
        val p = if (page == 0) null else pageOf(page)
        val x = p?.translationX ?: 0f
        val a = p?.alpha ?: 1f
        if (text.translationX != x) text.translationX = x
        if (text.alpha != a) text.alpha = a
        val w = if (page == 0 || a < 1f) 0 else text.width - text.paddingStart - text.paddingEnd
        onSpot?.invoke(text.left + text.paddingLeft + w / 2f + x, text.paddingTop + (text.height - text.paddingTop) / 2f, w / 2f)
        true
    }

    init {
        val root = strip.parent as ViewGroup
        text.visibility = View.GONE
        // Under the strip's buttons, over the pages and the top fade.
        root.addView(text, root.indexOfChild(strip), FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        text.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = v.viewTreeObserver.addOnPreDrawListener(follow)
            override fun onViewDetachedFromWindow(v: View) = v.viewTreeObserver.removeOnPreDrawListener(follow)
        })
        if (text.isAttachedToWindow) text.viewTreeObserver.addOnPreDrawListener(follow)
    }

    /** Stands for [section] (0: none), [inset] px from the page's start, its type [scale] times the wordmark's. */
    fun show(section: Int, inset: Int, scale: Float) {
        insetPx = inset
        this.scale = scale
        page = section
        text.visibility = if (section != 0) View.VISIBLE else View.GONE
    }

    /** The line's top, and the rail's room before the page. */
    fun place(topPx: Int, startPx: Int) {
        if (text.paddingTop != topPx || text.paddingStart != startPx + insetPx) text.setPaddingRelative(startPx + insetPx, topPx, 0, 0)
    }

    companion object {
        /** The strip's line. */
        const val LINE_DP = 52
    }
}
