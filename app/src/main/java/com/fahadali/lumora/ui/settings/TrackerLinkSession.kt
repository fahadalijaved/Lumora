package com.fahadali.lumora.ui.settings

import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import com.fahadali.lumora.data.trakt.LinkCode
import com.fahadali.lumora.data.trakt.Tracker
import com.fahadali.lumora.data.trakt.TrackerException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** The service's name as it is written (Trakt / Simkl). */
internal fun Tracker.name() = if (id == "trakt") "Trakt" else "Simkl"

/**
 * Linking Trakt / Simkl: the code to enter on the service's site, waited for on the app's scope, one
 * link per service and profile, so folding the phone mid-wait loses nothing (the Settings dialog,
 * [TrackerLinkPrompt], attaches again and shows where it is).
 */
object TrackerLinkSession {

    data class State(
        val code: LinkCode? = null,
        val status: String? = null,
        val error: String? = null,
        val done: Boolean = false,
        val user: String? = null,
        val imported: Int = 0,
    )

    private class Session(val state: MutableStateFlow<State>, var job: Job? = null)

    private val sessions = ConcurrentHashMap<String, Session>()

    fun attach(app: LumoraApp, tracker: Tracker, profile: Long): StateFlow<State> {
        val key = "${tracker.id}:$profile"
        var s = sessions.getOrPut(key) { Session(MutableStateFlow(State())) }
        // Done or failed before: a new try.
        if (s.state.value.done || s.state.value.error != null) s = Session(MutableStateFlow(State())).also { sessions[key] = it }
        val session = s
        if (session.job?.isActive != true) session.job = app.appScope.launch { run(app, tracker, profile, session) }
        return session.state.asStateFlow()
    }

    fun cancel(tracker: Tracker, profile: Long) {
        sessions.remove("${tracker.id}:$profile")?.job?.cancel()
    }

    private suspend fun run(app: LumoraApp, tracker: Tracker, profile: Long, s: Session) {
        val code = try {
            tracker.startLink()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            s.state.value = State(error = app.getString(R.string.tracker_unreachable))
            return
        }
        s.state.value = State(code = code, status = app.getString(R.string.tracker_waiting))
        var interval = code.intervalS.coerceAtLeast(2) * 1000L
        while (System.currentTimeMillis() < code.expiresAtMs) {
            delay(interval)
            val tokens = try {
                tracker.pollLink(code)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: TrackerException) {
                s.state.value = s.state.value.copy(error = e.message)
                return
            } catch (e: Exception) {
                // A blip: keep waiting, a little slower.
                interval = (interval * 3 / 2).coerceAtMost(15_000L)
                null
            } ?: continue
            val user = runCatching { tracker.userName(tokens) }.getOrNull()
            app.trackers.save(tracker, profile, tokens, user)
            s.state.value = s.state.value.copy(status = app.getString(R.string.tracker_importing))
            val n = runCatching { app.trackers.importHistory(tracker, profile) }.getOrDefault(0)
            s.state.value = s.state.value.copy(done = true, user = user, imported = n)
            return
        }
        s.state.value = s.state.value.copy(error = app.getString(R.string.tracker_expired))
    }
}
