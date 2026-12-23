package com.fahadali.lumora.tv

import android.content.Context
import android.content.Intent
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.stremio.MetaPreview
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.data.stremio.toTransientRow
import com.fahadali.lumora.tv.TvSpeech.Ask
import com.fahadali.lumora.tv.TvSpeech.Place
import com.fahadali.lumora.ui.details.PersonRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Doing what was said ([TvSpeech.Ask]): a title that is clearly the one meant opens (a film asked to play, plays), a genre
 * opens its grid, a person their films, a channel plays; anything less sure is Search, with the words in it.
 */
internal object TvVoiceAct {
    private const val EXTRA_SAID = "tv_said"
    private const val EXTRA_SPOKEN = "tv_spoken"

    /** Said over another screen: the main one answers it. */
    fun intent(context: Context, said: String, spoken: String?): Intent = Intent(context, TvMainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_SAID, said).putExtra(EXTRA_SPOKEN, spoken)

    /** What [intent] asks for in words: ours, or the assistant's "search for ... on Lumora" / "play ... on Lumora". */
    fun said(intent: Intent?): Pair<String, String?>? {
        val i = intent ?: return null
        i.getStringExtra(EXTRA_SAID)?.takeIf { it.isNotBlank() }?.let { return it to i.getStringExtra(EXTRA_SPOKEN) }
        val query = i.getStringExtra(android.app.SearchManager.QUERY)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when (i.action) {
            Intent.ACTION_SEARCH, "com.google.android.gms.actions.SEARCH_ACTION" -> query to null
            android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> "play $query" to null
            else -> null
        }
    }

    /** [heard]: the recogniser's readings, the surest first. False: nothing to be done with it. */
    suspend fun run(act: TvMainActivity, heard: List<String>, spoken: String?): Boolean {
        val said = heard.firstOrNull { it.isNotBlank() } ?: return false
        val p = act.active.value ?: return false
        return when (val ask = TvSpeech.parse(said)) {
            Ask.Nothing -> false
            is Ask.Go -> go(act, ask.place)
            Ask.Pick -> {
                act.go(TvMainActivity.NAV_HOME)
                (act.currentPage as? TvHomePage)?.surprise() == true
            }
            is Ask.Genre -> genre(act, p, ask) || find(act, p, said, ask.genre, spoken, play = false)
            is Ask.Person -> person(act, p, ask, spoken) || find(act, p, said, ask.name, spoken, play = false)
            is Ask.Channel -> channel(act, p, ask.name, spoken, sure = false) || find(act, p, said, ask.name, spoken, play = true)
            is Ask.Play -> find(act, p, said, ask.title, spoken, play = true)
            is Ask.Find -> find(act, p, said, ask.title, spoken, play = false)
        }
    }

    private fun go(act: TvMainActivity, place: Place): Boolean {
        val nav = when (place) {
            Place.HOME -> TvMainActivity.NAV_HOME
            Place.MOVIES -> TvMainActivity.NAV_MOVIES
            Place.SERIES -> TvMainActivity.NAV_SERIES
            Place.LIVE -> TvMainActivity.NAV_LIVE
            Place.LIBRARY -> TvMainActivity.NAV_LIBRARY
            Place.SETTINGS -> TvMainActivity.NAV_SETTINGS
            Place.IPTV -> return act.active.value?.isStremio == false || act.switchKind()
            Place.STREMIO -> return act.active.value?.isStremio == true || act.switchKind()
        }
        // Live TV said on a Stremio profile without channels: the channels are the playlist's.
        if (!act.shows(nav)) return act.switchKind()
        act.go(nav)
        return true
    }

    private fun genre(act: TvMainActivity, p: PlaylistEntity, ask: Ask.Genre): Boolean {
        if (!p.isStremio) return false
        val kind = if (ask.series == true) Kind.SERIES else Kind.MOVIE
        fun key(s: String) = s.lowercase().filter { it.isLetter() }.removeSuffix("s")
        val same = mapOf("scifi" to setOf("scifi", "sciencefiction"), "family" to setOf("family", "kid", "children"))
        val want = key(ask.genre)
        val options = TvRowsSource(act).genres(p, kind)
        val found = options.firstOrNull { key(it) == want } ?: options.firstOrNull { key(it) in same[want].orEmpty() } ?: options.firstOrNull { key(it).contains(want) } ?: return false
        val title = act.getString(R.string.tv_r3_rows_genre_title, found, act.getString(if (kind == Kind.SERIES) R.string.tv_series else R.string.tv_movies))
        act.startActivity(TvGridActivity.genreIntent(act, p.id, kind, found, title))
        return true
    }

