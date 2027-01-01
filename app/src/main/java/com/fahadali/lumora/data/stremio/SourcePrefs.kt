package com.fahadali.lumora.data.stremio

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.preference.PreferenceManager

/**
 * How Stremio sources are chosen (Settings › Playback › Sources and › Source filters): play the best
 * one straight away or show the list, the highest quality wanted, hide camera recordings, the
 * user's filters (largest file, codecs, words), the sort, torrent rules, pinned addons first. One
 * ranking for the sources list and for every automatic pick (Play, next episode, Continue watching).
 */
object SourcePrefs {
    const val KEY_PLAY_MODE = "source_play_mode"
    const val MODE_LIST = "list"
    const val MODE_BEST = "best"
    const val KEY_MAX_QUALITY = "source_max_quality"
    const val KEY_HIDE_CAM = "source_hide_cam"
    const val KEY_PREFER_PINNED = "source_prefer_pinned"

    /** Pinned addons, the old set for every profile (still read once, see [pins]). */
    const val KEY_PINNED = "fav_source_addons"

    /** Per profile: the main addon (mainAddon). */
    const val KEY_MAIN_ADDON = "source_main_addon"

    // ── Source filters (W5-C) ──
    /** Largest file wanted, in GB ("any": no limit). */
    const val KEY_MAX_SIZE = "source_max_size"
    /** Kinds to leave out: "hevc", "av1", "dv" (Dolby Vision only), "3d", "hdr". */
    const val KEY_HIDE = "source_hide"
    /** Words that leave a source out, comma separated ("hindi, ts"). */
    const val KEY_EXCLUDE_WORDS = "source_exclude_words"
    const val KEY_SORT = "source_sort"
    const val SORT_BEST = "best"
    const val SORT_SIZE = "size"
    const val SORT_SEEDERS = "seeders"
    /** On mobile data, the smallest good file first (it starts sooner and costs less). */
    const val KEY_SMALLER_ON_MOBILE = "source_smaller_on_mobile"

    // ── Torrents ──
    const val KEY_TORRENTS = "torrents_on"
    const val KEY_TORRENTS_WIFI_ONLY = "torrents_wifi_only"
    /** "off", "limited" (a trickle on Wi-Fi), "normal". Nothing goes up on mobile data either way. */
    const val KEY_TORRENT_UPLOAD = "torrent_upload"

