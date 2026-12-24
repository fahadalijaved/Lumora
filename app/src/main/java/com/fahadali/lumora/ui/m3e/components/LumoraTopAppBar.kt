@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.m3e.components

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.rowHeader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Lumora's top app bar (the kit's one; Settings, Downloads and every M3E list page): Material 3
 * Expressive large flexible (medium flexible with [large] false), driven by
 * TopAppBarDefaults.exitUntilCollapsedScrollBehavior through the page's nested scroll.
 *
 * Sizes, type and colors are the M3E tokens of LargeFlexibleTopAppBar and MediumFlexibleTopAppBar: 64dp collapsed;
 * 120dp expanded (152dp with a subtitle) for large, 112dp (136dp) for medium; the expanded title in displaySmall
 * (large) or headlineMedium (medium), both SemiBold (the shell's page titles' weight), with its last baseline 28dp (24dp) above the bar's bottom, 16dp from the start;
 * the collapsed title in titleLarge after the navigation icon; subtitles in titleMedium / labelLarge, collapsed
 * labelMedium; onSurface title and navigation icon, onSurfaceVariant subtitle and actions.
 *
 * As the bar collapses the one title glides and scales from the expanded row into the collapsed row (the way
 * Android 16 Settings' collapsing toolbar does it), so there is always one readable title: it never slides under the
 * navigation row and it is never clipped. A title that wraps, or would not fit next to the navigation icon, fades out
 * on its way up while the one-line titleLarge title fades in. The container lerps from [containerColor] to
 * [scrolledContainerColor] as the bar collapses, as the M3 bar does from surface to surfaceContainer, so content
 * scrolled under the collapsed bar sits below a tonal band. By default the bar is CLEAR at rest (the page's own colour
 * or Lumora page light shows through: no lighter band ending in a hard edge under the subtitle) and collapses into the
 * page light's top colour (Settings, Playlists, Explore), or surfaceContainer with Living art off: every page that
 * leaves the colours alone gets the same header look (round 2 critics: a surfaceContainer band on one page, none on
 * the others). Every frame of a collapse is layout and layer properties only: nothing is composed or allocated.
 *
 * - [onBack]: the back arrow as the navigation icon; [navigationIcon] replaces it (Close while selecting).
 * - [search]: while non-null the bar is that instead (a [LumoraTopAppBarSearch] field), on the same tonal band under
 *   the status bar; the scroll behaviour's state is kept for when it closes.
 * - [onTitleTap]: a tap on the bar outside its buttons (the M3 "back to top": scroll the list to its start and expand).
 * - [topInset]: the status bar's height in px, read while the bar is measured; null: Compose's status-bar insets.
 */
@Composable
fun LumoraTopAppBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    large: Boolean = true,
    onBack: (() -> Unit)? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    search: (@Composable () -> Unit)? = null,
    onTitleTap: (() -> Unit)? = null,
    topInset: (() -> Int)? = null,
    containerColor: Color = Color.Unspecified,
    scrolledContainerColor: Color = Color.Unspecified,
) {
    val cs = MaterialTheme.colorScheme
    // The kit's default colours (see above): clear at rest, the page light's top (or surfaceContainer) collapsed.
    val pageLight = com.fahadali.lumora.ui.m3e.rememberLumoraPageLight()
    val defaultScrolled = pageLight?.top ?: cs.surfaceContainer
    if (search != null) {
        // The same band as the bar: the page's colour at rest, one tone up once the list scrolls
        // under it (read in the draw phase). A fixed lighter tone ended in a hard edge above the
        // results and the filter row (round 2).
        val searchRest = if (containerColor.isSpecified) containerColor else Color.Transparent
        val searchScrolled = if (scrolledContainerColor.isSpecified) scrolledContainerColor else defaultScrolled
        val searchState = scrollBehavior.state
        Box(
            modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(lerp(searchRest, searchScrolled, FastOutLinearInEasing.transform(barFraction(searchState))))
                }
                .windowInsetsPadding(WindowInsets.statusBars)
                // Like the bar: the rows scrolled under it are not tapped through it.
                .pointerInput(Unit) { },
        ) { search() }
        return
    }
    val density = LocalDensity.current
    val statusBars = WindowInsets.statusBars
    val inset = topInset ?: remember(statusBars, density) { { statusBars.getTop(density) } }
    val nav: @Composable () -> Unit = navigationIcon ?: if (onBack != null) {
        { LumoraBackButton(onBack) }
    } else {
        {}
    }
    LumoraTopAppBarLayout(
        title = title,
        subtitle = subtitle,
        large = large,
        scrollBehavior = scrollBehavior,
        topInset = inset,
        navigationIcon = nav,
        actions = actions,
        onTitleTap = onTitleTap,
        rest = if (containerColor.isSpecified) containerColor else Color.Transparent,
        scrolled = if (scrolledContainerColor.isSpecified) scrolledContainerColor else defaultScrolled,
        modifier = modifier,
    )
}

