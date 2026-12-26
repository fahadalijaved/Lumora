package com.fahadali.lumora.tv

import com.fahadali.lumora.data.xtream.XtreamException
import com.fahadali.lumora.tv.TvPhoneForm.Failure
import com.fahadali.lumora.tv.TvPhoneForm.Parsed
import com.fahadali.lumora.tv.TvPhoneForm.Problem
import com.fahadali.lumora.tv.TvPhoneForm.Read
import com.fahadali.lumora.tv.TvPhoneForm.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.URLEncoder
import java.security.SecureRandom

/**
 * R3-16: the TV shell's pure rules. T20, "Add a playlist from your phone": the page, the request
 * parser, the door and the replies. T18, the PIN pad: what each key does, and the wait.
 */
class TvPhoneFormTest {

    private val token = "AAAAAAAAAAAAAAAAAAAAAA"
    private val code = "ACDEFG"

    private fun raw(text: String) = ByteArrayInputStream(text.toByteArray(Charsets.UTF_8))

    private fun get(path: String) = "GET $path HTTP/1.1\r\nHost: 10.0.2.15:4000\r\nUser-Agent: Test\r\n\r\n"

    private fun post(path: String, body: String, script: Boolean = true): String {
        val bytes = body.toByteArray(Charsets.UTF_8)
        return "POST $path HTTP/1.1\r\nHost: 10.0.2.15:4000\r\nContent-Type: application/x-www-form-urlencoded\r\n" +
            (if (script) "X-Lumora: 1\r\n" else "") + "Content-Length: ${bytes.size}\r\n\r\n" + body
    }

