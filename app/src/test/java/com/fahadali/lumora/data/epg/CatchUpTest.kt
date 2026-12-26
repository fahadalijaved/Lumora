package com.fahadali.lumora.data.epg

import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.xtream.XtreamClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class CatchUpTest {
    private val now = 1_766_770_000_000L
    private val start = now - 2 * 3_600_000L
    private val end = start + 5_400_000L
    private val m3u = PlaylistEntity(name = "L", source = "http://tv.example/list.m3u")
    private fun ch(url: String = "http://tv.example/live/1.ts", type: String? = null, source: String? = null, days: Int? = 3, id: Long? = null) =
        ChannelEntity(playlistId = 1, position = 0, name = "One", groupTitle = "G", url = url, catchup = type, catchupSource = source, catchupDays = days, streamId = id)
    private fun url(c: ChannelEntity) = CatchUp.url(c, m3u, null, start, end, now)

    @Test fun onlyWhatTheChannelStillKeeps() {
        val c = ch(id = 7)
        assertTrue(CatchUp.possible(c, start, now))
        assertFalse("not begun yet", CatchUp.possible(c, now + 1, now))
        assertFalse("too long ago", CatchUp.possible(c, now - 3 * CatchUp.DAY_MS, now))
        assertFalse("keeps nothing", CatchUp.possible(ch(days = 0, id = 7), start, now))
        assertEquals(now - 3 * CatchUp.DAY_MS, CatchUp.since(c, now))
        assertEquals(now, CatchUp.since(ch(days = null, id = 7), now))
    }

    @Test fun anXtreamChannelInItsServersTime() {
        val client = XtreamClient(OkHttpClient(), "http://tv.example:8080/".toHttpUrl(), "u", "p", "ua")
        val p = m3u.copy(serverTimezone = "UTC", xtreamUser = "u", xtreamPass = "p")
        val got = CatchUp.url(ch(id = 7), p, client, start, end, now)
        assertTrue(got, got!!.startsWith("http://tv.example:8080/timeshift/u/p/90/") && got.endsWith("/7.ts"))
    }

    @Test fun theWaysAListSaysIt() {
        val s = start / 1000
        assertEquals("http://a/rec?from=$s&len=5400", url(ch(type = "default", source = "http://a/rec?from=\${start}&len={duration}")))
        assertEquals("http://tv.example/live/1.ts?utc=$s&min=90", url(ch(type = "append", source = "?utc={utc}&min={duration:60}")))
        assertEquals("http://tv.example/live/1.ts?utc=$s&lutc=${now / 1000}", url(ch(type = "shift")))
        assertEquals("http://tv.example/live/1.ts?t=1&utc=$s&lutc=${now / 1000}", url(ch(url = "http://tv.example/live/1.ts?t=1")))
        assertEquals("http://f/one/timeshift_abs-$s.ts?token=x", url(ch(url = "http://f/one/mpegts?token=x", type = "flussonic")))
        assertEquals("http://f/one/index-$s-5400.m3u8", url(ch(url = "http://f/one/index.m3u8", type = "fs")))
        assertNull("a way without its address", url(ch(type = "default")))
        assertFalse(CatchUp.possible(ch(type = "append"), start, now))
    }

    @Test fun datesAndWordsItDoesNotKnow() {
        // 2025-12-26 17:26:40 UTC
        val t = 1_766_770_000_000L
        assertEquals("2025/12/26/17-26-40", CatchUp.fill("{Y}/{m}/{d}/{H}-{M}-{S}", t, t, t, ZoneOffset.UTC))
        assertEquals("20251226172640", CatchUp.fill("\${start:YmdHMS}", t, t, t, ZoneOffset.UTC))
        assertEquals("7200 {else}", CatchUp.fill("{offset} {else}", t - 7_200_000, t, t, ZoneOffset.UTC))
    }
}
