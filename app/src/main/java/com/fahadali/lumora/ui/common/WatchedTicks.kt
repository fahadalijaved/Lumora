package com.fahadali.lumora.ui.common

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.fahadali.lumora.data.WatchedStores
import kotlinx.coroutines.launch

/**
 * Calls [onChange] when a watched tick changes (in any profile) while this owner is started, and
 * on start when one changed while it was stopped: a film unticked on its page, then Back. Home
 * followed `version.drop(1)`, which lost exactly that change: the flow restarts on every start,
 * and its first value already was the new state, so the tick stayed on the card.
 */
fun LifecycleOwner.followWatchedTicks(stores: WatchedStores, onChange: () -> Unit) {
    var seen = stores.version.value
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
            stores.version.collect { v ->
                if (v != seen) {
                    seen = v
                    onChange()
                }
            }
        }
    }
}
