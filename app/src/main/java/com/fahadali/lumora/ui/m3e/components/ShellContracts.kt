package com.fahadali.lumora.ui.m3e.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.common.FloatingBarHider
import com.fahadali.lumora.ui.main.PlaylistHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * A section fragment (a page of the main shell, tagged `section_<id>`) that draws its own title, in
 * Compose: a LumoraTopAppBar, a page title in the content, or none on purpose.
 *
 * Since W2-SHELL the shell has no collapsing header at all (no SESL toolbar): the marker
 * still says "this page owns its title", which the shell uses for the top protection (no art
 * under the status bar: Home's over-art scrim is dropped for it). A marker only: no state.
 */
interface OwnHeaderPage

/**
 * The shell's bottom bar for a Compose page inside MainActivity (W2-SHELL): its hider, or null
 * where the page has no bar (Settings, a test host).
 */
fun shellBarHider(context: Context): FloatingBarHider? {
    var c: Context? = context
    while (c is ContextWrapper && c !is Activity) c = c.baseContext
    val bar = (c as? PlaylistHost)?.floatingBar ?: return null
    return FloatingBarHider.of(bar)
}

/**
 * Hide / shrink the shell's bottom bar while a Compose page scrolls, by the View lists' rules
 * ([FloatingBarHider.attach]): down tucks it away after a short slop, up brings it straight back,
 * the top always shows it, and it comes back shortly after the scroll stops. A nested scroll
 * connection, so the page's own scrolling is untouched (nothing is consumed). Inert where there is
 * no bar.
 */
@Composable
fun Modifier.shellBarScroll(activity: Activity?): Modifier {
    val hider = remember(activity) { activity?.let(::shellBarHider) } ?: return this
    val connection = remember(hider) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val dy = -consumed.y
                // A drag that hit the top (nothing consumed, pulling down): the top.
                val atTop = consumed.y == 0f && available.y > 0f
                if (dy != 0f || atTop) hider.onScrolled(dy.toInt(), atTop)
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                hider.onScrollStopped()
                return Velocity.Zero
            }
        }
    }
    return this.nestedScroll(connection)
}

/**
 * Room for the shell's bottom bar under a Compose page's last row: the bar's height as it SETTLED
 * (with the gesture bar under it; [FloatingBarHider.settledHeightState]: the FULL bar's room in
 * every mode, never per animation frame) plus [gap], so at the list's end the last row sits just
 * above the labelled bar, and above the download pill while it has something to say (kept while it
 * steps aside for a moment: [FloatingBarHider.extraRoomState], W6-DLVISIBLE; a list parked at its end
 * follows it growing with [FollowBottomRoom]). The room does not shrink with "Shrink to icons": the bar grows back on
 * every scroll stop, and a list parked at its end would not scroll to follow the room growing. 0 + [gap] where there is no bar. Follows the
 * bar as state (no insets listener on a ComposeView).
 */
@Composable
fun rememberShellBarPadding(gap: Dp = 12.dp): PaddingValues {
    val context = LocalContext.current
    val hider = remember(context) { shellBarHider(context) }
    // Plus what rides above the bar while it shows (the download pill, W6-DLVISIBLE).
    val px = (hider?.settledHeightState?.intValue ?: 0) + (hider?.extraRoomState?.intValue ?: 0)
    val dp = with(LocalDensity.current) { px.toDp() }
    return PaddingValues(bottom = dp + gap)
}

/**
 * A lazy list parked at its END stays there when its bottom room grows (W6-DLVISIBLE: the download
 * pill coming above the bar, the bar's own room settling). Compose keeps the first row where it is,
 * so a grown room only adds space below the last row, which then sat under the pill until the next
 * scroll. Reads the list's own layout (its after-content padding and whether it can scroll on), so it
 * follows whatever pads it (rememberShellBarPadding, a padForFloatingBar probe). A room that shrinks
 * needs nothing (the list clamps itself). Never moves a list the user is scrolling, nor one that was
 * not at its end. Nothing runs while the list and its room are still. Library and Home have it.
 */
@Composable
fun FollowBottomRoom(state: LazyListState) {
    FollowRoom(state) { state.layoutInfo.afterContentPadding }
}

/** [FollowBottomRoom] for a lazy grid (Search's results, a poster grid padded for the bar). */
@Composable
fun FollowBottomRoom(state: LazyGridState) {
    FollowRoom(state) { state.layoutInfo.afterContentPadding }
}

@Composable
private fun FollowRoom(state: ScrollableState, afterPad: () -> Int) {
    LaunchedEffect(state) {
        var seenPad = -1
        // Parked at the end of a list that had scrolled (one that fits whole stays at its top).
        var seenParked = false
        snapshotFlow { Triple(afterPad(), !state.canScrollForward, state.canScrollBackward) }
            .collect { (pad, atEnd, scrolled) ->
                var parked = atEnd && scrolled
                if (seenPad in 0 until pad && seenParked && !atEnd && !state.isScrollInProgress) {
                    try {
                        state.scrollBy((pad - seenPad).toFloat())
                        parked = !state.canScrollForward
                    } catch (e: CancellationException) {
                        // A user's scroll took over (it outranks this one): theirs wins. Our own cancel ends us.
                        currentCoroutineContext().ensureActive()
                    }
                }
                seenPad = pad
                seenParked = parked
            }
    }
}
