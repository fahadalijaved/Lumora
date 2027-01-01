package com.fahadali.lumora.player

import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.stremio.Stremio

/**
 * The phone player's labelled actions under the seek bar (Lumora Cinematic, design round D-07,
 * docs/DESIGN_CINEMATIC.md 5.6): of the actions there are right now, which sit in the row, in what
 * order, and which go to More. The row never scrolls sideways: it holds at most [WIDE_SLOTS] actions
 * from [WIDE_DP] wide (the phone on its side, the unfolded screen) and [NARROW_SLOTS] below that,
 * then More, which is always the last one and only there when it holds something.
 *
 * Priority is the order of [Id]: Next episode, Episodes / Channels, Subtitles, Audio, Sources, Guide,
 * Speed, Chapters, Quality, From start / Back to live, Last channel. Boost, Sleep timer, Stream info, Wrong video, Open in,
 * Multi-view and the picture shape are rarely needed (or a gesture does the same: pinch walks the
 * shapes), so they always go to More, room or not.
 *
 * Pure: unit-tested in PlayerActionsTest. The player works out what's available and what each one
 * says ([PlayerActivity.updateActions]); this only decides the places.
 */
object PlayerActions {

    /** Every action the phone player can offer, in priority order (the row's order too). */
    enum class Id {
        NEXT, EPISODES, CHANNELS, SUBTITLES, AUDIO, SOURCES, GUIDE, SPEED, CHAPTERS, QUALITY,
        FROM_START, BACK_TO_LIVE, LAST_CHANNEL,
        BOOST, SLEEP, STREAM_INFO, WRONG_VIDEO, OPEN_IN, MULTIVIEW, ASPECT,
    }

    /** [row]: the actions in the row, in order; [more]: the ones in More, in order (empty: no More). */
    data class Split(val row: List<Id>, val more: List<Id>)

    /** One place in the row: an action, or More. */
    sealed interface Slot {
        data class Action(val id: Id) : Slot
        data object More : Slot
    }

    /** From this width (dp) the row takes [WIDE_SLOTS] actions; below it, [NARROW_SLOTS]. */
    const val WIDE_DP = 640
    const val WIDE_SLOTS = 6
    const val NARROW_SLOTS = 4

    /** Always in More, never in the row. */
    val ALWAYS_MORE: Set<Id> = setOf(Id.BOOST, Id.SLEEP, Id.STREAM_INFO, Id.WRONG_VIDEO, Id.OPEN_IN, Id.MULTIVIEW, Id.ASPECT)

    /** How many actions the row takes at [widthDp] (More not counted). */
    fun capacity(widthDp: Int): Int = if (widthDp >= WIDE_DP) WIDE_SLOTS else NARROW_SLOTS

    /**
     * [available] (any order; a repeat counts once) placed for a screen [widthDp] wide: the row takes
     * the highest-priority ones that may sit there, up to [capacity]; everything else, in priority
     * order, is More's. When everything fits there is no More.
     */
    fun split(available: List<Id>, widthDp: Int): Split {
        val ordered = available.distinct().sortedBy { it.ordinal }
        val row = ordered.filter { it !in ALWAYS_MORE }.take(capacity(widthDp))
        val inRow = row.toHashSet()
        return Split(row, ordered.filter { it !in inRow })
    }

    /** The row's places, start to end: [split]'s row, then More whenever More holds something. */
    fun slots(split: Split): List<Slot> {
        val out = ArrayList<Slot>(split.row.size + 1)
        split.row.mapTo(out) { Slot.Action(it) }
        if (split.more.isNotEmpty()) out += Slot.More
        return out
    }

    /**
     * Which of an action's labels to show in its slot: the first of [widthsPx] (each label's width,
     * the fullest first: "Subtitles · EN", then "EN") that fits [roomPx]; none fits: the last one
     * (it ellipsizes). Labels never wrap.
     */
    fun fitting(widthsPx: FloatArray, roomPx: Float): Int {
        if (widthsPx.isEmpty()) return 0
        for (i in widthsPx.indices) if (widthsPx[i] <= roomPx) return i
        return widthsPx.lastIndex
    }

    /**
     * One slot's width (px) when [count] slots share a row [rowPx] wide: an equal share, but at most
     * [maxPx] (a few actions on a wide screen stay a centred group, not spread to the edges) and
     * never under [minPx] (64dp: a slot's narrowest). Every slot has this width, so a label that
     * changes ("Subtitles" to "Subtitles · EN") never moves its neighbours, and nothing scrolls.
     */
    fun slotWidth(rowPx: Int, count: Int, minPx: Int, maxPx: Int = Int.MAX_VALUE): Int =
        if (count <= 0) minPx else maxOf(minPx, minOf(maxPx, rowPx / count))
}

