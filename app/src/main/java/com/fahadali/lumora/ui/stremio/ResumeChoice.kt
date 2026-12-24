package com.fahadali.lumora.ui.stremio

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentActivity
import androidx.preference.PreferenceManager
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.player.PlayerActivity
import com.fahadali.lumora.ui.common.ensureNotificationPermission
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment

/**
 * Continuing a Stremio title: links (debrid especially) die after a few days, so ask whether to use
 * the source from last time or pick again. "Don't ask again" stores the answer; Settings › Stremio
 * changes it back. Last time's source starts at once (it re-asked every addon first), and if it
 * has died the player moves on to the next best by itself.
 */
object ResumeChoice {
    const val KEY = "stremio_resume_mode"
    const val ASK = "ask"
    const val LAST = "last"
    const val PICK = "pick"

    /**
     * What to play, complete enough for the question to act by itself: it is a dialog fragment, and
     * after a fold the screen that asked (and any callback it passed) is gone.
     */
    data class Play(
        val playlistId: Long,
        val queue: List<PlayerActivity.QueueItem>,
        val at: Int,
        /** The Stremio type / id of queue[at] (picking again lists its sources). */
        val type: String,
        val id: String,
        val sheetTitle: String,
        /** A download from the sources list: its title (null: no download button there). */
        val downloadTitle: String? = null,
        val downloadSubtitle: String? = null,
        val resume: Boolean = false,
        /** The queue is in a random order ("Any episode"). */
        val shuffled: Boolean = false,
    ) {
        val item get() = queue[at]
    }

    /** Resuming [play]: last time's source, or pick again (asked, unless the answer is saved). */
    fun ask(activity: FragmentActivity, request: Play, resume: Boolean = true) {
        val play = request.copy(resume = resume)
        val repo = activity.app.stremioFor(play.playlistId)
        val mode = PreferenceManager.getDefaultSharedPreferences(activity).getString(KEY, LAST)
        if (mode == PICK) return chooseFromList(activity, play)
        if (repo.recallAllowed(play.item.url) == null) return pick(activity, play)
        if (mode == LAST) return useLast(activity, play)
        val fm = M3eDialogFragment.managerOf(activity) ?: return useLast(activity, play)
        M3eDialogFragment.show(fm, Question().apply { arguments = toBundle(play) }, Question.TAG)
    }

    /** Last time's source, handed to the player: it starts at once. */
    fun useLast(activity: FragmentActivity, play: Play) {
        val last = activity.app.stremioFor(play.playlistId).recallAllowed(play.item.url)
        activity.startActivity(
            PlayerActivity.queueIntent(activity, play.playlistId, play.queue, play.at, last?.let { mapOf(play.item.url to it) } ?: emptyMap(), resume = play.resume, shuffled = play.shuffled),
        )
    }

    /** "Play best" on: the best source at once; otherwise the sources list. */
    fun pick(activity: FragmentActivity, play: Play) {
        if (com.fahadali.lumora.data.stremio.SourcePrefs.playBest(activity)) {
            activity.startActivity(PlayerActivity.queueIntent(activity, play.playlistId, play.queue, play.at, fresh = true, resume = play.resume, shuffled = play.shuffled))
            return
        }
        chooseFromList(activity, play)
    }

    /** The sources list, whatever the "Play best" setting (Play's long-press: "Choose source…"). */
    fun chooseFromList(activity: FragmentActivity, play: Play) {
        val act = activity as? AppCompatActivity ?: return
        val app = activity.app
        SourcesSheet.show(
            act, play.sheetTitle, play.type, play.id,
            onDownload = play.downloadTitle?.let { title ->
                { s ->
                    act.ensureNotificationPermission()
                    // What the store did (added, started again, already on its way / here): the sheet says so.
                    app.downloads.enqueueResult(
                        com.fahadali.lumora.data.download.DownloadItem.of(
                            s, title, play.downloadSubtitle, play.item.poster, play.item.url,
                            play.playlistId, play.item.detailsChannelId,
                        ),
                    )
                }
            },
            repo = app.stremioFor(play.playlistId),
        ) { s ->
            val label = com.fahadali.lumora.data.stremio.SourcePrefs.label(s)
            val queue = play.queue.toMutableList().also { q -> if (play.queue.size == 1) q[play.at] = q[play.at].copy(subtitle = label) }
            act.startActivity(PlayerActivity.queueIntent(act, play.playlistId, queue, play.at, mapOf(play.item.url to s), resume = play.resume, shuffled = play.shuffled))
        }
    }

