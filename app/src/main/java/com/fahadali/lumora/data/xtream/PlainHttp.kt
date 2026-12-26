package com.fahadali.lumora.data.xtream

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A provider's link with the wrong first word (2026-12-22): "https://host:8080/..." for a server that
 * only speaks plain http on that port. Other players quietly try http, so the same link "works for my
 * brother"; Lumora said nothing useful.
 *
 * Plain http carries the login unprotected, so it is only ever a way IN: for a playlist that has never
 * loaded, at a port written in the link, and only when the server itself answered in something that isn't
 * TLS. A certificate that is wrong or expired is a different matter and never falls back; nor does a
 * playlist that has worked over https.
 */
internal object PlainHttp {

    /** [source] with http instead, when [error] says its port doesn't do https at all; else null. */
    fun instead(source: String, error: Throwable, everLoaded: Boolean): HttpUrl? {
        if (everLoaded || !notTls(error)) return null
        val url = source.trim().toHttpUrlOrNull()?.takeIf { it.isHttps && it.port != HTTPS_PORT } ?: return null
        return url.newBuilder().scheme("http").port(url.port).build()
    }

    /**
     * [look] at [source], and once more at its http address where the import would go there too: the look before an import
     * refused links the import loads (the owner's TV, 2026-12-26).
     */
    suspend fun <T> orPlain(source: String, everLoaded: Boolean, look: suspend (String) -> T): T = try {
        look(source)
    } catch (e: java.io.IOException) {
        look(instead(source, e, everLoaded)?.toString() ?: throw e)
    }

    /** The other side answered, but not in TLS: Conscrypt's words for it on Android, the JDK's in tests. */
    fun notTls(error: Throwable): Boolean {
        var e: Throwable? = error
        while (e != null) {
            val said = e.message.orEmpty()
            if (e is javax.net.ssl.SSLException && SAYINGS.any { it in said }) return true
            e = e.cause.takeIf { it !== e }
        }
        return false
    }

    private const val HTTPS_PORT = 443
    private val SAYINGS = listOf(
        "Unable to parse TLS packet header",
        "WRONG_VERSION_NUMBER",
        "wrong version number",
        "HTTP_REQUEST",
        "Unsupported or unrecognized SSL message",
        "plaintext connection",
    )
}