/**
 * The bar's button containers (the back circle, the action pill, search's back): one tone above the
 * band at BOTH ends of the collapse. [barColors]' surfaceContainerHigh is the collapsed band's own
 * colour (and search's), so the circle and the pill vanished as the bar collapsed and the bar
 * changed its component language mid-scroll (round 1 critics). surfaceContainerHighest stays one
 * step above surfaceContainer (rest) and surfaceContainerHigh (collapsed, search), a fixed colour:
 * nothing recomposes during a collapse.
 * On a page on the title's light ([LocalLumoraFieldTints]: Channels, Edit categories, the channel
 * guide) the field's tonal action instead, the tone of the page's own tonal buttons and menus, over
 * the field's deep band at both ends: neutral grey-brown discs over red rows and tabs were a second
 * colour family on the page (round 4 critics).
 */
@Composable
private fun barButtonColors(): BarColors {
    val s = MaterialTheme.colorScheme
    val tints = LocalLumoraFieldTints.current
    return BarColors(tints?.action ?: s.surfaceContainerHighest, s.onSurface)
}

/** The search field's pill: a tone under the bar's buttons ([barButtonColors]), the field's on the title's light. */
@Composable
private fun searchFieldColor(): Color =
    LocalLumoraFieldTints.current?.raised ?: MaterialTheme.colorScheme.surfaceContainerHighest

/**
 * The page's back, the same on every page: the shell's back chip ([TopBarStart]), an M3E
 * FilledTonalIconButton (48dp, squishing on press) on [barButtonColors] (surfaceContainerHighest, the
 * field's tonal action on a page on the title's light), 16dp in
 * from the edge (the bar's navigation slot starts 4dp in). Channels, Edit categories, the guides,
 * Settings and the category pages under the shell's chip row all show this one back.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LumoraBackButton(onBack: () -> Unit) {
    LumoraNavButton(LumoraIcons.back, stringResource(R.string.back), onBack)
}

/**
 * Any navigation icon of the bar in the back's chip ([LumoraBackButton]'s tonal 48dp button, same
 * place): Close while selecting, so the navigation slot never changes style with the page's mode.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LumoraNavButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit) {
    Box(Modifier.padding(start = 12.dp).size(TopBarHeight), contentAlignment = Alignment.Center) {
        LumoraBarButton(icon, contentDescription, onClick)
    }
}

/**
 * The bar's tonal circle on its own (no slot box around it): the back's 48dp FilledTonalIconButton
 * on [barButtonColors], squishing on press. For pages that lay out their own top row (the Cast
 * remote, Multi-view) so their Back is the same component as every other page's.
 * [modifier] goes on the button (focus properties, a key ring); [interactionSource] is the page's.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LumoraBarButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val bar = barButtonColors()
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = bar.container, contentColor = bar.content),
        interactionSource = interactionSource,
        modifier = modifier.size(BackButtonSize),
    ) {
        Icon(icon, contentDescription = contentDescription)
    }
}

/**
 * The bar's grouped action pill on its own (what [LumoraTopAppBar] draws behind its actions): one
 * rounded container in the back's colours with the actions' icon buttons in it, for pages that lay
 * out their own top row. Plain IconButtons inside take the pill's content colour.
 */
