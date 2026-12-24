package com.fahadali.lumora.ui.m3e

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.m3e.settings.litSwitch
import com.materialkolor.PaletteStyle
import com.materialkolor.hct.Hct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * LumoraSchemes (W5-AOT): the finished, shared schemes every LumoraTheme wears. One instance per
 * key, and LumoraTheme's colour rules (legible main and tonal labels, dark containers, the
 * hue-free graphite) hold for every seed, since they now run once per scheme instead of per frame.
 */
class LumoraSchemesTest {

    private fun opaque(c: Color) = c.copy(alpha = 1f).toArgb()
    private fun contrast(a: Color, b: Color) = wcagContrast(opaque(a), opaque(b))
    private fun hct(c: Color) = Hct.fromInt(opaque(c))

    /** Seeds across the wheel: greys, muted and vivid colours, dark to light (the baseline and error bands too). */
    private val seeds: List<Color> = buildList {
        for (hue in 0 until 360 step 15) for (chroma in listOf(4.0, 12.0, 40.0, 90.0)) for (tone in listOf(30.0, 60.0, 85.0)) {
            add(Color(Hct.from(hue.toDouble(), chroma, tone).toInt()))
        }
        add(Color(0xFF1A237E)) // navy: the baseline band
        add(Color(0xFFD32F2F)) // red: the error band
        add(Color.Black)
        add(Color.White)
    }

    private fun schemes(): List<Pair<String, ColorScheme>> =
        seeds.map { "seed #%08X".format(it.toArgb()) to LumoraSchemes.scheme(it) } +
            ("neutral" to LumoraSchemes.scheme(LumoraSchemes.neutralKey())) +
            ("light" to LumoraSchemes.scheme(LumoraSchemes.lightKey()))

    @Test fun sameKeySameInstance() {
        val key = LumoraSchemes.keyFor(Color(0xFF3FA7D6))
        val a = LumoraSchemes.scheme(key)
        val builds = LumoraSchemes.builds
        val b = LumoraSchemes.scheme(key)
        assertSame(a, b)
        assertSame(a, LumoraSchemes.peek(key))
        assertEquals("a cached key is not built again", builds, LumoraSchemes.builds)
        // The seed as the theme takes it: two colours that lumoraSeed maps alike share one scheme.
        assertSame(a, LumoraSchemes.scheme(Color(0xFF3FA7D6)))
        assertSame(LumoraSchemes.scheme(LumoraSchemes.neutralKey()), LumoraSchemes.scheme(LumoraSchemes.keyFor(null, livingArt = true)))
        // Another key is another scheme.
        assertNotSame(a, LumoraSchemes.scheme(LumoraSchemes.keyFor(Color(0xFFE3A257))))
    }

    /**
     * Pure black (asked for on X, 2026-12-21): the dark page is #000, the containers keep their lift
     * off it (a card still reads as a card), the ink stays legible, and a light scheme is untouched.
     */
    @Test fun pureBlackIsABlackPageWithCardsStillOnIt() {
        for (seed in listOf(Color(0xFF3FA7D6), Color(0xFFE3A257), Color(0xFF8E24AA))) {
            val plain = LumoraSchemes.scheme(LumoraSchemes.Key(LumoraSchemes.keyFor(seed).seed, PaletteStyle.Content, dark = true, pure = false))
            val pure = LumoraSchemes.scheme(LumoraSchemes.Key(LumoraSchemes.keyFor(seed).seed, PaletteStyle.Content, dark = true, pure = true))
            assertNotSame(plain, pure)
            for (c in listOf(pure.background, pure.surface, pure.surfaceDim, pure.surfaceContainerLowest)) assertEquals(opaque(Color.Black), opaque(c))
            assertEquals(plain.surfaceContainer, pure.surfaceContainer)
            assertEquals(plain.surfaceBright, pure.surfaceBright)
            assertTrue("a card stands off the black page", contrast(pure.surfaceBright, pure.surface) > 1.3)
            assertTrue("ink reads on black", contrast(pure.onSurface, pure.surface) >= 7.0)
        }
        val light = LumoraSchemes.Key(LumoraSchemes.keyFor(Color(0xFF3FA7D6)).seed, PaletteStyle.Content, dark = false, pure = true)
        assertTrue("a light page is never made black", LumoraSchemes.scheme(light).surface.luminance() > 0.5f)
    }

