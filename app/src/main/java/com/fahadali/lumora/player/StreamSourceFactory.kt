package com.fahadali.lumora.player

import android.content.Context
import java.io.File
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSourceException
import androidx.media3.common.PlaybackException
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.fahadali.lumora.data.PlaylistRepository
import com.fahadali.lumora.data.db.ChannelEntity
import okhttp3.OkHttpClient
import java.util.Base64

/**
 * Turns a channel row into a Media3 [MediaSource]: per-channel User-Agent / Referer /
 * extra headers, HLS or DASH hints, and Widevine / ClearKey DRM from #KODIPROP.
 */
@UnstableApi
class StreamSourceFactory(
    private val context: Context,
    private val http: OkHttpClient,
) {

    /** Everything a stream's host is asked with, for whoever else reads the same link. */
    fun headersOf(channel: ChannelEntity, playlistUserAgent: String?): Map<String, String> =
        ownHeaders(channel) + ("User-Agent" to (channel.userAgent ?: playlistUserAgent ?: PlaylistRepository.DEFAULT_USER_AGENT))

    /** Reads pieces of [url] ([headers] as for the film) for [Chapters]; from [nearOnly] on only what lies there: a torrent has the rest yet to fetch. */
    fun bytesOf(url: String, headers: Map<String, String>, nearOnly: Long = Long.MAX_VALUE): Chapters.Bytes {
        val factory = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(http).setDefaultRequestProperties(headers))
        return Chapters.Bytes { at, count ->
            if (at + count > nearOnly) return@Bytes ByteArray(0)
            val source = factory.createDataSource()
            val out = ByteArray(count)
            var n = 0
            try {
                source.open(DataSpec(if (url.startsWith("/")) Uri.fromFile(File(url)) else Uri.parse(url), at, count.toLong()))
                while (n < count) {
                    val r = source.read(out, n, count - n)
                    if (r < 0) break
                    n += r
                }
            } catch (e: DataSourceException) {
                // Past the file's end: what there was.
                if (e.reason != PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE) throw e
            } finally {
                runCatching { source.close() }
            }
            if (n == count) out else out.copyOf(n)
        }
    }

    private fun ownHeaders(channel: ChannelEntity): Map<String, String> = buildMap {
        channel.headers?.lineSequence()?.forEach { line ->
            val i = line.indexOf(':')
            if (i > 0) put(line.substring(0, i).trim(), line.substring(i + 1).trim())
        }
        channel.referrer?.let { put("Referer", it) }
    }

    fun create(
        channel: ChannelEntity,
        playlistUserAgent: String?,
        forceHls: Boolean = false,
        /** Side-loaded subtitle files; parsed during extraction (Media3's supported path). */
        subtitles: List<MediaItem.SubtitleConfiguration> = emptyList(),
        /** Styled subtitles are drawn by it; null: only as plain ones. */
        look: OwnLook? = null,
        /** A live channel that may be paused: what comes in meanwhile waits there. */
        hold: LiveHold? = null,
    ): MediaSource {
        val headers = ownHeaders(channel)
        val httpFactory = OkHttpDataSource.Factory(http)
            .setUserAgent(channel.userAgent ?: playlistUserAgent ?: PlaylistRepository.DEFAULT_USER_AGENT)
            .setDefaultRequestProperties(headers)
        val data = DefaultDataSource.Factory(context, hold?.factory(httpFactory) ?: httpFactory)
        val sourceFactory = if (look == null) DefaultMediaSourceFactory(data) else DefaultMediaSourceFactory(data, look.extractors).setSubtitleParserFactory(look.parsers)

        val item = MediaItem.Builder()
            .setUri(channel.url)
            .setMediaId(channel.id.toString())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(channel.name).build())
        mimeTypeFor(channel, forceHls)?.let(item::setMimeType)
        if (subtitles.isNotEmpty()) item.setSubtitleConfigurations(subtitles)

        val drmType = channel.drmType.orEmpty()
        val drmKey = channel.drmKey?.trim().orEmpty()
        when {
            drmKey.isEmpty() -> Unit
            "widevine" in drmType -> {
                item.setDrmConfiguration(
                    MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                        .setLicenseUri(drmKey.substringBefore('|'))
                        .build()
                )
            }
            "clearkey" in drmType && drmKey.startsWith("http", ignoreCase = true) -> {
                item.setDrmConfiguration(
                    MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID)
                        .setLicenseUri(drmKey.substringBefore('|'))
                        .build()
                )
            }
            "clearkey" in drmType -> {
                val json = clearKeyJson(drmKey)
                if (json != null) {
                    val manager = DefaultDrmSessionManager.Builder()
                        .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                        .build(LocalMediaDrmCallback(json.toByteArray()))
                    sourceFactory.setDrmSessionManagerProvider { manager }
                    item.setDrmConfiguration(MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID).build())
                }
            }
        }
        return sourceFactory.createMediaSource(item.build())
    }

    private fun mimeTypeFor(channel: ChannelEntity, forceHls: Boolean): String? = when {
        forceHls -> MimeTypes.APPLICATION_M3U8
        channel.manifestType == "mpd" || channel.manifestType == "dash" -> MimeTypes.APPLICATION_MPD
        channel.manifestType == "hls" -> MimeTypes.APPLICATION_M3U8
        else -> null // let Media3 infer from the URL; progressive sniffing covers bare .ts streams
    }

    companion object {
        private val HEX32 = Regex("[0-9a-fA-F]{32}")

        /**
         * Accepts "kid:key", "kid1:key1,kid2:key2", `{"kid":"key"}` (hex), or a ready
         * ClearKey JSON license (`{"keys":[...]}`), and returns a JSON license response.
         */
        internal fun clearKeyJson(raw: String): String? {
            if (raw.contains("\"keys\"")) return raw
            val hex = HEX32.findAll(raw).map { it.value }.toList()
            if (hex.isEmpty() || hex.size % 2 != 0) return null
            val keys = hex.chunked(2).joinToString(",") { (kid, key) ->
                """{"kty":"oct","kid":"${b64(kid)}","k":"${b64(key)}"}"""
            }
            return """{"keys":[$keys],"type":"temporary"}"""
        }

        private fun b64(hex: String): String {
            val bytes = ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}