@Composable
fun LumoraBarActionPill(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val bar = barButtonColors()
    Row(
        modifier
            .clip(CircleShape)
            .background(bar.container)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides bar.content) { content() }
    }
}

/**
 * The search field's own Back, inside its row: the same round filled-tonal back as the bar at rest
 * ([LumoraBackButton]: 48dp on [barButtonColors], squishing on press), at the same x as the bar's back (the
 * row's 4dp + 14dp), so opening search never changes the back's style (round 3: a bare arrow here).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackIcon(onBack: () -> Unit) {
    val bar = barButtonColors()
    FilledTonalIconButton(
        onClick = onBack,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = bar.container, contentColor = bar.content),
        modifier = Modifier.padding(start = 14.dp, end = 8.dp).size(BackButtonSize),
    ) {
        Icon(LumoraIcons.back, contentDescription = stringResource(R.string.back))
    }
}

/**
 * The search field for [LumoraTopAppBar]'s search slot: Back (closes the search: [onClose]), a pill-shaped field that
 * has the keyboard from the start, and Clear once something is typed. The page filters as [query] changes.
 * [query] and "is it open" belong in the page's rememberSaveable state (a fold keeps them).
 */
@Composable
fun LumoraTopAppBarSearch(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    placeholder: String = stringResource(R.string.search),
    onSearch: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackIcon(onClose)
        Row(
            Modifier
                .weight(1f)
                .padding(end = 8.dp)
                .height(56.dp)
                .clip(CircleShape)
                .background(searchFieldColor())
                .padding(start = 20.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, maxLines = 1)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        focusManager.clearFocus()
                        onSearch?.invoke()
                    }),
                )
            }
            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) + scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                IconButton(onClick = {
                    onQueryChange("")
                    runCatching { focus.requestFocus() }
                }, shapes = IconButtonDefaults.shapes()) {
                    // The field is a plain Row with a background, not a Surface: LocalContentColor
                    // would fall back to black on the dark pill (round 3 critics).
                    Icon(LumoraIcons.close, contentDescription = stringResource(R.string.clear), tint = cs.onSurfaceVariant)
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }
}