    /** A light theme's primary is dark: its label is white, as M3 has it, never black at 3:1. */
    @Test fun mainActionsReadInLightModeToo() {
        for (seed in seeds) {
            val cs = LumoraSchemes.scheme(seed, dark = false)
            assertTrue("%08X on %08X".format(opaque(cs.onPrimary), opaque(cs.primary)), contrast(cs.onPrimary, cs.primary) >= 4.5)
        }
        val brown = LumoraSchemes.scheme(Color(0xFF8A5100), dark = false)
        assertTrue("white on a dark brown", brown.onPrimary.luminance() > 0.8f)
    }

    @Test fun cacheIsBounded() {
        LumoraSchemes.clear()
        // Greens (outside the baseline and error bands, so every seed is its own key) from dark to light.
        fun key(i: Int) = LumoraSchemes.keyFor(Color(Hct.from(150.0, 40.0, 10.0 + i * 2.5).toInt()))
        val first = key(0)
        LumoraSchemes.scheme(first)
        for (i in 1..LumoraSchemes.CAPACITY) LumoraSchemes.scheme(key(i))
        assertEquals(LumoraSchemes.CAPACITY + 1, (0..LumoraSchemes.CAPACITY).map { key(it) }.toSet().size)
        assertEquals("the oldest key went", null, LumoraSchemes.peek(first))
    }

    /**
     * [on] reads on [container] at the theme's minimum (7:1), or it is the end of the scale (white /
     * black, legibleOnContainer's last resort): a mid-tone container (a grey title's tertiary, ~tone
     * 45-55) can't give 7:1 to any ink, and the rule then gives the better end, still about AA.
     */
    private fun assertLegible(what: String, on: Color, container: Color) {
        val c = contrast(on, container)
        val end = opaque(on) == opaque(Color.White) || opaque(on) == opaque(Color.Black)
        assertTrue("$what ${c}:1", c >= 7.0 || (end && c >= 4.4))
    }

    @Test fun mainAndTonalLabelsAreLegible() {
        for ((name, cs) in schemes()) {
            assertTrue("$name onPrimary ${contrast(cs.onPrimary, cs.primary)}:1", contrast(cs.onPrimary, cs.primary) >= 7.0)
            assertLegible("$name onSecondaryContainer", cs.onSecondaryContainer, cs.secondaryContainer)
            assertLegible("$name onTertiaryContainer", cs.onTertiaryContainer, cs.tertiaryContainer)
            assertLegible("$name onPrimaryContainer", cs.onPrimaryContainer, cs.primaryContainer)
        }
    }

    @Test fun darkPrimaryContainerStaysDark() {
        for ((name, cs) in schemes()) {
            assertTrue("$name primaryContainer tone ${hct(cs.primaryContainer).tone}", hct(cs.primaryContainer).tone <= 36.0)
        }
    }

