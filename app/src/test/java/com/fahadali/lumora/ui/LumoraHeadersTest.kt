package com.fahadali.lumora.ui

import androidx.compose.ui.text.font.FontWeight
import com.fahadali.lumora.ui.cine.HeaderFace
import com.fahadali.lumora.ui.cine.LumoraFonts
import com.fahadali.lumora.ui.m3e.LumoraHeaders
import com.fahadali.lumora.ui.m3e.LumoraTypography
import com.fahadali.lumora.ui.m3e.pageTitle
import com.fahadali.lumora.ui.m3e.rowHeader
import com.fahadali.lumora.ui.m3e.wordmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The header face contract (docs/M3E_MIGRATION.md "Type"): [LumoraHeaders.FACE] drives display*,
 * headline* and the rowHeader / pageTitle / wordmark styles; body, label and title* stay on Roboto Flex.
 */
class LumoraHeadersTest {

    @Test fun faceDrivesTheAppsTypography() {
        val head = LumoraFonts.headerFamily(LumoraHeaders.FACE)
        val t = LumoraTypography
        for (s in listOf(t.displayLarge, t.displayMedium, t.displaySmall, t.headlineLarge, t.headlineMedium, t.headlineSmall)) {
            assertSame(head, s.fontFamily)
        }
        assertSame(head, t.rowHeader.fontFamily)
        assertSame(head, t.pageTitle.fontFamily)
        assertSame(head, t.wordmark.fontFamily)
    }

    @Test fun everyFaceDrivesHeadersOnly() {
        for (face in HeaderFace.entries) {
            val t = LumoraTypography(face)
            val head = LumoraFonts.headerFamily(face)
            for (s in listOf(
                t.displayLarge, t.displayMedium, t.displaySmall, t.headlineLarge, t.headlineMedium, t.headlineSmall,
                t.displaySmallEmphasized, t.headlineSmallEmphasized,
            )) assertSame("$face header", head, s.fontFamily)
            assertSame("$face rowHeader", head, t.rowHeader.fontFamily)
            assertSame("$face pageTitle", head, t.pageTitle.fontFamily)
            assertSame("$face wordmark", head, t.wordmark.fontFamily)
            assertEquals(FontWeight.SemiBold, t.rowHeader.fontWeight)
            assertEquals(FontWeight.SemiBold, t.pageTitle.fontWeight)
            assertEquals(FontWeight.SemiBold, t.wordmark.fontWeight)
            assertEquals(18f, t.wordmark.fontSize.value, 0.01f)
            assertTrue("$face wordmark is tracked", t.wordmark.letterSpacing.value >= 0.15f)
            // The row header is titleLarge's size (a wide face's tuning may set it smaller, never larger).
            assertTrue("$face rowHeader size", t.rowHeader.fontSize.value in 16f..t.titleLarge.fontSize.value)
            for (s in listOf(
                t.titleLarge, t.titleMedium, t.titleSmall, t.bodyLarge, t.bodyMedium, t.bodySmall,
                t.labelLarge, t.labelMedium, t.labelSmall, t.titleLargeEmphasized, t.bodyMediumEmphasized,
            )) assertSame("$face body stays Roboto Flex", LumoraFonts.family, s.fontFamily)
        }
    }

    @Test fun facesAreDistinct() {
        val families = HeaderFace.entries.map { LumoraFonts.headerFamily(it) }
        assertEquals(families.size, families.toSet().size)
        assertSame(LumoraFonts.family, LumoraFonts.headerFamily(HeaderFace.ROBOTO_FLEX))
        for (face in HeaderFace.entries) assertEquals(face, LumoraFonts.headerFaceOf(LumoraFonts.headerFamily(face)))
    }
}
