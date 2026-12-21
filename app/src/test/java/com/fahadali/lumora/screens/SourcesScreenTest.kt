package com.fahadali.lumora.screens

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.stremio.SourcesSheet
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The sources sheet: the screen before every play. Two addons written for the test answer with the
 * shapes real ones send (a cached 4K, a torrent with seeders, a camera copy, several languages).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class SourcesScreenTest {

    @After fun forget() = FixtureInterceptor.answers.clear()

    @Test fun sourcesCover() = sources("cover")

    @Test @Config(qualifiers = Screens.UNFOLDED)
    fun sourcesUnfolded() = sources("unfolded")

    private fun sources(size: String) {
        Screens.watchdog("sources_$size", 300)
        val pid = Screens.seedStremioProfile()
        val hash = "0123456789abcdef0123456789abcdef0123456"
        addon(
            "https://one.example", "Torrentio",
            stream("[TB+] Torrentio\\n4k DV | HDR", "Inception.2010.2160p.UHD.BluRay.REMUX.DV.HDR10.HEVC.TrueHD.7.1.Atmos-FraMeSToR\\n👤 212 💾 71.4 GB ⚙️ TorrentGalaxy\\n🇬🇧 / 🇮🇹", url = "https://cdn.example/1.mkv"),
            stream("[TB+] Torrentio\\n1080p", "Inception (2010) 1080p BluRay x265 HEVC 10bit AAC 5.1 Hindi English ESub\\n👤 41 💾 3.57 GB ⚙️ 1337x\\n🇬🇧 / 🇮🇳", url = "https://cdn.example/2.mkv"),
            stream("Torrentio\\n1080p", "Inception.2010.1080p.BluRay.x264.YIFY.mp4\\n👤 980 💾 1.85 GB ⚙️ YTS", hash = hash + "1"),
            stream("Torrentio\\n720p", "Inception.2010.720p.WEBRip.x264.AAC-ETRG\\n👤 77 💾 990 MB ⚙️ RARBG", hash = hash + "2"),
        )
        addon(
            "https://two.example", "Comet",
            stream("[TB⚡] Comet 1080p", "Inception.2010.1080p.WEB-DL.DDP5.1.H.264-GRP\\n💾 8.12 GB 🔎 Zilean", url = "https://cdn.example/3.mkv"),
        )
        runBlocking {
            val repo = Screens.app().stremioFor(pid)
            repo.install("https://one.example/manifest.json")
            repo.install("https://two.example/manifest.json")
        }
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Screens.settle(4000)
            scenario.onActivity { a ->
                SourcesSheet.show(a, "Inception", "movie", "tt1375666", onDownload = null) { }
            }
            Screens.settle(3000)
            scenario.onActivity { Screens.captureWindows(it, "sources_${size}_dark") }
        }
    }

    private fun addon(base: String, name: String, vararg streams: String) {
        FixtureInterceptor.answers["$base/manifest.json"] =
            """{"id":"test.$name","name":"$name","version":"1.0.0","types":["movie","series"],"resources":["stream"],"idPrefixes":["tt"],"catalogs":[]}"""
        FixtureInterceptor.answers["$base/stream/movie/tt1375666.json"] = """{"streams":[${streams.joinToString(",")}]}"""
    }

    private fun stream(name: String, title: String, url: String? = null, hash: String? = null): String =
        """{"name":"$name","title":"$title",${if (url != null) "\"url\":\"$url\"" else "\"infoHash\":\"$hash\",\"fileIdx\":0"}}"""
}
