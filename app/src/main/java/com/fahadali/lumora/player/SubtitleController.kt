package com.fahadali.lumora.player

import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.ui.SubtitleView
import androidx.preference.PreferenceManager
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.OpenSubtitles
import com.fahadali.lumora.ui.common.Titles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Everything subtitles in the player: side-loading a file (OpenSubtitles, the addons or the device)
 * next to the stream at the current position, syncing it, and the user's subtitle look.
 */
class SubtitleController(
    private val activity: AppCompatActivity,
    private val player: ExoPlayer,
    private val subtitleView: SubtitleView?,
    private val pickFile: ActivityResultLauncher<Array<String>>,
    private val sheet: PlayerSheet,
    /** Rebuilds the current stream's source with these subtitle files attached (null = nothing playing). */
    private val rebuild: (List<MediaItem.SubtitleConfiguration>) -> MediaSource?,
    /** The player's own notice ([long]: an error to read). */
    private val notify: (text: String, long: Boolean) -> Unit,
) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
    var style = SubtitleStyle.load(prefs)
        private set

    /** The picture's share of the player's height (PlayerActivity.updateSubtitleScale). */
    var pictureScale = 1f
        set(value) {
            if (kotlin.math.abs(value - field) < 0.01f) return
            field = value
            subtitleView?.let { style.applyTo(it, value) }
            looked()
        }

    /** The second language's layer: it looks and moves as the first does. */
    var second: SecondSubtitles? = null
        set(value) {
            field = value
            looked()
        }
    private var lifted = false
    private val bottom get() = if (lifted) maxOf(style.bottom, 0.3f) else style.bottom

    private fun looked() {
        second?.look(style, pictureScale, bottom)
    }

    init {
        subtitleView?.let { style.applyTo(it, pictureScale) }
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

    fun loadFromDevice() = pickFile.launch(arrayOf("application/x-subrip", "text/vtt", "text/*", "application/octet-stream"))

    private val attached = ArrayList<MediaItem.SubtitleConfiguration>()
    private var attachedFor: String? = null

    /** The addons' best match that went in with the stream (PlayerActivity.sideSubtitles). */
    var auto: MediaItem.SubtitleConfiguration? = null
        private set

    fun setAuto(config: MediaItem.SubtitleConfiguration) { auto = config }

    /** Another source of the same title: the addons' pick was made for the other file. One moved by hand stays. */
    fun dropAuto() { if (offsetMs == 0L) auto = null }

    /**
     * The files added stay while it's the same title (another source, the HLS fallback: they
     * vanished on every switch); a new title starts without them, and without a sync offset.
     */
    fun keepFor(url: String) {
        if (url == attachedFor) return
        attached.clear()
        auto = null
        originals.clear()
        offsetMs = 0
        syncId = null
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

    /** A picked file's real name (a content:// address ends in a number, not its name). */
    private fun nameOf(uri: Uri): String = when (uri.scheme) {
        "content" -> runCatching {
            activity.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment
        else -> uri.lastPathSegment
    }.orEmpty().lowercase()

    /** From the file's type or name (picked files were all read as SRT). */
    private fun mimeFor(uri: Uri): String {
        val type = if (uri.scheme == "content") runCatching { activity.contentResolver.getType(uri) }.getOrNull().orEmpty() else ""
        val name = nameOf(uri)
        return when {
            name.endsWith(".vtt") || type == "text/vtt" -> MimeTypes.TEXT_VTT
            name.endsWith(".ass") || name.endsWith(".ssa") || "ssa" in type || type.endsWith("/x-ass") -> MimeTypes.TEXT_SSA
            name.endsWith(".ttml") || name.endsWith(".dfxp") || "ttml" in type -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    /** Side-load [uri] as a subtitle track and switch to it, keeping the playback position. */
    fun attach(uri: Uri, language: String?, quiet: Boolean = false) {
        activity.lifecycleScope.launch {
            // A file on the phone: read once, kept as UTF-8 (Media3 reads every file as UTF-8, so
            // a CP-1256 Arabic or Latin-1 one came out as gibberish).
            val mime = mimeFor(uri)
            val use = if (uri.scheme == "content" || uri.scheme == "file") normalized(uri, mime, language) ?: uri else uri
            attached += configFor(use, language, "$SIDELOADED${attached.size}", default = true, mime = mime)
            reload(language)
            if (!quiet) toast(R.string.subs_loaded)
        }
    }

    /** The stream again with [configs] at the same place; [language] becomes the one to show. */
    private fun reload(language: String? = null) {
        val source = rebuild(configs()) ?: return
        val pos = player.currentPosition
        val playing = player.playWhenReady
        player.setMediaSource(source, pos)
        player.prepare()
        player.playWhenReady = playing
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .apply { if (language != null) setPreferredTextLanguage(language) }
            .build()
    }

    private val subsDir get() = java.io.File(activity.cacheDir, "subtitles").apply { mkdirs() }

    /** The file read and decoded, as a UTF-8 copy in the cache (null: it couldn't be read). */
    private suspend fun normalized(uri: Uri, mime: String, language: String?): Uri? = withContext(Dispatchers.IO) {
        val text = runCatching { read(uri, language) }.getOrNull() ?: return@withContext null
        val file = java.io.File(subsDir, "${uri.toString().hashCode().toUInt()}.${extFor(mime)}")
        runCatching { file.writeText(text) }.getOrNull() ?: return@withContext null
        Uri.fromFile(file)
    }

    /**
     * A subtitle file's text, whatever its encoding (web, picked file or our own copy): not UTF-8,
     * it's read in the old encoding of its [language] (else the subtitle language in Settings, else
     * the phone's).
     */
    private fun read(uri: Uri, language: String?): String {
        val bytes = if (uri.scheme == "http" || uri.scheme == "https") {
            activity.app.http.newCall(okhttp3.Request.Builder().url(uri.toString()).build()).execute().use { r ->
                if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                r.body?.bytes() ?: throw java.io.IOException("Empty")
            }
        } else {
            activity.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw java.io.IOException("Unreadable")
        }
        val hint = language ?: activity.app.settings.subtitleLanguage ?: java.util.Locale.getDefault().language
        return SubtitleShift.decode(bytes) { SubtitleShift.legacyCharset(hint) }
    }

    private fun extFor(mime: String?) = when (mime) {
        MimeTypes.TEXT_VTT -> "vtt"
        MimeTypes.TEXT_SSA -> "ass"
        MimeTypes.APPLICATION_TTML -> "ttml"
        else -> "srt"
    }

    // ── Sync ──

    /** How far the showing subtitles are moved (ms; + = later), for [syncId]. */
    var offsetMs = 0L
        private set
    /** The track being synced (its config id). */
    private var syncId: String? = null
    /** Each synced file's text as it came (so every offset starts from the original). */
    private val originals = HashMap<String, String>()
    private val applyOffset = Runnable { shiftNow() }
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * The track showing ([formatId]: its Format.id) is one of ours (added or the addons'): it can be
     * synced. Embedded tracks can't.
     */
    fun syncable(formatId: String?): Boolean = configOf(formatId) != null

    private fun configOf(formatId: String?): MediaItem.SubtitleConfiguration? =
        formatId?.let { id -> configs().firstOrNull { c -> c.id != null && id.contains(c.id!!) } }

    /** Start syncing the track [formatId] (another track starts from 0). */
    fun beginSync(formatId: String?) {
        val id = configOf(formatId)?.id ?: return
        if (id != syncId) { syncId = id; offsetMs = 0 }
    }

    /** Move it by [deltaMs]; applied once the taps stop (each change reloads the stream). */
    fun nudge(deltaMs: Long) {
        if (syncId == null) return
        offsetMs = (offsetMs + deltaMs).coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)
        handler.removeCallbacks(applyOffset)
        handler.postDelayed(applyOffset, SYNC_SETTLE_MS)
    }

    /** "+0.3 s" / "−1.2 s" / "0.0 s". */
    fun offsetLabel(): String = offsetText(offsetMs)

    /**
     * How far the track [formatId] (its Format.id) is moved, as [offsetLabel] says it: the offset
     * being worked on when it's that track, "0.0 s" for any other (R2-08: the Subtitles list's
     * "Sync · +0.3 s" row, read before the shift opens).
     */
    fun offsetLabelFor(formatId: String?): String {
        val id = configOf(formatId)?.id
        return offsetText(if (id != null && id == syncId) offsetMs else 0L)
    }

    /**
     * The address of the file behind the track [formatId] when it's one of ours (added or the
     * addons'), as it went in: the Subtitles list ticks the online one that's showing. Null for an
     * embedded track.
     */
    fun sourceOf(formatId: String?): String? = configOf(formatId)?.uri?.toString()

    private fun offsetText(ms: Long): String {
        val s = "%.1f".format(java.util.Locale.getDefault(), kotlin.math.abs(ms) / 1000f)
        return when {
            ms > 0 -> "+$s s"
            ms < 0 -> "\u2212$s s"
            else -> "$s s"
        }
    }

    private fun shiftNow() {
        val id = syncId ?: return
        val cfg = configs().firstOrNull { it.id == id } ?: return
        val offset = offsetMs
        activity.lifecycleScope.launch {
            val shifted = withContext(Dispatchers.IO) {
                val text = originals[id] ?: runCatching { read(cfg.uri, cfg.language) }.getOrNull()?.also { originals[id] = it } ?: return@withContext null
                val file = java.io.File(subsDir, "sync_${id.hashCode().toUInt()}_$offset.${extFor(cfg.mimeType)}")
                runCatching { file.writeText(SubtitleShift.shift(text, cfg.mimeType, offset)) }.getOrNull() ?: return@withContext null
                Uri.fromFile(file)
            }
            if (shifted == null) {
                toastText(activity.getString(R.string.subs_sync_failed))
                return@launch
            }
            if (syncId != id || offsetMs != offset) return@launch
            // Same id and language; chosen as soon as it's there (it's the one being watched).
            val moved = configFor(shifted, cfg.language, id, default = true, mime = cfg.mimeType ?: MimeTypes.APPLICATION_SUBRIP)
            val i = attached.indexOfFirst { it.id == id }
            if (i >= 0) attached[i] = moved else if (auto?.id == id) auto = moved else return@launch
            reload(cfg.language)
            notify(activity.getString(R.string.subs_sync_done, offsetLabel()), false)
        }
    }

    fun showStyle() {
        val ctx = activity
        val options = arrayOf(
            ctx.getString(R.string.subs_size),
            ctx.getString(R.string.subs_color),
            ctx.getString(R.string.subs_background),
            ctx.getString(R.string.subs_edge),
            ctx.getString(R.string.subs_position),
            ctx.getString(if (style.bold) R.string.subs_bold_off else R.string.subs_bold_on),
            ctx.getString(R.string.subs_reset),
        )
        sheet.list(ctx.getString(R.string.subs_style), options.toList()) { i ->
                when (i) {
                    0 -> pick(R.string.subs_size, R.array.subs_sizes, SubtitleStyle.SIZES.indexOfClosest(style.size)) {
                        update(style.copy(size = SubtitleStyle.SIZES[it]))
                    }
                    1 -> pick(R.string.subs_color, R.array.subs_colors, SubtitleStyle.COLORS.indexOf(style.textColor)) {
                        update(style.copy(textColor = SubtitleStyle.COLORS[it]))
                    }
                    2 -> pick(R.string.subs_background, R.array.subs_backgrounds, style.background) {
                        update(style.copy(background = it))
                    }
                    3 -> pick(R.string.subs_edge, R.array.subs_edges, style.edge) { update(style.copy(edge = it)) }
                    4 -> pick(R.string.subs_position, R.array.subs_positions, SubtitleStyle.POSITIONS.indexOfClosest(style.bottom)) {
                        update(style.copy(bottom = SubtitleStyle.POSITIONS[it]))
                    }
                    5 -> update(style.copy(bold = !style.bold))
                    6 -> update(SubtitleStyle())
                }
            }
    }

    /** While the controls are up, lift subtitles above the seek bar and buttons. */
    fun liftForControls(visible: Boolean) {
        lifted = visible
        subtitleView?.setBottomPaddingFraction(bottom)
        looked()
    }

    private fun pick(title: Int, items: Int, checked: Int, onPick: (Int) -> Unit) {
        sheet.list(activity.getString(title), activity.resources.getStringArray(items).toList(), checked.coerceAtLeast(0), onPick = onPick)
    }

    private fun update(s: SubtitleStyle) {
        style = s
        s.save(prefs)
        subtitleView?.let { s.applyTo(it, pictureScale) }
        looked()
    }

    private fun toast(res: Int) = notify(activity.getString(res), false)
    private fun toastText(text: String) = notify(text, true)

    companion object {
        const val KEY_API = "opensubtitles_api_key"
        const val KEY_LANG = "subtitle_languages"
        /** A sync is applied this long after the last tap. */
        private const val SYNC_SETTLE_MS = 600L
        private const val MAX_OFFSET_MS = 60_000L
        /** Track ids: a file the user added, and the addons' pick put in with the stream. */
        const val SIDELOADED = "sideloaded:"
        const val AUTO = "auto:"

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
