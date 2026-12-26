package com.fahadali.lumora.data.xtream

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/**
 * Why a playlist's server couldn't be reached, in a few technical words behind the sentence that says so (the owner, 2026-12-26:
 * a login that works on his phone and not on his TV, and the TV only said it couldn't reach it). Never the error's own text:
 * that can hold the link, and the link holds the login.
 */
internal object LoginReason {

    fun of(error: Throwable): String? {
        val all = generateSequence(error) { e -> e.cause.takeIf { it !== e } }.take(DEEP).toList()
        all.firstNotNullOfOrNull { e -> STATUS.find(e.message.orEmpty())?.value }?.let { return it }
        return when {
            all.any { it is UnknownHostException } -> "DNS"
            all.any { it is CertPathValidatorException || it is CertificateException } -> "TLS certificate"
            all.any { it is SSLException } -> "TLS"
            all.any { it is InterruptedIOException } -> "timeout"
            all.any { it is NoRouteToHostException } -> "no route"
            all.any { it is ConnectException } -> "connection refused"
            all.any { it is IOException } -> "connection lost"
            else -> null
        }
    }

    /** [said], with the reason behind it. */
    fun after(said: String, error: Throwable): String = of(error)?.let { "$said ($it)" } ?: said

    private const val DEEP = 8
    private val STATUS = Regex("HTTP \\d{3}")
}
