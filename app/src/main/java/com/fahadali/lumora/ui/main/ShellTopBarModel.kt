package com.fahadali.lumora.ui.main

import android.app.Activity
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.vector.ImageVector
import com.fahadali.lumora.R
import com.fahadali.lumora.data.download.DownloadSummary
import com.fahadali.lumora.ui.common.ChipEditor
import com.fahadali.lumora.ui.m3e.components.LumoraIcons
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One action of the top strip: its id (R.id.action_*), its name and its Material Symbol. */
data class ShellAction(val id: Int, val title: String, val icon: ImageVector)

/**
 * What the top strip shows (W2-SHELL): it replaced the SESL toolbar's menu_shell, its Menu mirror,
 * the ghost Views and lastChipTap. MainActivity builds it ([ShellTopBarModel.update]) whenever the
 * section, the source, the profile's picture or the downloads change; the strip renders it.
 *
 * - [back]: a back button at the start (the sub pages: Movie / Series categories, the guide);
 * - [actions]: the end side's buttons in the user's order (ChipEditor), the profile excluded;
 * - [profile]: the avatar the actions fold into (its picture: AvatarDrawable or a photo);
 * - [profileTint]: the profile's own colour pair under a character / initial (W4-PROFILE: the
 *   profile's tile, the IPTV playlist's colour), null for a photo or the placeholder;
 * - [download]: THIS profile's running downloads' progress (a wavy ring on the avatar; W6-DLVISIBLE:
 *   from Downloads.summaryFor, never another profile's), null when none run.
 *
 * It is the strip's logical content whatever the profile button's place: with the button at the
 * bottom ([ShellProfilePlacement]) the strip draws only [back] and the FAB menu draws the rest.
 */
data class ShellTopBar(
    val back: Boolean = false,
    val actions: List<ShellAction> = emptyList(),
    val profileTitle: String = "",
    val profile: Drawable? = null,
    val profileTint: Pair<Int, Int>? = null,
    val download: Float? = null,
)

/** The top strip's state, built in MainActivity. */
class ShellTopBarModel {
    private val _state = MutableStateFlow(ShellTopBar())
    val state: StateFlow<ShellTopBar> = _state

    val value: ShellTopBar get() = _state.value

    fun update(transform: (ShellTopBar) -> ShellTopBar) {
        _state.value = transform(_state.value)
    }
}

/**
 * Which actions a section shows (the old updateMenu rules, unchanged), pure so ShellScreenTest can
 * read them: the guide / multi-view / play-a-link on Live TV (IPTV only: Stremio channels have no
 * EPG and resolve one at a time), all categories on Movies / Series, edit rows on the hero pages,
 * downloads and switch source in the hero pages' strip (the user may hide them: ChipEditor),
 * settings always. Search's page has none but settings and no profile. W6-DLVISIBLE: Downloads is
 * on every page's strip while THIS profile has a download that needs it ([downloadsBusy]: running,
 * queued, waiting for Wi-Fi, or failed), whatever Top bar buttons says; finished and paused ones
 * alone follow Top bar buttons (a user who hid Downloads doesn't see it come back for good because
 * a film sits downloaded for months).
 */
object ShellTopBarRules {
    /**
     * The profile's downloads ask for the Downloads button now (W6-DLVISIBLE): something running,
     * queued (to run, or waiting for Wi-Fi) or failed. Finished and paused ones alone don't: they
     * follow the user's Top bar buttons.
     */
    fun downloadsBusy(s: DownloadSummary): Boolean = s.active > 0 || s.waitingForWifi > 0 || s.failed > 0

    /** In the order the strip had them (menu_shell.xml's), before the user's own order. */
    fun actionIds(section: Int, stremio: Boolean, heroPage: Boolean, downloadsBusy: Boolean): List<Int> {
        val live = section == R.id.nav_live
        val search = section == R.id.nav_search_results
        val strip = heroPage && !search
        val out = ArrayList<Int>()
        if (live && !stremio) {
            out += R.id.action_guide
            out += R.id.action_link
            out += R.id.action_multiview
        }
        if (section == R.id.nav_movies || section == R.id.nav_series) out += R.id.action_categories
        if (strip) {
            out += R.id.action_edit_rows
            out += R.id.action_downloads
            out += R.id.action_switch_source
        } else if (downloadsBusy) {
            // A Downloads button joins the strip while this profile's downloads need it.
            out += R.id.action_downloads
        }
        out += R.id.action_settings
        return out
    }

    /** The profile avatar is in the strip (not on Search's page). */
    fun showsProfile(section: Int): Boolean = section != R.id.nav_search_results

    /**
     * [ids] as the strip shows them: the user's order and hidden buttons, and Downloads back (even
     * hidden) while this profile's downloads need it ([downloadsBusy]).
     */
    fun arranged(activity: Activity, ids: List<Int>, downloadsBusy: Boolean): List<Int> =
        withDownloads(ChipEditor.arrangeIds(activity, ids), downloadsBusy)

