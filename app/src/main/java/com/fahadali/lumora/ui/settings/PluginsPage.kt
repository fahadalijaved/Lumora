@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.settings

import android.text.format.DateUtils
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.data.plugins.PluginManifests
import com.fahadali.lumora.data.plugins.PluginRepo
import com.fahadali.lumora.data.plugins.PluginRuntime
import com.fahadali.lumora.data.plugins.PluginScraper
import com.fahadali.lumora.data.plugins.PluginStore
import com.fahadali.lumora.data.plugins.Plugins
import com.fahadali.lumora.ui.m3e.settings.MessageDialog
import com.fahadali.lumora.ui.m3e.settings.PromptDialog
import com.fahadali.lumora.ui.m3e.settings.SettingsHost
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.notice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Settings › Sources › Plugins (2026-12-21): the repositories of Nuvio-format scrapers this phone
 * follows, a switch per scraper, and one for them all. A scraper that's on is a source in every
 * title's sources list, next to the addons.
 *
 * The page says plainly what a plugin is: someone else's code, run in Lumora's sandbox, which can
 * reach the web and nothing else. Adding a repository is the user's own choice, as adding an addon is.
 */
@Composable
internal fun PluginsPage(env: SettingsEnv, host: SettingsHost) {
    host.version
    val scope = rememberCoroutineScope()
    val store = Plugins.store
    val state by (store?.state ?: emptyState).collectAsStateWithLifecycle()
    // Opening the page reads again any repository not read in a while.
    LaunchedEffect(store) { store?.refreshDue() }

    fun added(result: Result<PluginRepo>) {
        result.fold(
            onSuccess = { repo -> notice(env.activity, env.s(R.string.plugins_added, repo.name, repo.scrapers.size)) },
            onFailure = { e -> notice(env.activity, env.s(R.string.plugins_add_failed, PluginStore.reason(env.activity, e)), long = true) },
        )
    }

    SettingsPage(title = stringResource(R.string.plugins)) {
        description(env.s(R.string.plugins_intro), "intro")
        if (store == null || !state.loaded) {
            loading("loading")
            return@SettingsPage
        }
        group("main") {
            mainSwitch("enabled", env.s(R.string.plugins_use), checked = state.enabled) { on ->
                scope.launch { store.setEnabled(on) }
            }
            action("add", env.s(R.string.plugins_add), env.s(R.string.plugins_add_summary)) { host.open(ADD_DIALOG) }
        }
        dialog(ADD_DIALOG) {
            PromptDialog(
                title = stringResource(R.string.plugins_add),
                initial = "",
                message = stringResource(R.string.plugins_add_message),
                keyboardType = KeyboardType.Uri,
            ) { typed ->
                if (typed.isNotBlank()) scope.launch { added(store.add(typed)) }
            }
        }

        if (state.repos.isEmpty()) {
            description(env.s(R.string.plugins_none), "none")
        }
        for (repo in state.repos) {
            header(repo.name, "repo:${repo.url}")
            group("repo:${repo.url}") {
                val reading = repo.url in state.refreshing
                info("about:${repo.url}", PluginManifests.label(repo.url), repoSummary(env, repo, reading))
                for (s in repo.scrapers) {
                    switch(
                        key = "scraper:${s.key}",
                        title = s.name,
                        subtitle = scraperSummary(env, s),
                        checked = state.isOn(s),
                        enabled = state.enabled,
                    ) { on -> scope.launch { store.setOn(s, on) } }
                }
                val failing = repo.scrapers.filter { state.isOn(it) && Plugins.failing(it) }
                if (failing.isNotEmpty()) action("failing:${repo.url}", env.s(R.string.plugins_off_failing), failing.joinToString(", ") { it.name }) {
                    scope.launch {
                        failing.forEach { store.setOn(it, false) }
                        notice(env.activity, env.s(R.string.plugins_turned_off, failing.size))
                    }
                }
                action(
                    "refresh:${repo.url}",
                    env.s(R.string.plugins_refresh),
                    enabled = !reading,
                    trailing = if (reading) ({ LoadingIndicator() }) else null,
                ) {
                    scope.launch {
                        store.refresh(repo.url).onFailure { e ->
                            notice(env.activity, env.s(R.string.plugins_add_failed, PluginStore.reason(env.activity, e)), long = true)
                        }
                    }
                }
                action("remove:${repo.url}", env.s(R.string.plugins_remove), destructive = true) { host.open(removeKey(repo.url)) }
            }
            dialog(removeKey(repo.url)) {
                MessageDialog(
                    title = stringResource(R.string.plugins_remove_title, repo.name),
                    text = stringResource(R.string.plugins_remove_text),
                    confirm = stringResource(R.string.plugins_remove) to { scope.launch { store.remove(repo.url) }; Unit },
                    dismissLabel = stringResource(android.R.string.cancel),
                    destructive = true,
                )
            }
        }
    }
}

private const val ADD_DIALOG = "plugins_add"

private fun removeKey(url: String) = "plugins_remove:$url"

/** Stands in while the store is being set up (the first second after a cold start). */
private val emptyState = MutableStateFlow(PluginStore.State())

/** "42 scrapers · read 2 hours ago", the last error, or "Reading…". */
private fun repoSummary(env: SettingsEnv, repo: PluginRepo, reading: Boolean): String {
    if (reading) return env.s(R.string.plugins_reading)
    val count = env.activity.resources.getQuantityString(R.plurals.plugins_scrapers, repo.scrapers.size, repo.scrapers.size)
    val now = System.currentTimeMillis()
    val read = when {
        repo.updatedAt <= 0 -> null
        // DateUtils says "0 minutes ago" for the first minute.
        now - repo.updatedAt < DateUtils.MINUTE_IN_MILLIS -> env.s(R.string.plugins_read_now)
        else -> env.s(R.string.plugins_read_when,
            DateUtils.getRelativeTimeSpanString(repo.updatedAt, now, DateUtils.MINUTE_IN_MILLIS).toString())
    }
    val line = listOfNotNull(count, read).joinToString(" · ")
    return repo.error?.let { "$line\n${env.s(R.string.plugins_last_error, it)}" } ?: line
}

/** What it finds and in which languages: "Films and series · fr". */
private fun scraperSummary(env: SettingsEnv, s: PluginScraper): String {
    val kinds = when {
        PluginScraper.TYPE_MOVIE in s.types && PluginScraper.TYPE_TV in s.types -> env.s(R.string.plugins_kind_both)
        PluginScraper.TYPE_TV in s.types -> env.s(R.string.plugins_kind_series)
        else -> env.s(R.string.plugins_kind_movies)
    }
    // How it does here: what it found last time, or why it didn't and how often in a row.
    val run = Plugins.lastRun[s.key]
    val fails = Plugins.failsOf(s.key)
    val why = run?.let { o -> o.error ?: if (o.timedOut) env.s(R.string.plugins_timed_out, o.limitMs / 1000) else null }
    val last = when {
        fails > 1 -> listOfNotNull(env.s(R.string.plugins_fails, fails), why).joinToString(" \u00B7 ")
        why != null -> env.s(R.string.plugins_last_error, why)
        run == null -> null
        run.streams.isEmpty() -> env.s(R.string.plugins_found_none)
        else -> env.s(R.string.plugins_works, run.streams.size)
    }
    return listOfNotNull(
        listOfNotNull(kinds, s.languages.takeIf { it.isNotEmpty() }?.joinToString(", ")).joinToString(" · "),
        s.description,
        last,
    ).joinToString("\n")
}
