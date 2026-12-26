package com.fahadali.lumora.tv

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.PreferenceManager
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Remind me" on a TV. A TV shows no notifications, so the reminder comes up in Lumora itself, over whatever is watched there,
 * a minute before the programme starts. Kept in the settings: it is there again after the TV was off.
 */
internal object TvReminders {
    private const val KEY = "tv_programme_reminders"

    private fun prefs(c: Context) = PreferenceManager.getDefaultSharedPreferences(c)
    private fun all(c: Context): Set<String> = prefs(c).getStringSet(KEY, emptySet()).orEmpty()
    private fun change(c: Context, f: (Set<String>) -> Set<String>) = prefs(c).edit { putStringSet(KEY, f(all(c)).toSet()) }

    /** [TvReminderRules.key] of each. */
    fun keys(c: Context): Set<String> = all(c).mapTo(HashSet(), TvReminderRules::keyOf)

    fun isSet(c: Context, ch: ChannelEntity, p: ProgrammeEntity): Boolean = TvReminderRules.key(ch.playlistId, ch.url, p.startMs).let { k -> all(c).any { it.startsWith(k) } }

    fun set(c: Context, ch: ChannelEntity, p: ProgrammeEntity) = change(c) { it + TvReminderRules.write(ch.playlistId, ch.url, p.startMs, p.title) }

    fun cancel(c: Context, ch: ChannelEntity, p: ProgrammeEntity) {
        val k = TvReminderRules.key(ch.playlistId, ch.url, p.startMs)
        change(c) { s -> s.filterNot { it.startsWith(k) }.toSet() }
    }

    /** While [act] is on screen: what is due comes up on it. [watch]: over to that channel. */
    fun follow(act: ComponentActivity, free: () -> Boolean = { true }, watch: (ChannelEntity) -> Unit) {
        act.lifecycleScope.launch {
            act.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    val now = System.currentTimeMillis()
                    val (due, gone) = TvReminderRules.due(all(act), now)
                    if (gone.isNotEmpty()) change(act) { it - gone }
                    if (due != null && free()) {
                        change(act) { it - due.raw }
                        val ch = act.app.repository.channelByUrl(due.playlistId, due.url)
                        if (ch != null) TvMenu.show(
                            act, due.title, act.getString(if (due.startMs > now) R.string.reminder_starts_on else R.string.reminder_on_now, ch.name),
                            listOf(
                                // First, so an OK meant for the film underneath changes nothing.
                                TvMenu.Item(act.getString(R.string.r2pf_setup_later), R.drawable.tv_ic_close) {},
                                TvMenu.Item(act.getString(R.string.reminder_watch), R.drawable.tv_ic_play) { watch(ch) },
                            ),
                        )
                    }
                    delay(LOOK_MS)
                }
            }
        }
    }

    private const val LOOK_MS = 10_000L
}

/** The reminders as they are kept, free of Android (TvReminderRulesTest). */
internal object TvReminderRules {
    class Due(val raw: String, val startMs: Long, val playlistId: Long, val url: String, val title: String)

    fun key(playlistId: Long, url: String, startMs: Long) = "$startMs$SEP$playlistId$SEP$url$SEP"
    fun keyOf(raw: String): String = raw.substringBeforeLast(SEP) + SEP
    fun write(playlistId: Long, url: String, startMs: Long, title: String) = key(playlistId, url, startMs) + title

    private fun read(raw: String): Due? {
        val p = raw.split(SEP, limit = 4)
        return Due(raw, p.getOrNull(0)?.toLongOrNull() ?: return null, p.getOrNull(1)?.toLongOrNull() ?: return null, p.getOrNull(2) ?: return null, p.getOrNull(3) ?: return null)
    }

    /** The first one that is due at [now], and those nobody can be told of any more. */
    fun due(all: Set<String>, now: Long): Pair<Due?, Set<String>> {
        val read = all.associateWith(::read)
        val gone = read.filter { (_, d) -> d == null || d.startMs + LATE_MS < now }.keys
        val due = read.values.filterNotNull().filter { it.raw !in gone && it.startMs - EARLY_MS <= now }.minByOrNull { it.startMs }
        return due to gone
    }

    private const val SEP = "\u0001"
    private const val EARLY_MS = 60_000L
    /** The TV was off when it began: still worth saying for a while. */
    private const val LATE_MS = 15 * 60_000L
}
