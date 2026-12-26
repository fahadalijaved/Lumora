package com.fahadali.lumora.data.xtream

import okhttp3.OkHttpClient
import okhttp3.Request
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

    /** As a real http server answers a TLS hello (nginx does): in plain words. */
    @Test fun aRealHttpServerAskedInHttpsIsRecognised() {
        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            Thread {
                try {
                    while (true) server.accept().use { s ->
                        s.getInputStream().read(ByteArray(1024))
                        s.getOutputStream().apply { write("HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\nno".toByteArray()); flush() }
                        s.shutdownOutput()
                        while (s.getInputStream().read() >= 0) Unit
                    }
                } catch (_: IOException) {
                    // The test is over.
                }
            }.apply { isDaemon = true }.start()
            val asked = "https://127.0.0.1:${server.localPort}/list.m3u"
            try {
                OkHttpClient().newCall(Request.Builder().url(asked).build()).execute().close()
                fail("an http server can't answer https")
            } catch (e: IOException) {
                assertTrue("${e.javaClass.name}: ${e.message}", PlainHttp.notTls(e))
                assertEquals("http://127.0.0.1:${server.localPort}/list.m3u", PlainHttp.instead(asked, e, everLoaded = false).toString())
            }
        }
    }

    @Test fun onlyTheFirstWordChanges() {
        assertEquals(link.replaceFirst("https", "http"), PlainHttp.instead(link, notTls, everLoaded = false).toString())
        val android = SSLHandshakeException("SSL handshake aborted: error:100000f7:SSL routines:OPENSSL_internal:WRONG_VERSION_NUMBER")
        assertEquals("http://tv.example:8080/", PlainHttp.instead("https://tv.example:8080/", IOException("wrapped", android), false).toString())
    }

    @Test fun theLookBeforeAnImportGoesWhereTheImportGoes() = kotlinx.coroutines.runBlocking {
        val asked = ArrayList<String>()
        val got = PlainHttp.orPlain(link, everLoaded = false) { at -> asked += at; if (at.startsWith("https")) throw notTls; "a playlist" }
        assertEquals("a playlist", got)
        assertEquals(listOf(link, link.replaceFirst("https", "http")), asked)
        for ((error, loaded) in listOf(notTls to true, IOException("timeout") to false)) {
            asked.clear()
            try {
                PlainHttp.orPlain<String>(link, loaded) { at -> asked += at; throw error }
                fail("no second look")
            } catch (e: IOException) {
                assertEquals(error, e)
            }
            assertEquals("the login never goes out in http here", listOf(link), asked)
        }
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
