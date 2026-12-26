@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.playlists

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.m3e.components.lumoraGlow
import com.fahadali.lumora.ui.m3e.legibleOnContainer
import com.fahadali.lumora.ui.m3e.legibleOnPrimary
import com.fahadali.lumora.ui.m3e.wcagContrast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import kotlin.math.abs
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.ExpiryNotice
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.ui.m3e.settings.EmptyState
import com.fahadali.lumora.ui.m3e.settings.IconStyle
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.MenuAction
import com.fahadali.lumora.ui.m3e.settings.RowIcon
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.Tone
import com.fahadali.lumora.ui.m3e.settings.entry
import com.fahadali.lumora.ui.m3e.settings.rememberSettingsHost
import com.fahadali.lumora.ui.main.PlaylistHost

/** One row of the page: the playlist, whether it is the one in use, and whether it is importing. */
internal data class PlaylistRow(val playlist: PlaylistEntity, val active: Boolean, val refreshing: Boolean)

/** The page's rows from the table, the one in use, the imports running and the deletes waiting out their Undo. */
internal fun playlistRows(all: List<PlaylistEntity>, activeId: Long?, busy: Set<Long>, pending: Set<Long>): List<PlaylistRow> {
    // The Stremio source is managed under Stremio addons, not here; a playlist waiting out its
    // Undo is already gone from the page.
    val inUse = PlaylistUndo.inUse(all, activeId, pending)
    return PlaylistUndo.shown(all, pending).map { PlaylistRow(it, it.id == inUse, it.id in busy) }
}

/**
 * Settings › Playlists (P49) in Material 3 Expressive: "In use" and "Other playlists" as card
 * groups, an icon per kind (Xtream login, M3U link, M3U file) and the pencil that edits. Tap another
 * one: it becomes the one in use (you stay here). Tap the one in use, or long-press any: its menu
 * (an M3 dropdown at the row): Open, Edit, Refresh, Account info, Delete. Delete takes the row away
 * at once with Undo on the page's snackbar ([PlaylistDialogs.deleteWithUndo]). Add (the bar's +, or
 * the empty page's button) opens the add sheet.
 */
@Composable
fun PlaylistsScreen(shell: PlaylistHost, onBack: () -> Unit) {
    val host = rememberSettingsHost(onBack)
    CompositionLocalProvider(LocalSettingsHost provides host) { PlaylistsPage(shell) }
}

