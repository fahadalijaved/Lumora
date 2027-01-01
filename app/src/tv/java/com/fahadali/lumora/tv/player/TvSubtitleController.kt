package com.fahadali.lumora.tv.player

import com.fahadali.lumora.player.*

import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.ui.SubtitleView
import androidx.preference.PreferenceManager
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.OpenSubtitles
import com.fahadali.lumora.data.PerfLog
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Everything subtitles in the player: side-loading a file (OpenSubtitles, the addons or the device)
 * next to the stream at the current position, the addons' automatic pick that goes in with the
 * stream ([auto]), syncing them ([delayMs]) and the user's subtitle look. Added files stay with the
 * title ([keepFor]), so a source switch or the HLS fallback keeps them (and their sync).
 *
 * R3-10 (T47): [attach] reads the file first, in whatever encoding it came in (SubtitleShift.decode:
 * the byte-order marks, UTF-8, else the old encoding of its language, CP-1256 for Arabic), and hands
 * Media3 a UTF-8 copy in the cache (Media3 reads every file as UTF-8: CP-1256 Arabic was gibberish).
 * [delayMs] moves the showing file: 400 ms after the last change its copy is rewritten with
 * SubtitleShift.shift (SRT, WebVTT, SSA) and the stream reloads at the same position. Embedded tracks
 * can't move ([canSync] false). Reading, decoding and writing never happen on the main thread.
 */
