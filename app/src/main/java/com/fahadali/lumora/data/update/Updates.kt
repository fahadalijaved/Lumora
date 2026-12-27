package com.fahadali.lumora.data.update

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.preference.PreferenceManager
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.app
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Lumora updates itself: the app asks GitHub for the newest release, downloads the APK built for
 * THIS phone's architecture and hands it to the system installer ([UpdateInstaller]). Nobody has to
 * open a browser and find the right file (the owner, 2026-12-20: "we can't be going back and forth
 * to github").
 *
 * What it reads is the Releases API of [REPO], which needs no key and no account: `tag_name` is the
 * version, `body` is what's new, and `assets` are the files the release workflow uploaded
 * (`Lumora-<v>-<abi>.apk`, the universal `Lumora-<v>.apk` and `SHA256SUMS`). Only a release that is
 * published, not a draft and not a pre-release, is ever offered.
 *
 * Three rules it keeps:
 *  - **The right file.** [assetFor] takes the first of [Build.SUPPORTED_ABIS] the release has a file
 *    for, so an arm64 phone downloads 26 MB instead of the 61 MB universal APK. The universal one is
 *    the fallback when a release has no file for this phone's architecture.
 *  - **The file we asked for.** The release's own `SHA256SUMS` is read first, and a download whose
 *    digest doesn't match it is deleted and refused ([download]). An APK is the whole app: it is
 *    checked before it is offered to the installer, never after.
 *  - **Nothing about the user leaves the phone.** The only request is an unauthenticated GET to
 *    api.github.com with the app's own name as the User-Agent. No id, no installation id, nothing.
 *
 * The work files live in `cacheDir/updates` (internal storage, like a download in progress: see
 * Downloads.dir and the FUSE note in CLAUDE.md), and the folder is emptied of anything that isn't
 * the APK being offered.
 */
object Updates {

    private const val TAG = "Lumora"

    /** Where releases come from. The repo is public: the API needs no key. */
    const val REPO = "fahadalijaved/Lumora"
    private const val API_LATEST = "https://api.github.com/repos/$REPO/releases/latest"

    /**
     * The rolling pre-release the debug build follows. Every push to main replaces its APKs, so a
     * debug build on a phone keeps itself current without a cable (2026-12-21, the owner: a debug
     * build should "get updates from a debug channel").
     */
    private const val NIGHTLY_TAG = "nightly"
    private const val API_NIGHTLY = "https://api.github.com/repos/$REPO/releases/tags/$NIGHTLY_TAG"

    /**
     * The TV app has releases of its own: `tv-v0.1.4`, and [TV_NIGHTLY_TAG] for its debug build. Never in one release with
     * the phone's files: a phone takes the first APK for its processor, and those already out would take the TV's. They are
     * pre-releases always, so GitHub's "latest", which every phone asks for, never is one.
     */
    private const val TV_TAG = "tv-v"
    private const val TV_NIGHTLY_TAG = "tv-nightly"
    private const val API_TV = "https://api.github.com/repos/$REPO/releases?per_page=30"
    private const val API_TV_NIGHTLY = "https://api.github.com/repos/$REPO/releases/tags/$TV_NIGHTLY_TAG"
    private val tv: Boolean get() = BuildConfig.FLAVOR == "tv"

    /** Settings › About › Check automatically (on unless turned off). Exported with the settings. */
    const val KEY_AUTO = "updates_auto"

    /** Local state: when the last look happened, and which version was offered last. */
    private const val KEY_LAST_CHECK = "updates_last_check"
    private const val KEY_TOLD = "updates_told_version"
    private const val KEY_WANTED = "updates_wanted_version"
    private const val KEY_OFFERED = "updates_offered_version"
    private const val KEY_OFFERED_AT = "updates_offered_at"
    private val OPENING_GAP_MS = TimeUnit.HOURS.toMillis(1)
    private val OFFER_AGAIN_MS = TimeUnit.HOURS.toMillis(24)

    /** A look at GitHub is never made more often than this (the daily worker aside). */
    private val MIN_GAP_MS = TimeUnit.HOURS.toMillis(6)

    /** One release, as the app cares about it. */
    data class Release(
        /** The tag, e.g. "v0.1.0". */
        val tag: String,
        /** The tag without its "v", e.g. "0.1.0": what [isNewer] compares. */
        val version: String,
        /** The release notes, as written (Markdown). */
        val notes: String,
        val assets: List<Asset>,
        /** The release's page, for "Open on GitHub". */
        val pageUrl: String,
    )

    data class Asset(val name: String, val url: String, val size: Long)

    // ── Asking ───────────────────────────────────────────────────────────────────────────────────

    /**
     * The newest published release, or null (no network, no release yet, a draft only). Never
     * throws except on cancellation.
     */
    suspend fun latest(context: Context): Release? = withContext(Dispatchers.IO) {
        try {
            // A test's release (debug builds, `cache/update-demo.json`, as GitHub would answer).
            if (BuildConfig.DEBUG) File(context.cacheDir, "update-demo.json").takeIf { it.isFile }
                ?.let { return@withContext parse(JSONObject(it.readText()), allowPrerelease = true) }
            val request = Request.Builder()
                .url(
                    when {
                        tv -> if (nightly(context)) API_TV_NIGHTLY else API_TV
                        nightly(context) -> API_NIGHTLY
                        else -> API_LATEST
                    }
                )
                .header("Accept", "application/vnd.github+json")
                // The app's own name and version. Nothing identifies the phone or the person.
                .header("User-Agent", "Lumora/${BuildConfig.VERSION_NAME}")
                .build()
            context.app.http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "update check: GitHub answered ${response.code}")
                    return@withContext null
                }
                val body = response.body?.string() ?: return@withContext null
                if (tv && !nightly(context)) newestTv(org.json.JSONArray(body))
                else parse(JSONObject(body), allowPrerelease = nightly(context))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "update check failed", e)
            null
        }
    }

    /** The newest of the TV app's own releases among all of the repo's; null: it has none. */
    internal fun newestTv(all: org.json.JSONArray): Release? = (0 until all.length())
        .mapNotNull { all.optJSONObject(it) }
        .filter { it.optString("tag_name").startsWith(TV_TAG) }
        .mapNotNull { parse(it, allowPrerelease = true) }
        .maxWithOrNull { a, b -> compare(a.version, b.version) }

    internal fun parse(json: JSONObject, allowPrerelease: Boolean = false): Release? {
        if (json.optBoolean("draft")) return null
        if (!allowPrerelease && json.optBoolean("prerelease")) return null
        val tag = json.optString("tag_name").takeIf { it.isNotBlank() } ?: return null
        val assets = ArrayList<Asset>()
        val array = json.optJSONArray("assets")
        for (i in 0 until (array?.length() ?: 0)) {
            val a = array?.optJSONObject(i) ?: continue
            val name = a.optString("name").takeIf { it.isNotBlank() } ?: continue
            val url = a.optString("browser_download_url").takeIf { it.isNotBlank() } ?: continue
            assets.add(Asset(name, url, a.optLong("size")))
        }
        return Release(
            tag = tag,
            version = versionOf(tag, assets),
            notes = json.optString("body").trim(),
            assets = assets,
            pageUrl = json.optString("html_url"),
        )
    }

    /**
     * What version a release IS, as [isNewer] compares it.
     *
     * Normally its tag: `v0.1.1` is `0.1.1`. A ROLLING tag carries no version of its own: the debug
     * channel is always tagged [NIGHTLY_TAG] so each build can replace its files in place, and
     * "nightly" compares as nothing at all, so every check answered "You have the newest version"
     * however old the build was (2026-12-21, the owner: "It doesnt find update"). For one of those
     * the version comes out of the APK names the workflow wrote,
     * `Lumora[-debug]-<version>[-<abi>].apk`: the newest one the release carries.
     */
    internal fun versionOf(tag: String, assets: List<Asset>): String {
        val fromTag = tag.removePrefix("tv-").removePrefix("v")
        if (fromTag.firstOrNull()?.isDigit() == true) return fromTag
        return assets.asSequence()
            .filter { it.name.endsWith(".apk", ignoreCase = true) }
            .mapNotNull { VERSION_IN_NAME.find(it.name)?.groupValues?.get(1) }
            .maxWithOrNull { a, b -> compare(a, b) }
            ?: fromTag
    }

    /** A dotted version in an asset's name: the first `-1.2.3` of `Lumora-debug-1.2.3-arm64-v8a.apk`. */
    private val VERSION_IN_NAME = Regex("-(\\d+(?:\\.\\d+)+)")

    /**
     * A release's notes the way the update prompt shows them: plain readable text, not Markdown
     * source (the owner, 2026-12-21: the dialog showed "## What's new", "**debug channel**" and
     * backticks as typed, and the channel's boilerplate took most of it).
     *
     * - A release with a "What's new" section shows that section alone (the nightly's: the commits
     *   since the last one, without the paragraphs about what the debug channel is).
     * - Headings become plain lines, "- " / "* " bullets become "•", `**`, `__`, backticks and link
     *   syntax are dropped (the link's text is kept), "---" rules go.
     * - Lines wrapped by hand inside a paragraph or a bullet are joined back up, so the dialog wraps
     *   them to its own width instead of breaking mid-sentence.
     */
    fun dialogNotes(markdown: String): String {
        val lines = markdown.replace("\r\n", "\n").lines()
        val start = lines.indexOfFirst { HEADING.matchEntire(it.trim())?.groupValues?.get(1)?.trim()?.equals("What's new", ignoreCase = true) == true }
        val body = if (start < 0) lines else lines.drop(start + 1).takeWhile { line ->
            val t = line.trim()
            t != "---" && !t.startsWith("## ")
        }
        val out = StringBuilder()
        var open = false // a paragraph or bullet is being continued
        for (raw in body) {
            val t = raw.trim()
            when {
                t.isEmpty() || t == "---" || t == "***" -> {
                    if (open) out.append('\n')
                    open = false
                }
                HEADING.matches(t) -> {
                    if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append(if (out.endsWith('\n')) "\n" else "\n\n")
                    out.append(inline(HEADING.matchEntire(t)!!.groupValues[1])).append('\n')
                    open = false
                }
                BULLET.matches(t) -> {
                    if (open) out.append('\n')
                    out.append("• ").append(inline(BULLET.matchEntire(t)!!.groupValues[1]))
                    open = true
                }
                else -> {
                    if (open) out.append(' ') else if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append(if (out.endsWith('\n')) "\n" else "\n\n")
                    out.append(inline(t))
                    open = true
                }
            }
        }
        return out.toString().replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private val HEADING = Regex("#{1,6}\\s+(.*)")
    private val BULLET = Regex("[-*+]\\s+(.*)")
    private val LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")

    /** A line of the changes without its marks. */
    internal fun plain(text: String): String = inline(text)

    /** One line's inline Markdown dropped: links keep their text, emphasis and code marks go. */
    private fun inline(text: String): String =
        LINK.replace(text) { it.groupValues[1] }
            .replace("**", "").replace("__", "")
            .let { t -> ITALIC.replace(t) { it.groupValues[1] } }
            .replace("`", "")
            .trim()

    /** `*word*` emphasis (bold's `**` is gone by then); a lone `*` in text is left alone. */
    private val ITALIC = Regex("(?<![\\w*])\\*([^*\\s][^*]*?)\\*(?![\\w*])")

    // ── Which file, and is it newer ──────────────────────────────────────────────────────────────

    /**
     * The APK built for THIS phone: the first of [Build.SUPPORTED_ABIS] the release carries, else
     * the universal one. Null: the release has no APK at all.
     */
    fun assetFor(release: Release): Asset? {
        val apks = release.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        for (abi in Build.SUPPORTED_ABIS) {
            apks.firstOrNull { it.name.contains("-$abi.", ignoreCase = true) }?.let { return it }
        }
        // The universal APK is the one with no architecture in its name (Lumora-<v>.apk).
        return apks.firstOrNull { asset ->
            Build.SUPPORTED_ABIS.none { asset.name.contains("-$it.", ignoreCase = true) }
        } ?: apks.first()
    }

    /** [version] is a later version than the one running. Anything unreadable answers false. */
    fun isNewer(version: String): Boolean = compare(version, BuildConfig.VERSION_NAME) > 0

    /**
     * Two dotted versions, the way people read them: 0.2.0 is after 0.1.9, and 0.1.10 after 0.1.9.
     * A part that isn't a number stops the comparison (0.1.0-beta is not newer than 0.1.0).
     */
    internal fun compare(a: String, b: String): Int {
        val left = parts(a)
        val right = parts(b)
        for (i in 0 until maxOf(left.size, right.size)) {
            val l = left.getOrElse(i) { 0 }
            val r = right.getOrElse(i) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    private fun parts(v: String): List<Int> =
        v.trim().removePrefix("v").split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: return@map 0
        }

    // ── Downloading ──────────────────────────────────────────────────────────────────────────────

    /** Where an update is downloaded: internal storage, never a FUSE path (see CLAUDE.md). */
    fun dir(context: Context): File = File(context.cacheDir, "updates").apply { mkdirs() }

    /**
     * Downloads [asset] and gives back the file, or null if anything went wrong (the file is deleted
     * then). [onProgress] is called with bytes so far and the total, off the main thread.
     *
     * The release's `SHA256SUMS` is read first when it has one: a file whose digest doesn't match is
     * deleted and this answers null. An APK that will be installed as the app itself is never
     * offered unchecked.
     */
    suspend fun download(
        context: Context,
        release: Release,
        asset: Asset,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): File? = withContext(Dispatchers.IO) {
        val dir = dir(context)
        // Only ever one update in the folder.
        dir.listFiles()?.forEach { if (it.name != asset.name) it.delete() }
        val file = File(dir, asset.name)
        try {
            val want = sha256Of(context, release, asset.name)
            if (file.isFile && want != null && digest(file) == want) return@withContext file
            file.delete()
            val request = Request.Builder()
                .url(asset.url)
                .header("User-Agent", "Lumora/${BuildConfig.VERSION_NAME}")
                .build()
            context.app.http.newCall(request).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) {
                    Log.w(TAG, "update download: ${response.code}")
                    return@withContext null
                }
                val total = body.contentLength().takeIf { it > 0 } ?: asset.size
                body.byteStream().use { input ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(1 shl 16)
                        var done = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            done += read
                            onProgress(done, total)
                        }
                    }
                }
            }
            if (want != null && digest(file) != want) {
                Log.w(TAG, "update download: SHA-256 does not match the release's SHA256SUMS")
                file.delete()
                return@withContext null
            }
            file.takeIf { it.isFile && it.length() > 0 }
        } catch (e: CancellationException) {
            file.delete()
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "update download failed", e)
            file.delete()
            null
        }
    }

    /** The digest the release's SHA256SUMS gives for [name], or null (no such file in the release). */
    private fun sha256Of(context: Context, release: Release, name: String): String? {
        val sums = release.assets.firstOrNull { it.name.equals("SHA256SUMS", ignoreCase = true) } ?: return null
        return try {
            val request = Request.Builder()
                .url(sums.url)
                .header("User-Agent", "Lumora/${BuildConfig.VERSION_NAME}")
                .build()
            context.app.http.newCall(request).execute().use { response ->
                val text = response.takeIf { it.isSuccessful }?.body?.string() ?: return null
                text.lineSequence()
                    .map { it.trim().split(Regex("\\s+")) }
                    .firstOrNull { it.size >= 2 && it.last().removePrefix("*") == name }
                    ?.first()
                    ?.lowercase()
            }
        } catch (e: Throwable) {
            Log.w(TAG, "update: couldn't read SHA256SUMS", e)
            null
        }
    }

    private fun digest(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                md.update(buffer, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Everything downloaded is thrown away (after an install, or when the update is dismissed). */
    fun clear(context: Context) {
        runCatching { dir(context).listFiles()?.forEach { it.delete() } }
    }

    // ── Settings and local state ─────────────────────────────────────────────────────────────────

    /**
     * Each build updates from its OWN channel, because each is a different app:
     *  - the release build (`com.fahadali.lumora`, release key) from the published releases;
     *  - a debug or fast build (`com.fahadali.lumora.debug`, shared debug key) from the rolling
     *    [NIGHTLY_TAG] pre-release that every push to main replaces.
     * Crossing them is impossible anyway - a different package id and a different signing key - so
     * the channel is read from the build rather than offered as a setting.
     */
    fun nightly(context: Context): Boolean = context.packageName.endsWith(".debug")

    /** Both channels can update themselves; only the TV build has nowhere to send anyone. */
    fun canUpdate(context: Context): Boolean = true

    internal fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    /** Settings › About › Check automatically. */
    fun autoCheck(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTO, true)

    fun setAutoCheck(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO, on).apply()
    }

    /** When the last look at GitHub happened (0: never). */
    fun lastCheck(context: Context): Long = prefs(context).getLong(KEY_LAST_CHECK, 0L)

    fun markChecked(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
    }

    /** True while the daily worker should hold off (a look was made not long ago). */
    fun checkedRecently(context: Context): Boolean =
        System.currentTimeMillis() - lastCheck(context) < MIN_GAP_MS

    /** The version the user has already been told about, so one release is announced once. */
    fun told(context: Context): String? = prefs(context).getString(KEY_TOLD, null)

    fun markTold(context: Context, version: String) {
        prefs(context).edit().putString(KEY_TOLD, version).apply()
    }

    /** The version whose install waits for "Install unknown apps" (null: none does). */
    fun wanted(context: Context): String? = prefs(context).getString(KEY_WANTED, null)

    /** Written at once: Android ends the app the moment that switch moves. */
    @Suppress("ApplySharedPref")
    fun setWanted(context: Context, version: String?) {
        if (wanted(context) != version) prefs(context).edit().putString(KEY_WANTED, version).commit()
    }

    /** Lumora was opened: time to look again. More often than the daily job: whoever opens it wants to hear of it now. */
    fun lookAtOpening(context: Context): Boolean =
        autoCheck(context) && System.currentTimeMillis() - lastCheck(context) !in 0 until OPENING_GAP_MS

    /** [version] may offer itself: it hasn't yet, or "Later" was a day ago. */
    fun offerDue(context: Context, version: String, now: Long = System.currentTimeMillis()): Boolean =
        prefs(context).getString(KEY_OFFERED, null) != version ||
            now - prefs(context).getLong(KEY_OFFERED_AT, 0L) !in 0 until OFFER_AGAIN_MS

    fun markOffered(context: Context, version: String, now: Long = System.currentTimeMillis()) {
        prefs(context).edit().putString(KEY_OFFERED, version).putLong(KEY_OFFERED_AT, now).apply()
    }
}
