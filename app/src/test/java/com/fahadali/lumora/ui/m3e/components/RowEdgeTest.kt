package com.fahadali.lumora.ui.m3e.components

import org.junit.Assert.assertEquals
import org.junit.Test

class RowEdgeTest {
    @Test fun aPictureClearOfTheEdgesIsWhole() = assertEquals(0f to 300f, RowEdgeRules.left(300f, 300f, 0f, 0f))

    @Test fun itNarrowsAtTheSideThatLeaves() {
        assertEquals(120f to 300f, RowEdgeRules.left(300f, 300f, 120f, 0f))
        assertEquals(0f to 180f, RowEdgeRules.left(300f, 300f, 0f, 120f))
        assertEquals("wider than the row", 40f to 250f, RowEdgeRules.left(300f, 300f, 40f, 50f))
    }

    @Test fun outOfSightThereIsNothingLeft() {
        assertEquals(300f to 300f, RowEdgeRules.left(300f, 300f, 400f, 0f))
        assertEquals(0f to 0f, RowEdgeRules.left(300f, 300f, 0f, 400f))
    }

    @Test fun aRankedCardsNumeralLeavesFirst() {
        assertEquals(0f to 300f, RowEdgeRules.left(300f, 480f, 150f, 0f))
        assertEquals(20f to 300f, RowEdgeRules.left(300f, 480f, 200f, 0f))
        assertEquals(0f to 200f, RowEdgeRules.left(300f, 480f, 0f, 100f))
    }

    @Test fun theRatingIsGoneBeforeItIsCut() {
        assertEquals(1f, RowEdgeRules.words(300f, -20f, -200f), 0f)
        assertEquals(0.5f, RowEdgeRules.words(300f, 30f, -200f), 0.001f)
        assertEquals(0f, RowEdgeRules.words(300f, -200f, 60f), 0.001f)
    }
}
