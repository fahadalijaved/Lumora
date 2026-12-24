@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.player.cards

import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.Icons
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.player.PostPlayCard
import com.fahadali.lumora.player.PostPlayLayout
import com.fahadali.lumora.player.panelContainerColor
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.data.taste.Rating
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.LumoraPlaceholder
import com.fahadali.lumora.ui.m3e.components.LumoraPosterTile
import com.fahadali.lumora.ui.m3e.components.LumoraTileSlot
import com.fahadali.lumora.ui.m3e.components.lumoraGlow

/** What the post-play card ([PostPlayCard]) shows, as Compose state, written from the player's calls. */
@Stable
internal class PostPlayUi {
    /** "Because you watched [name]", and [note] under it ("S1 · E5 comes out Mon 26 Oct"; null: none). */
    var name by mutableStateOf("")
    var note by mutableStateOf<String?>(null)

    /** The picks are on their way: the tiles' loading slots. */
    var loading by mutableStateOf(false)
    var picks by mutableStateOf<List<PostPlayCard.Pick>>(emptyList(), referentialEqualityPolicy())

    /** There are posters (or there will be): the row shows. */
    var hasPosters by mutableStateOf(true)

    /** The card's width and a poster's (dp), from fit(). */
    var cardDp by mutableFloatStateOf(PostPlayLayout.MIN_CARD_DP)
    var tileDp by mutableFloatStateOf(DEFAULT_TILE_DP)

    /** The title's glow (setPalette); unspecified: the page's. */
    var glow by mutableStateOf(Color.Unspecified)

    /** What the user said of it. */
    var rating by mutableStateOf<Rating?>(null)

    val shown = MutableTransitionState(false)
    var instantExit by mutableStateOf(false)

    companion object {
        const val DEFAULT_TILE_DP = 80f
    }
}

/**
 * Post-play in Material 3 Expressive: an M3 surface in the panels' dark scheme with "Because you
 * watched <Title>" (and when the next episode comes out), × (a tonal icon button), six related
 * posters (the kit's poster tile, its rating and the profile's watched tick on a line under it; Lumora's glow in each title's
 * own colour when pressed or focused, the press ripple and squish) and "Back to details" (a filled
 * M3E button with the main action's halo). While the picks are on their way the tiles are the kit's
 * loading slots. Nothing autoplays: a poster opens its title's page ([onPick] gets where it is, for
 * the zoom-out). The sizes are [PostPlayLayout]'s, so fit() knows what it fits.
 */
@Composable
internal fun PostPlayCardContent(
    ui: PostPlayUi,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onPick: (Int, LayoutCoordinates?) -> Unit,
    onExited: () -> Unit,
    onRate: (Rating?) -> Unit,
) {
    LaunchedEffect(Unit) {
        snapshotFlow { !ui.shown.targetState && !ui.shown.currentState && ui.shown.isIdle }.collect { done ->
            if (done) onExited()
        }
    }
    val motion = MaterialTheme.motionScheme
    val density = LocalDensity.current
    val rise = with(density) { RISE.roundToPx() }
    val sink = with(density) { SINK.roundToPx() }
    AnimatedVisibility(
        visibleState = ui.shown,
        enter = fadeIn(motion.defaultEffectsSpec()) + slideInVertically(motion.defaultSpatialSpec()) { rise },
        exit = if (ui.instantExit) ExitTransition.None
        else fadeOut(motion.fastEffectsSpec()) + slideOutVertically(motion.fastSpatialSpec()) { sink },
    ) {
        PostPlayBody(ui, onBack, onClose, onPick, onRate)
    }
}

