package com.fahadali.lumora.player.cast

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the Cast remote looks for the title's palette (PaletteStore.cached only). */
class CastPaletteKeysTest {
    @Test fun aChannelIsItsOwnKey() =
        assertEquals(listOf("http://gold.example.com/live/a/b/1001.ts"), CastPaletteKeys.candidates("http://gold.example.com/live/a/b/1001.ts", null))

    @Test fun aMetaHubPosterNamesTheStremioTitle() = assertEquals(
        listOf(
            "https://cdn.example.com/shawshank.mkv",
            "movie:tt0111161",
            "series:tt0111161",
            "https://images.metahub.space/poster/medium/tt0111161/img",
        ),
        CastPaletteKeys.candidates("https://cdn.example.com/shawshank.mkv", "https://images.metahub.space/poster/medium/tt0111161/img"),
    )

    @Test fun anOtherPictureIsOnlyItself() = assertEquals(
        listOf("https://cdn.example.com/a.mp4", "https://img.example.com/logo.png"),
        CastPaletteKeys.candidates("https://cdn.example.com/a.mp4", "https://img.example.com/logo.png"),
    )

    @Test fun nothingKnown() = assertEquals(emptyList<String>(), CastPaletteKeys.candidates(null, " "))
}
