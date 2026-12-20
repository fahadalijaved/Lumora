package com.fahadali.lumora.player.cast

import android.content.Context
import android.net.Uri
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.common.images.WebImage

/** Small helpers around the Cast framework (null / false where Play services can't cast). */
object Casting {
    fun context(ctx: Context): CastContext? = runCatching {
        @Suppress("DEPRECATION")
        CastContext.getSharedInstance(ctx.applicationContext)
    }.getOrNull()

    private val riskyAudio = listOf(
        Regex("""\bTrue-?HD\b""", RegexOption.IGNORE_CASE) to "TrueHD",
        Regex("""\bDTS(-?HD|-?X|-?MA)?\b""", RegexOption.IGNORE_CASE) to "DTS",
        Regex("""\bAtmos\b""", RegexOption.IGNORE_CASE) to "Dolby Atmos",
        Regex("""\b(E-?AC-?3|DDP|DD\+|DDPA)""", RegexOption.IGNORE_CASE) to "Dolby Digital Plus",
        Regex("""\b(AC-?3|DD[ .]?[257]\.?[01]|Dolby[ .]Digital)\b""", RegexOption.IGNORE_CASE) to "Dolby Digital",
    )
    // "AAC2.0" / "AAC5.1": the channel count follows straight on, so no word break is required there.
    private val safeAudio = Regex("""\b(AAC|Opus|MP3|FLAC)(?=\d|\b)""", RegexOption.IGNORE_CASE)

    /**
     * Audio a Chromecast / TV cast player usually can't decode (the picture plays, silently), read
     * from the release name; null if it looks fine or isn't stated.
     */
    fun audioRisk(releaseText: String): String? {
        if (safeAudio.containsMatchIn(releaseText)) return null
        return riskyAudio.firstOrNull { it.first.containsMatchIn(releaseText) }?.second
    }

    /** The release says its audio is something a TV plays (AAC / Opus / MP3 / FLAC). */
    fun audioSafe(releaseText: String) = safeAudio.containsMatchIn(releaseText) && audioRisk(releaseText) == null

    /** A TV can only play plain http(s) URLs it can reach, with no custom request headers. */
    fun canCast(url: String, needsHeaders: Boolean): Boolean {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        val host = u.host.orEmpty()
        val local = host == "localhost" || host.startsWith("127.") || host == "0.0.0.0"
        return (u.scheme == "http" || u.scheme == "https") && !local && !needsHeaders
    }

    private fun mimeOf(url: String): String {
        val path = Uri.parse(url).path.orEmpty().lowercase()
        return when {
            path.endsWith(".m3u8") || url.contains("m3u8", true) -> "application/x-mpegURL"
            path.endsWith(".mpd") -> "application/dash+xml"
            path.endsWith(".mkv") -> "video/x-matroska"
            path.endsWith(".webm") -> "video/webm"
            path.endsWith(".ts") -> "video/mp2t"
            else -> "video/mp4"
        }
    }

    /**
     * Start [url] on the connected TV at [positionMs]; [subtitlesUrl]: a WebVTT file the TV can
     * fetch itself (the only kind Google's receiver shows), switched on.
     */
    fun load(
        session: CastSession, url: String, title: String, subtitle: String?, poster: String?, live: Boolean, positionMs: Long,
        subtitlesUrl: String? = null, subtitlesLanguage: String? = null,
    ): Boolean {
        val client = session.remoteMediaClient ?: return false
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, title)
            subtitle?.takeIf { it.isNotBlank() }?.let { putString(MediaMetadata.KEY_SUBTITLE, it) }
            poster?.takeIf { it.startsWith("http") }?.let { addImage(WebImage(Uri.parse(it))) }
        }
        val text = subtitlesUrl?.let {
            MediaTrack.Builder(SUBTITLES_TRACK, MediaTrack.TYPE_TEXT)
                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(it)
                .setContentType("text/vtt")
                .setLanguage(subtitlesLanguage)
                .build()
        }
        val info = MediaInfo.Builder(url)
            .setStreamType(if (live) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(mimeOf(url))
            .setMetadata(meta)
            .apply { if (text != null) setMediaTracks(listOf(text)) }
            .build()
        val request = MediaLoadRequestData.Builder()
            .setMediaInfo(info)
            .setAutoplay(true)
            .setCurrentTime(if (live) 0 else positionMs)
            .apply { if (text != null) setActiveTrackIds(longArrayOf(SUBTITLES_TRACK)) }
            .build()
        client.load(request)
        return true
    }

    private const val SUBTITLES_TRACK = 1L
}
