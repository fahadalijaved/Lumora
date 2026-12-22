@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.m3e.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A page with nothing to show (no playlists yet, no match, offline, an error): the icon in an M3E
 * cookie shape on primaryContainer, the title in titleLarge, a line of help in bodyMedium and, when
 * there is one, the way out as one M3E Button ([action]) with an optional TextButton under it
 * ([secondary]: "Try again" beside "Open settings"). At most 360dp wide; the caller centres it.
 *
 * Every page's empty, error and offline state is this one (pages use the kit, no private copies);
 * the icon comes from [LumoraIcons] where one fits (empty, error, offline, search). A state that
 * lives in a card of its own (the player's error card) is built from the same two pieces, the
 * cookie ([LumoraStateBadge]) and the haloed way out ([LumoraStateAction]), so the two read as one.
 *
 * Lumora light: it always carries a light, in the PAGE's own scheme (its primary): the title's
 * colours under a title's scheme, the page's no-art accent otherwise. It never picks a hue of its
 * own: a private warm fallback here made the error badge and button orange beside the page's beige
 * chips and Install buttons (round 2 critics, Explore / Discover). A page that wants Lumora's warm
 * light with no art ([LUMORA_LIGHT_SEED]) wraps its accents AND this state in that one theme.
 * Behind the cookie lies one soft, still pool of that light (a radial gradient drawn once: no
 * animation, nothing per frame).
 */
@Composable
fun LumoraEmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    action: Pair<String, () -> Unit>? = null,
    secondary: Pair<String, () -> Unit>? = null,
) {
    EmptyStateBody(icon, title, modifier, body, action, secondary)
}

/**
 * Lumora's own light for pages with no title colour: a warm lamp amber (never One UI blue / purple).
 * THE one no-title amber: the list pages and dialogs (LumoraLightTheme) and the start screens
 * (chooser, "Who's watching?", the curtain: LumoraBrand.Seed) all seed from it, so the accent never
 * shifts from one to the next.
 */
const val LUMORA_LIGHT_SEED = 0xFFE3A257.toInt()

@Composable
private fun EmptyStateBody(
    icon: ImageVector,
    title: String,
    modifier: Modifier,
    body: String?,
    action: Pair<String, () -> Unit>?,
    secondary: Pair<String, () -> Unit>?,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.widthIn(max = 360.dp).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LumoraStateBadge(icon)
        Spacer(Modifier.height(24.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = cs.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        if (body != null) {
            Spacer(Modifier.height(8.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            LumoraStateAction(action.first, action.second)
        }
        if (secondary != null) {
            Spacer(Modifier.height(if (action != null) 4.dp else 16.dp))
            TextButton(onClick = secondary.second, shapes = ButtonDefaults.shapes()) {
                Text(secondary.first)
            }
        }
    }
}

/**
 * The state's mark, [LumoraEmptyState]'s and every other state's in the same language (the
 * player's error card): [icon] in the M3E cookie on primaryContainer, over one soft, still pool of
 * the page's light (its primary: a radial gradient drawn once, past the cookie's edge, never
 * clipped by it; no animation, nothing per frame). [size]: the cookie (96dp on a page, smaller in a
 * card), the glyph 5/12 of it. [poolReach]: how far the light reaches, times the cookie's size (a
 * card that clips keeps it inside itself).
 */
@Composable
fun LumoraStateBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = StateBadgeSize,
    poolReach: Float = LIGHT_POOL,
) {
    val cs = MaterialTheme.colorScheme
    // On a light page the primary is a dark colour: its "light" was a smudge. The container glows there.
    val light = statePoolColor(cs)
    val much = if (light == cs.primary) 1f else LIGHT_PAGE_POOL
    Box(
        modifier
            .size(size)
            // The pool of light behind the cookie, past its edge (drawn, never clipped).
            .drawBehind {
                val r = this.size.minDimension * poolReach
                drawCircle(
                    Brush.radialGradient(
                        0f to light.copy(alpha = 0.34f * much),
                        0.45f to light.copy(alpha = 0.12f * much),
                        1f to Color.Transparent,
                        center = center,
                        radius = r,
                    ),
                    radius = r,
                )
            }
            .clip(MaterialShapes.Cookie9Sided.toShape()).background(cs.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(size * 5 / 12), tint = cs.onPrimaryContainer)
    }
}

/** The colour of the light behind a state's mark: the scheme's accent, or on a light page its bright container. */
internal fun statePoolColor(cs: androidx.compose.material3.ColorScheme): Color =
    if (cs.surface.luminance() > 0.5f) cs.primaryContainer else cs.primary

private const val LIGHT_PAGE_POOL = 2.6f

/**
 * A state's way out, its main action ([LumoraEmptyState]'s, the player's error card's): an M3E
 * Button in the scheme's primary with Lumora's halo at rest in the state's own light
 * (docs/M3E_MIGRATION.md "Main actions get the halo"), brighter pressed. In a HaloTarget so the
 * halo hugs the visible pill, not the touch box around it. [compact] false: the page state's Medium
 * button (56dp, titleMedium); true: a 48dp button with the stock label (a card's, beside a tonal
 * second choice of the same height). [fill]: as wide as [modifier] makes its box.
 */
@Composable
fun LumoraStateAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    fill: Boolean = false,
) {
    val light = MaterialTheme.colorScheme.primary
    val shapes = ButtonDefaults.shapes()
    val press = remember { MutableInteractionSource() }
    HaloTarget(modifier) {
        Button(
            onClick = onClick,
            shapes = shapes,
            interactionSource = press,
            modifier = Modifier
                .then(if (fill) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = if (compact) CompactActionHeight else ButtonDefaults.MediumContainerHeight)
                .lumoraGlow(
                    shapes.shape, press, color = light,
                    rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false,
                ),
            contentPadding = if (compact) ButtonDefaults.ContentPadding else ButtonDefaults.MediumContentPadding,
        ) {
            if (compact) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** A page state's cookie ([LumoraStateBadge]). */
private val StateBadgeSize = 96.dp

/** [LumoraStateAction]'s compact height: the touch height, the same as a tonal second choice beside it. */
private val CompactActionHeight = 48.dp

/** How far the light behind the cookie reaches: this many times the cookie's size. */
private const val LIGHT_POOL = 1.6f

/**
 * The same state for a part of a page (a Home row that failed to load): one tonal M3E card in the
 * part's place, the icon in a small cookie on primaryContainer, [title] in titleMedium over [body],
 * and the way out as one M3E Button in the scheme's primary (the page's own Play colour, never a
 * colour of its own). No ghost tiles under it and no floating pill: it reads as an error state, not
 * a loader with a toast over it. Fills the width it is given; the caller centres it in the part.
 */
@Composable
fun LumoraInlineError(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    action: Pair<String, () -> Unit>? = null,
) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = cs.surfaceContainer,
        contentColor = cs.onSurface,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)) {
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = cs.onPrimaryContainer)
                }
                Spacer(Modifier.size(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (body != null) {
                        Text(body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 2)
                    }
                }
            }
            if (action != null) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = action.second,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.align(Alignment.End).heightIn(min = 40.dp),
                ) {
                    Text(action.first, maxLines = 1)
                }
            }
        }
    }
}
