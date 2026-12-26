package com.fahadali.lumora.data.sync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** A TV on the home network with Lumora open. [open]: its page with the code is up. */
data class SyncFound(val id: String, val name: String, val host: String, val port: Int, val open: Boolean)

/** How a phone and a TV find each other at home (Android's network service discovery): no server, nothing beyond the router. */
internal class SyncFinder(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private var shown: NsdManager.RegistrationListener? = null

    /** The TV can be found from now on; called again when [open] changes. */
    @Synchronized fun show(me: SyncMe, port: Int, open: Boolean) {
        hide()
        val info = NsdServiceInfo().apply {
            serviceName = "Lumora ${me.id.take(SHORT)}"
            serviceType = TYPE
            this.port = port
            setAttribute("id", me.id)
            // One entry of these holds 255 bytes, the key with it.
            setAttribute("name", me.name.take(60))
            setAttribute("open", if (open) "1" else "0")
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(i: NsdServiceInfo?, code: Int) { Log.w(TAG, "sync: can't be found on the network ($code)") }
            override fun onUnregistrationFailed(i: NsdServiceInfo?, code: Int) = Unit
            override fun onServiceRegistered(i: NsdServiceInfo?) = Unit
            override fun onServiceUnregistered(i: NsdServiceInfo?) = Unit
        }
        try {
            nsd?.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
            shown = l
        } catch (e: RuntimeException) {
            Log.w(TAG, "sync: can't be found on the network", e)
        }
    }

    @Synchronized fun hide() {
        shown?.let { runCatching { nsd?.unregisterService(it) } }
        shown = null
    }

    /** The TVs that are there, one after the other as they answer, until nobody listens any more. */
    fun tvs(): Flow<SyncFound> = callbackFlow {
        val seen = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val l = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(i: NsdServiceInfo) { if (i.serviceName.startsWith("Lumora ")) seen.trySend(i) }
            override fun onServiceLost(i: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(type: String?) = Unit
            override fun onDiscoveryStopped(type: String?) = Unit
            override fun onStartDiscoveryFailed(type: String?, code: Int) { close() }
            override fun onStopDiscoveryFailed(type: String?, code: Int) = Unit
        }
        // One at a time: before Android 14 a second question while one is open is refused.
        launch { for (i in seen) resolved(i)?.let { trySend(it) } }
        try {
            nsd?.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) ?: close()
        } catch (e: RuntimeException) {
            Log.w(TAG, "sync: can't look on the network", e)
            close()
        }
        awaitClose { runCatching { nsd?.stopServiceDiscovery(l) } }
    }

    /** Where the TV [id] is now; null: not found in [ms]. */
    suspend fun find(id: String, ms: Long = 6_000): SyncFound? = withTimeoutOrNull(ms) { tvs().firstOrNull { it.id == id } }

    @Suppress("DEPRECATION")
    private suspend fun resolved(i: NsdServiceInfo): SyncFound? = withTimeoutOrNull(4_000) {
        suspendCancellableCoroutine { c ->
            val l = object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo?, code: Int) { if (c.isActive) c.resume(null) }
                override fun onServiceResolved(i: NsdServiceInfo) {
                    fun said(k: String) = i.attributes[k]?.let { String(it) }.orEmpty()
                    val host = i.host?.hostAddress?.substringBefore('%')
                    // Somebody else's service under our name, or an address that isn't of this home.
                    val good = host != null && SyncInvite.atHome(host) && said("id").length == SyncWire.ID
                    if (c.isActive) c.resume(if (good) SyncFound(said("id"), said("name"), host!!, i.port, said("open") == "1") else null)
                }
            }
            try { nsd?.resolveService(i, l) } catch (e: RuntimeException) { if (c.isActive) c.resume(null) }
        }
    }

    private companion object {
        const val TAG = "Lumora"
        const val TYPE = "_lumora._tcp."
        const val SHORT = 13
    }
}
