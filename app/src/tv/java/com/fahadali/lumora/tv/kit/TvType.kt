@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.tv.kit

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.fahadali.lumora.ui.cine.HeaderFace
import com.fahadali.lumora.ui.m3e.LumoraHeaders
import com.fahadali.lumora.ui.m3e.LumoraTypography
import com.fahadali.lumora.ui.m3e.wordmark

/**
 * The TV's 10-foot type scale (TV wave 1, W1-LOOK): the phone's [LumoraTypography] (M3's roles and
 * weights, display / headline on [LumoraHeaders.FACE], Google Sans Rounded, through the ONE switch;
 * body, title and label on Roboto Flex) at sizes read from three metres on a 960 x 540dp screen.
 *
 * | role | phone (sp) | TV (sp) |
 * |---|---|---|
 * | display L / M / S | 57 / 45 / 36 | 64 / 54 / 44 |
 * | headline L / M / S | 32 / 28 / 24 | 40 / 34 / 30 |
 * | title L / M / S | 22 / 16 / 14 | 28 / 20 / 18 (x1.25 to x1.3) |
 * | body L / M / S | 16 / 14 / 12 | 20 / 18 / 16 (never under 16) |
 * | label L / M / S | 14 / 12 / 11 | 18 / 16 / 14 (never under 14) |
 *
 * Header sizes also take the face's own size tuning (the share the phone's scale gives its headers
 * over M3's numbers: 1 for Google Sans Rounded), so a face that is set smaller on the phone is set
 * smaller here too. Families, weights and tracking are the phone scale's own: only sizes and line
 * heights change, and [LumoraTypography] itself is never touched.
 *
 * Every TV theme ([TvLumoraTheme], [TvLumoraTitleTheme], [TvLumoraLightTheme]) installs this scale
 * INSIDE the phone theme it wraps (the phone theme always installs the phone scale), so
 * `MaterialTheme.typography` is this one everywhere in src/tv. The named roles are [TvType].
 */
val TvTypography: Typography = tvTypography(LumoraHeaders.FACE)

/** [TvTypography] with [face] as the header face (tests and comparison sheets). */
fun tvTypography(face: HeaderFace): Typography {
    val base = LumoraTypography(face)
    val m3 = Typography()
    // The face's header tuning, read from the phone scale itself (its headlines over M3's).
    val head = (base.headlineSmall.fontSize.value / m3.headlineSmall.fontSize.value).takeIf { it > 0f && it.isFinite() } ?: 1f
    fun TextStyle.tv(size: Float, line: Float) = copy(fontSize = size.sp, lineHeight = line.sp)
    fun TextStyle.tvHead(size: Float, line: Float) = copy(fontSize = (size * head).sp, lineHeight = (line * head).sp)
    return Typography(
        displayLarge = base.displayLarge.tvHead(64f, 72f),
        displayMedium = base.displayMedium.tvHead(54f, 62f),
        displaySmall = base.displaySmall.tvHead(44f, 52f),
        headlineLarge = base.headlineLarge.tvHead(40f, 48f),
        headlineMedium = base.headlineMedium.tvHead(34f, 42f),
        headlineSmall = base.headlineSmall.tvHead(30f, 38f),
        titleLarge = base.titleLarge.tv(28f, 34f),
        titleMedium = base.titleMedium.tv(20f, 28f),
        titleSmall = base.titleSmall.tv(18f, 24f),
        bodyLarge = base.bodyLarge.tv(20f, 28f),
        bodyMedium = base.bodyMedium.tv(18f, 26f),
        bodySmall = base.bodySmall.tv(16f, 22f),
        labelLarge = base.labelLarge.tv(18f, 24f),
        labelMedium = base.labelMedium.tv(16f, 22f),
        labelSmall = base.labelSmall.tv(14f, 20f),
        displayLargeEmphasized = base.displayLargeEmphasized.tvHead(64f, 72f),
        displayMediumEmphasized = base.displayMediumEmphasized.tvHead(54f, 62f),
        displaySmallEmphasized = base.displaySmallEmphasized.tvHead(44f, 52f),
        headlineLargeEmphasized = base.headlineLargeEmphasized.tvHead(40f, 48f),
        headlineMediumEmphasized = base.headlineMediumEmphasized.tvHead(34f, 42f),
        headlineSmallEmphasized = base.headlineSmallEmphasized.tvHead(30f, 38f),
        titleLargeEmphasized = base.titleLargeEmphasized.tv(28f, 34f),
        titleMediumEmphasized = base.titleMediumEmphasized.tv(20f, 28f),
        titleSmallEmphasized = base.titleSmallEmphasized.tv(18f, 24f),
        bodyLargeEmphasized = base.bodyLargeEmphasized.tv(20f, 28f),
        bodyMediumEmphasized = base.bodyMediumEmphasized.tv(18f, 26f),
        bodySmallEmphasized = base.bodySmallEmphasized.tv(16f, 22f),
        labelLargeEmphasized = base.labelLargeEmphasized.tv(18f, 24f),
        labelMediumEmphasized = base.labelMediumEmphasized.tv(16f, 22f),
        labelSmallEmphasized = base.labelSmallEmphasized.tv(14f, 20f),
    )
}

/**
 * The TV's named text roles, on [TvTypography]. A contract other TV packages use: change the
 * numbers, not the names. Header roles are on [LumoraHeaders.FACE] (Google Sans Rounded).
 */
object TvType {
    /** A page's own title (Settings, Live TV, a grid's title): headlineSmall, header face, SemiBold. */
    val pageTitle: TextStyle = TvTypography.headlineSmall

    /**
     * A row's header (Home, Library, the title page's sections): 26sp on the header face, SemiBold,
     * one line (the phone's rowHeader is 22sp: x1.2, under the 30sp page title).
     */
    val rowHeader: TextStyle = TvTypography.headlineSmall.let { h ->
        val scale = h.fontSize.value / 30f
        h.copy(fontSize = (26f * scale).sp, lineHeight = (32f * scale).sp)
    }

    /** The hero's name when there is no logo: displaySmall, header face, Bold. */
    val heroTitle: TextStyle = TvTypography.displaySmallEmphasized

    /** A side sheet's or dialog's own title: titleLarge's size on the header face, SemiBold. */
    val sheetTitle: TextStyle = TvTypography.headlineSmall.let { h ->
        val scale = h.fontSize.value / 30f
        h.copy(fontSize = (28f * scale).sp, lineHeight = (34f * scale).sp)
    }

    /** The LUMORA wordmark (the text is written in caps): 22sp tracked caps on the header face, SemiBold. */
    val wordmark: TextStyle = LumoraTypography(LumoraHeaders.FACE).wordmark.copy(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
    )

    /** A clock or a time ("21:30", "ends at 23:05"): titleLarge with tabular figures (digits never jitter). */
    val clock: TextStyle = tabular(TvTypography.titleLarge)

    /** The big clock (the pause screen, the live bar): displaySmall on the header face, tabular. */
    val clockLarge: TextStyle = tabular(TvTypography.displaySmall)

    /** [style] with tabular figures: every digit the same width, so a ticking time never shifts. */
    fun tabular(style: TextStyle): TextStyle = style.copy(fontFeatureSettings = "tnum")
}
