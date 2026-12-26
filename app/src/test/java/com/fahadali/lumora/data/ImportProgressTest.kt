package com.fahadali.lumora.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.db.Kind
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Collections

/** A provider with a long list of films. */
object LongProvider : Interceptor {
    const val FILMS = 4_500
    private val films = (1..FILMS).joinToString(",", "[", "]") { """{"stream_id":$it,"name":"Film $it","category_id":"1","container_extension":"mp4"}""" }

    override fun intercept(chain: Interceptor.Chain): Response {
        val body = when (chain.request().url.queryParameter("action")) {
            null -> """{"user_info":{"auth":1,"status":"Active","allowed_output_formats":["ts"]},"server_info":{}}"""
            "get_vod_categories" -> """[{"category_id":"1","category_name":"All"}]"""
            "get_vod_streams" -> films
            else -> "[]"
        }
        return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("-").body(body.toResponseBody()).build()
    }
}

class LongProviderApp : LumoraApp() {
    override fun extraInterceptors(): List<Interceptor> = listOf(LongProvider)
}

/** The owner's TV saved a long list for minutes and said only "Updating…" (2026-12-26). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = LongProviderApp::class)
class ImportProgressTest {
    @Test fun anImportSaysHowFarItIsAndThenNothing() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<LumoraApp>()
        WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().build())
        val id = app.repository.addXtream("Long", "http://tv.example:8080/", "u", "p", null)
        val seen = Collections.synchronizedList(ArrayList<ImportProgress.Step?>())
        val watch = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) { ImportProgress.of(id).collect { seen += it } }
        assertEquals(LongProvider.FILMS, app.repository.refresh(id))
        watch.cancel()
        val saving = seen.filterNotNull().filter { it.fraction != null }
        assertTrue("it said what it saved: $seen", saving.isNotEmpty() && saving.all { it.kind == Kind.MOVIE && it.saved in 1..LongProvider.FILMS })
        assertEquals("only ever forward", saving.map { it.fraction!! }.sorted(), saving.map { it.fraction })
        assertTrue(saving.all { it.fraction!! in 0f..1f })
        assertNull("over", seen.last())
        assertEquals("Saving · Movies · 4,000", ImportProgress.line(app, ImportProgress.Step(Kind.MOVIE, saved = 4_000, fraction = 0.9f)))
    }
}
