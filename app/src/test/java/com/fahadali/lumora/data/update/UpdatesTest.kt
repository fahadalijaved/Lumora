package com.fahadali.lumora.data.update

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The update channels (2026-12-21). A release build follows `releases/latest`, a debug build the
 * rolling `nightly` pre-release; each only ever sees its own, because the two are different apps
 * signed with different keys.
 *
 * Written after the debug channel shipped unable to find anything: nothing held [Updates.parse],
 * [Updates.versionOf] or [Updates.compare] together, so a rolling tag that carried no version
 * silently answered "You have the newest version" on every build.
 */
@RunWith(RobolectricTestRunner::class)
class UpdatesTest {

    /** The debug channel as GitHub really answers it: one tag, replaced in place every push. */
    private fun nightlyJson(version: String = "0.1.1.62") = JSONObject(
        """
        {
          "tag_name": "nightly",
          "name": "Nightly (debug channel)",
          "draft": false,
          "prerelease": true,
          "body": "Lumora debug $version, built from `9040651` on main.",
          "html_url": "https://github.com/fahadalijaved/Lumora/releases/tag/nightly",
          "assets": [
            {"name": "Lumora-debug-$version-arm64-v8a.apk", "browser_download_url": "https://x/a", "size": 56329934},
            {"name": "Lumora-debug-$version-armeabi-v7a.apk", "browser_download_url": "https://x/b", "size": 54083368},
            {"name": "Lumora-debug-$version-x86_64.apk", "browser_download_url": "https://x/c", "size": 56887501},
            {"name": "Lumora-debug-$version.apk", "browser_download_url": "https://x/d", "size": 90901318},
            {"name": "SHA256SUMS", "browser_download_url": "https://x/s", "size": 397}
          ]
        }
        """.trimIndent(),
    )

    private fun stableJson(tag: String = "v0.1.1") = JSONObject(
        """
        {
          "tag_name": "$tag",
          "draft": false,
          "prerelease": false,
          "body": "notes",
          "html_url": "https://github.com/fahadalijaved/Lumora/releases/tag/$tag",
          "assets": [
            {"name": "Lumora-0.1.1-arm64-v8a.apk", "browser_download_url": "https://x/a", "size": 1},
            {"name": "Lumora-0.1.1.apk", "browser_download_url": "https://x/d", "size": 2},
            {"name": "SHA256SUMS", "browser_download_url": "https://x/s", "size": 3}
          ]
        }
        """.trimIndent(),
    )

    /** THE bug: a rolling tag is not a version, so the version comes out of the APK names. */
    @Test fun aRollingTagTakesItsVersionFromTheFiles() {
        val release = Updates.parse(nightlyJson(), allowPrerelease = true)!!
        assertEquals("nightly", release.tag)
        assertEquals("0.1.1.62", release.version)
        assertTrue("0.1.1.62 is after 0.1.1.61", Updates.compare(release.version, "0.1.1.61-debug") > 0)
        assertEquals("the same build is not an update", 0, Updates.compare(release.version, "0.1.1.62-debug"))
    }

    /** A version tag is still read straight off the tag. */
    @Test fun aVersionTagIsTheVersion() {
        assertEquals("0.1.1", Updates.parse(stableJson(), allowPrerelease = false)!!.version)
        assertEquals("0.1.1", Updates.versionOf("v0.1.1", emptyList()))
    }

    /** The release build never sees the debug channel's pre-release, whatever it is tagged. */
    @Test fun aReleaseBuildRefusesAPrerelease() {
        assertNull(Updates.parse(nightlyJson(), allowPrerelease = false))
    }

    /** A draft is nobody's update. */
    @Test fun aDraftIsNeverOffered() {
        val draft = stableJson().put("draft", true)
        assertNull(Updates.parse(draft, allowPrerelease = true))
    }

    /** The phone downloads the file built for it, not the 90 MB universal one. */
    @Test fun theAbiFileIsPreferredOverTheUniversalOne() {
        val release = Updates.parse(nightlyJson(), allowPrerelease = true)!!
        val asset = Updates.assetFor(release)!!
        assertTrue(
            "picked ${asset.name} for ${android.os.Build.SUPPORTED_ABIS.joinToString()}",
            android.os.Build.SUPPORTED_ABIS.any { asset.name.contains("-$it.") },
        )
    }

