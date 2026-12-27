package com.fahadali.lumora.ui.main

import androidx.activity.ComponentActivity
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.R
import com.fahadali.lumora.multiview.MultiViewActivity
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.m3e.components.LumoraOverlay
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A paired TV asks for a profile's PIN: it can be opened from here (the owner, 2026-12-27), with a finger once the PIN was typed on
 * this phone, else with the PIN. It comes up by itself over whatever page is open, never over a film, and goes when the TV
 * has its answer another way.
 */
class TvUnlock(private val app: LumoraApp) {
    private var shown: Pair<ComponentActivity, () -> Unit>? = null
    private var shownFor: String? = null
    /** Answered or waved away: not brought up again. */
    private var over: String? = null

    private var following: Job? = null

    /** Once, with the first page. */
    fun start() {
        if (following == null) following = app.appScope.launch(Dispatchers.Main) { app.sync.asked.collect { look() } }
    }

    /** On the main thread: at every change, and when another page comes to the front (a fold makes a new one). */
    fun look() {
        val a = app.sync.asked.value
        if (a == null || a.id != shownFor) takeDown()
        if (a == null || a.id == over) return
        val page = app.frontActivity as? ComponentActivity ?: return
        if (page is PlayerActivity || page is MultiViewActivity) return
        if (shown?.first === page && LumoraOverlay.isShowing(page, TAG)) return
        takeDown()
        val title = page.getString(R.string.tv_unlock, a.name, a.tv.name)
        shownFor = a.id
        shown = page to LumoraOverlay.show(page, TAG) { close ->
            ProfilePinDialog(
                mode = ProfilePin.MODE_UNLOCK, profile = a.profile, title = title, finger = title,
                onDismiss = { over = a.id; close() },
                onDone = {
                    over = a.id
                    close()
                    app.appScope.launch {
                        if (!app.sync.unlock(a)) withContext(Dispatchers.Main) {
                            (app.frontActivity ?: return@withContext).let { Hud.show(it, it.getString(R.string.tv_unlock_failed, a.tv.name)) }
                        }
                    }
                },
            )
        }
    }

    private fun takeDown() {
        shown?.second?.invoke()
        shown = null
        shownFor = null
    }

    private companion object {
        const val TAG = "tv_unlock"
    }
}
