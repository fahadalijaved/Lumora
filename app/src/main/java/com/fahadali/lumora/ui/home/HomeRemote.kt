@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.home

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.R
import com.fahadali.lumora.data.moods.Mood
import com.fahadali.lumora.data.moods.TonightPlanner
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.components.MoodChips
import com.fahadali.lumora.ui.m3e.components.MoodChipsState
import com.fahadali.lumora.ui.m3e.components.TonightCardState
import com.fahadali.lumora.ui.m3e.components.TonightPlanCard
import com.fahadali.lumora.ui.m3e.components.TonightRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Home's remote under the hero (docs/DESIGN_IDENTITY.md "As built" F.8, W2-HOME in Compose): the
 * hero showcase above it carries the LUMORA wordmark and the Now card (HeroShowcaseHost); here the
 * mood chips (M3E toggle buttons, NO halo: it read as a dark box around the selected chip) and
 * Tonight (TonightPlanCard: its thumbs carry Lumora's glow, Play the main action's halo). Continue
 * watching follows as the first row (on the cover screen's "Remote" without the Now card's title).
 *
 * The page holds the state ([HomeUi]): the chips' selection and Tonight's rows come back after a fold
 * from the page's saved mood and a new plan. Taps go to [HomeHost].
 */
@Composable
internal fun HomeMoods(state: MoodChipsState, onPick: (Mood?) -> Unit, modifier: Modifier = Modifier, onPickForMe: () -> Unit) {
    MoodChips(
        state,
        onPick = { m ->
            state.selected = m
            onPick(m)
        },
        modifier = modifier.fillMaxWidth(),
        onPickForMe = onPickForMe,
    )
}

/** Tonight's card at the page inset: washed in the title's primary like the subscription notice, Play in the title's primary. */
@Composable
internal fun HomeTonight(state: TonightCardState, host: HomeHost, inset: Dp, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = inset)) {
        TonightPlanCard(
            state,
            onPlay = host::tonightPlay,
            onOpen = host::tonightOpen,
            onBedtime = host::tonightBedtime,
            onHide = host::tonightHide,
        )
    }
}

/** Tonight's words (G.5): durations, the clock, each pick's title and end line. */
internal object TonightCopy {
    /** Tonight shows at most this many picks. */
    const val MAX_ROWS = 2

    /** "1h 40m", "2h", "40m". */
    fun duration(ctx: Context, minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        val h = m / 60
        val r = m % 60
        return when {
            h == 0 -> ctx.getString(R.string.lumora_duration_m, r)
            r == 0 -> ctx.getString(R.string.lumora_duration_h, h)
            else -> ctx.getString(R.string.lumora_duration_hm, h, r)
        }
    }

    /** [ms] on the phone's clock, 12- or 24-hour as the user has it ("23:10" / "11:10 PM"). */
    fun clock(ctx: Context, ms: Long): String {
        val locale = Locale.getDefault()
        val pattern = DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(ctx)) "Hm" else "hm")
        return SimpleDateFormat(pattern, locale).format(Date(ms))
    }

    /** A row's title: "3 episodes of Severance" (one: "1 episode of …"), or the film's title. */
    fun rowTitle(ctx: Context, p: TonightPlanner.Pick): String = when (p) {
        is TonightPlanner.ShowPick ->
            ctx.resources.getQuantityString(R.plurals.lumora_tonight_episodes, p.episodes.size, p.episodes.size, p.show.title)
        is TonightPlanner.FilmPick -> p.film.title
    }

    /** A row's end line: "S2 E4–E6 · ends 23:10" or "1h 56m · ends 23:40". */
    fun rowLine(ctx: Context, p: TonightPlanner.Pick, now: Long): String {
        val ends = ctx.getString(R.string.lumora_tonight_ends, clock(ctx, TonightPlanner.endsAt(now, p.minutes)))
        val what = when (p) {
            is TonightPlanner.ShowPick -> episodes(ctx, p.episodes)
            is TonightPlanner.FilmPick -> duration(ctx, p.film.minutes)
        }
        return if (what.isNullOrEmpty()) ends else ctx.getString(R.string.lumora_dot_join, what, ends)
    }

    /** "S2 E4–E6" (one season, in order), "S2 E4", else the labels joined ("S2 E10, S3 E1"). */
    fun episodes(ctx: Context, eps: List<TonightPlanner.Episode>): String? {
        if (eps.isEmpty()) return null
        val first = eps.first()
        val last = eps.last()
        val s = first.season
        val e1 = first.episode
        val e2 = last.episode
        if (s != null && e1 != null && e2 != null && eps.all { it.season == s && it.episode != null }) {
            return if (eps.size == 1 || e1 == e2) ctx.getString(R.string.lumora_tonight_episode_one, s, e1)
            else ctx.getString(R.string.lumora_tonight_episode_range, s, e1, e2)
        }
        return eps.joinToString(", ") { it.label }
    }

    /** "You have 1h 40m", or "Time for something short". */
    fun title(ctx: Context, plan: TonightPlanner.Plan): String =
        if (plan.short) ctx.getString(R.string.lumora_tonight_short)
        else ctx.getString(R.string.lumora_tonight_you_have, duration(ctx, plan.minutes))

    /**
     * Fills [state] with [plan] at [now] (the minute tick moves the end times; pictures only reload
     * when their url changes). [playLabel]: the Play button's ("Play"; "Resume" for a started pick).
     */
    fun bind(ctx: Context, state: TonightCardState, plan: TonightPlanner.Plan, now: Long, playLabel: String? = null) {
        state.title = title(ctx, plan)
        state.rows = plan.picks.take(MAX_ROWS).map { p ->
            val (key, backdrop, poster) = artOf(p)
            TonightRow(rowTitle(ctx, p), rowLine(ctx, p, now), backdrop ?: poster, tiny = backdrop == null && poster != null, key = key)
        }
        state.playLabel = playLabel ?: ctx.getString(R.string.lumora_tonight_play)
    }

    private fun artOf(p: TonightPlanner.Pick): Triple<String?, String?, String?> = when (p) {
        is TonightPlanner.ShowPick -> Triple(p.show.paletteKey ?: PaletteStore.keyFor(p.show.url), p.show.backdrop, p.show.poster)
        is TonightPlanner.FilmPick -> Triple(p.film.paletteKey ?: PaletteStore.keyFor(p.film.url), p.film.backdrop, p.film.poster)
    }
}

/** The gaps around the remote's parts (the old strip's): the chips under the hero's dashes, Tonight under them. */
internal object RemoteGaps {
    val Chips: Dp = 8.dp
    val Tonight: Dp = 24.dp
}
