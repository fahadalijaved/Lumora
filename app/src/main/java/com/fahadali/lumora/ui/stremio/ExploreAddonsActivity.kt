package com.fahadali.lumora.ui.stremio

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.app
import com.fahadali.lumora.data.ParentalPin
import com.fahadali.lumora.data.SearchText
import com.fahadali.lumora.data.stremio.ExploreAddon
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.fahadali.lumora.ui.settings.PinDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Explore addons (R2-13, P35): Stremio's own addon lists (Cinemeta's addon catalog,
 * StremioRepository.exploreAddons) in Material 3 Expressive ([ExploreAddonsScreen], W1-EXPLORE):
 * Official and Community groups, each row the addon's logo on an app-icon tile, its name, two
 * lines about it and one action: Install, Configure (it must be set up on its own site first: the
 * browser opens its configure page, and that page's Install link comes back through
 * StremioLinkActivity) or Installed. Filters by what an addon does (All / Sources / Catalogs /
 * Subtitles; the raw manifest types are too messy for chips) and a search (accents and Arabic
 * letter forms ignored). A tap on a row: the whole description, version and types in a sheet, with
 * the same action.
 *
 * Installs run on the app's scope into the profile the page was opened for (a fold can't cancel
 * one), then a notice and one debounced catalog reload (AddonsFragment.reloadSoon); a dead addon
 * says so (addon_failed) and adds nothing. With a parental PIN set, Install and Configure ask it
 * first (P43), through the fold-safe PinDialog (its answer comes back as a fragment result, to the
 * page rebuilt after a fold too). Loading: the M3E loading indicator; offline: one message with
 * Try again. A fold keeps the filter, the search with its words and an open details sheet (the
 * page's saved state). Stremio's Addons page is the reference (behaviour only).
 */
class ExploreAddonsActivity : AppCompatActivity() {

    private val profileId: Long by lazy {
        intent.getLongExtra(EXTRA_PROFILE, -1).takeIf { it >= 0 } ?: app.stremioProfiles.lastProfile
    }
    private val repo by lazy { app.stremioFor(profileId) }

    /** Both lists as Stremio sends them (cleaned), null until they came. */
    private val all = MutableStateFlow<List<ExploreAddon>?>(null)
    /** No list answered: the error, with Try again. */
    private val failed = MutableStateFlow(false)
    private var loadJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The parental PIN asked before an install or a configure page (it survives a fold).
        supportFragmentManager.setFragmentResultListener(PinDialog.KEY_RESULT, this) { _, b -> afterPin(b) }
        val actions = ExploreActions(
            onRetry = { load() },
            onInstall = { requestInstall(it) },
            onConfigure = { requestConfigure(it) },
            onBack = { finish() },
        )
        setContent {
            LumoraTheme {
                val list by all.collectAsStateWithLifecycle()
                val fail by failed.collectAsStateWithLifecycle()
                // This profile's addons (an install lands: Installed) and the installs under way.
                val addons by repo.addons.collectAsStateWithLifecycle()
                val busy by installing.collectAsStateWithLifecycle()
                val ids = remember(addons) { addons.mapTo(HashSet()) { it.manifest.id } }
                val urls = remember(busy) {
                    val prefix = installKey(profileId, "")
                    busy.filter { it.startsWith(prefix) }.mapTo(HashSet()) { it.removePrefix(prefix) }
                }
                ExploreAddonsScreen(ExploreState(list, fail, ids, urls, signedIn = repo.accountEmail != null), actions)
            }
        }
        load()
    }

    // ── Loading ──

    /** Asks for the lists (one ask per profile at a time, on the app's scope: a fold joins it). */
    private fun load() {
        if (loadJob?.isActive == true) return
        failed.value = false
        loadJob = lifecycleScope.launch {
            val result = try {
                loadFor(app, profileId).await()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            all.value = result
            failed.value = result == null
        }
    }

    // ── Install / Configure (the parental PIN first, once it is set) ──

    private fun requestInstall(e: ExploreAddon) {
        val url = e.addon.manifestUrl
        withPin(ExploreList.PIN_INSTALL + url) { install(url) }
    }

    private fun requestConfigure(e: ExploreAddon) {
        val url = e.addon.manifestUrl
        withPin(ExploreList.PIN_CONFIGURE + url) { openConfigure(url) }
    }

    private fun withPin(purpose: String, action: () -> Unit) {
        if (!ParentalPin(this).isSet) return action()
        val fm = M3eDialogFragment.managerOf(this) ?: return
        M3eDialogFragment.show(fm, PinDialog.newInstance(PinDialog.MODE_UNLOCK, purpose), PinDialog.TAG)
    }

    /** The right PIN came back (maybe to the page rebuilt after a fold): what it was asked for. */
    private fun afterPin(result: Bundle) {
        if (result.getString(PinDialog.RESULT_EVENT) != PinDialog.EVENT_UNLOCKED) return
        val purpose = result.getString(PinDialog.RESULT_PURPOSE) ?: return
        ExploreList.urlFrom(purpose, ExploreList.PIN_INSTALL)?.let { install(it); return }
        ExploreList.urlFrom(purpose, ExploreList.PIN_CONFIGURE)?.let { openConfigure(it) }
    }

    /**
     * Installs [url] into this page's profile, on the app's scope (a fold or Back doesn't cancel
     * it). Its row says Installing… meanwhile, then Installed (the profile's addons change); a
     * dead addon says why and adds nothing. One catalog reload after the last of several.
     */
    private fun install(url: String) {
        val app = app
        val pid = profileId
        val key = installKey(pid, url)
        if (key in installing.value) return
        installing.update { it + key }
        app.appScope.launch {
            val outcome = try {
                Result.success(app.stremioFor(pid).install(url))
            } catch (e: CancellationException) {
                installing.update { it - key }
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            withContext(Dispatchers.Main) {
                installing.update { it - key }
                outcome.onSuccess { addon ->
                    AddonsFragment.reloadSoon(app, pid)
                    app.frontActivity?.let { Hud.show(it, it.getString(R.string.addon_installed, addon.manifest.name)) }
                }.onFailure { e ->
                    app.frontActivity?.let {
                        Hud.show(it, it.getString(R.string.addon_failed, e.message ?: e.javaClass.simpleName), long = true)
                    }
                }
            }
        }
    }

    /** The addon's own configure page in the browser; its Install link comes back to the app. */
    private fun openConfigure(manifestUrl: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ExploreList.configureUrl(manifestUrl))))
        } catch (_: ActivityNotFoundException) {
            Hud.show(this, R.string.r2acc_no_browser)
        }
    }

    companion object {
        private const val EXTRA_PROFILE = "profile_id"

        /** Installs under way, "<profile>|<manifest url>": kept across a fold (the rows say so). */
        private val installing = MutableStateFlow<Set<String>>(emptySet())

        private fun installKey(profileId: Long, url: String) = "$profileId|$url"

        /**
         * Where the lists come from: the profile's repository (StremioRepository.exploreAddons).
         * Screen renders hand it a seeded list (the recorded fixtures have no addon catalog).
         */
        @VisibleForTesting
        internal var source: suspend (LumoraApp, Long) -> List<ExploreAddon>? = { app, profileId ->
            app.stremioFor(profileId).exploreAddons()
        }

        /** One ask per profile at a time: the page rebuilt after a fold joins it. */
        private val loads = HashMap<Long, Deferred<List<ExploreAddon>?>>()

        private fun loadFor(app: LumoraApp, profileId: Long): Deferred<List<ExploreAddon>?> = synchronized(loads) {
            loads[profileId]?.takeIf { it.isActive }
                ?: app.appScope.async { source(app, profileId) }.also { d ->
                    loads[profileId] = d
                    d.invokeOnCompletion { synchronized(loads) { if (loads[profileId] === d) loads.remove(profileId) } }
                }
        }

        fun intent(context: Context, profileId: Long): Intent =
            Intent(context, ExploreAddonsActivity::class.java).putExtra(EXTRA_PROFILE, profileId)
    }
}