    private fun form(vararg pairs: Pair<String, String>) =
        pairs.joinToString("&") { (k, v) -> URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8") }

    private fun request(text: String): TvPhoneForm.Request = (TvPhoneForm.read(raw(text)) as Read.Ok).request

    private val copy = TvPhoneForm.Copy(
        title = "Add a playlist", lead = "Lead", code = "Code", codeMissing = "Enter the code",
        tabXtream = "Xtream login", tabM3u = "M3U link", server = "Server", username = "Username", password = "Password",
        show = "Show", hide = "Hide", url = "Link", name = "Name", send = "Send", sendAnyway = "Send anyway",
        sending = "Sending", sent = "Sent: check your TV", sentMore = "Close this page", closed = "This page has closed",
        unreachable = "Couldn't reach the TV", foot = "Once only", tooMany = "Too many", busy = "Busy",
        tooLarge = "Too large", bad = "Bad", wrongCode = { left -> "Wrong code, $left left" }, problem = { p -> "Problem $p" },
    )

    private val photoCopy = TvPhoneForm.Copy(
        title = "Add a playlist", lead = "Lead", code = "Code", codeMissing = "Enter the code",
        tabXtream = "Xtream login", tabM3u = "M3U link", server = "Server", username = "Username", password = "Password",
        show = "Show", hide = "Hide", url = "Link", name = "Name", send = "Send", sendAnyway = "Send anyway",
        sending = "Sending", sent = "Sent: check your TV", sentMore = "Close this page", closed = "This page has closed",
        unreachable = "Couldn't reach the TV", foot = "Once only", tooMany = "Too many", busy = "Busy",
        tooLarge = "Too large", bad = "Bad", wrongCode = { left -> "Wrong code, $left left" }, problem = { p -> "Problem $p" },
        linkOnly = true, photo = true,
    )

    // ── Reading requests ──

    @Test
    fun readsAGetWithItsPathAndHeaders() {
        val r = request(get("/$token?utm=x#frag"))
        assertEquals("GET", r.method)
        assertEquals("/$token", r.path)
        assertEquals("10.0.2.15:4000", r.headers["host"])
        assertEquals(0, r.body.size)
        assertFalse(r.fromScript)
    }

    @Test
    fun readsAPostWithUrlEncodedFields() {
        val r = request(post("/$token", "kind=xtream&server=example.com%3A8080&username=me&password=p%40ss+word"))
        assertEquals("POST", r.method)
        assertTrue(r.fromScript)
        val fields = TvPhoneForm.formFields(String(r.body, Charsets.UTF_8))!!
        assertEquals("example.com:8080", fields["server"])
        assertEquals("p@ss word", fields["password"])
    }

    @Test
    fun readsHeadersEndingInBareNewlines() {
        val r = TvPhoneForm.read(raw("GET / HTTP/1.0\nHost: x\n\n"))
        assertTrue(r is Read.Ok)
        assertEquals("/", (r as Read.Ok).request.path)
    }

    @Test
    fun anOversizedBodyIsRefusedBeforeReadingIt() {
        val head = "POST /$token HTTP/1.1\r\nContent-Length: ${TvPhoneForm.MAX_BODY + 1}\r\n\r\n"
        assertEquals(Read.TooLarge, TvPhoneForm.read(raw(head)))
        // Exactly the cap is fine.
        val body = "a=" + "b".repeat(TvPhoneForm.MAX_BODY - 2)
        assertTrue(TvPhoneForm.read(raw(post("/$token", body))) is Read.Ok)
    }

    @Test
    fun anOversizedHeadIsBad() {
        val text = "GET / HTTP/1.1\r\nX-Long: " + "a".repeat(TvPhoneForm.MAX_HEAD) + "\r\n\r\n"
        assertEquals(Read.Bad, TvPhoneForm.read(raw(text)))
    }

    @Test
    fun notHttpIsBad() {
        // A browser trying https first sends a TLS hello: turned away at the first byte.
        assertEquals(Read.Bad, TvPhoneForm.read(ByteArrayInputStream(byteArrayOf(0x16, 0x03, 0x01, 0x02, 0x00))))
        assertEquals(Read.Bad, TvPhoneForm.read(raw("GET\r\n\r\n")))
        assertEquals(Read.Bad, TvPhoneForm.read(raw("GET http://evil/ HTTP/1.1\r\n\r\n")))
        assertEquals(Read.Bad, TvPhoneForm.read(raw("GET / HTTP/1.1\r\nHost: x\r\n")))
        // A chunked body, a broken length, a body cut short.
        assertEquals(Read.Bad, TvPhoneForm.read(raw("POST / HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n")))
        assertEquals(Read.Bad, TvPhoneForm.read(raw("POST / HTTP/1.1\r\nContent-Length: ten\r\n\r\n")))
        assertEquals(Read.Bad, TvPhoneForm.read(raw("POST / HTTP/1.1\r\nContent-Length: 10\r\n\r\nabc")))
    }

    @Test
    fun brokenEscapesAreNotAForm() {
        assertNull(TvPhoneForm.formFields("a=%zz"))
        assertEquals(emptyMap<String, String>(), TvPhoneForm.formFields(""))
        assertEquals(mapOf("a" to "", "b" to "1"), TvPhoneForm.formFields("a&b=1"))
    }

    // ── The door ──

    @Test
    fun theTokenOpensThePageWithoutACode() {
        val gate = TvPhoneForm.Gate(token, code)
        assertEquals(Route.Page(needsCode = false, action = "/$token"), gate.route(request(get("/$token"))))
        assertEquals(Route.Page(needsCode = true, action = "/"), gate.route(request(get("/"))))
    }

    @Test
    fun otherPathsAreNotFoundAndNeverCount() {
        val gate = TvPhoneForm.Gate(token, code)
        repeat(10) { assertEquals(Route.NotFound, gate.route(request(get("/favicon.ico")))) }
        assertEquals(Route.NotFound, gate.route(request(get("/${token}x"))))
        assertEquals(0, gate.wrong)
        assertFalse(gate.closed)
    }

    @Test
    fun aPostWithTheTokenIsLetIn() {
        val gate = TvPhoneForm.Gate(token, code)
        val r = gate.route(request(post("/$token", form("kind" to "m3u", "url" to "http://x/y.m3u"))))
        assertTrue(r is Route.Submit)
        assertEquals("http://x/y.m3u", (r as Route.Submit).fields["url"])
    }

    @Test
    fun theTypedCodeIsLetInWhateverItsCaseOrSpacing() {
        val gate = TvPhoneForm.Gate(token, code)
        assertTrue(gate.route(request(post("/", form("code" to " acd-efg ", "kind" to "m3u")))) is Route.Submit)
        assertEquals(0, gate.wrong)
    }

    @Test
    fun aMissingTokenOrCodeIsAskedForAndNotCounted() {
        val gate = TvPhoneForm.Gate(token, code)
        assertEquals(Route.MissingCode, gate.route(request(post("/", form("kind" to "m3u")))))
        assertEquals(Route.MissingCode, gate.route(request(post("/", form("code" to " - ")))))
        assertEquals(0, gate.wrong)
    }

    @Test
    fun wrongCodesCountTowardsFiveThenThePageCloses() {
        val gate = TvPhoneForm.Gate(token, code)
        for (left in 4 downTo 1) {
            assertEquals(Route.WrongCode(left), gate.route(request(post("/", form("code" to "QQQQQQ")))))
        }
        // A stale token (an old page) is a wrong try too.
        assertEquals(Route.WrongCode(0), gate.route(request(post("/AAAAAAAAAAAAAAAAAAAAAB", form("kind" to "m3u")))))
        assertTrue(gate.closed)
        // Closed for everything now, even the right code and the page itself.
        assertEquals(Route.Closed, gate.route(request(post("/", form("code" to code)))))
        assertEquals(Route.Closed, gate.route(request(get("/$token"))))
    }

    @Test
    fun aClosedGateAnswersClosed() {
        val gate = TvPhoneForm.Gate(token, code)
        gate.close()
        assertEquals(Route.Closed, gate.route(request(get("/"))))
    }

    @Test
    fun otherMethodsAndBrokenBodiesAreRefusedWithoutCounting() {
        val gate = TvPhoneForm.Gate(token, code)
        assertEquals(Route.NotAllowed, gate.route(request("PUT /$token HTTP/1.1\r\nContent-Length: 0\r\n\r\n")))
        assertEquals(Route.BadRequest, gate.route(request(post("/$token", "a=%zz"))))
        assertEquals(0, gate.wrong)
    }

    // ── Secrets ──

    @Test
    fun tokensAre128BitsUrlSafe() {
        val t = TvPhoneForm.newToken(SecureRandom())
        assertEquals(22, t.length)
        assertTrue(t.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertNotEquals(t, TvPhoneForm.newToken(SecureRandom()))
    }

    @Test
    fun codesUseOnlyCharactersThatCantBeMisread() {
        val alphabet = TvPhoneForm.CODE_ALPHABET
        for (c in "0O1IL2Z5S8B") assertFalse("'$c' is a look-alike", c in alphabet)
        assertEquals(alphabet.length, alphabet.toSet().size)
        assertTrue(alphabet.all { it in 'A'..'Z' || it in '0'..'9' })
        val random = SecureRandom()
        repeat(200) {
            val c = TvPhoneForm.newCode(random)
            assertEquals(TvPhoneForm.CODE_LENGTH, c.length)
            assertTrue(c.all { it in alphabet })
            assertEquals(c, TvPhoneForm.normalizeCode(c.lowercase()))
        }
    }

    @Test
    fun secretsCompareExactlyAndNeverMatchEmpty() {
        assertTrue(TvPhoneForm.sameSecret("ACDEFG", "ACDEFG"))
        assertFalse(TvPhoneForm.sameSecret("ACDEFH", "ACDEFG"))
        assertFalse(TvPhoneForm.sameSecret("ACDEF", "ACDEFG"))
        assertFalse(TvPhoneForm.sameSecret("", ""))
    }

    // ── What was sent ──

    @Test
    fun anXtreamLoginIsTrimmedAndKeptLikeTheTypedForm() {
        val p = TvPhoneForm.parse(mapOf("kind" to "xtream", "server" to "  example.com:8080/  ", "username" to " me ", "password" to " secret ", "name" to ""))
        val ok = p as Parsed.Ok
        val x = ok.playlist as TvPhoneForm.XtreamLogin
        assertEquals("http://example.com:8080/", x.host.toString())
        assertEquals("me", x.user)
        assertEquals("secret", x.pass)
        assertEquals("example.com", x.name)
        assertFalse(ok.force)
    }

    @Test
    fun aGetPhpLinkInTheServerFieldBringsTheLogin() {
        val p = TvPhoneForm.parse(mapOf("kind" to "xtream", "server" to "http://tv.example.net:80/get.php?username=bob&password=pw&type=m3u_plus"))
        val x = (p as Parsed.Ok).playlist as TvPhoneForm.XtreamLogin
        assertEquals("bob", x.user)
        assertEquals("pw", x.pass)
        assertEquals("tv.example.net", x.host.host)
    }

    @Test
    fun xtreamProblemsNameTheirField() {
        assertEquals(Parsed.Invalid(Problem.SERVER_MISSING), TvPhoneForm.parse(mapOf("kind" to "xtream", "server" to "  ")))
        assertEquals(Parsed.Invalid(Problem.SERVER_SCHEME), TvPhoneForm.parse(mapOf("kind" to "xtream", "server" to "ftp://example.com", "username" to "a", "password" to "b")))
        assertEquals(Parsed.Invalid(Problem.SERVER_INVALID), TvPhoneForm.parse(mapOf("kind" to "xtream", "server" to "not a host", "username" to "a", "password" to "b")))
        assertEquals(Parsed.Invalid(Problem.USER_MISSING), TvPhoneForm.parse(mapOf("kind" to "xtream", "server" to "example.com", "password" to "b")))
        assertEquals(Parsed.Invalid(Problem.PASS_MISSING), TvPhoneForm.parse(mapOf("kind" to "xtream", "server" to "example.com", "username" to "a", "password" to "   ")))
        assertEquals("password", Problem.PASS_MISSING.field)
        assertEquals(Parsed.Invalid(Problem.KIND), TvPhoneForm.parse(mapOf("kind" to "stalker")))
    }

    @Test
    fun anM3uLinkMustBeHttpOrHttps() {
        val ok = TvPhoneForm.parse(mapOf("kind" to "m3u", "url" to "  HTTPS://lists.example.org/a.m3u?x=1  ")) as Parsed.Ok
        val m = ok.playlist as TvPhoneForm.M3uLink
        assertEquals("HTTPS://lists.example.org/a.m3u?x=1", m.url)
        assertEquals("lists.example.org", m.name)
        assertEquals(Parsed.Invalid(Problem.URL_SCHEME), TvPhoneForm.parse(mapOf("kind" to "m3u", "url" to "file:///sdcard/a.m3u")))
        assertEquals(Parsed.Invalid(Problem.URL_SCHEME), TvPhoneForm.parse(mapOf("kind" to "m3u", "url" to "javascript://alert(1)")))
        assertEquals(Parsed.Invalid(Problem.URL_MISSING), TvPhoneForm.parse(mapOf("kind" to "m3u", "url" to "")))
        assertEquals(Parsed.Invalid(Problem.URL_INVALID), TvPhoneForm.parse(mapOf("kind" to "m3u", "url" to "http://")))
        // No scheme: taken as http, like the server field.
        val bare = (TvPhoneForm.parse(mapOf("kind" to "m3u", "url" to "example.org/list.m3u")) as Parsed.Ok).playlist as TvPhoneForm.M3uLink
        assertEquals("http://example.org/list.m3u", bare.url)
    }

    @Test
    fun sendAnywayIsCarried() {
        val ok = TvPhoneForm.parse(mapOf("kind" to "m3u", "url" to "http://a/b", "force" to "1")) as Parsed.Ok
        assertTrue(ok.force)
    }

    @Test
    fun unicodeNamesSurviveTheTripAndAreCappedWhole() {
        val name = "Café Ünïcode 📺 Sports"
        val r = request(post("/$token", form("kind" to "m3u", "url" to "http://a/b", "name" to name)))
        val fields = TvPhoneForm.formFields(String(r.body, Charsets.UTF_8))!!
        val ok = TvPhoneForm.parse(fields) as Parsed.Ok
        assertEquals(name, ok.playlist.name)
        // Capped at MAX_NAME characters, never half an emoji; controls and runs of spaces go.
        val long = "📺".repeat(TvPhoneForm.MAX_NAME + 5)
        val capped = TvPhoneForm.cleanName(long)
        assertEquals(TvPhoneForm.MAX_NAME, capped.codePointCount(0, capped.length))
        assertEquals("a b", TvPhoneForm.cleanName(" a\u0000  \t b "))
    }

    // ── The look at the server ──

    @Test
    fun failuresAreReadLikeTheTypedForm() {
        assertEquals(Failure.REFUSED, TvPhoneForm.xtreamFailure(XtreamException("Login failed. Check the username and password.")))
        assertEquals(Failure.REFUSED, TvPhoneForm.xtreamFailure(XtreamException("HTTP 401")))
        assertEquals(Failure.SERVER_SAID, TvPhoneForm.xtreamFailure(XtreamException("Maintenance (HTTP 503)")))
        assertEquals(Failure.SERVER_SAID, TvPhoneForm.xtreamFailure(XtreamException("Empty response")))
        assertEquals(Failure.UNREACHABLE, TvPhoneForm.xtreamFailure(IOException("timeout")))
        assertEquals(Failure.NOT_XTREAM, TvPhoneForm.xtreamFailure(IllegalStateException("not json")))
        assertEquals("password", Failure.REFUSED.field)
        assertEquals(Failure.NOT_PLAYLIST, TvPhoneForm.m3uFailure(TvPhoneForm.NotAPlaylist()))
        assertEquals(Failure.LINK_UNREACHABLE, TvPhoneForm.m3uFailure(IOException("HTTP 404")))
        assertEquals(Failure.LINK_REFUSED, TvPhoneForm.m3uFailure(XtreamException("HTTP 403")))
    }

    @Test
    fun playlistsAreToldFromWebPages() {
        assertTrue(TvPhoneForm.looksLikePlaylist("\uFEFF#EXTM3U\n#EXTINF:-1,One"))
        assertTrue(TvPhoneForm.looksLikePlaylist("http://a/1.ts"))
        assertFalse(TvPhoneForm.looksLikePlaylist("  <!doctype html>"))
        assertFalse(TvPhoneForm.looksLikePlaylist("{\"error\":1}"))
        assertFalse(TvPhoneForm.looksLikePlaylist(""))
    }

    // ── The page and the replies ──

    /** The photo's page: its script is on that page alone, and the picture is drawn, never fetched or linked. */
    @Test
    fun aPhotoIsPickedOnItsOwnPageOnly() {
        assertFalse(TvPhoneForm.page(copy, "/$token", false).contains("createImageBitmap"))
        val html = TvPhoneForm.page(photoCopy, "/$token", false)
        assertTrue(html.contains("type=\"file\"") && html.contains("createImageBitmap") && html.contains("value=\"photo\""))
        val lower = html.lowercase().replace("todataurl(", "")
        for (bad in listOf("src=", "href=", "url(", "@import", "<link", "<img", "<iframe", "http://", "https://", "/*photo*/")) {
            assertFalse("page has $bad", bad in lower)
        }
        assertEquals(1, Regex("</script>").findAll(html).count())
    }

    @Test
    fun thePageHasNoExternalReferences() {
        for (needsCode in listOf(true, false)) {
            val html = TvPhoneForm.page(copy, if (needsCode) "/" else "/$token", needsCode)
            val lower = html.lowercase()
            for (bad in listOf("src=", "href=", "url(", "@import", "<link", "<img", "<iframe", "//fonts", "cdn")) {
                assertFalse("page has $bad", bad in lower)
            }
            // The only addresses are the fields' examples.
            val outsidePlaceholders = lower.replace(Regex("placeholder=\"[^\"]*\""), "")
            assertFalse(Regex("https?://").containsMatchIn(outsidePlaceholders))
            assertTrue(html.contains("action=\"${if (needsCode) "/" else "/$token"}\""))
            assertEquals(needsCode, html.contains("name=\"code\""))
            assertTrue(html.contains("name=\"server\"") && html.contains("name=\"url\"") && html.contains("type=\"password\""))
        }
    }

    @Test
    fun theWordsAreEscaped() {
        val evil = TvPhoneForm.Copy(
            title = "<script>alert(1)</script>", lead = "a & b", code = "c", codeMissing = "m", tabXtream = "x", tabM3u = "m",
            server = "s", username = "u", password = "p", show = "</script><script>alert(2)//", hide = "h", url = "l", name = "n",
            send = "\"quoted\"", sendAnyway = "a", sending = "s", sent = "s", sentMore = "m", closed = "c", unreachable = "u",
            foot = "f", tooMany = "t", busy = "b", tooLarge = "l", bad = "b", wrongCode = { "w" }, problem = { "p" },
        )
        val html = TvPhoneForm.page(evil, "/", needsCode = true)
        assertFalse(html.contains("<script>alert"))
        assertFalse(html.contains("</script><script>"))
        assertTrue(html.contains("a &amp; b"))
        assertEquals(1, Regex("</script>").findAll(html).count())
    }

    @Test
    fun repliesSayWhatHappened() {
        val sent = String(TvPhoneForm.encode(TvPhoneForm.Reply(200, copy.sent, done = true), copy, script = true), Charsets.UTF_8)
        assertTrue(sent.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue(sent.contains("Content-Type: application/json"))
        assertTrue(sent.contains("Connection: close"))
        assertTrue(sent.contains("Cache-Control: no-store"))
        assertTrue(sent.endsWith("{\"done\":true,\"msg\":\"Sent: check your TV\",\"field\":null,\"retry\":false,\"closed\":false}"))

        val closed = String(TvPhoneForm.encode(TvPhoneForm.Reply(410, copy.closed, closed = true), copy, script = false), Charsets.UTF_8)
        assertTrue(closed.startsWith("HTTP/1.1 410 Gone\r\n"))
        assertTrue(closed.contains("text/html"))
        assertTrue(closed.contains("This page has closed"))
    }

    @Test
    fun contentLengthCountsBytesNotCharacters() {
        val bytes = TvPhoneForm.response(200, "text/plain; charset=utf-8", "📺é")
        val text = String(bytes, Charsets.UTF_8)
        assertTrue(text.contains("Content-Length: 6\r\n"))
    }

    @Test
    fun jsonStringsCantEndTheScript() {
        assertEquals("\"\\u003c/script\\u003e\"", TvPhoneForm.jsonString("</script>"))
        assertEquals("\"a\\\"b\\\\c\\n\"", TvPhoneForm.jsonString("a\"b\\c\n"))
    }

    // ── The QR code and the address ──

    @Test
    fun theQrCodeHasItsQuietZone() {
        val m = TvPhoneForm.qr(TvPhoneForm.pageUrl("192.168.1.23", 41234, token))
        val n = m.size
        assertTrue(n >= 21 + 2 * TvPhoneForm.QUIET_ZONE)
        assertTrue(m.all { it.size == n })
        val q = TvPhoneForm.QUIET_ZONE
        for (i in 0 until n) for (k in 0 until q) {
            assertFalse(m[k][i]); assertFalse(m[n - 1 - k][i]); assertFalse(m[i][k]); assertFalse(m[i][n - 1 - k])
        }
        // The top-left finder pattern starts right inside it.
        assertTrue(m[q][q])
        assertTrue((0 until 7).all { m[q][q + it] })
    }

    @Test
    fun theLanAddressIsAPrivateIpv4OfAnUpInterface() {
        fun ip(s: String) = InetAddress.getByName(s)
        val list = listOf(
            TvPhoneForm.Iface("lo", up = true, loopback = true, addresses = listOf(ip("127.0.0.1"))),
            TvPhoneForm.Iface("p2p0", up = true, loopback = false, addresses = listOf(ip("192.168.49.1"))),
            TvPhoneForm.Iface("eth0", up = false, loopback = false, addresses = listOf(ip("192.168.0.9"))),
            TvPhoneForm.Iface("wlan0", up = true, loopback = false, addresses = listOf(ip("fe80::1"), ip("100.72.1.2"), ip("192.168.1.23"))),
        )
        assertEquals("192.168.1.23", TvPhoneForm.lanAddress(list))
        // Only the hotspot / Wi-Fi Direct one: still better than nothing.
        assertEquals("192.168.49.1", TvPhoneForm.lanAddress(list.take(2)))
        // Nothing private and up: not on a home network.
        assertNull(TvPhoneForm.lanAddress(list.take(1) + list[2]))
        assertNull(TvPhoneForm.lanAddress(emptyList()))
    }

    @Test
    fun theAddressesShown() {
        assertEquals("http://10.0.2.15:4000/$token", TvPhoneForm.pageUrl("10.0.2.15", 4000, token))
        assertEquals("http://10.0.2.15:4000", TvPhoneForm.typedUrl("10.0.2.15", 4000))
    }

    // ── The PIN pad (T18) ──

    private fun ask(pin: String, lockout: TvPinLockout = TvPinLockout()) = TvPinRules(TvPinRules.Mode.ASK, lockout) { it == pin }

    private fun TvPinRules.type(digits: String, now: Long = 0L): TvPinRules.Result {
        var r: TvPinRules.Result = TvPinRules.Result.Ignored
        for (d in digits) r = digit(d, now)
        return r
    }

    @Test
    fun theRightPinOpensAsSoonAsItIsTyped() {
        val r = ask("1234")
        assertEquals(TvPinRules.Result.Typed, r.type("123"))
        assertEquals(TvPinRules.Result.Ok("1234"), r.digit('4', 0L))
    }

    @Test
    fun aLongerPinIsTypedToTheEnd() {
        // The phone allows 4 to 8 digits and only a hash is kept: a 6-digit PIN isn't refused at 4.
        val r = ask("123456")
        assertEquals(TvPinRules.Result.Typed, r.type("12345"))
        assertEquals(5, r.dots)
        assertEquals(TvPinRules.Result.Ok("123456"), r.digit('6', 0L))
    }

    @Test
    fun aWrongPinCountsOnOkOrAtEightDigits() {
        val lock = TvPinLockout()
        val r = ask("1234", lock)
        r.type("99")
        assertEquals(TvPinRules.Result.TooShort, r.ok(0L))
        assertEquals(0, lock.wrong)
        r.type("99")
        assertTrue(r.ready)
        assertEquals(TvPinRules.Result.Wrong(4), r.ok(0L))
        assertEquals("", r.typed)
        assertEquals(TvPinRules.Result.Wrong(3), r.type("99999999"))
        // A ninth digit never comes: the eighth already counted.
        assertEquals(2, lock.wrong)
    }

    @Test
    fun fiveWrongPinsWaitThirtySecondsOnEveryPad() {
        val lock = TvPinLockout()
        val r = ask("1234", lock)
        repeat(4) {
            r.type("0000", now = 1_000L)
            assertTrue(r.ok(1_000L) is TvPinRules.Result.Wrong)
        }
        r.type("0000", now = 1_000L)
        assertEquals(TvPinRules.Result.Waiting(30_000L), r.ok(1_000L))
        // Nothing is taken meanwhile, the right PIN included.
        assertTrue(r.digit('1', 20_000L) is TvPinRules.Result.Waiting)
        assertEquals("", r.typed)
        // Back and open the pad again: still waiting.
        assertTrue(ask("1234", lock).digit('1', 30_999L) is TvPinRules.Result.Waiting)
        // Then it takes PINs again, with a fresh five.
        assertEquals(TvPinRules.Result.Ok("1234"), r.type("1234", now = 31_000L))
        assertEquals(0, lock.wrong)
    }

    @Test
    fun aNewPinIsTypedTwice() {
        val r = TvPinRules(TvPinRules.Mode.SET, TvPinLockout())
        assertEquals(TvPinRules.Step.CHOOSE, r.step)
        r.type("12")
        assertEquals(TvPinRules.Result.TooShort, r.ok(0L))
        r.type("34")
        assertEquals(TvPinRules.Result.Confirm, r.ok(0L))
        assertEquals(TvPinRules.Step.CONFIRM, r.step)
        assertEquals(4, r.dots)
        // Not all of it yet: OK waits.
        assertEquals(TvPinRules.Result.Ignored, r.ok(0L))
        assertEquals(TvPinRules.Result.Ok("1234"), r.type("1234"))
    }

    @Test
    fun aMismatchStartsOver() {
        val r = TvPinRules(TvPinRules.Mode.SET, TvPinLockout())
        // Eight digits: on to confirming by itself.
        assertEquals(TvPinRules.Result.Confirm, r.type("12345678"))
        assertEquals(8, r.dots)
        assertEquals(TvPinRules.Result.Mismatch, r.type("12345670"))
        assertEquals(TvPinRules.Step.CHOOSE, r.step)
        assertEquals("", r.typed)
        assertEquals(4, r.dots)
    }

    @Test
    fun choosingAPinNeverWaits() {
        val lock = TvPinLockout()
        repeat(5) { lock.failed(0L) }
        val r = TvPinRules(TvPinRules.Mode.SET, lock)
        assertEquals(TvPinRules.Result.Typed, r.digit('1', 1L))
    }

    @Test
    fun deleteTakesTheLastDigit() {
        val r = ask("1234")
        r.type("12")
        assertEquals(TvPinRules.Result.Typed, r.delete())
        assertEquals("1", r.typed)
        r.delete()
        assertEquals(TvPinRules.Result.Ignored, r.delete())
        assertEquals(4, r.dots)
    }
}
