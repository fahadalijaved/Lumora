@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import android.graphics.Matrix
import android.graphics.Path
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.graphics.Shape
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.fahadali.lumora.ui.m3e.components.MorphShape

/**
 * The shapes a profile's picture can have: Material 3 Expressive's own (2026-12-23, the owner: "should have been M3E like + glow", "we pick
 * the shapes ourselves too"). The order is what is stored: add at the end, never in between.
 */
object ProfileShapes {
    val ALL: List<RoundedPolygon> by lazy {
        listOf(
            MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Cookie6Sided,
            MaterialShapes.Flower, MaterialShapes.Gem, MaterialShapes.Cookie4Sided, MaterialShapes.SoftBurst,
            MaterialShapes.Pentagon, MaterialShapes.Clover8Leaf, MaterialShapes.Circle, MaterialShapes.Square,
        )
    }
    const val COUNT = 12
    const val CIRCLE = 10

    private val toCircle = arrayOfNulls<Morph>(COUNT)

    private fun morph(i: Int): Morph = i.coerceIn(0, COUNT - 1).let { k -> toCircle[k] ?: Morph(ALL[k], MaterialShapes.Circle).also { toCircle[k] = it } }

    /** Shape [i] on a 100 x 100 grid, [press] of the way to a circle (a finger on it). Main thread. */
    fun path(i: Int, press: Float = 0f): Path = morph(i).toPath(press.coerceIn(0f, 1f), Path()).apply { transform(Matrix().apply { setScale(100f, 100f) }) }

    /** The same for Compose, to cut something to it. */
    fun shape(i: Int, press: Float = 0f): Shape = MorphShape(morph(i), press.coerceIn(0f, 1f))
}