    /**
     * CIELAB chroma (C*ab, D65): 0 for an sRGB grey. HCT can't judge this: CAM16 gives pure greys a
     * chroma of ~0.6 (black) to ~2.7 (white).
     */
    private fun labChroma(c: Color): Double {
        val argb = opaque(c)
        fun lin(v: Int): Double { val s = v / 255.0; return if (s <= 0.04045) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        val r = lin(argb shr 16 and 0xFF); val g = lin(argb shr 8 and 0xFF); val b = lin(argb and 0xFF)
        val x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047
        val y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * b
        val z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883
        fun f(t: Double) = if (t > 216.0 / 24389.0) Math.cbrt(t) else (24389.0 / 27.0 * t + 16.0) / 116.0
        val a = 500.0 * (f(x) - f(y)); val bb = 200.0 * (f(y) - f(z))
        return Math.hypot(a, bb)
    }

    /** No title colour: every role is graphite (no hue), only the error roles keep their red. */
    @Test fun neutralIsHueFree() {
        val cs = LumoraSchemes.scheme(LumoraSchemes.neutralKey())
        val roles = ColorScheme::class.java.methods.filter {
            it.parameterCount == 0 && it.returnType == java.lang.Long.TYPE && it.name.startsWith("get")
        }
        assertTrue("found the colour roles (${roles.size})", roles.size >= 30)
        for (m in roles) {
            val role = m.name.removePrefix("get").substringBefore('-')
            val c = Color((m.invoke(cs) as Long).toULong())
            val chroma = labChroma(c)
            if (role.contains("error", ignoreCase = true)) {
                assertTrue("$role keeps its red (C* $chroma)", chroma >= 10.0)
            } else {
                assertTrue("$role is graphite (C* $chroma, #%08X)".format(opaque(c)), chroma < 1.0)
            }
        }
    }

    /** The keys the theme uses: a title's palette is Content on its seed, no palette / Living art off is the graphite. */
    @Test fun keys() {
        assertEquals(PaletteStyle.Neutral, LumoraSchemes.neutralKey().style)
        assertEquals(ArtPalette.NEUTRAL_SEED, LumoraSchemes.neutralKey().seed)
        assertEquals(LumoraSchemes.neutralKey(), LumoraSchemes.keyFor(null, livingArt = true))
        val navy = Color(0xFF1A237E)
        assertEquals(PaletteStyle.Content, LumoraSchemes.keyFor(navy).style)
        assertEquals("the seed is taken out of the baseline band", lumoraSeed(navy).toArgb(), LumoraSchemes.keyFor(navy).seed)
        assertEquals(LumoraSchemes.keyFor(Color(com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED)), LumoraSchemes.lightKey())
    }

    private fun roles(cs: ColorScheme): Map<String, Color> =
        ColorScheme::class.java.methods.filter {
            it.parameterCount == 0 && it.returnType == java.lang.Long.TYPE && it.name.startsWith("get")
        }.associate { it.name.removePrefix("get").substringBefore('-') to Color((it.invoke(cs) as Long).toULong()) }

    /** A theme's cross-fade: the ends are the shared instances, every role moves, nothing jumps half way. */
    @Test fun blendMovesEveryRole() {
        val a = LumoraSchemes.scheme(LumoraSchemes.neutralKey())
        val b = LumoraSchemes.scheme(Color(0xFFE3A257))
        assertSame("at rest: the finished scheme itself", b, LumoraSchemes.blend(a, b, 1f))
        assertSame(a, LumoraSchemes.blend(a, b, 0f))
        assertSame(b, LumoraSchemes.blend(b, b, 0.5f))
        val ra = roles(a)
        val rb = roles(b)
        assertTrue("found the colour roles (${ra.size})", ra.size >= 40)
        var last = ra
        for (step in 1..10) {
            val t = step / 10f
            val rm = roles(LumoraSchemes.blend(a, b, t))
            for ((role, c) in rm) {
                val from = ra.getValue(role)
                val to = rb.getValue(role)
                if (opaque(from) == opaque(to)) {
                    assertEquals("$role stays", opaque(to), opaque(c))
                    continue
                }
                // Each step (mixed in OKLab, as LumenHost mixes) comes closer to the end than the last one.
                fun dist(x: Color, y: Color): Float {
                    val p = x.convert(androidx.compose.ui.graphics.colorspace.ColorSpaces.Oklab)
                    val q = y.convert(androidx.compose.ui.graphics.colorspace.ColorSpaces.Oklab)
                    val dl = p.red - q.red; val da = p.green - q.green; val db = p.blue - q.blue
                    return Math.sqrt((dl * dl + da * da + db * db).toDouble()).toFloat()
                }
                assertTrue("$role at $t no further from the end", dist(c, to) <= dist(last.getValue(role), to) + 0.01f)
            }
            last = rm
        }
        // Half way is really half way somewhere: the primary has moved off both ends.
        val mid = LumoraSchemes.blend(a, b, 0.5f)
        assertTrue(opaque(mid.primary) != opaque(a.primary) && opaque(mid.primary) != opaque(b.primary))
    }

    /** The chrome's progress through LumenHost's fade: lands with the host, follows a new fade on, never back. */
    @Test fun hostFollowLandsWithTheHost() {
        val f = HostFollow(0.1f)
        assertEquals(0f, f.next(0.1f), 1e-4f)
        assertEquals(0.5f, f.next(0.55f), 1e-4f)
        assertEquals(1f, f.next(1f), 1e-4f)
        // The host started a new fade half way: on from there, never backwards.
        val g = HostFollow(0f)
        assertEquals(0.5f, g.next(0.5f), 1e-4f)
        assertEquals(0.5f, g.next(0.1f), 1e-4f)
        assertEquals(0.75f, g.next(0.55f), 1e-4f)
        assertEquals(1f, g.next(1f), 1e-4f)
        // The host had already finished: at once.
        assertEquals(1f, HostFollow(1f).next(1f), 1e-4f)
    }

    /** The graphite's legibility is the same as the coloured schemes' (onPrimary was ~3.5:1 before the fix). */
    @Test fun neutralLooksAsBefore() {
        val cs = LumoraSchemes.scheme(LumoraSchemes.neutralKey())
        assertTrue("graphite primary is light in the dark theme (tone ${hct(cs.primary).tone})", hct(cs.primary).tone >= 60.0)
        assertTrue("graphite surface is dark (tone ${hct(cs.surface).tone})", hct(cs.surface).tone <= 12.0)
    }

    /**
     * M3E audit (2026-12-24): every pair M3's own components draw, in every scheme (dark, light, pure black, a fixed
     * colour on the neutral pages), not only the main buttons. Words need 4.5:1, a glyph or an edge that carries meaning
     * 3:1. All the failures are told at once, the worst of each pair.
     */
    @Test fun everyPairTheComponentsDrawIsLegible() {
        class Pair3(val what: String, val need: Double, val on: (ColorScheme) -> Color, val under: (ColorScheme) -> Color)
        val pages = listOf<Pair<String, (ColorScheme) -> Color>>(
            "surface" to { it.surface }, "surfaceContainerLow" to { it.surfaceContainerLow }, "surfaceContainer" to { it.surfaceContainer },
            "surfaceContainerHigh" to { it.surfaceContainerHigh }, "surfaceContainerHighest" to { it.surfaceContainerHighest }, "surfaceBright" to { it.surfaceBright },
        )
        val words = listOf<Pair<String, (ColorScheme) -> Color>>(
            "onSurface" to { it.onSurface }, "onSurfaceVariant" to { it.onSurfaceVariant },
            "primary (a text button, a heading)" to { it.primary }, "error (a destructive choice)" to { it.error },
        )
        val pairs = buildList {
            for ((w, on) in words) for ((g, under) in pages) add(Pair3("$w on $g", 4.5, on, under))
            add(Pair3("onError on error", 4.5, { it.onError }, { it.error }))
            add(Pair3("onErrorContainer on errorContainer", 4.5, { it.onErrorContainer }, { it.errorContainer }))
            add(Pair3("onSecondary on secondary (a picked tonal toggle)", 4.5, { it.onSecondary }, { it.secondary }))
            add(Pair3("onTertiary on tertiary", 4.5, { it.onTertiary }, { it.tertiary }))
            add(Pair3("inverseOnSurface on inverseSurface (a snackbar)", 4.5, { it.inverseOnSurface }, { it.inverseSurface }))
            add(Pair3("inversePrimary on inverseSurface (its action)", 4.5, { it.inversePrimary }, { it.inverseSurface }))
            // A switch's tick is ours (SettingsSwitch): M3's own, onPrimaryContainer on onPrimary, is white on white in many light schemes.
            add(Pair3("a switch's track on the card of a page's main switch", 3.0, { litSwitch(it, it.primaryContainer).first }, { it.primaryContainer }))
            add(Pair3("its tick on its thumb", 3.0, { litSwitch(it, it.primaryContainer).first }, { litSwitch(it, it.primaryContainer).second }))
            add(Pair3("surfaceContainerHighest on outline (a switch that is off)", 3.0, { it.surfaceContainerHighest }, { it.outline }))
            for ((g, under) in pages) add(Pair3("outline on $g", 3.0, { it.outline }, under))
            add(Pair3("primary on secondaryContainer (a slider's track)", 3.0, { it.primary }, { it.secondaryContainer }))
        }
        val all = buildList {
            for (dark in listOf(true, false)) {
                val mode = if (dark) "dark" else "light"
                for (seed in seeds) {
                    val key = LumoraSchemes.keyFor(seed, dark)
                    val name = "$mode #%08X".format(seed.toArgb())
                    add(name to LumoraSchemes.scheme(key))
                    if (dark) add("$name pure black" to LumoraSchemes.scheme(key.copy(pure = true)))
                    add("$name plain" to LumoraSchemes.scheme(key.copy(plain = true)))
                }
                add("$mode neutral" to LumoraSchemes.scheme(LumoraSchemes.neutralKey(dark)))
                add("$mode Lumora's light" to LumoraSchemes.scheme(LumoraSchemes.lightKey(dark)))
            }
        }
        val told = pairs.mapNotNull { p ->
            val bad = all.map { (n, cs) -> Triple(contrast(p.on(cs), p.under(cs)), n, cs) }.filter { it.first < p.need }
            bad.minByOrNull { it.first }?.let { (c, n, cs) ->
                "${p.what}: %.2f of ${p.need} at worst ($n, %08X on %08X), ${bad.size} of ${all.size} schemes: ${bad.map { it.second.substringBefore(' ') }.toSet()}".format(c, opaque(p.on(cs)), opaque(p.under(cs)))
            }
        }
        assertTrue("\n" + told.joinToString("\n"), told.isEmpty())
    }
}
