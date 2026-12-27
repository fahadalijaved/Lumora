package com.fahadali.lumora.ui.settings

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The offer came up in the moment between two start screens, over "Who's watching?" (2026-12-27). */
class UpdateOfferTest {
    @Test fun itWaitsUntilThePageStaysFree() = runBlocking {
        // Covered, open for a moment, covered again, then Home for good.
        val looks = listOf(false, false, true, true, true, false, false) + List(20) { true }
        var asked = 0
        UpdateOffer.settled(everyMs = 1) { looks[asked++] }
        assertEquals("a gap between two screens isn't Home", 7 + 5, asked)
    }
}
