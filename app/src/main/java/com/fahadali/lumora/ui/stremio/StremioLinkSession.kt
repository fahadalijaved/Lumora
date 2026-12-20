package com.fahadali.lumora.ui.stremio

import com.fahadali.lumora.R
import com.fahadali.lumora.LumoraApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * One profile's Stremio link sign-in, running on the app's scope: the code, its link and QR, the
 * waiting for approval, the sign-in. The dialog only shows it ([StremioLinkDialog]), so a fold (the
 * dialog is rebuilt) picks the same code up again instead of losing the sign-in half way.
 */
object StremioLinkSession {

    data class State(
        val code: String? = null,
        val link: String? = null,
        val qr: String? = null,
        /** What is happening, in words (null while the first code is being made). */
        val status: String? = null,
        /** Signed in: the account's addons are here (how many came over). */
        val done: Boolean = false,
        val imported: Int = 0,
        val email: String? = null,
    )

    private class Session(val state: MutableStateFlow<State>, var job: Job? = null, var doneAt: Long = 0L)

    private val sessions = ConcurrentHashMap<Long, Session>()

    /** [profileId]'s sign-in (−1: the profile in use), started if it isn't running. */
    fun attach(app: LumoraApp, profileId: Long): StateFlow<State> {
        var s = sessions.getOrPut(profileId) { Session(MutableStateFlow(State())) }
        // A finished one is only for the dialog rebuilt right after it (a fold): a sign-in started
        // later (after signing out) must not open on an old "done".
        if (s.state.value.done && System.currentTimeMillis() - s.doneAt > DONE_KEPT_MS) {
            s = Session(MutableStateFlow(State())).also { sessions[profileId] = it }
        }
        val session = s
        if (session.job?.isActive != true && !session.state.value.done) {
            session.job = app.appScope.launch { run(app, profileId, session) }
        }
        return session.state.asStateFlow()
    }

    /** The user closed it (not a fold): stop asking Stremio. */
    fun stop(profileId: Long) {
        sessions.remove(profileId)?.job?.cancel()
    }

    private suspend fun run(app: LumoraApp, profileId: Long, session: Session) {
        val state = session.state
        val repo = profileId.takeIf { it >= 0 }?.let { app.stremioFor(it) } ?: app.stremio
        while (true) {
            // A code lasts a few minutes: make a fresh one when it runs out.
            val code = try {
                repo.linkCode()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.value = state.value.copy(status = app.getString(R.string.stremio_link_failed, e.message ?: ""))
                delay(RETRY_MS)
                continue
            }
            state.value = State(code = code.code, link = code.link, qr = code.qrImage, status = app.getString(R.string.stremio_link_waiting))
            val until = System.currentTimeMillis() + CODE_LIFETIME_MS
            var key: String? = null
            while (key == null && System.currentTimeMillis() < until) {
                delay(POLL_MS)
                key = try {
                    repo.linkRead(code.code)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            if (key == null) continue
            state.value = state.value.copy(status = app.getString(R.string.stremio_link_signing_in))
            try {
                repo.signInWithKey(key)
                val n = try {
                    repo.importFromAccount()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    0
                }
                AddonsFragment.reload(app, profileId.takeIf { it >= 0 })
                session.doneAt = System.currentTimeMillis()
                state.value = state.value.copy(done = true, imported = n, email = repo.accountEmail)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.value = state.value.copy(status = app.getString(R.string.stremio_link_failed, e.message ?: ""))
                delay(RETRY_MS)
            }
        }
    }

    /** A finished sign-in has been shown: the next sign-in for that profile starts afresh. */
    fun forget(profileId: Long) {
        sessions.remove(profileId)
    }

    private const val DONE_KEPT_MS = 60_000L
    private const val POLL_MS = 2500L
    private const val RETRY_MS = 4000L
    private const val CODE_LIFETIME_MS = 4 * 60 * 1000L
}
