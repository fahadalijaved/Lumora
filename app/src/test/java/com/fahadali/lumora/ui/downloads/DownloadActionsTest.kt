package com.fahadali.lumora.ui.downloads

import com.fahadali.lumora.data.download.DownloadItem.State
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadActionsTest {
    @Test fun onlyApplicableActionsAreOffered() {
        assertEquals(setOf(State.QUEUED, State.RUNNING), State.entries.filter { it.canPause }.toSet())
        assertEquals(setOf(State.PAUSED, State.FAILED), State.entries.filter { it.canResume }.toSet())
    }
}