@Composable
private fun LumoraTopAppBarLayout(
    title: String,
    subtitle: String?,
    large: Boolean,
    scrollBehavior: TopAppBarScrollBehavior,
    topInset: () -> Int,
    navigationIcon: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    onTitleTap: (() -> Unit)?,
    rest: Color,
    scrolled: Color,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val state = scrollBehavior.state
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    // SemiBold, as the shell's own page titles (Library, Live TV, Movies, Series, the guide): a page's
    // name keeps one weight from tab to tab, expanded and collapsed.
    val titleStyle = (if (large) type.displaySmall else type.headlineMedium).copy(fontWeight = FontWeight.SemiBold)
    val subtitleStyle = if (large) type.titleMedium else type.labelLarge
    // The collapsed title: the row header's style (titleLarge's size on the header face, SemiBold),
    // so the expanded title glides into the same face it collapses to.
    val smallTitleStyle = type.rowHeader
    val smallSubtitleStyle = type.labelMedium
    val titleScale = fontRatio(smallTitleStyle.fontSize.value, titleStyle.fontSize.value, smallTitleStyle.fontSize.isSp && titleStyle.fontSize.isSp)
    val subtitleScale = fontRatio(
        smallSubtitleStyle.fontSize.value, subtitleStyle.fontSize.value, smallSubtitleStyle.fontSize.isSp && subtitleStyle.fontSize.isSp
    )

    val collapsedHeight = if (large) TopAppBarDefaults.LargeAppBarCollapsedHeight else TopAppBarDefaults.MediumAppBarCollapsedHeight
    val expandedHeight = when {
        large && subtitle != null -> TopAppBarDefaults.LargeFlexibleAppBarWithSubtitleExpandedHeight
        large -> TopAppBarDefaults.LargeFlexibleAppBarWithoutSubtitleExpandedHeight
        subtitle != null -> TopAppBarDefaults.MediumFlexibleAppBarWithSubtitleExpandedHeight
        else -> TopAppBarDefaults.MediumFlexibleAppBarWithoutSubtitleExpandedHeight
    }
    val bottomPadding = if (large) LargeTitleBottomPadding else MediumTitleBottomPadding

    val morph = remember { BarMorph() }
    val origin = if (rtl) TransformOrigin(1f, 0f) else TransformOrigin(0f, 0f)
    // Layer blocks read the collapse in the layer phase: a collapse frame changes layer properties, nothing recomposes.
    val titleLayer = remember(state, morph, titleScale, origin) { scaleLayer(state, morph, titleScale, origin) }
    val subtitleLayer = remember(state, morph, subtitleScale, origin) { scaleLayer(state, morph, subtitleScale, origin) }
    val smallLayer = remember(state, morph) {
        val block: GraphicsLayerScope.() -> Unit = {
            alpha = if (morph.crossfade) fadeIn(barFraction(state)) else 0f
        }
        block
    }

    val policy = remember(
        state, morph, topInset, collapsedHeight, expandedHeight, bottomPadding, titleScale, subtitleScale,
        titleLayer, subtitleLayer, smallLayer
    ) {
        barMeasurePolicy(
            state, morph, topInset, collapsedHeight, expandedHeight, bottomPadding, titleScale, subtitleScale,
            titleLayer, subtitleLayer, smallLayer
        )
    }

    // Dragging the bar itself collapses or expands it, then it settles as TopAppBar's own drag does.
    val dragState = rememberDraggableState { delta -> state.heightOffset += delta }
    val tap by rememberUpdatedState(onTitleTap)

    Layout(
        content = {
            Box(Modifier.layoutId(BarNavigation).padding(start = HorizontalPadding)) {
                CompositionLocalProvider(LocalContentColor provides cs.onSurface, content = navigationIcon)
            }
            // The actions share one tonal pill in the back button's container and content colours
            // (the shell's end toolbar does the same), so the bar has one icon-button style: the
            // tonal back circle on the start, the tonal action pill on the end (bare IconButtons
            // beside a tonal back read as two styles, round 4). Mirrors the back's 18dp inset.
            // No actions: the row has no size and nothing is drawn.
            val bar = barButtonColors()
            Row(
                modifier = Modifier
                    .layoutId(BarActions)
                    .padding(end = HorizontalPadding + ActionsInset)
                    .drawBehind {
                        if (size.width > 0f && size.height > 0f) {
                            drawRoundRect(bar.container, cornerRadius = CornerRadius(size.height / 2f))
                        }
                    },
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompositionLocalProvider(LocalContentColor provides bar.content) {
                    actions()
                }
            }
            Text(
                title,
                modifier = Modifier.layoutId(BarTitle).semantics { heading() },
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = titleStyle
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    modifier = Modifier.layoutId(BarSubtitle),
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = subtitleStyle
                )
            }
            // The one-line collapsed title, shown only for titles that cannot glide into the row (see BarMorph).
            Text(
                title,
                modifier = Modifier.layoutId(BarSmallTitle).clearAndSetSemantics { },
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = smallTitleStyle
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    modifier = Modifier.layoutId(BarSmallSubtitle).clearAndSetSemantics { },
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = smallSubtitleStyle
                )
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (!scrollBehavior.isPinned) {
                    Modifier.draggable(
                        state = dragState,
                        orientation = Orientation.Vertical,
                        onDragStopped = { velocity ->
                            settleBar(state, velocity, scrollBehavior.flingAnimationSpec, scrollBehavior.snapAnimationSpec)
                        }
                    )
                } else {
                    Modifier
                }
            )
            .drawBehind { drawRect(barBand(rest, scrolled, FastOutLinearInEasing.transform(barFraction(state)))) }
            // The bar takes the touches over it: the rows scrolled under it are not tapped through it.
            .pointerInput(Unit) { }
            // A tap outside its buttons (they take their own taps): back to the top of the page.
            .then(if (onTitleTap != null) Modifier.pointerInput(Unit) { detectTapGestures(onTap = { tap?.invoke() }) } else Modifier)
            .clipToBounds(),
        measurePolicy = policy
    )
}

