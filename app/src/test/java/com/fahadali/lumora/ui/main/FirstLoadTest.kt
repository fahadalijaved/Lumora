package com.fahadali.lumora.ui.main

import com.fahadali.lumora.data.db.PlaylistEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstLoadTest {
    private val p = PlaylistEntity(name = "Me", source = "https://example.com/list.m3u")

    @Test fun onlyALoadThatWasCutShortStartsAgain() {
        assertTrue(FirstLoad.cutShort(p))
        assertFalse("loaded before", FirstLoad.cutShort(p.copy(updatedAt = 1_766_000_000_000L)))
        assertFalse("a wrong password isn't tried again at every start", FirstLoad.cutShort(p.copy(lastError = "401")))
    }
}
