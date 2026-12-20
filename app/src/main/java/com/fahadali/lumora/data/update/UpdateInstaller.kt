package com.fahadali.lumora.data.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.Hud
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Hands a downloaded update to the system through a [PackageInstaller] session: the phone shows its
 * own "Update this app?" dialog and does the install, exactly as it would for a file opened from a
 * browser. The app never installs anything silently; it only saves the user the trip to GitHub and
 * the hunt for the right file.
 *
 * Two things the user may have to allow, each asked for only when it is actually needed:
 *  - **Install unknown apps** ([canInstall]). Without it no installer session can start, so
 *    [start] sends the user to that settings screen for Lumora and returns false.
 *  - **The install itself.** The session's status comes back to [UpdateInstallReceiver], which opens
 *    the system's confirmation. Nothing is installed without that tap.
 *
 * A failed install is reported in words ([UpdateInstallReceiver]): the one worth recognising is a
 * signature mismatch, which is what happens when a debug build is running and a release APK (signed
 * with the release key) is offered to it. That isn't a broken update; the two builds are different
 * apps as far as Android is concerned.
 */
object UpdateInstaller {

    private const val TAG = "Lumora"
    internal const val EXTRA_VERSION = "com.fahadali.lumora.update.VERSION"

    /** "Install unknown apps" is allowed for Lumora. */
    fun canInstall(context: Context): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    /** Opens the phone's "Install unknown apps" screen for Lumora. */
    fun askForPermission(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { Hud.later(context, R.string.update_install_not_allowed) }
    }

    /**
     * Writes [apk] into an install session and commits it. True: the system has it and will ask the
     * user. False: it can't be started (no permission yet — the user is sent to allow it — or the
     * session failed), and nothing is pending.
     */
    suspend fun start(context: Context, apk: File, version: String): Boolean = withContext(Dispatchers.IO) {
        if (!apk.isFile || apk.length() <= 0) return@withContext false
        if (!canInstall(context)) {
            askForPermission(context)
            return@withContext false
        }
        val app = context.applicationContext
        val installer = app.packageManager.packageInstaller
        abandonOld(installer)
        var session: PackageInstaller.Session? = null
        try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(app.packageName)
                setSize(apk.length())
                runCatching { setInstallReason(PackageManager.INSTALL_REASON_USER) }
            }
            val id = installer.createSession(params)
            session = installer.openSession(id)
            apk.inputStream().use { input ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                    }
                    session.fsync(out)
                }
            }
            // The system fills the status in: mutable, explicit, our own receiver, not exported.
            val intent = Intent(app, UpdateInstallReceiver::class.java).putExtra(EXTRA_VERSION, version)
            val pending = PendingIntent.getBroadcast(
                app,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pending.intentSender)
            session.close()
            Log.i(TAG, "update: install session $id committed for $version")
            true
        } catch (e: CancellationException) {
            runCatching { session?.abandon() }
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "update: install session failed", e)
            runCatching { session?.abandon() }
            false
        }
    }

    /** Sessions left over from an install that never finished (a reboot, a refused dialog). */
    private fun abandonOld(installer: PackageInstaller) {
        runCatching {
            for (info in installer.mySessions) runCatching { installer.abandonSession(info.sessionId) }
        }
    }
}