/**
 * Whether the title cannot glide into the collapsed row (it wraps, or is wider than the room next to the navigation
 * icon once scaled): it then fades out on the way up and the one-line collapsed title fades in. Written while the bar
 * is measured, read by the layer blocks.
 */
@Stable
private class BarMorph {
    var crossfade by mutableStateOf(false)
}

private fun barMeasurePolicy(
    state: TopAppBarState,
    morph: BarMorph,
    topInset: () -> Int,
    collapsedHeight: Dp,
    expandedHeight: Dp,
    bottomPadding: Dp,
    titleScale: Float,
    subtitleScale: Float,
    titleLayer: GraphicsLayerScope.() -> Unit,
    subtitleLayer: GraphicsLayerScope.() -> Unit,
    smallLayer: GraphicsLayerScope.() -> Unit
): MeasurePolicy = MeasurePolicy { measurables, constraints ->
    val width = constraints.maxWidth
    val inset = topInset().coerceAtLeast(0)
    val collapsedPx = collapsedHeight.roundToPx()
    val paddingPx = HorizontalPadding.roundToPx()
    val sidePx = TitleSide.roundToPx()

    val navigation = measurables.first { it.layoutId == BarNavigation }.measure(Constraints(maxWidth = width, maxHeight = collapsedPx))
    val actions = measurables.first { it.layoutId == BarActions }
        .measure(Constraints(maxWidth = (width - navigation.width).coerceAtLeast(0), maxHeight = collapsedPx))
    val expandedWidth = (width - 2 * sidePx).coerceAtLeast(0)
    val title = measurables.first { it.layoutId == BarTitle }.measure(Constraints(maxWidth = expandedWidth))
    val subtitle = measurables.firstOrNull { it.layoutId == BarSubtitle }?.measure(Constraints(maxWidth = expandedWidth))
    // M3 TopAppBarLayout: the title starts after the navigation icon, at least 12dp in, plus its own 4dp padding.
    val collapsedStart = max(TitleInset.roundToPx(), navigation.width) + paddingPx
    val collapsedWidth = (width - collapsedStart - actions.width - paddingPx).coerceAtLeast(0)
    val smallTitle = measurables.first { it.layoutId == BarSmallTitle }.measure(Constraints(maxWidth = collapsedWidth))
    val smallSubtitle = measurables.firstOrNull { it.layoutId == BarSmallSubtitle }?.measure(Constraints(maxWidth = collapsedWidth))

    // The expanded row (M3 TwoRowsTopAppBar's bottom row): the last baseline [bottomPadding] above its bottom, moved up
    // as far as needed when the title does not fit; the row grows for a title taller than it (large font sizes).
    val subtitleHeight = subtitle?.height ?: 0
    val blockHeight = title.height + subtitleHeight
    val lastBaseline = if (subtitle != null) title.height + baselineOf(subtitle, LastBaseline) else baselineOf(title, LastBaseline)
    val rowHeight = max((expandedHeight - collapsedHeight).roundToPx(), blockHeight)
    val fromBottom = bottomPadding.roundToPx() - (blockHeight - lastBaseline)
    val fitted = if (fromBottom + blockHeight > rowHeight) fromBottom - (fromBottom + blockHeight - rowHeight) else fromBottom
    val blockTop = rowHeight - blockHeight - max(0, fitted)

    // exitUntilCollapsed hides exactly the expanded row.
    val limit = -rowHeight.toFloat()
    if (state.heightOffsetLimit != limit) {
        state.heightOffsetLimit = limit
    }
    val offset = state.heightOffset.coerceIn(limit, 0f)
    val f = if (rowHeight > 0) -offset / rowHeight else 0f
    val height = inset + collapsedPx + rowHeight + offset.roundToInt()

    val oneLine = baselineOf(title, FirstBaseline) == baselineOf(title, LastBaseline)
    val crossfade = !oneLine || title.width * titleScale > collapsedWidth ||
        (subtitle != null && subtitle.width * subtitleScale > collapsedWidth)
    if (morph.crossfade != crossfade) {
        morph.crossfade = crossfade
    }

    // From the expanded row to the collapsed row, centered in it at the collapsed title's start. The title moves sideways
    // early (FastOutSlowIn) and up linearly, so it clears the navigation icon before it reaches the icon's row; both ends
    // are inside the bar, so the whole way is too.
    val fromTop = (inset + collapsedPx + blockTop).toFloat()
    val toTop = inset + (collapsedPx - (title.height * titleScale + subtitleHeight * subtitleScale)) / 2f
    val fx = FastOutSlowInEasing.transform(f)
    val titleX = (sidePx + (collapsedStart - sidePx) * fx).roundToInt()
    val titleY = fromTop + (toTop - fromTop) * f
    val subtitleY = titleY + title.height * (1f + (titleScale - 1f) * f)
    val smallHeight = smallTitle.height + (smallSubtitle?.height ?: 0)
    val smallTop = inset + (collapsedPx - smallHeight) / 2

    layout(width, height) {
        navigation.placeRelative(0, inset + (collapsedPx - navigation.height) / 2)
        actions.placeRelative(width - actions.width, inset + (collapsedPx - actions.height) / 2)
        smallTitle.placeRelativeWithLayer(collapsedStart, smallTop, layerBlock = smallLayer)
        smallSubtitle?.placeRelativeWithLayer(collapsedStart, smallTop + smallTitle.height, layerBlock = smallLayer)
        title.placeRelativeWithLayer(titleX, titleY.roundToInt(), layerBlock = titleLayer)
        subtitle?.placeRelativeWithLayer(titleX, subtitleY.roundToInt(), layerBlock = subtitleLayer)
    }
}

