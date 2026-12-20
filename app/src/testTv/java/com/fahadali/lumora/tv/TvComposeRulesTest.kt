package com.fahadali.lumora.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The TV app's GPU, theme, palette and focus rules (CLAUDE.md "Two apps", the TV plan's foundation)
 * as a source scan of src/tv (Kotlin / Java and resources). Comments and string contents are not
 * code: "no RenderEffect" in a KDoc is never an offender.
 *
 * - GPU (~10 ms per full-screen layer on the TCL): no `androidx.tv.` (its Surface / Card glow is a
 *   shadow layer per draw, its Carousel fades full-bleed art), no blur / RenderEffect /
 *   BlurMaskFilter / RuntimeShader, no Modifier.shadow and no non-zero shadowElevation /
 *   tonalElevation / elevation / translationZ, no component with a default shadow (FABs, Elevated*),
 *   no setShadowLayer or text Shadow(, no Crossfade( / AnimatedContent( (two full layers per frame),
 *   no ModalBottomSheet( / Scaffold( / ModalNavigationDrawer( (full-screen scrims), no Popup( /
 *   Dialog( in the player, no fading edges (`is*FadingEdgeEnabled = false` turns them OFF and is fine).
 * - Theme: no phone pieces that nest their own theme or gradients (HeroShowcase(,
 *   HorizontalCenteredHeroCarousel(, LumoraContinueCard(), and the phone's LumoraTheme( /
 *   LumoraTitleTheme( / LumoraLightTheme( only in tv/kit/TvTheme.kt (it re-applies the TV type scale).
 * - Palette: `LumenHost` only in TvPalette.kt; `TvPalette.show(` only on title-owned screens
 *   (TvPalette.kt, TvDetailsActivity.kt, TvSources.kt, everything under tv/player): browse pages
 *   never feed the host.
 * - Notices: TvNotice, never Toast. / Hud.show(.
 * - Focus: a file with a LazyRow( / LazyColumn( / Lazy*Grid( / verticalScroll( / horizontalScroll(
 *   names LocalBringIntoViewSpec, TvScroll( or one of the kit's specs (AnchorSpec, TopSnapSpec,
 *   KeylineSpec, ContextRowsSpec, NoScrollSpec). On a leanback device foundation's default spec
 *   pivots the focused item to 30% of the list, which breaks the fixed left anchor and the top snap.
 *
 * Names match on a word boundary: the kit's TvLumoraTheme(, TvLumoraLightTheme(, TvHeroShowcase( and
 * `shadowElevation = 0.dp` are not offenders.
 *
 * [ALLOWLIST] freezes the View-era offenders of wave 1 as (file, rule) pairs. The test asserts that
 * what it finds is a SUBSET of it, so a package that removes an offender (or moves code into a file
 * W1-SPLIT created) never edits this test, and a NEW offender fails it. The list only shrinks;
 * W6-CLEANUP empties it.
 */
class TvComposeRulesTest {

    // ── The rules ──

    /** One banned pattern. [value]: the regex's group 1 is a value, and only a non-zero one offends. */
    private class Pattern(val regex: Regex, val value: Boolean = false)

    private class Rule(
        val id: String,
        val code: List<Pattern> = emptyList(),
        val xml: List<Pattern> = emptyList(),
        /** Files (path under src/tv, see [keyOf]) the rule applies to. */
        val appliesTo: (String) -> Boolean = { true },
    )

    private companion object {
        fun p(re: String, value: Boolean = false) = Pattern(Regex(re), value)

        /** `= <value>` up to the next `,` / `;` / `)` / `}` / end of line. */
        const val VALUE = """\s*+=(?!=)\s*([^,;)}\n]*)"""

        /** `(<value>` up to the next `,` / `)`. */
        const val ARG = """\(\s*([^,)\n]*)"""

        /** A value that is no elevation at all: zero in any unit, or null (M3's `elevation = null`). */
        val ZERO = Regex("""^\(?\s*(?:null|0+(\.0+)?\s*([fFdDL]|\.dp|\.0f|\.toFloat\(\)|dp|dip|px|sp)?)\s*\)?$""")

        fun isZero(v: String) = ZERO.matches(v.trim())

        /** A call of [names], with arguments or a trailing lambda only (`Scaffold { }`). */
        fun call(vararg names: String) = p("""\b(?:${names.joinToString("|")})\s*[({]""")

        fun inPlayer(key: String) = key.startsWith("tv/player/") || key.startsWith("player/")

        fun name(key: String) = key.substringAfterLast('/')

        val RULES: List<Rule> = listOf(
            Rule("androidx.tv", code = listOf(p("""\bandroidx\.tv\."""))),
            Rule("Modifier.blur", code = listOf(p("""\.blur\("""), p("""\bimport\s+androidx\.compose\.ui\.draw\.blur\b"""))),
            Rule("RenderEffect", code = listOf(p("""\bRenderEffect\b"""))),
            Rule("BlurMaskFilter", code = listOf(p("""\bBlurMaskFilter\b"""))),
            Rule("RuntimeShader", code = listOf(p("""\bRuntimeShader\b"""))),
            Rule(
                "Modifier.shadow",
                code = listOf(
                    p("""\.(?:shadow|dropShadow|innerShadow)\("""),
                    p("""\bimport\s+androidx\.compose\.ui\.draw\.(?:shadow|dropShadow|innerShadow)\b"""),
                ),
            ),
            Rule("shadowElevation", code = listOf(p("""\bshadowElevation$VALUE""", value = true))),
            Rule("tonalElevation", code = listOf(p("""\btonalElevation$VALUE""", value = true))),
            Rule(
                "elevation",
                code = listOf(
                    p("""\belevation$VALUE""", value = true),
                    p("""\belevation\s*\+="""),
                    p("""\bsetElevation$ARG""", value = true),
                    p("""\bViewCompat\.setElevation\("""),
                ),
                xml = listOf(
                    p("""\b(?:android|app):(?:elevation|cardElevation)\s*=\s*"([^"]*)"""", value = true),
                    p("""name\s*=\s*"(?:android:)?(?:elevation|cardElevation)"\s*>\s*([^<]*)<""", value = true),
                ),
            ),
            Rule(
                "translationZ",
                code = listOf(
                    p("""\btranslationZ$VALUE""", value = true),
                    p("""\btranslationZ\s*\+="""),
                    p("""\bsetTranslationZ$ARG""", value = true),
                    p("""\.translationZ$ARG""", value = true),
                    p("""\.translationZBy\("""),
                ),
                xml = listOf(p("""\bandroid:translationZ\s*=\s*"([^"]*)"""", value = true)),
            ),
            Rule(
                "component with a default shadow",
                code = listOf(
                    call("(?:Small|Medium|Large|Extended)?FloatingActionButton"),
                    call("Elevated(?:Button|Card|FilterChip|AssistChip|SuggestionChip|ToggleButton)"),
                ),
            ),
            Rule("setShadowLayer", code = listOf(p("""\bsetShadowLayer\("""))),
            Rule(
                "text Shadow",
                code = listOf(p("""\bShadow\(""")),
                xml = listOf(p("""\bandroid:shadowRadius\s*=\s*"([^"]*)"""", value = true)),
            ),
            Rule("Crossfade", code = listOf(call("Crossfade"))),
            Rule("AnimatedContent", code = listOf(call("AnimatedContent"))),
            Rule("ModalBottomSheet", code = listOf(call("ModalBottomSheet"))),
            Rule("Scaffold", code = listOf(call("Scaffold"))),
            Rule("ModalNavigationDrawer", code = listOf(call("ModalNavigationDrawer"))),
            Rule("Popup / Dialog in the player", code = listOf(call("Popup", "Dialog")), appliesTo = ::inPlayer),
            Rule(
                "fading edge",
                code = listOf(
                    p("""\bLumoraEdgeFade\b"""),
                    // Any value but a plain false turns one ON.
                    p("""FadingEdgeEnabled\s*+=(?!=)\s*+(?!false\b)"""),
                    p("""\bset(?:Horizontal|Vertical)FadingEdgeEnabled\(\s*+(?!false\b)"""),
                    p("""\bsetFadingEdgeLength\("""),
                    p("""\bfadingEdgeLength\s*=(?!=)"""),
                    p("""\brequiresFadingEdge\b"""),
                ),
                xml = listOf(
                    p("""\bandroid:requiresFadingEdge\s*=\s*"(?!none")"""),
                    p("""name\s*=\s*"android:requiresFadingEdge"\s*>\s*+(?!none\s*<)"""),
                    p("""\bandroid:fadingEdgeLength\s*="""),
                ),
            ),
            Rule(
                "phone hero / continue card",
                code = listOf(call("HeroShowcase", "HorizontalCenteredHeroCarousel", "LumoraContinueCard")),
            ),
            Rule(
                "phone theme outside TvTheme.kt",
                code = listOf(call("Lumora(?:Title|Light)?Theme")),
                appliesTo = { it != "tv/kit/TvTheme.kt" },
            ),
            Rule(
                "LumenHost outside TvPalette.kt",
                code = listOf(p("""\bLumenHost\b""")),
                appliesTo = { !(it.startsWith("tv/") && name(it) == "TvPalette.kt") },
            ),
            Rule(
                "TvPalette.show on a browse screen",
                code = listOf(p("""\bTvPalette\.show\(""")),
                appliesTo = { key ->
                    !(key.startsWith("tv/player/") ||
                        (key.startsWith("tv/") && name(key) in setOf("TvPalette.kt", "TvDetailsActivity.kt", "TvSources.kt")))
                },
            ),
            Rule("Toast / Hud.show", code = listOf(p("""\bToast\."""), p("""\bHud\.show\("""))),
        )

        /** The file rule: a scrolling list must name a scroll spec. */
        const val LIST_RULE = "list without a scroll spec"

        val LIST = Regex(
            """\b(?:LazyRow|LazyColumn|LazyVerticalGrid|LazyHorizontalGrid|LazyVerticalStaggeredGrid|LazyHorizontalStaggeredGrid)\s*[({]|\b(?:verticalScroll|horizontalScroll)\(""",
        )
        val SPEC = Regex("""\bLocalBringIntoViewSpec\b|\bTvScroll\(|\b(?:AnchorSpec|TopSnapSpec|KeylineSpec|ContextRowsSpec|NoScrollSpec)\b""")

        val ALL_RULES: Set<String> = RULES.map { it.id }.toSet() + LIST_RULE

        /**
         * Wave 1's View-era offenders, frozen as (file under src/tv/java/com/fahadali/lumora or
         * src/tv, rule). `*` matches within one path segment. Files W1-SPLIT creates are named for
         * the code that moves into them (TvPages.kt's Toast into TvSettingsPage.kt, TvMainActivity's
         * into TvPlaylistPanels.kt, ...). ONLY SHRINKS: never add an entry; W6-CLEANUP empties it.
         */
        val ALLOWLIST: List<Pair<String, String>> = listOf(
            // Elevation shadows on View cards.
            "tv/TvStremioLink.kt" to "elevation",
            "player/AudioOnlyCard.kt" to "elevation",
            // Text / icon shadows drawn with Paint.setShadowLayer.
            "tv/TvGrid.kt" to "setShadowLayer",
            "tv/TvHero.kt" to "setShadowLayer",
            "player/SeekRipple.kt" to "setShadowLayer",
            // Toasts and Hud notices (TvNotice replaces them screen by screen).
            "tv/TvAddFromPhone.kt" to "Toast / Hud.show",
            "tv/TvNav.kt" to "Toast / Hud.show",
            "tv/TvDetailsActivity.kt" to "Toast / Hud.show",
            "tv/TvPages.kt" to "Toast / Hud.show",
            "tv/TvPage*.kt" to "Toast / Hud.show",
            "tv/TvSettingsPage.kt" to "Toast / Hud.show",
            "tv/TvMainActivity.kt" to "Toast / Hud.show",
            "tv/TvProfiles.kt" to "Toast / Hud.show",
            "tv/TvPlaylistPanels.kt" to "Toast / Hud.show",
            "tv/TvSources.kt" to "Toast / Hud.show",
            "tv/TvOverlay.kt" to "Toast / Hud.show",
            "tv/player/TvEpisodesPanel.kt" to "Toast / Hud.show",
            "tv/player/TvChannelDrawer.kt" to "Toast / Hud.show",
            "tv/player/TvPlayerActivity.kt" to "Toast / Hud.show",
            "tv/player/TvSubtitleController.kt" to "Toast / Hud.show",
        )

        fun glob(pattern: String): Regex =
            Regex(pattern.split('*').joinToString("[^/]*") { Regex.escape(it) })

        val ALLOWED: List<Pair<Regex, String>> = ALLOWLIST.map { (file, rule) -> glob(file) to rule }

        fun allowed(o: Offence) = ALLOWED.any { (file, rule) -> rule == o.rule && file.matches(o.file) }

        val ROOT = File("src/tv")
    }

    /** One offending line. */
    private data class Offence(val file: String, val rule: String, val line: Int, val text: String) {
        override fun toString() = "$file:$line [$rule] ${text.trim()}"
    }

    // ── The scanner ──

    /**
     * Where a file lives, as the rules and the allowlist name it: under src/tv/java/com/fahadali/lumora
     * for code ("tv/TvNav.kt", "tv/player/TvPlayerActivity.kt", "player/SeekRipple.kt"), under src/tv
     * otherwise ("res/layout/activity_tv_player.xml").
     */
    private fun keyOf(f: File): String {
        val rel = f.relativeTo(ROOT).invariantSeparatorsPath
        return rel.removePrefix("java/com/fahadali/lumora/").removePrefix("kotlin/com/fahadali/lumora/")
    }

    /**
     * Kotlin / Java with comments removed and string contents blanked (quotes kept, `${...}`
     * template code kept), line breaks where they were, so line numbers stay true.
     */
    private fun stripCode(src: String): String {
        val out = StringBuilder(src.length)
        // Modes: code (bottom), "..." string, """...""" string, ${...} template code (with its brace depth).
        val modes = ArrayList<IntArray>()
        modes += intArrayOf(CODE, 0)
        var i = 0
        val n = src.length
        fun blank(c: Char) { out.append(if (c == '\n') '\n' else ' ') }
        while (i < n) {
            val top = modes.last()
            val c = src[i]
            val next = if (i + 1 < n) src[i + 1] else '\u0000'
            when (top[0]) {
                CODE, TEMPLATE -> when {
                    c == '/' && next == '/' -> {
                        while (i < n && src[i] != '\n') { out.append(' '); i++ }
                        continue
                    }
                    c == '/' && next == '*' -> {
                        // Kotlin block comments nest.
                        var depth = 0
                        while (i < n) {
                            if (src.startsWith("/*", i)) { depth++; out.append("  "); i += 2; continue }
                            if (src.startsWith("*/", i)) { depth--; out.append("  "); i += 2; if (depth == 0) break; continue }
                            blank(src[i]); i++
                        }
                        continue
                    }
                    src.startsWith("\"\"\"", i) -> { out.append("\"\"\""); i += 3; modes += intArrayOf(RAW, 0); continue }
                    c == '"' -> { out.append('"'); i++; modes += intArrayOf(STRING, 0); continue }
                    c == '\'' -> {
                        // A char literal ('"', '\'', 'A'): blanked, so its quote starts nothing.
                        var j = i + 1
                        if (j < n && src[j] == '\\') j += 2 else j += 1
                        while (j < n && j - i < 10 && src[j] != '\'' && src[j] != '\n') j++
                        if (j < n && src[j] == '\'') {
                            out.append('\'')
                            for (k in i + 1 until j) blank(src[k])
                            out.append('\'')
                            i = j + 1
                        } else { out.append(c); i++ }
                        continue
                    }
                    top[0] == TEMPLATE && c == '{' -> { top[1]++; out.append(c); i++; continue }
                    top[0] == TEMPLATE && c == '}' -> {
                        if (top[1] == 0) modes.removeAt(modes.size - 1) else top[1]--
                        out.append(c); i++; continue
                    }
                    else -> { out.append(c); i++ }
                }
                STRING -> when {
                    c == '\\' -> { blank(c); if (i + 1 < n) blank(next); i += 2 }
                    c == '"' -> { out.append(c); i++; modes.removeAt(modes.size - 1) }
                    c == '$' && next == '{' -> { out.append("\${"); i += 2; modes += intArrayOf(TEMPLATE, 0) }
                    // An unterminated string ends at the line (Kotlin strings can't span lines).
                    c == '\n' -> { out.append(c); i++; modes.removeAt(modes.size - 1) }
                    else -> { blank(c); i++ }
                }
                RAW -> when {
                    src.startsWith("\"\"\"", i) -> {
                        // """"" closes on the last three quotes.
                        var j = i
                        while (j < n && src[j] == '"') j++
                        for (k in i until j - 3) out.append(' ')
                        out.append("\"\"\"")
                        i = j
                        modes.removeAt(modes.size - 1)
                    }
                    c == '$' && next == '{' -> { out.append("\${"); i += 2; modes += intArrayOf(TEMPLATE, 0) }
                    else -> { blank(c); i++ }
                }
            }
        }
        return out.toString()
    }

    /** XML with its comments blanked (line breaks kept). */
    private fun stripXml(src: String): String =
        Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL).replace(src) { m -> m.value.replace(Regex("[^\n]"), " ") }

    /** Every offence in one file's text; [key] is its path as [keyOf] gives it. */
    private fun scan(key: String, text: String): List<Offence> {
        val xml = key.endsWith(".xml")
        val code = if (xml) stripXml(text) else stripCode(text)
        val lines = code.split('\n')
        val raw = text.split('\n')
        val found = ArrayList<Offence>()
        for (rule in RULES) {
            if (!rule.appliesTo(key)) continue
            val patterns = if (xml) rule.xml else rule.code
            if (patterns.isEmpty()) continue
            lines.forEachIndexed { n, line ->
                val hit = patterns.any { pat ->
                    pat.regex.findAll(line).any { m -> !pat.value || !isZero(m.groupValues[1]) }
                }
                if (hit) found += Offence(key, rule.id, n + 1, raw.getOrElse(n) { line })
            }
        }
        if (!xml) {
            val list = lines.indexOfFirst { LIST.containsMatchIn(it) }
            if (list >= 0 && !SPEC.containsMatchIn(code)) found += Offence(key, LIST_RULE, list + 1, raw.getOrElse(list) { "" })
        }
        return found
    }

    private fun sources(): List<File> = ROOT.walkTopDown()
        .filter { it.isFile && (it.extension in setOf("kt", "java") || (it.extension == "xml" && "/res/" in "/" + it.relativeTo(ROOT).invariantSeparatorsPath)) }
        .toList()

    private fun scanTree(): List<Offence> = sources().flatMap { scan(keyOf(it), it.readText()) }

    // ── The tree ──

    @Test fun treeOffencesAreASubsetOfTheAllowlist() {
        val files = sources()
        assertTrue("src/tv not found from ${File(".").absolutePath}", files.size > 20)
        val found = scanTree()
        val fresh = found.filterNot(::allowed)
        assertTrue(
            "New TV rule offences (CLAUDE.md TV GPU / theme / palette / focus rules; the allowlist only shrinks):\n" +
                fresh.joinToString("\n"),
            fresh.isEmpty(),
        )
        // What is still allowed, for the record (W6-CLEANUP empties the list).
        println("TvComposeRulesTest: ${found.size} allowlisted offences in ${found.map { it.file }.distinct().size} files")
    }

    @Test fun allowlistNamesRealRulesAndNeverTheKit() {
        for ((file, rule) in ALLOWLIST) {
            assertTrue("unknown rule '$rule' for $file", rule in ALL_RULES)
            assertTrue("the kit is never allowlisted: $file", !file.startsWith("tv/kit/"))
        }
        assertEquals("duplicate allowlist entries", ALLOWLIST.size, ALLOWLIST.toSet().size)
    }

    // ── The scanner, proved on planted lines (in memory: nothing is written to src/tv) ──

    private fun rulesHit(key: String, vararg lines: String): Set<String> =
        scan(key, lines.joinToString("\n")).map { it.rule }.toSet()

    private fun assertFlags(rule: String, key: String, vararg lines: String) {
        val hit = rulesHit(key, *lines)
        assertTrue("$rule not flagged in $key:\n${lines.joinToString("\n")}\n(found $hit)", rule in hit)
    }

    private fun assertClean(key: String, vararg lines: String) {
        val hit = scan(key, lines.joinToString("\n"))
        assertTrue("flagged in $key:\n${hit.joinToString("\n")}", hit.isEmpty())
    }

    private val page = "tv/TvHeroPage.kt"

    @Test fun everyBannedPatternIsFlagged() {
        assertFlags("androidx.tv", page, "import androidx.tv.material3.Surface")
        assertFlags("androidx.tv", page, "val x = androidx.tv.foundation.TvImeOptions()")
        assertFlags("Modifier.blur", page, "Box(Modifier.blur(8.dp))")
        assertFlags("Modifier.blur", page, "import androidx.compose.ui.draw.blur")
        assertFlags("RenderEffect", page, "view.setRenderEffect(RenderEffect.createBlurEffect(8f, 8f, Shader.TileMode.CLAMP))")
        assertFlags("BlurMaskFilter", page, "paint.maskFilter = BlurMaskFilter(4f, BlurMaskFilter.Blur.NORMAL)")
        assertFlags("RuntimeShader", page, "val s = RuntimeShader(src)")
        assertFlags("Modifier.shadow", page, "Box(Modifier.shadow(8.dp, shape))")
        assertFlags("Modifier.shadow", page, "Box(Modifier.dropShadow(shape, Shadow(8.dp)))")
        assertFlags("Modifier.shadow", page, "Box(Modifier.innerShadow(shape) { radius = 4f })")
        assertFlags("shadowElevation", page, "Modifier.graphicsLayer { shadowElevation = 8f }")
        assertFlags("shadowElevation", page, "Surface(shadowElevation = 2.dp) {}")
        assertFlags("tonalElevation", page, "Surface(tonalElevation = 3.dp) {}")
        assertFlags("elevation", "tv/TvStremioLink.kt", "elevation = ctx.dp(16).toFloat()")
        assertFlags("elevation", page, "card.setElevation(4f)")
        assertFlags("elevation", page, "Card(elevation = CardDefaults.cardElevation(6.dp)) {}")
        assertFlags("elevation", page, "ViewCompat.setElevation(view, 4f)")
        assertFlags("translationZ", page, "view.translationZ = 2f")
        assertFlags("translationZ", page, "view.animate().translationZ(6f)")
        assertFlags("component with a default shadow", page, "FloatingActionButton(onClick = {}) {}")
        assertFlags("component with a default shadow", page, "SmallFloatingActionButton(onClick = {}) {}")
        assertFlags("component with a default shadow", page, "LargeFloatingActionButton(onClick = {}) {}")
        assertFlags("component with a default shadow", page, "ExtendedFloatingActionButton(onClick = {}) {}")
        assertFlags("component with a default shadow", page, "ElevatedButton(onClick = {}) {}")
        assertFlags("component with a default shadow", page, "ElevatedCard {}")
        assertFlags("component with a default shadow", page, "ElevatedCard(onClick = {}) {}")
        assertFlags("component with a default shadow", page, "ElevatedFilterChip(selected = true, onClick = {}, label = {})")
        assertFlags("component with a default shadow", page, "ElevatedAssistChip(onClick = {}, label = {})")
        assertFlags("component with a default shadow", page, "ElevatedSuggestionChip(onClick = {}, label = {})")
        assertFlags("setShadowLayer", page, "paint.setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())")
        assertFlags("text Shadow", page, "TextStyle(shadow = Shadow(Color.Black, blurRadius = 8f))")
        assertFlags("Crossfade", page, "Crossfade(targetState = art) { }")
        assertFlags("AnimatedContent", page, "AnimatedContent(targetState = page) { }")
        assertFlags("ModalBottomSheet", page, "ModalBottomSheet(onDismissRequest = {}) {}")
        assertFlags("Scaffold", page, "Scaffold { pad -> }")
        assertFlags("ModalNavigationDrawer", page, "ModalNavigationDrawer(drawerContent = {}) {}")
        assertFlags("Popup / Dialog in the player", "tv/player/TvPlayerSheet.kt", "Popup(alignment = Alignment.Center) {}")
        assertFlags("Popup / Dialog in the player", "tv/player/TvPlayerSheet.kt", "Popup { Menu() }")
        assertFlags("Popup / Dialog in the player", "tv/player/TvPlayerSheet.kt", "val d = object : Dialog(ctx) {}")
        assertFlags("Popup / Dialog in the player", "tv/player/TvTracksPanel.kt", "Dialog(onDismissRequest = {}) {}")
        assertFlags("Popup / Dialog in the player", "player/SeekRipple.kt", "Dialog(onDismissRequest = {}) {}")
        assertFlags("fading edge", page, "Box(Modifier.LumoraEdgeFade())")
        assertFlags("fading edge", page, "isHorizontalFadingEdgeEnabled = true")
        assertFlags("fading edge", page, "list.isVerticalFadingEdgeEnabled = wanted")
        assertFlags("fading edge", page, "list.setVerticalFadingEdgeEnabled(true)")
        assertFlags("fading edge", page, "list.setFadingEdgeLength(dp(24))")
        assertFlags("fading edge", page, "list.requiresFadingEdge")
        assertFlags("phone hero / continue card", page, "HeroShowcase(items = items)")
        assertFlags("phone hero / continue card", page, "HorizontalCenteredHeroCarousel(state) { }")
        assertFlags("phone hero / continue card", page, "LumoraContinueCard(item, onClick = {})")
        assertFlags("phone theme outside TvTheme.kt", page, "LumoraTheme { Page() }")
        assertFlags("phone theme outside TvTheme.kt", page, "LumoraTitleTheme(palette) { Page() }")
        assertFlags("phone theme outside TvTheme.kt", page, "LumoraLightTheme { Page() }")
        assertFlags("phone theme outside TvTheme.kt", "tv/kit/TvCardTile.kt", "LumoraTheme(seed = c) { }")
        assertFlags("LumenHost outside TvPalette.kt", page, "LumenHost.of(act).show(p, this, false, 0)")
        assertFlags("LumenHost outside TvPalette.kt", "tv/TvDetailsActivity.kt", "import com.fahadali.lumora.ui.lumen.LumenHost")
        assertFlags("TvPalette.show on a browse screen", page, "TvPalette.show(act, palette)")
        assertFlags("TvPalette.show on a browse screen", "tv/TvMainActivity.kt", "TvPalette.show(this, p)")
        assertFlags("TvPalette.show on a browse screen", "tv/kit/TvCardTile.kt", "TvPalette.show(act, p)")
        assertFlags("Toast / Hud.show", page, "Toast.makeText(act, R.string.x, Toast.LENGTH_SHORT).show()")
        assertFlags("Toast / Hud.show", page, "android.widget.Toast.makeText(ctx, s, android.widget.Toast.LENGTH_LONG).show()")
        assertFlags("Toast / Hud.show", page, "Hud.show(activity, R.string.removed_continue)")
        assertFlags("Toast / Hud.show", page, "com.fahadali.lumora.ui.common.Hud.show(this, R.string.cast_failed)")
        assertFlags("Toast / Hud.show", page, "val s = \"\${Toast.makeText(a, t, 0)}\"")
    }

    @Test fun xmlBansAreFlagged() {
        val layout = "res/layout/tv_x.xml"
        assertFlags("elevation", layout, """<View android:elevation="4dp" />""")
        assertFlags("elevation", layout, """<androidx.cardview.widget.CardView app:cardElevation="2dp" />""")
        assertFlags("elevation", "res/values/themes_tv.xml", """<item name="android:elevation">6dp</item>""")
        assertFlags("translationZ", layout, """<View android:translationZ="2dp" />""")
        assertFlags("text Shadow", layout, """<TextView android:shadowRadius="4" />""")
        assertFlags("fading edge", layout, """<RecyclerView android:requiresFadingEdge="horizontal" />""")
        assertFlags("fading edge", layout, """<RecyclerView android:fadingEdgeLength="24dp" />""")
        assertFlags("fading edge", "res/values/themes_tv.xml", """<item name="android:requiresFadingEdge">vertical</item>""")
        assertClean(
            layout,
            """<View android:elevation="0dp" android:translationZ="0dp" />""",
            """<RecyclerView android:requiresFadingEdge="none" />""",
            """<TextView android:shadowRadius="0" />""",
            """<!-- android:elevation="8dp" android:requiresFadingEdge="vertical" -->""",
        )
    }

    @Test fun whatIsNotAnOffence() {
        // Turning fading edges OFF (TvDetailsActivity, TvDetailsSection, TvTracksPanel, TvEpisodesPanel, TvPlayerSheet).
        assertClean(
            "tv/TvDetailsActivity.kt",
            "isHorizontalFadingEdgeEnabled = false",
            "    isVerticalFadingEdgeEnabled = false",
            "list.setVerticalFadingEdgeEnabled(false)",
        )
        // The kit's own names, on a word boundary.
        assertClean(
            page,
            "TvLumoraTheme { Page() }",
            "TvLumoraTitleTheme(palette) { Page() }",
            "TvLumoraLightTheme { Page() }",
            "TvHeroShowcase(state)",
            "TvFloatingActionButtonLike(onClick = {})",
        )
        // Zero is fine.
        assertClean(
            page,
            "Surface(shadowElevation = 0.dp, tonalElevation = 0.dp) {}",
            "Modifier.graphicsLayer { shadowElevation = 0f; translationZ = 0f }",
            "view.elevation = 0f",
            "card.setElevation(0f)",
            "if (view.elevation == 0f) return",
            "val e = view.elevation",
            // M3's "no elevation" (the kit's buttons).
            "Button(onClick = {}, elevation = null) {}",
            "    elevation = null,",
        )
        // Comments and strings are not code; a variable named like a toast isn't one.
        assertClean(
            page,
            "// no RenderEffect, no Modifier.blur, no Toast.makeText, no Scaffold(",
            "/* Crossfade( and AnimatedContent( are banned: ElevatedCard( too */",
            "/** KDoc: LumoraTheme( is phone only; /* nested */ LumenHost too */",
            "val s = \"Toast.makeText(\" + \"Scaffold(\"",
            "val raw = \"\"\"setShadowLayer( and LumenHost\"\"\"",
            "val q = '\"'; val t = Scaffolding()",
            "exitToast?.cancel()",
            "import android.widget.Toast",
            "val url = \"https://example.com/a\" // a comment",
        )
        // The title-owned screens may show a palette; TvPalette.kt is the host's only door.
        assertClean("tv/TvDetailsActivity.kt", "TvPalette.show(this, p)")
        assertClean("tv/TvSources.kt", "TvPalette.show(act, p)")
        assertClean("tv/player/TvPlayerActivity.kt", "TvPalette.show(this, p)")
        assertClean("tv/TvPalette.kt", "LumenHost.of(act).show(p, owner, animate = false, priority = 0)", "fun show(a: Activity, p: ArtPalette) {}")
        assertClean("tv/kit/TvPalette.kt", "import com.fahadali.lumora.ui.lumen.LumenHost")
        // The phone themes in TvTheme.kt only.
        assertClean("tv/kit/TvTheme.kt", "LumoraTheme(seed, dark = true) { content() }", "LumoraTitleTheme(palette) { }", "LumoraLightTheme { }")
        // Popup / Dialog are only banned in the player.
        assertClean(page, "Dialog(onDismissRequest = {}) {}")
    }

    @Test fun listsNeedAScrollSpec() {
        assertFlags(LIST_RULE, page, "LazyRow { items(cards) { Card(it) } }")
        assertFlags(LIST_RULE, page, "LazyColumn(state = s) { }")
        assertFlags(LIST_RULE, page, "LazyVerticalGrid(GridCells.Fixed(5)) { }")
        assertFlags(LIST_RULE, page, "LazyHorizontalGrid(GridCells.Fixed(2)) { }")
        assertFlags(LIST_RULE, page, "Column(Modifier.verticalScroll(rememberScrollState())) { }")
        assertFlags(LIST_RULE, page, "Row(Modifier.horizontalScroll(rememberScrollState())) { }")
        // Naming a spec only in a comment doesn't count.
        assertFlags(LIST_RULE, page, "// AnchorSpec", "LazyRow { }")
        for (spec in listOf(
            "CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {",
            "TvScroll(AnchorSpec) {",
            "val s = AnchorSpec", "val s = TopSnapSpec", "val s = KeylineSpec", "val s = ContextRowsSpec", "val s = NoScrollSpec",
        )) {
            assertClean(page, spec, "LazyRow { }", "}")
        }
        // A file without lists needs nothing.
        assertClean(page, "Row { Text(\"LazyRow(\") }")
    }

    @Test fun allowlistIsASubsetCheck() {
        // An allowlisted (file, rule) passes; the same rule elsewhere and another rule in that file don't.
        val toast = "Toast.makeText(this, R.string.x, Toast.LENGTH_SHORT).show()"
        assertTrue(scan("tv/TvNav.kt", toast).all(::allowed))
        assertTrue(scan("tv/TvSettingsPage.kt", toast).all(::allowed))
        // `*` stays in one name: TvPage*.kt is TvPage.kt / TvPages.kt, not the page files W1-SPLIT
        // made (TvHeroPage.kt, TvLivePage.kt, TvSearchPage.kt have no toast: a new one fails).
        assertTrue("TvPage*.kt covers TvPages.kt", scan("tv/TvPages.kt", toast).all(::allowed))
        assertTrue("TvPage*.kt covers TvPage.kt", scan("tv/TvPage.kt", toast).all(::allowed))
        assertTrue("a page without a toast today stays clean", scan("tv/TvLivePage.kt", toast).none(::allowed))
        assertTrue(scan("tv/kit/TvNotice.kt", toast).none(::allowed))
        assertTrue(scan("tv/TvNav.kt", "Box(Modifier.blur(4.dp))").none(::allowed))
        assertTrue("the glob stays inside one folder", scan("tv/player/TvPage.kt", "Hud.show(a, 1)").none(::allowed))
    }

}

// The source lexer's modes (TvComposeRulesTest.stripCode).
private const val CODE = 0
private const val STRING = 1
private const val RAW = 2
private const val TEMPLATE = 3
