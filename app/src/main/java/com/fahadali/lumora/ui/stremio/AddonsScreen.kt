@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.stremio

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.ParentalPin
import com.fahadali.lumora.data.stremio.Addon
import com.fahadali.lumora.data.stremio.SourcePrefs
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.m3e.components.rememberArt
import com.fahadali.lumora.ui.m3e.findActivity
import com.fahadali.lumora.ui.m3e.settings.IconStyle
import com.fahadali.lumora.ui.m3e.settings.LocalSettingsHost
import com.fahadali.lumora.ui.m3e.settings.MenuAction
import com.fahadali.lumora.ui.m3e.settings.MenuMark
import com.fahadali.lumora.ui.m3e.settings.NavigateMark
import com.fahadali.lumora.ui.m3e.settings.MessageDialog
import com.fahadali.lumora.ui.m3e.settings.RowIcon
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.Tone
import com.fahadali.lumora.ui.m3e.settings.entry
import com.fahadali.lumora.ui.m3e.settings.groupItemKey
import com.fahadali.lumora.ui.m3e.settings.rememberReorderState
import com.fahadali.lumora.ui.m3e.settings.rememberSettingsHost
import com.fahadali.lumora.ui.m3e.settings.reorderRow
import com.fahadali.lumora.ui.main.PlaylistHost
import com.fahadali.lumora.ui.settings.PinDialog
import com.fahadali.lumora.ui.settings.PinPrompt
import com.fahadali.lumora.ui.settings.pageLink
import com.fahadali.lumora.ui.settings.parsePinKey
import com.fahadali.lumora.ui.settings.pinKey
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch

private const val ADDONS = "addons"
private const val DIALOG_REMOVE = "remove|"

/**
 * What the parental PIN was asked for: removing an addon, or opening its Configure page.
 * (Adding by link asks it in InstallAddonDialog itself, R3-05.)
 */
private const val PIN_REMOVE = "addons:remove:"
private const val PIN_CONFIGURE = "addons:configure:"

/**
 * Settings › Stremio addons in Material 3 Expressive: the Stremio account, then Explore / Add /
 * Reload (and Restore while one of Stremio's own addons is missing), then the installed addons as a
 * card group dragged into order (first answers first), each with its menu (Configure, Pin, Remove),
 * then the note about Stremio's own addons. Follows the active Stremio profile (the page outlives
 * profile switches).
 */
@Composable
fun AddonsScreen(shell: PlaylistHost, onBack: () -> Unit) {
    val host = rememberSettingsHost(onBack)
    // Lumora light, as Explore addons (opened from here) and Settings: SettingsPage paints the page
    // light (the LumenHost's warm page base with its glow from the top) and, with no title colour,
    // wears Lumora's warm light (LumoraLightTheme), the same scheme Explore addons wears, so going
    // from one to the other changes nothing (round 2 critics, 2026-11-02: grey here, amber there).
    CompositionLocalProvider(LocalSettingsHost provides host) { AddonsPage(shell) }
}

