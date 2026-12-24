@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.main

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentActivity
import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Another Stremio profile whose addons a profile could start from (P42). */
data class CopySource(
    val id: Long,
    val name: String,
    /** Its addons. */
    val addons: Int,
    /** Of those, the ones beyond the basics every profile gets (Cinemeta, subtitles). */
    val extras: Int,
    /** Of those, the ones that answer for streams (of the type asked for, or films / series). */
    val streams: Int,
    /** Locked with its own PIN: that is asked before its addons are copied. */
    val locked: Boolean,
)

/** "Copy from another profile" in the sources sheet: into which profile, and from whom. */
data class CopyOffer(
    val profileId: Long,
    val name: String,
    /** Its own addons beyond the basics (a copy replaces them: the dialog says so). */
    val extras: Int,
    val sources: List<CopySource>,
)

/** Which profiles a copy is offered from (plain rules, unit-tested). */
object ProfileSetupRules {

    /** One of the basics every profile gets without an account (Stremio.DEFAULT_ADDONS). */
    fun isBasic(manifestUrl: String, basics: List<String> = Stremio.DEFAULT_ADDONS): Boolean {
        val u = norm(manifestUrl)
        return basics.any { norm(it) == u }
    }

    private fun norm(url: String) = url.trim().substringBefore('?').removeSuffix("/").lowercase()
        .removePrefix("https://").removePrefix("http://")

    /**
     * A new profile's setup: the others with more than the basics (copying only Cinemeta and
     * subtitles is "Start with the basics" again), in profile order.
     */
    fun forSetup(target: Long, all: List<CopySource>): List<CopySource> = all.filter { it.id != target && it.extras > 0 }

    /** A profile with no stream addons: the others that have some. */
    fun forStreams(target: Long, all: List<CopySource>): List<CopySource> = all.filter { it.id != target && it.streams > 0 }

    /** The copy row names its one source; with several, it says "another profile" and a list follows. */
    fun singleName(sources: List<CopySource>): String? = sources.singleOrNull()?.name
}

/**
 * "Set up <name>" (P42), right after a NEW Stremio profile's Done in "Who's watching?": sign in to
 * Stremio (its account's addons), copy another profile's addons, or start with the basics
 * (Cinemeta + subtitles, as "Use without an account"). The same dialog, in its copy form, is the
 * list of profiles to copy from: after "Copy addons from another profile" here, or from the sources
 * sheet of a profile with no stream addons. Material 3 Expressive: the profile's avatar on top,
 * choices as list items with a tonal icon and a line each saying what they do.
 *
 * Fold-proof (W2-D, [M3eDialogFragment]): built only from its arguments, its form (setup or copy)
 * and an open PIN question kept as saved state, its work on app.appScope. A locked source's PIN (or,
 * copying from the sources sheet, the parental PIN) is asked inside this dialog ([ProfilePinDialog]).
 * What happened goes to MainActivity as [KEY_RESULT] (the picker says it under the profiles: a
 * notice would sit under that page); copied from elsewhere, it is a notice.
 *
 * Addon links often carry the source's own settings (a debrid key, an AIOStreams config), so a copy
 * shares them: the dialog says so. Never copied: the source's sign-in (StremioRepository.copyAddonsFrom).
 */
class ProfileSetupDialog : M3eDialogFragment() {

    private val args get() = requireArguments()
    private val target get() = args.getLong(ARG_TARGET, -1)
    private val targetName get() = args.getString(ARG_NAME).orEmpty()
    private val sources: List<CopySource> by lazy { sourcesOf(args) }