    private fun toBundle(p: Play) = bundleOf(
        "playlist" to p.playlistId, "at" to p.at, "type" to p.type, "id" to p.id, "sheet" to p.sheetTitle,
        "resume" to p.resume, "shuffled" to p.shuffled, "dl_title" to p.downloadTitle, "dl_sub" to p.downloadSubtitle,
        "titles" to p.queue.map { it.title }.toTypedArray(),
        "subs" to p.queue.map { it.subtitle }.toTypedArray(),
        "urls" to p.queue.map { it.url }.toTypedArray(),
        "posters" to p.queue.map { it.poster.orEmpty() }.toTypedArray(),
        "details" to p.queue.map { it.detailsChannelId ?: -1L }.toLongArray(),
    )

    private fun fromBundle(b: Bundle): Play {
        val titles = b.getStringArray("titles").orEmpty()
        val subs = b.getStringArray("subs").orEmpty()
        val urls = b.getStringArray("urls").orEmpty()
        val posters = b.getStringArray("posters").orEmpty()
        val details = b.getLongArray("details") ?: LongArray(0)
        val queue = urls.indices.map { i ->
            PlayerActivity.QueueItem(
                titles.getOrElse(i) { "" }, subs.getOrElse(i) { "" }, urls[i],
                posters.getOrNull(i)?.ifEmpty { null }, details.getOrNull(i)?.takeIf { it >= 0 },
            )
        }
        return Play(
            b.getLong("playlist"), queue, b.getInt("at").coerceIn(0, (queue.size - 1).coerceAtLeast(0)),
            b.getString("type").orEmpty(), b.getString("id").orEmpty(), b.getString("sheet").orEmpty(),
            b.getString("dl_title"), b.getString("dl_sub"), b.getBoolean("resume"), b.getBoolean("shuffled"),
        )
    }

    /**
     * The question itself, a Material 3 dialog that survives a fold ([M3eDialogFragment]: the tick
     * comes back), acting from what it was given (see [Play]). Tapping outside closes it, choosing nothing.
     */
    class Question : M3eDialogFragment() {
        @Composable
        override fun Content() {
            var keep by rememberSaveable { mutableStateOf(false) }
            fun answer(mode: String, then: (FragmentActivity, Play) -> Unit) {
                val act = activity ?: return
                val play = fromBundle(requireArguments())
                if (keep) PreferenceManager.getDefaultSharedPreferences(act).edit { putString(KEY, mode) }
                dismiss()
                then(act, play)
            }
            AlertDialog(
                onDismissRequest = { dismiss() },
                confirmButton = { TextButton(onClick = { answer(LAST) { a, p -> useLast(a, p) } }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.resume_choice_last)) } },
                dismissButton = { TextButton(onClick = { answer(PICK) { a, p -> chooseFromList(a, p) } }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.resume_choice_pick)) } },
                title = { Text(stringResource(R.string.resume_choice_title)) },
                text = {
                    Column {
                        Text(stringResource(R.string.resume_choice_msg))
                        // The whole row ticks it (not only the box).
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .toggleable(value = keep, role = Role.Checkbox, onValueChange = { keep = it }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = keep, onCheckedChange = null)
                            Text(
                                stringResource(R.string.chooser_remember),
                                modifier = Modifier.padding(start = 12.dp),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                },
            )
        }

        companion object {
            const val TAG = "resume_choice"
        }
    }
}
