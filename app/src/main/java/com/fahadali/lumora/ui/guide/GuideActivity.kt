package com.fahadali.lumora.ui.guide

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.db.ProgrammeEntity
import com.fahadali.lumora.data.epg.EpgRepository
import com.fahadali.lumora.data.xtream.EpgEntry
import com.fahadali.lumora.data.xtream.XtreamClient
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.work.Reminders
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * One channel's programme guide, by day, in Material 3 Expressive ([ChannelGuideScreen], W1-GUIDE).
 * Opened from a channel's long-press "TV guide", the title page, the player's Guide action and
 * Search. Past shows with an archive play as catch-up (Xtream timeshift); the show on air now plays
 * live; an upcoming one offers a reminder.
 *
 * The guide already on the phone (the XMLTV download, for every kind of playlist) shows at once;
 * an Xtream login's own list is asked behind it only to learn which past shows have a recording,
 * or for everything when the channel has no guide id. M3U users used to be told they needed Xtream
 * even with their programmes downloaded, and a network error printed the raw exception.
 *
 * A fold recreates it from its extras; the day, the list's place and an open programme sheet are the
 * page's saved state.
 */
class GuideActivity : AppCompatActivity() {

    private val repo by lazy { app.repository }
    private val ui = ChannelGuideUi()

    private var channel: ChannelEntity? = null
    private var playlist: PlaylistEntity? = null
    /** Null: not an Xtream login (no catch-up, and the guide comes from the XMLTV download only). */
    private var client: XtreamClient? = null
    private var loadJob: Job? = null

    private val zone = ZoneId.systemDefault()
    private val timeFormat by lazy { DateFormat.getTimeFormat(this) }

    private val host = object : ChannelGuideHost {
        override fun back() = finish()
        override fun play(e: EpgEntry) = this@GuideActivity.play(e)
        override fun canCatchUp(e: EpgEntry) = this@GuideActivity.canCatchUp(e)
        override fun watchLive() = this@GuideActivity.watchLive()
        override fun catchUp(e: EpgEntry) = this@GuideActivity.catchUp(e)
        override fun programme(e: EpgEntry) = programmeOf(e)
        override fun channelName() = channel?.name.orEmpty()

        // The sheet's tile shows the channel's own logo, as the guide's sheet does for the same
        // channel (it fell back to initials on a coloured plate here).
        override fun channelLogo() = channel?.logo?.takeIf { it.isNotBlank() }

        override fun isReminderSet(e: EpgEntry): Boolean {
            val ch = channel ?: return false
            return Reminders.isSet(this@GuideActivity, ch, programmeOf(e))
        }

        override fun toggleReminder(e: EpgEntry, wasSet: Boolean) {
            val ch = channel ?: return
            ProgrammeDialog.toggleReminder(this@GuideActivity, ch, programmeOf(e), wasSet) { ui.reminders++ }
        }

        override fun retry() {
            ui.view = ChannelGuideView.Loading
            load()
        }

        override fun timeRange(e: EpgEntry) = "${timeFormat.format(e.startMs)} – ${timeFormat.format(e.endMs)}"
        override fun dayLabel(d: LocalDate) = this@GuideActivity.dayLabel(d)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { LumoraTheme { ChannelGuideScreen(ui, host) } }

        lifecycleScope.launch {
            val ch = repo.getChannel(intent.getLongExtra(EXTRA_CHANNEL_ID, -1))
            val p = ch?.let { repo.getPlaylist(it.playlistId) }
            if (ch == null || p == null) {
                finish()
                return@launch
            }
            channel = ch
            playlist = p
            client = repo.xtreamClient(p)
            ui.title = ch.name
            ui.playlistId = ch.playlistId
            load()
        }
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch { loadGuide() }
    }

