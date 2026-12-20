@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

/**
 * The window after the splash: watch IPTV (playlists / Xtream) or Stremio addons. A full-screen
 * Material 3 Expressive page ([ChooserPage]) with two large cards; "Don't ask again" turns it off
 * (Settings can turn it back on). An overlay over MainActivity's page (a ComposeView in the content
 * frame), up from [show] until a card is picked.
 */
class SourceChooser(
    private val activity: MainActivity,
    private val onPick: (stremio: Boolean, remember: Boolean) -> Unit,
) {
    private val d = activity.resources.displayMetrics.density
    private var root: FrameLayout? = null

    val isShowing get() = root != null

    /** [animate] false: put back after a fold (it was already on screen). */
    fun show(animate: Boolean = true) {
        if (root != null) return
        // Page-coloured, so the status bar keeps the page's own icons (a hero page leaves them white).
        if (activity.isEdgeReady) activity.edge.pushOverlay()
        val insets = ChooserInsets()
        val compose = ComposeView(activity).apply {
            // A fixed id: "Don't ask again" comes back as it was after a fold.
            id = R.id.m3p_chooser_compose
            setContent { ChooserThemed(animate, insets, ::pick) }
        }
        val page = FrameLayout(activity).apply {
            // The page's deep colour under the Compose field (it paints over it at once).
            setBackgroundColor(ContextCompat.getColor(activity, R.color.lumora_page_deep))
            isClickable = true // eats touches meant for the page underneath
            elevation = 100 * d
            addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        ViewCompat.setOnApplyWindowInsetsListener(page) { _, w ->
            val bars = w.getInsets(WindowInsetsCompat.Type.systemBars())
            insets.top = bars.top
            insets.bottom = bars.bottom
            w
        }
        activity.findViewById<FrameLayout>(android.R.id.content)
            .addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ViewCompat.requestApplyInsets(page)
        root = page
        com.fahadali.lumora.ui.common.FocusRing.trap(page)
    }

    private fun pick(stremio: Boolean, remember: Boolean) {
        val page = root ?: return
        root = null
        if (activity.isEdgeReady) activity.edge.popOverlay()
        com.fahadali.lumora.ui.common.FocusRing.release(page)
        page.animate().alpha(0f).setDuration(200).withEndAction { (page.parent as? ViewGroup)?.removeView(page) }.start()
        onPick(stremio, remember)
    }
}

/** The system bars (px), from the page's insets. */
internal class ChooserInsets {
    var top by mutableIntStateOf(0)
    var bottom by mutableIntStateOf(0)
}

/**
 * The chooser's theme and light, as "Who's watching?" has them: Lumora's own amber seed with its
 * warm light ([LumoraStartTheme]), never a title's palette. The page is never
 * the mark's blue / magenta (round 1: a flat grey page with a blue and a magenta badge), and neither
 * are the two source badges: both are dark tonal shapes in two of the scheme's hues ([SourceBadge]).
 */
@Composable
private fun ChooserThemed(animate: Boolean, insets: ChooserInsets, onPick: (stremio: Boolean, remember: Boolean) -> Unit) {
    // The same colours as the picker after it and the curtain after that (one start look):
    // Lumora's own amber, never the title left in the LumenHost (round 2 critics, 2026-11-02).
    LumoraStartTheme { light -> ChooserPage(animate, insets, light, onPick) }
}


/**
 * The question itself: the app's mark, "Welcome to Lumora", the line under it, the two sources as
 * large cards (a tonal cookie with the source's glyph, the name, what it is, a chevron), "Don't ask
 * again" and the privacy note. One column, at most 520dp, in the middle; it scrolls on the cover
 * screen. Each part rises in after the one before ([animate]).
 */
@Composable
private fun ChooserPage(animate: Boolean, insets: ChooserInsets, light: StartLight, onPick: (stremio: Boolean, remember: Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    var dontAsk by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf(false) }
    val pick = { stremio: Boolean ->
        // One pick (a second tap during the fade would switch twice).
        if (!picked) {
            picked = true
            onPick(stremio, dontAsk)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            // Lumora light: the breathing field at rest (a pool of the light behind the mark, a
            // warmer one low on the other side), drawn once with the page: no per-frame work.
            .lumoraStartLight(light.base, light.glow, light.low),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .padding(top = with(density) { insets.top.toDp() }, bottom = with(density) { insets.bottom.toDp() }),
        ) {
            val minHeight = maxHeight
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = minHeight)
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Rise(0, animate) { AppMark() }
                    Rise(1, animate) {
                        Text(
                            stringResource(R.string.chooser_welcome),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 20.dp).semantics { heading() },
                        )
                    }
                    Rise(2, animate) {
                        Text(
                            stringResource(R.string.chooser_title),
                            style = MaterialTheme.typography.bodyLarge,
                            color = cs.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 28.dp),
                        )
                    }
                    Rise(3, animate) {
                        SourceCard(
                            R.drawable.ic_source_iptv, R.string.chooser_iptv, R.string.chooser_iptv_summary,
                            light, stremio = false, MaterialShapes.Cookie9Sided.toShape(),
                        ) { pick(false) }
                    }
                    Rise(4, animate) {
                        SourceCard(
                            R.drawable.ic_source_stremio, R.string.chooser_stremio, R.string.chooser_stremio_summary,
                            light, stremio = true, MaterialShapes.Sunny.toShape(),
                        ) { pick(true) }
                    }
                    Rise(5, animate) {
                        // A plain M3 checkbox row (round 3: a checkbox inside its own pill was no
                        // M3 component). The whole row toggles; 48dp tall, the label beside the box.
                        Row(
                            Modifier
                                .padding(top = 4.dp)
                                .heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .toggleable(value = dontAsk, role = Role.Checkbox) { dontAsk = it }
                                .padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = dontAsk,
                                onCheckedChange = null,
                                modifier = Modifier.padding(12.dp),
                            )
                            Text(
                                stringResource(R.string.chooser_remember),
                                style = MaterialTheme.typography.bodyLarge,
                                color = cs.onSurface,
                            )
                        }
                    }
                    Rise(6, animate) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 20.dp, start = 8.dp, end = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.padding(top = 1.dp, end = 8.dp).size(16.dp),
                            )
                            Text(
                                stringResource(R.string.chooser_privacy_stored),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The app's mark: Lumora's two plays in the scheme's colours, with the title's light as its halo. */
@Composable
private fun AppMark() {
    LumoraMark(84.dp, RoundedCornerShape(14.dp), glow = LocalLumoraGlow.current)
}

/**
 * A source: a large M3E tonal card with its badge, its name, what it holds, and a chevron.
 * W4-FIRSTRUN (the owner: "both first-launch icons are blue") wanted the two badges told apart; they
 * are, by shape ([badgeShape]: IPTV's Cookie9Sided, the kit's empty-state cookie; Stremio's Sunny),
 * glyph and hue: [SourceBadge] makes both the same dark tonal way from the scheme (IPTV the primary
 * hue, Stremio the tertiary one, kept at least 60 degrees apart), each with a light glyph and a
 * tone-80 rim as its edge. The card is the scheme's surfaceContainerHigh, like every other tonal
 * card (a lerp toward the start light's low pool came out a light, muddy brown), and Lumora light
 * sits on it at rest (a soft halo, brighter with a rim under the finger), like the profile tiles and
 * the sheet's selected row. The badge squishes a little under the finger.
 */
@Composable
private fun SourceCard(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    @StringRes summary: Int,
    light: StartLight,
    stremio: Boolean,
    badgeShape: Shape,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val shape = MaterialTheme.shapes.extraLarge
    val container = sourceCardColor(cs)
    val badge = SourceBadge.of(cs, stremio)
    // A subtle squish on the badge while the card is pressed (the card's own press).
    val pressed by press.collectIsPressedAsState()
    val squish by animateFloatAsState(
        if (pressed) BADGE_SQUISH else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "badgeSquish",
    )
    Card(
        onClick = onClick,
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = cs.onSurface),
        elevation = CardDefaults.cardElevation(),
        interactionSource = press,
        modifier = Modifier
            .padding(bottom = 12.dp)
            .fillMaxWidth()
            .lumoraGlow(shape, press, color = light.glow, rest = CARD_REST, halo = LumoraGlowDefaults.Halo),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(56.dp)
                    .graphicsLayer {
                        scaleX = squish
                        scaleY = squish
                    }
                    .clip(badgeShape)
                    .background(badge.container)
                    // The rim is the badge's edge: a tone-30 fill on a dark card is ~1:1.
                    .border(BADGE_RIM, badge.rim, badgeShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), contentDescription = null, tint = badge.onContainer, modifier = Modifier.size(30.dp))
            }
            Column(Modifier.weight(1f).padding(start = 18.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                Text(
                    stringResource(summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp).size(24.dp),
            )
        }
    }
}

