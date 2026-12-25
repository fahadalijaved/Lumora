package com.fahadali.lumora.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.WatchProgressEntity
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** Stremio's account server, as far as the library goes: it keeps the items it is given. */
object FakeAccount : Interceptor {
    val items = ConcurrentHashMap<String, JsonObject>()
    val puts = java.util.concurrent.atomic.AtomicInteger()

    /** Set: the account has an addon (its list takes 1.5 s), and each of its catalogs takes this long to answer. */
    @Volatile var catalogMs: Long? = null

    private const val MANIFEST = """{"id":"slow","name":"Slow","version":"1.0.0","resources":["catalog"],"types":["movie"],"idPrefixes":["tt"],
        "catalogs":[{"type":"movie","id":"a","name":"A"},{"type":"movie","id":"b","name":"B"}]}"""

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val body = okio.Buffer().also { req.body?.writeTo(it) }.readUtf8()
        val result = when (req.url.pathSegments.last()) {
            "datastoreGet" -> {
                val ask = JsonParser.parseString(body).asJsonObject
                val ids = ask.getAsJsonArray("ids").map { it.asString }
                JsonArray().apply { items.values.filter { ask.get("all").asBoolean || it.get("_id").asString in ids }.forEach { add(it.deepCopy()) } }
            }
            "datastorePut" -> {
                JsonParser.parseString(body).asJsonObject.getAsJsonArray("changes").forEach { items[it.asJsonObject.get("_id").asString] = it.asJsonObject }
                puts.incrementAndGet()
                JsonObject().apply { addProperty("success", true) }
            }
            "addonCollectionGet" -> catalogMs?.let {
                Thread.sleep(1_500)
                JsonParser.parseString("""{"addons":[{"transportUrl":"https://slow.example.com/manifest.json","manifest":$MANIFEST}]}""").asJsonObject
            }
            else -> null
        }
        val slow = catalogMs
        val addon = when {
            slow == null || result != null -> null
            "catalog" in req.url.pathSegments -> { Thread.sleep(slow); """{"metas":[{"id":"tt0000001","type":"movie","name":"One"}]}""" }
            else -> null
        }
        if (addon != null) return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("x")
            .body(addon.toResponseBody("application/json".toMediaType())).build()
        val text = result?.let { JsonObject().apply { add("result", it) }.toString() }.orEmpty()
        return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(if (result == null) 404 else 200).message("x")
            .body(text.toResponseBody("application/json".toMediaType())).build()
    }
}

class SignedInApp : LumoraApp() {
    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(this, Configuration.Builder().build())
        super.onCreate()
    }

    override fun extraInterceptors(): List<Interceptor> = listOf(FakeAccount)
}

