package com.fahadali.lumora.tv.player

/**
 * The audio & subtitles dock's rules ([TvTracksPanel]), free of views: the film's own subtitle tracks and the addons' files
 * as one list of languages, each with its versions, and which version OK on a language takes.
 */
internal object TvDockRules {
    const val OFF = "off"
    const val FILM = "t:"
    const val FILE = "a:"

    /** One way to have a language: a track in the film, or a [file] from an addon. */
    class Version(val id: String, val label: String, val detail: String?, val file: Boolean, val item: TvTracksPanel.Item)

    /** What a track is called here: a file added to the film is that file, wherever its track stands. */
    fun idOf(track: TvTracksPanel.Item): String = track.file?.let { FILE + it } ?: (FILM + track.key)

    class Language(val key: String, val name: String, val versions: List<Version>)

    /**
     * [film]'s tracks and the [addons]' files by language, the film's first within each. The user's own language ([want],
     * by name) leads, then those the film has, then the rest as the addons list them. [inFilm]: "In the film".
     */
    fun languages(film: List<TvTracksPanel.Item>, addons: List<TvTracksPanel.Group>?, want: String?, inFilm: String): List<Language> {
        val names = LinkedHashMap<String, String>()
        val all = LinkedHashMap<String, ArrayList<Version>>()
        fun of(name: String): ArrayList<Version> {
            val key = name.trim().lowercase()
            names.putIfAbsent(key, name.trim())
            return all.getOrPut(key) { ArrayList() }
        }
        // Tracks that would read the same are told apart by a number.
        val same = film.filter { it.file == null }.groupBy { it.label.toString().lowercase() to it.detail?.toString() }
        val listed = addons.orEmpty().flatMapTo(HashSet()) { g -> g.items.map { it.key } }
        film.forEach { t ->
            when {
                t.file == null -> {
                    val twins = same.getValue(t.label.toString().lowercase() to t.detail?.toString())
                    of(t.label.toString()) += Version(idOf(t), if (twins.size > 1) "$inFilm  ${twins.indexOf(t) + 1}" else inFilm, t.detail?.toString(), false, t)
                }
                // Its addon lists it already: that row stands for it.
                t.file in listed -> Unit
                else -> of(t.label.toString()) += Version(idOf(t), t.detail?.toString() ?: inFilm, null, true, t)
            }
        }
        addons.orEmpty().forEach { g ->
            // Several files of one addon are told apart by a number; one alone needs none.
            val many = g.items.groupingBy { it.detail?.toString().orEmpty() }.eachCount()
            val seen = HashMap<String, Int>()
            g.items.forEach { f ->
                val from = f.detail?.toString().orEmpty()
                val n = (seen[from] ?: 0) + 1
                seen[from] = n
                val label = from.ifEmpty { g.label.toString() } + if ((many[from] ?: 0) > 1) "  $n" else ""
                of(g.label.toString()) += Version(FILE + f.key, label, null, true, f)
            }
        }
        val mine = want?.trim()?.lowercase()
        return all.map { (k, v) -> Language("g:$k", names.getValue(k), v) }.sortedBy { if (it.name.lowercase() == mine) 0 else 1 }
    }

    /**
     * What OK on a language turns on: its first version that isn't only the forced lines ([forced]: how a track says so), the
     * film's own text before its pictures.
     */
    fun best(l: Language, forced: String): Version {
        val whole = l.versions.filter { it.detail?.contains(forced, ignoreCase = true) != true }
        return whole.firstOrNull { !it.file && !it.item.picture } ?: whole.firstOrNull() ?: l.versions.first()
    }

    /** Subtitles that are drawn, not written: a Blu-ray's, a DVD's, a broadcast's. Extracted ones say what they were in [codecs]. */
    fun isPicture(mime: String?, codecs: String?): Boolean = listOfNotNull(mime, codecs).any { m -> PICTURES.any { it in m } }

    private val PICTURES = listOf("application/pgs", "application/vobsub", "application/dvbsubs")
}
