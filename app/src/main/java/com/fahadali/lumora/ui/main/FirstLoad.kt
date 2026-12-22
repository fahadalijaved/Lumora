package com.fahadali.lumora.ui.main

import com.fahadali.lumora.data.db.PlaylistEntity

/** A source's first load ("Setting up…"). */
internal object FirstLoad {
    /** It never finished and never failed: the app was closed in the middle. (A failed one says why, and waits for the user.) */
    fun cutShort(p: PlaylistEntity): Boolean = p.updatedAt == 0L && p.lastError == null
}