/**
 * Continue watching of a profile signed in to Stremio (the owner, 2026-12-25: films watched half way were in it neither on the
 * TV nor on the phone). Two profiles on one account stand for the two devices.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = SignedInApp::class)
class SignedInWatchingTest {
    private val app = ApplicationProvider.getApplicationContext<SignedInApp>()
    private val repo get() = app.repository
    private val film = "stremio:movie:tt0133093"
    private val hour = 3_600_000L

    @Before fun clean() {
        FakeAccount.items.clear()
        FakeAccount.puts.set(0)
        FakeAccount.catalogMs = null
    }

    private suspend fun device(name: String): PlaylistEntity {
        val p = repo.createStremioProfile(name)
        app.secrets.edit().putString("stremio_auth_key_${p.id}", "key").commit()
        app.settings.prefs.edit().putString("stremio_account_email_${p.id}", "me@example.com").commit()
        app.database.playlists().updateAfterRefresh(p.id, 10, System.currentTimeMillis())
        return repo.getPlaylist(p.id)!!
    }

    private suspend fun watch(p: PlaylistEntity, url: String, at: Long, of: Long) {
        val before = FakeAccount.puts.get()
        repo.saveProgress(p.id, url, at, of, WatchProgressEntity(url = url, positionMs = at, durationMs = of, playlistId = p.id, title = "The Matrix"))
        withTimeout(10_000) { while (FakeAccount.puts.get() == before) delay(20) }
    }

    private suspend fun opens(p: PlaylistEntity) {
        app.settings.activePlaylistId = p.id
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))
        repo.catchUp()
    }

    private suspend fun watching(p: PlaylistEntity) = repo.observeContinueWatching(p.id).first().map { it.url to it.positionMs }

    @Test fun aFilmLeftHalfWayStaysAndReachesTheOtherDevice() = runBlocking {
        val tv = device("TV"); val phone = device("Phone")
        watch(tv, film, hour, 2 * hour)
        assertEquals("on the TV, at once", listOf(film to hour), watching(tv))
        opens(tv)
        assertEquals("on the TV, after the account was asked", listOf(film to hour), watching(tv))
        opens(phone)
        assertEquals("on the phone", listOf(film to hour), watching(phone))
        opens(phone); opens(tv)
        assertEquals(listOf(film to hour), watching(phone))
        assertEquals(listOf(film to hour), watching(tv))
        assertEquals("Play resumes", hour, repo.progressFor(phone.id, film)?.positionMs)
    }

    /** A pull's indicator waits for this, not for the catalogs. */
    @Test fun theAccountsAnswerIsTold() = runBlocking {
        val tv = device("TV"); val phone = device("Phone")
        watch(tv, film, hour, 2 * hour)
        assertEquals(null, repo.accountIn.value[phone.id])
        opens(phone)
        assertEquals(android.os.SystemClock.elapsedRealtime(), repo.accountIn.value[phone.id])
        assertEquals("already in the row by then", listOf(film to hour), watching(phone))
    }

    /** The owner, 2026-12-25: "why updating takes so much if i swipe down to update". */
    @Test fun aSwipeDownHasTheFilmsLongBeforeASlowAddonAnswers() = runBlocking {
        val tv = device("TV"); val phone = device("Phone")
        watch(tv, film, hour, 2 * hour)
        FakeAccount.catalogMs = 4_000
        val start = System.nanoTime()
        fun ms() = (System.nanoTime() - start) / 1_000_000
        val whole = async(Dispatchers.IO) { repo.refresh(phone.id); ms() }
        withTimeout(20_000) { repo.accountIn.first { phone.id in it } }
        val films = ms()
        assertEquals(listOf(film to hour), watching(phone))
        val rows = whole.await()
        println("swipe down: films in $films ms, every row in $rows ms")
        assertTrue("films $films ms, rows $rows ms", rows >= 5_500 && films < 1_500)
    }

    /** "its quicker the first time": the second swipe's films waited for the whole first refresh. */
    @Test fun aSecondSwipeDoesNotWaitForTheFirstOnesRows() = runBlocking<Unit> {
        val tv = device("TV"); val phone = device("Phone")
        FakeAccount.catalogMs = 3_000
        assertTrue(repo.askAccount(phone.id))
        val first = async(Dispatchers.IO) { repo.refresh(phone.id) }
        delay(200)
        watch(tv, film, hour, 2 * hour)
        val start = System.nanoTime()
        assertTrue(repo.askAccount(phone.id))
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals(listOf(film to hour), watching(phone))
        assertTrue("the first refresh is still on its way", first.isActive)
        assertTrue("$ms ms", ms < 1_500)
        first.await()
    }

    @Test fun aSignedOutProfileLeavesItToTheRefresh() = runBlocking {
        val p = repo.createStremioProfile("Guest")
        app.database.playlists().updateAfterRefresh(p.id, 10, System.currentTimeMillis())
        assertEquals(false, repo.askAccount(p.id))
    }

    @Test fun aFilmTheAccountCallsFinishedOrRemovedIsWatchedAgain() = runBlocking {
        val tv = device("TV"); val phone = device("Phone")
        // Seen to its end long ago, and taken out of the Library.
        val old = Instant.now().minusSeconds(86_400 * 90).toString()
        FakeAccount.items["tt0133093"] = JsonParser.parseString(
            """{"_id":"tt0133093","type":"movie","name":"The Matrix","removed":true,"temp":false,"_ctime":"$old","_mtime":"$old",
               "state":{"lastWatched":"$old","timeOffset":0,"duration":${2 * hour},"video_id":"tt0133093","timesWatched":1,"flaggedWatched":1}}""",
        ).asJsonObject
        watch(tv, film, hour, 2 * hour)
        opens(tv); opens(phone)
        assertEquals(listOf(film to hour), watching(tv))
        assertEquals(listOf(film to hour), watching(phone))
    }

    @Test fun furtherOnTheOtherDevice() = runBlocking {
        val tv = device("TV"); val phone = device("Phone")
        watch(tv, film, hour, 2 * hour)
        opens(phone)
        delay(30)
        watch(phone, film, hour + 600_000, 2 * hour)
        opens(tv)
        assertEquals(listOf(film to hour + 600_000), watching(tv))
    }
}
