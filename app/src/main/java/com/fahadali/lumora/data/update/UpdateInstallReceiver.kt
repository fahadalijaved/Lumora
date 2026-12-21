package com.fahadali.lumora.data.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.Hud

/**
 * The install session's answer ([UpdateInstaller]). Three things happen here and nothing else:
 *  - **The system wants the user.** STATUS_PENDING_USER_ACTION carries the phone's own
 *    "Update this app?" dialog; it is started, and the user decides.
 *  - **It worked.** The downloaded APK is thrown away (it is the running app now).
 *  - **It didn't.** The reason is said in words on the next screen the user sees ([Hud.later]), not
 *    swallowed. A refused dialog says nothing: the user already knows.
 *
 * Declared in the manifest as not exported: only the system's own PendingIntent reaches it.
 */
class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val app = context.applicationContext
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = confirmIntent(intent) ?: return
                UpdateInstaller.confirming(intent.getStringExtra(UpdateInstaller.EXTRA_VERSION).orEmpty(), Intent(confirm))
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { app.startActivity(confirm) }
                    .onFailure { Log.w(TAG, "update: couldn't open the install dialog", it) }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                Log.i(TAG, "update: installed")
                UpdateInstaller.finished()
                Updates.clear(app)
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                // The user said no. Nothing to report; the file stays for a second try.
                Log.i(TAG, "update: the install was refused")
                UpdateInstaller.finished()
            }

            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                Log.w(TAG, "update: install failed ($status) $message")
                UpdateInstaller.finished()
                // A release APK offered to a debug build (or the other way round) can never install:
                // Android sees two different apps, because they are signed with different keys.
                val text = if (message.contains("SIGNATURE", ignoreCase = true) ||
                    message.contains("INCONSISTENT_CERTIFICATES", ignoreCase = true)
                ) {
                    app.getString(R.string.update_install_signature)
                } else {
                    app.getString(R.string.update_install_failed)
                }
                Hud.later(app, text, long = true)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun confirmIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

    private companion object {
        const val TAG = "Lumora"
    }
}