    private fun prefs(context: Context): SharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)

    /** Play pressed: go straight to the best source instead of showing the list. */
    fun playBest(context: Context) = prefs(context).getString(KEY_PLAY_MODE, MODE_LIST) == MODE_BEST

    fun hideCam(p: SharedPreferences) = p.getBoolean(KEY_HIDE_CAM, true)
    fun hideCam(context: Context) = hideCam(prefs(context))

    /** Highest resolution score wanted (StreamInfo.resolution: 4 = 4K … 1 = SD), 4 = any. */
    fun maxResolution(p: SharedPreferences): Int = when (p.getString(KEY_MAX_QUALITY, "any")) {
        "1080" -> 3
        "720" -> 2
        else -> 4
    }

    /** The profile's pinned addons (each profile has its own: they were shared by all). */
    fun pins(p: SharedPreferences, profileId: Long): Set<String> {
        val key = "${KEY_PINNED}_$profileId"
        p.getStringSet(key, null)?.let { return it }
        // First time for this profile: start from the old shared set.
        val old = p.getStringSet(KEY_PINNED, emptySet()).orEmpty()
        if (profileId > 0) p.edit { putStringSet(key, old) }
        return old
    }

    fun setPins(p: SharedPreferences, profileId: Long, pins: Set<String>) = p.edit {
        if (profileId > 0) putStringSet("${KEY_PINNED}_$profileId", pins.toSet()) else putStringSet(KEY_PINNED, pins.toSet())
    }

    /** The profile's ONE main addon (the Sources page opens on it, picks rank it first); null: none. */
    fun mainAddon(p: SharedPreferences, profileId: Long): String? = p.getString("${KEY_MAIN_ADDON}_$profileId", null)

    fun setMainAddon(p: SharedPreferences, profileId: Long, name: String?) = p.edit {
        if (name == null) remove("${KEY_MAIN_ADDON}_$profileId") else putString("${KEY_MAIN_ADDON}_$profileId", name)
    }

    /** The pins that count when ranking (none when "Pinned addons first" is off). */
    fun pinned(p: SharedPreferences, profileId: Long = -1): Set<String> =
        if (p.getBoolean(KEY_PREFER_PINNED, true)) pins(p, profileId) else emptySet()

    /** A camera / telesync recording (StreamInfo.release 0 = CAM). */
    fun isCam(info: StreamInfo) = info.release == 0

    /** Within the quality cap ([maxResolution]); an unknown resolution counts as within. */
    fun withinCap(info: StreamInfo, cap: Int) = info.resolution in 1..cap || info.resolution == 0

    fun sortBy(p: SharedPreferences): String = p.getString(KEY_SORT, SORT_BEST) ?: SORT_BEST

    /** Torrents not to be played now: switched off, or Wi-Fi only on mobile data. */
    /**
     * Torrent sources stream through the built-in engine, which writes the file to the device while it
     * plays. The phone has them on by default; the TV app has them OFF (a TV's small storage filled up
     * mid-film, 2026-11-07): direct and debrid links only, unless switched on in the TV's Settings.
     */
    val TORRENTS_DEFAULT: Boolean = com.fahadali.lumora.BuildConfig.FLAVOR != "tv"

    /** Free space where a torrent is written while it plays, asked again at most every few seconds; null: not known. Set by the app. */
    @Volatile var freeBytes: () -> Long? = { null }

    /**
     * A torrent is written to the device while it plays: whole where it fits, else a part of it at a time
     * ([com.fahadali.lumora.data.torrent.TorrentWindow]). False: there is no room even for that. A size nobody gave stays in.
     */
    fun fits(s: StreamItem, info: StreamInfo, free: Long? = freeBytes()): Boolean =
        !s.torrent || info.sizeBytes <= 0 || free == null || com.fahadali.lumora.data.torrent.TorrentWindow.plays(info.sizeBytes, free)

    fun torrentsBlocked(p: SharedPreferences, metered: Boolean) =
        !p.getBoolean(KEY_TORRENTS, TORRENTS_DEFAULT) || (metered && p.getBoolean(KEY_TORRENTS_WIFI_ONLY, false))

    fun activeFilterCount(p: SharedPreferences): Int =
        p.getStringSet(KEY_HIDE, emptySet()).orEmpty().size + excludedWords(p).size +
            (if (maxBytes(p) != null) 1 else 0)

    private fun maxBytes(p: SharedPreferences): Long? =
        p.getString(KEY_MAX_SIZE, "any")?.toLongOrNull()?.takeIf { it > 0 }?.let { it * 1_000_000_000L }

    private fun excludedWords(p: SharedPreferences): List<String> =
        p.getString(KEY_EXCLUDE_WORDS, "").orEmpty().split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    /** Left out by the user's filters (size, kinds, words). Unknown sizes and codecs stay in. */
    fun filteredOut(p: SharedPreferences, s: StreamItem, info: StreamInfo): Boolean {
        maxBytes(p)?.let { if (info.sizeBytes > it) return true }
        val hide = p.getStringSet(KEY_HIDE, emptySet()).orEmpty()
        if ("hevc" in hide && info.codec == "HEVC") return true
        if ("av1" in hide && info.codec == "AV1") return true
        if ("3d" in hide && info.threeD) return true
        if ("hdr" in hide && (info.hdr || info.dv)) return true
        // Dolby Vision with no HDR10 fallback (whatever the device: some TVs and casts can't).
        if ("dv" in hide && info.dv && !info.hdr) return true
        val words = excludedWords(p)
        if (words.isNotEmpty()) {
            val text = listOfNotNull(s.name, s.title, s.filename).joinToString(" ").lowercase()
            if (words.any { w -> Regex("""(?<![\p{L}\p{N}])${Regex.escape(w)}(?![\p{L}\p{N}])""").containsMatchIn(text) }) return true
        }
        return false
    }

    /**
     * THE best-first order, for the sources list and every automatic pick (there used to be three):
     * within the quality cap first, then pinned addons ([pins]; none when that switch is off), then
     * the chosen sort (best / largest / most seeded; on mobile data the smallest good file when the
     * user asked for that).
     */
    fun comparator(p: SharedPreferences, pins: Set<String> = pinned(p), metered: Boolean = false, main: String? = null): Comparator<Pair<StreamItem, StreamInfo>> {
        val cap = maxResolution(p)
        val free = freeBytes()
        // What can't start here is last, whatever else speaks for it.
        val base = compareBy<Pair<StreamItem, StreamInfo>> { if (fits(it.first, it.second, free)) 0 else 1 }
            .thenBy { if (withinCap(it.second, cap)) 0 else 1 }
            // The main addon above every other pin, then the pins.
            .thenBy { if (main != null && it.first.addonName == main) 0 else 1 }
            .thenBy { if (it.first.addonName in pins) 0 else 1 }
        return when (sortBy(p)) {
            SORT_SIZE -> base.thenByDescending { it.second.sizeBytes }.then(StreamInfo.BEST_FIRST)
            SORT_SEEDERS -> base.thenByDescending { it.second.seeds ?: -1 }.then(StreamInfo.BEST_FIRST)
            else -> if (metered && p.getBoolean(KEY_SMALLER_ON_MOBILE, false)) base.then(StreamInfo.SMALL_FIRST)
            else base.then(StreamInfo.BEST_FIRST)
        }
    }

    /**
     * What is shown of [list] and how many were left out by the camera rule and the filters (only
     * soft filters relax automatically, camera recordings need an explicit reveal).
     * Torrents the user switched off (or Wi-Fi only, on mobile data) never come back.
     */
    fun visible(p: SharedPreferences, list: List<Pair<StreamItem, StreamInfo>>, metered: Boolean = false, reveal: Boolean = false): Pair<List<Pair<StreamItem, StreamInfo>>, Int> {
        val allowed = if (torrentsBlocked(p, metered)) list.filterNot { it.first.torrent } else list
        if (reveal) return allowed to 0
        val right = allowed.filterNot { it.first.wrong }
        val eligible = if (hideCam(p)) right.filterNot { isCam(it.second) } else right
        val kept = eligible.filterNot { (s, i) -> filteredOut(p, s, i) }.ifEmpty { eligible }
        return kept to (allowed.size - kept.size)
    }

    /** How many torrents [visible] left out by the torrent rules (the sheet says why). */
    fun torrentsLeftOut(p: SharedPreferences, list: List<Pair<StreamItem, StreamInfo>>, metered: Boolean): Int =
        if (torrentsBlocked(p, metered)) list.count { it.first.torrent } else 0

    fun automatic(p: SharedPreferences, stream: StreamItem, metered: Boolean): Boolean {
        if (!stream.playable || stream.wrong || (stream.torrent && torrentsBlocked(p, metered))) return false
        val info = StreamInfo.of(stream)
        return fits(stream, info) && withinCap(info, maxResolution(p)) && !(hideCam(p) && isCam(info))
    }

    /** Playable streams, best first, as the user wants them ([visible], then [comparator]). */
    fun rank(context: Context, streams: List<StreamItem>) = rank(prefs(context), streams)

    fun rank(p: SharedPreferences, streams: List<StreamItem>, profileId: Long = -1, metered: Boolean = false): List<StreamItem> =
        visible(p, streams.filter { automatic(p, it, metered) }.map { it to StreamInfo.of(it) }, metered).first
            .sortedWith(comparator(p, pinned(p, profileId), metered, mainAddon(p, profileId).takeIf { profileId > 0 })).map { it.first }

    /** "1080p · WEB-DL · Torrentio": what was picked, for the player's notice. */
    fun label(s: StreamItem): String {
        val info = StreamInfo.of(s)
        val release = when (info.release) {
            6 -> "REMUX"; 5 -> "BluRay"; 4 -> "WEB-DL"; 3 -> "WEBRip"; 2 -> "HDTV"; 0 -> "CAM"; else -> null
        }
        return listOfNotNull(info.quality, release, s.addonName).joinToString(" · ")
    }
}