    @Composable
    override fun Content() {
        // The copy form (the list of profiles), and whether it was opened from the setup (its Back returns there).
        var copyMode by rememberSaveable { mutableStateOf(args.getString(ARG_MODE) == MODE_COPY) }
        var fromSetup by rememberSaveable { mutableStateOf(args.getBoolean(ARG_FROM_SETUP)) }
        /** The PIN question open now ([ProfilePin.key]: a locked source's own, or the parental PIN). */
        var pin by rememberSaveable { mutableStateOf<String?>(null) }
        val cs = MaterialTheme.colorScheme
        val back = copyMode && fromSetup
        val close: () -> Unit = {
            if (back) {
                copyMode = false
                fromSetup = false
            } else {
                dismiss()
            }
        }
        val pick: (CopySource) -> Unit = { src ->
            // A locked source asks ITS PIN first. Otherwise a copy from the sources sheet asks the
            // parental PIN when one is set (it adds addons, as an install does); a new profile's
            // setup doesn't, "Add profile" already asked it.
            val parental = copyMode && !fromSetup && com.fahadali.lumora.data.ParentalPin(requireContext()).isSet
            when {
                app.profileLock.isLocked(src.id) -> { pin = ProfilePin.key(ProfilePin.MODE_UNLOCK, src.id, PURPOSE_COPY + src.id) }
                parental -> { pin = ProfilePin.key(ProfilePin.MODE_UNLOCK, -1, PURPOSE_COPY_PARENTAL + src.id) }
                else -> copy(src, setup = !copyMode || fromSetup)
            }
        }
        AlertDialog(
            onDismissRequest = close,
            // A stray tap beside it shouldn't lose the setup ("Not now" is right there).
            properties = DialogProperties(dismissOnClickOutside = false),
            icon = { ProfileAvatar(app.stremioProfiles.look(target, targetName), 0L, Modifier.size(72.dp)) },
            title = {
                Text(
                    stringResource(if (copyMode) R.string.r2pf_copy_title else R.string.r2pf_setup_title, targetName),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text(
                        when {
                            !copyMode -> stringResource(R.string.r2pf_setup_message, targetName)
                            args.getInt(ARG_TARGET_EXTRAS) > 0 -> stringResource(R.string.r2pf_copy_message_replace, targetName)
                            else -> stringResource(R.string.r2pf_copy_message)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    )
                    if (copyMode) {
                        sources.forEach { src ->
                            Choice(
                                title = src.name,
                                summary = pluralStringResource(R.plurals.r2pf_copy_count, src.addons, src.addons),
                                locked = src.locked,
                                leading = { ProfileAvatar(app.stremioProfiles.look(src.id, src.name), 0L, Modifier.size(40.dp)) },
                            ) { pick(src) }
                        }
                    } else {
                        Choice(
                            title = stringResource(R.string.r2pf_setup_signin),
                            summary = stringResource(R.string.r2pf_setup_signin_summary),
                            leading = { TonalIcon(Icons.Rounded.AccountCircle, cs.primaryContainer, cs.onPrimaryContainer) },
                        ) { signIn() }
                        if (sources.isNotEmpty()) {
                            val one = ProfileSetupRules.singleName(sources)
                            Choice(
                                title = one?.let { stringResource(R.string.r2pf_setup_copy_one, it) } ?: stringResource(R.string.r2pf_setup_copy_many),
                                summary = stringResource(R.string.r2pf_setup_copy_summary),
                                locked = sources.singleOrNull()?.locked == true,
                                leading = { TonalIcon(Icons.Rounded.ContentCopy, cs.secondaryContainer, cs.onSecondaryContainer) },
                            ) {
                                if (one != null) {
                                    pick(sources.single())
                                } else {
                                    // Several profiles to copy from: the list (its Back comes back here).
                                    copyMode = true
                                    fromSetup = true
                                }
                            }
                        }
                        Choice(
                            title = stringResource(R.string.r2pf_setup_basics),
                            summary = stringResource(R.string.r2pf_setup_basics_summary),
                            leading = { TonalIcon(Icons.Rounded.Extension, cs.tertiaryContainer, cs.onTertiaryContainer) },
                        ) { basics() }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = close, shapes = ButtonDefaults.shapes()) {
                    Text(
                        stringResource(
                            when {
                                back -> R.string.back
                                copyMode -> android.R.string.cancel
                                else -> R.string.r2pf_setup_later
                            },
                        ),
                    )
                }
            },
        )
        ProfilePin.parse(pin)?.let { (mode, profile, purpose) ->
            val srcId = purpose.removePrefix(PURPOSE_COPY_PARENTAL).removePrefix(PURPOSE_COPY).toLongOrNull()
            val src = sources.firstOrNull { it.id == srcId }
            ProfilePinDialog(
                mode = mode,
                profile = profile,
                title = if (profile >= 0) src?.let { stringResource(R.string.profile_pin_enter, it.name) } else null,
                onDismiss = { pin = null },
                onDone = { event ->
                    pin = null
                    if (event == ProfilePin.EVENT_UNLOCKED && src != null) copy(src, setup = !copyMode || fromSetup)
                },
            )
        }
    }

    // ── The choices ──

    /** Stremio's own sign-in, as before (its result goes to MainActivity: StremioLinkDialog.KEY_RESULT). */
    private fun signIn() {
        val activity = requireActivity()
        val id = target
        dismiss()
        com.fahadali.lumora.ui.stremio.StremioLinkDialog.show(activity, id)
    }

    /** Cinemeta + subtitles: installed by the profile's first refresh; it opens without asking to sign in. */
    private fun basics() {
        val app = app
        markReady(app, target)
        result(KEY_RESULT, bundleOf(RESULT_PROFILE to target, RESULT_MESSAGE to app.getString(R.string.r2pf_basics_done, targetName)))
        dismiss()
    }

    /**
     * The copy, on the app's scope (the dialog is gone at once; a fold mustn't stop it). Said on the
     * screen in front when it is done, which is where it was asked. [setup]: a new profile's setup
     * (what happened goes to the picker).
     */
    private fun copy(src: CopySource, setup: Boolean) {
        val app = app
        val id = target
        dismiss()
        app.appScope.launch {
            val n = try {
                app.stremioFor(id).copyAddonsFrom(app.stremioFor(src.id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Lumora", "profile setup: copying ${src.id}'s addons into $id failed", e)
                0
            }
            if (n > 0) markReady(app, id)
            withContext(Dispatchers.Main) {
                val text = if (n > 0) app.resources.getQuantityString(R.plurals.r2pf_copied, n, n, src.name)
                else app.getString(R.string.r2pf_copy_none, src.name)
                // A profile already in use (the sources sheet): its catalogs follow, as after an install.
                if (n > 0 && !setup) com.fahadali.lumora.ui.stremio.AddonsFragment.reload(app, id)
                deliver(app, id, text, toPicker = setup)
            }
        }
    }

    companion object {
        /** How a setup from "Who's watching?" ended: [RESULT_PROFILE], [RESULT_MESSAGE] (what to say). */
        const val KEY_RESULT = "profile_setup_result"
        const val RESULT_PROFILE = "profile"
        const val RESULT_MESSAGE = "message"

        private const val TAG_SETUP = "profile_setup"
        private const val TAG_COPY = "profile_setup_copy"
        private const val MODE_SETUP = "setup"
        private const val MODE_COPY = "copy"
        /** A locked source's own PIN before a copy: this, then the source's id. */
        private const val PURPOSE_COPY = "copy_addons:"
        /** The parental PIN before a copy from the sources sheet: this, then the source's id. */
        private const val PURPOSE_COPY_PARENTAL = "copy_addons_parental:"
        private const val ARG_MODE = "mode"
        private const val ARG_TARGET = "target"
        private const val ARG_NAME = "name"
        private const val ARG_TARGET_EXTRAS = "target_extras"
        private const val ARG_FROM_SETUP = "from_setup"
        private const val ARG_SRC_IDS = "src_ids"
        private const val ARG_SRC_NAMES = "src_names"
        private const val ARG_SRC_ADDONS = "src_addons"
        private const val ARG_SRC_EXTRAS = "src_extras"
        private const val ARG_SRC_STREAMS = "src_streams"
        private const val ARG_SRC_LOCKED = "src_locked"

        /** After a new profile's Done (ProfilePicker.create): [sources] from [ProfileSetupRules.forSetup]. */
        fun showSetup(activity: FragmentActivity, profileId: Long, name: String, sources: List<CopySource>) {
            val fm = M3eDialogFragment.managerOf(activity) ?: return
            M3eDialogFragment.show(fm, ProfileSetupDialog().apply {
                arguments = argsOf(MODE_SETUP, profileId, name, 0, sources)
            }, TAG_SETUP)
        }

        /** The sources sheet's "Copy from another profile" ([copyOffer]). */
        fun showCopy(activity: FragmentActivity, offer: CopyOffer) {
            val fm = M3eDialogFragment.managerOf(activity) ?: return
            M3eDialogFragment.show(fm, ProfileSetupDialog().apply {
                arguments = argsOf(MODE_COPY, offer.profileId, offer.name, offer.extras, offer.sources)
            }, TAG_COPY)
        }

        /**
         * The other Stremio profiles and what their addons are. [type]: count stream addons for that
         * type only (the sheet's title), else films and series.
         */
        suspend fun sources(app: LumoraApp, targetId: Long, type: String? = null): List<CopySource> {
            val profiles = app.repository.stremioProfiles().filter { it.id != targetId }
            if (profiles.isEmpty()) return emptyList()
            val types = type?.let { listOf(it) } ?: listOf(Stremio.TYPE_MOVIE, Stremio.TYPE_SERIES)
            // Another profile's repository reads and parses its saved addons the first time it is asked for.
            return withContext(Dispatchers.Default) {
                profiles.map { p ->
                    val addons = app.stremioFor(p.id).addons.value
                    CopySource(
                        id = p.id,
                        name = p.name,
                        addons = addons.size,
                        extras = addons.count { !ProfileSetupRules.isBasic(it.manifestUrl) },
                        streams = addons.count { a -> types.any { t -> a.supports("stream", t) } },
                        locked = app.profileLock.isLocked(p.id),
                    )
                }
            }
        }

        /**
         * What the sources sheet of [profileId] (no stream addons for [type]) may offer to copy, or
         * null: nobody has any, or it is signed in to Stremio (its account's list wins at the next
         * pull, so copyAddonsFrom refuses).
         */
        suspend fun copyOffer(app: LumoraApp, profileId: Long, type: String): CopyOffer? {
            if (signedIn(app, profileId)) return null
            val me = app.repository.getPlaylist(profileId)?.takeIf { it.isStremio } ?: return null
            val from = ProfileSetupRules.forStreams(profileId, sources(app, profileId, type))
            if (from.isEmpty()) return null
            val extras = withContext(Dispatchers.Default) {
                app.stremioFor(profileId).addons.value.count { !ProfileSetupRules.isBasic(it.manifestUrl) }
            }
            return CopyOffer(profileId, me.name, extras, from)
        }

        /** Signed in to Stremio, straight from the saved key (its own file now; older ones in the settings). */
        private fun signedIn(app: LumoraApp, profileId: Long): Boolean {
            val key = "stremio_auth_key_$profileId"
            return (app.secrets.getString(key, null) ?: app.settings.prefs.getString(key, null)) != null
        }

        /** Copied, or the basics: it opens without asking to sign in, and isn't offered it again inside. */
        private fun markReady(app: LumoraApp, profileId: Long) {
            app.settings.prefs.edit()
                .putBoolean("stremio_without_account_$profileId", true)
                .putBoolean(MainActivity.stremioOfferedKey(profileId), true)
                .apply()
        }

        /**
         * What a copy did: to "Who's watching?" when it was set up there ([toPicker]; it says it
         * under the profiles), else a notice on the screen in front.
         */
        private fun deliver(app: LumoraApp, profileId: Long, text: String, toPicker: Boolean) {
            val front = app.frontActivity
            if (toPicker && front is MainActivity) {
                front.supportFragmentManager.setFragmentResult(KEY_RESULT, bundleOf(RESULT_PROFILE to profileId, RESULT_MESSAGE to text))
            } else if (front != null) {
                Hud.show(front, text)
            }
        }

        private fun argsOf(mode: String, target: Long, name: String, targetExtras: Int, sources: List<CopySource>) = bundleOf(
            ARG_MODE to mode,
            ARG_TARGET to target,
            ARG_NAME to name,
            ARG_TARGET_EXTRAS to targetExtras,
            ARG_SRC_IDS to sources.map { it.id }.toLongArray(),
            ARG_SRC_NAMES to sources.map { it.name }.toTypedArray(),
            ARG_SRC_ADDONS to sources.map { it.addons }.toIntArray(),
            ARG_SRC_EXTRAS to sources.map { it.extras }.toIntArray(),
            ARG_SRC_STREAMS to sources.map { it.streams }.toIntArray(),
            ARG_SRC_LOCKED to sources.map { it.locked }.toBooleanArray(),
        )

        private fun sourcesOf(b: Bundle): List<CopySource> {
            val ids = b.getLongArray(ARG_SRC_IDS) ?: return emptyList()
            val names = b.getStringArray(ARG_SRC_NAMES).orEmpty()
            val addons = b.getIntArray(ARG_SRC_ADDONS) ?: IntArray(0)
            val extras = b.getIntArray(ARG_SRC_EXTRAS) ?: IntArray(0)
            val streams = b.getIntArray(ARG_SRC_STREAMS) ?: IntArray(0)
            val locked = b.getBooleanArray(ARG_SRC_LOCKED) ?: BooleanArray(0)
            return ids.indices.map { i ->
                CopySource(
                    ids[i], names.getOrElse(i) { "" }, addons.getOrElse(i) { 0 }, extras.getOrElse(i) { 0 },
                    streams.getOrElse(i) { 0 }, locked.getOrElse(i) { false },
                )
            }
        }
    }
}

/** One choice of "Set up <name>": a leading picture, what it does, a line under it; a lock when its PIN comes first. */
@Composable
private fun Choice(
    title: String,
    summary: String?,
    locked: Boolean = false,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val lockedLabel = stringResource(R.string.profile_locked_desc, title)
    ListItem(
        headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = summary?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        leadingContent = leading,
        trailingContent = if (locked) {
            { Icon(Icons.Rounded.Lock, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
        } else null,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (locked) Modifier.semantics { contentDescription = lockedLabel } else Modifier),
    )
}

/** A choice's glyph in a tonal circle. */
@Composable
private fun TonalIcon(icon: ImageVector, container: Color, content: Color) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(24.dp))
    }
}
