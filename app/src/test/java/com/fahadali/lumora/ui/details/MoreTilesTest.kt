package com.fahadali.lumora.ui.details

import com.fahadali.lumora.data.db.ChannelEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** More like this begins with the film's own other parts (the owner, 2026-12-27, on Scary Movie and American Pie). */
class MoreTilesTest {
    private fun tile(name: String) = PosterTile(ChannelEntity(playlistId = 1, position = 0, name = name, groupTitle = "", url = name), null, null, false)
    private fun names(l: List<PosterTile>?) = l?.map { it.row.name }
    private val parts = listOf("American Pie 2", "American Wedding").map(::tile)

    @Test fun itsOwnPartsComeFirstAndOnlyOnce() {
        val like = RelatedView.Shown(listOf("Superbad", "American Pie 2", "EuroTrip").map(::tile))
        assertEquals(listOf("American Pie 2", "American Wedding", "Superbad", "EuroTrip"), names(moreTiles(parts, like)))
        assertEquals(listOf("Superbad", "American Pie 2", "EuroTrip"), names(moreTiles(emptyList(), like)))
    }

    @Test fun thePartsAloneAreEnoughWhenNothingElseIsFound() {
        assertEquals(names(parts), names(moreTiles(parts, RelatedView.Empty)))
        assertEquals(names(parts), names(moreTiles(parts, RelatedView.Failed(retry = true))))
        assertNull(moreTiles(parts, RelatedView.Loading))
        assertNull(moreTiles(emptyList(), RelatedView.Empty))
    }
}
