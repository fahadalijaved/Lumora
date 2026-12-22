package com.fahadali.lumora.data.xtream

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A block page or a Wi-Fi sign-in page where a playlist should be is said for what it is. */
class WebPageAnswerTest {
    @Test fun pagesAreToldFromPlaylistsAndData() {
        for (page in listOf("<!DOCTYPE html><html lang=\"ar\">", "﻿\r\n <html>", "<!-- blocked --><html>", "<HTML><HEAD>")) {
            assertTrue(page, WebPageAnswer.isPage(page))
        }
        for (ok in listOf("#EXTM3U\n#EXTINF:-1,<html> TV", "{\"user_info\":{}}", "[]", "", "<?xml version=\"1.0\"?><tv>")) {
            assertFalse(ok, WebPageAnswer.isPage(ok))
        }
    }

    @Test fun aLoginAnsweredByAPageSaysSo() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<!doctype html><html><body>blocked</body></html>"))
            server.start()
            try {
                XtreamClient(OkHttpClient(), server.url("/"), "u", "p", "test").account()
                fail("a page is no account")
            } catch (_: WebPageAnswer) {
            }
        }
    }

    @Test fun realDataSentAsHtmlStillLoads() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setHeader("Content-Type", "text/html; charset=UTF-8")
                    .setBody("""{"user_info":{"auth":1,"status":"Active","max_connections":"1"},"server_info":{}}"""),
            )
            server.start()
            assertEquals(true, XtreamClient(OkHttpClient(), server.url("/"), "u", "p", "test").account().authenticated)
        }
    }
}
