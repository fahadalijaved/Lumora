@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Button
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.fahadali.lumora.ui.m3e.components.HaloTarget
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.fahadali.lumora.ui.m3e.components.LocalLumoraGlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.lumen.DeskMetrics
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LUMORA_LIGHT_SEED
import com.fahadali.lumora.ui.m3e.components.LumoraGlowDefaults
import com.fahadali.lumora.ui.m3e.components.LumoraLoading
import com.fahadali.lumora.ui.m3e.components.lumoraGlow

/**
 * Lumora's own colours for the start screens: the IPTV / Stremio question, "Who's watching?" and
 * the loading curtain. All three take them from [LumoraStartTheme] and never a title's palette, so
 * the loader, the accents and the light stay the same from one screen to the next (round 2 critics:
 * chooser and picker in the title's red, then the curtain in graphite; 2026-11-02: all three in a
 * navy title's cobalt / indigo, left in the LumenHost by Home behind them).
 *
 * The seed is Lumora light's own warm amber ([Ember]: the colour of the light with no title), not
 * the no-art graphite and not the mark's violet overlap. Round 4 critics: on the graphite seed the
 * chooser's mark was a flat light-grey tile and its cards grey-taupe while the curtain (and the
 * picker, once a title lit it) were amber, so the first screen of the app looked desaturated and
 * the colour jumped on the way in. A violet scheme was the One UI purple the owner banned (round 3).
 * The mark's blue and magenta stay on the launcher icon only: the source badges once wore them, and
 * with their glows they were the blue / purple pair the brief bans (round 1 critics, 2026-10-31).
 *
 * ONE amber: the seed is [LUMORA_LIGHT_SEED] itself, the seed Settings, Playlists, Addons, Explore,
 * Play a link and Bedtime wear with no title (LumoraLightTheme), so the start screens and the pages
 * after them share one scheme (and one cached instance). A start-only 0xFFE9A76E rendered a peach
 * primary (#FFC595) that turned orange (#FFBE75) on the way into the playlist flow or Settings
 * (round 1 critics, 2026-11-05).
 */
internal object LumoraBrand {
    /** The start screens' theme seed with no title: Lumora light's warm amber ([LUMORA_LIGHT_SEED], its [Ember]). */
    val Seed = Color(LUMORA_LIGHT_SEED)
    /**
     * Lumora light with no title: a warm amber white (the washes behind the start screens, the
     * mark's halo). Round 4: the old near-white read as a grey-brown page next to the amber picker.
     */
    val Light = Color(0xFFFFDDB3)
    /** The label on the white main-action pill (docs/DESIGN_ONE_SYSTEM.md 2). */
    val InkOnWhite = Color(0xFF0B0B0C)
    /** Lumora light's low, warmer pool with no title (the start screens' field at rest): the seed's amber. */
    val Ember = Color(LUMORA_LIGHT_SEED)
}

/**
 * The start screens' theme ("Who's watching?", the IPTV / Stremio question, the loading curtain):
 * ALWAYS Lumora's own light, never the activity's title palette. They cover the whole app, so no
 * title is on show to the user, yet a palette left in the LumenHost (Home's hero or a mood behind
 * the curtain) painted them a navy title's cobalt / indigo: the first screen of the app wore the
 * One UI blue / purple the owner banned (round 2 critics, 2026-11-02). Here the scheme is seeded by
 * [LumoraBrand.Seed] (warm amber), the page is Lumora's deep page with the amber light, and every
 * glow under it ([LocalLumoraGlow]: halos, rims) is [LumoraBrand.Light], not the host's art.glow
 * (LumoraTheme with a fixed seed still provides the host's glow). One look from chooser to picker
 * to curtain, whatever was on screen before.
 *
 * [own]: somebody is on the page ("Who's watching?"): it is lit in their colour, with their picture (2026-12-23, the owner: a picture in a
 * colour of its own on a brown page "doesn't even match the rest of the glow").
 */
