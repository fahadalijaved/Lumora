package com.fahadali.lumora.player

import com.fahadali.lumora.data.SkipSegments.Segment
import com.fahadali.lumora.data.SkipSegments.Type

/**
 * What a film's own chapters say about its opening, recap and credits ("Opening", "OP 2", "End Credits"): they are of this very
 * cut, so they win over what the databases know of the title, and they are there where those know nothing.
 */
object ChapterSkips {
    private val INTRO = Regex("(?i)(op|opening|intro|introduction|opening (theme|song|credits|titles?)|title sequence|main titles?)[\\s_.-]*\\d{0,2}[a-z]?")
    private val RECAP = Regex("(?i)recap|previously( on.*)?")
    private val CREDITS = Regex("(?i)((end|ending|closing) )?credits( roll)?|end titles?|(end )?credit roll")
    /** An episode's: in a film "Ending" is as likely its last scene. */
    private val ENDING = Regex("(?i)(ed|ending|outro|closing|ending (theme|song))[\\s_.-]*\\d{0,2}[a-z]?")
    private val PREVIEW = Regex("(?i)(next )?(episode )?preview|next (episode|time).*|trailer")

    private const val INTRO_MIN_MS = 10_000L
    private const val INTRO_MAX_MS = 4 * 60_000L
    private const val RECAP_MAX_MS = 6 * 60_000L
    /** Less than this after the credits is the file's tail, not a scene. */
    private const val SCENE_MIN_MS = 10_000L
    private const val CREDITS_FROM = 0.7

    /** [movie]: only its credits; a film's opening often has the story under it. */
    fun of(chapters: List<Chapter>, durationMs: Long, movie: Boolean): List<Segment> {
        if (durationMs <= 0 || chapters.isEmpty()) return emptyList()
        fun end(i: Int) = (chapters.getOrNull(i + 1)?.startMs ?: durationMs).coerceAtMost(durationMs)
        val out = ArrayList<Segment>()
        if (!movie) {
            chapters.forEachIndexed { i, c ->
                val name = c.name ?: return@forEachIndexed
                val length = end(i) - c.startMs
                if (c.startMs > durationMs / 2) return@forEachIndexed
                if (INTRO.matches(name) && length in INTRO_MIN_MS..INTRO_MAX_MS && out.none { it.type == Type.INTRO }) out += Segment(Type.INTRO, c.startMs, end(i))
                if (RECAP.matches(name) && length in INTRO_MIN_MS..RECAP_MAX_MS && out.none { it.type == Type.RECAP }) out += Segment(Type.RECAP, c.startMs, end(i))
            }
        }
        val at = chapters.indexOfLast { c ->
            c.startMs >= durationMs * CREDITS_FROM && c.startMs < durationMs && c.name != null && (CREDITS.matches(c.name) || (!movie && ENDING.matches(c.name)))
        }
        if (at >= 0) {
            out += Segment(Type.CREDITS, chapters[at].startMs, end(at))
            // What comes after them and isn't the next one's preview is a scene: nobody is sent on before it.
            val scene = (at + 1..chapters.lastIndex).filter { i -> chapters[i].name?.let(PREVIEW::matches) != true && end(i) - chapters[i].startMs >= SCENE_MIN_MS }
            if (scene.isNotEmpty()) out += Segment(Type.POST_CREDITS, chapters[scene.first()].startMs, end(scene.last()))
        }
        return out
    }

    /** [own] (the file's) over [known] (a database's), kind by kind; the file's credits also settle whether a scene follows. */
    fun over(known: List<Segment>, own: List<Segment>): List<Segment> {
        if (own.isEmpty()) return known
        val said = own.mapTo(HashSet()) { it.type }
        if (Type.CREDITS in said) said += Type.POST_CREDITS
        return (known.filter { it.type !in said } + own).sortedBy { it.startMs }
    }
}
