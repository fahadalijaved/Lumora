package com.fahadali.lumora.tv

import com.fahadali.lumora.data.xtream.Xtream
import com.fahadali.lumora.data.xtream.XtreamException
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.UnsupportedEncodingException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale

/**
 * R3-16 (T20): the phone's side of "Add a playlist from your phone", with no Android in it so the
 * JVM tests can hold every rule: the one small page the TV serves (dark, readable on the Fold, no
 * fonts, scripts or pictures from anywhere else), how a request is read (a GET for the page, a POST
 * of form fields, the body capped at 16 KB), who may send (the 128-bit token from the QR code in the
 * path, or the 6-character code typed on the page; both compared in constant time; five wrong codes
 * close it), what was sent (an Xtream login or an M3U link, trimmed, http / https only) and the
 * replies. The server around it is [TvAddFromPhone]'s.
 *
 * Plain HTTP on the home network: the token keeps strangers out, and the password crosses the
 * Wi-Fi once, as it would from the TV to the IPTV server itself.
 */
object TvPhoneForm {
    const val MAX_HEAD = 8 * 1024
    const val MAX_BODY = 16 * 1024
    /** With a photo in it (512 px square, as the page makes it). */
    const val MAX_PHOTO_BODY = 700 * 1024
    const val MAX_WRONG = 5
    const val CODE_LENGTH = 6

    /** Letters and digits nobody mixes up reading them off a TV: no 0 / O, 1 / I / L, 2 / Z, 5 / S, 8 / B. */
    const val CODE_ALPHABET = "ACDEFGHJKMNPQRTUVWXY34679"
    const val MAX_NAME = 60

    /** White modules around the code (the QR standard's quiet zone): scanners need it. */
    const val QUIET_ZONE = 4

    /** The page's script sends this header: it wants a JSON answer, not a page. */
    const val HEADER_SCRIPT = "x-lumora"

    const val FIELD_CODE = "code"
    const val FIELD_KIND = "kind"
    const val FIELD_SERVER = "server"
    const val FIELD_USER = "username"
    const val FIELD_PASS = "password"
    const val FIELD_URL = "url"
    const val FIELD_NAME = "name"
    const val FIELD_FORCE = "force"
    const val KIND_XTREAM = "xtream"
    const val KIND_M3U = "m3u"
    /** One link and nothing else: an addon, a plugin repository ([Copy.linkOnly]). */
    const val KIND_LINK = "link"
    /** A picture out of the phone's photos ([Copy.photo]): sent as the page shrank it, a data: address. */
    const val KIND_PHOTO = "photo"

    private const val HTML = "text/html; charset=utf-8"
    private const val JSON = "application/json; charset=utf-8"
    private const val TEXT = "text/plain; charset=utf-8"

    /** The page may only talk to the TV that served it, and load nothing from anywhere. */
    private const val CSP = "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; " +
        "connect-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'"

    // ── Secrets ──