/** A source card's fill: the scheme's surfaceContainerHigh, as the app's other tonal cards. */
internal fun sourceCardColor(cs: ColorScheme): Color = cs.surfaceContainerHigh

/**
 * A source badge's colours (W4-FIRSTRUN, the owner: "both first-launch icons are blue / look alike").
 * Both badges are made the SAME way, as M3 dark tonal pairs in HCT: the fill at tone [CONTAINER_TONE],
 * the glyph at [ON_CONTAINER_TONE], the rim at [RIM_TONE] (the rim is the shape's edge: a tone-30
 * fill on a ~tone-20 card is ~1:1 by lightness). Only the hue differs: IPTV takes the scheme's
 * primary hue, Stremio its tertiary hue, and when the two are closer than [MIN_HUE_GAP] degrees
 * (some title palettes give analogous roles) Stremio's hue is turned away from IPTV's
 * ([stremioHue]), so the two always read as two colours, not only two shapes. The chroma is shared
 * and kept between [MIN_CHROMA] and [MAX_CHROMA], so a grey title still gives two coloured badges.
 * Never a fixed brand colour: the launcher icon's blue / magenta read as One UI accents (shell
 * critics round 1). Checked over many schemes by SourceBadgeContrastTest.
 */
internal object SourceBadge {
    class Colors(val container: Color, val onContainer: Color, val rim: Color)