@Composable
internal fun LumoraStartTheme(own: com.fahadali.lumora.ui.lumen.ArtPalette? = null, content: @Composable (StartLight) -> Unit) {
    LumoraTheme(seed = own?.let { Color(it.art.accent) } ?: LumoraBrand.Seed) {
        val light = own?.let { StartLight.of(it) } ?: StartLight.lumora()
        CompositionLocalProvider(LocalLumoraGlow provides light.glow) { content(light) }
    }
}

/** A start screen's light: the page's deep base, the glow (halos, the wash) and the low pool. */
internal class StartLight(val base: Color, val glow: Color, val low: Color) {
    companion object {
        /** A profile's: the page of its colour, as a title's page is of the title's. */
        @Composable
        fun of(p: com.fahadali.lumora.ui.lumen.ArtPalette): StartLight {
            val page = p.page(com.fahadali.lumora.ui.m3e.isNight())
            return StartLight(Color(page.deep), Color(page.glow), Color(page.accent))
        }

        /** Lumora's own deep page, warm amber light and ember (no title colour, ever). */
        @Composable
        fun lumora(): StartLight = StartLight(
            base = colorResource(R.color.lumora_window),
            glow = LumoraBrand.Light,
            low = LumoraBrand.Ember,
        )
    }
}

/**
 * Lumora light behind a start screen ("Who's watching?", the IPTV / Stremio question): the page's
 * deep colour, a pool of the title's glow (warm white with no title) behind the mark and the
 * question, and a dimmer one low on the other side, so the page reads as the breathing field at
 * rest. Built once per size and colour (drawWithCache): still, no per-frame work, no blur.
 */
internal fun Modifier.lumoraStartLight(base: Color, light: Color, low: Color): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val r = maxOf(w, h)
    val top = Brush.radialGradient(
        0f to light.copy(alpha = 0.30f),
        0.35f to light.copy(alpha = 0.13f),
        0.7f to light.copy(alpha = 0.03f),
        1f to Color.Transparent,
        center = Offset(w * 0.5f, h * 0.36f),
        radius = r * 0.62f,
    )
    val foot = Brush.radialGradient(
        0f to low.copy(alpha = 0.22f),
        0.5f to low.copy(alpha = 0.07f),
        1f to Color.Transparent,
        center = Offset(w * 0.15f, h * 0.95f),
        radius = r * 0.5f,
    )
    onDrawBehind {
        drawRect(base)
        drawRect(foot)
        drawRect(top)
    }
}

/**
 * The launch look (app icon + M3E contained loading indicator on Lumora's page deep), reused
 * whenever the app has to rebuild its pages: switching IPTV / Stremio / profile, the first import of
 * a playlist, or coming back after a long time away. Everything loads underneath it, so pages appear
 * complete instead of filling in. Nothing speculative is ever awaited behind it (its callers wait
 * for the pages' own rows only).
 *
 * A Compose overlay (a full-size ComposeView on the activity's content, over the page and the tab
 * bar) in LumoraTheme on the same colours as the chooser and the picker ([LumoraStartTheme]: Lumora's
 * own amber, never a title's), so the start flow never changes colour on the way in: a message in titleMedium,
 * a hint in bodyMedium as wide as the page allows, and, when the wait is something the user can do
 * something about (offline), the main action: a filled M3E button in the scheme's primary with Lumora's halo. The mark has the halo at rest. Insets are Compose's own (safeDrawing). It is
 * composed only while it is up: down, nothing of it composes or animates.
 */
class LoadingCurtain(private val activity: MainActivity) {
    private val d = activity.resources.displayMetrics.density

    /** Up (or lifting): the content composes, the indicator turns. */
    private var up by mutableStateOf(false)

    /** The message, hint and action show (they go at once when the lift starts). */
    private var words by mutableStateOf(false)
    private var message by mutableStateOf<CharSequence?>(null)
    private var detail by mutableStateOf<CharSequence?>(null)
    private var actionLabel by mutableStateOf<CharSequence?>(null)
    private var onAction: (() -> Unit)? = null

    /** How far the wait is, where that is known. */
    private var share by mutableStateOf<Float?>(null)

