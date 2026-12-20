package com.fahadali.lumora.data.stremio

import android.media.MediaCodecList

/**
 * What can be read out of an addon's free-form stream name / title: resolution, release type,
 * HDR flavour, size, seeders. Used to label sources and to rank them (best first) the same way in
 * the source list and when a source is picked automatically.
 */
data class StreamInfo(
    val quality: String?,
    /** 4 = 4K, 3 = 1080p, 2 = 720p, 1 = SD, 0 = unknown. */
    val resolution: Int,
    /** REMUX > BluRay > WEB-DL > WEBRip > HDTV > unknown > CAM. */
    val release: Int,
    val tags: List<String>,
    val title: String,
    val size: String?,
    val sizeBytes: Long,
    val seeds: Int?,
    val origin: String?,
    /** Dolby Vision without an HDR10 fallback, on a device that can't decode Dolby Vision. */
    val dvUnsupported: Boolean,
    /**
     * Already in the debrid service's cache (plays at once), as the addon marks it: Torrentio
     * "[RD+]" vs "[RD download]", Comet / MediaFusion ⚡ vs ⬇️ / ⏳. Null: not said.
     */
    val cached: Boolean? = null,
    /** Video codec as the release names it: "HEVC", "AV1", "H.264" (null: not said). */
    val codec: String? = null,
    /** Audio codec: "TrueHD", "DTS", "DD+", "DD", "AAC", "Opus", "FLAC" (Atmos is a tag). */
    val audio: String? = null,
    /** "5.1" / "7.1" when the release says. */
    val channels: String? = null,
    /** Spoken languages it says it has (ISO 639-1, from flags), "multi" for multi-audio. */
    val languages: List<String> = emptyList(),
    /** Dolby Vision / HDR (any kind) / 3D: the user can hide these (Source filters). */
    val dv: Boolean = false,
    val hdr: Boolean = false,
    val threeD: Boolean = false,
) {
    /** A torrent with fewer than [HEALTHY_SEEDS] seeders (unknown counts as fine): slow to start, may stall. */
    val lowSeeds: Boolean get() = seeds != null && seeds < HEALTHY_SEEDS

    // Keep the episode and release group. The badges already identify quality and format.
    val displayTitle: String
        get() = if (quality == null && tags.isEmpty()) title else
            RELEASE_TOKEN.replace(title, " ").replace(SEPARATORS, " ").trim().ifEmpty { title }

    companion object {
        private val RELEASE_TOKEN = Regex("""(?i)(?<![a-z0-9])(?:2160p|1080p|720p|480p|4k|blu[ .-]?ray|web[ .-]?dl|webrip|remux|hdr10[+]?|hdr|atmos)(?![a-z0-9])""")
        private val SEPARATORS = Regex("""[ ._]+""")
        private val SIZE = Regex("""(\d+(?:[.,]\d+)?)\s*(TB|GB|MB|GiB|MiB)""", RegexOption.IGNORE_CASE)
        private val SEEDS = Regex("""👤\s*(\d+)""")
        private val FOURK = Regex("""\b(4k|uhd)\b""")
        private val DV = Regex("""\b(dv|dovi|dolby[ .]?vision)\b""")
        private val HDR = Regex("""\bhdr(10\+?|10plus)?\b""")
        private val HDR10P = Regex("""\bhdr10(\+|plus)""")
        // Compiled ONCE. These were built inside of() on every call: the sources sheet runs of()
        // for every stream on every keystroke, so 400 sources meant ~2000 regex compilations per
        // letter typed, on the main thread.
        private val SD = Regex("""\bsd\b""")
        private val BLURAY = Regex("""blu-?ray|bdrip|brrip|\bbd\b""")
        private val WEBDL = Regex("""web-?dl|\bweb\b""")
        private val TV_RIP = Regex("""hdtv|hdrip|dvdrip""")
        private val CAM = Regex("""\b(cam|camrip|hdcam|telesync|\bts\b|hdts|tc)\b""")
        private val DEBRID_CACHED = Regex("""\[[A-Za-z]{2,4}\+]""")
        private val DEBRID_UNCACHED = Regex("""\[[A-Za-z]{2,4} download]""", RegexOption.IGNORE_CASE)
        private val HEVC = Regex("""\b(hevc|x\.?265|h\.?265)\b""")
        private val AV1 = Regex("""\bav1\b""")
        private val AVC = Regex("""\b(x\.?264|h\.?264|avc)\b""")
        private val TRUEHD = Regex("""\btrue-?hd\b""")
        private val DTS = Regex("""\bdts(-?hd|-?x|-?ma)?\b""")
        private val DDP = Regex("""\b(ddp|dd\+|e-?ac-?3|eac3)""")
        private val DD = Regex("""\b(dd|ac-?3|dolby[ .]digital)(\b|[257][ .]?[01])""")
        private val AAC = Regex("""\baac""")
        private val OPUS = Regex("""\bopus\b""")
        private val FLAC = Regex("""\bflac\b""")
        /** "5.1" / "7.1", also glued on ("DDP5.1", "AAC7.1"). */
        private val CHANNELS = Regex("""(?<!\d)([57])[ .]1(?!\d)""")
        private val MULTI = Regex("""\b(multi|dual[ .-]?audio)\b""")
        private val THREE_D = Regex("""\b(3d|h-?sbs|h-?ou|half-?sbs)\b""")
        /** A flag's country → the language it stands for on stream lists. */
        private val FLAG_LANGUAGE = mapOf(
            "GB" to "en", "US" to "en", "AU" to "en", "CA" to "en", "ES" to "es", "MX" to "es", "AR" to "es",
            "FR" to "fr", "DE" to "de", "IT" to "it", "PT" to "pt", "BR" to "pt", "RU" to "ru", "UA" to "uk",
            "JP" to "ja", "KR" to "ko", "CN" to "zh", "TW" to "zh", "IN" to "hi", "SA" to "ar", "AE" to "ar",
            "EG" to "ar", "TR" to "tr", "PL" to "pl", "NL" to "nl", "SE" to "sv", "NO" to "no", "DK" to "da",
            "FI" to "fi", "GR" to "el", "IL" to "he", "IR" to "fa", "PK" to "ur", "TH" to "th", "VN" to "vi",
            "ID" to "id", "MY" to "ms", "CZ" to "cs", "HU" to "hu", "RO" to "ro", "BG" to "bg", "HR" to "hr",
            "RS" to "sr",
        )

        /** Flag emoji (two regional indicator letters) in [text], as languages, in order, once each. */
        internal fun flagLanguages(text: String): List<String> {
            val out = LinkedHashSet<String>()
            var i = 0
            while (i < text.length) {
                val a = text.codePointAt(i)
                val next = i + Character.charCount(a)
                if (a in 0x1F1E6..0x1F1FF && next < text.length) {
                    val b = text.codePointAt(next)
                    if (b in 0x1F1E6..0x1F1FF) {
                        val country = "${'A' + (a - 0x1F1E6)}${'A' + (b - 0x1F1E6)}"
                        FLAG_LANGUAGE[country]?.let(out::add)
                        i = next + Character.charCount(b)
                        continue
                    }
                }
                i = next
            }
            return out.toList()
        }
        const val HEALTHY_SEEDS = 10

        /** What the addon's name line says about its debrid cache (see [cached]). */
        fun cachedOf(name: String?): Boolean? {
            val n = name ?: return null
            return when {
                DEBRID_UNCACHED.containsMatchIn(n) || "⬇" in n || "⏳" in n -> false
                DEBRID_CACHED.containsMatchIn(n) || "⚡" in n -> true
                else -> null
            }
        }

        /** Whether this device has a Dolby Vision decoder (most Samsungs don't; they use HDR10+). */
        val deviceDecodesDolbyVision: Boolean by lazy {
            runCatching {
                MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { c ->
                    !c.isEncoder && c.supportedTypes.any { it.equals("video/dolby-vision", true) }
                }
            }.getOrDefault(false)
        }

        fun of(s: StreamItem): StreamInfo {
            val all = listOfNotNull(s.name, s.title, s.filename).joinToString("\n")
            val low = all.lowercase()
            val (quality, resolution) = when {
                "2160" in low || FOURK.containsMatchIn(low) -> "4K" to 4
                "1440" in low -> "1440p" to 3
                "1080" in low -> "1080p" to 3
                "720" in low -> "720p" to 2
                "480" in low || "576" in low || SD.containsMatchIn(low) -> "SD" to 1
                else -> null to 0
            }
            val release = when {
                "remux" in low -> 6
                BLURAY.containsMatchIn(low) -> 5
                WEBDL.containsMatchIn(low) && "webrip" !in low -> 4
                "webrip" in low || "web-rip" in low -> 3
                TV_RIP.containsMatchIn(low) -> 2
                CAM.containsMatchIn(low) -> 0
                else -> 1
            }
            val dv = DV.containsMatchIn(low)
            val hdr10plus = HDR10P.containsMatchIn(low)
            val hdr = HDR.containsMatchIn(low)
            val tags = buildList {
                if (dv) add("DV")
                if (hdr10plus) add("HDR10+") else if (hdr) add("HDR")
                when {
                    "remux" in low -> add("REMUX")
                    release == 5 -> add("BluRay")
                    release == 4 -> add("WEB-DL")
                    release == 3 -> add("WEBRip")
                    release == 0 -> add("CAM")
                }
                if ("atmos" in low) add("Atmos")
            }
            val sizeMatch = SIZE.find(all)
            val sizeBytes = sizeMatch?.let { m ->
                val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0
                val mult = when (m.groupValues[2].uppercase()) {
                    "TB" -> 1e12; "GB", "GIB" -> 1e9; else -> 1e6
                }
                (n * mult).toLong()
            } ?: 0L
            // Title: the first line that isn't stats, with any inline stats cut off.
            val title = (s.title ?: s.filename ?: s.name ?: s.url ?: "").lines()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("👤") && !it.startsWith("💾") && !it.startsWith("⚙") }
                ?.let { line -> listOf("👤", "💾", "⚙").map { line.indexOf(it) }.filter { it > 0 }.minOrNull()?.let { line.substring(0, it).trim() } ?: line }
                ?.ifEmpty { null } ?: s.addonName
            val origin = all.substringAfter("⚙", "").trimStart('️', ' ', ':').lineSequence().firstOrNull()
                ?.substringBefore("👤")?.substringBefore("💾")?.trim()?.ifEmpty { null }
            val codec = when {
                AV1.containsMatchIn(low) -> "AV1"
                HEVC.containsMatchIn(low) -> "HEVC"
                AVC.containsMatchIn(low) -> "H.264"
                else -> null
            }
            val audio = when {
                TRUEHD.containsMatchIn(low) -> "TrueHD"
                DTS.containsMatchIn(low) -> "DTS"
                DDP.containsMatchIn(low) -> "DD+"
                DD.containsMatchIn(low) -> "DD"
                FLAC.containsMatchIn(low) -> "FLAC"
                OPUS.containsMatchIn(low) -> "Opus"
                AAC.containsMatchIn(low) -> "AAC"
                else -> null
            }
            val languages = flagLanguages(all).let { if (MULTI.containsMatchIn(low)) it + "multi" else it }
            return StreamInfo(
                quality = quality, resolution = resolution, release = release, tags = tags, title = title,
                size = sizeMatch?.value?.replace(',', '.'), sizeBytes = sizeBytes,
                seeds = SEEDS.find(all)?.groupValues?.get(1)?.toIntOrNull(), origin = origin,
                dvUnsupported = dv && !hdr && !hdr10plus && !deviceDecodesDolbyVision,
                cached = cachedOf(s.name),
                codec = codec, audio = audio,
                channels = CHANNELS.find(low)?.groupValues?.get(1)?.let { "$it.1" },
                languages = languages,
                dv = dv, hdr = hdr || hdr10plus, threeD = THREE_D.containsMatchIn(low),
            )
        }

        /**
         * Best first: what this phone can open and render (Dolby-Vision-only files sink on devices
         * without a DV decoder); then what starts at once: a debrid link NOT yet in its cache sinks
         * (it has to be fetched first), and so does a torrent with few seeders (direct links never
         * do); then resolution, release type (REMUX > BluRay > WEB-DL …), direct over torrent; then
         * for torrents the better seeded, and size. The old order ignored the cache and put a 2-seed
         * 4K torrent above everything.
         */
        /**
         * What is quickest to fetch first (Source filters › Prefer smaller files on mobile data): the
         * same "will it play" checks as [BEST_FIRST], then the smallest file (unknown size last).
         */
        val SMALL_FIRST: Comparator<Pair<StreamItem, StreamInfo>> =
            compareByDescending<Pair<StreamItem, StreamInfo>> { it.first.playable || !it.first.externalUrl.isNullOrBlank() }
                .thenBy { it.second.dvUnsupported }
                .thenBy { it.second.cached == false }
                .thenBy { it.first.torrent && it.second.lowSeeds }
                .thenBy { if (it.second.sizeBytes > 0) it.second.sizeBytes else Long.MAX_VALUE }

        val BEST_FIRST: Comparator<Pair<StreamItem, StreamInfo>> =
            compareByDescending<Pair<StreamItem, StreamInfo>> { it.first.playable || !it.first.externalUrl.isNullOrBlank() }
                .thenBy { it.second.dvUnsupported }
                .thenBy { it.second.cached == false }
                .thenBy { it.first.torrent && it.second.lowSeeds }
                .thenByDescending { it.second.resolution }
                .thenByDescending { it.second.release }
                .thenByDescending { it.first.direct }
                // A key, not a pairwise rule (that broke the sort's contract): torrents by seeders,
                // anything else level here.
                .thenByDescending { if (it.first.torrent) it.second.seeds ?: 0 else Int.MAX_VALUE }
                .thenByDescending { it.second.sizeBytes }
    }
}