/**
 * UX Round 3, R3-06 (phone player): the pure rules behind the top bar's stream badges, the episode
 * line, the "Resumed at 42:10 · Start over" pill, the loading cover's gate, Open in and a doze's
 * save. Kept apart from the Android code so they are unit-tested (R3PlayerTest); the player works
 * out the facts and shows what these decide.
 */
object PlayerRules {

    // ── P61: what is really playing ──

    /** ExoPlayer's C.COLOR_TRANSFER_ST2084 (PQ: HDR10, HDR10+) and C.COLOR_TRANSFER_HLG. */
    const val TRANSFER_PQ = 6
    const val TRANSFER_HLG = 7
    /** MimeTypes.VIDEO_DOLBY_VISION, MimeTypes.AUDIO_E_AC3_JOC and the "ec+3" codec string (Atmos in Dolby Digital Plus). */
    private const val MIME_DOLBY_VISION = "video/dolby-vision"
    private const val MIME_E_AC3_JOC = "audio/eac3-joc"
    private const val CODEC_E_AC3_JOC = "ec+3"
    /** Dolby Vision's codec strings (HEVC and AV1 based), when the decoder took it as plain HEVC / AV1. */
    private val DV_CODECS = listOf("dvh1", "dvhe", "dav1", "dva1", "dvav")

    /** What the video track playing says about itself (its Format, not the addon's release name). */
    data class VideoFacts(
        val width: Int,
        val height: Int,
        val mime: String? = null,
        val codecs: String? = null,
        /** The colour transfer (TRANSFER_PQ, TRANSFER_HLG; -1 unknown). */
        val colorTransfer: Int = -1,
        /** HDR10's static metadata is there (mastering display, light levels). */
        val hdrStaticInfo: Boolean = false,
    )

    /** What the audio track playing says about itself. */
    data class AudioFacts(val channels: Int, val mime: String? = null, val codecs: String? = null)

    /**
     * The usual name's height for a video size. Films are often cropped to scope (1920×804), so go
     * by the long side first: 1920 wide is "1080p" whatever the height.
     */
    fun qualityHeight(w: Int, h: Int): Int {
        if (w <= 0 || h <= 0) return maxOf(h, 0)
        val long = maxOf(w, h)
        val short = minOf(w, h)
        return when {
            long >= 3400 -> 2160
            long >= 2400 -> 1440
            long >= 1800 -> 1080
            long >= 1200 -> 720
            long >= 900 -> maxOf(540, short)
            else -> short
        }
    }

    /** "4K", "1080p", "720p"; null when the size isn't known. */
    fun qualityName(w: Int, h: Int): String? {
        val q = qualityHeight(w, h)
        return when {
            q <= 0 -> null
            q >= 2160 -> "4K"
            else -> "${q}p"
        }
    }

    /** "DV", "HDR10", "HDR" (PQ without HDR10's metadata) or "HLG"; null for SDR or unknown. */
    fun hdrShort(v: VideoFacts): String? {
        val dv = v.mime == MIME_DOLBY_VISION ||
            v.codecs?.split(',')?.any { c -> DV_CODECS.any { c.trim().startsWith(it, ignoreCase = true) } } == true
        return when {
            dv -> "DV"
            v.colorTransfer == TRANSFER_PQ -> if (v.hdrStaticInfo) "HDR10" else "HDR"
            v.colorTransfer == TRANSFER_HLG -> "HLG"
            else -> null
        }
    }

    /** Surround only ("5.1", "7.1", "4ch"): stereo is what everything is. */
    fun channelLayout(channels: Int): String? = when {
        channels == 6 -> "5.1"
        channels == 8 -> "7.1"
        channels > 2 -> "${channels}ch"
        else -> null
    }

    /** Dolby Atmos in Dolby Digital Plus (E-AC-3 JOC), as the stream declares it. */
    fun isAtmos(a: AudioFacts): Boolean = a.mime == MIME_E_AC3_JOC ||
        a.codecs?.split(',')?.any { it.trim().equals(CODEC_E_AC3_JOC, ignoreCase = true) } == true

    /**
     * The top bar's badges, in the order they matter (the row drops chips from the END when they
     * don't fit): the quality, HDR10 / DV / HLG, the surround layout, Atmos, then the addon's name
     * (Stremio only: [addon] null otherwise), so the addon is the first to go. Nothing for live TV,
     * and nothing before the stream's own formats are known (the addon alone, then the rest coming
     * in ahead of it, would make the row jump).
     */
    fun streamBadges(live: Boolean, video: VideoFacts?, audio: AudioFacts?, addon: String?): List<String> {
        if (live || (video == null && audio == null)) return emptyList()
        val out = ArrayList<String>(5)
        if (video != null) {
            qualityName(video.width, video.height)?.let { out += it }
            hdrShort(video)?.let { out += it }
        }
        if (audio != null) {
            channelLayout(audio.channels)?.let { out += it }
            if (isAtmos(audio)) out += "Atmos"
        }
        addon?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
        return out
    }

