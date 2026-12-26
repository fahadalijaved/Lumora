package com.fahadali.lumora.data.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException

class LoginReasonTest {
    @Test fun saysWhatWentWrong() {
        assertEquals("DNS", LoginReason.of(UnknownHostException("Unable to resolve host")))
        assertEquals("timeout", LoginReason.of(SocketTimeoutException("timeout")))
        assertEquals("timeout", LoginReason.of(InterruptedIOException("timeout")))
        assertEquals("connection refused", LoginReason.of(ConnectException("Failed to connect")))
        assertEquals("TLS", LoginReason.of(SSLHandshakeException("handshake failed")))
        assertEquals("TLS certificate", LoginReason.of(SSLHandshakeException("no").apply { initCause(CertificateException("expired")) }))
        assertEquals("HTTP 403", LoginReason.of(IOException("HTTP 403")))
        assertNull(LoginReason.of(IllegalStateException("not json")))
    }

    @Test fun neverTheLink() {
        val e = IOException("unexpected end of stream on http://host/get.php?username=me&password=secret")
        assertEquals("Couldn't reach it (connection lost)", LoginReason.after("Couldn't reach it", e))
    }
}
