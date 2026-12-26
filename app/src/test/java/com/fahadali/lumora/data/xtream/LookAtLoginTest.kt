package com.fahadali.lumora.data.xtream

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A provider that has get.php shut and lets the login in: the import works there, so the look before it must too. */
class LookAtLoginTest {
    private val asked = ArrayList<String>()
    private val provider = OkHttpClient.Builder().addInterceptor { chain ->
        val path = chain.request().url.encodedPath
        asked += path
        val login = path == "/player_api.php"
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (login) 200 else 403).message("-")
            .body((if (login) """{"user_info":{"auth":1,"status":"Active"},"server_info":{}}""" else "").toResponseBody()).build()
    }.build()

    @Test fun aGetPhpLinkIsAskedAsALogin() = runBlocking {
        assertTrue(lookAtLogin(provider, "http://tv.example:8080/get.php?username=u&password=p&type=m3u_plus", "ua"))
        assertEquals(listOf("/player_api.php"), asked)
    }

    @Test fun aPlainListIsNot() = runBlocking {
        assertFalse(lookAtLogin(provider, "http://tv.example/list.m3u", "ua"))
        assertTrue(asked.isEmpty())
    }
}