    // ── P61: the episode line ("S1 E3 · Pilot") ──

    /** A queued episode's name ("3. Pilot", R.string.episode_n_title): its number and its title. */
    val EPISODE_NAME = Regex("^(\\d+)\\. (.+)$")

    /**
     * An episode's season and number: from its Stremio id ("tt…:1:4", "tmdb:1399:1:4"; anime ids
     * like "kitsu:1234:5" have no season), else from Xtream's "4. Title" ([title]) under
     * "Show · Season 1" ([subtitle]). Null: not an episode with a number.
     */
    fun episodeNumbers(url: String, title: String?, subtitle: String?): Pair<Int?, Int>? {
        val key = Stremio.parseKey(url)
        if (key != null) {
            if (key.first != Stremio.TYPE_SERIES) return null
            val parts = key.second.split(':')
            if (parts.size < 3) return null
            val episode = parts.last().toIntOrNull() ?: return null
            val season = if (parts[0].startsWith("tt") || parts.size >= 4) parts[parts.size - 2].toIntOrNull() else null
            return season to episode
        }
        val episode = title?.let { EPISODE_NAME.find(it) }?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val season = subtitle?.substringAfterLast(" · ", "")?.filter { it.isDigit() }?.toIntOrNull()
        return season to episode
    }

    /** "4. Pilot" (a queued episode's name) -> "Pilot". */
    fun episodeTitle(name: String): String = EPISODE_NAME.find(name)?.groupValues?.get(2) ?: name

    /** An episode as the top bar, the zap banner and the loading cover say it: the show over "S1 E3 · Pilot". */
    data class EpisodeHeading(val show: String, val season: Int?, val episode: Int, val title: String)

    /**
     * [url]'s heading when it is an episode ([episode]: a Stremio series key, an Xtream episode or
     * an item of a series page) queued as [title] ("3. Pilot") under [subtitle] ("Show · Season 1");
     * [name] stands in for a blank title. Null: say its name as it is.
     */
    fun episodeHeading(url: String, episode: Boolean, title: String?, subtitle: String?, name: String): EpisodeHeading? {
        if (!episode || subtitle == null || " · " !in subtitle) return null
        val show = subtitle.substringBeforeLast(" · ").takeIf { it.isNotBlank() } ?: return null
        val (season, number) = episodeNumbers(url, title, subtitle) ?: return null
        return EpisodeHeading(show, season, number, episodeTitle(title?.takeIf { it.isNotBlank() } ?: name))
    }

    // ── P63: the loading cover ──

    /**
     * Whether [url] starts on the loading cover: a Stremio film or episode (not its live TV and
     * channels), or an IPTV film or episode of an Xtream playlist ([xtream]) that has a page of its
     * own, whose row is [pageKind] (MOVIE or SERIES). Catch-up "From the start" and guide replays are
     * queued as films too, but with no page (null): they never get a channel logo as their cover.
     */
    fun wantsCover(url: String, xtream: Boolean, pageKind: String?): Boolean {
        Stremio.parseKey(url)?.let { (type, _) -> return type != Stremio.TYPE_TV && type != Stremio.TYPE_CHANNEL }
        return xtream && (pageKind == Kind.MOVIE || pageKind == Kind.SERIES)
    }

    // ── P62: "Resumed at 42:10 · Start over" ──

    /** A resume point this far in gets the pill; it shows this long after the first frame. */
    const val START_OVER_FROM_MS = 60_000L
    const val START_OVER_SHOWN_MS = 6_000L

    /** How an item's start came about, for [offersStartOver]. */
    data class ResumeStart(
        /** This item's first start in the player (not a retry after an error, not another source for it). */
        val firstStart: Boolean,
        /** A start point was handed over: a source switch, an expired link, an error clip, the HLS retry. */
        val handedStart: Boolean,
        /** It starts from its saved resume point. */
        val stored: Boolean,
        /** Where it starts (after SmartResume's step back); null: from the beginning. */
        val resumeAtMs: Long?,
        /** The recap, the doze question or tonight's limit is (or was) up for it. */
        val carded: Boolean,
        /** Long-press › Choose source: it opened on the Sources panel. */
        val chosen: Boolean,
    )

    /** It resumed by itself, far enough in, with nothing else saying so: the pill is offered. */
    fun offersStartOver(s: ResumeStart): Boolean =
        s.firstStart && !s.handedStart && s.stored && !s.carded && !s.chosen && (s.resumeAtMs ?: 0L) >= START_OVER_FROM_MS

