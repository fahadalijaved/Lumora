package com.fahadali.lumora.data.moods

import com.fahadali.lumora.R
import com.fahadali.lumora.ui.lumen.ArtPalette

/**
 * The six moods of Lumora's dial (docs/DESIGN_IDENTITY.md "As built" G.1 - G.4): how you find
 * something by how you feel, not by catalog. Each has a stable [key] (prefs, cache files, the
 * daily shuffle's seed) and a [seed] colour: the mood's palette ([palette]) is made from it alone,
 * the seed being both the dominant and the vivid hue, with every contrast rule of B.4 (a mood
 * chip's white label passes 4.5:1 on both ends of its gradient).
 */
enum class Mood(val key: String, val seed: Int) {
    TENSE("tense", 0xFF8E2430.toInt()),
    COSY("cosy", 0xFFC27C3A.toInt()),
    // Not violet (round 3 critics: the spiral read as One UI purple next to the title palettes): a
    // deep jade, a hue no other mood holds (Epic is the blue-teal one).
    MIND_BENDING("mind", 0xFF3E8A55.toInt()),
    LAUGH("laugh", 0xFFD9A520.toInt()),
    EPIC("epic", 0xFF2E7D8C.toInt()),
    SHORT("short", 0xFFE0707A.toInt());

    /** The mood's name: "Tense", "Cosy", "Mind-bending", "Laugh", "Epic", "Short & sweet". */
    val label: Int
        get() = when (this) {
            TENSE -> R.string.lumora_mood_tense
            COSY -> R.string.lumora_mood_cosy
            MIND_BENDING -> R.string.lumora_mood_mind
            LAUGH -> R.string.lumora_mood_laugh
            EPIC -> R.string.lumora_mood_epic
            SHORT -> R.string.lumora_mood_short
        }

    /** The mood's 24dp line glyph (white, 1.5 stroke): pulse, mug, spiral, smile, peak, hourglass. */
    val glyph: Int
        get() = when (this) {
            TENSE -> R.drawable.ic_lumora_mood_tense
            COSY -> R.drawable.ic_lumora_mood_cosy
            MIND_BENDING -> R.drawable.ic_lumora_mood_mind
            LAUGH -> R.drawable.ic_lumora_mood_laugh
            EPIC -> R.drawable.ic_lumora_mood_epic
            SHORT -> R.drawable.ic_lumora_mood_short
        }

    /**
     * The mood's palette (G.4), `ArtPalette.fromSeed("mood:<key>", seed)`: what LumenHost shows
     * while the mood's row loads, and the dial chip's gradient (art.deep to art.accent) and ring
     * (art.glow). Made once per process (microseconds, but every chip bind asks).
     */
    fun palette(): ArtPalette = palettes[ordinal] ?: ArtPalette.fromSeed("mood:$key", seed).also { palettes[ordinal] = it }

    companion object {
        /** Made lazily, one per mood; a race only makes the same palette twice. */
        private val palettes = arrayOfNulls<ArtPalette>(6)

        /** The mood whose [key] this is; null for anything else (an old pref, a blank). */
        fun of(key: String?): Mood? = key?.let { k -> entries.firstOrNull { it.key == k } }
    }
}
