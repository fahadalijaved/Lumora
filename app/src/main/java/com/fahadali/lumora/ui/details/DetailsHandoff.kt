package com.fahadali.lumora.ui.details

/**
 * What the title page carries over (a fold, process death, a deep link), as pure rules
 * (unit-tested, no Android). The desk's hand-over that used to live here is gone with the desk
 * (W2-SWEEP): a fold is handled in place and the page is always a full page.
 */
internal object DetailsHandoff {

    /** The section on screen when the page still has it (a fold, a restore), else the first one. */
    fun <T> ownSection(sections: List<T>, current: T?): T? =
        current?.takeIf { it in sections } ?: sections.firstOrNull()

    /** A season number worth carrying: a real one (specials are 0), or null. */
    fun seasonOrNull(season: Int?): Int? = season?.takeIf { it >= 0 }
}
