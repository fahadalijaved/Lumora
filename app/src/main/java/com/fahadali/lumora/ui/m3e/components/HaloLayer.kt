package com.fahadali.lumora.ui.m3e.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.lumen.LumoraPrefs

/**
 * Light BEHIND a set of cards, the hero card's way (the owner, 2026-12-25: "The glow should be behind the cards like hero card.
 * Not above them"). Every card's light is painted first, on the box around them all, then the cards on top of it: a card
 * that paints its own halo as it is drawn (lumoraGlow) lights the card before it from the front. The cards stay plain and solid.
 */
@Stable
class HaloLayer {
    internal var host by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy())
    internal val cards = mutableStateMapOf<Any, Card>()

    internal class Card(val color: Color, val radius: Dp, val level: Float) {
        var at by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy())
    }
}

/** The box around the cards: their light is painted here. [shown] scales it all (a menu coming and going), read while drawing. */
@Composable
fun Modifier.haloLayer(layer: HaloLayer, reach: Dp = HaloReach, shown: () -> Float = { 1f }): Modifier {
    if (!LumoraPrefs.glow(LocalContext.current)) return this
    val paint = remember { android.graphics.Paint() }
    val dst = remember { android.graphics.RectF() }
    return onPlaced { layer.host = it }.drawBehind {
        val host = layer.host?.takeIf { it.isAttached } ?: return@drawBehind
        val all = shown().coerceIn(0f, 1f)
        if (all <= 0f) return@drawBehind
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            for (card in layer.cards.values) {
                val at = card.at?.takeIf { it.isAttached } ?: continue
                val w = at.size.width.toFloat()
                val h = at.size.height.toFloat()
                if (w <= 0f || h <= 0f) continue
                val o = host.localPositionOf(at, androidx.compose.ui.geometry.Offset.Zero)
                canvas.save()
                canvas.translate(o.x, o.y)
                drawLumoraHalo(canvas, w, h, minOf(card.radius.toPx(), h / 2), reach.toPx(), card.color.toArgb(), card.level * all, paint, dst)
                canvas.restore()
            }
        }
    }
}

/** This card's light in [layer]: [color], as strong as [level], round corners of [radius]. */
@Composable
fun Modifier.litFromBehind(layer: HaloLayer, key: Any, color: Color, radius: Dp, level: Float = HaloRest): Modifier {
    val card = remember(layer, key, color, radius, level) { HaloLayer.Card(color, radius, level).also { it.at = layer.cards[key]?.at } }
    DisposableEffect(layer, key, card) {
        layer.cards[key] = card
        onDispose { if (layer.cards[key] === card) layer.cards.remove(key) }
    }
    return onPlaced { card.at = it }
}

/** As far as the hero card's bloom. */
val HaloReach = 30.dp

/** The light of a card at rest, and of the one in use. */
const val HaloRest = 0.3f
const val HaloLit = 0.6f