@Composable
private fun PlaylistsPage(shell: PlaylistHost) {
    val context = LocalContext.current
    val host = LocalSettingsHost.current
    // Null until the table has answered: never "No playlists yet" before that.
    val nullable = shell.playlistsOrNull
    val all: List<PlaylistEntity>? =
        if (nullable != null) nullable.collectAsStateWithLifecycle().value else shell.playlists.collectAsStateWithLifecycle().value
    val active by shell.activePlaylist.collectAsStateWithLifecycle()
    val busy by shell.refreshing.collectAsStateWithLifecycle()
    val importing by com.fahadali.lumora.data.ImportProgress.all.collectAsStateWithLifecycle()
    val pending by PlaylistDeletes.pending.collectAsStateWithLifecycle()
    val rows = all?.let { playlistRows(it, active?.id, busy, pending) }
    LaunchedEffect(rows) { host.changed() }
    val res = context.resources
    // "Ends in 3 days" in a real warning tone, worked out once per scheme ([WarningMemo]).
    val warnings = remember { WarningMemo() }

    fun menu(p: PlaylistEntity): List<MenuAction> = buildList {
        add(MenuAction(res.getString(R.string.open), Icons.AutoMirrored.Rounded.OpenInNew) {
            // That playlist in use (if it isn't), and Home.
            val settings = context.app.settings
            if (settings.activePlaylistId != p.id) settings.activePlaylistId = p.id
            shell.goHome()
        })
        add(MenuAction(res.getString(R.string.r3_lists_menu_edit), Icons.Rounded.Edit) { shell.dialogs.showEdit(p) })
        add(MenuAction(res.getString(R.string.refresh), Icons.Rounded.Refresh) { shell.dialogs.refresh(p) })
        if (p.isXtream) add(MenuAction(res.getString(R.string.r3_lists_menu_account), Icons.Rounded.Info) {
            // Already on the page that switches: its "Switch playlist" just closes it.
            shell.dialogs.showAccount(p, onPlaylistsPage = true) {}
        })
        add(MenuAction(res.getString(R.string.delete), Icons.Rounded.Delete, destructive = true) {
            shell.dialogs.deleteWithUndo(p) { text, undo, onUndo, onGone -> host.snack(text, undo, onDismissed = onGone, onAction = onUndo) }
        })
    }

    SettingsPage(
        title = stringResource(R.string.playlists),
        actions = {
            IconButton(onClick = { shell.dialogs.showAddChooser() }, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.add_playlist))
            }
        },
        empty = if (rows != null) {
            {
                EmptyState(
                    Icons.AutoMirrored.Rounded.PlaylistPlay,
                    stringResource(R.string.no_playlists),
                    stringResource(R.string.no_playlists_hint),
                    stringResource(R.string.add_playlist) to { shell.dialogs.showAddChooser() },
                )
            }
        } else null,
    ) {
        if (rows.isNullOrEmpty()) return@SettingsPage
        // The problem colours come from the scheme the page is DRAWN in (pageColors: Lumora light,
        // or the title's), never MaterialTheme read up here, outside SettingsPage: that is the
        // graphite around the page, so the warning came out the amber of the page's subheaders and
        // in-use badge, and "Expired" the graphite's red (round 2 critics, 2026-11-06).
        // A real warning tone (round 1 critics: tertiary is cream in the neutral scheme, so "Ends
        // in 3 days" read as bold body text), never the page's own accent (round 1, 2026-11-05),
        // made to read on the row's card.
        val error = pageColors.error
        val warning = warnings.of(pageColors.primary, com.fahadali.lumora.ui.m3e.settings.settingsCardOf(pageColors))
        val inUse = rows.filter { it.active }
        val others = rows.filterNot { it.active }
        fun rowsOf(list: List<PlaylistRow>, groupKey: String) = group(groupKey) {
            for (r in list) {
                val p = r.playlist
                entry(
                    key = p.id.toString(),
                    title = p.name,
                    subtitle = summary(context, r, error, warning, importing[p.id]),
                    leading = { if (r.active) InUseIcon(playlistIcon(p)) else RowIcon(playlistIcon(p), IconStyle.TONAL, Tone.SECONDARY) },
                    trailing = {
                        // The one in use: the pencil in the page accent's tonal circle (the row's
                        // emphasis, with its filled accent icon); the others: a plain icon button.
                        if (r.active) {
                            FilledTonalIconButton(
                                onClick = { shell.dialogs.showEdit(p) },
                                shapes = IconButtonDefaults.shapes(),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.edit_playlist))
                            }
                        } else {
                            IconButton(onClick = { shell.dialogs.showEdit(p) }, shapes = IconButtonDefaults.shapes()) {
                                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.edit_playlist))
                            }
                        }
                    },
                    maxLines = 3,
                    menu = { menu(p) },
                    // The one in use: a tap opens its menu. Another one: a tap makes it the one in use.
                    menuOnClick = r.active,
                ) {
                    context.app.settings.activePlaylistId = p.id
                    host.snack(res.getString(R.string.now_using, p.name))
                }
            }
        }
        if (inUse.isNotEmpty()) {
            header(res.getString(R.string.r3_lists_in_use), key = "in_use")
            rowsOf(inUse, "in_use")
            // Under "In use", the rest are the other ones; with none in use, just the card.
            if (others.isNotEmpty()) header(res.getString(R.string.r3_lists_other_playlists), key = "others")
        }
        rowsOf(others, "others")
    }
}

/**
 * The in-use playlist's icon: the page accent itself (primary fill, onPrimary glyph) where the other
 * rows have a secondaryContainer circle, with Lumora light's glow around it, so the row in use reads
 * as the one that is on (round 1 critics: the "In use" card had no emphasis). Static: nothing per frame.
 */
@Composable
private fun InUseIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(40.dp)
            .lumoraGlow(CircleShape, selected = true)
            .clip(CircleShape)
            .background(cs.primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = legibleOnPrimary(cs.primary, cs.onPrimary))
    }
}

/**
 * [warningTone] for the scheme the page was last built in: the page is built again on every change
 * (a setting, a refresh, the theme's fade), the tone only when the scheme's primary or card changes.
 */
private class WarningMemo {
    private var primary = Color.Unspecified
    private var card = Color.Unspecified
    private var tone = Color.Unspecified

    fun of(primary: Color, card: Color): Color {
        if (tone == Color.Unspecified || primary != this.primary || card != this.card) {
            tone = warningTone(primary, card)
            this.primary = primary
            this.card = card
        }
        return tone
    }
}

/** "Ends in 3 days" on a page whose accent is not warm: a warm amber (tone ~80). */
private val WARNING_AMBER = Color(0xFFFFB95C)

/**
 * "Ends in 3 days" on a page whose accent is amber (Lumora light with no title, the Playlists page's
 * usual look): a deep, saturated orange, darker and redder than the pale amber accent and apart
 * from the error colour's pale coral ("Expired").
 */
private val WARNING_ORANGE = Color(0xFFFF6E3A)

/**
 * The warning step before the error colour's "Expired": of [WARNING_AMBER] and [WARNING_ORANGE], the
 * one whose hue is further from the page's [primary] (a warning must never read as the accent: the
 * subheaders, the in-use badge), then lifted only as far as text needs on the row's dark [card]
 * (4.5:1, DESIGN_IDENTITY B.4's accent-as-text rule): the 7:1 container rule lifted every warm hue
 * to the same pale tone 80, where amber, orange and the error's coral look alike. A primary with
 * next to no chroma (the graphite) takes the amber. Internal for the test.
 */
