package com.fahadali.lumora.ui.m3e.settings

import android.content.SharedPreferences
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.fahadali.lumora.app
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * What every settings page shares: a [version] that moves whenever a setting changes (the page is
 * built again from the saved values, so rows that depend on others need no state of their own),
 * the dialog or sheet that is open (by key, kept across a fold: the page's builder declares the
 * dialog under that key again, see [PageScope.dialog]), and the page's snackbar.
 */
@Stable
class SettingsHost internal constructor(
    private val open: MutableState<String?>,
    private val scope: CoroutineScope,
    /** The bar's back arrow; null: none (the page is the right pane of a two-pane Settings). */
    val onBack: (() -> Unit)?,
) {
    var version by mutableIntStateOf(0)
        private set

    /** A setting changed somewhere: build the page again. */
    fun changed() {
        version++
    }

    /** The key of the dialog or sheet on screen, if any (saved with the page). */
    val dialog: String? get() = open.value

    fun open(key: String) {
        open.value = key
    }

    fun dismiss() {
        open.value = null
    }

    val snackbar = SnackbarHostState()

    /**
     * A notice at the foot of the page (M3 snackbar); [action] with [onAction] when given.
     * [onDismissed]: it went without its action (timed out, swiped, replaced by the next notice).
     */
    fun snack(text: String, action: String? = null, onDismissed: (() -> Unit)? = null, onAction: (() -> Unit)? = null) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = text,
                actionLabel = action,
                duration = if (action != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) onAction?.invoke() else onDismissed?.invoke()
        }
    }
}

val LocalSettingsHost = staticCompositionLocalOf<SettingsHost> { error("No SettingsHost: wrap the page in SettingsRoot") }

/**
 * Notices from work that outlives the page (a tracker import on the app's scope, a link finished
 * while the phone was folded): the next settings page on screen shows it.
 */
object SettingsNotices {
    internal val pending = MutableStateFlow<String?>(null)

    fun post(text: String) {
        pending.value = text
    }
}

/**
 * The host of a settings page: follows the app's default SharedPreferences (every page key lives
 * there) so a change made anywhere rebuilds the page.
 */
@Composable
fun rememberSettingsHost(onBack: (() -> Unit)?): SettingsHost {
    val open = rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val host = remember(open, scope) { SettingsHost(open, scope, onBack) }
    val context = LocalContext.current
    DisposableEffect(host, context) {
        val prefs = context.app.settings.prefs
        // Held here: SharedPreferences keeps its listeners weakly.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> host.changed() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LaunchedEffect(host) {
        SettingsNotices.pending.filterNotNull().collect {
            SettingsNotices.pending.value = null
            host.snack(it)
        }
    }
    return host
}