/**
 * The layer of the expanded title (or subtitle): scaled from 1 to [endScale] (the collapsed type size over the expanded
 * one) about its start edge as the bar collapses; faded out on the way when it cannot glide into the row.
 */
private fun scaleLayer(state: TopAppBarState, morph: BarMorph, endScale: Float, origin: TransformOrigin): GraphicsLayerScope.() -> Unit = {
    val f = barFraction(state)
    val s = 1f + (endScale - 1f) * f
    scaleX = s
    scaleY = s
    transformOrigin = origin
    alpha = if (morph.crossfade) fadeOut(f) else 1f
}

/**
 * The band's colour [f] of the way through a collapse, from [rest] to [scrolled].
 *
 * A clear band ([rest] fully transparent: a page whose own light shows through at rest) fades the
 * BAND'S OWN colour in, never Compose's `Color.Transparent`, which is transparent BLACK: lerping
 * from it carried the band through a dark mix on its way in, and on Lumora's near-black page that
 * was invisible while in light mode it flashed a grey wash across the header on every scroll (the
 * owner, 2026-12-21: "it flickers a light transparent tint on the header"). Only the alpha moves now.
 *
 * A page that paints this band itself across the whole window (its bar sits in a narrower column:
 * Settings, Discover, Channels) passes the bar `Color.Transparent` for both, so the band is painted
 * ONCE: two translucent passes of one colour composite to 1-(1-f)^2, a band at double strength over
 * the bar's own width with a seam down each side of the page column.
 */