    /** A release with no file for this phone still offers the universal APK. */
    @Test fun theUniversalApkIsTheFallback() {
        val only = Updates.Release(
            tag = "nightly",
            version = "0.1.1.62",
            notes = "",
            assets = listOf(Updates.Asset("Lumora-debug-0.1.1.62.apk", "https://x/d", 1)),
            pageUrl = "",
        )
        assertEquals("Lumora-debug-0.1.1.62.apk", Updates.assetFor(only)!!.name)
    }

    /** Versions compare the way people read them, and a suffix never makes a build look older. */
    @Test fun versionsCompareAsPeopleReadThem() {
        assertTrue(Updates.compare("0.2.0", "0.1.9") > 0)
        assertTrue(Updates.compare("0.1.10", "0.1.9") > 0)
        assertTrue(Updates.compare("0.1.1.62", "0.1.1") > 0)
        assertEquals(0, Updates.compare("0.1.1", "v0.1.1"))
        assertEquals(0, Updates.compare("0.1.1.62-debug", "0.1.1.62"))
    }

    /** The nightly's notes: only what changed, as plain text, no channel boilerplate. */
    @Test fun theDialogShowsWhatsNewAsPlainText() {
        val md = """
            Lumora debug 0.1.1.69, built from `79d59af` on main.

            ## What's new

            - Home's rows sit on the **breathing field** again
            - The `nightly` channel
              finds its updates

            ---

            This is the **debug channel**: these APKs are `com.fahadali.lumora.debug`, signed with
            the shared debug key.
        """.trimIndent()
        assertEquals(
            "• Home's rows sit on the breathing field again\n• The nightly channel finds its updates",
            Updates.dialogNotes(md),
        )
    }

    /** A release without a "What's new" heading is shown whole, its Markdown dropped and its lines joined. */
    @Test fun aWholeReleaseReadsAsText() {
        val md = """
            Lumora can now update itself.

            ## Fixed

            - **A profile photo went in sideways.** It is applied *now*, see
              [the notes](https://example.com).
        """.trimIndent()
        assertEquals(
            "Lumora can now update itself.\n\nFixed\n• A profile photo went in sideways. It is applied now, see the notes.",
            Updates.dialogNotes(md),
        )
    }

    // ── The TV app's own releases ──

    private fun release(tag: String, vararg files: String, draft: Boolean = false) = JSONObject()
        .put("tag_name", tag).put("draft", draft).put("prerelease", tag.startsWith("tv-"))
        .put("assets", org.json.JSONArray(files.map { JSONObject().put("name", it).put("browser_download_url", "https://example.com/$it") }))

    @Test
    fun theTvTakesTheNewestOfItsOwnReleases() {
        val all = org.json.JSONArray(listOf(
            release("v0.2.0", "Lumora-0.2.0-arm64-v8a.apk"),
            release("tv-v0.1.9", "Lumora-TV-0.1.9-arm64-v8a.apk"),
            release("tv-v0.1.10", "Lumora-TV-0.1.10-arm64-v8a.apk"),
            release("tv-v0.3.0", "Lumora-TV-0.3.0-arm64-v8a.apk", draft = true),
            release("nightly", "Lumora-debug-0.2.0.300-arm64-v8a.apk"),
        ))
        val r = Updates.newestTv(all)!!
        assertEquals("tv-v0.1.10", r.tag)
        assertEquals("0.1.10", r.version)
        assertNull(Updates.newestTv(org.json.JSONArray(listOf(release("v0.2.0", "Lumora-0.2.0.apk")))))
    }

    @Test
    fun aPhoneNeverTakesATvRelease() {
        // They are pre-releases, which the phone's own channel refuses whatever GitHub answers.
        assertNull(Updates.parse(release("tv-v0.1.9", "Lumora-TV-0.1.9-arm64-v8a.apk")))
    }

    @Test
    fun theTvNightlySaysItsVersionInItsFiles() {
        assertEquals("0.1.2.25", Updates.versionOf("tv-nightly", listOf(Updates.Asset("Lumora-TV-debug-0.1.2.25-arm64-v8a.apk", "u", 1))))
    }
}