class TvSubtitleController(
    private val activity: AppCompatActivity,
    private val player: ExoPlayer,
    private val subtitleView: SubtitleView?,
    private val pickFile: ActivityResultLauncher<Array<String>>,
    private val sheet: TvPlayerSheet,
    /** The user turned the film's own look on or off. */
    private val onOwnLook: (Boolean) -> Unit = {},
    /** Rebuilds the current stream's source with these subtitle files attached (null = nothing playing). */
    private val rebuild: (List<MediaItem.SubtitleConfiguration>) -> MediaSource?,
) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
    var style = SubtitleStyle.load(prefs)
        private set

    init {
        subtitleView?.let(style::applyTo)
    }

    /** The subtitles showing have a look of their own, and it is on or off; null: they have none. */
    var ownLook: Boolean? = null

    /** The second language's layer: it looks, rises and steps aside as the first does. */
    var second: com.fahadali.lumora.player.SecondSubtitles? = null
        set(value) {
            field = value
            value?.look(style, 1f, style.bottom)
            value?.view?.translationY = subtitleView?.translationY ?: 0f
        }

    /** Title / season / episode of what's playing, for the online search. */
    data class What(val title: String, val year: String?, val season: Int?, val episode: Int?)

    fun searchOnline(what: What) {
        val key = prefs.getString(KEY_API, "")?.trim().orEmpty()
        if (key.isEmpty()) {
            sheet.message(activity.getString(R.string.opensubtitles), activity.getString(R.string.opensubtitles_need_key))
            return
        }
        val langs = prefs.getString(KEY_LANG, "en")?.ifBlank { "en" } ?: "en"
        toast(R.string.subs_searching)
        activity.lifecycleScope.launch {
            val api = OpenSubtitles(activity.app.http, key)
            val results = runCatching { api.search(what.title, langs, what.year, what.season, what.episode) }
            results.exceptionOrNull()?.let {
                toastText(activity.getString(R.string.subs_error, it.message ?: it.javaClass.simpleName))
                return@launch
            }
            val list = results.getOrDefault(emptyList()).take(30)
            if (list.isEmpty()) {
                toast(R.string.subs_none)
                return@launch
            }
            val labels = list.map { r ->
                buildString {
                    append(r.language.uppercase())
                    append("  ·  ")
                    append(r.release.ifBlank { what.title })
                    if (r.hearingImpaired) append("  ·  SDH")
                    if (r.machineTranslated) append("  ·  MT")
                }
            }.toTypedArray()
            sheet.list(activity.getString(R.string.subs_pick), labels.toList()) { i ->
                    activity.lifecycleScope.launch {
                        val file = runCatching { api.download(list[i].fileId, activity.cacheDir) }
                        file.exceptionOrNull()?.let {
                            toastText(activity.getString(R.string.subs_error, it.message ?: ""))
                            return@launch
                        }
                        attach(Uri.fromFile(file.getOrThrow()), list[i].language)
                    }
                }
        }
    }

    fun loadFromDevice() {
        // Many TVs have no file picker at all: it crashed there.
        try {
            pickFile.launch(arrayOf("application/x-subrip", "text/vtt", "text/*", "application/octet-stream", "application/zip"))
        } catch (e: android.content.ActivityNotFoundException) {
            toastText(activity.getString(R.string.tv_no_file_picker))
        }
    }

    private val attached = ArrayList<MediaItem.SubtitleConfiguration>()
    private var attachedFor: String? = null

    /** The addons' best match that went in with the stream (TvPlayerActivity.sideSubtitles). */
    var auto: MediaItem.SubtitleConfiguration? = null
        private set

    /** [from]: its address on the web when what goes in is a copy out of an archive. */
    fun setAuto(config: MediaItem.SubtitleConfiguration, from: String = config.uri.toString()) {
        auto = config
        config.id?.let { origins[it] = from }
    }

    /** The addons' file [url] as it goes in with the stream: itself, or a copy out of its archive ([SubtitleZip]); and what it is. */
    suspend fun prepared(url: String, language: String?, waitMs: Long): Pair<Uri, String> {
        val key = attachedFor
        val uri = Uri.parse(url)
        return withContext(Dispatchers.IO) {
            runCatching {
                SubtitleZip.fromWeb(activity.app.http, url, key, language, waitMs)?.let { f ->
                    val text = SubtitleShift.decode(f.bytes) { SubtitleShift.legacyCharset(language ?: activity.app.settings.subtitleLanguage) }
                    val kind = f.mime ?: sniff(text) ?: mimeFor(uri)
                    val file = File(subsDir, "${SubtitleZip.copyName(url, key)}.${extFor(kind)}")
                    writeReplacing(file, text)
                    Uri.fromFile(file) to kind
                }
            }.getOrNull()
        } ?: (uri to mimeFor(uri))
    }

    /** Another source of the same title: the addons' pick was made for the other file. One moved by hand stays. */
    fun dropAuto() { if (delayMs == 0L) auto = null }

    /** Where each file of ours came from (its track plays a copy), by config id. */
    private val origins = HashMap<String, String>()

    /** The address of the file behind a track (its Format.id); null: a track of the film's own. */
    fun sourceOf(formatId: String?): String? = configOf(formatId)?.id?.let { origins[it] }

    /**
     * The files added stay while it's the same title (another source, the HLS fallback: they
     * vanished on every play()); a new title starts without them, and without a sync offset.
     */
    fun keepFor(url: String) {
        if (url == attachedFor) return
        attached.clear()
        auto = null
        originals.clear()
        stretched.clear()
        origins.clear()
        chooser?.let(player::removeListener)
        chooser = null
        offsets.clear()
        applied.clear()
        syncId = null
        lastAttached = null
        settle?.cancel()
        settle = null
        shiftJob?.cancel()
        shiftJob = null
        attachedFor = url
    }

    /** Every subtitle file that goes in with this title's stream. */
    fun configs(): List<MediaItem.SubtitleConfiguration> = attached + listOfNotNull(auto)

    /** A subtitle file as a track ([default]: chosen as soon as it's there). */
    fun configFor(uri: Uri, language: String?, id: String, default: Boolean, mime: String = mimeFor(uri)): MediaItem.SubtitleConfiguration =
        MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime)
            .setLanguage(language)
            .setSelectionFlags(if (default) C.SELECTION_FLAG_DEFAULT else 0)
            .setId(id)
            .build()

    private fun mimeFor(uri: Uri): String {
        val name = uri.lastPathSegment.orEmpty().lowercase()
        return when {
            name.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            name.endsWith(".ass") || name.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    /**
     * Side-load [uri] (a web address, a picked file or one in the cache) as a subtitle track and
     * switch to it, keeping the playback position. It is read and decoded first (off the main
     * thread) into a UTF-8 copy; a file that can't be read goes in as it is (as before). A file that
     * comes back after another title started is dropped.
     */
    fun attach(uri: Uri, language: String?, quiet: Boolean = false) {
        val forTitle = attachedFor
        activity.lifecycleScope.launch {
            val t = PerfLog.now()
            val mime = mimeFor(uri)
            val copy = decodedCopy(uri, mime, language)
            if (attachedFor != forTitle) return@launch
            val id = "$SIDELOADED${attached.size}"
            if (copy != null) originals[id] = copy.text
            origins[id] = uri.toString()
            attached += configFor(copy?.uri ?: uri, language, id, default = true, mime = copy?.mime ?: mime)
            lastAttached = id
            reload(language, id)
            PerfLog.log("tv subtitles: attached ${if (copy != null) "a UTF-8 copy" else "the file as it is"}, +${PerfLog.now() - t}ms")
            if (!quiet) toast(R.string.subs_loaded)
        }
    }

    private var chooser: Player.Listener? = null

    /**
     * The file [id] is the one to show, whatever else there is in its language: with a second file added, or after a pick
     * among the film's own, the player's own choice was the earlier one. Told as soon as its track is in.
     */
    private fun choose(id: String) {
        chooser?.let(player::removeListener)
        chooser = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                for (g in tracks.groups) {
                    if (g.type != C.TRACK_TYPE_TEXT) continue
                    for (i in 0 until g.length) if (configOf(g.getTrackFormat(i).id)?.id == id) {
                        player.removeListener(this)
                        if (chooser === this) chooser = null
                        if (!g.isTrackSelected(i)) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                        return
                    }
                }
            }
        }.also(player::addListener)
    }

    /** The stream again with [configs] at the same place; [id]'s file, in [language], becomes the one to show. */
    private fun reload(language: String?, id: String) {
        val source = rebuild(configs()) ?: return
        val pos = player.currentPosition
        val playing = player.playWhenReady
        choose(id)
        player.setMediaSource(source, pos)
        player.prepare()
        player.playWhenReady = playing
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .apply { if (language != null) setPreferredTextLanguage(language) }
            .build()
    }

    // ── Reading and decoding (T47) ──

    private class Copy(val uri: Uri, val text: String, val mime: String)

    /** Off the main thread only (it makes the folder). */
    private val subsDir: File get() = File(activity.cacheDir, "subtitles").apply { mkdirs() }

    /** [uri] read, decoded and kept as UTF-8 in the cache (null: it couldn't be read). */
    private suspend fun decodedCopy(uri: Uri, mime: String, language: String?): Copy? {
        val hint = language?.takeIf { it.isNotBlank() } ?: activity.app.settings.subtitleLanguage
        return withContext(Dispatchers.IO) {
            try {
                val text = read(uri, hint)
                val kind = sniff(text) ?: mime
                val file = File(subsDir, "${SubtitleZip.copyName(uri.toString(), attachedFor)}.${extFor(kind)}")
                writeReplacing(file, text)
                Copy(Uri.fromFile(file), text, kind)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }

    /**
     * A subtitle file's text, whatever its encoding: a byte-order mark says it, valid UTF-8 stays
     * UTF-8, anything else is read in the old encoding of [languageHint] (CP-1256 for Arabic, CP-1251
     * for Russian, CP-1252 for most others). Blocking: call it off the main thread.
     */
    private fun read(uri: Uri, languageHint: String?): String {
        val bytes = if (uri.scheme == "http" || uri.scheme == "https") {
            activity.app.http.newCall(okhttp3.Request.Builder().url(uri.toString()).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                r.body?.bytes() ?: throw IOException("Empty")
            }
        } else {
            activity.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Unreadable")
        }
        if (bytes.isEmpty() || bytes.size > MAX_FILE_BYTES) throw IOException("Not a subtitle file (${bytes.size} bytes)")
        return SubtitleShift.decode(SubtitleZip.open(bytes, attachedFor, languageHint).bytes) { SubtitleShift.legacyCharset(languageHint) }
    }

    /** What the text says it is (addon links often have no file extension). */
    private fun sniff(text: String): String? {
        val head = text.trimStart('﻿', ' ', '\t', '\r', '\n')
        return when {
            head.startsWith("WEBVTT") -> MimeTypes.TEXT_VTT
            head.startsWith("[Script Info]", ignoreCase = true) -> MimeTypes.TEXT_SSA
            else -> null
        }
    }

    private fun extFor(mime: String?) = when (mime) {
        MimeTypes.TEXT_VTT -> "vtt"
        MimeTypes.TEXT_SSA -> "ass"
        else -> "srt"
    }

    /** Written next to it, then moved over it (Files.move with REPLACE_EXISTING: File.renameTo won't on Windows). */
    private fun writeReplacing(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    // ── Sync (T47) ──

    /** Each file's text as it came (every offset starts from the original), by config id. */
    private val originals = HashMap<String, String>()
    /** Each file's wanted offset, and the one its copy has now. */
    private val offsets = HashMap<String, Long>()
    private val applied = HashMap<String, Long>()
    /** The file being synced, and the one added last (what a reload in progress is showing). */
    private var syncId: String? = null
    private var lastAttached: String? = null
    private var settle: Job? = null
    private var shiftJob: Job? = null

    /**
     * How far the showing subtitles are moved (ms; + = later, − = earlier), within ±60 s. Each file
     * keeps its own. Setting it takes effect [TvPanelRules.SYNC_SETTLE_MS] after the last change (each
     * one reloads the stream at the same position); with nothing that can move ([canSync] false)
     * setting it does nothing and it reads 0.
     */
    var delayMs: Long
        get() = target()?.id?.let { offsets[it] } ?: 0L
        set(value) {
            val id = target()?.id ?: return
            val v = value.coerceIn(-TvPanelRules.SYNC_MAX_MS, TvPanelRules.SYNC_MAX_MS)
            syncId = id
            offsets[id] = v
            settle?.cancel()
            settle = activity.lifecycleScope.launch {
                delay(TvPanelRules.SYNC_SETTLE_MS)
                applyDelay(id)
            }
        }

    /**
     * The subtitles showing are a file of ours (added, or the addons'): they can be synced. False for
     * an embedded track, and with subtitles off.
     */
    val canSync: Boolean get() = target() != null

    /** Back to 0 at once (no wait). */
    fun resetDelay() {
        val id = target()?.id ?: return
        syncId = id
        offsets[id] = 0L
        settle?.cancel()
        settle = null
        applyDelay(id)
    }

    /** The file the sync acts on: the text track showing when it's ours; none for an embedded one. */
    /** The one showing, when nobody has moved it: its own id; null: not ours, or moved by hand. */
    fun unmoved(formatId: String?): String? = configOf(formatId)?.id?.takeIf { (offsets[it] ?: 0L) == 0L }

    /** What [id]'s file says, with its times. */
    suspend fun linesOf(id: String): List<com.fahadali.lumora.data.Transcript.Line>? = withContext(Dispatchers.IO) {
        val cfg = configs().firstOrNull { it.id == id } ?: return@withContext null
        runCatching { com.fahadali.lumora.data.Transcript.parse(originals[id] ?: read(cfg.uri, cfg.language ?: activity.app.settings.subtitleLanguage)) }.getOrNull()
    }

    /** [id] moved to its place ([SubtitleLineUp]): made for another frame rate ([scale]), then [laterMs] later. By hand it goes on from there. */
    fun lineUp(id: String, laterMs: Long, scale: Double) {
        if (scale != 1.0) { originals.remove(id); applied.remove(id); stretched[id] = scale }
        // (Never exactly nothing: that reads as "not moved".)
        offsets[id] = if (laterMs == 0L) 1L else laterMs
        applyDelay(id)
        toastText(activity.getString(R.string.subs_sync_done, TvPanelRules.delayLabel(laterMs)))
    }

    private val stretched = HashMap<String, Double>()

    private fun target(): MediaItem.SubtitleConfiguration? {
        if (C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes) return null
        val shown = shownTextTrack()
        if (shown != null) return configOf(shown.id)
        // Nothing chosen yet (the stream is being reloaded with a file, or after a shift): the file
        // being synced, else the one just added.
        val id = syncId ?: lastAttached ?: return null
        return configs().firstOrNull { it.id == id }
    }

    private fun shownTextTrack(): Format? {
        for (g in player.currentTracks.groups) {
            if (g.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until g.length) if (g.isTrackSelected(i)) return g.getTrackFormat(i)
        }
        return null
    }

    /**
     * Our file behind a track's Format.id (Media3 may prefix it): the longest id it contains, so
     * "sideloaded:1" never answers for "sideloaded:12".
     */
    private fun configOf(formatId: String?): MediaItem.SubtitleConfiguration? {
        val fid = formatId ?: return null
        return configs().filter { c -> c.id?.let { it in fid } == true }.maxByOrNull { it.id!!.length }
    }

    private fun applyDelay(id: String) {
        val cfg = configs().firstOrNull { it.id == id } ?: return
        val offset = offsets[id] ?: 0L
        if (offset == (applied[id] ?: 0L)) return
        val title = attachedFor
        val known = originals[id]
        val mime = cfg.mimeType ?: MimeTypes.APPLICATION_SUBRIP
        val hint = cfg.language?.takeIf { it.isNotBlank() } ?: activity.app.settings.subtitleLanguage
        shiftJob?.cancel()
        shiftJob = activity.lifecycleScope.launch {
            val t = PerfLog.now()
            val result = withContext(Dispatchers.IO) {
                try {
                    // The first shift of the addons' pick reads it from the web (later ones from memory).
                    val text = known ?: SubtitleShift.stretch(read(cfg.uri, hint), mime, stretched[id] ?: 1.0)
                    val file = File(subsDir, "sync_${(title + "\u0000" + id).hashCode().toUInt()}.${extFor(mime)}")
                    writeReplacing(file, SubtitleShift.shift(text, mime, offset))
                    text to Uri.fromFile(file)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
            if (attachedFor != title) return@launch
            if (result == null) {
                toastText(activity.getString(R.string.subs_sync_failed))
                return@launch
            }
            if (known == null) originals[id] = result.first
            // Changed again meanwhile: that one's wait is running.
            if ((offsets[id] ?: 0L) != offset) return@launch
            val moved = configFor(result.second, cfg.language, id, default = true, mime = mime)
            val i = attached.indexOfFirst { it.id == id }
            when {
                i >= 0 -> attached[i] = moved
                auto?.id == id -> auto = moved
                else -> return@launch
            }
            applied[id] = offset
            syncId = id
            reload(cfg.language, id)
            PerfLog.log("tv subtitles: synced ${TvPanelRules.delayLabel(offset)}, +${PerfLog.now() - t}ms")
        }
    }

    /**
     * How subtitles look, as the dock's rows: OK on one goes to its next value, round and round. Each reads the look as it
     * is when pressed.
     */
    val look = object : TvTracksPanel.Look {
        private fun names(res: Int) = activity.resources.getStringArray(res)
        private fun next(i: Int, n: Int) = (i.coerceAtLeast(0) + 1) % n

        override fun applyTo(view: SubtitleView) = style.applyTo(view)
        override val mine get() = ownLook != true

        override fun rows(): List<TvTracksPanel.LookRow> {
            fun row(id: String, title: Int, value: String?, swatch: Int? = null, next: () -> Unit) = TvTracksPanel.LookRow(id, activity.getString(title), value, swatch, next)
            val size = SubtitleStyle.SIZES.indexOfClosest(style.size)
            val colour = SubtitleStyle.COLORS.indexOf(style.textColor).coerceAtLeast(0)
            val place = SubtitleStyle.POSITIONS.indexOfClosest(style.bottom)
            val own = ownLook?.let { on -> row("own", R.string.subs_own_look, activity.getString(if (on) R.string.tv_on else R.string.tv_off)) { onOwnLook(!on) } }
            // Theirs: nothing else would change anything.
            if (own != null && ownLook == true) return listOf(own)
            return listOfNotNull(
                own,
                row("size", R.string.subs_size, names(R.array.subs_sizes)[size]) {
                    update(style.copy(size = SubtitleStyle.SIZES[next(SubtitleStyle.SIZES.indexOfClosest(style.size), SubtitleStyle.SIZES.size)]))
                },
                row("colour", R.string.subs_color, names(R.array.subs_colors)[colour], swatch = SubtitleStyle.COLORS[colour]) {
                    update(style.copy(textColor = SubtitleStyle.COLORS[next(SubtitleStyle.COLORS.indexOf(style.textColor), SubtitleStyle.COLORS.size)]))
                },
                row("position", R.string.subs_position, names(R.array.subs_positions)[place]) {
                    update(style.copy(bottom = SubtitleStyle.POSITIONS[next(SubtitleStyle.POSITIONS.indexOfClosest(style.bottom), SubtitleStyle.POSITIONS.size)]))
                },
                row("background", R.string.subs_background, names(R.array.subs_backgrounds).getOrNull(style.background)) {
                    update(style.copy(background = next(style.background, names(R.array.subs_backgrounds).size)))
                },
                row("edge", R.string.tv_dock_edge, names(R.array.subs_edges).getOrNull(style.edge)) {
                    update(style.copy(edge = next(style.edge, names(R.array.subs_edges).size)))
                },
                row("bold", R.string.subs_bold, activity.getString(if (style.bold) R.string.tv_on else R.string.tv_off)) { update(style.copy(bold = !style.bold)) },
                row("reset", R.string.subs_reset, null) { update(SubtitleStyle()) },
            )
        }
    }

    /** The sample line in the dock stands for them: the real ones step aside. */
    fun aside(on: Boolean) {
        subtitleView?.alpha = if (on) 0f else 1f
        second?.view?.alpha = if (on) 0f else 1f
    }

    /** While the controls are up, lift subtitles above the seek bar and buttons. */
    /**
     * The controls came up ([visible]): the subtitles rise above them by [liftPx] (the controls'
     * own height), a translation of the subtitle view, so a cue never sits over the action row.
     * (Only raising the bottom padding fraction left the text over the buttons on the TCL.)
     */
    fun liftForControls(visible: Boolean, liftPx: Int = 0) {
        overControls = if (visible) liftPx else 0
        lift()
    }

    /** The dock is up, [px] of it (0: gone): the subtitles stand above it, whatever the controls do meanwhile. */
    fun liftForDock(px: Int) {
        overDock = px
        lift()
    }

    /** The next episode's card is at the foot, [px] tall (0: gone): the subtitles stand over it too. */
    fun liftForCard(px: Int) {
        overCard = px
        lift()
    }

    private var overCard = 0
    private var overControls = 0
    private var overDock = 0

    private fun lift() {
        val sv = subtitleView ?: return
        sv.setBottomPaddingFraction(style.bottom)
        for (v in listOfNotNull(sv, second?.view)) {
            v.animate().cancel()
            v.animate().translationY(-(maxOf(overControls, overDock) + overCard).toFloat()).setDuration(LIFT_MS).start()
        }
    }

    private fun update(s: SubtitleStyle) {
        style = s
        s.save(prefs)
        subtitleView?.let(s::applyTo)
        second?.look(s, 1f, s.bottom)
    }

    private fun toast(res: Int) = com.fahadali.lumora.ui.common.Hud.show(activity, res)
    private fun toastText(text: String) = com.fahadali.lumora.ui.common.Hud.show(activity, text, long = true)

    companion object {
        /** The subtitles' rise / fall with the controls. */
        private const val LIFT_MS = 200L
        const val KEY_API = "opensubtitles_api_key"
        const val KEY_LANG = "subtitle_languages"
        /** Track ids: a file the user added, and the addons' pick put in with the stream. */
        const val SIDELOADED = "sideloaded:"
        const val AUTO = "auto:"
        /** Larger than any subtitle file: something else (a page, a video) was linked. */
        private const val MAX_FILE_BYTES = 8 * 1024 * 1024

        private fun FloatArray.indexOfClosest(v: Float) = indices.minByOrNull { kotlin.math.abs(this[it] - v) } ?: 0

        /**
         * Works out what to search for from the player's title/subtitle: episodes are queued as
         * "3. Pilot" with subtitle "Show · Season 1"; movies are the (provider-prefixed) name.
         */
        fun whatFor(title: String, subtitle: String?): What {
            val season = subtitle?.let { Regex("""Season (\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
            return if (season != null) {
                val show = subtitle.substringBefore(" · ").trim()
                val ep = Regex("""^(\d+)\.""").find(title.trim())?.groupValues?.get(1)?.toIntOrNull()
                What(Titles.clean(show), null, season, ep)
            } else {
                What(Titles.clean(title), Titles.year(title), null, null)
            }
        }
    }
}