internal fun barBand(rest: Color, scrolled: Color, f: Float): Color {
    val from = if (rest.alpha == 0f) scrolled.copy(alpha = 0f) else rest
    val to = if (scrolled.alpha == 0f) rest.copy(alpha = 0f) else scrolled
    return lerp(from, to, f)
}

/**
 * How far the bar is collapsed, the way it is measured (the offset held inside the limit): a state
 * restored after a recreate could carry an offset past the new limit, and the raw collapsedFraction
 * then drew the title at one height while the bar measured another (round 3, the channel guide).
 */
private fun barFraction(state: TopAppBarState): Float {
    val limit = state.heightOffsetLimit
    if (limit >= 0f || limit == -Float.MAX_VALUE) return 0f
    return (state.heightOffset.coerceIn(limit, 0f) / limit).coerceIn(0f, 1f)
}

/** A Text's baseline, or its bottom when it has none. */
private fun baselineOf(p: Placeable, line: AlignmentLine): Int {
    val b = p[line]
    return if (b == AlignmentLine.Unspecified) p.height else b
}

private fun fontRatio(small: Float, big: Float, valid: Boolean): Float =
    if (valid && big > 0f && small > 0f) small / big else 1f

/** The wrapping title is gone by 60% of the collapse. */
private fun fadeOut(f: Float): Float = (1f - f / 0.6f).coerceIn(0f, 1f)

/** The collapsed title comes in over the last 60%. */
private fun fadeIn(f: Float): Float = ((f - 0.4f) / 0.6f).coerceIn(0f, 1f)

/**
 * After a drag on the bar (TopAppBar's settleAppBar): the fling carries on, then a bar left half way snaps to
 * collapsed or expanded.
 */
private suspend fun settleBar(
    state: TopAppBarState,
    velocity: Float,
    fling: DecayAnimationSpec<Float>?,
    snap: AnimationSpec<Float>?
) {
    if (state.collapsedFraction < 0.01f || state.collapsedFraction == 1f) {
        return
    }
    if (fling != null && abs(velocity) > 1f) {
        var last = 0f
        AnimationState(initialValue = 0f, initialVelocity = velocity).animateDecay(fling) {
            val delta = value - last
            val before = state.heightOffset
            state.heightOffset = before + delta
            val consumed = abs(before - state.heightOffset)
            last = value
            if (abs(delta - consumed) > 0.5f) {
                cancelAnimation()
            }
        }
    }
    if (snap != null && state.heightOffset < 0f && state.heightOffset > state.heightOffsetLimit) {
        AnimationState(initialValue = state.heightOffset).animateTo(
            if (state.collapsedFraction < 0.5f) 0f else state.heightOffsetLimit,
            animationSpec = snap
        ) {
            state.heightOffset = value
        }
    }
}

private const val BarNavigation = "navigation"
private const val BarActions = "actions"
private const val BarTitle = "title"
private const val BarSubtitle = "subtitle"
private const val BarSmallTitle = "smallTitle"
private const val BarSmallSubtitle = "smallSubtitle"

/** M3 AppBar: TopAppBarHorizontalPadding, TopAppBarTitleInset (16dp - 4dp), Large/MediumTitleBottomPadding. */
private val HorizontalPadding: Dp = 4.dp

/** The action pill's inset past [HorizontalPadding]: its end lines up with the back circle's start (18dp in). */
private val ActionsInset: Dp = 14.dp
private val TitleInset: Dp = 12.dp
private val TitleSide: Dp = TitleInset + HorizontalPadding
private val LargeTitleBottomPadding: Dp = 28.dp
private val MediumTitleBottomPadding: Dp = 24.dp
