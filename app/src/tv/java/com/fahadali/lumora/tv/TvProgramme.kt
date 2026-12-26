package com.fahadali.lumora.tv

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.data.epg.CatchUp
import com.fahadali.lumora.tv.player.TvPlayerActivity
import kotlinx.coroutines.launch

/** What can be done with a programme of the guide: watch its channel, play it from the provider's recording, be reminded of it. */
internal object TvProgramme {
    /** The recording of [p], as the player takes it; null: the provider keeps none. */
    fun recording(act: ComponentActivity, playlist: PlaylistEntity, ch: ChannelEntity, p: ProgrammeEntity): Intent? {
        val url = CatchUp.url(ch, playlist, act.app.repository.xtreamClient(playlist), p.startMs, p.endMs, System.currentTimeMillis()) ?: return null
        val item = TvPlayerActivity.QueueItem(p.title, act.getString(R.string.from_start_subtitle, ch.name), url, ch.logo, null)
        return TvPlayerActivity.queueIntent(act, ch.playlistId, listOf(item), 0)
    }

    /** OK on a programme: on now, its channel; over, its recording; still to come, what can be done about it. */
    fun ok(act: ComponentActivity, playlist: PlaylistEntity, ch: ChannelEntity, p: ProgrammeEntity?, watch: () -> Unit, play: (Intent) -> Unit, changed: () -> Unit) {
        val now = System.currentTimeMillis()
        when {
            p == null || now in p.startMs until p.endMs -> watch()
            p.startMs >= now -> menu(act, playlist, ch, p, watch, play, changed)
            else -> recording(act, playlist, ch, p)?.let(play) ?: TvNotice.show(act, act.getString(R.string.tv_iptv_not_kept, ch.name))
        }
    }

    /** Hold OK: everything there is for it. */
    fun menu(act: ComponentActivity, playlist: PlaylistEntity, ch: ChannelEntity, p: ProgrammeEntity?, watch: () -> Unit, play: (Intent) -> Unit, changed: () -> Unit) {
        act.lifecycleScope.launch {
            val now = System.currentTimeMillis()
            val favourite = act.app.repository.isFavorite(ch.playlistId, ch.url)
            val recording = p?.let { recording(act, playlist, ch, it) }
            TvMenu.show(act, p?.title ?: ch.name, ch.name.takeIf { p != null }, buildList {
                if (recording != null) add(TvMenu.Item(act.getString(if (p.endMs > now) R.string.from_start else R.string.play), R.drawable.tv_ic_history) { play(recording) })
                if (p != null && p.startMs > now) {
                    val set = TvReminders.isSet(act, ch, p)
                    add(TvMenu.Item(act.getString(if (set) R.string.cancel_reminder else R.string.remind_me), R.drawable.tv_ic_history) {
                        if (set) TvReminders.cancel(act, ch, p) else TvReminders.set(act, ch, p)
                        TvNotice.show(act, act.getString(if (set) R.string.reminder_cancelled else R.string.tv_iptv_will_remind))
                        changed()
                    })
                }
                add(TvMenu.Item(act.getString(R.string.watch_live), R.drawable.tv_ic_live) { watch() })
                add(TvMenu.Item(act.getString(if (favourite) R.string.remove_favorite else R.string.add_favorite), if (favourite) R.drawable.tv_ic_favourite else R.drawable.tv_ic_favourite_off) {
                    act.lifecycleScope.launch { act.app.repository.setFavorite(ch.playlistId, ch.url, !favourite, ch) }
                    TvNotice.show(act, if (favourite) R.string.removed_favorite else R.string.added_favorite)
                })
            })
        }
    }
}
