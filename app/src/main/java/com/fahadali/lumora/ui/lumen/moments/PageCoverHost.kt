package com.fahadali.lumora.ui.lumen.moments

/**
 * An activity whose page can be covered by a full-screen overlay of its own (MainActivity: the
 * IPTV / Stremio question, "Who's watching?", the loading curtain). Work that only matters for a
 * page the user can see (the trailer WebView's warm-up) waits while [pageCovered].
 */
interface PageCoverHost {
    val pageCovered: Boolean
}
