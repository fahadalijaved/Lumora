@file:OptIn(ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.details

import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow
import kotlinx.coroutines.launch

/**
 * A Material 3 modal bottom sheet over any activity (a View page or a Compose one): a small
 * ComposeView is added to the activity's content for as long as the sheet is up (the sheet itself
 * is its own window), in [LumoraTheme] ([seed]: a sheet about one title takes that title's
 * colours). [content] gets `close(after)`: the sheet slides away, then
 * [after] runs (Play, Resume: one sheet at a time), only while the page is still started.
 * 640dp wide at most (an unfolded screen), the whole width folded.
 */
internal object ComposeSheet {

    /** How far the sheet's container leans into the title's primaryContainer. */
    private const val SHEET_TINT = 0.32f
    private const val SCRIM_ALPHA = 0.55f

    fun show(
        activity: AppCompatActivity,
        /**
         * Called once when the sheet is gone, however it went: closed, or its page destroyed with it
         * still up (a fold recreates the page). Callers hold a "one at a time" flag on it: without
         * the second, a fold left the flag set and the sheet never opened again.
         */
        onClosed: () -> Unit = {},
        /** The sheet's own seed (a title it shows: its palette's accent), read in composition; null: the page's. */
        seed: () -> Color? = { null },
        /**
         * The sheet is about ANOTHER title than the page's (the quick look): while [seed] is not
         * known it wears the neutral graphite and a neutral glow, never the opener's palette (a
         * green Matrix card sat in Inception's cyan frame). Its content provides its own glow
         * ([LocalLumoraGlow] is unset here). False: null [seed] = the page's.
         */
        ownTitle: Boolean = false,
        content: @Composable (close: (after: (() -> Unit)?) -> Unit) -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val view = ComposeView(activity)
        val closed = object : LifecycleEventObserver {
            private var told = false
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_DESTROY) tell()
            }
            fun tell() {
                if (told) return
                told = true
                activity.lifecycle.removeObserver(this)
                onClosed()
            }
        }
        activity.lifecycle.addObserver(closed)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        view.setContent {
            val own = seed()
            LumoraTheme(seed = own ?: if (ownTitle) Color(ArtPalette.NEUTRAL_SEED) else null) {
                val outerGlow = LocalLumoraGlow.current
                CompositionLocalProvider(LocalLumoraGlow provides if (ownTitle) Color.Unspecified else outerGlow) {
                    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                    val scope = rememberCoroutineScope()
                    var open by remember { mutableStateOf(true) }
                    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
                    val close: ((() -> Unit)?) -> Unit = { a ->
                        after = a
                        scope.launch { state.hide() }.invokeOnCompletion { open = false }
                    }
                    if (open) {
                        ModalBottomSheet(
                            onDismissRequest = { open = false },
                            sheetState = state,
                            sheetMaxWidth = 640.dp,
                            // Lumora light: the sheet is the title's (its seed's, else the page's)
                            // colour, not a neutral grey slab; a firm scrim keeps the page behind back.
                            // Said, not worked out: for a mixed container Material finds no pair, and text without a colour of its own was black.
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            containerColor = lerp(
                                MaterialTheme.colorScheme.surfaceContainerLow,
                                MaterialTheme.colorScheme.primaryContainer,
                                SHEET_TINT,
                            ),
                            scrimColor = Color.Black.copy(alpha = SCRIM_ALPHA),
                            dragHandle = { BottomSheetDefaults.DragHandle() },
                        ) { content(close) }
                    } else {
                        LaunchedEffect(Unit) {
                            root.post { root.removeView(view) }
                            closed.tell()
                            val run = after
                            after = null
                            if (run != null && !activity.isFinishing && !activity.isDestroyed &&
                                activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                            ) run()
                        }
                    }
                }
            }
        }
        root.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}
