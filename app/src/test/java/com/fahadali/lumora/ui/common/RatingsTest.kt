package com.fahadali.lumora.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RatingsTest {
    @Test
    fun formatsProviderRatings() {
        assertEquals("★ 8.5", ratingLabel("8.533"))
        assertEquals("★ 7", ratingLabel("7"))
        assertEquals("★ 7", ratingLabel("6.98"))
        assertEquals("★ 6.8", ratingLabel("6,8"))
        assertNull(ratingLabel("0.0"))
        assertNull(ratingLabel("N/A"))
        assertNull(ratingLabel(null))
    }
}