    private suspend fun person(act: TvMainActivity, p: PlaylistEntity, ask: Ask.Person, spoken: String?): Boolean {
        if (!p.isStremio) return false
        val name = names(act, ask.name, spoken).let { all -> (all.firstOrNull { it.person } ?: all.firstOrNull())?.text } ?: return false
        val found = quietly { act.app.stremioFor(p.id).titlesWith(name, look = true) } ?: return false
        if (found.isEmpty) return false
        val known = name.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase() } }
        TvPersonPanel.show(act, p.id, TvPerson(known, PersonRole.CAST, null, null), null)
        return true
    }

    /** [sure]: only a channel by exactly that name (a title was asked for). */
    private suspend fun channel(act: TvMainActivity, p: PlaylistEntity, name: String, spoken: String?, sure: Boolean): Boolean {
        val lists = listOf(p) + act.playlistsFlow.value.filter { it.id != p.id && !it.isStremio && !act.app.profileLock.isLocked(it.id) }
        for (n in names(act, name, spoken).map { it.text }) for (list in lists) {
            // The whole name first, then by its first word ("geo news" is "Geo News HD PK" somewhere).
            val rows = quietly { act.repo.searchTitles(list.id, Kind.LIVE, n).ifEmpty { act.repo.searchTitles(list.id, Kind.LIVE, n.substringBefore(' ')) } }.orEmpty()
            val best = rows.maxByOrNull { TvSpeech.alike(n, it.name) } ?: continue
            if (TvSpeech.alike(n, best.name) < if (sure) 1f else 0.5f) continue
            act.openCard(TvCard.Live(best))
            return true
        }
        return false
    }

    private suspend fun find(act: TvMainActivity, p: PlaylistEntity, said: String, title: String, spoken: String?, play: Boolean): Boolean {
        if (!p.isStremio && channel(act, p, title, spoken, sure = true)) return true
        // The title as it was read, then everything that was said: "Watch Dogs" is a title too.
        val whole = TvSpeech.clean(said)
        val names = names(act, title, spoken).map { it.text } + listOfNotNull(whole.takeIf { it != title && !SpokenNames.needed(it) })
        var first: String? = null
        for (n in names.distinct().take(4)) {
            val rows = titles(act, p, n)
            if (rows.isNotEmpty() && first == null) first = n
            val best = rows.withIndex().maxByOrNull { (i, r) -> TvSpeech.alike(n, r.name) - i * 0.01f }?.value ?: continue
            val sure = TvSpeech.alike(n, best.name)
            if (sure >= if (play) 0.8f else 1f) {
                com.fahadali.lumora.ui.search.RecentSearches(act.app.settings.prefs).add(p.isStremio, best.name)
                if (play && best.kind == Kind.MOVIE) TvPeek.play(act, best, resume = act.repo.progressFor(best.playlistId, best.url)?.let { it.positionMs > 0 } == true)
                else TvNav.open(act, best)
                return true
            }
        }
        act.go(TvMainActivity.NAV_SEARCH)
        return (act.currentPage as? TvSearchPage)?.say(first ?: names.firstOrNull() ?: title) == true
    }

    /** Films and series called [q], this profile's own and its addons'. */
    private suspend fun titles(act: TvMainActivity, p: PlaylistEntity, q: String): List<ChannelEntity> {
        val local = quietly { act.repo.searchTitles(p.id, Kind.MOVIE, q, 12) + act.repo.searchTitles(p.id, Kind.SERIES, q, 12) }.orEmpty()
        if (!p.isStremio) return local
        val stremio = act.app.stremioFor(p.id)
        if (!stremio.canSearch()) return local
        var found: List<MetaPreview> = emptyList()
        quietly { withTimeoutOrNull(SEARCH_MS) { stremio.searchProgress(q).collect { found = it.items } } }
        return found.filter { it.type == Stremio.TYPE_MOVIE || it.type == Stremio.TYPE_SERIES }.map { it.toTransientRow(p.id, 0) } + local
    }

    /** What [text] may be called in the catalogues: itself in Latin letters, else its English name, else its sounds. */
    private suspend fun names(act: TvMainActivity, text: String, spoken: String?): List<SpokenNames.Name> {
        if (!SpokenNames.needed(text)) return listOf(SpokenNames.Name(text, false))
        val known = SpokenNames.english(act.app.http, text, spoken)
        return known + listOfNotNull(SpokenNames.latin(text)?.let { SpokenNames.Name(it, false) }) + SpokenNames.Name(text, false)
    }

    private suspend fun <T> quietly(ask: suspend () -> T): T? = try {
        ask()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("TvVoice", "voice search", e)
        null
    }

    private const val SEARCH_MS = 6_000L
}