    fun of(cs: ColorScheme, stremio: Boolean): Colors {
        val pri = Hct.fromInt(cs.primary.copy(alpha = 1f).toArgb())
        val ter = Hct.fromInt(cs.tertiary.copy(alpha = 1f).toArgb())
        val chroma = maxOf(pri.chroma, ter.chroma).coerceIn(MIN_CHROMA, MAX_CHROMA)
        val hue = if (stremio) stremioHue(pri.hue, ter.hue) else pri.hue
        return Colors(
            container = Color(Hct.from(hue, chroma, CONTAINER_TONE).toInt()),
            onContainer = Color(Hct.from(hue, minOf(chroma, ON_CHROMA), ON_CONTAINER_TONE).toInt()),
            rim = Color(Hct.from(hue, chroma, RIM_TONE).toInt()),
        )
    }

    /**
     * Stremio's hue: the tertiary's when it is at least [MIN_HUE_GAP] from IPTV's, else IPTV's turned
     * by a third of the wheel (either way; the side that stays out of One UI's blue / purple band
     * when it can), and by half the wheel when both thirds fall in it.
     */
    internal fun stremioHue(iptv: Double, tertiary: Double): Double {
        if (hueGap(iptv, tertiary) >= MIN_HUE_GAP) return tertiary
        val turns = listOf(120.0, -120.0, 180.0).map { (iptv + it + 360.0) % 360.0 }
        return turns.firstOrNull { it !in ONE_UI_BLUE_PURPLE } ?: turns.first()
    }

    /** The shorter way round the wheel between two hues (0..180). */
    internal fun hueGap(a: Double, b: Double): Double {
        val d = kotlin.math.abs(a - b) % 360.0
        return if (d > 180.0) 360.0 - d else d
    }

    const val MIN_HUE_GAP = 60.0
    private const val MIN_CHROMA = 36.0
    private const val MAX_CHROMA = 56.0
    private const val ON_CHROMA = 24.0
    private const val CONTAINER_TONE = 30.0
    private const val ON_CONTAINER_TONE = 92.0
    private const val RIM_TONE = 80.0
    private val ONE_UI_BLUE_PURPLE = 230.0..330.0
}

/** The badge's rim. */
private val BADGE_RIM = 2.dp

/** The badge's scale while its card is pressed. */
private const val BADGE_SQUISH = 0.9f

/** A source card's halo at rest (a share of the full one): lit, but under the main action's. */
private const val CARD_REST = 0.35f

/** One part of the page rising in after the one before: a short spring up and a fade. */
@Composable
private fun Rise(index: Int, animate: Boolean, content: @Composable () -> Unit) {
    // Animations off (the system's animator scale at 0): everything is there at once.
    val play = animate && android.animation.ValueAnimator.areAnimatorsEnabled()
    val progress = remember { Animatable(if (play) 0f else 1f) }
    val spatial = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        if (progress.value < 1f) {
            delay(RISE_DELAY_MS + index * RISE_STAGGER_MS)
            progress.animateTo(1f, spatial)
        }
    }
    Box(
        Modifier.graphicsLayer {
            val p = progress.value
            alpha = p.coerceIn(0f, 1f)
            translationY = (1f - p) * RISE_DP.dp.toPx()
        },
    ) { content() }
}

private const val RISE_DELAY_MS = 80L
private const val RISE_STAGGER_MS = 40L
private const val RISE_DP = 48
