package com.fahadali.lumora.data

import android.content.Context
import android.text.format.Formatter
import com.fahadali.lumora.R
import com.fahadali.lumora.data.db.Kind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.io.FilterInputStream
import java.io.InputStream
import java.text.NumberFormat

/**
 * How far a playlist's import is (the owner, 2026-12-26, before a long list on his TV: "there is no progress nothing showing").
 * Said by the import itself while it runs, for the screens that wait for it; nothing is stored.
 */
object ImportProgress {
    /** [kind]: whose list it is (null: one list for all). Coming in: [bytes] so far. Being saved: [saved] titles, [fraction] of the whole. */
    data class Step(val kind: String?, val bytes: Long = 0, val saved: Int = 0, val fraction: Float? = null)

    /** [Step.kind] while the programme guide comes in, after the lists. */
    internal const val GUIDE = "guide"

    private val steps = MutableStateFlow<Map<Long, Step>>(emptyMap())
    val all: StateFlow<Map<Long, Step>> = steps

    fun of(playlistId: Long): Flow<Step?> = steps.map { it[playlistId] }.distinctUntilChanged()

    /**
     * [p]'s list comes in for the first time: its pages wait for the whole of it. It is saved in steps, and following it they
     * would be worked out again at every one.
     */
    fun comingIn(p: com.fahadali.lumora.data.db.PlaylistEntity): Boolean = !p.isStremio && p.updatedAt == 0L && p.lastError == null

    internal fun at(playlistId: Long, step: Step) = steps.update { it + (playlistId to step) }

    internal fun over(playlistId: Long) = steps.update { it - playlistId }

    /** "Saving · Movies · 43,000" */
    fun line(context: Context, step: Step): String = listOfNotNull(
        context.getString(if (step.fraction == null) R.string.import_downloading else R.string.import_saving),
        when (step.kind) {
            Kind.LIVE -> context.getString(R.string.tab_live)
            Kind.MOVIE -> context.getString(R.string.tab_movies)
            Kind.SERIES -> context.getString(R.string.tab_series)
            GUIDE -> context.getString(R.string.tv_guide)
            else -> null
        },
        if (step.fraction == null) Formatter.formatShortFileSize(context, step.bytes).takeIf { step.bytes > 0 }
        else NumberFormat.getIntegerInstance(context.resources.configuration.locales[0]).format(step.saved),
    ).joinToString(" · ")

    /** Counts what is read through it. */
    internal class Counted(input: InputStream) : FilterInputStream(input) {
        var bytes = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) bytes++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) bytes += it }
    }

    /** Copies all of [from], saying how much came at most four times a second. */
    internal fun copy(from: InputStream, to: java.io.OutputStream, came: (Long) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        var said = 0L
        while (true) {
            val n = from.read(buffer)
            if (n < 0) break
            to.write(buffer, 0, n)
            total += n
            val now = System.nanoTime()
            if (now - said >= SAY_NS) {
                said = now
                came(total)
            }
        }
    }

    private const val SAY_NS = 250_000_000L
}
