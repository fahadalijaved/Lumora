package com.fahadali.lumora.ui.main

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import com.fahadali.lumora.R

/** The phone's own fingerprint sheet (Android 11 and newer; a phone without a finger set up has none). */
internal object Fingerprint {
    fun ready(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        context.getSystemService(BiometricManager::class.java)?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    /** [onPin]: the PIN instead (asked for, or the sensor gave up). Returns what takes the sheet down, without a word to anybody. */
    fun ask(activity: Activity, title: String, onOk: () -> Unit, onPin: () -> Unit, onCancel: () -> Unit): () -> Unit {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onPin()
            return {}
        }
        val signal = CancellationSignal()
        var over = false
        fun end(what: () -> Unit) {
            if (over) return
            over = true
            what()
        }
        BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            // The finger is the yes: no second tap.
            .setConfirmationRequired(false)
            .setNegativeButton(activity.getString(R.string.finger_pin), activity.mainExecutor) { _, _ -> end(onPin) }
            .build()
            .authenticate(signal, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = end(onOk)
                override fun onAuthenticationError(code: Int, message: CharSequence) =
                    end(if (code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED) onCancel else onPin)
            })
        return {
            over = true
            signal.cancel()
        }
    }
}
