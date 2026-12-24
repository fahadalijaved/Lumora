@file:OptIn(ExperimentalUnsignedTypes::class)

package com.fahadali.lumora.data.plugins

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * What a scraper may ask of Lumora, and nothing else (assets/plugins/prelude.js is the JavaScript
 * side). One instance per scraper run: it holds that run's response bodies and its log.
 *
 * The web: plain http(s) only, never this phone's own network. Loopback, private, link-local and
 * carrier-NAT addresses are refused, by name and after DNS ([PublicDns]): a scraper must not reach
 * the router, a TV on the Wi-Fi, or Lumora's own torrent server on localhost.
 */
class PluginHost(
    private val fetcher: Fetcher,
    val scraperId: String,
) {
    /** One web request, the way prelude.js hands it over. */
    data class FetchRequest(
        val url: String,
        val method: String,
        val headers: Map<String, String>,
        val body: ByteArray?,
        val followRedirects: Boolean,
    )

    /** One answer: the body stays in the host until the scraper reads it. */
    class FetchResponse(
        val status: Int,
        val statusText: String,
        val url: String,
        val headers: Map<String, String>,
        val body: ByteArray,
        val charset: java.nio.charset.Charset,
        val redirected: Boolean,
    )

    fun interface Fetcher {
        suspend fun fetch(request: FetchRequest): FetchResponse
    }

    private val bodies = HashMap<Int, FetchResponse>()
    private var nextBody = 1
    private var bodyBytes = 0L
    private val random = SecureRandom()

    /** The run's console, newest last, kept short. */
    val log = ArrayDeque<String>()

    fun log(level: String, message: String) {
        synchronized(log) {
            log.addLast("$level: ${message.take(MAX_LOG_LINE)}")
            while (log.size > MAX_LOG_LINES) log.removeFirst()
        }
    }

    /** prelude.js' fetch: the request as JSON in, the answer's head as JSON out. */
    suspend fun fetch(json: String): String {
        val o = JsonParser.parseString(json).asJsonObject
        val url = o.get("url")?.asString ?: throw IOException("no url")
        val method = (o.get("method")?.asString ?: "GET").uppercase()
        val headers = LinkedHashMap<String, String>()
        o.getAsJsonObject("headers")?.entrySet()?.forEach { (k, v) -> if (v.isJsonPrimitive) headers[k] = v.asString }
        val body = o.get("bodyText")?.asString?.toByteArray()
            ?: o.get("bodyBase64")?.asString?.let { Base64.getDecoder().decode(it) }
        val response = fetcher.fetch(
            FetchRequest(url, method, headers, body, followRedirects = o.get("redirect")?.asString != "manual"),
        )
        val id = synchronized(bodies) {
            bodyBytes += response.body.size
            if (bodyBytes > MAX_BODY_BYTES_PER_RUN) throw IOException("this scraper downloaded too much")
            (nextBody++).also { bodies[it] = response }
        }
        val out = JsonObject()
        out.addProperty("id", id)
        out.addProperty("status", response.status)
        out.addProperty("statusText", response.statusText)
        out.addProperty("url", response.url)
        out.addProperty("redirected", response.redirected)
        val h = JsonObject()
        response.headers.forEach { (k, v) -> h.addProperty(k, v) }
        out.add("headers", h)
        return out.toString()
    }

    fun bodyText(id: Int): String = body(id).let { String(it.body, it.charset) }

    fun bodyBytes(id: Int): UByteArray = body(id).body.toUByteArray()

    private fun body(id: Int): FetchResponse = synchronized(bodies) { bodies[id] } ?: throw IOException("no such response")

    fun random(n: Int): UByteArray {
        require(n in 0..65_536) { "too many random bytes" }
        return ByteArray(n).also(random::nextBytes).toUByteArray()
    }

    fun digest(alg: String, data: UByteArray): UByteArray =
        MessageDigest.getInstance(hashOf(alg)).digest(data.toByteArray()).toUByteArray()

    fun hmac(hash: String, key: UByteArray, data: UByteArray): UByteArray {
        val name = "Hmac" + hashOf(hash).replace("-", "")
        val mac = Mac.getInstance(name)
        mac.init(SecretKeySpec(key.toByteArray(), name))
        return mac.doFinal(data.toByteArray()).toUByteArray()
    }

    /** WebCrypto's AES-CBC (PKCS#7), AES-CTR (the counter block as the IV) and AES-GCM (tag appended). */
    fun aes(mode: String, encrypt: Boolean, key: UByteArray, iv: UByteArray, data: UByteArray, tagBits: Int): UByteArray {
        val k = SecretKeySpec(key.toByteArray(), "AES")
        val op = if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE
        val cipher = when (mode) {
            "CBC" -> Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(op, k, IvParameterSpec(iv.toByteArray())) }
            "CTR" -> Cipher.getInstance("AES/CTR/NoPadding").apply { init(op, k, IvParameterSpec(iv.toByteArray())) }
            "GCM" -> Cipher.getInstance("AES/GCM/NoPadding").apply { init(op, k, GCMParameterSpec(tagBits, iv.toByteArray())) }
            else -> throw IllegalArgumentException("AES-$mode is not supported")
        }
        return cipher.doFinal(data.toByteArray()).toUByteArray()
    }

    /**
     * A URL the way a browser's `new URL(input, base)` reads it, as JSON of its parts, or "" when it
     * isn't one. http(s) through OkHttp's parser (WHATWG-like); anything else through java.net.URI.
     */
    fun url(input: String, base: String): String {
        val absolute = try {
            if (base.isEmpty()) URI(input.trim()) else URI(base.trim()).resolve(input.trim())
        } catch (_: Exception) {
            // Characters URI refuses but browsers accept (spaces, | in a query): OkHttp parses those.
            if (base.isEmpty()) return http(input.trim()) ?: "" else return base.trim().toHttpUrlOrNull()?.resolve(input.trim())?.let { http(it.toString()) } ?: ""
        }
        if (!absolute.isAbsolute) return ""
        val scheme = absolute.scheme.lowercase()
        if (scheme == "http" || scheme == "https") return http(absolute.toString()) ?: ""
        val o = JsonObject()
        o.addProperty("href", absolute.toString())
        o.addProperty("protocol", "$scheme:")
        o.addProperty("username", "")
        o.addProperty("password", "")
        o.addProperty("host", absolute.rawAuthority.orEmpty())
        o.addProperty("hostname", absolute.host.orEmpty())
        o.addProperty("port", if (absolute.port >= 0) absolute.port.toString() else "")
        o.addProperty("pathname", absolute.rawPath ?: absolute.rawSchemeSpecificPart.orEmpty())
        o.addProperty("search", absolute.rawQuery?.let { "?$it" }.orEmpty())
        o.addProperty("hash", absolute.rawFragment?.let { "#$it" }.orEmpty())
        o.addProperty("origin", "null")
        return o.toString()
    }

    private fun http(href: String): String? {
        val u = href.toHttpUrlOrNull() ?: return null
        val defaultPort = u.port == okhttp3.HttpUrl.defaultPort(u.scheme)
        val host = if (u.host.contains(':')) "[${u.host}]" else u.host
        val hostPort = if (defaultPort) host else "$host:${u.port}"
        val o = JsonObject()
        o.addProperty("href", u.toString())
        o.addProperty("protocol", "${u.scheme}:")
        o.addProperty("username", u.encodedUsername)
        o.addProperty("password", u.encodedPassword)
        o.addProperty("host", hostPort)
        o.addProperty("hostname", host)
        o.addProperty("port", if (defaultPort) "" else u.port.toString())
        o.addProperty("pathname", u.encodedPath)
        o.addProperty("search", u.encodedQuery?.let { "?$it" }.orEmpty())
        o.addProperty("hash", u.encodedFragment?.let { "#$it" }.orEmpty())
        o.addProperty("origin", "${u.scheme}://$hostPort")
        return o.toString()
    }

    companion object {
        private const val MAX_LOG_LINES = 60

        /** What a scraper's requests say they are when it doesn't say; the film it finds is opened as the same one. */
        internal const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        private const val MAX_LOG_LINE = 400
        /** One run may pull this much in all (pages, API answers): past it, its next fetch fails. */
        private const val MAX_BODY_BYTES_PER_RUN = 32L * 1024 * 1024

        private fun hashOf(alg: String): String = when (alg.uppercase().replace("_", "-")) {
            "SHA-1", "SHA1" -> "SHA-1"
            "SHA-256", "SHA256" -> "SHA-256"
            "SHA-384", "SHA384" -> "SHA-384"
            "SHA-512", "SHA512" -> "SHA-512"
            "MD5" -> "MD5"
            else -> throw IllegalArgumentException("$alg is not supported")
        }

        /** Whether [a] is somewhere a scraper must not reach: this phone, the local network, a carrier's NAT. */
        fun isPrivate(a: InetAddress): Boolean {
            if (a.isLoopbackAddress || a.isAnyLocalAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return true
            val b = a.address
            if (a is Inet4Address) {
                val x = b[0].toInt() and 255
                val y = b[1].toInt() and 255
                if (x == 0) return true
                if (x == 100 && y in 64..127) return true // carrier-grade NAT
                if (x == 198 && (y == 18 || y == 19)) return true // benchmarking
            }
            if (a is Inet6Address) {
                val x = b[0].toInt() and 255
                if (x and 0xfe == 0xfc) return true // unique local fc00::/7
            }
            return false
        }
    }

    /** DNS that never answers with an address on this phone or its network. */
    object PublicDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (hostname.equals("localhost", true) || hostname.endsWith(".localhost", true) || hostname.endsWith(".local", true)) {
                throw UnknownHostException("$hostname is on this device's network: plugins can't reach it")
            }
            val all = Dns.SYSTEM.lookup(hostname)
            val public = all.filterNot(::isPrivate)
            if (public.isEmpty()) throw UnknownHostException("$hostname is on this device's network: plugins can't reach it")
            return public
        }
    }

    /**
     * The real web, through Lumora's own OkHttp (its connection pool, its proxy settings), with
     * [PublicDns], shorter timeouts, and the scraper's redirect choice. Browser-like defaults for
     * the headers a scraper didn't set: the sites they read turn away a bare "okhttp".
     */
    class OkHttpFetcher(base: OkHttpClient) : Fetcher {
        private val follow = base.newBuilder()
            .dns(PublicDns)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
        private val manual = follow.newBuilder().followRedirects(false).followSslRedirects(false).build()

        override suspend fun fetch(request: FetchRequest): FetchResponse = withContext(Dispatchers.IO) {
            val url = request.url.toHttpUrlOrNull() ?: throw IOException("only http and https addresses can be fetched")
            val builder = Request.Builder().url(url)
            request.headers.forEach { (k, v) -> runCatching { builder.header(k, v) } }
            if (request.headers.keys.none { it.equals("user-agent", true) }) builder.header("User-Agent", BROWSER_UA)
            if (request.headers.keys.none { it.equals("accept", true) }) builder.header("Accept", "*/*")
            val type = request.headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value?.toMediaTypeOrNull()
            val method = request.method
            val body = when {
                request.body != null -> request.body.toRequestBody(type)
                method == "POST" || method == "PUT" || method == "PATCH" -> ByteArray(0).toRequestBody(type)
                else -> null
            }
            builder.method(method, if (method == "GET" || method == "HEAD") null else body)
            val client = if (request.followRedirects) follow else manual
            client.newCall(builder.build()).execute().use { r ->
                val bytes = r.body?.let { b ->
                    if (b.contentLength() > MAX_BODY) throw IOException("the answer is too large")
                    val source = b.source()
                    if (source.request(MAX_BODY + 1)) throw IOException("the answer is too large")
                    source.readByteArray()
                } ?: ByteArray(0)
                val headers = LinkedHashMap<String, String>()
                for (name in r.headers.names()) headers[name.lowercase()] = r.headers.values(name).joinToString(", ")
                FetchResponse(
                    status = r.code,
                    statusText = r.message,
                    url = r.request.url.toString(),
                    headers = headers,
                    body = bytes,
                    charset = r.body?.contentType()?.charset() ?: Charsets.UTF_8,
                    redirected = r.priorResponse != null,
                )
            }
        }

        private companion object {
            const val MAX_BODY = 16L * 1024 * 1024
        }
    }
}
