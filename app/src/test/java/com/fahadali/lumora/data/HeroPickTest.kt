package com.fahadali.lumora.data

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class HeroPickTest {

    private fun title(n: Int, kind: String = Kind.MOVIE, rating: String? = "7.0") = ChannelEntity(
        playlistId = 3,
        position = n,
        name = "Title $n",
        groupTitle = "Popular",
        url = "stremio:${if (kind == Kind.SERIES) "series" else "movie"}:tt${1_000_000 + n}",
        kind = kind,
        rating = rating,
    )

    private val pool = (0 until 60).map { title(it) }

    @Test
    fun `the same all day, whatever order the candidates come in`() {
        val a = HeroPick.pick(pool, "2026-10-25", 3, interleave = false)
        val b = HeroPick.pick(pool.reversed(), "2026-10-25", 3, interleave = false)
        val c = HeroPick.pick(pool.shuffled(java.util.Random(7)), "2026-10-25", 3, interleave = false)
        assertEquals(HeroPick.TAKE, a.size)
        assertEquals(a.map { it.url }, b.map { it.url })
        assertEquals(a.map { it.url }, c.map { it.url })
    }

    @Test
    fun `different the next day and for another profile`() {
        val today = HeroPick.pick(pool, "2026-10-25", 3, interleave = false).map { it.url }
        val tomorrow = HeroPick.pick(pool, "2026-10-26", 3, interleave = false).map { it.url }
        val otherProfile = HeroPick.pick(pool, "2026-10-25", 4, interleave = false).map { it.url }
        assertNotEquals(today, tomorrow)
        assertNotEquals(today, otherProfile)
        // Not just reordered: other titles come up.
        assertTrue((tomorrow - today.toSet()).isNotEmpty())
    }

    @Test
    fun `titles that leave or arrive only move themselves`() {
        val picked = HeroPick.pick(pool, "2026-10-25", 3, interleave = false)
        val pickedUrls = picked.map { it.url }
        // Three titles that weren't picked leave (watched, dropped from a catalog): nothing changes.
        val unpicked = pool.filter { it.url !in pickedUrls }.take(3).map { it.url }.toSet()
        val fewer = HeroPick.pick(pool.filter { it.url !in unpicked }, "2026-10-25", 3, interleave = false)
        assertEquals(pickedUrls, fewer.map { it.url })
        // Three new titles arrive: at most three of the day's picks give way, the rest keep their order.
        val more = HeroPick.pick(pool + (100 until 103).map { title(it) }, "2026-10-25", 3, interleave = false).map { it.url }
        val stayed = more.filter { it in pickedUrls }
        assertTrue(stayed.size >= HeroPick.TAKE - 3)
        assertEquals(pickedUrls.filter { it in stayed }, stayed)
        // One of the picks leaves (now in Continue watching): the others stay, in order.
        val without = HeroPick.pick(pool.filter { it.url != pickedUrls[2] }, "2026-10-25", 3, interleave = false).map { it.url }
        assertEquals(pickedUrls - pickedUrls[2], without.take(HeroPick.TAKE - 1))
    }

    @Test
    fun `better rated titles come up more often`() {
        val good = (0 until 20).map { title(it, rating = "8.8") }
        val weak = (20 until 40).map { title(it, rating = "5.2") }
        var goodPicks = 0
        var all = 0
        for (d in 1..28) {
            val picks = HeroPick.pick(good + weak, "2026-02-%02d".format(d), 3, interleave = false)
            goodPicks += picks.count { it.rating == "8.8" }
            all += picks.size
        }
        assertTrue("good: $goodPicks of $all", goodPicks >= all * 0.9)
    }

    @Test
    fun `films and series alternate on Home`() {
        val films = (0 until 30).map { title(it, Kind.MOVIE) }
        val shows = (30 until 60).map { title(it, Kind.SERIES) }
        val picks = HeroPick.pick(films + shows, "2026-10-25", 3, interleave = true)
        assertEquals(HeroPick.TAKE, picks.size)
        picks.zipWithNext().forEach { (a, b) -> assertNotEquals(a.kind, b.kind) }
        // One kind runs out: the other fills the rest.
        val fewShows = HeroPick.pick(films + shows.take(2), "2026-10-25", 3, interleave = true)
        assertEquals(HeroPick.TAKE, fewShows.size)
        assertEquals(2, fewShows.count { it.kind == Kind.SERIES })
    }

    @Test
    fun `one card per url and never more than asked`() {
        val dupes = pool.take(5) + pool.take(5).map { it.copy(id = 99, groupTitle = "Featured") }
        val picks = HeroPick.pick(dupes, "2026-10-25", 3, interleave = false)
        assertEquals(5, picks.size)
        assertEquals(5, picks.map { it.url }.distinct().size)
        assertEquals(3, HeroPick.pick(pool, "2026-10-25", 3, interleave = false, limit = 3).size)
        assertTrue(HeroPick.pick(emptyList(), "2026-10-25", 3, interleave = true).isEmpty())
    }

    @Test
    fun `ratings and weights`() {
        assertEquals(7.4, HeroPick.rating("7.4")!!, 1e-9)
        assertEquals(7.4, HeroPick.rating("7,4")!!, 1e-9)
        assertEquals(7.4, HeroPick.rating("7.4/10")!!, 1e-9)
        assertNull(HeroPick.rating("0"))
        assertNull(HeroPick.rating(""))
        assertNull(HeroPick.rating(null))
        // Unrated counts as 6.5: (6.5 - 5)^2.
        assertEquals(2.25, HeroPick.weight(null), 1e-9)
        assertEquals(0.25, HeroPick.weight("3.0"), 1e-9)
        assertEquals(16.0, HeroPick.weight("9.9"), 1e-9)
        val u = HeroPick.unit("2026-10-25", 3, "stremio:movie:tt1")
        assertTrue(u > 0.0 && u < 1.0)
        assertEquals(u, HeroPick.unit("2026-10-25", 3, "stremio:movie:tt1"), 0.0)
    }

    @Test
    fun `the day is the phone's own date`() {
        // 2026-10-25 23:30 UTC is already the 26th in Dubai.
        val ms = java.time.Instant.parse("2026-10-25T23:30:00Z").toEpochMilli()
        assertEquals("2026-10-25", HeroPick.day(ms, ZoneId.of("UTC")))
        assertEquals("2026-10-26", HeroPick.day(ms, ZoneId.of("Asia/Dubai")))
    }
}
