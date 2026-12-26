package com.fahadali.lumora.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.LumoraDatabase
import com.fahadali.lumora.data.db.PlaylistEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ListSaverTest {
    private lateinit var db: LumoraDatabase
    private var mine = 0L
    private var other = 0L

    @Before fun open() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LumoraDatabase::class.java).allowMainThreadQueries().build()
        mine = db.playlists().insert(PlaylistEntity(name = "Mine", source = "http://a/"))
        other = db.playlists().insert(PlaylistEntity(name = "Other", source = "http://b/"))
    }

    @After fun close() = db.close()

    private fun row(n: Int, position: Int = n, group: String = "G", name: String = "Film $n", playlist: Long = mine) =
        ChannelEntity(playlistId = playlist, position = position, name = name, groupTitle = group, url = "u$n", logo = "l", kind = Kind.MOVIE, rating = "7.5")

    private suspend fun all(playlist: Long = mine) = db.channels().byIds(db.channels().idsOf(playlist)).sortedBy { it.position }

    private suspend fun refresh(rows: List<ChannelEntity>) {
        val saver = ListSaver.of(db, mine)
        rows.chunked(700).forEach { saver.save(it) }
        saver.dropGone()
    }

    @Test fun theListIsWhatCameAndWhatStaysKeepsItsRow() = runBlocking {
        val alien = row(1, playlist = other)
        db.channels().insertAll(listOf(alien))
        refresh((0 until 2_500).map { row(it) })
        val first = all().associateBy { it.url }
        assertEquals(2_500, first.size)

        // 0..99 gone, 100 renamed, 101 in another category, 5000..5009 new; everything else as it was.
        val next = (100 until 2_500).map { n -> if (n == 100) row(n, name = "Renamed") else if (n == 101) row(n, group = "H") else row(n) } +
            (5_000 until 5_010).map { row(it) }
        refresh(next)
        val second = all()
        assertEquals(next, second.map { it.copy(id = 0) })
        for (r in second.filter { it.url in first }) assertEquals("its row is the same one", first.getValue(r.url).id, r.id)
        assertEquals("another playlist's rows are left alone", listOf(alien), all(other).map { it.copy(id = 0) })
    }

    @Test fun anUpdateThatBringsNothingNewWritesNothing() = runBlocking {
        val rows = (0 until 1_500).map { row(it) }
        refresh(rows)
        fun writes() = db.openHelper.writableDatabase.query("SELECT total_changes()").use { it.moveToFirst(); it.getLong(0) }
        val before = writes()
        refresh(rows)
        assertEquals(before, writes())
    }

    @Test fun oneAddressInTwoCategoriesIsTwoRows() = runBlocking {
        val rows = listOf(row(1, 0, "A"), row(1, 1, "B"), row(2, 2, "B"))
        refresh(rows)
        assertEquals(rows, all().map { it.copy(id = 0) })
        val ids = all().associate { it.groupTitle + it.url to it.id }
        // The first of the two goes: the other stays the row it was.
        refresh(rows.drop(1).mapIndexed { i, r -> r.copy(position = i) })
        assertEquals(listOf("B", "B"), all().map { it.groupTitle })
        assertTrue(all().all { ids[it.groupTitle + it.url] == it.id })
    }

    @Test fun categoriesInTheProvidersOrderWithoutTheAdultOnes() = runBlocking {
        refresh(listOf(row(1, 0, "News"), row(2, 1, "XXX | Late"), row(3, 2, "Films"), row(4, 3, "Films"), row(5, 4, "Action")))
        suspend fun groups(hide: Boolean) = db.channels().observeGroups(mine, Kind.MOVIE, hide).first().map { it.name to it.count }
        assertEquals(listOf("News" to 1, "XXX | Late" to 1, "Films" to 2, "Action" to 1), groups(false))
        assertEquals(listOf("News" to 1, "Films" to 2, "Action" to 1), groups(true))
    }

    @Test fun aHiddenGroupIsGoneFromEverywhereButItsOwnNameAndTheFavourites() = runBlocking {
        refresh(listOf(row(1, 0, "News"), row(2, 1, "Radio"), row(3, 2, "News"), row(4, 3, "Radio")))
        val prefs = CategoryPrefs(ApplicationProvider.getApplicationContext<android.content.Context>().getSharedPreferences("groups", 0))
        prefs.setHidden(mine, Kind.MOVIE, "Radio", true)
        prefs.setHidden(mine, CategoryPrefs.ONE, "u3", true)
        prefs.mirror(db.hiddenGroups())
        db.channels().addFavorite(com.fahadali.lumora.data.db.FavoriteEntity(mine, "u2"))
        suspend fun zap(group: String?, favourites: Boolean = false) = db.channels().channelsForZapping(mine, Kind.MOVIE, group, favourites, false).map { it.url }
        assertEquals("all channels", listOf("u1"), zap(null))
        assertEquals("a channel hidden itself", listOf("u1"), zap("News"))
        assertEquals("asked for by name", listOf("u2", "u4"), zap("Radio"))
        assertEquals("a favourite stays one", listOf("u2"), zap(null, favourites = true))
        assertEquals(listOf("u1"), db.channels().search(mine, Kind.MOVIE, "Film", 10, false).map { it.url })
        assertEquals(listOf("u1"), db.channels().observeTopRated(mine, Kind.MOVIE, 10, false).first().map { it.url })
        prefs.showOnly(mine, Kind.MOVIE, listOf("News", "Radio"), null)
        prefs.mirror(db.hiddenGroups())
        assertEquals("shown again", listOf("u1", "u2", "u4"), zap(null))
    }

    @Test fun aHalfSavedListIsCarriedOn() = runBlocking {
        ListSaver.of(db, mine).save((0 until 800).map { row(it) })
        refresh((0 until 2_000).map { row(it) })
        assertEquals((0 until 2_000).map { row(it) }, all().map { it.copy(id = 0) })
    }
}
