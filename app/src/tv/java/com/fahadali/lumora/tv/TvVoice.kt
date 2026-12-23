package com.fahadali.lumora.tv

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.BuildConfig
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.components.drawLumoraHalo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Talking to Lumora (2026-12-23, "a MUST"): the mic in the bar, or the search key where a remote has one. The TV's own speech
 * recogniser (Google's) opens the remote's microphone and writes what it hears; [TvSpeech] reads what was wanted and
 * [TvVoiceAct] does it.
 *
 * Several languages at once: from Android 14 the recogniser is told which ones may come and finds out which one it hears; older
 * ones get them as extra languages where they know that. Not every TV's does either, so Left / Right on the listening screen
 * also sets it to one of them, and it stays there.
 *
 * The remote's own mic button is Google's: Android gives it to the assistant, never to an app. "... on Lumora" said to that
 * comes in through the manifest's search actions and is read in the same way.
 */
internal object TvVoice {
    class Language(val tag: String, val name: String)

    /** Settings › Voice languages: tags, in the order they are offered. */
    const val KEY_LANGUAGES = "voice_languages"
    /** The one it is set to; empty: any of them. */
    private const val KEY_ONE = "voice_language"

    /** Their own names, as people look for them. */
    val LANGUAGES = listOf(
        Language("en-US", "English"), Language("hi-IN", "हिन्दी"), Language("ur-PK", "اردو"), Language("ar-SA", "العربية"),
        Language("bn-IN", "বাংলা"), Language("pa-Guru-IN", "ਪੰਜਾਬੀ"), Language("ta-IN", "தமிழ்"), Language("te-IN", "తెలుగు"),
        Language("ml-IN", "മലയാളം"), Language("kn-IN", "ಕನ್ನಡ"), Language("mr-IN", "मराठी"), Language("gu-IN", "ગુજરાતી"),
        Language("fa-IR", "فارسی"), Language("tr-TR", "Türkçe"), Language("es-ES", "Español"), Language("fr-FR", "Français"),
        Language("de-DE", "Deutsch"), Language("it-IT", "Italiano"), Language("pt-BR", "Português"), Language("nl-NL", "Nederlands"),
        Language("pl-PL", "Polski"), Language("ru-RU", "Русский"), Language("uk-UA", "Українська"), Language("id-ID", "Indonesia"),
        Language("fil-PH", "Filipino"), Language("vi-VN", "Tiếng Việt"), Language("th-TH", "ไทย"), Language("ko-KR", "한국어"),
        Language("ja-JP", "日本語"), Language("cmn-Hans-CN", "中文"),
    )

    /** The TV's own language, and the three most of the app's viewers speak, until chosen otherwise. */
    fun mine(context: Context): List<Language> {
        val saved = context.app.settings.prefs.getString(KEY_LANGUAGES, null)?.split(',')?.filter { it.isNotBlank() }
        val tags = saved ?: run {
            val own = Locale.getDefault().language
            listOfNotNull(LANGUAGES.firstOrNull { it.tag.substringBefore('-') == own }?.tag) + listOf("en-US", "hi-IN", "ur-PK")
        }
        return tags.distinct().mapNotNull { t -> LANGUAGES.firstOrNull { it.tag == t } }.ifEmpty { listOf(LANGUAGES.first()) }
    }

    fun choose(context: Context, tags: List<String>) = context.app.settings.prefs.edit { putString(KEY_LANGUAGES, tags.joinToString(",")) }

    /**
     * The one language asked for when any may be spoken: some services take only one, whatever else is asked (Google's own on
     * a TCL does). Beside a language of South Asia, English is India's: it knows Sholay and Jawan when it hears them.
     */
    internal fun main(tags: List<String>): String {
        val first = tags.firstOrNull() ?: return "en-US"
        return if (first.startsWith("en") && tags.any { it.substringBefore('-') in SOUTH_ASIA }) "en-IN" else first
    }

    private val SOUTH_ASIA = setOf("hi", "ur", "pa", "bn", "ta", "te", "ml", "kn", "mr", "gu")

    fun one(context: Context): String = context.app.settings.prefs.getString(KEY_ONE, "").orEmpty().takeIf { t -> mine(context).any { it.tag == t } }.orEmpty()
    fun setOne(context: Context, tag: String) = context.app.settings.prefs.edit { putString(KEY_ONE, tag) }

    fun system() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)

    /** This TV can hear: a recogniser of its own, or one that brings its own window. */
    fun available(context: Context): Boolean =
        SpeechRecognizer.isRecognitionAvailable(context) || system().resolveActivity(context.packageManager) != null || demo(context) != null

    /** A debug build without a recogniser (the simulator): what it "hears", from a file, so the screen can be looked at. */
    fun demo(context: Context): String? = if (!BuildConfig.DEBUG) null
    else java.io.File(context.cacheDir, "voice-demo.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }

    fun open(act: ComponentActivity) = Listening(act).open()

    // ── Who listens ──

    /**
     * A TV can have several recognisers, and the default one may be deaf: on a TCL it listens to the TV's own microphones, which
     * a switch on its frame turns off, and never to the remote (2026-12-23). Google's TV service is the one that knows the
     * remote: first, then its own window, then the default.
     */
    enum class Ear { TV, WINDOW, DEFAULT }

    private const val KEY_EAR = "voice_ear"
    const val GOOGLE_TV = "com.google.android.katniss"

    /** Google's TV service, if this TV has it. */
    fun tvService(context: Context): ComponentName? = context.packageManager
        .queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        .firstOrNull { it.serviceInfo.packageName == GOOGLE_TV }?.serviceInfo?.let { ComponentName(it.packageName, it.name) }

    /** Those this TV has, the one that heard something last time first. */
    fun ears(context: Context): List<Ear> {
        val all = buildList {
            if (tvService(context) != null) { add(Ear.TV); add(Ear.WINDOW) }
            if (SpeechRecognizer.isRecognitionAvailable(context)) add(Ear.DEFAULT)
        }
        val best = context.app.settings.prefs.getString(KEY_EAR, null)
        return all.sortedByDescending { it.name == best }
    }

    fun hears(context: Context, ear: Ear) = context.app.settings.prefs.edit { putString(KEY_EAR, ear.name) }
}

private class Listening(private val act: ComponentActivity) : RecognitionListener {
    private enum class State { LISTENING, WORKING, MISSED }

    private var state = State.LISTENING
    private val mine = TvVoice.mine(act)
    private var one = TvVoice.one(act)
    private var recognizer: SpeechRecognizer? = null
    private val ears = TvVoice.ears(act)
    private var ear = 0
    /** The quietest and the loudest it reported: the same all along is a microphone that is off, or somebody else's. */
    private var low = Float.MAX_VALUE
    private var high = -Float.MAX_VALUE
    /** How much is asked of the recogniser about languages: 2 the newer way, 1 the older, 0 only the first one. */
    private var asks = 2
    private var detected: String? = null
    private var startedAt = 0L
    private var said = ""
    private var working: Job? = null
    private var examples: Job? = null

    private val words = act.tvText(32f, lines = 2).apply { typeface = TV_TITLE; gravity = Gravity.CENTER }
    private val line = act.tvText(16f, TvColors.TEXT2, lines = 2).apply { gravity = Gravity.CENTER }
    private val orb = Orb(act)
    private val chips = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }

    private val root = object : FrameLayout(act) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = key(event) || super.dispatchKeyEvent(event)
    }.apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x66000000, 0xD9000000.toInt(), 0xF7000000.toInt()))
        alpha = 0f
        isClickable = true
        isFocusable = true
        defaultFocusHighlightEnabled = false
        clipChildren = false
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            addView(orb, LinearLayout.LayoutParams(act.dp(ORB_DP), act.dp(ORB_DP)))
            addView(words, LinearLayout.LayoutParams(act.dp(780), -2).apply { topMargin = act.dp(34) })
            addView(line, LinearLayout.LayoutParams(act.dp(780), -2).apply { topMargin = act.dp(12) })
            addView(chips, LinearLayout.LayoutParams(-2, act.dp(40)).apply { topMargin = act.dp(30) })
        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply { bottomMargin = act.dp(48) })
    }
    private val overlay = TvOverlay(act, root)
    private var system: ActivityResultLauncher<Intent>? = null
    private var permission: ActivityResultLauncher<String>? = null

    fun open() {
        overlay.onBack = { close() }
        overlay.open()
        root.requestFocus()
        root.animate().alpha(1f).setDuration(180).start()
        dressChips()
        permission = act.activityResultRegistry.register("tv_voice_permission", ActivityResultContracts.RequestPermission()) { ok -> if (ok) begin() else askSystem() }
        system = act.activityResultRegistry.register("tv_voice_system", ActivityResultContracts.StartActivityForResult()) { r ->
            val heard = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty().filter { it.isNotBlank() }
            if (heard.isEmpty()) missed(R.string.tv_voice_missed) else heard(heard)
        }
        when {
            !TvVoice.available(act) -> missed(R.string.tv_voice_none)
            TvVoice.demo(act) != null && !SpeechRecognizer.isRecognitionAvailable(act) -> demo(TvVoice.demo(act).orEmpty())
            ears.isEmpty() -> askSystem()
            ContextCompat.checkSelfPermission(act, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> begin()
            else -> permission?.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /**
     * The switch on the TV's frame shuts every app out, Google's own window too: said at once, not after eight seconds of
     * listening to nothing. OK tries all the same (the switch has been moved, or this TV's remote gets through).
     */
    private val switchedOff: Boolean get() = act.getSystemService(android.media.AudioManager::class.java)?.isMicrophoneMute == true

    private fun begin() = if (switchedOff) missed(R.string.tv_voice_mic_off) else listen()

    private fun close() {
        working?.cancel()
        examples?.cancel()
        stopEar()
        permission?.unregister()
        system?.unregister()
        overlay.close { done -> root.animate().alpha(0f).setDuration(160).withEndAction { done() }.start() }
    }

    private fun stopEar() {
        recognizer?.apply { setRecognitionListener(null); cancel(); destroy() }
        recognizer = null
    }

    // ── Listening ──

    private fun listen() {
        stopEar()
        if (ears.getOrNull(ear) == TvVoice.Ear.WINDOW) return askSystem()
        low = Float.MAX_VALUE
        high = -Float.MAX_VALUE
        state = State.LISTENING
        said = ""
        orb.alive = true
        words.setText(R.string.tv_voice_listening)
        words.setTextColor(TvColors.TEXT2)
        showExamples()
        startedAt = android.os.SystemClock.uptimeMillis()
        val tv = if (ears.getOrNull(ear) == TvVoice.Ear.TV) TvVoice.tvService(act) else null
        recognizer = (if (tv != null) SpeechRecognizer.createSpeechRecognizer(act, tv) else SpeechRecognizer.createSpeechRecognizer(act)).also {
            it.setRecognitionListener(this)
            it.startListening(request())
        }
    }

    private fun request(): Intent = TvVoice.system().apply {
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, act.packageName)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        languages(this)
    }

    private fun languages(i: Intent) {
        val first = one.ifEmpty { TvVoice.main(mine.map { it.tag }) }
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, first).putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, first)
        if (one.isNotEmpty() || mine.size < 2) return
        val tags = ArrayList(mine.map { it.tag })
        // Google's recogniser has long taken more languages beside the first like this; others ignore it.
        if (asks >= 1) i.putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", tags.drop(1).toTypedArray())
        if (asks >= 2 && Build.VERSION.SDK_INT >= 34) {
            i.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                .putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, tags)
                .putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_QUICK_RESPONSE)
                .putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, tags)
        }
    }

    /** The recogniser's own window, where ours may not listen (no permission, or none for apps). */
    private fun askSystem() {
        orb.alive = false
        val i = TvVoice.system().putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5).putExtra(RecognizerIntent.EXTRA_PROMPT, act.getString(R.string.tv_voice_prompt))
        languages(i)
        // Google's TV one, not a list to choose from.
        if (TvVoice.Ear.TV in ears) i.setPackage(TvVoice.GOOGLE_TV)
        try {
            system?.launch(i)
        } catch (e: ActivityNotFoundException) {
            missed(R.string.tv_voice_none)
        }
    }

    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) {
        low = minOf(low, rmsdB)
        high = maxOf(high, rmsdB)
        orb.hear(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
    }

    /** Nothing came in at all: not a quiet room, a microphone that isn't there. */
    private val deaf: Boolean get() = said.isBlank() && high - low < DEAF_DB

    /** The next one that could listen; false: there is none. */
    private fun nextEar(why: String): Boolean {
        android.util.Log.i("Lumora", "voice: ${ears.getOrNull(ear)} $why, ${ears.size - ear - 1} left")
        if (ear >= ears.lastIndex) return false
        // It may report more than one thing going wrong: only the first counts (the next one opened twice).
        stopEar()
        ear++
        asks = 2
        root.post { if (overlay.isOpen) listen() }
        return true
    }
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit

    override fun onLanguageDetection(results: Bundle) {
        if (Build.VERSION.SDK_INT >= 34) results.getString(SpeechRecognizer.DETECTED_LANGUAGE)?.let { detected = it }
    }

    override fun onPartialResults(partial: Bundle?) {
        val t = partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { it.isNotBlank() } ?: return
        write(t)
    }

    private fun write(t: String) {
        said = t
        examples?.cancel()
        words.text = t
        words.setTextColor(TvColors.TEXT)
        line.text = ""
    }

    override fun onEndOfSpeech() {
        orb.alive = false
    }

    override fun onResults(results: Bundle?) {
        val all = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }
        if (all.isEmpty()) missed(R.string.tv_voice_missed) else heard(all)
    }

    override fun onError(error: Int) {
        if (state != State.LISTENING || recognizer == null) return
        val quick = android.os.SystemClock.uptimeMillis() - startedAt < QUICK_MS
        when {
            // It doesn't know the languages asked for in this way: less is asked, down to the first one alone.
            asks > 0 && one.isEmpty() && (error == 12 || error == 13 || error == 14 || quick && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) -> {
                asks--
                stopEar()
                root.post { if (overlay.isOpen) listen() }
            }
            quick && nextEar("won't listen ($error)") -> Unit
            error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> askSystem()
            // What came in before it gave up is still what was said.
            said.isNotBlank() -> heard(listOf(said))
            error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> missed(R.string.tv_voice_offline)
            error == 12 || error == 13 -> missed(R.string.tv_voice_no_language)
            deaf && nextEar("heard nothing ($error)") -> Unit
            deaf && switchedOff -> missed(R.string.tv_voice_mic_off)
            else -> missed(R.string.tv_voice_missed)
        }
    }

    private fun missed(why: Int) {
        state = State.MISSED
        orb.alive = false
        examples?.cancel()
        words.setText(why)
        words.setTextColor(TvColors.TEXT)
        line.setText(R.string.tv_voice_again)
    }

    // ── Heard ──

    private fun heard(all: List<String>) {
        if (state == State.WORKING || !overlay.isOpen) return
        state = State.WORKING
        ears.getOrNull(ear)?.let { TvVoice.hears(act, it) }
        write(all.first())
        orb.alive = false
        orb.working = true
        line.setText(R.string.tv_searching)
        stopEar()
        val spoken = detected ?: one.ifEmpty { null }
        val main = act as? TvMainActivity
        if (main == null) {
            // Over a title or a grid: the main screen does it.
            close()
            act.startActivity(TvVoiceAct.intent(act, all.first(), spoken))
            return
        }
        working = act.lifecycleScope.launch {
            val done = TvVoiceAct.run(main, all, spoken)
            orb.working = false
            if (done) close() else missed(R.string.tv_voice_missed)
        }
    }

    private fun demo(script: String) {
        orb.alive = true
        words.setText(R.string.tv_voice_listening)
        words.setTextColor(TvColors.TEXT2)
        showExamples()
        act.lifecycleScope.launch {
            delay(3_500)
            val parts = script.split(' ')
            for (i in parts.indices) {
                orb.hear(0.35f + 0.6f * ((i * 37) % 10) / 10f)
                write(parts.take(i + 1).joinToString(" "))
                delay(420)
            }
            delay(900)
            if (overlay.isOpen) heard(listOf(script))
        }
    }

    // ── What is on the screen ──

    /** Things to say, in the language it is set to (or one after the other in all of them). */
    private fun showExamples() {
        examples?.cancel()
        val tags = if (one.isEmpty()) mine.map { it.tag.substringBefore('-') } else listOf(one.substringBefore('-'))
        val all = act.resources.getStringArray(R.array.tv_voice_examples).map { it.substringBefore('|') to it.substringAfter('|') }
        val mineOnly = all.filter { it.first in tags }.ifEmpty { all.filter { it.first == "en" } }
        // English, Hindi, Urdu, English ...: a turn each.
        val turns = mineOnly.groupBy { it.first }.values.let { by -> (0 until by.maxOf { it.size }).flatMap { i -> by.mapNotNull { it.getOrNull(i) } } }
        examples = act.lifecycleScope.launch {
            var i = 0
            while (true) {
                line.text = act.getString(R.string.tv_voice_try, turns[i % turns.size].second)
                i++
                delay(EXAMPLE_MS)
            }
        }
    }

    private fun dressChips() {
        chips.removeAllViews()
        chips.isVisible = mine.size > 1
        val all = listOf("" to act.getString(R.string.tv_voice_any)) + mine.map { it.tag to it.name }
        all.forEachIndexed { i, (tag, name) ->
            chips.addView(TextView(act).apply {
                text = name
                textSize = 15f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(act.dp(18), 0, act.dp(18), 0)
                val here = tag == one
                typeface = if (here) TV_BOLD else android.graphics.Typeface.DEFAULT
                setTextColor(if (here) TvColors.ON_FOCUS else TvColors.TEXT2)
                background = GradientDrawable().apply { cornerRadius = act.dp(20).toFloat(); setColor(if (here) TvColors.FOCUS_FILL else TvColors.CHIP) }
            }, LinearLayout.LayoutParams(-2, -1).apply { if (i > 0) marginStart = act.dp(10) })
        }
    }

    private fun key(e: KeyEvent): Boolean {
        val code = e.keyCode
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_SEARCH
        if (!ok && TvShellKeys.arrow(code) == null) return false
        if (e.action != KeyEvent.ACTION_DOWN || e.repeatCount > 0) return true
        when {
            ok && state == State.LISTENING -> recognizer?.stopListening()
            ok && state == State.MISSED -> {
                // From the first one again: it may only have been too quiet.
                ear = 0
                asks = 2
                if (ears.isEmpty()) askSystem() else listen()
            }
            state != State.WORKING && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) && mine.size > 1 -> {
                val all = listOf("") + mine.map { it.tag }
                val rtl = root.layoutDirection == View.LAYOUT_DIRECTION_RTL
                val step = if ((code == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl) 1 else -1
                one = all[(all.indexOf(one) + step).mod(all.size)]
                TvVoice.setOne(act, one)
                dressChips()
                asks = 2
                if (TvVoice.demo(act) == null && ears.isNotEmpty()) listen() else showExamples()
            }
        }
        return true
    }

    /** The microphone: it swells and glows with the voice, and breathes while the answer is looked for. */
    private class Orb(context: Context) : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val halo = Paint()
        private val dst = RectF()
        private val icon = ContextCompat.getDrawable(context, R.drawable.tv_ic_voice)!!.mutate()
        private var level = 0f
        private var heard = 0f
        private var clock = 0L

        var alive = true
            set(value) { field = value; if (!value) heard = 0f; invalidate() }
        var working = false
            set(value) { field = value; invalidate() }

        fun hear(l: Float) {
            heard = l
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val now = android.os.SystemClock.uptimeMillis()
            val dt = (now - clock).coerceIn(1L, 50L)
            clock = now
            val breath = (kotlin.math.sin(now / if (working) 160.0 else 620.0).toFloat() + 1f) / 2f
            val target = if (working) 0.25f + 0.5f * breath else if (alive) maxOf(heard, 0.12f + 0.12f * breath) else 0f
            level += (target - level) * (dt / 90f).coerceAtMost(1f)
            val c = width / 2f
            val r = width * (0.30f + 0.09f * level)
            fun ring(k: Float, a: Float) {
                fill.color = ColorUtils.setAlphaComponent(TvLight.accent, (255 * a).toInt())
                canvas.drawCircle(c, c, r * k, fill)
            }
            if (LumoraPrefs.glow(context)) {
                canvas.save()
                canvas.translate(c - r, c - r)
                drawLumoraHalo(canvas, 2 * r, 2 * r, r, dp(20 + 30 * level).toFloat(), TvLight.glow, 0.35f + 0.65f * level, halo, dst)
                canvas.restore()
            }
            ring(1f + 0.55f * level, 0.16f)
            ring(1f + 0.28f * level, 0.26f)
            ring(1f, 1f)
            val s = (r * 0.52f).toInt()
            icon.setTint(TvLight.onAccent)
            icon.setBounds((c - s).toInt(), (c - s).toInt(), (c + s).toInt(), (c + s).toInt())
            icon.draw(canvas)
            if (isShown && (alive || working || level > 0.01f)) postInvalidateOnAnimation()
        }
    }

    private companion object {
        const val ORB_DP = 170
        /** Less than this between the quietest and the loudest: no sound came in. */
        const val DEAF_DB = 1.5f
        const val QUICK_MS = 700L
        const val EXAMPLE_MS = 3_200L
    }
}
