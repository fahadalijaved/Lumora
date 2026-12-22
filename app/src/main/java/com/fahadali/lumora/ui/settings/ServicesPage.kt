package com.fahadali.lumora.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.StreamingServices
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.m3e.components.ServiceMark
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.stremio.AddonsFragment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Settings › Sources › Streaming services (2026-12-22, the owner: "new on Netflix / Apple / Prime"):
 * switch services on, and what is popular on each becomes rows on Home, Movies and Series
 * ([StreamingServices]). The switches are the whole page: they save themselves ([ServicesSaver]).
 * Nothing is asked of the addon's server until one is on, and the page says whose server that is
 * before the first switch.
 */
@Composable
internal fun ServicesPage(env: SettingsEnv, host: SettingsHost) {
    host.version
    val profileId = env.stremioProfile?.id
    val addons by env.app.stremioFor(profileId ?: 0).addons.collectAsStateWithLifecycle()
    val waiting by ServicesSaver.waiting.collectAsStateWithLifecycle()
    val on = waiting[profileId] ?: StreamingServices.picked(addons)

    SettingsPage(title = stringResource(R.string.services)) {
        description(env.s(R.string.services_intro), "intro")
        description(env.s(R.string.services_about), "about")
        group("services") {
            for (s in StreamingServices.ALL) {
                switch(key = "service:${s.code}", title = s.name, checked = s.code in on, enabled = profileId != null, leading = { ServiceMark(s.code, 32.dp) }) { want ->
                    // A parental PIN is asked where addons are installed; this page only says so.
                    if (profileId != null && !AddonsFragment.pinRefuses(env.activity)) {
                        ServicesSaver.set(env.app, profileId, if (want) on + s.code else on - s.code)
                    }
                }
            }
        }
    }
}

/**
 * Puts the services picked into place a moment after the last switch: several flipped in a row are
 * one install and one reload of the catalogs. On the app's scope, so leaving the page (or folding)
 * loses nothing.
 */
internal object ServicesSaver {
    private const val SETTLE_MS = 1_200L

    private val _waiting = MutableStateFlow<Map<Long, Set<String>>>(emptyMap())
    /** What each profile's switches say, until it is saved. */
    val waiting: StateFlow<Map<Long, Set<String>>> = _waiting.asStateFlow()
    private val jobs = ConcurrentHashMap<Long, Job>()

    fun set(app: LumoraApp, profileId: Long, codes: Set<String>) {
        _waiting.update { it + (profileId to codes) }
        val before = jobs[profileId]
        jobs[profileId] = app.appScope.launch {
            before?.cancelAndJoin()
            delay(SETTLE_MS)
            val changed = try {
                save(app, profileId, codes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                done(profileId, codes)
                withContext(Dispatchers.Main) { Hud.later(app, app.getString(R.string.addon_failed, e.message ?: e.javaClass.simpleName), long = true) }
                return@launch
            }
            done(profileId, codes)
            if (changed) withContext(Dispatchers.Main) {
                AddonsFragment.reloadSoon(app, profileId)
                Hud.later(app, if (codes.isEmpty()) R.string.services_removed else R.string.services_saved)
            }
        }
    }

    /** The switches show what is installed again, unless one was flipped meanwhile. */
    private fun done(profileId: Long, codes: Set<String>) = _waiting.update { if (it[profileId] == codes) it - profileId else it }

    private suspend fun save(app: LumoraApp, profileId: Long, codes: Set<String>): Boolean {
        val repo = app.stremioFor(profileId)
        if (codes == StreamingServices.picked(repo.addons.value)) return false
        val old = repo.addons.value.firstOrNull { it.manifest.id == StreamingServices.ADDON_ID }
        if (codes.isEmpty()) return old != null && repo.remove(old)
        val made = repo.install(StreamingServices.link(codes))
        // New: its rows come before the general ones. One already there keeps its place.
        if (old == null) repo.reorder(listOf(made.manifestUrl))
        return true
    }
}
