package com.fahadali.lumora.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

/** Which subtitles bring a look of their own, and the font list libass reads. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class OwnLookTest {
    @Test fun onlyStyledSubtitlesHaveALook() {
        assertTrue(OwnLook.styled(Format.Builder().setSampleMimeType(MimeTypes.TEXT_SSA).build()))
        // As the player sees it once Media3 has turned the lines into cues.
        assertTrue(OwnLook.styled(Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES).setCodecs(MimeTypes.TEXT_SSA).build()))
        assertFalse(OwnLook.styled(Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).build()))
        assertFalse(OwnLook.styled(Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES).setCodecs(MimeTypes.TEXT_VTT).build()))
    }

    @Test fun theFontListIsWellFormed() {
        val xml = OwnLook.fontList("/data/cache/fontconfig").replace(Regex("<!DOCTYPE[^>]*>"), "")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        assertEquals("/system/fonts", doc.getElementsByTagName("dir").item(0).textContent)
        assertEquals("/data/cache/fontconfig", doc.getElementsByTagName("cachedir").item(0).textContent)
        assertTrue(doc.getElementsByTagName("acceptfont").length > 5)
    }
}
