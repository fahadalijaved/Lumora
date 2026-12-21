@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.StreamingServices
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.stremio.AddonsFragment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings › Sources › Streaming services (2026-12-22, the owner: "new on Netflix / Apple / Prime"):
 * pick services, and what is popular on each becomes rows on Home, Movies and Series
 * ([StreamingServices]). Nothing is asked of the addon's server until something is picked, and the
 * page says whose server that is.
 */
@Composable
internal fun ServicesPage(env: SettingsEnv, host: SettingsHost) {
    host.version
    val profile = env.stremioProfile
    val app = env.app
    val repo = app.stremioFor(profile?.id ?: 0)
    val addons by repo.addons.collectAsStateWithLifecycle()
    val now = StreamingServices.picked(addons)
    var chosen by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var saving by rememberSaveable { mutableStateOf(false) }
    val want = chosen?.toSet() ?: now

    fun save() {
        if (saving || profile == null || AddonsFragment.pinRefuses(env.activity)) return
        saving = true
        // The app's scope: leaving the page doesn't leave the addon half set up.
        app.appScope.launch {
            val failed = try {
                val old = repo.addons.value.firstOrNull { it.manifest.id == StreamingServices.ADDON_ID }
                if (want.isEmpty()) old?.let { repo.remove(it) } else {
                    val made = repo.install(StreamingServices.link(want))
                    // New: its rows come before the general ones; one already there keeps its place.
                    if (old == null) repo.reorder(listOf(made.manifestUrl))
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }
            withContext(Dispatchers.Main) {
                saving = false
                if (failed == null) {
                    chosen = null
                    AddonsFragment.reloadSoon(app, profile.id)
                    Hud.later(app, if (want.isEmpty()) R.string.services_removed else R.string.services_saved)
                } else {
                    Hud.later(app, app.getString(R.string.addon_failed, failed.message ?: failed.javaClass.simpleName), long = true)
                }
            }
        }
    }

    SettingsPage(title = stringResource(R.string.services)) {
        description(env.s(R.string.services_intro), "intro")
        group("services") {
            for (s in StreamingServices.ALL) switch(key = "service:${s.code}", title = s.name, checked = s.code in want, enabled = !saving) { on ->
                chosen = (if (on) want + s.code else want - s.code).toList()
            }
        }
        group("save") {
            action(
                "save", env.s(R.string.services_save), env.s(R.string.services_save_line),
                enabled = !saving && want != now,
                trailing = if (saving) ({ LoadingIndicator() }) else null,
            ) { save() }
        }
        description(env.s(R.string.services_about), "about")
    }
}