    private val view = ComposeView(activity).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        // Over the page, the tab bar and the top chips (they sit on the same content frame).
        elevation = 200 * d
        // Opaque from the moment it is shown, in the page's own deep colour (the composed Box draws
        // the same colour over it): until its first composition lands the curtain still covers the
        // page, so the half-built Home under it (skeleton rows, its centred LoadingIndicator, the
        // strip's placeholder avatar over a mood chip) never shows through (round 4 critics,
        // start_curtain: the curtain was up but drew nothing yet, and the render was bare Home).
        setBackgroundColor(androidx.core.content.ContextCompat.getColor(activity, R.color.lumora_window))
        isVisible = false
        setContent { if (up) Curtain() }
    }

    init {
        activity.findViewById<FrameLayout>(android.R.id.content)
            .addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // TalkBack says what the screen is doing when the curtain comes up (the icon and the
        // indicator say nothing on their own); with a message, the title and hint are read as well.
        ViewCompat.setAccessibilityPaneTitle(view, activity.getString(R.string.r3_nav_curtain_loading))
    }

    val isShowing get() = view.isVisible

    /**
     * With a message (e.g. first import of a playlist), and optionally something the user can do
     * about the wait — offline, the import can't finish, and without this the curtain never lifted.
     */
    fun show(
        message: CharSequence?,
        detail: CharSequence? = null,
        actionLabel: CharSequence? = null,
        onAction: (() -> Unit)? = null,
    ) {
        this.message = message
        this.detail = detail
        share = null
        this.actionLabel = actionLabel?.takeIf { onAction != null }
        this.onAction = onAction
        words = true
        show()
    }

    /** Where the wait is now: [line] in the hint's place, and a bar once [fraction] is known. */
    fun progress(line: CharSequence, fraction: Float?) {
        if (!words) return
        detail = line
        share = fraction
    }

    fun show() {
        view.animate().cancel()
        view.alpha = 1f
        // Back up while it was lifting: its overlay was already given back, so it is taken again.
        val wasLifting = lifting
        lifting = false
        if ((!view.isVisible || wasLifting) && activity.isEdgeReady) activity.edge.pushOverlay()
        up = true
        view.isVisible = true
        view.bringToFront()
    }

    /**
     * Lifts the curtain with one calm fade (P80, docs/DESIGN_CINEMATIC.md 6): alpha to 0 over 240ms
     * on Motion.DECELERATE, no zoom. [then] runs as it starts (the page's entrance plays under it).
     */
    fun hide(then: () -> Unit = {}) {
        // Already lifting: once is enough (a second pop would take another overlay's status-bar look).
        if (!view.isVisible || lifting) { then(); return }
        lifting = true
        words = false
        if (activity.isEdgeReady) activity.edge.popOverlay()
        then()
        view.animate().cancel()
        view.scaleX = 1f; view.scaleY = 1f
        view.animate().alpha(0f).setDuration(LIFT_MS).setInterpolator(Motion.DECELERATE)
            .withEndAction {
                lifting = false
                view.isVisible = false
                // Nothing composes (or turns) while it is down.
                up = false
                // Shown again later without a fade: whole (CLAUDE.md "Animations").
                view.alpha = 1f
            }.start()
    }

    /** The lift's fade is running (the curtain is still up, but on its way out). */
    private var lifting = false

    /** Below other overlays that must stay on top (the IPTV / Stremio chooser). */
    fun sendBehind(other: View) {
        if (view.isVisible) other.bringToFront()
    }

    /** Up, not lifting, with [title] as its message (the screen renders' check before a capture). */
    internal fun showsWordsForTest(title: CharSequence): Boolean =
        up && words && !lifting && view.isVisible && view.alpha == 1f && message?.toString() == title.toString()

    /** The action, as a tap on its button does (the screen renders' hook). */
    internal fun performActionForTest() {
        if (words && actionLabel != null) onAction?.invoke()
    }

    @Composable
    private fun Curtain() {
        // The chooser's and the picker's colours (Lumora's own amber, never a title's), so
        // chooser -> picker -> curtain is one look.
        LumoraStartTheme { startLight ->
            val cs = MaterialTheme.colorScheme
            val config = LocalConfiguration.current
            // The hint as wide as the page allows (the page's width, never a fixed size).
            val hintMax = remember(config) { (DeskMetrics.widthDp(activity) - 2 * HINT_MARGIN_DP).coerceIn(HINT_MIN_DP, HINT_MAX_DP).dp }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(startLight.base)
                    // Lumora light: one still wash of warm light from behind the logo, drawn with
                    // the page (no per-frame work while the curtain is up). No violet (round 3).
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.3f to startLight.glow.copy(alpha = 0.05f),
                            0.42f to startLight.glow.copy(alpha = 0.08f),
                            0.62f to startLight.glow.copy(alpha = 0.03f),
                            1f to Color.Transparent,
                        ),
                    )
                    // Nothing under it takes a touch while it is up.
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                    .windowInsetsPadding(WindowInsets.safeDrawing),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!words || actionLabel == null) {
                        LumoraMark(ICON_SIZE, ICON_SHAPE, glow = startLight.glow)
                        Spacer(Modifier.height(40.dp))
                        LumoraLoading(contained = true, size = 56.dp)
                    }
                    val title = message.takeIf { words }
                    val hint = detail.takeIf { words }
                    val action = actionLabel.takeIf { words }
                    if (title != null) {
                        Text(
                            title.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 24.dp).widthIn(max = hintMax),
                        )
                    }
                    if (hint != null) {
                        Text(
                            hint.toString(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 6.dp).widthIn(max = hintMax),
                        )
                    }
                    val far = share.takeIf { words }
                    if (far != null) {
                        androidx.compose.material3.LinearWavyProgressIndicator(
                            progress = { far.coerceIn(0f, 1f) },
                            modifier = Modifier.padding(top = 20.dp).widthIn(max = hintMax),
                        )
                    }
                    if (action != null) {
                        // The only way out of the wait: the main action, as every main action is
                        // (docs/DESIGN_ONE_SYSTEM.md 2): a filled M3E button in the scheme's primary
                        // (the title's, else Lumora's amber) with Lumora's halo, lit at rest and
                        // brighter pressed. Never a hard-coded white pill (round 1 critics).
                        val shapes = ButtonDefaults.shapes()
                        val press = remember { MutableInteractionSource() }
                        // In a HaloTarget: the halo fits the visible pill, not the touch box around it.
                        HaloTarget(Modifier.padding(top = 20.dp)) {
                            Button(
                                onClick = { onAction?.invoke() },
                                shapes = shapes,
                                interactionSource = press,
                                contentPadding = ButtonDefaults.MediumContentPadding,
                                modifier = Modifier
                                    .heightIn(min = ButtonDefaults.MediumContainerHeight)
                                    .lumoraGlow(shapes.shape, press, rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false),
                            ) { Text(action.toString(), style = MaterialTheme.typography.titleMedium) }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        /** The curtain's lift (docs 6: a 180-250ms fade). */
        const val LIFT_MS = 240L

        val ICON_SIZE = 96.dp

        /** The launcher mark's own rounding (the adaptive icon's squircle, as drawn at 96dp). */
        val ICON_SHAPE = RoundedCornerShape(16.dp)

        /** The hint's side margins on the page, and the bounds of its width. */
        const val HINT_MARGIN_DP = 40
        const val HINT_MIN_DP = 240
        const val HINT_MAX_DP = 420
    }
}

/**
 * Lumora's mark on the start screens (the chooser, the loading curtain): the launcher's two plays
 * (its monochrome layer) in onPrimary on a primary tile, so it takes the title's scheme instead of
 * the launcher icon's fixed indigo / blue / magenta. It carries the main action's halo at rest
 * (Lumora light) in [glow].
 */
@Composable
internal fun LumoraMark(size: Dp, shape: Shape, glow: Color) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(size)
            .lumoraGlow(shape, color = glow, rest = LumoraGlowDefaults.ACTION_REST, halo = LumoraGlowDefaults.HaloAction, rim = false)
            .clip(shape)
            .background(cs.primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_launcher_monochrome),
            contentDescription = null,
            tint = cs.onPrimary,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
