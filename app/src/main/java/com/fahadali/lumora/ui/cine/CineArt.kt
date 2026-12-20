package com.fahadali.lumora.ui.cine

/**
 * Artwork sizes (docs/DESIGN_CINEMATIC.md 4.5): every poster, wide card, still and logo plate has
 * 8dp corners, hairlines instead of shadows. The frames themselves are Compose now
 * (`Modifier.lumoraGlow` + `clip`, docs/M3E_MIGRATION.md "Lumora light"); the View code that is
 * left (ChannelLogo, TileBadges) reads these numbers.
 */
object CineArt {

    /** Artwork corners: 8dp (`@dimen/cine_radius_art`). */
    const val RADIUS_DP = 8f

    /** The Library continue card and the quick-look backdrop: 16dp (`@dimen/cine_radius_card`). */
    const val CARD_RADIUS_DP = 16f

    /** The hairline: 1dp. */
    const val HAIRLINE_DP = 1f
}