    /** 128 random bits, URL-safe base64 without padding (22 characters): the QR code's path. */
    fun newToken(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(16).also { random.nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /** The code for typing the address by hand: [CODE_LENGTH] characters of [CODE_ALPHABET]. */
    fun newCode(random: SecureRandom = SecureRandom()): String =
        String(CharArray(CODE_LENGTH) { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] })

    /** What was typed, the way the code is kept: capitals, letters and digits only ("acd efg" is "ACDEFG"). */
    fun normalizeCode(typed: String): String =
        typed.uppercase(Locale.ROOT).filter { it in 'A'..'Z' || it in '0'..'9' }

    /** Equal, in time that doesn't depend on where they differ. Never true for an empty secret. */
    fun sameSecret(given: String, secret: String): Boolean =
        secret.isNotEmpty() && MessageDigest.isEqual(given.toByteArray(Charsets.UTF_8), secret.toByteArray(Charsets.UTF_8))

    // ── Reading a request ──

    class Request(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray) {
        /** Sent by the page's script (it shows the answer in place). */
        val fromScript: Boolean get() = headers[HEADER_SCRIPT] == "1"
    }

    sealed interface Read {
        class Ok(val request: Request) : Read
        /** The body is over [MAX_BODY]: answered 413 without reading it. */
        data object TooLarge : Read
        /** Not HTTP we take (a TLS hello, a chunked body, a cut-off request). */
        data object Bad : Read
    }

    /**
     * One request off [input] (buffer it: the head is read a byte at a time): the head up to a blank
     * line (at most [maxHead]), then exactly Content-Length bytes of body (at most [maxBody]). The
     * path loses its query and fragment.
     */
    fun read(input: InputStream, maxHead: Int = MAX_HEAD, maxBody: Int = MAX_BODY): Read {
        val head = ByteArrayOutputStream(512)
        var last = 0
        while (true) {
            val b = input.read()
            if (b < 0) return Read.Bad
            // A request starts with its method in capitals. Anything else (a TLS hello from a
            // browser trying https first) is turned away at once, not waited on.
            if (head.size() == 0 && b !in 'A'.code..'Z'.code) return Read.Bad
            head.write(b)
            if (head.size() > maxHead) return Read.Bad
            last = (last shl 8) or b
            if (last == 0x0D0A0D0A || (last and 0xFFFF) == 0x0A0A) break
        }
        val lines = String(head.toByteArray(), Charsets.ISO_8859_1).split('\n').map { it.trimEnd('\r') }
        val parts = lines.first().split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/")) return Read.Bad
        val method = parts[0]
        if (method.isEmpty() || !method.all { it in 'A'..'Z' }) return Read.Bad
        val target = parts[1]
        if (!target.startsWith("/")) return Read.Bad
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val colon = line.indexOf(':')
            if (colon <= 0) return Read.Bad
            headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] = line.substring(colon + 1).trim()
        }
        if (headers.containsKey("transfer-encoding")) return Read.Bad
        val length = headers["content-length"]?.let { it.toLongOrNull() ?: return Read.Bad } ?: 0L
        if (length < 0) return Read.Bad
        if (length > maxBody) return Read.TooLarge
        val body = ByteArray(length.toInt())
        var got = 0
        while (got < body.size) {
            val n = input.read(body, got, body.size - got)
            if (n < 0) return Read.Bad
            got += n
        }
        val path = target.substringBefore('?').substringBefore('#')
        return Read.Ok(Request(method, path, headers, body))
    }

    /** `a=1&b=x+y` as a map (UTF-8, `+` is a space); null when an escape is broken. */
    fun formFields(body: String): Map<String, String>? {
        val out = LinkedHashMap<String, String>()
        for (pair in body.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val key = if (eq < 0) pair else pair.substring(0, eq)
            val value = if (eq < 0) "" else pair.substring(eq + 1)
            try {
                out[URLDecoder.decode(key, "UTF-8")] = URLDecoder.decode(value, "UTF-8")
            } catch (e: IllegalArgumentException) {
                return null
            } catch (e: UnsupportedEncodingException) {
                return null
            }
        }
        return out
    }

    // ── Who may send ──

    sealed interface Route {
        /** The page. [needsCode]: it came by the typed address, so it asks for the code; it posts to [action]. */
        data class Page(val needsCode: Boolean, val action: String) : Route
        /** A POST with the right token or code: its fields. */
        data class Submit(val fields: Map<String, String>) : Route
        /** A wrong code (or a stale token): [left] more before the page closes (0: it just did). */
        data class WrongCode(val left: Int) : Route
        /** The typed address's form came without a code: nothing was guessed, nothing counted. */
        data object MissingCode : Route
        data object Closed : Route
        data object NotFound : Route
        data object BadRequest : Route
        data object NotAllowed : Route
    }

    /**
     * The door: GET / (asks for the code), GET /<token> (the QR code's page), POST to either. Only
     * POSTs count as tries (a browser asking for /favicon.ico isn't guessing), and after [maxWrong]
     * wrong ones it stays shut. Thread-safe: the server answers on several threads.
     */
    class Gate(private val token: String, private val code: String, private val maxWrong: Int = MAX_WRONG) {
        var wrong = 0
            private set
        var closed = false
            private set

        @Synchronized
        fun close() {
            closed = true
        }

        @Synchronized
        fun route(req: Request): Route {
            if (closed) return Route.Closed
            val path = req.path
            val tokenPath = path.length > 1 && sameSecret(path.substring(1), token)
            return when (req.method) {
                "GET" -> when {
                    path == "/" -> Route.Page(needsCode = true, action = "/")
                    tokenPath -> Route.Page(needsCode = false, action = path)
                    else -> Route.NotFound
                }
                "POST" -> {
                    val fields = formFields(String(req.body, Charsets.UTF_8)) ?: return Route.BadRequest
                    when {
                        tokenPath -> Route.Submit(fields)
                        path == "/" -> {
                            val typed = normalizeCode(fields[FIELD_CODE].orEmpty())
                            when {
                                typed.isEmpty() -> Route.MissingCode
                                sameSecret(typed, code) -> Route.Submit(fields)
                                else -> miss()
                            }
                        }
                        else -> miss()
                    }
                }
                else -> Route.NotAllowed
            }
        }

        private fun miss(): Route {
            wrong++
            if (wrong >= maxWrong) closed = true
            return Route.WrongCode(left = (maxWrong - wrong).coerceAtLeast(0))
        }
    }

    // ── What was sent ──

    sealed interface Playlist {
        val name: String
    }

    /** [host] as the typed Xtream form keeps it (`http://example.com:8080/`). */
    data class XtreamLogin(override val name: String, val host: HttpUrl, val user: String, val pass: String) : Playlist

    data class M3uLink(override val name: String, val url: String) : Playlist

    data class Link(override val name: String, val url: String) : Playlist

    /** What is wrong with a form, and the field the page marks. */
    enum class Problem(val field: String?) {
        KIND(null),
        SERVER_MISSING(FIELD_SERVER),
        SERVER_INVALID(FIELD_SERVER),
        SERVER_SCHEME(FIELD_SERVER),
        USER_MISSING(FIELD_USER),
        PASS_MISSING(FIELD_PASS),
        URL_MISSING(FIELD_URL),
        URL_INVALID(FIELD_URL),
        URL_SCHEME(FIELD_URL),
    }

    sealed interface Parsed {
        /** [force]: "Send anyway" after the TV's look at the server failed (save without looking again). */
        data class Ok(val playlist: Playlist, val force: Boolean) : Parsed
        data class Invalid(val problem: Problem) : Parsed
    }

    fun parse(fields: Map<String, String>): Parsed {
        val force = fields[FIELD_FORCE] == "1"
        val name = cleanName(fields[FIELD_NAME].orEmpty())
        return when (fields[FIELD_KIND]?.trim().orEmpty().ifEmpty { KIND_XTREAM }) {
            KIND_XTREAM -> xtream(fields, name, force)
            KIND_M3U -> m3u(fields, name, force)
            KIND_LINK -> link(fields, force)
            KIND_PHOTO -> fields[FIELD_URL].orEmpty().let { if (it.startsWith("data:image/jpeg;base64,")) Parsed.Ok(Link("", it), force) else Parsed.Invalid(Problem.URL_MISSING) }
            else -> Parsed.Invalid(Problem.KIND)
        }
    }

    private fun xtream(fields: Map<String, String>, name: String, force: Boolean): Parsed {
        val server = fields[FIELD_SERVER].orEmpty().trim()
        if (server.isEmpty()) return Parsed.Invalid(Problem.SERVER_MISSING)
        if (!webScheme(server)) return Parsed.Invalid(Problem.SERVER_SCHEME)
        var user = fields[FIELD_USER].orEmpty().trim()
        var pass = fields[FIELD_PASS].orEmpty().trim()
        // A whole get.php link pasted as the server carries the login in it.
        val fromLink = Xtream.credentialsFromGetPhp(if (schemeOf(server) == null) "http://$server" else server)
        val host = fromLink?.first ?: Xtream.normalizeHost(server) ?: return Parsed.Invalid(Problem.SERVER_INVALID)
        if (fromLink != null) {
            if (user.isEmpty()) user = fromLink.second
            if (pass.isEmpty()) pass = fromLink.third
        }
        if (user.isEmpty()) return Parsed.Invalid(Problem.USER_MISSING)
        if (pass.isEmpty()) return Parsed.Invalid(Problem.PASS_MISSING)
        return Parsed.Ok(XtreamLogin(name.ifEmpty { host.host }, host, user, pass), force)
    }

    private fun m3u(fields: Map<String, String>, name: String, force: Boolean): Parsed {
        val raw = fields[FIELD_URL].orEmpty().trim()
        if (raw.isEmpty()) return Parsed.Invalid(Problem.URL_MISSING)
        if (!webScheme(raw)) return Parsed.Invalid(Problem.URL_SCHEME)
        val url = if (schemeOf(raw) == null) "http://$raw" else raw
        val parsed = url.toHttpUrlOrNull() ?: return Parsed.Invalid(Problem.URL_INVALID)
        return Parsed.Ok(M3uLink(name.ifEmpty { parsed.host }, url), force)
    }

    /** An addon's or a repository's address, as people copy it: https, http, stremio:// or without any of them. */
    private fun link(fields: Map<String, String>, force: Boolean): Parsed {
        val raw = fields[FIELD_URL].orEmpty().trim()
        if (raw.isEmpty()) return Parsed.Invalid(Problem.URL_MISSING)
        val web = if (schemeOf(raw) == "stremio") "https://" + raw.substringAfter("://") else raw
        if (!webScheme(web)) return Parsed.Invalid(Problem.URL_SCHEME)
        val url = if (schemeOf(web) == null) "https://$web" else web
        val parsed = url.toHttpUrlOrNull() ?: return Parsed.Invalid(Problem.URL_INVALID)
        return Parsed.Ok(Link(parsed.host, url), force)
    }

    private val SCHEME = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://")

    private fun schemeOf(s: String): String? = SCHEME.find(s)?.groupValues?.get(1)?.lowercase(Locale.ROOT)

    /** No scheme (taken as http) or http / https. */
    private fun webScheme(s: String): Boolean = schemeOf(s).let { it == null || it == "http" || it == "https" }

    /** A name as stored: no control characters, single spaces, at most [MAX_NAME] characters (never half an emoji). */
    fun cleanName(raw: String): String {
        val clean = raw.filterNot { it.isISOControl() }.trim().replace(Regex("\\s+"), " ")
        if (clean.codePointCount(0, clean.length) <= MAX_NAME) return clean
        return clean.substring(0, clean.offsetByCodePoints(0, MAX_NAME)).trim()
    }

    // ── The TV's look at the server (before saving, as the typed forms do) ──

    /** Why the look failed, and the field the page marks. */
    enum class Failure(val field: String) {
        REFUSED(FIELD_PASS),
        SERVER_SAID(FIELD_SERVER),
        UNREACHABLE(FIELD_SERVER),
        NOT_XTREAM(FIELD_SERVER),
        NOT_PLAYLIST(FIELD_URL),
        LINK_UNREACHABLE(FIELD_URL),
        LINK_REFUSED(FIELD_URL),
    }

    /** Thrown by the M3U look when what came back is a web page or an error, not a playlist. */
    class NotAPlaylist : IOException("Not an M3U playlist")

    /** The same reading of an Xtream error as the typed form's (a refusal marks the password). */
    fun xtreamFailure(e: Exception): Failure = when {
        e is XtreamException && refused(e) -> Failure.REFUSED
        e is XtreamException -> Failure.SERVER_SAID
        e is IOException -> Failure.UNREACHABLE
        else -> Failure.NOT_XTREAM
    }

    fun m3uFailure(e: Exception): Failure = when {
        e is NotAPlaylist -> Failure.NOT_PLAYLIST
        // The login in a get.php link, refused by the server.
        e is XtreamException && refused(e) -> Failure.LINK_REFUSED
        else -> Failure.LINK_UNREACHABLE
    }

    private fun refused(e: XtreamException): Boolean {
        val code = Regex("HTTP (\\d{3})").find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        return if (code == null) e.message != "Empty response" else code == 401 || code == 403
    }

    /** The start of what a link sent could be a playlist: lenient, only a web page or JSON is refused. */
    fun looksLikePlaylist(head: String): Boolean {
        val t = head.trimStart('﻿', ' ', '\t', '\n', '\r')
        return t.isNotEmpty() && !t.startsWith("<") && !t.startsWith("{") && !t.startsWith("[")
    }

    // ── Replies ──

    /** What the page is told. [done]: the TV has it (the page shows "Sent"); [closed]: nothing more will be taken. */
    data class Reply(
        val status: Int,
        val message: String,
        val field: String? = null,
        val retry: Boolean = false,
        val closed: Boolean = false,
        val done: Boolean = false,
    )

    /** The page's words, from the TV app's strings (TvAddFromPhone fills it in). */
    class Copy(
        val title: String,
        val lead: String,
        val code: String,
        val codeMissing: String,
        val tabXtream: String,
        val tabM3u: String,
        val server: String,
        val username: String,
        val password: String,
        val show: String,
        val hide: String,
        val url: String,
        val name: String,
        val send: String,
        val sendAnyway: String,
        val sending: String,
        val sent: String,
        val sentMore: String,
        val closed: String,
        val unreachable: String,
        val foot: String,
        val tooMany: String,
        val busy: String,
        val tooLarge: String,
        val bad: String,
        val wrongCode: (left: Int) -> String,
        val problem: (Problem) -> String,
        /** The page has one field, for a link. */
        val linkOnly: Boolean = false,
        /** With [linkOnly]: a photo is picked instead of a link typed. */
        val photo: Boolean = false,
        /** The app's language, for the browser (and which side its lines start on). */
        val lang: String = "en",
    )

    /** The page's reply as HTTP: JSON for its script, a small page otherwise (no script). */
    fun encode(reply: Reply, copy: Copy, script: Boolean): ByteArray =
        if (script) response(reply.status, JSON, json(reply)) else response(reply.status, HTML, messagePage(copy, reply.message))

    fun pageResponse(copy: Copy, route: Route.Page): ByteArray = response(200, HTML, page(copy, route.action, route.needsCode))

    fun plain(status: Int, text: String): ByteArray = response(status, TEXT, text)

    fun json(r: Reply): String = buildString {
        append("{\"done\":").append(r.done)
        append(",\"msg\":").append(jsonString(r.message))
        append(",\"field\":").append(r.field?.let { jsonString(it) } ?: "null")
        append(",\"retry\":").append(r.retry)
        append(",\"closed\":").append(r.closed)
        append('}')
    }

    fun response(status: Int, type: String, body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n")
            append("Content-Type: ").append(type).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Content-Security-Policy: ").append(CSP).append("\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.ISO_8859_1)
        return head + bytes
    }

    private fun reason(status: Int) = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        409 -> "Conflict"
        410 -> "Gone"
        413 -> "Payload Too Large"
        422 -> "Unprocessable Entity"
        else -> "Error"
    }

    /** The address and login fields are typed from the left in every language. */
    private fun top(copy: Copy) = "<!doctype html><html lang=\"${esc(copy.lang)}\"" + (if (copy.lang in RTL) " dir=\"rtl\"" else "") +
        "><head><meta charset=\"utf-8\"><style>[dir=rtl] input{direction:ltr;text-align:right}</style>"

    private val RTL = setOf("ar", "ur")

    /**
     * The form: Xtream login / M3U link tabs (radio buttons and CSS, so they work without the
     * script), big fields, one Send button; the script sends it in place and shows the TV's answer
     * under it ("Send anyway" after a failed look at the server, as the typed form's Save anyway).
     */
    fun page(copy: Copy, action: String, needsCode: Boolean): String = buildString {
        append(top(copy))
        append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        append("<meta name=\"color-scheme\" content=\"dark\"><meta name=\"referrer\" content=\"no-referrer\">")
        append("<title>").append(esc(copy.title)).append("</title><style>").append(CSS).append("</style></head><body><main>")
        append("<h1>").append(esc(copy.title)).append("</h1>")
        append("<p class=\"lead\">").append(esc(copy.lead)).append("</p>")
        append("<form id=\"f\" method=\"post\" action=\"").append(esc(action)).append("\" autocomplete=\"off\" novalidate>")
        if (needsCode) {
            field(copy.code, FIELD_CODE, "text", "t code", " autocapitalize=\"characters\" maxlength=\"12\" spellcheck=\"false\" autocorrect=\"off\"")
        }
        if (copy.photo) {
            append("<input type=\"hidden\" name=\"").append(FIELD_KIND).append("\" value=\"").append(KIND_PHOTO).append("\">")
            append("<input type=\"hidden\" name=\"").append(FIELD_URL).append("\" id=\"data\">")
            append("<canvas id=\"face\" width=\"512\" height=\"512\" style=\"display:none;width:200px;height:200px;border-radius:50%;margin:18px auto\"></canvas>")
            append("<label class=\"go\" style=\"display:block;text-align:center;background:#23252e;color:#fff\">").append(esc(copy.url))
            append("<input type=\"file\" id=\"pick\" accept=\"image/*\" style=\"position:absolute;opacity:0;width:1px;height:1px\"></label>")
        } else if (copy.linkOnly) {
            append("<input type=\"hidden\" name=\"").append(FIELD_KIND).append("\" value=\"").append(KIND_LINK).append("\">")
            field(copy.url, FIELD_URL, "url", "t", "$PLAIN placeholder=\"https://\"")
        } else {
        append("<input class=\"r\" type=\"radio\" name=\"").append(FIELD_KIND).append("\" id=\"kx\" value=\"").append(KIND_XTREAM).append("\" checked>")
        append("<input class=\"r\" type=\"radio\" name=\"").append(FIELD_KIND).append("\" id=\"km\" value=\"").append(KIND_M3U).append("\">")
        append("<div class=\"tabs\"><label for=\"kx\">").append(esc(copy.tabXtream)).append("</label>")
        append("<label for=\"km\">").append(esc(copy.tabM3u)).append("</label></div>")
        append("<div class=\"x\">")
        field(copy.server, FIELD_SERVER, "text", "t", " inputmode=\"url\"$PLAIN placeholder=\"example.com:8080\"")
        field(copy.username, FIELD_USER, "text", "t", PLAIN)
        append("<div class=\"pw\">")
        field(copy.password, FIELD_PASS, "password", "t", PLAIN)
        append("<button type=\"button\" id=\"show\" class=\"sh\">").append(esc(copy.show)).append("</button></div>")
        append("</div>")
        append("<div class=\"m\">")
        field(copy.url, FIELD_URL, "url", "t", "$PLAIN placeholder=\"http://example.com/playlist.m3u\"")
        append("</div>")
        field(copy.name, FIELD_NAME, "text", "t", " maxlength=\"$MAX_NAME\"")
        }
        append("<button type=\"submit\" id=\"go\" class=\"go\">").append(esc(copy.send)).append("</button>")
        append("<p id=\"msg\" role=\"status\" aria-live=\"polite\"></p>")
        append("</form>")
        append("<div id=\"done\" class=\"done\"><div class=\"tick\">&#10003;</div>")
        append("<p class=\"big\">").append(esc(copy.sent)).append("</p><p>").append(esc(copy.sentMore)).append("</p></div>")
        append("<p class=\"foot\">").append(esc(copy.foot)).append("</p>")
        append("</main><script>var T=")
        append(jsonObject(linkedMapOf("send" to copy.send, "anyway" to copy.sendAnyway, "sending" to copy.sending, "gone" to copy.unreachable, "show" to copy.show, "hide" to copy.hide)))
        append(";").append(if (copy.photo) SCRIPT.replace(PHOTO_AT, PHOTO_SCRIPT) else SCRIPT.replace(PHOTO_AT, "")).append("</script></body></html>")
    }

    /** The answer to a POST sent without the script: the message on its own. */
    fun messagePage(copy: Copy, message: String): String = buildString {
        append(top(copy))
        append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        append("<meta name=\"color-scheme\" content=\"dark\"><meta name=\"referrer\" content=\"no-referrer\">")
        append("<title>").append(esc(copy.title)).append("</title><style>").append(CSS).append("</style></head><body><main>")
        append("<h1>").append(esc(copy.title)).append("</h1><p class=\"big\">").append(esc(message)).append("</p>")
        append("</main></body></html>")
    }

    private fun StringBuilder.field(label: String, name: String, type: String, cls: String, extra: String) {
        append("<label class=\"f\">").append(esc(label))
        append("<input class=\"").append(cls).append("\" type=\"").append(type).append("\" name=\"").append(name).append("\"").append(extra).append(">")
        append("</label>")
    }

    /** For fields where the phone's keyboard must leave the text alone. */
    private const val PLAIN = " autocapitalize=\"none\" autocorrect=\"off\" spellcheck=\"false\""

    fun esc(s: String): String = buildString(s.length + 16) {
        for (c in s) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(c)
        }
    }

    /** A JSON string that is also safe inside a script element (no `</script>` can end it early). */
    fun jsonString(s: String): String = buildString(s.length + 8) {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' || c == '<' || c == '>' || c == '&' || c == ' ' || c == ' ' ->
                append("\\u").append(String.format(Locale.ROOT, "%04x", c.code))
            else -> append(c)
        }
        append('"')
    }

    private fun jsonObject(map: Map<String, String>): String =
        map.entries.joinToString(",", "{", "}") { (k, v) -> jsonString(k) + ":" + jsonString(v) }

    private const val CSS = ":root{color-scheme:dark}*{box-sizing:border-box}html{-webkit-text-size-adjust:100%}" +
        "body{margin:0;background:#0b0c10;color:#fff;font:17px/1.5 system-ui,-apple-system,Roboto,\"Segoe UI\",sans-serif}" +
        "main{max-width:520px;margin:0 auto;padding:28px 20px 44px}" +
        "h1{font-size:27px;line-height:1.2;margin:6px 0 8px}" +
        ".lead{margin:0 0 24px;color:rgba(255,255,255,.78)}" +
        ".f{display:block;margin:0 0 16px;font-size:16px;color:rgba(255,255,255,.78)}" +
        ".t{display:block;width:100%;margin-top:6px;padding:14px 16px;font:inherit;font-size:18px;color:#fff;background:#2A2A2D;" +
        "border:2px solid #2A2A2D;border-radius:14px;outline:none;-webkit-appearance:none;appearance:none}" +
        ".t:focus{border-color:#fff}.t.bad{border-color:#ff8a80}" +
        ".code{font-size:24px;letter-spacing:.3em;text-transform:uppercase}" +
        ".r{position:absolute;opacity:0;width:1px;height:1px;margin:0;pointer-events:none}" +
        ".tabs{display:flex;gap:6px;margin:4px 0 20px;padding:5px;background:#1a1b22;border-radius:999px}" +
        ".tabs label{flex:1;padding:12px 8px;text-align:center;font-weight:600;font-size:16px;color:rgba(255,255,255,.78);" +
        "border-radius:999px;cursor:pointer;-webkit-tap-highlight-color:transparent}" +
        "#kx:checked~.tabs label[for=kx],#km:checked~.tabs label[for=km]{background:#fff;color:#0b0c10}" +
        "#kx:focus-visible~.tabs label[for=kx],#km:focus-visible~.tabs label[for=km]{outline:2px solid #fff;outline-offset:3px}" +
        ".m{display:none}#km:checked~.m{display:block}#km:checked~.x{display:none}" +
        // flow-root: the label's bottom margin stays inside, so the Show button sits on the field's middle.
        ".pw{position:relative;display:flow-root}.pw .t{padding-right:92px}" +
        ".sh{position:absolute;right:8px;bottom:24px;padding:9px 14px;font:inherit;font-size:16px;color:#fff;background:#3a3b47;" +
        "border:0;border-radius:10px}" +
        ".go{display:block;width:100%;margin-top:8px;padding:16px;font:inherit;font-size:18px;font-weight:700;color:#0b0c10;" +
        "background:#fff;border:0;border-radius:999px}.go:disabled{opacity:.55}" +
        "#msg{min-height:1.5em;margin:16px 0 0;font-size:16px}#msg.err{color:#ff8a80}" +
        ".done{display:none;padding:36px 0 8px;text-align:center}" +
        ".tick{width:72px;height:72px;margin:0 auto 18px;border-radius:50%;background:#fff;color:#0b0c10;font-size:40px;" +
        "line-height:72px;font-weight:700}" +
        ".big{margin:0 0 6px;font-size:22px;font-weight:700}" +
        ".foot{margin:28px 0 0;font-size:16px;color:rgba(255,255,255,.7)}"

    /** Sends the form in place and shows the TV's answer (falls back to a plain POST without fetch). */
    /** Where [PHOTO_SCRIPT] goes, in the photo page alone. */
    private const val PHOTO_AT = "/*photo*/"

    /** A photo: its middle, 512 px square, as a JPEG. The picture itself never leaves the phone. */
    private const val PHOTO_SCRIPT = "var pk=document.getElementById('pick');if(pk){b.disabled=true;pk.addEventListener('change',function(){var x=pk.files&&pk.files[0];if(!x)return;" +
        "createImageBitmap(x).then(function(i){var c=document.getElementById('face'),n=Math.min(i.width,i.height);" +
        "c.getContext('2d').drawImage(i,(i.width-n)/2,(i.height-n)/2,n,n,0,0,512,512);c.style.display='block';" +
        "document.getElementById('data').value=c.toDataURL('image/jpeg',0.86);b.disabled=false;say('')}).catch(function(){say(T.gone,'err')})})}"

    private const val SCRIPT = "(function(){" +
        "var f=document.getElementById('f'),b=document.getElementById('go'),m=document.getElementById('msg'),force=false;" +
        "var s=document.getElementById('show');" +
        "if(s)s.addEventListener('click',function(){var p=f.elements.password;var h=p.type==='password';" +
        "p.type=h?'text':'password';s.textContent=h?T.hide:T.show});" +
        "if(!window.fetch)return;" +
        "function say(t,c){m.textContent=t||'';m.className=c||''}" +
        "function mark(n){var e=f.querySelectorAll('.bad');for(var i=0;i<e.length;i++)e[i].classList.remove('bad');" +
        "var el=n&&f.elements[n];if(el&&el.focus){el.classList.add('bad');el.focus()}}" +
        PHOTO_AT +
        "f.addEventListener('input',function(){if(force){force=false;b.textContent=T.send}});" +
        "f.addEventListener('change',function(e){if(e.target&&e.target.name==='kind'){say('');mark(null)}});" +
        "f.addEventListener('submit',function(e){e.preventDefault();if(b.disabled)return;var d=[];" +
        "for(var i=0;i<f.elements.length;i++){var el=f.elements[i];if(!el.name||el.disabled)continue;" +
        "if(el.type==='radio'&&!el.checked)continue;d.push(encodeURIComponent(el.name)+'='+encodeURIComponent(el.value))}" +
        "if(force)d.push('force=1');b.disabled=true;say(T.sending,'');mark(null);" +
        "fetch(f.getAttribute('action'),{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded','X-Lumora':'1'}," +
        "body:d.join('&'),cache:'no-store',credentials:'omit'})" +
        ".then(function(r){return r.json()})" +
        ".then(function(j){if(j.done){f.style.display='none';document.getElementById('done').style.display='block';" +
        "window.scrollTo(0,0);return}say(j.msg,'err');mark(j.field);if(j.closed){b.disabled=true;return}" +
        "b.disabled=false;if(j.retry){force=true;b.textContent=T.anyway}})" +
        ".catch(function(){say(T.gone,'err');b.disabled=false})});" +
        "})();"

    // ── The QR code and the address ──

    /** [text] as QR modules (true = dark), [QUIET_ZONE] white modules around it, one entry per module. */
    fun qr(text: String): Array<BooleanArray> {
        val hints = mapOf<EncodeHintType, Any>(
            EncodeHintType.MARGIN to QUIET_ZONE,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        )
        // 0 x 0 asks for the smallest matrix: one entry per module (the TV scales it up itself).
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        return Array(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y) } }
    }

    /** A network interface as far as [lanAddress] cares. */
    class Iface(val name: String, val up: Boolean, val loopback: Boolean, val addresses: List<InetAddress>)

    /**
     * The TV's address on the home network: the first private (site-local) IPv4 address of an
     * interface that is up and not loopback; Ethernet, then Wi-Fi, then the rest (a hotspot or
     * Wi-Fi Direct interface only when there is nothing else). Null: not on a home network.
     */
    fun lanAddress(ifaces: List<Iface>): String? {
        val ordered = ifaces.filter { it.up && !it.loopback }.sortedBy { rank(it.name) }
        for (i in ordered) for (a in i.addresses) {
            if (a is Inet4Address && a.isSiteLocalAddress && !a.isLoopbackAddress) return a.hostAddress
        }
        return null
    }

    private fun rank(name: String) = when {
        name.startsWith("eth") -> 0
        name.startsWith("wlan") -> 1
        else -> 2
    }

    /** What the QR code opens: the page with the token, no code needed. */
    fun pageUrl(ip: String, port: Int, token: String) = "http://$ip:$port/$token"

    /** What is shown for typing by hand (the page asks for the code). */
    fun typedUrl(ip: String, port: Int) = "http://$ip:$port"
}
