package com.fahadali.lumora.tv.player

import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import com.fahadali.lumora.app
import com.fahadali.lumora.data.Lang
import com.fahadali.lumora.data.Transcript
import com.fahadali.lumora.data.stremio.SubtitleItem
import com.fahadali.lumora.player.SecondSubtitles
import com.fahadali.lumora.player.SubtitleShift
import com.fahadali.lumora.player.SubtitleZip
import com.fahadali.lumora.tv.TvLight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/**
 * The second subtitle language in the TV player: the phone's layer ([SecondSubtitles]), fed with the addons' best file of the
 * language picked in the dock ([com.fahadali.lumora.data.Settings.secondSubtitles]: the next title keeps it).
 */
internal class TvSecondSubtitles(
    private val act: TvPlayerActivity,
    private val player: Player,
    private val playerView: PlayerView,
    private val subtitles: TvSubtitleController,
) {
    private val settings = act.app.settings
    private var layer: SecondSubtitles? = null
    private var job: Job? = null
    /** The title its lines are of, or are being fetched for. */
    private var of: String? = null

    /** Whether [language] is the one shown second. */
    fun isIt(language: String?): Boolean = settings.secondSubtitles?.let { Lang.same(it, language) } == true

    /** [language] second from now on (null: none). True: there is something to load. */
    fun pick(language: String?): Boolean {
        settings.secondSubtitles = language
        clear()
        return language != null
    }

    /** Another title: its own lines, or none. */
    fun title(url: String) {
        if (url != of) clear()
    }

    private fun clear() {
        job?.cancel()
        of = null
        layer?.set(null)
    }

    /** The lines for [url] from [files] (every subtitle the addons have for it, the best first), once a title. */
    fun load(url: String, files: suspend () -> List<SubtitleItem>) {
        val want = settings.secondSubtitles ?: return
        if (of == url) return
        of = url
        job?.cancel()
        job = act.lifecycleScope.launch {
            val best = files().firstOrNull { Lang.same(it.lang, want) } ?: return@launch
            val lines = withContext(Dispatchers.IO) { read(best, url) } ?: return@launch
            if (of == url) layer().set(lines)
        }
    }

    fun over(text: String, any: Boolean) {
        layer?.over(text, any)
    }

    fun run(on: Boolean) {
        layer?.run(on)
    }

    private fun layer(): SecondSubtitles = layer ?: SecondSubtitles(act, { player.currentPosition }) { TvLight.accent }.also { l ->
        layer = l
        val at = playerView.subtitleView?.let { playerView.indexOfChild(it) } ?: 0
        playerView.addView(l.view, at + 1, FrameLayout.LayoutParams(-1, -1))
        subtitles.second = l
        l.over(player.currentCues)
        l.run(act.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    private fun read(s: SubtitleItem, key: String?): List<Transcript.Line>? {
        val dir = File(act.cacheDir, "transcripts").apply { mkdirs() }
        val file = File(dir, "${SubtitleZip.copyName(s.url, key)}.txt")
        val text = (if (file.exists()) runCatching { file.readText() }.getOrNull() else null) ?: run {
            val bytes = runCatching {
                act.app.http.newCall(Request.Builder().url(s.url).build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes()?.let { SubtitleZip.open(it, key, s.lang).bytes } else null }
            }.getOrNull() ?: return null
            SubtitleShift.decode(bytes) { SubtitleShift.legacyCharset(s.lang) }.also { t ->
                runCatching { file.writeText(t) }
                dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEPT)?.forEach { it.delete() }
            }
        }
        return Transcript.parse(text).takeIf { it.isNotEmpty() }
    }

    private companion object { const val KEPT = 30 }
}
