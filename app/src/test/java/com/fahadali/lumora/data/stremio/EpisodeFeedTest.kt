package com.fahadali.lumora.data.stremio

import com.fahadali.lumora.data.db.WatchProgressEntity
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InterruptedIOException
import java.net.URLDecoder
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The episode feed (R2-04, B4) against fixture answers shaped like Cinemeta's last-videos /
 * calendar-videos (metasDetailed, null entries for unknown ids, specials mixed in, episodes a few
 * days ahead, The Office's season dated 2001) and a fake app around it.
 */
class EpisodeFeedTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dir: File = java.nio.file.Files.createTempDirectory("episode-feed").toFile()

    @After fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private val day = FeedRules.DAY_MS
    private val t0 = Instant.parse("2026-10-24T12:00:00Z").toEpochMilli()

    // ── Fixtures ──

    private val cinemeta: Addon = Addon(
        "https://v3-cinemeta.strem.io/manifest.json",
        StremioClient.parseManifest(JsonParser.parseString(
            """{"id":"com.linvo.cinemeta","name":"Cinemeta","version":"3.0.13","types":["movie","series"],
               "idPrefixes":["tt"],"resources":["catalog","meta","addon_catalog"],
               "catalogs":[
                 {"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre"},{"name":"skip"}]},
                 {"type":"series","id":"last-videos","name":"Last videos","extra":[{"name":"lastVideosIds","isRequired":true,"optionsLimit":100}]},
                 {"type":"series","id":"calendar-videos","name":"Calendar videos","extra":[{"name":"calendarVideosIds","isRequired":true,"optionsLimit":100}]}
               ]}""",
        ).asJsonObject),
    )

    private fun iso(t: Long) = Instant.ofEpochMilli(t).toString()

    private fun ep(show: String, s: Int, e: Int, released: Long?, name: String = "Episode $e") =
        """{"id":"$show:$s:$e","season":$s,"episode":$e,"name":"$name",""" +
            (if (released != null) """"released":"${iso(released)}",""" else "") +
            """"thumbnail":"https://episodes.metahub.space/$show/$s/$e/w780.jpg"}"""

    private fun meta(id: String, name: String, eps: List<String>, status: String = "Continuing") =
        """{"id":"$id","type":"series","name":"$name","poster":"https://images.metahub.space/poster/small/$id/img",""" +
            """"logo":"https://images.metahub.space/logo/medium/$id/img","status":"$status","videos":[${eps.joinToString(",")}]}"""

    private fun key(show: String) = Stremio.key(Stremio.TYPE_SERIES, show)
    private fun key(show: String, s: Int, e: Int) = Stremio.key(Stremio.TYPE_SERIES, "$show:$s:$e")

    private class FakeEnv(var addons: List<Addon>) : EpisodeFeed.Env {
        var now = 0L
        var stremio = true
        var myList = listOf<String>()
        var resume = listOf<String>()
        var ticks = setOf<String>()
        val last = HashMap<String, String>()
        val calendar = HashMap<String, String>()
        /** Null: answer from [last] / [calendar]; else throw this. */
        var failWith: ((String) -> Exception?)? = null
        val calls = CopyOnWriteArrayList<String>()
        val rows = HashMap<String, Long>()
        val resumeRows = HashSet<String>()
        val saved = CopyOnWriteArrayList<WatchProgressEntity>()
        var notify = setOf<String>()
        /** Show key -> when it was removed from Continue watching. */
        val dismissed = HashMap<String, Long>()

        override fun now() = now
        override fun dismissedAt(showKey: String) = dismissed[showKey]
        override suspend fun isStremio() = stremio
        override fun addons() = addons
        override suspend fun myListShows(limit: Int) = myList.take(limit)
        override suspend fun resumeShows() = resume
        override fun ticked() = ticks
        override suspend fun get(url: String): String {
            calls += url
            failWith?.invoke(url)?.let { throw it }
            val src = if ("/last-videos/" in url) last else calendar
            return """{"metasDetailed":[${idsOf(url).joinToString(",") { src[it] ?: "null" }}]}"""
        }
        override suspend fun showRowId(showKey: String) = rows[showKey]
        override suspend fun hasResumeRow(showId: String, showRowId: Long?) = showId in resumeRows
        override suspend fun saveUpNext(row: WatchProgressEntity) {
            saved += row
            // Continue watching now has it.
            FeedRules.showIdOf(row.url)?.let { resumeRows += it }
        }
        override fun upNextLabels(ep: FeedEpisode) = "${ep.episode}. ${ep.title}" to "${ep.showName} · Season ${ep.season}"
        override fun notifySet() = notify
        override fun setNotifySet(keys: Set<String>) { notify = keys }
        override fun log(message: String, e: Throwable?) = Unit

        companion object {
            fun idsOf(url: String): List<String> =
                URLDecoder.decode(url.substringAfter("Ids=").substringBefore(".json"), "UTF-8").split(',')
        }
    }

    private fun env() = FakeEnv(listOf(cinemeta)).also { it.now = t0 }

    private fun feed(env: FakeEnv, file: File? = null) =
        EpisodeFeed(PROFILE, env, file, scope, retryDelayMs = 0, saveDelayMs = 0)

    private fun EpisodeFeed.newOf(show: String): List<String> =
        state.value?.newByShow?.get(key(show)).orEmpty().map { "S${it.season}E${it.episode}" }

    // ── The "new" rule ──

    @Test fun specialsAndEpisodesNotOutYetAreNotNew() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt100"))
        env.ticks = setOf(key("tt100", 1, 1), key("tt100", 1, 2), key("tt100", 1, 3))
        env.last["tt100"] = meta("tt100", "The Bear", listOf(
            ep("tt100", 1, 3, t0 - 9 * day),
            ep("tt100", 1, 4, t0 - 2 * day),
            // last-videos lists episodes a few days ahead (Simpsons S38E4 on the 26th, asked on the 24th).
            ep("tt100", 1, 5, t0 + 2 * day),
            // A special, out yesterday.
            ep("tt100", 0, 9, t0 - day),
        ))
        val f = feed(env)
        assertNotNull(f.refresh())
        assertEquals(listOf("S1E4"), f.newOf("tt100"))
        assertTrue(f.isNew(key("tt100", 1, 4)))
        assertFalse(f.isNew(key("tt100", 1, 5)))
        assertFalse(f.isNew(key("tt100", 0, 9)))
        assertEquals(1, f.newCount(key("tt100")))
        // An episode's key finds its show too.
        assertEquals(1, f.newCount(key("tt100", 1, 4)))
        val e = f.state.value!!.newByShow[key("tt100")]!!.single()
        assertEquals("The Bear", e.showName)
        assertEquals("tt100:1:4", e.videoId)
        assertEquals(key("tt100", 1, 4), e.episodeKey)
        assertEquals("https://episodes.metahub.space/tt100/1/4/w780.jpg", e.still)
    }

    @Test fun showOrderIsSeasonAndEpisodeNotTheDates() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt200"), key("tt300"))
        // The Office: its whole season 9 is dated 2001-01-31.
        val office = Instant.parse("2001-01-31T00:00:00Z").toEpochMilli()
        env.last["tt200"] = meta("tt200", "The Office", (1..5).map { ep("tt200", 9, it, office) }, status = "Ended")
        env.ticks = setOf(key("tt200", 9, 3), key("tt300", 2, 2))
        // Dates out of order: S2E1 is dated the latest, but it comes before the furthest-ticked S2E2.
        env.last["tt300"] = meta("tt300", "Slow Horses", listOf(
            ep("tt300", 2, 1, t0 - 1 * day),
            ep("tt300", 2, 2, t0 - 10 * day),
            ep("tt300", 2, 3, t0 - 5 * day),
        ))
        val f = feed(env)
        assertNotNull(f.refresh())
        assertEquals(emptyList<String>(), f.newOf("tt200"))
        assertEquals(listOf("S2E3"), f.newOf("tt300"))
        // The Office's episodes are nowhere near "coming up" either.
        assertTrue(f.state.value!!.upcoming.none { it.showKey == key("tt200") })
    }

    @Test fun theTwentyOneDayWindowAndTheBaseline() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt400"))
        val eps = mutableListOf(
            ep("tt400", 1, 1, t0 - 40 * day),
            ep("tt400", 1, 2, t0 - 25 * day),
            ep("tt400", 1, 3, t0 - 3 * day),
        )
        env.last["tt400"] = meta("tt400", "Severance", eps)
        val f = feed(env)
        assertNotNull(f.refresh())
        // First sight: only the last 21 days, not the whole back catalogue.
        assertEquals(listOf("S1E3"), f.newOf("tt400"))

        // A month on, an episode out 25 days ago is still new: it came after the show's baseline.
        env.now = t0 + 30 * day
        eps += ep("tt400", 1, 4, t0 + 5 * day)
        env.last["tt400"] = meta("tt400", "Severance", eps)
        assertNotNull(f.refresh(force = true))
        assertEquals(listOf("S1E4"), f.newOf("tt400"))
    }

    @Test fun tickedAndSeenEpisodesAreNotNew() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt100"))
        env.ticks = setOf(key("tt100", 1, 3))
        env.last["tt100"] = meta("tt100", "The Bear", listOf(
            ep("tt100", 1, 3, t0 - 9 * day),
            ep("tt100", 1, 4, t0 - 3 * day),
            ep("tt100", 1, 5, t0 - 2 * day),
        ))
        val f = feed(env)
        assertNotNull(f.refresh())
        assertEquals(listOf("S1E4", "S1E5"), f.newOf("tt100"))

        env.ticks = env.ticks + key("tt100", 1, 4)
        f.recompute()
        assertEquals(listOf("S1E5"), f.newOf("tt100"))

        val keys = f.newEpisodeKeys(key("tt100"))
        f.markSeen(key("tt100"))
        assertEquals(emptyList<String>(), f.newOf("tt100"))
        assertFalse(f.isNew(key("tt100", 1, 5)))
        assertEquals(0, f.newCount(key("tt100")))

        f.unmarkSeen(keys)
        assertEquals(listOf("S1E5"), f.newOf("tt100"))

        f.markAllSeen()
        assertTrue(f.state.value!!.newByShow.isEmpty())
    }

    // ── Coming up ──

    @Test fun upcomingIsADayBackToFortyFiveDaysAheadByDate() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt100"))
        env.ticks = setOf(key("tt100", 1, 9))
        env.calendar["tt100"] = meta("tt100", "The Bear", listOf(
            ep("tt100", 1, 5, t0 - 2 * day),          // too long ago
            ep("tt100", 1, 7, t0 + 10 * day),
            ep("tt100", 1, 6, t0 - day / 2),          // out this morning: still shown
            ep("tt100", 1, 8, t0 + 50 * day),         // too far ahead
            ep("tt100", 0, 1, t0 + day),              // a special
            ep("tt100", 1, 9, t0 + 3 * day),          // already ticked
            ep("tt100", 1, 11, null),                 // no date
        ))
        // last-videos' own future episode counts too (once).
        env.last["tt100"] = meta("tt100", "The Bear", listOf(ep("tt100", 1, 7, t0 + 10 * day), ep("tt100", 1, 10, t0 + 20 * day)))
        val f = feed(env)
        assertNotNull(f.refresh())
        assertEquals(listOf("tt100:1:6", "tt100:1:7", "tt100:1:10"), f.state.value!!.upcoming.map { it.videoId })
    }

    // ── Fetching ──

    @Test fun idsGoFiftyAtATimeAndAtMostAHundred() = runBlocking {
        val ids = (1..101).map { "tt$it" }
        assertEquals(listOf(50, 50, 1), FeedRules.chunks(ids, EpisodeFeed.CHUNK).map { it.size })

        val env = env()
        env.myList = ids.map { key(it) }
        val f = feed(env)
        assertNotNull(f.refresh())
        // 100 shows (Cinemeta cuts a list at 100): two requests per catalog, one after another.
        assertEquals(4, env.calls.size)
        assertEquals(2, env.calls.count { "/last-videos/" in it })
        assertTrue(env.calls.all { FakeEnv.idsOf(it).size <= 50 })
        assertEquals(100, env.calls.filter { "/last-videos/" in it }.sumOf { FakeEnv.idsOf(it).size })
        assertFalse(env.calls.any { "tt101" in FakeEnv.idsOf(it) })
        // The comma as Addon.url sends it (Cinemeta takes %2C).
        assertTrue(env.calls.first().startsWith("https://v3-cinemeta.strem.io/catalog/series/last-videos/lastVideosIds=tt1%2Ctt2%2C"))
    }

    @Test fun nullEntriesAreSkipped() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt1"), key("tt2"), key("tt3"))
        env.last["tt2"] = meta("tt2", "Only One", listOf(ep("tt2", 1, 1, t0 - day)))
        val f = feed(env)
        assertNotNull(f.refresh())
        assertEquals(listOf("S1E1"), f.newOf("tt2"))
        assertEquals(setOf(key("tt2")), f.state.value!!.newByShow.keys)
    }

    @Test fun onlyImdbShowsAreFollowedInPriorityOrder() {
        val ticks = setOf(key("tt9", 1, 1), key("tt9", 1, 2), key("tt8", 1, 1), "stremio:movie:tt7", "kitsu:1:1", key("kitsu:44:3"))
        val followed = FeedRules.followed(
            myList = listOf(key("tt1"), "stremio:series:tmdb:1399", key("tt2")),
            resume = listOf(key("tt3", 1, 4), "http://iptv/series/1.mkv", key("tt1", 2, 2)),
            ticked = ticks,
            statuses = emptyMap(),
            now = t0,
            max = 100,
        )
        // My List, then resume points, then ticked shows (most ticks first); no films, no Kitsu / TMDB ids.
        assertEquals(listOf("tt1", "tt2", "tt3", "tt9", "tt8"), followed.asked)
    }

    @Test fun quietEndedShowsAreLeftOutAndAskedAgainAfterThirtyDays() = runBlocking {
        val env = env()
        env.ticks = setOf(key("tt500", 3, 10))
        env.myList = listOf(key("tt100"))
        val old = t0 - 2 * 365 * day
        env.last["tt500"] = meta("tt500", "Ended Show", listOf(ep("tt500", 3, 10, old)), status = "Ended")
        env.last["tt100"] = meta("tt100", "The Bear", listOf(ep("tt100", 1, 1, t0 - day)))
        val f = feed(env)
        assertNotNull(f.refresh())
        assertTrue(env.calls.first().contains("tt500"))

        env.calls.clear()
        env.now = t0 + day
        assertNotNull(f.refresh(force = true))
        assertTrue(env.calls.isNotEmpty())
        assertTrue(env.calls.none { "tt500" in FakeEnv.idsOf(it) })

        env.calls.clear()
        env.now = t0 + 31 * day
        assertNotNull(f.refresh(force = true))
        assertTrue(env.calls.any { "tt500" in FakeEnv.idsOf(it) })
    }

    @Test fun aFreshAnswerIsNotAskedAgainUnlessANewShowIsFollowed() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt100"))
        env.last["tt100"] = meta("tt100", "The Bear", listOf(ep("tt100", 1, 1, t0 - day)))
        val f = feed(env)
        assertNotNull(f.refresh())
        val asked = env.calls.size
        env.now = t0 + 60 * 60 * 1000
        assertNotNull(f.refresh())
        assertEquals(asked, env.calls.size)

        env.myList = listOf(key("tt200"), key("tt100"))
        assertNotNull(f.refresh())
        assertTrue(env.calls.size > asked)
    }

    @Test fun aFailedRefreshKeepsTheLastStateAndIsNeverStored() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt100"))
        env.last["tt100"] = meta("tt100", "The Bear", listOf(ep("tt100", 1, 1, t0 - day)))
        val file = File(dir, "$PROFILE.json")
        val f = feed(env, file)
        val good = f.refresh()
        assertNotNull(good)
        f.flush()
        val stored = file.readText()

        // A 503: asked once more, then the refresh gives up; the last answer stays, the file too.
        env.now = t0 + 7 * 60 * 60 * 1000
        env.last["tt100"] = meta("tt100", "The Bear", emptyList())
        env.calls.clear()
        env.failWith = { FeedHttpException(503) }
        assertNull(f.refresh(force = true))
        assertEquals(2, env.calls.size)
        assertEquals(good, f.state.value)
        assertEquals(stored, file.readText())

        // A 404 isn't asked again.
        env.calls.clear()
        env.failWith = { FeedHttpException(404) }
        assertNull(f.refresh(force = true))
        assertEquals(1, env.calls.size)

        // A timeout once, then an answer: one retry is enough.
        env.calls.clear()
        var first = true
        env.failWith = { if (first) { first = false; InterruptedIOException("timeout") } else null }
        assertNotNull(f.refresh(force = true))
        assertTrue(f.state.value!!.newByShow.isEmpty())
    }

    @Test fun aStoredCopyAnswersBeforeTheNetwork() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt100"))
        // E1 out two days ago: new, and outside Coming up's day-back window (exactly a day back is still in it).
        env.last["tt100"] = meta("tt100", "The Bear", listOf(ep("tt100", 1, 1, t0 - 2 * day), ep("tt100", 1, 2, t0 + 3 * day)))
        val file = File(dir, "$PROFILE.json")
        val f = feed(env, file)
        assertNotNull(f.refresh())
        f.flush()

        val env2 = env().also { it.failWith = { FeedHttpException(500) } }
        val again = feed(env2, file)
        again.awaitLoaded()
        assertEquals(listOf("S1E1"), again.newOf("tt100"))
        assertTrue(again.isNew(key("tt100", 1, 1)))
        assertEquals(listOf("tt100:1:2"), again.state.value!!.upcoming.map { it.videoId })
        assertEquals(f.state.value!!.fetchedAt, again.state.value!!.fetchedAt)
    }

    // ── Up next for a new episode ──

    @Test fun upNextIsWrittenOnceAndNeverAgainAfterItIsRemoved() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt100"))
        env.ticks = (1..3).map { key("tt100", 1, it) }.toSet()
        env.last["tt100"] = meta("tt100", "The Bear", (1..4).map { ep("tt100", 1, it, t0 - (5 - it) * day, name = "Ep $it") })
        val file = File(dir, "$PROFILE.json")
        val f = feed(env, file)
        // No row for the show yet: nothing written, and nothing remembered either.
        assertNotNull(f.refresh())
        assertTrue(env.saved.isEmpty())

        env.rows[key("tt100")] = 7L
        env.now += 60_000
        assertNotNull(f.refresh(force = true))
        val row = env.saved.single()
        assertEquals(key("tt100", 1, 4), row.url)
        assertEquals(PROFILE, row.playlistId)
        assertEquals(7L, row.detailsChannelId)
        assertEquals(0L, row.durationMs)
        assertEquals("4. Ep 4", row.title)
        assertEquals("The Bear · Season 1", row.subtitle)
        assertEquals("https://episodes.metahub.space/tt100/1/4/w780.jpg", row.poster)

        // The user removes the card: it doesn't come back, not even after a restart.
        env.resumeRows.clear()
        env.now += 60_000
        assertNotNull(f.refresh(force = true))
        assertEquals(1, env.saved.size)
        f.flush()
        val again = feed(env, file)
        env.now += 60_000
        assertNotNull(again.refresh(force = true))
        assertEquals(1, env.saved.size)
    }

    @Test fun aShowRemovedFromContinueWatchingIsNotBroughtBackByUpNext() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt100"))
        env.rows[key("tt100")] = 7L
        env.ticks = (1..2).map { key("tt100", 1, it) }.toSet()
        env.last["tt100"] = meta("tt100", "The Bear", (1..3).map { ep("tt100", 1, it, t0 - (4 - it) * day) })
        // The player wrote "Up next E3" itself; the user removed it from Continue watching.
        env.dismissed[key("tt100")] = t0
        val f = feed(env)
        assertNotNull(f.refresh())
        assertTrue(env.saved.isEmpty())

        // An episode that comes out after the removal still gets its card.
        env.ticks = env.ticks + key("tt100", 1, 3)
        env.now += 2 * day
        env.last["tt100"] = meta("tt100", "The Bear", (1..4).map { ep("tt100", 1, it, if (it < 4) t0 - (4 - it) * day else t0 + day) })
        assertNotNull(f.refresh(force = true))
        assertEquals(listOf(key("tt100", 1, 4)), env.saved.map { it.url })
    }

    @Test fun upNextOnlyForTheEpisodeRightAfterTheLastOneWatched() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt100"), key("tt200"), key("tt300"))
        env.rows[key("tt100")] = 1L
        env.rows[key("tt200")] = 2L
        env.rows[key("tt300")] = 3L
        // tt100: watched E1 only, E2 / E3 are old, E4 is new: not the next one, no Up next.
        env.ticks = setOf(key("tt100", 1, 1), key("tt200", 1, 10), key("tt300", 2, 1))
        env.last["tt100"] = meta("tt100", "A", (1..4).map { ep("tt100", 1, it, if (it < 4) t0 - 90 * day else t0 - day) })
        // tt200: the season finale was watched; the next season's E1 (only it is listed) follows it.
        env.last["tt200"] = meta("tt200", "B", listOf(ep("tt200", 2, 1, t0 - day)))
        // tt300: already in Continue watching.
        env.resumeRows += "tt300"
        env.last["tt300"] = meta("tt300", "C", listOf(ep("tt300", 2, 1, t0 - 8 * day), ep("tt300", 2, 2, t0 - day)))
        val f = feed(env)
        assertNotNull(f.refresh())
        assertEquals(listOf(key("tt200", 2, 1)), env.saved.map { it.url })
    }

    // ── Notifications ──

    @Test fun notificationsAnnounceOnlyWhatComesOutAfterAndOnce() = runBlocking {
        val env = env()
        env.myList = listOf(key("tt100"))
        val eps = mutableListOf(ep("tt100", 1, 1, t0 - 2 * day))
        env.last["tt100"] = meta("tt100", "The Bear", eps)
        val f = feed(env)
        assertNotNull(f.refresh())
        f.setNotify(key("tt100"), true)
        assertTrue(f.notifyOn(key("tt100")))
        assertTrue(f.hasNotify())
        // Already new when it was turned on: not announced.
        assertTrue(f.pendingNotifications().isEmpty())

        env.now = t0 + 7 * 60 * 60 * 1000
        eps += ep("tt100", 1, 2, t0 + 60 * 60 * 1000)
        env.last["tt100"] = meta("tt100", "The Bear", eps)
        assertNotNull(f.refresh())
        assertEquals(listOf("tt100:1:2"), f.pendingNotifications().map { it.videoId })
        f.markNotified(f.pendingNotifications().map { it.episodeKey })
        assertTrue(f.pendingNotifications().isEmpty())

        f.setNotify(key("tt100"), false)
        assertFalse(f.notifyOn(key("tt100")))
    }

    // ── No feed ──

    @Test fun withoutTheCatalogsNothingIsAsked() = runBlocking {
        val env = env()
        env.addons = emptyList()
        env.myList = listOf(key("tt100"))
        val f = feed(env)
        val s = f.refresh(force = true)
        assertNotNull(s)
        assertFalse(s!!.available)
        assertTrue(env.calls.isEmpty())
    }

    @Test fun anIptvPlaylistGetsAnEmptyUnavailableFeed() = runBlocking {
        val env = env()
        env.stremio = false
        val f = feed(env)
        f.awaitLoaded()
        assertEquals(false, f.state.value?.available)
        assertTrue(f.state.value!!.upcoming.isEmpty())
        assertFalse(f.refresh()!!.available)
        assertTrue(env.calls.isEmpty())
    }

    private companion object {
        const val PROFILE = 3L
    }
}