/** What the Explore page shows, from Stremio's lists (pure: the unit tests read it). */
internal object ExploreList {

    /** The tabs: by what an addon does (ExploreAddon.kinds). */
    enum class Filter(val kind: String?) {
        ALL(null),
        SOURCES(ExploreAddon.KIND_SOURCES),
        CATALOGS(ExploreAddon.KIND_CATALOGS),
        SUBTITLES(ExploreAddon.KIND_SUBTITLES),
    }

    /** A row's button. */
    enum class Action { INSTALL, CONFIGURE, INSTALLED }

    data class Split(val official: List<ExploreAddon>, val community: List<ExploreAddon>) {
        val isEmpty: Boolean get() = official.isEmpty() && community.isEmpty()
    }

    /** What PinDialog was asked for (its purpose), with the addon's address after it. */
    const val PIN_INSTALL = "addons:install:"
    const val PIN_CONFIGURE = "addons:configure:"

    /** Installed when its manifest id is in the profile; else Configure when it must be set up first. */
    fun action(e: ExploreAddon, installedIds: Set<String>): Action = when {
        e.addon.manifest.id in installedIds -> Action.INSTALLED
        e.configurationRequired -> Action.CONFIGURE
        else -> Action.INSTALL
    }

    /**
     * [all] narrowed by [filter] and [query], as Official and Community, each in Stremio's own
     * order. The query is folded like every search here (case, accents, Arabic letter forms,
     * hyphens): every word of it must be in the name or the description.
     */
    fun split(all: List<ExploreAddon>, filter: Filter, query: String): Split {
        val words = words(query)
        val kind = filter.kind
        val kept = all.filter { e -> (kind == null || kind in e.kinds) && (words.isEmpty() || matches(e, words)) }
        return Split(kept.filter { it.official }, kept.filterNot { it.official })
    }

