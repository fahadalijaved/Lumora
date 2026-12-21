package com.fahadali.lumora.ui.playlists

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.fahadali.lumora.ui.m3e.LumoraSchemes
import com.fahadali.lumora.ui.m3e.wcagContrast
import com.fahadali.lumora.ui.m3e.settings.settingsCardOf
import com.materialkolor.hct.Hct
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * "Ends in 3 days" on the Playlists page ([warningTone]): a warning, never the page's accent
 * (round 1 critics, 2026-11-05: on Lumora light it was the same amber as the subheaders and the
 * in-use badge), apart from the error colour's "Expired", and readable on the row's card.
 */
class PlaylistWarningToneTest {

    private fun hct(c: Color) = Hct.fromInt(c.copy(alpha = 1f).toArgb())

    private fun hueGap(a: Double, b: Double): Double {
        val d = abs(a - b) % 360.0
        return if (d > 180.0) 360.0 - d else d
    }

    private fun describe(c: Color) = hct(c).let { "#%06X (hue %.0f, chroma %.0f, tone %.0f)".format(c.toArgb() and 0xFFFFFF, it.hue, it.chroma, it.tone) }

    @Test fun warningIsNotTheAccentOnLumoraLight() {
        val cs = LumoraSchemes.scheme(LumoraSchemes.lightKey())
        val w = warningTone(cs.primary, settingsCardOf(cs))
        val p = hct(cs.primary)
        val h = hct(w)
        val what = "warning ${describe(w)}, primary ${describe(cs.primary)}, error ${describe(cs.error)}"
        // A different hue AND clearly deeper and more saturated than the pale accent.
        assertTrue(what, hueGap(h.hue, p.hue) >= 20.0)
        assertTrue(what, h.chroma >= p.chroma + 15.0)
        assertTrue(what, h.tone <= p.tone - 8.0)
        // Not the error's pale coral either ("Expired").
        val e = hct(cs.error)
        assertTrue(what, hueGap(h.hue, e.hue) >= 10.0 || abs(h.tone - e.tone) >= 8.0)
        assertTrue(what, wcagContrast(w.toArgb(), settingsCardOf(cs).toArgb()) >= 4.5)
    }

    @Test fun warningReadsOnEveryTitleScheme() {
        for (hue in 0 until 360 step 15) for (chroma in listOf(4.0, 30.0, 80.0)) {
            val cs = LumoraSchemes.scheme(Color(Hct.from(hue.toDouble(), chroma, 60.0).toInt()))
            val w = warningTone(cs.primary, settingsCardOf(cs))
            val what = "seed hue $hue chroma $chroma: warning ${describe(w)}, primary ${describe(cs.primary)}"
            assertTrue(what, wcagContrast(w.toArgb(), settingsCardOf(cs).toArgb()) >= 4.5)
            if (hct(cs.primary).chroma >= 16.0) assertTrue(what, hueGap(hct(w).hue, hct(cs.primary).hue) >= 15.0)
        }
    }
}
