package com.fahadali.lumora.i18n

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Lumora is being prepared for translation (2026-12-21: Turkish users, and others, asked for their
 * own language). Words written straight into Kotlin stay English in every language, so every
 * user-visible word lives in res/values/strings*.xml and the code reads it from there.
 *
 * This guard catches the common way new English slips back in: a string literal with words in it
 * handed straight to `Text(...)`, `contentDescription`, `onClickLabel` or `stateDescription` (what
 * the screen shows and what TalkBack reads). Templates don't count: `"${a}, $b"` only joins words
 * that came from elsewhere. Brand names that are never translated are in [ALLOWED].
 *
 * It checks the phone app and the shared code (`src/main/java`), not the parked TV app (`/tv/`).
 * Comment lines are skipped, so KDoc can still quote the copy.
 */
class HardcodedTextTest {

    @Test fun noHardcodedUiText() {
        val hits = File("src/main/java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && !it.invariantSeparatorsPath.contains("/tv/") }
            .flatMap { f ->
                f.readLines().withIndex().flatMap { (i, line) -> offenders(line).map { "${f.invariantSeparatorsPath}:${i + 1}: \"$it\"" } }
            }
            .toList()
        assertTrue(
            "User-visible text written in code; put it in res/values/strings.xml and read it with stringResource / getString:\n" +
                hits.joinToString("\n"),
            hits.isEmpty(),
        )
    }

    @Test fun theGuardSeesWhatItShould() {
        assertTrue(offenders("""Text("Play")""").isNotEmpty())
        assertTrue(offenders("""Text(text = "Play")""").isNotEmpty())
        assertTrue(offenders("""Icon(x, contentDescription = "Back")""").isNotEmpty())
        assertTrue(offenders(""".semantics { stateDescription = "On" }""").isNotEmpty())
        assertTrue(offenders("""Modifier.clickable(onClickLabel = "Open", onClick = {})""").isNotEmpty())
        assertTrue(offenders("""Text("${'$'}count left")""").isNotEmpty())
        // Joins, brand names, empty labels and comments are fine.
        assertTrue(offenders("""contentDescription = "${'$'}{c.name}, ${'$'}line"""").isEmpty())
        assertTrue(offenders("""Text("IMDb", color = Color.Black)""").isEmpty())
        assertTrue(offenders("""node.contentDescription = """"").isEmpty())
        assertTrue(offenders("""Text(stringResource(R.string.play))""").isEmpty())
        assertTrue(offenders("""    // Text("Play") was here""").isEmpty())
        assertTrue(offenders("""     * contentDescription = "Back" in a KDoc""").isEmpty())
    }

    /** The literals with words in them that [line] hands straight to the UI. */
    private fun offenders(line: String): List<String> {
        val t = line.trimStart()
        if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) return emptyList()
        return UI_LITERAL.findAll(line)
            .map { it.groupValues[1] }
            .filter { it !in ALLOWED && TEMPLATE.replace(it, "").any(Char::isLetter) }
            .toList()
    }

    private companion object {
        /** Never translated: brand names written as their owners write them. */
        val ALLOWED = setOf("IMDb")

        val UI_LITERAL = Regex(
            """(?:\bText\(\s*(?:text\s*=\s*)?|\b(?:contentDescription|onClickLabel|stateDescription)\s*=\s*)"((?:[^"\\]|\\.)*)"""",
        )

        /** `${…}` and `$name`: words that come from elsewhere. */
        val TEMPLATE = Regex("""\$\{[^}]*}|\$[A-Za-z_][A-Za-z0-9_]*""")
    }
}
