package com.fahadali.lumora.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class CardGroupingTest {

    @Test
    fun splitsCountryPrefixes() {
        assertEquals("UK" to "Sports - Live", splitPrefix("UK - Sports - Live"))
        assertEquals("DE" to "24x7 X-Select VIP - Exclusive", splitPrefix("DE -  24x7 X-Select VIP - Exclusive"))
        assertEquals("AR" to "Bein Sports MAX", splitPrefix("AR | Bein Sports MAX"))
        assertEquals("EN" to "4K Movies", splitPrefix("en: 4K Movies"))
        // No prefix: name is kept whole.
        assertEquals(null to "Bigg Boss 24x7 - 2026", splitPrefix("Bigg Boss 24x7 - 2026"))
        assertEquals(null to "INTERNATIONAL NEWS", splitPrefix("INTERNATIONAL NEWS"))
    }

    @Test
    fun consecutiveSamePrefixShareACard() {
        val g = groupByPrefix(listOf("UK - A", "UK - B", "Other", "FR - C", "UK - D"))
        assertEquals(listOf("UK", null, "FR", "UK"), g.map { it.first })
        assertEquals(listOf("UK - A" to "A", "UK - B" to "B"), g[0].second)
    }

    @Test
    fun cardPositions() {
        val items = buildCards(listOf(null to listOf(1), "X" to listOf(2, 3, 4)))
        assertEquals(
            listOf(
                CardItem.Row(1, CardItem.Position.SINGLE),
                CardItem.Header("X"),
                CardItem.Row(2, CardItem.Position.TOP),
                CardItem.Row(3, CardItem.Position.MIDDLE),
                CardItem.Row(4, CardItem.Position.BOTTOM),
            ),
            items,
        )
    }
}