@Composable
private fun PostPlayBody(ui: PostPlayUi, onBack: () -> Unit, onClose: () -> Unit, onPick: (Int, LayoutCoordinates?) -> Unit, onRate: (Rating?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val note = ui.note
    // A plain surface swallows taps: they never bring the controls up through the card.
    Surface(
        modifier = Modifier.width(ui.cardDp.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = panelContainerColor(),
        contentColor = cs.onSurface,
    ) {
        Column(
            Modifier.padding(
                start = PostPlayLayout.PAD_DP.dp,
                top = PostPlayLayout.TOP_PAD_DP.dp,
                end = PostPlayLayout.PAD_DP.dp,
                bottom = PostPlayLayout.PAD_DP.dp,
            ),
        ) {
            // At least the header's height (fit() counts it), taller only with a larger font: never clipped.
            val header = PostPlayLayout.HEADER_DP + if (note != null) PostPlayLayout.NOTE_DP else 0f
            Row(Modifier.fillMaxWidth().heightIn(min = header.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.r2p_because_you_watched),
                        style = MaterialTheme.typography.labelLarge,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        ui.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (note != null) {
                        Text(
                            note,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // While the picks are on their way, M3E's loading indicator says so in the header
                // (never over the six slots: their middle is a seam), beside the main action.
                if (ui.hasPosters && ui.loading) {
                    Spacer(Modifier.width(8.dp))
                    LumoraLoading(contained = false, size = LOADING_DP)
                }
                // With posters, the main action sits in the header beside x: the posters close the
                // card with nothing loose under them (a lone button left an empty band at the foot).
                if (ui.hasPosters) {
                    Spacer(Modifier.width(12.dp))
                    BackToDetails(ui, onBack, Modifier)
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalIconButton(
                    onClick = {
                        Motion.tick(view)
                        onClose()
                    },
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(BUTTON_H),
                ) {
                    Icon(LumoraIcons.close, contentDescription = stringResource(R.string.r2p_post_play_close))
                }
            }
            HowWasIt(ui.rating, said = ui.hasPosters, onRate)
            if (ui.hasPosters) {
                Posters(ui, onPick)
            } else {
                // No posters (no room, no picks): the small card, its action under the header.
                BackToDetails(ui, onBack, Modifier.padding(top = PostPlayLayout.ROW_BOTTOM_DP.dp))
            }
        }
    }
}

/**
 * "How was it?" and its three answers; the one given is [said] after them (the small card has no room), and a second tap
 * takes it back. The question stays: with the answer in its place the buttons moved under the finger.
 */
@Composable
private fun HowWasIt(rating: Rating?, said: Boolean, onRate: (Rating?) -> Unit) {
    val view = LocalView.current
    val answers = listOf(
        Triple(Rating.LOVED, Icons.Rounded.Favorite, R.string.rate_loved),
        Triple(Rating.FINE, Icons.Rounded.ThumbUp, R.string.rate_fine),
        Triple(Rating.NOT_FOR_ME, Icons.Rounded.ThumbDown, R.string.not_for_me),
    )
    Row(Modifier.fillMaxWidth().height(PostPlayLayout.RATE_DP.dp).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.rate_how),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(12.dp))
        answers.forEach { (r, icon, label) ->
            FilledTonalIconToggleButton(
                checked = rating == r,
                onCheckedChange = {
                    Motion.tick(view)
                    onRate(if (it) r else null)
                },
                shapes = IconButtonDefaults.toggleableShapes(),
                modifier = Modifier.padding(end = 8.dp).size(BUTTON_H),
            ) {
                Icon(icon, contentDescription = stringResource(label), modifier = Modifier.size(20.dp))
            }
        }
        val answer = answers.firstOrNull { it.first == rating }?.third
        if (said && answer != null) {
            Text(
                stringResource(answer),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** The six posters, or their loading slots while the picks are on their way. */
@Composable
private fun Posters(ui: PostPlayUi, onPick: (Int, LayoutCoordinates?) -> Unit) {
    // Whole pixels (tiles and gaps): six of them never overflow the card and squeeze the last one.
    val tile = floorWidth(ui.tileDp.dp)
    val gap = floorWidth(PostPlayLayout.GAP_DP.dp)
    // One picture height for the slots and the posters (the tile's 2:3), so the card is as tall
    // loading as loaded to the pixel (the slot's aspect ratio and the poster's height rounded apart).
    val picture = floorWidth(tile * 1.5f)
    // Where each poster is (the zoom-out starts from it); written on layout, read on a tap.
    val at = remember { arrayOfNulls<LayoutCoordinates>(PostPlayLayout.PICKS) }
    if (ui.loading) {
        // The tiles' pulsing slots where the posters will be, each with its rating line's pulsing
        // pill in PickLine's band (no empty band at the foot), and the header's loading indicator.
        // No indicator over the slots: the six tiles' middle is always a seam, and it sat half on
        // two slots. The band keeps PickLine's height, so the card is as tall loading as loaded
        // and doesn't jump when the posters arrive.
        Row(
            Modifier.padding(top = PostPlayLayout.ROW_TOP_DP.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            repeat(PostPlayLayout.PICKS) {
                Column(Modifier.width(tile)) {
                    LumoraTileSlot(Modifier.fillMaxWidth(), lines = 0, pulse = true, pictureHeight = picture)
                    Box(
                        Modifier.fillMaxWidth().height(PostPlayLayout.LABEL_DP.dp).padding(horizontal = 2.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        LumoraPlaceholder(Modifier.fillMaxWidth(RATING_SLOT_SHARE).height(10.dp), CircleShape, pulse = true)
                    }
                }
            }
        }
        return
    }
    Row(
        Modifier.padding(top = PostPlayLayout.ROW_TOP_DP.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        run { // The posters.
            ui.picks.take(PostPlayLayout.PICKS).forEachIndexed { i, p ->
                key(p.key, i) {
                    Column(Modifier.width(tile)) {
                        LumoraPosterTile(
                            name = p.name,
                            poster = p.poster,
                            onClick = { onPick(i, at[i]) },
                            onLongClick = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { at[i] = it },
                            // Lit in ITS title's colour (read from the poster in Coil's cache when it first lights).
                            glowKey = PaletteStore.keyFor(p.key),
                            // The rating and the tick go UNDER the poster (PickLine): on it they
                            // covered the title a poster prints at its top or its foot.
                            // A poster, never more: decoded at the largest a tile gets (no reload on a refit).
                            decodeWidth = PostPlayLayout.MAX_TILE_DP.dp,
                            pictureHeight = picture,
                            squish = true,
                            description = p.name,
                            // Lit softly at rest, as the episode stills and Back to details are:
                            // the player's cards are all Lumora light, never flat posters.
                            glowRest = POSTER_GLOW_REST,
                        )
                        PickLine(p.rating, p.watched)
                    }
                }
            }
        }
    }
}

/**
 * Under a poster ([PostPlayLayout.LABEL_DP] tall, always, so every tile is one height): its rating
 * ("★ 8.3") at the start and the profile's watched tick right after it, off the poster's art.
 */
@Composable
private fun PickLine(rating: String?, watched: Boolean) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(PostPlayLayout.LABEL_DP.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The rating is IMDb's (the meta's imdbRating): its star in IMDb's own yellow before the
        // number (DESIGN_ONE_SYSTEM 2: the IMDb mark is the one coloured meta).
        if (!rating.isNullOrBlank()) {
            Icon(
                Icons.Rounded.Star,
                contentDescription = stringResource(R.string.w3pb_imdb_rating),
                tint = IMDB_YELLOW,
                modifier = Modifier.padding(end = 3.dp).size(14.dp),
            )
        }
        // The tick sits right after the rating (one "★ 8.3 ✓" group), never loose at the far end.
        Text(
            rating.orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (watched) {
            if (!rating.isNullOrBlank()) Spacer(Modifier.width(4.dp))
            Icon(
                LumoraIcons.check,
                contentDescription = stringResource(R.string.watched),
                tint = cs.primary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** IMDb's yellow: its star before an IMDb rating. */
private val IMDB_YELLOW = Color(0xFFF5C518)

/** "Back to details": the card's one main action, a filled M3E button with the halo at rest. */
@Composable
private fun BackToDetails(ui: PostPlayUi, onBack: () -> Unit, modifier: Modifier) {
    val view = LocalView.current
    val h = haloSafeHeight(PostPlayLayout.BUTTON_DP.dp)
    val shapes = ButtonDefaults.shapes()
    val press = remember { MutableInteractionSource() }
    Button(
        onClick = {
            Motion.confirm(view)
            onBack()
        },
        shapes = shapes,
        // The halo before the height: it lies around the 40dp pill, not the 48dp touch target.
        modifier = modifier
            .lumoraGlow(
                shapes.shape, press, color = ui.glow,
                rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false,
            )
            .height(h),
        contentPadding = ButtonDefaults.contentPaddingFor(BUTTON_H, hasStartIcon = true),
        interactionSource = press,
    ) {
        Icon(LumoraIcons.info, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(BUTTON_H)))
        Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(BUTTON_H)))
        Text(
            stringResource(R.string.r2p_back_to_details),
            style = ButtonDefaults.textStyleFor(BUTTON_H),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "Back to details" and ×: M3E's small buttons. */
private val BUTTON_H = PostPlayLayout.BUTTON_DP.dp

/** The header's loading indicator while the picks are on their way. */
private val LOADING_DP = 32.dp

/** A loading slot's rating-line pill: this share of the tile's width ("★ 8.3"). */
private const val RATING_SLOT_SHARE = 0.55f

/** The posters' halo at rest (a share of it): lit in their own colours, softer than the main action. */
private const val POSTER_GLOW_REST = 0.45f

/** The card rises this far as it comes, and sinks this far as it goes. */
private val RISE = 16.dp
private val SINK = 12.dp