@Composable
private fun AddonsPage(shell: PlaylistHost) {
    val context = LocalContext.current
    val app = context.app
    val activity = remember(context) { context.findActivity() as FragmentActivity }
    val host = LocalSettingsHost.current
    val res = context.resources
    val scope = rememberCoroutineScope()

    // The active Stremio profile (its own account and addons), or the last one used before it answers.
    val profileFlow = remember(shell) { shell.activePlaylist.mapNotNull { p -> p?.takeIf { it.isStremio }?.id }.distinctUntilChanged() }
    val activeProfile by profileFlow.collectAsStateWithLifecycle(-1L)
    val profileId = activeProfile.takeIf { it >= 0 } ?: app.stremioProfiles.lastProfile
    val stremio = remember(profileId) { app.stremioFor(profileId) }
    // Followed to rebuild; the page reads stremio.addons.value itself (a save shows in the same frame).
    val addonsNow by stremio.addons.collectAsStateWithLifecycle()
    LaunchedEffect(addonsNow) { host.changed() }

    // A sign-in (link or password, both survive a fold) ended: the account row says so.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(activity, owner) {
        activity.supportFragmentManager.setFragmentResultListener(StremioLinkDialog.KEY_RESULT, owner) { _, _ -> host.changed() }
        onDispose { activity.supportFragmentManager.clearFragmentResultListener(StremioLinkDialog.KEY_RESULT) }
    }

    /** The order on screen while a drag is going on (saved when the finger lifts). */
    var dragOrder by remember { mutableStateOf<List<String>?>(null) }
    val listState = rememberLazyListState()
    val prefix = groupItemKey(ADDONS, "")
    val reorder = rememberReorderState(
        listState = listState,
        group = ADDONS,
        onMove = { from, to ->
            val order = dragOrder ?: stremio.addons.value.map { it.manifestUrl }
            val i = order.indexOf(from.removePrefix(prefix))
            val j = order.indexOf(to.removePrefix(prefix))
            if (i >= 0 && j >= 0) dragOrder = order.toMutableList().apply { add(j, removeAt(i)) }
        },
        onDrop = {
            // The finger is up: saved (and pushed) once, and one reload.
            dragOrder?.let { order ->
                stremio.reorder(order)
                AddonsFragment.reloadSoon(app, profileId)
            }
            dragOrder = null
        },
    )

    fun pinned(): Set<String> = SourcePrefs.pins(app.settings.prefs, profileId)

    /** Gone at once (and from the account, when signed in); Undo puts it back where it was. */
    fun removeWithUndo(a: Addon) {
        val index = stremio.addons.value.indexOfFirst { it.manifestUrl == a.manifestUrl }
        if (!stremio.remove(a)) {
            host.snack(res.getString(R.string.addon_protected_cant_remove, a.manifest.name))
            return
        }
        AddonsFragment.reloadSoon(app, profileId)
        val repo = stremio
        val pid = profileId
        // (Undo can come after this page has gone: nothing in it may need the page.)
        host.snack(res.getString(R.string.addon_removed, a.manifest.name), res.getString(R.string.undo)) {
            repo.reinsert(a, index)
            AddonsFragment.reloadSoon(app, pid)
        }
    }

    /** The addon's own configure page in the browser ([base]: its address without manifest.json). */
    fun openConfigure(base: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$base/configure")))
        } catch (e: Exception) {
            // No browser to open it in: as before, nothing happens (but it is logged).
            android.util.Log.w("Lumora", "couldn't open $base/configure", e)
        }
    }

    /** Removing asks first while signed in (it reaches the Stremio account too: said in the dialog). */
    fun remove(a: Addon) {
        if (stremio.accountEmail != null) host.open(DIALOG_REMOVE + a.manifestUrl) else removeWithUndo(a)
    }

    /** [action] at once without a parental PIN; with one, the PIN first ([purpose]: what to do when it is right). */
    fun withPin(purpose: String, action: () -> Unit) {
        if (!ParentalPin(context).isSet) return action()
        host.open(pinKey(PinDialog.MODE_UNLOCK, -1, purpose))
    }

    /** The right PIN came back: do what it was asked for (the page may have been rebuilt meanwhile). */
    fun afterPin(purpose: String) {
        val (kind, rest) = when {
            purpose.startsWith(PIN_CONFIGURE) -> PIN_CONFIGURE to purpose.removePrefix(PIN_CONFIGURE)
            purpose.startsWith(PIN_REMOVE) -> PIN_REMOVE to purpose.removePrefix(PIN_REMOVE)
            else -> return
        }
        // The profile the PIN was asked for, its addon found again by its address.
        val pid = rest.substringBefore('|').toLongOrNull() ?: return
        if (pid != profileId) return
        val a = stremio.addons.value.firstOrNull { it.manifestUrl == rest.substringAfter('|') } ?: return
        if (kind == PIN_CONFIGURE) openConfigure(a.base) else remove(a)
    }

    fun actions(a: Addon): List<MenuAction> = buildList {
        // Configure changes what the addon is (its page sends a new install link back): behind the
        // parental PIN like adding one (R2-13).
        if (a.manifest.configurable) add(MenuAction(res.getString(R.string.addon_configure), Icons.Rounded.Settings) {
            withPin(PIN_CONFIGURE + profileId + "|" + a.manifestUrl) { openConfigure(a.base) }
        })
        // Same pins as the sources list (long-press a chip there): this addon's links come first.
        if (a.manifest.resources.any { it.name == "stream" }) {
            val on = a.manifest.name in pinned()
            add(MenuAction(res.getString(if (on) R.string.addon_unpin else R.string.addon_pin), Icons.Rounded.PushPin) {
                val set = pinned().toMutableSet().apply { if (on) remove(a.manifest.name) else add(a.manifest.name) }
                SourcePrefs.setPins(app.settings.prefs, profileId, set)
                host.snack(res.getString(if (on) R.string.sources_fav_off else R.string.sources_fav_on, a.manifest.name))
            })
        }
        // Cinemeta and friends belong to the Stremio account: not offered at all. With a parental
        // PIN, removing one asks it first (P43).
        if (!a.isProtected) add(MenuAction(res.getString(R.string.addon_remove), Icons.Rounded.Delete, destructive = true) {
            withPin(PIN_REMOVE + profileId + "|" + a.manifestUrl) { remove(a) }
        })
    }

    fun resourcesLabel(a: Addon): String = a.manifest.resources.mapNotNull {
        when (it.name) {
            "catalog" -> res.getString(R.string.res_catalog)
            "meta" -> res.getString(R.string.res_meta)
            "stream" -> res.getString(R.string.res_stream)
            "subtitles" -> res.getString(R.string.res_subtitles)
            else -> null
        }
    }.let { if (a.manifest.catalogs.isNotEmpty() && "catalog" !in a.manifest.resources.map { r -> r.name }) it + res.getString(R.string.res_catalog) else it }
        .distinct().joinToString(", ")


    SettingsPage(
        title = stringResource(R.string.stremio_addons),
        listState = listState,
        reorder = reorder,
        // No + in the bar: "Add addon" is a row of the page (it was both).
    ) {
        // The open dialog: a PIN, or removing one while signed in.
        host.dialog?.let { key ->
            parsePinKey(key)?.let { (mode, profile, purpose) ->
                dialog(key) { PinPrompt(mode, profile) { event -> if (event == PinDialog.EVENT_UNLOCKED && purpose != null) afterPin(purpose) } }
            }
            if (key.startsWith(DIALOG_REMOVE)) dialog(key) {
                val a = stremio.addons.value.firstOrNull { it.manifestUrl == key.removePrefix(DIALOG_REMOVE) }
                if (a == null) LaunchedEffect(Unit) { host.dismiss() } else MessageDialog(
                    title = a.manifest.name,
                    text = res.getString(R.string.addon_remove_account_note),
                    confirm = res.getString(R.string.addon_remove) to { removeWithUndo(a) },
                    dismissLabel = res.getString(android.R.string.cancel),
                )
            }
        }

        val providers = addonsNow.count { addon -> addon.manifest.resources.any { it.name == "stream" } }
        if (providers == 0) {
            group("missing_streams") {
                pageLink("find_streams", res.getString(R.string.addon_missing_streams),
                    res.getString(R.string.addon_find_streams), Icons.Rounded.Explore, IconStyle.TONAL, Tone.PRIMARY) {
                    context.startActivity(ExploreAddonsActivity.intent(context, profileId))
                }
            }
        }

        // ── The account ──
        val email = stremio.accountEmail
        group("account") {
            entry(
                key = "account",
                title = res.getString(if (email == null) R.string.stremio_sign_in else R.string.stremio_account),
                subtitle = AnnotatedString(email?.let { res.getString(R.string.stremio_signed_in_as, it) } ?: res.getString(R.string.stremio_sign_in_summary)),
                leading = { RowIcon(Icons.Rounded.Person, IconStyle.TONAL, Tone.PRIMARY) },
                // Signed out: the row goes to the sign-in flow (a chevron, like Settings' page
                // rows). Signed in: a tap opens its menu (Sync, Sign out), so it shows the more mark.
                trailing = { if (email == null) NavigateMark() else MenuMark() },
                maxLines = 3,
                menu = if (email == null) null else {
                    {
                        listOf(
                            MenuAction(res.getString(R.string.stremio_sync), Icons.Rounded.Sync) {
                                AddonsFragment.sync(context, scope = null, onDone = { host.changed() }, profileId = profileId)
                            },
                            MenuAction(res.getString(R.string.stremio_sign_out), Icons.AutoMirrored.Rounded.Logout) {
                                stremio.signOut()
                                host.changed()
                            },
                        )
                    }
                },
                menuOnClick = true,
            ) {
                AddonsFragment.promptSignIn(context, null, profileId = profileId)
            }
        }

        // ── Explore and add ──
        group("manage") {
            // Opens its own page: Settings' page row, chevron and all.
            if (providers > 0) pageLink("explore", res.getString(R.string.r2acc_explore_title), res.getString(R.string.r2acc_explore_row_summary),
                Icons.Rounded.Explore, IconStyle.TONAL, Tone.PRIMARY) {
                context.startActivity(ExploreAddonsActivity.intent(context, profileId))
            }
            // With a parental PIN set, the install dialog asks it itself (R3-05).
            link("add", res.getString(R.string.addon_add), null, Icons.Rounded.Add, IconStyle.TONAL, Tone.PRIMARY) {
                pasteInstall(activity, profileId)
            }
        }

        // ── The installed addons, dragged into order ──
        val installed = stremio.addons.value.let { list ->
            val order = dragOrder ?: return@let list
            val byUrl = list.associateBy { it.manifestUrl }
            order.mapNotNull { byUrl[it] } + list.filter { it.manifestUrl !in order }
        }
        val pins = pinned()
        if (installed.isNotEmpty()) header(res.getString(R.string.m3e_addons_installed), key = ADDONS)
        group(ADDONS) {
            installed.forEachIndexed { i, a ->
                val m = a.manifest
                val subtitle = listOfNotNull(
                    res.getString(R.string.addon_protected_note).takeIf { a.isProtected },
                    res.getString(R.string.addon_pinned_note).takeIf { m.name in pins },
                    // The version sits on the "Provides" line (a trailing tag stood alone at the
                    // top right, away from the title); Stremio's own say so in their note above.
                    listOfNotNull(m.version.takeIf { it.isNotBlank() }?.let { "v$it" }, res.getString(R.string.addon_resources, resourcesLabel(a)))
                        .joinToString(" · "),
                    m.description?.takeIf { it.isNotBlank() },
                ).joinToString("\n")
                val moves = buildList<Pair<String, () -> Unit>> {
                    fun move(to: Int) {
                        val urls = installed.map { it.manifestUrl }.toMutableList()
                        urls.add(to.coerceIn(0, urls.lastIndex), urls.removeAt(i))
                        stremio.reorder(urls)
                        AddonsFragment.reloadSoon(app, profileId)
                    }
                    if (i > 0) add(res.getString(R.string.r2hp_move_up) to { move(i - 1) })
                    if (i < installed.lastIndex) add(res.getString(R.string.r2hp_move_down) to { move(i + 1) })
                }
                reorderRow(
                    key = a.manifestUrl,
                    title = m.name,
                    subtitle = subtitle,
                    reorder = reorder,
                    draggable = installed.size > 1,
                    moves = moves,
                    // One identity per addon: Explore's tile (its logo, else its initials on its own colours).
                    leading = { AddonTile(m.logo, m.name, INSTALLED_TILE) },
                    // A tap opens the addon's menu (Configure, Pin, Remove): the more mark says so.
                    // Stremio's own catalog-only addons (Cinemeta) have nothing in it: no mark,
                    // their "part of Stremio" note says why.
                    trailing = if (actions(a).isNotEmpty()) ({ MenuMark() }) else null,
                    menu = { actions(a) },
                    menuOnClick = true,
                )
            }
        }
        description(res.getString(R.string.addons_note_builtin))
        group("maintenance") {
            link("reload", res.getString(R.string.addons_reload), null, Icons.Rounded.Refresh, IconStyle.TONAL, Tone.PRIMARY) {
                AddonsFragment.reload(context)
            }
            val have = stremio.addons.value.map { it.manifestUrl }.toSet()
            if (Stremio.DEFAULT_ADDONS.any { it !in have }) {
                link("restore", res.getString(R.string.addons_restore), null, Icons.Rounded.Restore, IconStyle.TONAL, Tone.PRIMARY) {
                    scope.launch {
                        stremio.restoreDefaults()
                        AddonsFragment.reload(context)
                        host.snack(res.getString(R.string.addons_restored))
                    }
                }
            }
        }
    }
}

/** The paste-a-link dialog, installing into [profileId] (it asks the parental PIN itself). */
private fun pasteInstall(activity: FragmentActivity, profileId: Long) {
    if (!InstallAddonDialog.show(activity, null, profileId.takeIf { it >= 0 })) {
        AddonsFragment.promptInstall(activity, null, null)
    }
}

/** An installed addon's identity tile (Explore's AddonTile) in the list. */
private val INSTALLED_TILE = 40.dp