    /** [arranged]'s last step, pure: Downloads at the end while the downloads need it and it was hidden. */
    fun withDownloads(arranged: List<Int>, downloadsBusy: Boolean): List<Int> =
        if (downloadsBusy && R.id.action_downloads !in arranged) arranged + R.id.action_downloads else arranged

    fun action(activity: Activity, id: Int, stremio: Boolean): ShellAction = ShellAction(id, titleOf(activity, id, stremio), symbolFor(id))

    private fun titleOf(activity: Activity, id: Int, stremio: Boolean): String = activity.getString(
        when (id) {
            R.id.action_guide -> R.string.tv_guide
            R.id.action_link -> R.string.play_link
            R.id.action_multiview -> R.string.multiview
            R.id.action_add -> R.string.add_playlist
            R.id.action_categories -> R.string.all_categories
            R.id.action_edit_rows -> R.string.edit_rows
            R.id.action_downloads -> R.string.downloads
            R.id.action_switch_source -> if (stremio) R.string.switch_to_iptv else R.string.switch_to_stremio
            R.id.action_search -> R.string.search
            R.id.action_profile -> R.string.profile
            else -> R.string.settings
        },
    )

    /**
     * The Material Symbol for an action (the kit's meanings), all in ONE line style
     * ([LumoraIcons.Toolbar]: the outlined glyphs; the filled gear sat heavy beside them).
     */
    fun symbolFor(id: Int): ImageVector = when (id) {
        R.id.action_downloads -> LumoraIcons.Toolbar.downloads
        R.id.action_switch_source -> LumoraIcons.Toolbar.switchSource
        R.id.action_edit_rows -> LumoraIcons.Toolbar.editRows
        // "All categories": a list (the shapes symbol read as a toy, not a list of genres).
        R.id.action_categories -> LumoraIcons.Toolbar.categories
        R.id.action_guide -> LumoraIcons.Toolbar.guide
        R.id.action_multiview -> LumoraIcons.Toolbar.multiView
        R.id.action_link -> LumoraIcons.Toolbar.link
        R.id.action_add -> LumoraIcons.Toolbar.add
        R.id.action_search -> LumoraIcons.Toolbar.search
        else -> LumoraIcons.Toolbar.settings
    }
}

/**
 * The colour under an IPTV playlist's initial in the shell (round 1 critics: the palette's colour
 * by id came out as a saturated indigo / violet "G", the only cold One UI purple on a title-coloured
 * page). An initial is not a colour the user picked (unlike a Stremio profile's tile), so the shell
 * paints it in the page's scheme: Lumora's dark primary container (M3 dark tone 30, light ink), with
 * the white letter on it. A Stremio character keeps its own colour; a photo has none. Pure.
 */
object ShellProfileTint {
    /** [d] (unwrapped first, CLAUDE.md "Drawables / icons") is an IPTV playlist's initial. */
    fun isLetter(d: Drawable?): Boolean {
        var raw: Drawable? = d
        while (raw is android.graphics.drawable.DrawableWrapper) raw = raw.drawable
        return (raw as? AvatarDrawable)?.isLetter == true
    }

    /**
     * The pair under [drawable]: the scheme's [container] for an initial (flat, as MainActivity's
     * letterTint gives it to the FAB and the flight: one profile never shows two colours), else the
     * profile's own [tint].
     */
    fun resolve(drawable: Drawable?, tint: Pair<Int, Int>?, container: Int?): Pair<Int, Int>? =
        if (container != null && isLetter(drawable)) container to container else tint
}

/**
 * Where the profile button is (Settings › Appearance › Profile button, W4-PROFILE): [TOP] the
 * strip's avatar (the default), [BOTTOM] an M3E FAB menu above the bottom bar (ShellProfileFab).
 * Pure, so ShellProfilePlacementTest reads the rules.
 */
object ShellProfilePlacement {
    const val KEY = "profile_button_position"
    const val TOP = "top"
    const val BOTTOM = "bottom"

    /** The saved place; anything unknown (or nothing saved) is [TOP]. */
    fun of(value: String?): String = if (value == BOTTOM) BOTTOM else TOP

    fun isBottom(prefs: android.content.SharedPreferences): Boolean = of(prefs.getString(KEY, TOP)) == BOTTOM

    /** What the top strip draws: everything at the top; at the bottom only the back button (sub pages). */
    fun strip(bar: ShellTopBar, bottom: Boolean): ShellTopBar =
        if (!bottom) bar else bar.copy(actions = emptyList(), profile = null, profileTint = null, download = null)

    /** The FAB is there: at the bottom, on every page that has the profile (never on Search). */
    fun showsFab(bottom: Boolean, section: Int): Boolean = bottom && ShellTopBarRules.showsProfile(section)

    /**
     * The FAB menu's items, top to bottom: exactly the strip's actions in the strip's order (the
     * user's ChipEditor order, ShellTopBarRules' visibility), then the profile entry
     * ([R.id.action_profile]) nearest the button. Empty when there is no FAB.
     */
    fun fabItems(bar: ShellTopBar, bottom: Boolean, section: Int): List<Int> =
        if (!showsFab(bottom, section)) emptyList() else bar.actions.map { it.id } + R.id.action_profile
}