    /**
     * The offered pill may show now: not in a window ([pip]), not locked, not over an addon's error
     * clip, and nothing else in its way ([blocked]: the loading cover, a panel, Up next, "Still
     * watching?", the error card).
     */
    fun showsStartOver(pip: Boolean, locked: Boolean, errorClip: Boolean, blocked: Boolean): Boolean =
        !pip && !locked && !errorClip && !blocked

    // ── R1-03: a doze's save ──

    /**
     * A doze being put away (goodnight, the end of the queue, "Still watching?" unanswered) saves
     * the episode as left untouched: its place, but never past this share of it, so the save can't
     * tick it (95%), tell Trakt it was finished (90%) or make it Up next.
     */
    const val DOZE_SAVE_CAP = 0.89

    /** Where a save puts [positionMs] of [durationMs]: as it is, or capped while [dozing]. */
    fun savedPosition(positionMs: Long, durationMs: Long, dozing: Boolean): Long =
        if (dozing && durationMs > 0) minOf(positionMs, (durationMs * DOZE_SAVE_CAP).toLong()) else positionMs

    /** Waiting this long with this much of it loaded, the player itself is stuck (a decoder that stopped answering), not the source. */
    const val STUCK_AFTER_MS = 10_000L
    const val STUCK_LOADED_MS = 8_000L
    /** It is started again at the same spot this often per title at most. */
    const val STUCK_TRIES = 2

    fun stuckLoaded(loadedAheadMs: Long, tries: Int): Boolean = loadedAheadMs >= STUCK_LOADED_MS && tries < STUCK_TRIES

    /** While a title plays its place is kept this often: an app the system closes says no goodbye (the owner, 2026-12-25). */
    const val KEEP_PLACE_MS = 20_000L

    /**
     * Whether [positionMs] is kept on the way ([KEEP_PLACE_MS]): only a plain place in the middle. Barely started, nearly over
     * or at its credits ([creditsMs]) means something (cleared, ticked, told to Trakt), and that is for leaving the player to say.
     */
    fun keepsPlace(positionMs: Long, durationMs: Long, creditsMs: Long?): Boolean =
        durationMs > 0 && positionMs >= 30_000 && positionMs < durationMs * 0.9 && (creditsMs == null || positionMs < creditsMs)

    /**
     * What a track is called: its own name, else its language, else "Track n" by its place in the LIST ([before] rows are above
     * it). Each track is a group of its own, so counted inside its group every nameless one was "Track 1".
     */
    fun trackName(label: String?, language: String?, before: Int, numbered: (Int) -> String): String =
        label?.takeIf { it.isNotBlank() } ?: language?.takeIf { it.isNotBlank() } ?: numbered(before + 1)

    // ── P64: Open in (another app) ──

    /**
     * Whether the stream playing can go to another app: a link it can fetch. Not a torrent (its link
     * is Lumora's own server on the phone, which stops when Lumora goes to the background), not a file
     * of Lumora's (no app may read it), not a DRM stream (they can't decrypt it), not a key.
     */
    fun opensExternally(url: String?, torrent: Boolean, drm: Boolean): Boolean {
        val u = url?.trim().orEmpty()
        if (u.isEmpty() || torrent || drm) return false
        return !(u.startsWith("stremio:") || u.startsWith("magnet:") || u.startsWith("file:") || u.startsWith("/"))
    }

    /**
     * MX Player's (and Just Player's) "headers" extra: name, value, name, value. The stream's own
     * [userAgent] (else one in its [headers] lines, else the playlist's [fallbackUserAgent]), its
     * [referrer], then its other "Name: value" lines; one of each name, the explicit fields first.
     */
    fun externalHeaders(userAgent: String?, referrer: String?, headers: String?, fallbackUserAgent: String?): Array<String> {
        val byName = LinkedHashMap<String, Pair<String, String>>()
        fun put(name: String, value: String?, replace: Boolean) {
            val n = name.trim()
            val v = value?.trim().orEmpty()
            if (n.isEmpty() || v.isEmpty()) return
            val k = n.lowercase()
            if (replace || k !in byName) byName[k] = n to v
        }
        put(UA, userAgent, replace = true)
        put(REFERER, referrer, replace = true)
        headers?.lineSequence()?.forEach { line ->
            val at = line.indexOf(':')
            if (at > 0) put(line.substring(0, at), line.substring(at + 1), replace = false)
        }
        put(UA, fallbackUserAgent, replace = false)
        // User-Agent and Referer lead, whatever order the lines came in.
        val ordered = listOfNotNull(byName.remove(UA.lowercase()), byName.remove(REFERER.lowercase())) + byName.values
        return ordered.flatMap { listOf(it.first, it.second) }.toTypedArray()
    }

    private const val UA = "User-Agent"
    private const val REFERER = "Referer"
}
