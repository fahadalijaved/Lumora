package com.fahadali.lumora.ui.stremio

import android.content.Context
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.LifecycleCoroutineScope
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.stremio.Stremio
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.launch

/**
 * The addon actions other screens share (install, sign in, sync, reload): Settings › Stremio addons
 * ([AddonsScreen], its own Settings page), MainActivity's stremio:// links, the Sources sheet and
 * the TV app. The page itself is no longer a section of the main screen, so this is no Fragment any
 * more; the name stays for its callers (the TV's included).
 */
object AddonsFragment {
    /** One reload this long after the last change to the list. */
    private const val RELOAD_DEBOUNCE_MS = 1_500L

    /** One for the whole app: the debounce holds across screens and a fold. */
    private var pendingReload: kotlinx.coroutines.Job? = null

    /**
     * One catalog reload after the changes stop (~1.5 s), for [profileId]: removing, putting
     * back, dragging and installing from Explore used to start a full reload for every step.
     * On the app's scope: leaving the page doesn't drop it.
     */
    fun reloadSoon(context: Context, profileId: Long?) {
        val app = context.app
        synchronized(this) {
            pendingReload?.cancel()
            pendingReload = app.appScope.launch {
                kotlinx.coroutines.delay(RELOAD_DEBOUNCE_MS)
                reload(app, profileId)
            }
        }
    }

    /** Re-imports the Stremio source's catalogs (after addons change). */
    /** Re-imports one Stremio profile's catalogs (default: the current profile). */
    fun reload(context: Context, profileId: Long? = null) {
        val app = context.app
        app.appScope.launch {
            val id = profileId ?: app.stremioProfiles.lastProfile.takeIf { it >= 0 } ?: app.repository.ensureStremioPlaylist().id
            // replace: the catalogs have to follow the addon change; KEEP dropped this whenever
            // a refresh was already queued, so a new addon's rows didn't appear.
            RefreshScheduler.refreshNow(context, id, replace = true)
        }
    }

    /**
     * Stremio account sign-in (email + password, sent only to Stremio's API; just the session key is
     * kept), then every addon on the account is brought over, NuvioSync-style.
     */
    /**
     * Sign in: Stremio's link flow first (Google / Apple / email on Stremio's own site, or approve
     * from another device), email + password one tap away. [profileId]: which profile (default:
     * the current one).
     */
    fun promptSignIn(context: Context, scope: LifecycleCoroutineScope?, onDone: () -> Unit = {}, profileId: Long? = null) =
        // A dialog fragment now (survives a fold): how it ended comes back as a fragment result
        // (StremioLinkDialog.KEY_RESULT), not through [onDone] (gone with the screen after a fold).
        StremioLinkDialog.show(context, profileId)

    /** Email + password, sent only to Stremio's API (just the session key is kept). */
    fun promptPasswordSignIn(context: Context, scope: LifecycleCoroutineScope?, onDone: () -> Unit = {}, profileId: Long? = null) =
        PasswordSignInDialog.show(context, profileId)

    /**
     * Re-reads the account's addons and reloads the catalogs. On the app's scope: leaving the
     * page mid-way used to cancel it and show "cancelled" as if Stremio had refused.
     */
    fun sync(context: Context, scope: LifecycleCoroutineScope?, onDone: () -> Unit = {}, profileId: Long? = null) {
        val app = context.app
        val repo = profileId?.let { app.stremioFor(it) } ?: app.stremio
        app.appScope.launch {
            val n = try {
                repo.importFromAccount()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    app.frontActivity?.let { com.fahadali.lumora.ui.common.Hud.show(it, it.getString(R.string.stremio_signin_failed, e.message ?: ""), long = true) }
                }
                return@launch
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                app.frontActivity?.let { com.fahadali.lumora.ui.common.Hud.show(it, it.resources.getQuantityString(R.plurals.stremio_imported, n, n)) }
                reload(app, profileId)
                onDone()
            }
        }
    }

    /**
     * A parental PIN is set and this path can't ask it (no dialog can be shown): nothing is
     * installed, and the notice says where it can be done. False: no PIN, go on.
     */
    internal fun pinRefuses(context: Context): Boolean {
        if (!com.fahadali.lumora.data.ParentalPin(context).isSet) return false
        com.fahadali.lumora.ui.common.Hud.show(context, R.string.r3s_addon_pin_needed, long = true)
        return true
    }

    /**
     * Paste-a-link install dialog; [prefill] comes from a stremio:// link that opened the app.
     * The fold-proof [InstallAddonDialog] (it asks the parental PIN itself when one is set). A
     * screen whose state is already saved (a link that came while it was stopped, as on the TV)
     * gets it once it is started again. Where no dialog can be shown at all, nothing is
     * installed and a notice says so (there is no plain-dialog way around the PIN, R2-13).
     */
    fun promptInstall(context: Context, scope: LifecycleCoroutineScope?, prefill: String?) {
        if (InstallAddonDialog.show(context, prefill)) return
        val activity = context as? FragmentActivity
        if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
            activity.lifecycleScope.launch {
                val shown = activity.lifecycle.withStarted { InstallAddonDialog.show(activity, prefill) }
                if (!shown) unavailable(activity)
            }
            return
        }
        unavailable(context)
    }

    /** Add addon could not open: the PIN's notice when one is set, else that it couldn't. */
    private fun unavailable(context: Context) {
        if (pinRefuses(context)) return
        com.fahadali.lumora.ui.common.Hud.show(context, R.string.shell_addon_install_unavailable, long = true)
    }

    /** Installs [link] into the current profile; refused (said so) while a parental PIN is set. */
    fun install(context: Context, scope: LifecycleCoroutineScope?, link: String) {
        if (Stremio.normalizeManifestUrl(link) == null) return
        if (pinRefuses(context)) return
        com.fahadali.lumora.ui.common.Hud.show(context, R.string.addon_installing)
        (scope ?: context.app.appScope).launch {
            // A cancellation is not "Couldn't install" (rule: no runCatching around a suspend call).
            val outcome = try {
                Result.success(context.app.stremio.install(link))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            outcome
                .onSuccess {
                    com.fahadali.lumora.ui.common.Hud.show(context, context.getString(R.string.addon_installed, it.manifest.name))
                    reload(context)
                }
                .onFailure {
                    com.fahadali.lumora.ui.common.Hud.show(context, context.getString(R.string.addon_failed, it.message ?: it.javaClass.simpleName), long = true)
                }
        }
    }
}
