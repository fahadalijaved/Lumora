package com.fahadali.lumora.tv

import com.fahadali.lumora.data.db.GroupCount
import org.junit.Assert.assertEquals
import org.junit.Test

class TvGroupRulesTest {
    private val all = listOf("News", "Sports", "Kids", "Radio").map { GroupCount(it, 1) }

    @Test fun pinnedFirstInTheirOrder() =
        assertEquals(listOf("Kids", "News", "Sports", "Radio"), TvGroupRules.order(all, listOf("Kids", "Gone", "News")).map { it.name })

    @Test fun oneStepAndNotOffTheEnd() {
        assertEquals(listOf("b", "a", "c"), TvGroupRules.moved(listOf("a", "b", "c"), 1, -1))
        assertEquals(listOf("a", "c", "b"), TvGroupRules.moved(listOf("a", "b", "c"), 1, 1))
        assertEquals(listOf("a", "b"), TvGroupRules.moved(listOf("a", "b"), 1, 1))
    }
}
