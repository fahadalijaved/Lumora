package com.fahadali.lumora.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvRestRulesTest {
    @Test fun theWordsNeverStandStill() {
        for (i in 0..20) assertNotEquals(TvRestRules.shift(i), TvRestRules.shift(i + 1))
        assertEquals(0 to 0, TvRestRules.shift(0))
    }

    @Test fun theyStayInTheirCorner() {
        for (i in 0..20) TvRestRules.shift(i).let { (x, y) -> assertTrue(x in -20..20 && y in 0..40) }
    }
}
