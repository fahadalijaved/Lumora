package com.fahadali.lumora.data.xtream

import okhttp3.Response
import java.io.IOException

/**
 * The address answered with a web page where a playlist or the provider's data should be: a network's
 * "this site is blocked" page, a hotel's sign-in page, a parked domain (2026-12-22: a blocked provider
 * looked like a broken link). Said in words by PlaylistRepository.refresh.
 */
internal class WebPageAnswer : IOException("A web page, not a playlist") {
    companion object {
        /** By its first characters, never its type: plenty of providers send their data as text/html. */
        fun isPage(start: String): Boolean {
            val s = start.trimStart('\uFEFF', ' ', '\t', '\r', '\n').lowercase()
            return s.startsWith("<!doctype html") || s.startsWith("<html") || (s.startsWith("<") && "<html" in s)
        }

        /** Throws when [response]'s body is a page (it is only peeked at: the caller reads it whole). */
        fun check(response: Response) {
            val start = try { response.peekBody(PEEK).string() } catch (_: IOException) { return }
            if (isPage(start)) {
                response.close()
                throw WebPageAnswer()
            }
        }

        private const val PEEK = 1024L
    }
}
