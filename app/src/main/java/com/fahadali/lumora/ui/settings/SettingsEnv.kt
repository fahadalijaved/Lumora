package com.fahadali.lumora.ui.settings

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.text.format.DateUtils
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.fragment.app.FragmentActivity
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.ExpiryNotice
import com.fahadali.lumora.data.Lang
import com.fahadali.lumora.data.ParentalPin
import com.fahadali.lumora.data.Settings
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.stremio.StremioProfiles
import com.fahadali.lumora.ui.main.AvatarDrawable
import com.fahadali.lumora.ui.main.MainActivity
import com.fahadali.lumora.ui.main.PlaylistHost

/**
 * What the Settings pages know about the screen they are on: the playlist / profile in use (from
 * the [shell], the same state the main screen has), the saved values, and the old SettingsFragment's
 * helpers (which mode the page is in, whose settings these are, the PIN lines, the language lists).
 * No Compose here: the pages call these while they are built.
 */
class SettingsEnv(
    val activity: FragmentActivity,
    val shell: PlaylistHost,
    /** Two-pane Settings: shows a page beside the list instead of opening it (true: handled). */
    private val inPane: ((SettingsActivity.Page) -> Boolean)? = null,
) {
    val app get() = activity.app
    val prefs get() = app.settings.prefs
    val pinStore get() = ParentalPin(activity)

    fun s(id: Int, vararg args: Any): String = activity.getString(id, *args)
    fun array(id: Int): List<String> = activity.resources.getStringArray(id).toList()

    fun open(page: SettingsActivity.Page) {
        if (inPane?.invoke(page) != true) SettingsActivity.open(activity, page)
    }

    /**
     * Which mode the page is in. The active id and the last Stremio profile are both written
     * synchronously the moment they change, so they can be trusted before the database has
     * answered (the page must not draw the IPTV rows first and swap them a moment later).
     */
    fun isStremioNow(): Boolean {
        val id = app.settings.activePlaylistId
        if (!shell.listsReady) return id >= 0 && id == app.stremioProfiles.lastProfile
        return shell.playlists.value.firstOrNull { it.id == id }?.isStremio ?: (shell.activePlaylist.value?.isStremio == true)
    }

    /** The row whose settings these are, once the table has answered (null before). */
    val owner: PlaylistEntity? get() = if (shell.listsReady) shell.activePlaylist.value else null

    /** The Stremio profile in use, by name (the accounts and the addons are kept per profile). */
    val profileName: String? get() = owner?.takeIf { it.isStremio }?.name

    /** The active Stremio profile (tracker accounts, profile lock); null in IPTV. */
    val stremioProfile: PlaylistEntity? get() = shell.activePlaylist.value?.takeIf { it.isStremio }

    /** The parental PIN's line, saying what it guards in the mode on screen (R2-12, P43). */
    fun pinSummary(stremio: Boolean): String = s(
        when {
            stremio && pinStore.isSet -> R.string.r2pf_pin_on_stremio
            stremio -> R.string.r2pf_pin_off_stremio
            pinStore.isSet -> R.string.pref_pin_on
            else -> R.string.pref_pin_off
        },
    )

    /** A list value's entry ("" or unknown: null). */
    fun entryOf(pref: SettingsKeys.Str): String? {
        val v = pref.get(prefs) ?: return null
        val i = array(pref.values).indexOf(v)
        return if (i >= 0) array(pref.entries).getOrNull(i) else null
    }

    // ── Languages (a list of languages, not a code to type) ──

    /** (code, name) for the audio or subtitle language list; a code typed in the old free-text field stays. */
    fun languageChoices(audio: Boolean): List<Pair<String, String>> {
        val phone = Lang.name(java.util.Locale.getDefault().language)
        val codes = Lang.CHOICES.sortedBy { Lang.name(it) }
        val first = if (audio) {
            listOf("" to s(R.string.lang_device, phone), Settings.AUDIO_ORIGINAL to s(R.string.lang_original))
        } else listOf("" to s(R.string.lang_same_as_audio))
        val value = (if (audio) SettingsKeys.AUDIO_LANGUAGE else SettingsKeys.SUBTITLE_LANGUAGE).get(prefs)
        val extra = value?.takeIf { it.isNotBlank() && it !in codes && first.none { f -> f.first == it } }
        return first + codes.map { it to Lang.name(it) } + listOfNotNull(extra?.let { it to Lang.name(it) })
    }

    // ── Theme ──

    fun appIsDark() =
        (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** What the cards say is set now (their page's contents where there is nothing to say). */
    fun subtitlesLine(): String {
        val language = SettingsKeys.AUDIO_LANGUAGE.get(prefs)?.takeIf { it.length in 2..3 }?.let { Lang.name(it) }
        return listOfNotNull(s(R.string.pref_subtitles) + ": " + s(if (SettingsKeys.SUBTITLES_ON.get(prefs)) R.string.on else R.string.off), language).joinToString(" \u00b7 ")
    }

    fun downloadsLine(): String {
        val n = app.downloads.items.value.size
        return if (n > 1) s(R.string.downloads_n, n) else s(R.string.settings_downloads_summary)
    }

    // ── The profile card (R3-08, P48): whose settings these are ──

    class Card(
        val title: String?,
        val summary: String?,
        /** The summary is the red "Expired". */
        val expired: Boolean,
        val avatar: ImageBitmap?,
        val tapLabel: String,
        /** What the avatar was drawn from (a repeat is free: no photo decoded again). */
        val avatarKey: Any,
        /** The colour of its picture ([com.fahadali.lumora.ui.main.ProfileLight]); null: the page's. */
        val light: Int? = null,
    )

    /**
     * Stremio: the profile's avatar and name, and its Stremio account's email (or "No Stremio
     * account"). IPTV: the playlist in use, with its ending line ([ExpiryNotice]) or its channel
     * count; with no playlist at all, an offer to add one. Lines are null while it is not known yet.
     */
    fun card(previous: Card?): Card {
        val stremio = isStremioNow()
        val id = app.settings.activePlaylistId
        // The table, once it has answered (before, only the active id is known).
        val table = shell.playlistsOrNull?.value ?: shell.playlists.value.takeIf { shell.listsReady }
        // The row in use: the host's, else straight from the table (it answers a moment before the
        // host's active row follows it, and the card must not say "none" in between).
        val profile = shell.activePlaylist.value?.takeIf { table != null && it.isStremio == stremio }
            ?: table?.firstOrNull { it.id == id && it.isStremio == stremio }
        // Nothing to show at all: the table has no row of this kind (IPTV with none added yet).
        val empty = table != null && table.none { it.isStremio == stremio }
        val look = if (stremio) (profile?.id ?: id).takeIf { it >= 0 }?.let { app.stremioProfiles.look(it, profile?.name) } else null
        val nothing = profile == null && empty && !stremio
        val key = listOf(
            profile?.id ?: id, profile?.name, stremio, nothing, look,
            look?.photo?.let { java.io.File(it).lastModified() },
        )
        val avatar = if (previous != null && previous.avatarKey == key) previous.avatar else when {
            look != null -> stremioAvatar(look)
            profile != null -> letterAvatar(profile)
            nothing -> addAvatar()
            else -> null
        }
        var tap = s(if (stremio) R.string.r3_lists_card_switch_profile else R.string.switch_playlist)
        var expired = false
        val (title, summary) = when {
            profile != null -> profile.name to if (stremio) {
                app.stremioFor(profile.id).accountEmail ?: s(R.string.r3_lists_card_no_account)
            } else {
                expired = ExpiryNotice.state(profile) == ExpiryNotice.State.EXPIRED
                iptvLine(profile)
            }
            nothing -> {
                tap = s(R.string.add_playlist)
                s(R.string.no_playlists) to s(R.string.r3_lists_card_add_hint)
            }
            else -> null to null
        }
        val light = look?.let { com.fahadali.lumora.ui.main.ProfileLight.worn(it).color }
        return Card(title, summary, expired, avatar, tap, key, light)
    }

    /** "Ends in 3 days" / "Expired" / "Expires 2 Mar 2027" / "1,234 channels". */
    private fun iptvLine(p: PlaylistEntity): String {
        val res = activity.resources
        return when (ExpiryNotice.state(p)) {
            ExpiryNotice.State.SOON -> ExpiryNotice.daysLeft(p)?.let { res.getQuantityString(R.plurals.r2acc_ends_in, it, it) }
            ExpiryNotice.State.EXPIRED -> s(R.string.r2acc_expired)
            ExpiryNotice.State.OK -> p.expiresAt?.takeIf { it > 0 && p.isXtream }?.let {
                s(R.string.expires_on, DateUtils.formatDateTime(activity, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR))
            }
        } ?: res.getQuantityString(R.plurals.r3_lists_card_channels, p.channelCount, p.channelCount)
    }

    private val renderPx get() = (AVATAR_DP * activity.resources.displayMetrics.density).toInt()

    /**
     * The profile's own photo, else its character on its own colour (the tile the profile chose,
     * W4-PROFILE: the same face as "Who's watching?" and the strip), round, drawn large.
     */
    private fun stremioAvatar(look: StremioProfiles.Look): ImageBitmap {
        val size = renderPx
        look.photo?.let { path ->
            BitmapFactory.decodeFile(path)?.let { return draw(AvatarDrawable.of(com.fahadali.lumora.ui.main.ProfileLight.worn(look), size, photo = it)) }
        }
        return draw(AvatarDrawable.of(look, size))
    }

    /**
     * IPTV: the playlist's initial on the playlist's own colour (StremioProfiles.PALETTE by its id;
     * the shell's avatar and FAB use the same rule, MainActivity.buildProfileIcon).
     */
    private fun letterAvatar(p: PlaylistEntity): ImageBitmap {
        val palette = StremioProfiles.PALETTE
        val color = palette[(p.id % palette.size).toInt().coerceAtLeast(0)]
        val letter = p.name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "#"
        return draw(AvatarDrawable(0, color, renderPx, letter = letter))
    }

    /** No playlist yet: a quiet "+" on grey. */
    private fun addAvatar(): ImageBitmap =
        draw(AvatarDrawable(0, ADD_GREY, renderPx, letter = "+"))

    private fun draw(d: AvatarDrawable): ImageBitmap {
        val size = renderPx
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(bmp))
        return bmp.asImageBitmap()
    }

    /**
     * The card's tap: "Who's watching?" (Stremio) or the IPTV playlists. Settings is its own page
     * and has no picker: Stremio hands over to the main screen's (opened like the avatar chip's, with
     * a way back); IPTV opens the add chooser when there is no playlist, else the Playlists page.
     */
    fun openProfiles() {
        if (shell.openProfiles()) return
        when {
            isStremioNow() -> {
                com.fahadali.lumora.ui.main.ProfilePickerAsk.asChip()
                activity.startActivity(MainActivity.useSourceIntent(activity, stremio = true))
            }
            shell.listsReady && shell.playlists.value.none { !it.isStremio } -> shell.dialogs.showAddChooser()
            else -> open(SettingsActivity.Page.PLAYLISTS)
        }
    }

    private companion object {
        const val AVATAR_DP = 88
        const val ADD_GREY = 0xFF8A8F98.toInt()
    }
}
