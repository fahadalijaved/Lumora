package com.fahadali.lumora.tv

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.plugins.PluginRepo
import com.fahadali.lumora.data.plugins.PluginScraper
import com.fahadali.lumora.data.plugins.PluginStore
import com.fahadali.lumora.data.plugins.Plugins
import com.fahadali.lumora.data.stremio.ExploreAddon
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.stremio.AddonsFragment
import com.fahadali.lumora.ui.stremio.ExploreList
import kotlinx.coroutines.launch

/**
 * Plugins on the TV (the phone's page as a panel, 2026-12-23): the repositories followed and a switch per scraper; one that
 * is on is a source in every title's list. A repository comes as a link sent from the phone, or typed.
 */
internal object TvPlugins {
    /** "3 on", or what they are for. */
    fun summary(act: Activity): String {
        val s = Plugins.store?.state?.value ?: return act.getString(R.string.tv_plugins_summary)
        val on = s.repos.sumOf { r -> r.scrapers.count { s.isOn(it) } }
        return if (!s.enabled || on == 0) act.getString(R.string.tv_plugins_summary) else act.resources.getQuantityString(R.plurals.tv_plugins_on, on, on)
    }

    fun show(act: AppCompatActivity, onClosed: () -> Unit) {
        val store = Plugins.store ?: return
        var said: String? = null
        lateinit var panel: TvListPanel
        panel = TvListPanel(act, act.getString(R.string.plugins)) {
            val state = store.state.value
            note(act.getString(R.string.tv_plugins_intro))
            if (!state.loaded) return@TvListPanel
            row("use", act.getString(R.string.plugins_use), on = state.enabled) { act.lifecycleScope.launch { store.setEnabled(!state.enabled) } }
            row("add", act.getString(R.string.plugins_add), act.getString(R.string.tv_link_from_phone), R.drawable.tv_ic_add) { add(act, store) { said = it; panel.refresh() } }
            // How the last typed one went.
            said?.let { note(it, 14) }
            if (state.repos.isEmpty()) note(act.getString(R.string.plugins_none), 18)
            for (repo in state.repos) {
                head(repo.name)
                for (s in repo.scrapers) row("s:" + s.key, s.name, listOfNotNull(kinds(act, s), Plugins.howItDoes(act, s)).joinToString(" · "), on = state.isOn(s), able = state.enabled) { act.lifecycleScope.launch { store.setOn(s, !state.isOn(s)) } }
                val failing = repo.scrapers.filter { state.isOn(it) && Plugins.failing(it) }
                if (failing.isNotEmpty()) row("f:" + repo.url, act.getString(R.string.plugins_off_failing), failing.joinToString(", ") { it.name }, R.drawable.tv_ic_close) {
                    act.lifecycleScope.launch { failing.forEach { store.setOn(it, false) } }
                }
                row("r:" + repo.url, act.getString(if (repo.url in state.refreshing) R.string.plugins_reading else R.string.plugins_refresh), repo.error, R.drawable.tv_ic_refresh, able = repo.url !in state.refreshing) {
                    act.lifecycleScope.launch { store.refresh(repo.url) }
                }
                row("x:" + repo.url, act.getString(R.string.plugins_remove), null, R.drawable.tv_ic_close) {
                    TvMenu.confirm(act, act.getString(R.string.plugins_remove_title, repo.name), act.getString(R.string.plugins_remove_text), act.getString(R.string.plugins_remove), R.drawable.tv_ic_delete) {
                        act.lifecycleScope.launch { store.remove(repo.url) }
                    }
                }
            }
        }
        val follow = act.lifecycleScope.launch { store.state.collect { panel.refresh() } }
        act.lifecycleScope.launch { store.refreshDue() }
        panel.open { follow.cancel(); onClosed() }
    }

    private fun add(act: AppCompatActivity, store: PluginStore, tell: (String) -> Unit) {
        fun name(r: Result<PluginRepo>): Result<String> = r.fold(
            { Result.success(it.name) },
            { Result.failure(IllegalStateException(act.getString(R.string.plugins_add_failed, PluginStore.reason(act, it)))) },
        )
        TvAddFromPhone.link(
            act,
            TvAddFromPhone.LinkAsk(
                act.getString(R.string.plugins_add), act.getString(R.string.tv_link_steps_plugin), act.getString(R.string.tv_link_page_plugin),
                act.getString(R.string.tv_link_page_lead), act.getString(R.string.tv_link_page_field),
            ) { url -> name(store.add(url)) },
            onAdded = {},
            onTyped = {
                TvPrompt.show(act, act.getString(R.string.plugins_add), "", act.getString(R.string.plugins_add_message), link = true) { typed ->
                    act.lifecycleScope.launch {
                        val r = store.add(typed)
                        tell(r.fold({ act.getString(R.string.plugins_added, it.name, it.scrapers.size) }, { act.getString(R.string.plugins_add_failed, PluginStore.reason(act, it)) }))
                    }
                }
            },
        )
    }