    private suspend fun loadGuide() {
        val channel = channel ?: return
        val playlist = playlist ?: return
        val now = System.currentTimeMillis()
        // What this phone already has, at once.
        val local = channel.tvgId?.takeIf { it.isNotBlank() }?.let { key ->
            app.epg.programmesFor(playlist.id, listOf(key), now - EpgRepository.KEEP_PAST_MS, now + EpgRepository.KEEP_FUTURE_MS)
        }.orEmpty().map { EpgEntry(it.title, it.description, it.startMs, it.endMs) }
        if (local.isNotEmpty()) show(local, jumpToNow = true)
        val c = client
        val id = channel.streamId
        if (c == null || id == null) {
            if (local.isEmpty()) {
                ui.view = ChannelGuideView.Message(
                    getString(R.string.no_epg),
                    getString(if (app.epg.epgUrl(playlist) == null) R.string.no_epg_source else R.string.guide_not_loaded),
                    retry = false,
                    failed = false,
                )
            }
            return
        }
        val remote = try {
            c.fullEpg(id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        when {
            // In words, with a way to try again (it printed the raw exception).
            remote == null && local.isEmpty() -> ui.view = ChannelGuideView.Message(
                getString(R.string.guide_failed), getString(R.string.guide_failed_hint), retry = true, failed = true,
            )
            // The phone's guide stays; only the recordings are unknown.
            remote == null -> Unit
            local.isEmpty() -> show(remote, jumpToNow = true)
            else -> {
                // Same shows, by start time: the provider's list is only asked which have a recording.
                val recorded = remote.filter { it.hasArchive }.map { it.startMs }.toHashSet()
                if (recorded.isNotEmpty()) show(local.map { it.copy(hasArchive = it.startMs in recorded) }, jumpToNow = false)
            }
        }
    }

    private fun show(entries: List<EpgEntry>, jumpToNow: Boolean) {
        val byDay = entries.sortedBy { it.startMs }
            .groupBy { Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() }
        val days = byDay.keys.sorted()
        if (days.isEmpty()) {
            ui.view = ChannelGuideView.Message(getString(R.string.no_epg), getString(R.string.r3_lists_guide_channel_empty_hint), retry = false, failed = false)
            return
        }
        val version = ((ui.view as? ChannelGuideView.Days)?.version ?: 0) + 1
        ui.view = ChannelGuideView.Days(days, byDay, jumpToNow, version)
    }

    private fun canCatchUp(e: EpgEntry): Boolean {
        val ch = channel ?: return false
        // The server said so for this very programme, else what the channel says it keeps.
        return e.hasArchive && client != null && ch.streamId != null || com.fahadali.lumora.data.epg.CatchUp.possible(ch, e.startMs, System.currentTimeMillis())
    }

    private fun watchLive() {
        val ch = channel ?: return
        startActivity(PlayerActivity.intent(this, ch.playlistId, ch.id, ch.kind, null, false))
    }

    /** The entry as the programme the sheet and the reminders know (the channel's guide key). */
    private fun programmeOf(e: EpgEntry): ProgrammeEntity {
        val ch = channel
        return ProgrammeEntity(
            playlistId = playlist?.id ?: ch?.playlistId ?: 0L,
            channelKey = ch?.tvgId ?: ch?.streamId?.toString().orEmpty(),
            startMs = e.startMs, endMs = e.endMs, title = e.title, description = e.description,
        )
    }

    /**
     * A tap: on now plays live; aired with an archive, catch-up; upcoming, its sheet ("Remind me":
     * it was only "Not aired yet"); aired without one, a notice. Answered by the page: the sheet is
     * its own state ([ChannelGuideScreen]).
     */
    private fun play(e: EpgEntry): Boolean {
        val now = System.currentTimeMillis()
        when {
            now in e.startMs until e.endMs -> watchLive()
            e.endMs <= now && canCatchUp(e) -> catchUp(e)
            e.startMs > now -> return false
            else -> Hud.show(this, R.string.no_archive)
        }
        return true
    }

    private fun catchUp(e: EpgEntry) {
        val ch = channel ?: return
        val pl = playlist ?: return
        val url = ch.streamId?.let { id -> client?.timeshiftUrl(id, e.startMs, e.endMs, pl.serverTimezone) }
            ?: com.fahadali.lumora.data.epg.CatchUp.url(ch, pl, client, e.startMs, e.endMs, System.currentTimeMillis()) ?: return
        startActivity(
            PlayerActivity.queueIntent(
                this, ch.playlistId,
                listOf(
                    PlayerActivity.QueueItem(
                        e.title,
                        "${ch.name} · ${DateUtils.formatDateTime(this, e.startMs, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)}",
                        url, ch.logo, null,
                    )
                ),
                0,
            )
        )
    }

    private fun dayLabel(d: LocalDate): String {
        val today = LocalDate.now(zone)
        return when (d) {
            today -> getString(R.string.today)
            today.minusDays(1) -> getString(R.string.yesterday)
            today.plusDays(1) -> getString(R.string.tomorrow)
            else -> DateUtils.formatDateTime(
                this, d.atStartOfDay(zone).toInstant().toEpochMilli(),
                DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR,
            )
        }
    }

    companion object {
        private const val EXTRA_CHANNEL_ID = "channel_id"

        fun intent(context: Context, channelId: Long) =
            Intent(context, GuideActivity::class.java).putExtra(EXTRA_CHANNEL_ID, channelId)
    }
}
