package com.fahadali.lumora.data.epg

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.ProgrammeEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EventClustersTest {

    @Test fun titlesNormaliseToOneEvent() {
        assertEquals("arsenal v chelsea", EventClusters.normalise("LIVE: Premier League: Arsenal vs Chelsea (R)"))
        assertEquals("arsenal v chelsea", EventClusters.normalise("Arsenal v. Chelsea"))
        assertEquals("arsenal v chelsea", EventClusters.normalise("Live Arsenal - Chelsea"))
    }

    private fun ch(id: Long, name: String, key: String) =
        ChannelEntity(id = id, playlistId = 1, position = id.toInt(), name = name, groupTitle = "Sports", url = "http://x/$id", kind = Kind.LIVE, tvgId = key)

    private fun prog(key: String, title: String, start: Long, end: Long) =
        ProgrammeEntity(playlistId = 1, channelKey = key, startMs = start, endMs = end, title = title, description = null)

    @Test fun clustersBySameTitleAndStartAndRanksTheLanguage() {
        val now = 1_000_000L
        val chans = listOf(ch(1, "AR: beIN 1 HD", "b1"), ch(2, "EN: Sky Sports FHD", "s1"), ch(3, "EN: TNT 4K", "t1"), ch(4, "News", "n1"))
        val byKey = chans.groupBy { it.tvgId!! }
        val programmes = listOf(
            prog("b1", "Arsenal vs Chelsea", now - 60_000, now + 6_000_000),
            prog("s1", "LIVE: Arsenal v Chelsea", now - 120_000, now + 6_000_000),
            prog("t1", "Arsenal - Chelsea", now + 300_000, now + 6_000_000),
            prog("n1", "Live Event", now - 60_000, now + 60_000),
            // Same title, a later airing: its own (and alone, so not an event).
            prog("n1", "Arsenal v Chelsea", now + 10_000_000, now + 16_000_000),
        )
        val events = EventClusters.cluster(programmes, byKey, now, "en")
        assertEquals(1, events.size)
        assertEquals(listOf(3L, 2L, 1L), events[0].feeds.map { it.id })
        assertTrue(events[0].startMs <= now)
    }
}