    private fun kinds(act: Activity, s: PluginScraper): String = listOfNotNull(
        act.getString(when {
            PluginScraper.TYPE_MOVIE in s.types && PluginScraper.TYPE_TV in s.types -> R.string.plugins_kind_both
            PluginScraper.TYPE_TV in s.types -> R.string.plugins_kind_series
            else -> R.string.plugins_kind_movies
        }),
        s.languages.takeIf { it.isNotEmpty() }?.joinToString(", "),
    ).joinToString(" · ")
}

/** Addons to add, chosen with the remote (the phone's Explore addons): Stremio's own list, an OK each. Or one sent as a link. */
internal object TvAddons {
    fun explore(act: AppCompatActivity, profileId: Long, onClosed: () -> Unit) {
        val stremio = act.app.stremioFor(profileId)
        var all: List<ExploreAddon>? = null
        var asked = false
        val busy = HashSet<String>()
        val said = HashMap<String, String>()
        lateinit var panel: TvListPanel
        fun load() {
            asked = false
            act.lifecycleScope.launch {
                all = stremio.exploreAddons()
                asked = true
                panel.refresh()
            }
        }
        panel = TvListPanel(act, act.getString(R.string.tv_explore)) {
            note(act.getString(R.string.tv_explore_intro))
            val list = all
            if (list == null) {
                if (asked) row("again", act.getString(R.string.retry), act.getString(R.string.tv_explore_failed), R.drawable.tv_ic_refresh) { load(); panel.refresh() }
                else note(act.getString(R.string.loading), 18)
                return@TvListPanel
            }
            // One that must be set up on its own site first can't be, with a remote: those come as a link from the phone.
            val ready = list.filterNot { it.configurationRequired }
            for ((official, part) in listOf(true to ready.filter { it.official }, false to ready.filterNot { it.official })) {
                if (part.isEmpty()) continue
                head(act.getString(if (official) R.string.tv_explore_official else R.string.tv_explore_community))
                for (e in part) {
                    val url = e.addon.manifestUrl
                    val line = said[url] ?: if (url in busy) act.getString(R.string.tv_explore_installing) else ExploreList.plainText(e.addon.manifest.description, keepLines = false)
                    row(url, Stremio.decodeEntities(e.addon.manifest.name), line, on = e.installed) {
                        if (e.installed || url in busy || AddonsFragment.pinRefuses(act)) return@row
                        busy += url
                        said -= url
                        panel.refresh()
                        act.app.appScope.launch {
                            val r = runCatching { stremio.install(url) }
                            act.runOnUiThread {
                                busy -= url
                                r.onSuccess { AddonsFragment.reloadSoon(act.app, profileId) }.onFailure { said[url] = act.getString(R.string.addon_failed, it.message ?: it.javaClass.simpleName) }
                                act.lifecycleScope.launch { all = stremio.exploreAddons() ?: all; panel.refresh() }
                            }
                        }
                    }
                }
            }
        }
        panel.open(onClosed)
        load()
    }

    /** From the phone, or typed: for the ones with a link of their own (a debrid key in it is long). */
    fun link(act: ComponentActivity, profileId: Long, onDone: () -> Unit) {
        if (AddonsFragment.pinRefuses(act)) return
        TvAddFromPhone.link(
            act,
            TvAddFromPhone.LinkAsk(
                act.getString(R.string.tv_install_addon), act.getString(R.string.tv_link_steps_addon), act.getString(R.string.tv_link_page_addon),
                act.getString(R.string.tv_link_page_lead), act.getString(R.string.tv_link_page_field),
            ) { url ->
                runCatching { act.app.stremioFor(profileId).install(url) }.fold(
                    { AddonsFragment.reloadSoon(act.app, profileId); Result.success(it.manifest.name) },
                    { Result.failure(IllegalStateException(act.getString(R.string.addon_failed, it.message ?: it.javaClass.simpleName))) },
                )
            },
            onAdded = onDone,
            onTyped = { AddonsFragment.promptInstall(act, act.lifecycleScope, null) },
        )
    }
}
