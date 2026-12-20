package com.fahadali.lumora.data.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.StringReader
import java.time.Instant

class XmltvParserTest {

    private fun parse(xml: String): List<XmltvProgramme> {
        val p = KXmlParser().apply { setInput(StringReader(xml)) }
        val parser = XmltvParser(p)
        return generateSequence { parser.next() }.toList()
    }

    @Test
    fun parsesProgrammesWithOffsetsAndSkipsBadOnes() {
        val list = parse(
            """<?xml version="1.0" encoding="UTF-8"?>
            <tv generator-info-name="x">
              <channel id="news.hd"><display-name>News HD</display-name></channel>
              <programme start="20261008180000 +0300" stop="20261008190000 +0300" channel="news.hd">
                <title lang="en">Evening News</title>
                <title lang="ar">الأخبار</title>
                <desc lang="en"><![CDATA[Headlines & weather]]></desc>
                <category>News</category>
              </programme>
              <programme start="20261008190000 +0300" stop="20261008183000 +0300" channel="news.hd">
                <title>Ends before it starts</title>
              </programme>
              <programme start="20261008200000" channel="sport.1"><title>No stop, UTC</title></programme>
              <programme start="bad" stop="20261008190000" channel="x"><title>Bad start</title></programme>
            </tv>"""
        )
        assertEquals(2, list.size)
        val first = list[0]
        assertEquals("news.hd", first.channel)
        assertEquals("Evening News", first.title)
        assertEquals("Headlines & weather", first.description)
        assertEquals(Instant.parse("2026-10-08T15:00:00Z").toEpochMilli(), first.startMs)
        assertEquals(Instant.parse("2026-10-08T16:00:00Z").toEpochMilli(), first.endMs)

        val second = list[1]
        assertEquals(Instant.parse("2026-10-08T20:00:00Z").toEpochMilli(), second.startMs)
        assertEquals(second.startMs + 30 * 60_000, second.endMs)
        assertNull(second.description)
    }

    @Test
    fun timeFormats() {
        val expected = Instant.parse("2026-10-08T15:30:00Z").toEpochMilli()
        assertEquals(expected, XmltvParser.parseTime("20261008183000 +0300"))
        assertEquals(expected, XmltvParser.parseTime("20261008183000+0300"))
        assertEquals(expected, XmltvParser.parseTime("20261008153000"))
        assertEquals(expected, XmltvParser.parseTime("202610081530"))
        assertEquals(expected, XmltvParser.parseTime("20261008103000 -0500"))
        assertNull(XmltvParser.parseTime("2026"))
    }
}
