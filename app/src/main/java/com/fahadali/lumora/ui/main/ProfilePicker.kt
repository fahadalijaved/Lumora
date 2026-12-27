package com.fahadali.lumora.ui.main

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.stremio.StremioProfiles
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.m3e.LumoraTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Who's watching?" for Stremio (Netflix / Nuvio style), in Material 3 Expressive (Compose,
 * [PickerPage]): one big avatar per profile in a squircle that squishes into a cookie under the
 * finger and rounds into a circle when picked (the shape of the chip it flies to), "Add profile",
 * long-press to edit. Each profile has its own Stremio sign-in, addons, Continue watching and
 * favourites.
 *
 * Manage profiles (R3-08, P48; Netflix's): the text button under the profiles puts a pencil on
 * every avatar, a tap then edits (a locked profile's PIN first), and the button reads "Done". Back
 * in manage mode is "Done" first. The mode, the editor, an open PIN question and the delete
 * question are kept across a fold ([saveState] / [restoreState]).
 *
 * An overlay over MainActivity's page (a ComposeView in the content frame): it covers the page at
 * once ([isShowing] is true from [show] until [dismiss]); while a profile opens behind it, it is
 * the loading screen (M3E's contained loading indicator) until the hand-over: the avatar flies
 * into the chip ([ProfileFlight]).
 *
 * Its own PIN questions (a locked profile, the parental PIN before Add profile and Delete, Lock with
 * PIN in the editor) are Compose dialogs ([ProfilePinDialog]) in the page.
 */
class ProfilePicker(private val activity: MainActivity, private val onPick: (PlaylistEntity, ProfileFlight.Start?) -> Unit) {
    private val d = activity.resources.displayMetrics.density
    private val repo get() = activity.app.repository
    private val looks get() = activity.app.stremioProfiles
    private val lock get() = activity.app.profileLock
    private var root: FrameLayout? = null

    /** Where the picker was opened from: it behaves differently on Back. */
    enum class Origin {
        /** The app's first screen (after the IPTV / Stremio question): Back goes to that question. */
        LAUNCH,

        /** The avatar chip inside the app: Back simply closes it again. */
        CHIP,
    }

    /** What the page shows (a fresh one per opening: a page fading out keeps its own). */
    internal var state = PickerState()
        private set

    /** Where it was opened from (kept across a fold). */
    val shownFrom: Origin get() = state.origin

    /** A profile is being opened: the picker is the loading screen now and must not be dismissed. */
    val isLoading: Boolean get() = root != null && state.opening != null

    /** Back closes it only when it was opened from the chip, and never mid-load. */
    val canDismiss: Boolean get() = root != null && !isLoading && state.origin == Origin.CHIP

    val isShowing get() = root != null

    /** The tiles being (re)built. */
    private var loading: Job? = null
    private var sayJob: Job? = null
    private var nods = 0

    /** [animate] false: put back after a fold (it was already on screen). */
    fun show(from: Origin = Origin.LAUNCH, animate: Boolean = true) {
        // Settings' profile card asked for the chip's version (it comes through the source switch,
        // which says LAUNCH): only a fresh, animated open. It is the avatar chip's picker, Back
        // included: the profile behind it is already open (its PIN, if any, was given), and the
        // relock gate still turns any picker into the launch one (gate()).
        val asked = ProfilePickerAsk.take()
        val origin = if (asked && from == Origin.LAUNCH && animate && root == null) Origin.CHIP else from
        val fresh = root == null
        if (fresh) {
            state = PickerState()
            build()
            if (activity.isEdgeReady) activity.edge.pushOverlay()
        }
        state.origin = origin
        // Back after a profile began to open: the page is the picker again.
        state.opening = null
        state.lifted = false
        reload(animateIn = animate)
        if (fresh && animate) root?.let { page ->
            page.alpha = 0f
            page.scaleX = 1.04f; page.scaleY = 1.04f
            // withLayer: one hardware layer for the fade, not a full-screen offscreen pass per frame.
            page.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320)
                .setInterpolator(com.fahadali.lumora.ui.common.Motion.DECELERATE).withLayer().start()
        }
    }

    private fun build() {
        val s = state
        val compose = ComposeView(activity).apply {
            // A fixed id: what was typed in a dialog of the page comes back after a fold.
            id = R.id.m3p_picker_compose
            setContent { LumoraTheme { PickerPage(this@ProfilePicker, s) } }
        }
        val page = FrameLayout(activity).apply {
            // Opaque from its first frame (the relock gate must hide the profile's Home at once),
            // and every touch stays here.
            setBackgroundColor(com.fahadali.lumora.ui.common.PageColor.of(activity))
            isClickable = true
            elevation = 150 * d
            addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        // The system bars' room, read here (the page draws under them; Compose pads its content).
        ViewCompat.setOnApplyWindowInsetsListener(page) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            s.insetTop = bars.top
            s.insetBottom = bars.bottom
            insets
        }
        activity.findViewById<FrameLayout>(android.R.id.content)
            .addView(page, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        ViewCompat.requestApplyInsets(page)
        root = page
        com.fahadali.lumora.ui.common.FocusRing.trap(page)
    }

    fun dismiss() {
        val page = root ?: return
        root = null
        sayJob?.cancel()
        // The next open starts out of manage mode; its dialogs go with it.
        state.managing = false
        state.editor = null
        state.pin = null
        state.confirmDelete = null
        manageBack.isEnabled = false
        if (activity.isEdgeReady) activity.edge.popOverlay()
        com.fahadali.lumora.ui.common.FocusRing.release(page)
        // The reverse of the entrance (fade out while growing slightly), not a plain fade.
        page.animate().alpha(0f).scaleX(1.04f).scaleY(1.04f).setDuration(200)
            .setInterpolator(com.fahadali.lumora.ui.common.Motion.ACCELERATE)
            .withEndAction { (page.parent as? ViewGroup)?.removeView(page) }.start()
    }

    private fun reload(animateIn: Boolean = false) {
        val s = state
        loading = activity.lifecycleScope.launch {
            val profiles = repo.stremioProfiles().ifEmpty { listOf(repo.ensureStremioPlaylist()) }
            val tiles = withContext(Dispatchers.IO) { profiles.map(::tileOf) }
            s.animateIn = animateIn
            s.tiles = tiles
            s.canAdd = tiles.size < MAX_PROFILES
            s.loaded = true
        }
    }

    /** A profile's tile as the page shows it (its look read from the settings, its photo's stamp from the disk). */
    private fun tileOf(p: PlaylistEntity): PickerTile {
        val look = looks.look(p.id, p.name)
        val stamp = look.photo?.let { runCatching { java.io.File(it).lastModified() }.getOrNull() } ?: 0L
        return PickerTile(p, look, lock.isLocked(p.id), p.id == looks.lastProfile, stamp)
    }

    private fun tile(id: Long): PickerTile? = state.tiles.firstOrNull { it.p.id == id }

    /** The tile of [id] read again (its lock, its look, its name). */
    private fun refreshTile(id: Long) {
        val s = state
        activity.lifecycleScope.launch {
            val p = repo.getPlaylist(id) ?: return@launch
            val t = withContext(Dispatchers.IO) { tileOf(p) }
            s.tiles = s.tiles.map { if (it.p.id == id) t else it }
        }
    }

    // ── Taps (from the page) ──

    internal fun onTile(t: PickerTile) {
        if (isLoading || t.p.id in state.removing) return
        if (state.managing) editLocked(t.p) else choose(t.p)
    }

    internal fun onTileLong(t: PickerTile) {
        if (isLoading || t.p.id in state.removing) return
        editLocked(t.p)
    }

    /** "Add profile": the parental PIN first when one is set, then the editor. */
    internal fun onAdd() {
        if (isLoading || !state.canAdd) return
        if (parentalPinSet()) askPin(ProfilePin.MODE_UNLOCK, -1, PURPOSE_ADD) else create()
    }

    internal fun onManage() = setManaging(!state.managing)

    internal fun onBackButton() {
        if (canDismiss) dismiss()
    }

    /** For the start screens' render test: a tap on the profile called [name]. */
    internal fun pickForTest(name: String) {
        state.tiles.firstOrNull { it.p.name == name }?.let(::onTile)
    }

    // ── Manage profiles (P48) ──

    /**
     * Back in manage mode is "Done" first (Netflix's), before the picker's own Back. The callback
     * added last is asked first, so it must be added after MainActivity's own ([armManageBack]);
     * only on while managing.
     */
    private val manageBack = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = setManaging(false)
    }
    private var manageBackAdded = false

    /**
     * Adds [manageBack] once. After a fold, manage mode comes back inside MainActivity.onCreate,
     * BEFORE MainActivity adds its own Back (it would then be asked after it, and Back closed the
     * picker instead of ending the mode): there it is added on the next frame, once onCreate is done.
     * A callback tied to the activity keeps its place across stop / start (re-added in that order).
     */
    private fun armManageBack() {
        if (manageBackAdded) return
        manageBackAdded = true
        val add = Runnable { activity.onBackPressedDispatcher.addCallback(activity, manageBack) }
        if (activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) add.run()
        else activity.window.decorView.post(add)
    }

    /** In or out of manage mode: the pencils fade in or out on every profile, the button says "Done" or "Manage profiles". */
    private fun setManaging(on: Boolean) {
        if (root == null) return
        state.managing = on
        if (on) armManageBack()
        manageBack.isEnabled = on
    }

    // ── PINs ──

    /** A PIN question in the page ([ProfilePinDialog]); its answer comes to [onPinDone]. */
    private fun askPin(mode: String, profile: Long, purpose: String) {
        state.pin = ProfilePin.key(mode, profile, purpose)
    }

    private fun parentalPinSet() = com.fahadali.lumora.data.ParentalPin(activity).isSet

    internal fun isLocked(id: Long) = lock.isLocked(id)

    /** The title of the open PIN question: "<name>'s PIN" for a profile's own, else the plain one. */
    internal fun pinTitle(profile: Long): String? =
        if (profile < 0) null else tile(profile)?.let { activity.getString(R.string.profile_pin_enter, it.p.name) }

    /** A finger may open a profile; its editor, where the lock comes off, wants the PIN. */
    internal fun pinFinger(profile: Long): String? =
        tile(profile)?.takeIf { ProfilePin.parse(state.pin)?.third == PURPOSE_OPEN }?.let { activity.getString(R.string.finger_open, it.p.name) }

    internal fun onPinDismiss() {
        state.pin = null
    }

    /** The open PIN question was answered: past the lock into the profile or its editor, a lock set, Add or Delete. */
    internal fun onPinDone(event: String) {
        val (_, profile, purpose) = ProfilePin.parse(state.pin) ?: return
        state.pin = null
        val s = state
        activity.lifecycleScope.launch {
            // After a fold the tiles are still being put back.
            loading?.join()
            if (root == null || isLoading || s !== state) return@launch
            val unlocked = event == ProfilePin.EVENT_UNLOCKED
            when {
                purpose == PURPOSE_OPEN && unlocked -> tile(profile)?.let { chooseUnlocked(it.p) }
                purpose == PURPOSE_EDIT && unlocked -> tile(profile)?.let { edit(it.p) }
                purpose == PURPOSE_SET && event == ProfilePin.EVENT_SET -> {
                    s.lockVersion++
                    refreshTile(profile)
                }
                purpose == PURPOSE_ADD && unlocked -> if (s.canAdd) create()
                purpose.startsWith(PURPOSE_DELETE) && unlocked -> {
                    val id = purpose.removePrefix(PURPOSE_DELETE).toLongOrNull() ?: return@launch
                    // Never the last one (the editor only offers Delete with others there).
                    if (tile(id) != null && s.tiles.size >= 2) s.confirmDelete = id
                }
            }
        }
    }

    /** A locked profile's editor needs its PIN first (or the lock could simply be switched off). */
    private fun editLocked(p: PlaylistEntity) {
        if (lock.isLocked(p.id)) askPin(ProfilePin.MODE_UNLOCK, p.id, PURPOSE_EDIT) else edit(p)
    }

    // ── A new profile's setup (P42) ──

    /**
     * "Set up <name>" ended (ProfileSetupDialog, through MainActivity): the new tile nods, and what
     * happened ("Copied 6 addons from Dad") is said under the profiles, where it is seen (a notice
     * would sit under this page). False when the picker isn't up to say it.
     */
    fun afterSetup(result: android.os.Bundle): Boolean {
        if (root == null) return false
        val id = result.getLong(ProfileSetupDialog.RESULT_PROFILE, -1)
        val message = result.getString(ProfileSetupDialog.RESULT_MESSAGE)
        val s = state
        activity.lifecycleScope.launch {
            loading?.join()
            if (root == null || isLoading || s !== state) return@launch
            if (tile(id) != null) s.nod = id to ++nods
            message?.let(::say)
        }
        return true
    }

    /** The line under the profiles says [text] for a few seconds, then its usual hint again. */
    private fun say(text: String) {
        val s = state
        s.message = text
        sayJob?.cancel()
        sayJob = activity.lifecycleScope.launch {
            delay(SAY_MS)
            if (s.message == text) s.message = null
        }
    }

    // ── "Ask for the PIN again" (P40) ──

    /**
     * Up as the launch gate (MainActivity.relock): opaque over the page at once, no entrance (a
     * fade would show the profile's Home first), with [profileId]'s PIN asked straight away
     * (Cancel: the picker, to choose someone else). Already up: it only becomes the launch one
     * (no way back into the profile without a pick); nothing is asked over whatever is open on it.
     */
    fun gate(profileId: Long) {
        if (isShowing) {
            if (!isLoading && state.origin != Origin.LAUNCH) state.origin = Origin.LAUNCH
            return
        }
        show(Origin.LAUNCH, animate = false)
        val s = state
        activity.lifecycleScope.launch {
            loading?.join()
            if (root == null || isLoading || s !== state || !lock.isLocked(profileId)) return@launch
            if (tile(profileId) != null) askPin(ProfilePin.MODE_UNLOCK, profileId, PURPOSE_OPEN)
        }
    }

    /**
     * Into [p] the way a tap on its tile goes, from outside the picker (an addon link's "Open"):
     * "Who's watching?" comes up as the screen it happens on, then the PIN when [p] is locked
     * (Cancel leaves you on the picker), Stremio sign-in when it has none, and in. A link no longer
     * opens a locked profile without its PIN.
     */
    fun openProfile(p: PlaylistEntity) {
        // A profile is already opening behind the picker: that switch wins.
        if (isShowing && isLoading) return
        // Already up as the launch gate: it stays that (Back must not drop into the profile behind).
        show(if (isShowing) state.origin else Origin.CHIP, animate = !isShowing)
        val s = state
        activity.lifecycleScope.launch {
            loading?.join()
            if (root == null || isLoading || s !== state) return@launch
            val t = tile(p.id) ?: return@launch
            choose(t.p)
        }
    }

    /** A locked profile asks its PIN first (it comes back to [onPinDone]). */
    private fun choose(p: PlaylistEntity) {
        if (lock.isLocked(p.id)) askPin(ProfilePin.MODE_UNLOCK, p.id, PURPOSE_OPEN) else chooseUnlocked(p)
    }

    /**
     * A profile that isn't signed in to Stremio asks first (Back keeps you here); "Use without an
     * account" lets it in and is remembered.
     */
    private fun chooseUnlocked(p: PlaylistEntity) {
        val without = "stremio_without_account_${p.id}"
        val prefs = activity.app.settings.prefs
        // Signed in? Straight from the saved key: building another profile's Stremio state just to
        // ask cost the tap a moment.
        val key = "stremio_auth_key_${p.id}"
        // Its own file now (out of backups); a profile not opened since still has it in the old one.
        val signedIn = (activity.app.secrets.getString(key, null) ?: prefs.getString(key, null)) != null
        if (!signedIn && !prefs.getBoolean(without, false)) {
            // How it ends comes back to afterSignIn (the dialog survives a fold; a callback wouldn't).
            com.fahadali.lumora.ui.stremio.StremioLinkDialog.show(activity, p.id, enterAfter = true, offerSkip = true)
            return
        }
        enter(p)
    }

    /** The sign-in [chooseUnlocked] asked for ended (signed in, or "Use without an account"): in we go. */
    fun afterSignIn(result: android.os.Bundle) {
        val link = com.fahadali.lumora.ui.stremio.StremioLinkDialog
        val id = result.getLong(link.RESULT_PROFILE, -1)
        if (!result.getBoolean(link.RESULT_ENTER) || id < 0 || root == null) return
        if (result.getBoolean(link.RESULT_SKIPPED)) {
            // Remembered; and don't offer sign-in again once inside.
            activity.app.settings.prefs.edit().putBoolean("stremio_without_account_$id", true)
                .putBoolean(MainActivity.stremioOfferedKey(id), true).apply()
        }
        val s = state
        activity.lifecycleScope.launch {
            // After a fold the tiles are still being put back.
            loading?.join()
            if (root == null || isLoading || s !== state) return@launch
            val p = repo.getPlaylist(id) ?: return@launch
            if (tile(id) == null) return@launch
            enter(p)
        }
    }

    /**
     * The chosen avatar rounds into a circle (the shape of the chip it flies to) while the others
     * fall away; the picker stays as the loading screen until Home is ready, then the page lifts off.
     */
    private fun enter(p: PlaylistEntity) {
        if (root == null) return
        // The picker is the loading screen from here: a second tap (or a long-press, or Back, or
        // "Add profile") used to start another switch on top of the one already running.
        if (state.managing) setManaging(false)
        sayJob?.cancel()
        state.message = null
        state.opening = p
        val s = state
        // Start loading the profile once the morph has played: switching to another profile builds
        // its Home on the main thread, and doing that during the morph made it stutter.
        activity.lifecycleScope.launch {
            delay(MORPH_MS + 30)
            if (root == null || s !== state || s.opening?.id != p.id) return@launch
            onPick(p, flightStart(p))
        }
    }

    /** The picked avatar for the flight: where it is now (a circle) and what it shows. */
    private fun flightStart(p: PlaylistEntity): ProfileFlight.Start? {
        val r = state.bounds[p.id]?.takeIf { !it.isEmpty } ?: return null
        val look = tile(p.id)?.look ?: looks.look(p.id, p.name)
        val photo: Bitmap? = look.photo?.let { path -> runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
        val s = state
        return ProfileFlight.Start(Rect(r), AvatarDrawable.of(ProfileLight.worn(look), photo = photo)) { s.lifted = true }
    }

    // ── The editor ──

    /** New profile: the editor; on Done it pops in where "Add profile" was, then "Set up <name>" (P42). */
    private fun create(typed: String? = null, startLook: StremioProfiles.Look? = null, picking: Boolean = false) {
        val look = startLook ?: StremioProfiles.Look(ProfileSigns.INITIAL, StremioProfiles.PALETTE.random(), shape = (0 until ProfileShapes.COUNT).random())
        openEditor(EditorState(NEW, typed.orEmpty(), look, 0, picking))
    }

    private fun edit(p: PlaylistEntity) {
        openEditor(EditorState(p.id, p.name, looks.look(p.id, p.name), state.tiles.size, picking = false))
    }

    private fun openEditor(e: EditorState) {
        state.editor = e
        // Back after a fold with the system photo picker open: its answer comes to this editor.
        if (e.picking) activity.awaitImage(::usePhoto)
    }

    internal fun onEditorCancel() {
        state.editor = null
    }

    /** Done: the name (or "Me") and the look saved; just that tile changes, with a nod. */
    internal fun onEditorDone() {
        val e = state.editor ?: return
        state.editor = null
        val name = e.name.trim().ifEmpty { activity.getString(R.string.profile_default_name) }
        val look = e.look
        val s = state
        if (e.target == NEW) {
            activity.lifecycleScope.launch {
                val p = repo.createStremioProfile(name)
                looks.setLook(p.id, saved(p.id, look))
                val t = withContext(Dispatchers.IO) { tileOf(p) }
                s.fresh += p.id
                s.tiles = s.tiles + t
                if (s.tiles.size >= MAX_PROFILES) s.canAdd = false
                // Whose addons it could start from (profiles with more than the basics). Not knowing
                // only hides that choice: sign-in and the basics are always there.
                val from = try {
                    ProfileSetupRules.forSetup(p.id, ProfileSetupDialog.sources(activity.app, p.id))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("Lumora", "profile setup: other profiles' addons unknown", e)
                    emptyList()
                }
                ProfileSetupDialog.showSetup(activity, p.id, p.name, from)
            }
        } else {
            val id = e.target
            activity.lifecycleScope.launch {
                repo.renamePlaylist(id, name)
                looks.setLook(id, saved(id, look))
                val p = repo.getPlaylist(id)
                if (p != null) {
                    val t = withContext(Dispatchers.IO) { tileOf(p.copy(name = name)) }
                    s.tiles = s.tiles.map { if (it.p.id == id) t else it }
                    s.nod = id to ++nods
                }
                activity.refreshMenu()
            }
        }
    }

    /** "Use a photo": the system photo picker (its answer comes to [usePhoto], also after a fold). */
    internal fun onPickPhoto() {
        val e = state.editor ?: return
        e.picking = true
        activity.pickImage(::usePhoto)
    }

    /** The picked photo, the part of it with a face on it ([wear]). */
    private fun usePhoto(uri: Uri?) {
        val e = state.editor ?: return
        e.picking = false
        if (uri == null) return
        activity.lifecycleScope.launch {
            val from = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = decodeForAvatar(uri) ?: return@runCatching null
                    // A photo from the camera is stored the way the sensor read it, with a tag
                    // saying how to turn it; BitmapFactory ignores that tag, so a portrait photo
                    // went into the avatar on its side (the owner, 2026-12-20: a picked photo
                    // "rotates it to 270"). Turn it the way the tag says before anything is cut.
                    oriented(raw, uri)
                }.getOrNull()
            } ?: return@launch
            wear(e, from)
        }
    }

    /** [from] as the picture: the part with a face on it at once, and "Move and zoom" over it for when that isn't the right one. */
    private suspend fun wear(e: EditorState, from: Bitmap) {
        val start = withContext(Dispatchers.Default) { FaceCrop.find(from) }
        if (keepPhoto(e, from, start)) e.placing = Placing(from, start)
    }

    /** "Move and zoom" is done: [part] of the picture it is. */
    internal fun onPlaced(part: FaceCrop.Square) {
        val e = state.editor ?: return
        val from = e.placing?.from ?: return
        e.placing = null
        activity.lifecycleScope.launch { keepPhoto(e, from, part) }
    }

    /** [part] of [from], at most 512px (avatars stay small and load at once), in a temp file until Done saves it as the profile's own. */
    private suspend fun keepPhoto(e: EditorState, from: Bitmap, part: FaceCrop.Square): Boolean {
        val path = withContext(Dispatchers.IO) {
            runCatching {
                val sq = part.of(from)
                val out = if (sq.width > AVATAR_PX) Bitmap.createScaledBitmap(sq, AVATAR_PX, AVATAR_PX, true) else sq
                java.io.File(activity.cacheDir, "profile_pick.jpg").also { t -> t.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) } }.path
            }.getOrNull()
        }
        if (path == null || state.editor !== e) return false
        e.look = e.look.copy(photo = path)
        e.photoStamp++
        return true
    }

    /** What a picture can be taken out of: what this phone's profile watches and keeps, then what everybody watches. */
    internal suspend fun filmFaces(): List<FilmFace> {
        val e = state.editor ?: return emptyList()
        val pid = if (e.target != NEW) e.target else state.tiles.let { all -> all.firstOrNull { it.lastUsed } ?: all.firstOrNull() }?.p?.id ?: return emptyList()
        return try {
            withContext(Dispatchers.IO) {
                val watching = repo.observeContinueWatching(pid).first().map { Triple(it.url, it.title, it.poster) }
                val mine = listOf(Kind.SERIES, Kind.MOVIE).flatMap { k -> repo.observeFavoriteRow(pid, k).first() }.map { Triple(it.url, it.name, it.logo) }
                val top = repo.heroPicks(pid, null).first().map { Triple(it.url, it.name, it.logo) }
                (watching + mine + top).mapNotNull { (url, name, poster) ->
                    (TitleArt.imdbId(url)?.let { "https://images.metahub.space/poster/medium/$it/img" } ?: poster)?.takeIf { it.isNotBlank() }?.let { FilmFace(name.orEmpty(), it) }
                }.distinctBy { it.poster }.take(40)
            }
        } catch (x: CancellationException) {
            throw x
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** [f]'s poster as the picture, like a picked photo. */
    internal fun onFilmFace(f: FilmFace) {
        val e = state.editor ?: return
        activity.lifecycleScope.launch {
            val from = try {
                val req = ImageRequest.Builder(activity).data(f.poster).size(780, 1170).allowHardware(false).build()
                (activity.imageLoader.execute(req) as? SuccessResult)?.image?.toBitmap() ?: return@launch
            } catch (x: CancellationException) {
                throw x
            } catch (_: Exception) {
                return@launch
            }
            wear(e, from)
        }
    }

    /**
     * The picked photo, decoded no bigger than it needs to be: an avatar is 512px square, and a
     * phone camera's 50MP picture decoded whole is ~200 MB of bitmap. The sample keeps the short
     * side at 512px or more, so nothing is lost and nothing is wasted.
     */
    private fun decodeForAvatar(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        activity.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val short = minOf(bounds.outWidth, bounds.outHeight)
        val options = BitmapFactory.Options().apply {
            inSampleSize = if (short > 0) {
                var sample = 1
                while (short / (sample * 2) >= AVATAR_PX) sample *= 2
                sample
            } else {
                1
            }
        }
        return activity.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    /**
     * [bmp] turned (and flipped) the way the picture's own Orientation tag says. Every EXIF case is
     * covered, not only the three rotations: a selfie is often stored mirrored as well as turned.
     * A picture with no tag, or one this can't read, comes back untouched.
     */
    private fun oriented(bmp: Bitmap, uri: Uri): Bitmap {
        val orientation = runCatching {
            activity.contentResolver.openInputStream(uri)?.use { input ->
                android.media.ExifInterface(input)
                    .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: android.media.ExifInterface.ORIENTATION_NORMAL
        val m = android.graphics.Matrix()
        when (orientation) {
            android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
            android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
            android.media.ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
            android.media.ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(270f); m.postScale(-1f, 1f) }
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(270f)
            else -> return bmp
        }
        return runCatching { Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true) }.getOrDefault(bmp)
    }

    /** The editor's Lock with PIN: on asks for a new PIN first (the switch follows once it is set); off takes it off. */
    internal fun onLock(on: Boolean) {
        val e = state.editor ?: return
        if (e.target == NEW) return
        if (on && !lock.isLocked(e.target)) {
            askPin(ProfilePin.MODE_SET, e.target, PURPOSE_SET)
        } else if (!on && lock.isLocked(e.target)) {
            // The editor was opened with the PIN: it can come off here.
            lock.clear(e.target)
            state.lockVersion++
            refreshTile(e.target)
        }
    }

    /** The editor's Delete: the parental PIN first when one is set, then "Delete <name>?". */
    internal fun onDelete() {
        val e = state.editor ?: return
        if (e.target == NEW) return
        state.editor = null
        if (parentalPinSet()) askPin(ProfilePin.MODE_UNLOCK, -1, PURPOSE_DELETE + e.target) else state.confirmDelete = e.target
    }

    internal fun onConfirmDismiss() {
        state.confirmDelete = null
    }

    /**
     * Deleted: the tile goes at once and the rest close up; the database work (the profile's
     * catalogs, library and progress go with it, which takes a moment) runs behind.
     */
    internal fun onConfirmDelete() {
        val id = state.confirmDelete ?: return
        state.confirmDelete = null
        val p = tile(id)?.p ?: return
        val s = state
        s.removing += id
        activity.lifecycleScope.launch {
            delay(REMOVE_MS)
            s.removing -= id
            s.tiles = s.tiles.filterNot { it.p.id == id }
            if (!s.canAdd && s.tiles.size < MAX_PROFILES) {
                s.fresh += ADD_TILE
                s.canAdd = true
            }
        }
        // Deleting the profile that is CURRENTLY open: the picker has to stay until another one is
        // picked, or Back would drop the user into a profile that is gone.
        if (activity.activePlaylist.value?.id == p.id) {
            s.origin = Origin.LAUNCH
            s.hintRes = R.string.profile_pick_one
            // A "Copied…" line on screen goes too (its timer would bring the old hint back).
            sayJob?.cancel()
            s.message = null
        }
        activity.app.appScope.launch {
            repo.deletePlaylist(p.id)
            looks.forget(p.id)
            activity.app.secrets.edit().remove("stremio_auth_key_${p.id}").apply()
        }
    }

    /** A picked photo lives in a temp file until saved; then it's the profile's own file. */
    private fun saved(id: Long, look: StremioProfiles.Look): StremioProfiles.Look {
        val photo = look.photo ?: return look
        val dest = java.io.File(activity.filesDir, "profile_$id.jpg")
        if (photo != dest.path) runCatching { java.io.File(photo).copyTo(dest, overwrite = true) }
        return look.copy(photo = dest.path)
    }

    // ── A fold ──

    fun saveState(out: android.os.Bundle) {
        // Manage mode survives a fold (it is only ever on while the picker is up).
        out.putBoolean(S_MANAGE, state.managing && root != null)
        if (root == null) return
        state.pin?.let { out.putString(S_PIN, it) }
        state.confirmDelete?.let { out.putLong(S_CONFIRM, it) }
        val e = state.editor ?: return
        out.putLong(S_TARGET, e.target)
        out.putString(S_NAME, e.name)
        out.putInt(S_AVATAR, e.look.avatar)
        out.putInt(S_COLOR, e.look.color)
        out.putInt(S_SHAPE, e.look.shape)
        out.putString(S_PHOTO, e.look.photo)
        out.putInt(S_COUNT, e.count)
        out.putBoolean(S_PICKING, e.picking)
        e.colorPicker?.let { out.putInt(S_HSV, it) }
    }

    fun restoreState(saved: android.os.Bundle) {
        // After show() put the picker back.
        if (root == null) return
        if (saved.getBoolean(S_MANAGE)) setManaging(true)
        saved.getString(S_PIN)?.let { state.pin = it }
        if (saved.containsKey(S_CONFIRM)) state.confirmDelete = saved.getLong(S_CONFIRM)
        if (!saved.containsKey(S_TARGET)) return
        val look = StremioProfiles.Look(saved.getInt(S_AVATAR), saved.getInt(S_COLOR), saved.getString(S_PHOTO), shape = saved.getInt(S_SHAPE))
        val e = EditorState(
            saved.getLong(S_TARGET), saved.getString(S_NAME).orEmpty(), look, saved.getInt(S_COUNT),
            saved.getBoolean(S_PICKING),
        )
        if (saved.containsKey(S_HSV)) e.colorPicker = saved.getInt(S_HSV)
        openEditor(e)
    }

    internal companion object {
        const val MAX_PROFILES = 8

        /** [EditorState.target] of a profile being made. */
        const val NEW = -1L

        /** The "Add profile" tile's id in [PickerState.fresh] (it pops back in after a delete). */
        const val ADD_TILE = -2L

        /** What a PIN question was asked for. */
        private const val PURPOSE_OPEN = "open"
        private const val PURPOSE_EDIT = "edit"
        private const val PURPOSE_SET = "set"
        /** The parental PIN (P43): Add profile, and Delete (this, then the id). */
        private const val PURPOSE_ADD = "picker_add_profile"
        private const val PURPOSE_DELETE = "picker_delete_profile:"

        /** How long the line under the profiles says what a setup did. */
        private const val SAY_MS = 4_000L

        /** The picked avatar rounding into a circle, before the profile starts loading. */
        const val MORPH_MS = 360L

        /** A deleted tile's exit, before the others close up. */
        private const val REMOVE_MS = 220L

        private const val S_TARGET = "profile_edit_target"
        private const val S_NAME = "profile_edit_name"
        private const val S_AVATAR = "profile_edit_avatar"
        private const val S_COLOR = "profile_edit_color"
        /** An avatar is saved 512px square: a picked photo is decoded no smaller than that. */
        private const val AVATAR_PX = 512

        private const val S_PHOTO = "profile_edit_photo"
        private const val S_SHAPE = "profile_edit_shape"
        private const val S_COUNT = "profile_edit_count"
        private const val S_PICKING = "profile_edit_picking"
        private const val S_HSV = "profile_edit_custom_colour"
        /** Manage profiles was on (P48). */
        private const val S_MANAGE = "profile_manage"
        private const val S_PIN = "profile_pin_question"
        private const val S_CONFIRM = "profile_delete_question"
    }
}

/** One profile on the page: its row, its look, its lock, whether it was used last, its photo's stamp. */
@Immutable
internal data class PickerTile(
    val p: PlaylistEntity,
    val look: StremioProfiles.Look,
    val locked: Boolean,
    val lastUsed: Boolean,
    val photoStamp: Long,
)

/** What "Who's watching?" shows now (written by [ProfilePicker], drawn by [PickerPage]). */
@Stable
internal class PickerState {
    var tiles by mutableStateOf<List<PickerTile>>(emptyList())
    var canAdd by mutableStateOf(false)
    /** The profiles have been read (the page shows nothing of them before). */
    var loaded by mutableStateOf(false)
    var origin by mutableStateOf(ProfilePicker.Origin.LAUNCH)
    var managing by mutableStateOf(false)
    /** The profile being opened (the page is the loading screen); null: the picker. */
    var opening by mutableStateOf<PlaylistEntity?>(null)
    /** The picked avatar has taken off (the flying copy is in its place). */
    var lifted by mutableStateOf(false)
    /** What the line under the profiles says for a few seconds ("Copied 6 addons from Dad"). */
    var message by mutableStateOf<String?>(null)
    /** The line's usual words ("Choose who's watching" once the open profile was deleted). */
    var hintRes by mutableIntStateOf(R.string.r3_lists_profile_hint)
    /** Tiles composed for the first time rise in, one after another (an animated open). */
    var animateIn by mutableStateOf(true)
    /** Tiles (by id; [ProfilePicker.ADD_TILE]) that pop in when they first show (a new profile). */
    val fresh = HashSet<Long>()
    /** Tiles on their way out (deleted). */
    val removing = mutableStateListOf<Long>()
    /** The tile that nods "ready" (its id, and a count so the same one can nod again). */
    var nod by mutableStateOf<Pair<Long, Int>?>(null)
    var editor by mutableStateOf<EditorState?>(null)
    /** The open PIN question ([ProfilePin.key]). */
    var pin by mutableStateOf<String?>(null)
    /** The profile whose "Delete <name>?" is open. */
    var confirmDelete by mutableStateOf<Long?>(null)
    /** Moves when a profile's lock changed (the editor's switch reads it again). */
    var lockVersion by mutableIntStateOf(0)
    /** The system bars (px), from the page's insets. */
    var insetTop by mutableIntStateOf(0)
    var insetBottom by mutableIntStateOf(0)
    /** Each avatar's place in the window (for the flight). */
    val bounds = HashMap<Long, Rect>()
}

/** The profile editor open now: [target] a profile, or [ProfilePicker.NEW]. */
@Stable
internal class EditorState(val target: Long, name: String, look: StremioProfiles.Look, val count: Int, picking: Boolean) {
    var name by mutableStateOf(name)
    var look by mutableStateOf(look)
    /** The system photo picker is open (its answer comes back after a fold too). */
    var picking by mutableStateOf(picking)
    /** Moves with each picked photo (it is always the same temp file). */
    var photoStamp by mutableIntStateOf(0)
    /** "From a film or series" is up. */
    var filmPicker by mutableStateOf(false)
    /** "Move and zoom" is up, on this picture. */
    var placing by mutableStateOf<Placing?>(null)
    /** "Any colour" is open, from this colour. */
    var colorPicker by mutableStateOf<Int?>(null)
}

/**
 * Settings' profile card (R3-08, P48) on its own page (SettingsActivity, which can't show "Who's
 * watching?" itself) asks the main screen for it through the source switch
 * (MainActivity.useSourceIntent), and that opens it as the launch screen (no way back). The card's
 * ask makes that open the chip's version instead: a back arrow, and Back just closes it. One ask,
 * good for a few seconds; [ProfilePicker.show] takes it.
 */
internal object ProfilePickerAsk {
    @Volatile private var askedAt = 0L

    /** The next "Who's watching?" (within [WINDOW_MS]) opens like the chip's. */
    fun asChip(now: Long = android.os.SystemClock.uptimeMillis()) {
        askedAt = now
    }

    /** Whether there is a fresh ask; it is used up either way. */
    fun take(now: Long = android.os.SystemClock.uptimeMillis()): Boolean {
        val at = askedAt
        askedAt = 0L
        return at > 0L && now - at in 0..WINDOW_MS
    }

    private const val WINDOW_MS = 5_000L
}
