package com.fahadali.lumora.ui.lumen.moments

import android.animation.ValueAnimator
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import java.util.concurrent.ConcurrentHashMap

/**
 * Whether a trailer may play by itself (docs/DESIGN_IDENTITY.md "As built" F.4 "The policy", G.6
 * "The rules"): the stage's trailer and every Moment. A trailer is data, so it is Wi-Fi only (an
 * unmetered, validated network), never in power saver or with animations off, never with Settings ›
 * Appearance › Trailers play by themselves at "Never", and never again after it failed this session.
 *
 * When [check] answers a [Block], the caller simply does its normal thing (the long-press menu, the
 * still art) with no message.
 */
object MomentPolicy {

    /** Why a trailer may not play, in the order [check] tests them. */
    enum class Block { SETTING, METERED, OFFLINE, POWER_SAVE, NO_MOTION, FAILED, NO_TRAILER }

    /** The trailers that failed this session (an error, or no PLAYING within 8 s): not tried again. */
    private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The first [Block] for [ytId] now, or null when it may play. */
    fun check(context: Context, ytId: String?): Block? {
        val id = ytId?.trim().orEmpty()
        return decideNow(context, id, id.isNotEmpty() && id in failed)
    }

    /**
     * The device's own rules only (the setting, the network, power saver, animations): what
     * Moments.warm asks before it creates the WebView with no trailer in hand. Null: allowed.
     */
    fun checkDevice(context: Context): Block? = decideNow(context, DEVICE_ONLY_ID, false)

    /** [ytId] failed (an onError, or no PLAYING within 8 s): it is not tried again this session. */
    fun markFailed(ytId: String) {
        val id = ytId.trim()
        if (id.isNotEmpty()) failed += id
    }

    /** Whether [ytId] failed this session. */
    fun hasFailed(ytId: String?): Boolean = ytId?.trim()?.let { it.isNotEmpty() && it in failed } == true

    private fun decideNow(context: Context, id: String, hasFailed: Boolean): Block? {
        val c = context.applicationContext ?: context
        val settingOn = LumoraPrefs.trailers(c)
        // Cheap answers first: no system service is asked when the setting or the id decide.
        if (!settingOn || id.isEmpty() || hasFailed) {
            return decide(settingOn, id, hasFailed, online = true, unmetered = true, validated = true, powerSave = false, animators = true)
        }
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val network = cm?.activeNetwork
        // Some builds throw for a network that just went away: then it is simply not known (offline).
        val caps = try {
            network?.let { cm?.getNetworkCapabilities(it) }
        } catch (_: RuntimeException) {
            null
        }
        val online = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val unmetered = caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            cm?.isActiveNetworkMetered != true
        val validated = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val powerSave = c.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        val animators = ValueAnimator.areAnimatorsEnabled()
        return decide(settingOn, id, hasFailed, online, unmetered, validated, powerSave, animators)
    }

    /**
     * The decision itself (pure, tested), the first that applies:
     * SETTING (the setting is "Never"), NO_TRAILER (a blank id), FAILED (it failed this session),
     * OFFLINE (no active network), METERED (not NOT_METERED, or not VALIDATED, or the system calls
     * the network metered: mobile data, a hotspot, Data saver), POWER_SAVE, NO_MOTION (animations off).
     */
    internal fun decide(
        settingOn: Boolean,
        id: String?,
        failed: Boolean,
        online: Boolean,
        unmetered: Boolean,
        validated: Boolean,
        powerSave: Boolean,
        animators: Boolean,
    ): Block? = when {
        !settingOn -> Block.SETTING
        id.isNullOrBlank() -> Block.NO_TRAILER
        failed -> Block.FAILED
        !online -> Block.OFFLINE
        !unmetered || !validated -> Block.METERED
        powerSave -> Block.POWER_SAVE
        !animators -> Block.NO_MOTION
        else -> null
    }

    /** The stand-in id [checkDevice] decides with (never a real trailer, never marked failed). */
    private const val DEVICE_ONLY_ID = "-"
}