internal fun warningTone(primary: Color, card: Color): Color {
    val p = Hct.fromInt(primary.toArgb())
    fun gap(c: Color): Double {
        val d = abs(Hct.fromInt(c.toArgb()).hue - p.hue) % 360.0
        return if (d > 180.0) 360.0 - d else d
    }
    val pick = if (p.chroma < NEUTRAL_CHROMA) WARNING_AMBER else maxOf(WARNING_AMBER, WARNING_ORANGE, compareBy(::gap))
    val c = card.toArgb() or 0xFF000000.toInt()
    // Always dark here; a light card (never, kept safe) takes the container rule.
    if (Hct.fromInt(c).tone >= 50.0) return legibleOnContainer(card, pick)
    val hct = Hct.fromInt(pick.toArgb())
    var tone = hct.tone
    var out = pick.toArgb()
    while (wcagContrast(out, c) < WARNING_CONTRAST && tone < 100.0) {
        tone = minOf(100.0, tone + 2.0)
        out = hct.withTone(tone).toInt()
    }
    return Color(out)
}

/** Below this chroma the page's primary has no hue to clash with (the graphite). */
private const val NEUTRAL_CHROMA = 16.0

/** The warning's least contrast on its card: text (WCAG AA, DESIGN_IDENTITY B.4). */
private const val WARNING_CONTRAST = 4.5

/**
 * The row's second line: "Updating…" while it imports, else what it holds and when it was updated.
 * A subscription that is ending says so first. Problems stand out from the grey: "Expired" and a
 * failed update ("Error: HTTP 404") in the page scheme's error colour, "Ends in 3 days" in the
 * warning tone ([warningTone] of the page's own scheme), both a step bolder.
 */
private fun summary(context: android.content.Context, r: PlaylistRow, error: Color, warning: Color, step: com.fahadali.lumora.data.ImportProgress.Step?): AnnotatedString {
    val p = r.playlist
    val res = context.resources
    val expiry = ExpiryNotice.state(p)
    val ending: AnnotatedString? = when (expiry) {
        ExpiryNotice.State.SOON -> ExpiryNotice.daysLeft(p)?.let { flagged(keepTogether(res.getQuantityString(R.plurals.r2acc_ends_in, it, it)), warning) }
        ExpiryNotice.State.EXPIRED -> flagged(res.getString(R.string.r2acc_expired), error)
        ExpiryNotice.State.OK -> null
    }
    val parts: List<CharSequence?> = when {
        r.refreshing -> listOf(step?.let { com.fahadali.lumora.data.ImportProgress.line(context, it) } ?: res.getString(R.string.updating))
        p.lastError != null -> listOf(ending, flagged(keepTogether(playlistError(res, p.lastError)), error))
        p.updatedAt == 0L -> listOf(ending, res.getString(R.string.never_updated))
        else -> listOf(
            ending,
            res.getString(R.string.items_updated, p.channelCount, DateUtils.getRelativeTimeSpanString(p.updatedAt)),
            // The server's own word, unless it only repeats ours ("Expired").
            p.accountStatus?.takeIf {
                !it.equals("Active", ignoreCase = true) && !(expiry == ExpiryNotice.State.EXPIRED && it.equals("Expired", ignoreCase = true))
            },
            p.expiresAt?.takeIf { ending == null }?.let {
                res.getString(R.string.expires_on, DateUtils.formatDateTime(context, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR))
            },
            p.maxConnections?.let { res.getQuantityString(R.plurals.connections, it, it) },
        )
    }
    return buildAnnotatedString {
        for (part in parts) {
            if (part.isNullOrEmpty()) continue
            // The dot sticks to the part before it and a line only breaks after it, and a short
            // part never breaks inside ("· 2" ended a line with "connections" alone under it).
            if (length > 0) append("\u00A0· ")
            if (part is AnnotatedString) append(part) else append(keepTogether(part.toString()))
        }
    }
}

/** A part of the line that is a problem: in its role's colour, medium weight. */
private fun flagged(text: String, color: Color): AnnotatedString =
    buildAnnotatedString { withStyle(SpanStyle(color = color, fontWeight = FontWeight.Medium)) { append(text) } }

/** A short part's spaces made non-breaking (a long one, an error message, may still wrap). */
private fun keepTogether(part: String): String =
    if (part.length <= KEEP_TOGETHER_MAX) part.replace(' ', '\u00A0') else part

/** Parts up to this long ("2 connections", "Expires 3 Mar 2027") stay on one line. */
private const val KEEP_TOGETHER_MAX = 28

/**
 * Why a playlist's last update failed, in words: what a bare "HTTP 404" means for the person whose
 * playlist it is, with the code kept for their provider. Anything else is said as it came.
 */
internal fun playlistError(res: android.content.res.Resources, raw: String): String {
    val code = HTTP_ONLY.matchEntire(raw.trim())?.groupValues?.get(1)?.toIntOrNull()
    val words = when (code) {
        404, 410 -> R.string.playlist_error_gone
        401, 403 -> R.string.playlist_error_refused
        in 500..599 -> R.string.playlist_error_server
        else -> R.string.last_error
    }
    return res.getString(words, raw)
}

private val HTTP_ONLY = Regex("""HTTP (\d{3})""")
