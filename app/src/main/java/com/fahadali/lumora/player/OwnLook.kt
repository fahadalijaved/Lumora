package com.fahadali.lumora.player

import android.content.Context
import android.net.Uri
import android.system.Os
import android.util.Log
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.core.view.isVisible
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.AssTrack
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.extractor.AssMatroskaExtractor
import io.github.peerless2012.ass.media.kt.withAssSupport
import io.github.peerless2012.ass.media.type.AssRenderType
import io.github.peerless2012.ass.media.widget.AssSubtitleView
import java.io.File

/**
 * Styled subtitles (ASS / SSA, mostly anime) in their own look: their fonts, signs placed on the picture, karaoke, drawn by libass
 * (libass-android). Media3 keeps a line's colour and place at most.
 *
 * Every line goes BOTH ways: to libass, and through Media3 as the plain cues it always was. So the plain subtitles only have to be
 * shown or hidden ([wear]) to change between the film's look and the user's, at once, and whatever listens to the cues (What was
 * that) keeps hearing them. Should libass fail on a file, the plain ones are there.
 */
@OptIn(UnstableApi::class)
class OwnLook(private val context: Context, maxPixels: Int = 1920 * 1080, private val onChange: () -> Unit) : Player.Listener {
    private val handler = AssHandler(AssRenderType.OVERLAY_CANVAS, AssHandlerConfig(maxRenderPixels = maxPixels))
    private var view: AssSubtitleView? = null
    @Volatile private var failed = false

    /** The subtitles picked have a look of their own. */
    var there = false
        private set

    /** The user wants it (else their own size and colours). */
    var wanted = true

    val shows: Boolean get() = there && wanted

    fun renderers(plain: RenderersFactory): RenderersFactory = plain.withAssSupport(handler)

    /** Watches [player], and draws over the picture itself ([picture]: the frame the video fills), so a sign stays on its spot in every shape. */
    fun attach(player: ExoPlayer, picture: ViewGroup) {
        handler.init(player)
        player.addListener(this)
        view = AssSubtitleView(context, handler).also {
            it.isVisible = false
            picture.addView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    override fun onTracksChanged(tracks: Tracks) {
        val now = !failed && tracks.groups.any { g ->
            g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.isTrackSelected(it) && styled(g.getTrackFormat(it)) }
        }
        if (now == there) return
        there = now
        wear()
        onChange()
    }

    fun wear() {
        view?.isVisible = shows
    }

    fun release() {
        runCatching { handler.release() }
    }

    val parsers: SubtitleParser.Factory = object : SubtitleParser.Factory {
        private val plain = DefaultSubtitleParserFactory()
        override fun supportsFormat(format: Format) = plain.supportsFormat(format)
        override fun getCueReplacementBehavior(format: Format) = plain.getCueReplacementBehavior(format)
        override fun create(format: Format): SubtitleParser {
            val parser = plain.create(format)
            if (!styled(format) || format.id == null || failed) return parser
            val track = try {
                fonts(context)
                handler.createTrack(format)
            } catch (e: Throwable) {
                // No libass for this phone, or a header it can't take: the plain subtitles.
                Log.w(TAG, "libass", e)
                failed = true
                return parser
            }
            // A film's lines reach libass one by one (AssMatroskaExtractor); a file on its own arrives here whole.
            return if (format.containerMimeType == MimeTypes.VIDEO_MATROSKA) parser else Whole(parser, track)
        }
    }

    private class Whole(private val plain: SubtitleParser, private val track: AssTrack) : SubtitleParser by plain {
        private var read = false
        override fun parse(data: ByteArray, offset: Int, length: Int, options: SubtitleParser.OutputOptions, output: Consumer<CuesWithTiming>) {
            if (!read) {
                read = true
                runCatching { track.readBuffer(data, offset, length) }
            }
            plain.parse(data, offset, length, options, output)
        }
    }

    val extractors: ExtractorsFactory = object : ExtractorsFactory {
        private val plain = DefaultExtractorsFactory()
        override fun createExtractors() = own(plain.createExtractors())
        override fun createExtractors(uri: Uri, headers: Map<String, List<String>>) = own(plain.createExtractors(uri, headers))
        private fun own(all: Array<Extractor>): Array<Extractor> {
            for (i in all.indices) if (all[i] is MatroskaExtractor) all[i] = AssMatroskaExtractor(parsers, handler)
            return all
        }
    }

    companion object {
        private const val TAG = "OwnLook"

        internal fun styled(f: Format) = f.sampleMimeType == MimeTypes.TEXT_SSA || f.codecs == MimeTypes.TEXT_SSA

        private var fontsSet = false

        /**
         * libass looks for fonts through fontconfig, whose own list is a path on the machine it was built on: without this it finds
         * none, and a line in a font the film doesn't bring isn't drawn at all. It has to be there before the library is first used.
         */
        @Synchronized
        private fun fonts(context: Context) {
            if (fontsSet) return
            val dir = File(context.cacheDir, "fontconfig").apply { mkdirs() }
            val conf = File(dir, "fonts.conf")
            conf.writeText(fontList(dir.path))
            Os.setenv("FONTCONFIG_FILE", conf.path, true)
            fontsSet = true
        }

        /** Android's plain fonts, one family per script: reading all of /system/fonts takes seconds on a TV. */
        internal fun fontList(cache: String): String = buildString {
            append("<?xml version=\"1.0\"?>\n<!DOCTYPE fontconfig SYSTEM \"fonts.dtd\">\n<fontconfig>\n<dir>/system/fonts</dir>\n<cachedir>").append(cache).append("</cachedir>\n<selectfont>\n")
            for (f in listOf("Roboto-*", "RobotoStatic-*", "DroidSans*", "NotoSansCJK*", "NotoNaskhArabic*", "NotoSansArabic*", "NotoSansDevanagari*", "NotoSansBengali*", "NotoSansHebrew*", "NotoSansThai*", "NotoSansSymbols*")) {
                append("<acceptfont><glob>/system/fonts/").append(f).append("</glob></acceptfont>\n")
            }
            append("<rejectfont><glob>/system/fonts/*</glob></rejectfont>\n</selectfont>\n")
            for (family in listOf("sans-serif", "Arial", "Helvetica")) append("<alias><family>").append(family).append("</family><prefer><family>Roboto</family></prefer></alias>\n")
            append("</fontconfig>\n")
        }
    }
}
