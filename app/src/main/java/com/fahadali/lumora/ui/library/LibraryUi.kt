package com.fahadali.lumora.ui.library

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fahadali.lumora.data.db.ChannelEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What the Library tab shows (docs/M3E_MIGRATION.md 5), as Compose reads it. The fragment keeps the
 * page's rules (which sections, when the feed is asked, the profile switch, the Lumora palette) and
 * writes here; [LibraryScreen] only draws it and calls back through [LibraryHost].
 */
@Stable
internal class LibraryUi {
    var view by mutableStateOf<LibraryView>(LibraryView.Nothing)

    /** The title's line: whose library this is (the profile's / playlist's name). */
    var subtitle by mutableStateOf<String?>(null)

    /** How many titles are watched, saved, finished and dropped: the chips under the title. Empty: none yet (no chips). */
    var hub by mutableStateOf<Map<HubTab, Int>>(emptyMap())


    /**
     * The Downloads section's rows (W6-DLVISIBLE): written at most ~2 a second while the tab is
     * shown (a hidden tab collects nothing), read only by that section. Null: not read yet.
     */
    var downloads by mutableStateOf<LibraryDownloads?>(null)

    /** Moves with every watched tick anywhere (the posters' ticks follow). */
    var ticks by mutableIntStateOf(0)

    /** Living art: the still field is behind the page (the page draws no background of its own). */
    var livingArt by mutableStateOf(false)

    /** Room under the list for the floating tab bar and the gesture bar (px). */
    var bottomPadPx by mutableIntStateOf(0)

    /** The status bar's height (px): the title sits under it (the page runs edge to edge). */
    var topInsetPx by mutableIntStateOf(0)

    /** The long-press menu open now, at the tile whose anchor it names. */
    var menu by mutableStateOf<LibraryMenu?>(null)

    /** Asks: a smooth scroll to the top (the tab tapped again) / a jump there (another profile). */
    var scrollTop by mutableIntStateOf(0)
    var jumpTop by mutableIntStateOf(0)

    /** When the first fill's entrance began (uptime ms); 0: none (sections land in place). */
    var entrance by mutableLongStateOf(0L)

    val snackbar = SnackbarHostState()

    /** A notice at the foot of the page (an M3 snackbar); [action] runs [onAction]. */
    fun snack(scope: CoroutineScope, text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(
                message = text,
                actionLabel = action,
                duration = if (action != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (r == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }
}

/** The page: nothing yet, its sections (or their loading shapes), or one message with one action. */
internal sealed interface LibraryView {
    data object Nothing : LibraryView

    /** [profileId] null: nothing chosen yet (the loading shapes of a Stremio page). */
    data class Sections(val profileId: Long?, val stremio: Boolean, val sections: List<LibrarySection>) : LibraryView

    /** [key]: what the action does (LibraryHost.messageAction). */
    data class Message(val key: String, val title: String, val hint: String, val action: String?, val playlist: Boolean) : LibraryView
}

@Immutable
internal data class LibraryMenu(val anchor: String, val items: List<Pair<String, () -> Unit>>)

/** What the page's composables call: the fragment. */
internal interface LibraryHost {
    fun openTile(tile: LibraryTile)
    fun longPressTile(tile: LibraryTile, anchor: String)
    fun seeAll(key: String)
    fun pickMyList(kind: String)
    fun sortMyList(sort: MyListSort)
    /** One state of My List only; null: all of it. */
    fun pickListState(state: com.fahadali.lumora.data.ListState?) {}
    fun openDownloads()
    /** A chip under the title: the page with that list open. */
    fun openHub(tab: HubTab) {}
    /** The videos on the phone itself. */
    fun openLocal() {}
    /** A Downloads row tapped (W6-DLVISIBLE): a finished one plays, any other opens Downloads at it. */
    fun downloadTap(id: String)
    /** A Downloads row's button: pause / resume / Download now / Retry / Choose another source / Play. */
    fun downloadAction(id: String)
    fun openTool(tool: Int)
    fun isTicked(ch: ChannelEntity): Boolean
    /** A message's (or the empty section's) one action. */
    fun messageAction(key: String)
    /** A tile came on screen: its warm-ups (the logo, the player's backdrop for what plays next). */
    fun warm(tile: LibraryTile)
    /**
     * The Downloads section came on screen or left it (W6-DLVISIBLE): the shell's download pill
     * steps aside while it is there (it says the same, live), and comes back once it scrolls away.
     */
    fun downloadsOnScreen(onScreen: Boolean)

    companion object {
        const val TOOL_GUIDE = 1
        const val TOOL_MULTIVIEW = 2
    }
}

/**
 * A channel's short name for its plate while (or instead of) its logo (W3-POLISH-A): the first word
 * up to [MAX] characters, with the channel's number when its second word is one ("BBC One HD" ->
 * "BBC 1", "BBC Two" -> "BBC 2", "Sky Sports Main Event" -> "Sky", "NBC" -> "NBC"). Quality tags
 * (HD, FHD, 4K...) never count. Readable at a glance, unlike two first letters ("BO", "SS"). Pure.
 */
internal object ChannelShortName {
    private const val MAX = 4
    private val WORD = Regex("""[\p{L}\p{N}+&!']+""")
    private val NOISE = setOf("HD", "FHD", "UHD", "SD", "4K", "8K", "HEVC", "H264", "H265", "HDR", "RAW", "VIP", "LIVE", "TV")
    private val NUMBERS = mapOf(
        "one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5",
        "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9", "ten" to "10",
    )

    fun of(name: String): String {
        val raw = name.substringAfterLast('|').substringAfter(": ").trim().ifEmpty { name }
        val words = WORD.findAll(raw).map { it.value }.toList()
        val kept = words.filterIndexed { i, w -> i == 0 || w.uppercase() !in NOISE }
            .let { k -> if (k.size > 1 && k[0].uppercase() in NOISE) k.drop(1) else k }
        val first = kept.firstOrNull() ?: return ""
        val head = if (first.length <= MAX) first else first.take(MAX)
        val second = kept.getOrNull(1)
        val number = second?.let { s -> s.takeIf { it.all(Char::isDigit) && it.length <= 3 } ?: NUMBERS[s.lowercase()] }
        return if (number != null && !head.all(Char::isDigit)) "$head $number" else head
    }
}