    fun words(query: String): List<String> = SearchText.fold(query).split(' ').filter { it.isNotEmpty() }

    fun matches(e: ExploreAddon, words: List<String>): Boolean {
        val m = e.addon.manifest
        val hay = SearchText.fold(Stremio.decodeEntities(m.name) + " " + (plainText(m.description, keepLines = false) ?: ""))
        return words.all { hay.contains(it) }
    }

    /**
     * An addon's description as plain text: its HTML tags out (a <br> or a paragraph is a line
     * break), entities decoded, spaces tidied. [keepLines]: the lines kept (the details sheet),
     * else one line (a row). Null when nothing is left.
     */
    fun plainText(s: String?, keepLines: Boolean): String? {
        if (s.isNullOrBlank()) return null
        val text = Stremio.decodeEntities(s.replace(BREAK, "\n").replace(TAG, ""))
            .replace("\r\n", "\n").replace('\r', '\n')
        val lines = text.split('\n').map { it.replace(SPACES, " ").trim() }
        val out = if (keepLines) lines.joinToString("\n").replace(BLANK_RUNS, "\n\n").trim()
        else lines.filter { it.isNotEmpty() }.joinToString(" ")
        return out.takeIf { it.isNotBlank() }
    }

    /** The addon's configure page: its address without manifest.json (Addon.base) + /configure. */
    fun configureUrl(manifestUrl: String): String =
        manifestUrl.substringBefore('?').removeSuffix("/manifest.json") + "/configure"

    /** The address in a PIN [purpose] made with [prefix], or null when it is another one. */
    fun urlFrom(purpose: String, prefix: String): String? =
        purpose.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.takeIf { it.isNotBlank() }

    private val BREAK = Regex("(?i)<br\\s*/?>|</p>|<p(\\s[^>]*)?>")
    /** A real tag (a letter or "/" right after "<") or a comment; "1 < 2 and 3 > 2" stays text. */
    private val TAG = Regex("<(?:/?[A-Za-z][^<>]{0,200}|!--.{0,500}?--)>")
    private val SPACES = Regex("[ \\t\\u00A0]+")
    private val BLANK_RUNS = Regex("\\n{3,}")
}
