package com.fahadali.lumora.data.xtream

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** "https://host:8080" for a server that only speaks http there: when Lumora may try http, and when never. */
class PlainHttpTest {
    private val notTls = SSLException("Unable to parse TLS packet header")
    private val link = "https://tv.example:8080/get.php?username=u&password=p&type=m3u_plus"

    @Test fun aRealHttpServerAskedInHttpsIsRecognised() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("#EXTM3U"))
            server.start()
            val asked = "https://127.0.0.1:${server.port}/list.m3u"
            try {
                OkHttpClient().newCall(Request.Builder().url(asked).build()).execute().close()
                fail("an http server can't answer https")
            } catch (e: IOException) {
                assertTrue("${e.javaClass.name}: ${e.message}", PlainHttp.notTls(e))
                assertEquals("http://127.0.0.1:${server.port}/list.m3u", PlainHttp.instead(asked, e, everLoaded = false).toString())
            }
        }
    }

    @Test fun onlyTheFirstWordChanges() {
        assertEquals(link.replaceFirst("https", "http"), PlainHttp.instead(link, notTls, everLoaded = false).toString())
        val android = SSLHandshakeException("SSL handshake aborted: error:100000f7:SSL routines:OPENSSL_internal:WRONG_VERSION_NUMBER")
        assertEquals("http://tv.example:8080/", PlainHttp.instead("https://tv.example:8080/", IOException("wrapped", android), false).toString())
    }

    @Test fun aLoginThatHasTravelledSafelyKeepsDoingSo() {
        assertNull("it has worked over https", PlainHttp.instead(link, notTls, everLoaded = true))
        assertNull("https on its own port", PlainHttp.instead("https://tv.example/get.php?username=u", notTls, false))
    }

    @Test fun aBadCertificateNeverFallsBack() {
        for (e in listOf(
            SSLHandshakeException("java.security.cert.CertPathValidatorException: Trust anchor for certification path not found."),
            SSLPeerUnverifiedException("Hostname tv.example not verified"),
            SSLHandshakeException("Chain validation failed"),
            IOException("timeout"),
        )) {
            assertFalse(e.message, PlainHttp.notTls(e))
            assertNull(PlainHttp.instead(link, e, everLoaded = false))
        }
    }

    @Test fun anHttpLinkIsLeftAlone() {
        assertNull(PlainHttp.instead("http://tv.example:8080/", notTls, false))
        assertNull(PlainHttp.instead("content://files/list.m3u", notTls, false))
    }
}
