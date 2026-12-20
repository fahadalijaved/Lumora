package com.fahadali.lumora.screens

import com.fahadali.lumora.data.download.DownloadItem
import com.fahadali.lumora.data.download.Downloads
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/**
 * Downloads for the W6-DLVISIBLE renders (the shell's pill, Library's Downloads section, the
 * Downloads page). Call AFTER Screens.seedLibrary (it writes downloads.json of its own: this
 * overwrites it) and before the activity starts. Robolectric only records the download service's
 * start, so queued / running / failed rows stay as they are; finished ones get a small real file
 * (a DONE row whose file is gone becomes "missing", W6-DLFIX). Downloads turns a saved RUNNING row
 * back into QUEUED when it loads its file, so [force] puts the running ones (and their speeds)
 * straight into the store once it is up.
 */
object DownloadSeeds {
    private const val GB = 1_000_000_000L

    fun poster(id: String) = "https://images.metahub.space/poster/medium/$id/img"
    fun backdrop(id: String) = "https://images.metahub.space/background/medium/$id/img"

    private fun dir(): File {
        val app = Screens.app()
        return File(app.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: app.filesDir, "Lumora").apply { mkdirs() }
    }

    /** A finished download's file: [bytes] long (its real size when the row has no total). */
    private fun file(name: String, bytes: Int = 16): String = File(dir(), name).apply { writeBytes(ByteArray(bytes) { 0x1A }) }.path

    private fun film(pid: Long, id: String, title: String, sub: String?, state: DownloadItem.State, done: Long, total: Long, at: Long, extra: (DownloadItem) -> DownloadItem = { it }) =
        extra(
            DownloadItem(
                id = "stremio:movie:$id|https://dl.example.com/$id.mkv",
                title = title, subtitle = sub, poster = poster(id),
                url = "https://dl.example.com/$id.mkv", total = total, done = done, state = state, createdAt = at,
                progressKey = "stremio:movie:$id", playlistId = pid,
            ),
        )

    private fun episode(pid: Long, show: String, name: String, s: Int, e: Int, title: String, state: DownloadItem.State, done: Long, total: Long, at: Long) =
        DownloadItem(
            id = "stremio:series:$show:$s:$e|https://dl.example.com/$show-$s-$e.mkv",
            title = "$name · S$s · E$e", subtitle = "$title · 1080p · 1.4 GB", poster = poster(show),
            url = "https://dl.example.com/$show-$s-$e.mkv", total = total, done = done, state = state, createdAt = at,
            progressKey = "stremio:series:$show:$s:$e", playlistId = pid,
            showKey = "stremio:series:$show", showTitle = name, season = s, episode = e, still = backdrop(show),
        )

    /** The running ones' speeds (bytes a second), by id. */
    val speeds = mapOf(
        "stremio:movie:tt0133093|https://dl.example.com/tt0133093.mkv" to 3_400_000L,
        "stremio:series:tt0944947:1:2|https://dl.example.com/tt0944947-1-2.mkv" to 1_100_000L,
    )

    /** The failed ones: an expired Stremio link (Choose another source) and a dropped connection (Retry). */
    const val EXPIRED_ID = "stremio:series:tt0944947:1:1|https://dl.example.com/tt0944947-1-1.mkv"
    const val NETWORK_ID = "stremio:movie:tt0468569|https://dl.example.com/tt0468569.mkv"

    /** The finished film with no total: its row says the file's own size. */
    const val NO_TOTAL_ID = "stremio:movie:tt0110912|https://dl.example.com/tt0110912.mkv"

    /**
     * [pid]'s downloads in every state: two running (a film at 41% with its size known, an episode
     * whose size isn't known yet), one queued (it waits for Wi-Fi on a metered network), two failed
     * ([EXPIRED_ID], [NETWORK_ID]), one paused, finished episodes (a show) and two finished films
     * (one with no total: [NO_TOTAL_ID]).
     */
    fun live(pid: Long): List<DownloadItem> {
        val now = System.currentTimeMillis()
        val min = 60_000L
        val day = 24 * 60 * min
        val items = listOf(
            film(pid, "tt0133093", "The Matrix", "1080p · 2.0 GB", DownloadItem.State.RUNNING, 820_000_000L, 2 * GB, now - 10 * min) { it.copy(wifiOverride = true) },
            episode(pid, "tt0944947", "Game of Thrones", 1, 2, "The Kingsroad", DownloadItem.State.RUNNING, 310_000_000L, 0, now - 9 * min).copy(wifiOverride = true),
            film(pid, "tt0137523", "Fight Club", "1080p · 1.8 GB", DownloadItem.State.QUEUED, 0, 0, now - 8 * min),
            episode(pid, "tt0944947", "Game of Thrones", 1, 1, "Winter Is Coming", DownloadItem.State.FAILED, 120_000_000L, 1_400_000_000L, now - 20 * min)
                .copy(errorKind = DownloadItem.ErrorKind.LINK_EXPIRED.name, error = "HTTP 403"),
            film(pid, "tt0468569", "The Dark Knight", "4K · 9.2 GB", DownloadItem.State.FAILED, 2 * GB, 9_200_000_000L, now - 30 * min) {
                it.copy(errorKind = DownloadItem.ErrorKind.NETWORK.name, error = "timeout")
            },
            film(pid, "tt0111161", "The Shawshank Redemption", "1080p · 2.4 GB", DownloadItem.State.PAUSED, 600_000_000L, 2_400_000_000L, now - 40 * min),
            episode(pid, "tt0903747", "Breaking Bad", 1, 1, "Pilot", DownloadItem.State.DONE, 1_400_000_000L, 1_400_000_000L, now - day)
                .copy(path = file("Breaking Bad S1E1.mkv"), downloaded = true),
            episode(pid, "tt0903747", "Breaking Bad", 1, 2, "Cat's in the Bag...", DownloadItem.State.DONE, 1_400_000_000L, 1_400_000_000L, now - day)
                .copy(path = file("Breaking Bad S1E2.mkv"), downloaded = true),
            film(pid, "tt1375666", "Inception", "4K · 3.1 GB", DownloadItem.State.DONE, 3_100_000_000L, 3_100_000_000L, now - 2 * day) {
                it.copy(path = file("Inception.mkv"), downloaded = true)
            },
            // The addon said "4.0 GB"; what arrived has no total: the row says the file's own size.
            film(pid, "tt0110912", "Pulp Fiction", "1080p · 4.0 GB", DownloadItem.State.DONE, 0, 0, now - 3 * day) {
                it.copy(path = file("Pulp Fiction.mkv", bytes = 2_500_000), downloaded = true)
            },
        )
        write(items)
        return items
    }

    /** No downloads at all. */
    fun none() = write(emptyList())

    private fun write(items: List<DownloadItem>) {
        File(Screens.app().filesDir, "downloads.json").writeText(Gson().toJson(items))
    }

    /**
     * [items] as the store holds them now (the running ones running, with [speeds]): call once the
     * app's Downloads is up (after the activity started). Test harness only.
     */
    fun force(items: List<DownloadItem>, speeds: Map<String, Long> = DownloadSeeds.speeds) {
        val d: Downloads = Screens.app().downloads
        @Suppress("UNCHECKED_CAST")
        (Downloads::class.java.getDeclaredField("_items").apply { isAccessible = true }.get(d) as MutableStateFlow<List<DownloadItem>>).value = items
        @Suppress("UNCHECKED_CAST")
        (Downloads::class.java.getDeclaredField("_speeds").apply { isAccessible = true }.get(d) as MutableStateFlow<Map<String, Long>>).value = speeds
    }
}
