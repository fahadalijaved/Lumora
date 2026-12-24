package com.fahadali.lumora.ui.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.fahadali.lumora.player.PlayerActivity
import java.util.Locale

/** A video on the phone: its MediaStore address (it stays the same, so it is its resume point's key too). */
data class LocalVideo(
    val uri: String,
    val name: String,
    val folder: String,
    val durationMs: Long,
    val sizeBytes: Long,
    /** Seconds since 1970. */
    val added: Long,
)

/**
 * The videos on the phone itself (asked for on X, 2026-12): read from Android's own list when the page is open, kept
 * nowhere, sent nowhere.
 */
object LocalVideos {

    /** What may be read: everything, only the ones picked in Android's dialog (14+), or nothing yet. */
    enum class Access { ALL, SOME, NONE }

    fun access(context: Context): Access {
        fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT < 33 -> if (has(Manifest.permission.READ_EXTERNAL_STORAGE)) Access.ALL else Access.NONE
            has(Manifest.permission.READ_MEDIA_VIDEO) -> Access.ALL
            Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.SOME
            else -> Access.NONE
        }
    }

    fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** Every video Android lists, newest first. Blocking. */
    fun read(context: Context): List<LocalVideo> {
        val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val cols = arrayOf(
            MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED,
        )
        val out = ArrayList<LocalVideo>()
        context.contentResolver.query(base, cols, null, null, MediaStore.Video.Media.DATE_ADDED + " DESC")?.use { c ->
            while (c.moveToNext()) {
                val size = c.getLong(4)
                if (size <= 0) continue
                out += LocalVideo(
                    ContentUris.withAppendedId(base, c.getLong(0)).toString(), title(c.getString(1).orEmpty()),
                    c.getString(2).orEmpty(), c.getLong(3), size, c.getLong(5),
                )
            }
        }
        return out
    }

    /** By folder, the one with the newest video first; inside one, episodes in their order ("E2" before "E10"). */
    fun folders(all: List<LocalVideo>): List<Pair<String, List<LocalVideo>>> =
        all.groupBy { it.folder }.entries.sortedByDescending { e -> e.value.maxOf { it.added } }
            .map { (folder, list) -> folder to if (inOrder(list)) list.sortedWith { a, b -> natural(a.name, b.name) } else list }

    /** Most of a folder has an episode mark: it is a season, not a camera roll. */
    private fun inOrder(list: List<LocalVideo>) = list.count { EPISODE.containsMatchIn(it.name) } * 2 > list.size

    /** Text by letter, numbers by value. */
    internal fun natural(a: String, b: String): Int {
        val x = PARTS.findAll(a.lowercase(Locale.ROOT)).map { it.value }.toList()
        val y = PARTS.findAll(b.lowercase(Locale.ROOT)).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val n = x[i].toBigIntegerOrNull()
            val m = y[i].toBigIntegerOrNull()
            val by = if (n != null && m != null) n.compareTo(m) else x[i].compareTo(y[i])
            if (by != 0) return by
        }
        return x.size - y.size
    }

    /** "The.Film.2024.1080p.mkv" as a name: "The Film 2024 1080p". */
    fun title(file: String): String {
        val bare = file.replace(ENDING, "")
        return (if (' ' in bare) bare else bare.replace(DOTS, " ")).trim().ifEmpty { file }
    }

    /** [list] from [at] on, as the player's queue: the next one follows. */
    fun play(context: Context, list: List<LocalVideo>, at: Int) = PlayerActivity.queueIntent(
        context, -1, list.map { PlayerActivity.QueueItem(it.name, it.folder, it.uri, null, null) }, at,
    )

    /**
     * Whether [url] can be opened again later. A file another app lent for this once can't: kept in Continue
     * watching it would only fail there.
     */
    fun keeps(context: Context, url: String): Boolean {
        if (!url.startsWith("content:")) return true
        val uri = Uri.parse(url)
        if (uri.authority == MediaStore.AUTHORITY && uri.pathSegments.firstOrNull() != "picker") return access(context) != Access.NONE
        // A folder picked in Settings (downloads): its files' addresses start with the folder's.
        return context.contentResolver.persistedUriPermissions.any { it.isReadPermission && url.startsWith(it.uri.toString()) }
    }

    private val EPISODE = Regex("""(?i)(?<![a-z])(s\d{1,2}[ ._-]?)?e(p|pisode)?[ ._-]?\d{1,3}(?!\d)""")
    private val PARTS = Regex("""\d+|\D+""")
    private val ENDING = Regex("""(?i)\.(mkv|mp4|avi|m4v|mov|ts|webm|3gp|mpg|mpeg|wmv|flv)$""")
    private val DOTS = Regex("""[._]+""")
}
