package com.fahadali.lumora.screens

import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.fahadali.lumora.LumoraApp
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File

/**
 * Lumora as the screen renders run it: WorkManager in its test mode, and every HTTP request
 * answered from recorded fixtures (~/lumora-design-refs/fixtures/http, see [FixtureInterceptor]),
 * so a render never touches the network and always draws the same thing.
 */
class ScreensApp : LumoraApp() {
    @OptIn(coil3.annotation.DelicateCoilApi::class)
    override fun onCreate() {
        // Robolectric's native graphics must be loaded on this (the test) thread first: loaded first
        // on a background thread (Coil, the palette) its JNI setup can't find java.nio classes and
        // aborts the whole JVM ("Class not found: java/nio/ShortBuffer").
        android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
            .also { android.graphics.Canvas(it).drawColor(0) }
            .recycle()
        android.graphics.BitmapFactory.decodeByteArray(ByteArray(0), 0, 0)
        // libnativehelper's JniConstants (the java.nio classes) initialise on first NIO buffer use.
        android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888).apply {
            copyPixelsToBuffer(java.nio.ByteBuffer.allocate(16))
            copyPixelsFromBuffer(java.nio.ByteBuffer.allocate(16))
            copyPixelsToBuffer(java.nio.IntBuffer.allocate(4))
            recycle()
        }
        // Animations off, as a phone can set them: Robolectric's display answers every frame request
        // at once, so an endless animation (the hero, the breathing field) never let the main
        // thread rest and the render hung. Lumora holds still with animations off.
        android.provider.Settings.Global.putFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        android.provider.Settings.Global.putFloat(contentResolver, android.provider.Settings.Global.TRANSITION_ANIMATION_SCALE, 0f)
        android.provider.Settings.Global.putFloat(contentResolver, android.provider.Settings.Global.WINDOW_ANIMATION_SCALE, 0f)
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        WorkManagerTestInitHelper.initializeTestWorkManager(this, Configuration.Builder().build())
        // Coil's singleton loader is static: it outlived the last test of this JVM with its memory
        // cache full (the title page's stand-in render showed Person of Interest's real backdrop,
        // byte-identical to the earlier POI render, because the 12 s hold never applied to a
        // memory hit) and its disk cache in the last test's folder. Each test gets its own (this
        // app is its factory): cold caches in this test's cacheDir, the same as a first launch.
        coil3.SingletonImageLoader.reset()
        if (Screens.lang.isNotEmpty()) {
            // Before any screen is made; the direction comes with it (Arabic and Urdu read from the right).
            val rtl = android.text.TextUtils.getLayoutDirectionFromLocale(java.util.Locale.forLanguageTag(Screens.lang)) == android.view.View.LAYOUT_DIRECTION_RTL
            org.robolectric.RuntimeEnvironment.setQualifiers("+b+" + Screens.lang.replace("-", "+") + if (rtl) "-ldrtl" else "-ldltr")
        }
        if (Screens.light) {
            // Before LumoraApp reads it. The app's own resources too, as Android 12+ gives them to it.
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).edit()
                .putString(com.fahadali.lumora.data.ThemePrefs.KEY_MODE, com.fahadali.lumora.data.ThemePrefs.Mode.LIGHT.name).commit()
            val day = android.content.res.Configuration(resources.configuration)
            day.uiMode = (day.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
                android.content.res.Configuration.UI_MODE_NIGHT_NO
            @Suppress("DEPRECATION")
            resources.updateConfiguration(day, resources.displayMetrics)
        }
        super.onCreate()
    }

    override fun extraInterceptors(): List<Interceptor> = listOf(FixtureInterceptor)
}

/**
 * Serves `https://host/a/b=c.json` from `<fixtures>/http/host_a_b_c.json` (`/` and `=` become `_`,
 * the query is dropped). Anything not recorded is a 404, like a dead addon.
 */
object FixtureInterceptor : Interceptor {
    private val dir: File? = System.getProperty("screens.fixtures")?.let { File(it, "http") }

    fun fileFor(url: okhttp3.HttpUrl): File? {
        val name = (url.host + url.encodedPath).replace('/', '_').replace('=', '_')
        return dir?.let { File(it, java.net.URLDecoder.decode(name, "UTF-8")) }
    }

    /**
     * A render can hold some answers back (ms, by url): art that arrives late, as on the phone's
     * HTTP/1.1 image host. Zero for everything by default.
     */
    @Volatile var delayFor: (okhttp3.HttpUrl) -> Long = { 0L }

    /** A test's own answers, by whole url (an addon written for it): asked before the recorded files. */
    val answers = java.util.concurrent.ConcurrentHashMap<String, String>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        answers[req.url.toString()]?.let { json ->
            return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(json.toResponseBody("application/json".toMediaType())).build()
        }
        // A cache-only request (Coil with the network DISABLED: the palettes' and the soft art's
        // small decodes) never reaches the network in the app: its clients have no HTTP cache, so
        // OkHttp answers "only-if-cached" with a 504 at once. Served from the fixtures here, it
        // fetched every grid tile's 200 KB MetaHub backdrop (a bulk backdrop fetch the app never
        // does) and those decodes held PaletteStore's two permits: no lit poster found its own
        // colour (the film's More like this, every glow in the page's teal, round 1 critics).
        if (req.cacheControl.onlyIfCached) {
            return Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                .code(504).message("Unsatisfiable Request (only-if-cached)")
                .body("".toResponseBody(null))
                .build()
        }
        delayFor(req.url).takeIf { it > 0 }?.let { Thread.sleep(it) }
        var f = fileFor(req.url)
        // Artwork recorded at one size answers every size MetaHub is asked for.
        if (f != null && !f.isFile && req.url.host == "images.metahub.space") {
            val other = File(f.parentFile, f.name.replace(Regex("_(small|large|medium)_"), "_medium_"))
            if (other.isFile) f = other
        }
        val builder = Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
        if (f == null || !f.isFile) {
            return builder.code(404).message("Not recorded").body("{}".toResponseBody("application/json".toMediaType())).build()
        }
        val bytes = f.readBytes()
        val type = when {
            bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
            bytes.size > 3 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> "image/png"
            bytes.size > 11 && String(bytes, 8, 4) == "WEBP" -> "image/webp"
            bytes.size > 4 && String(bytes, 0, 5).startsWith("<svg") -> "image/svg+xml"
            else -> "application/json"
        }
        return builder.code(200).message("OK").body(bytes.toResponseBody(type.toMediaType())).build()
    }
}
