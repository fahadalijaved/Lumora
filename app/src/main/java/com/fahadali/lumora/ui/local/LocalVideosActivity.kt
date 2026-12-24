@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.local

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.library.EpisodePageRoot
import com.fahadali.lumora.ui.library.HistoryRules
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.components.LumoraTileDefaults
import com.fahadali.lumora.ui.m3e.settings.EmptyState
import com.fahadali.lumora.ui.m3e.settings.M3eNoticeHost
import com.fahadali.lumora.ui.m3e.settings.PageBlock
import com.fahadali.lumora.ui.m3e.settings.SearchAction
import com.fahadali.lumora.ui.m3e.settings.SettingsPage
import com.fahadali.lumora.ui.m3e.settings.rememberPageSearch
import com.fahadali.lumora.ui.m3e.settings.settingsRowColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The videos on this phone, by folder; the permission is asked here, with its reason, never at the app's start. */
class LocalVideosActivity : AppCompatActivity(), M3eNoticeHost {
    private var access by mutableStateOf(LocalVideos.Access.NONE)
    private var videos by mutableStateOf<List<LocalVideo>?>(null)
    private var asked = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // "Don't ask again": Android shows no dialog any more, its settings page is the only way.
        if (LocalVideos.access(this) == LocalVideos.Access.NONE && asked && LocalVideos.permissions().none(::shouldShowRequestPermissionRationale)) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        asked = true
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        asked = savedInstanceState?.getBoolean(ASKED) == true
        setContent { LumoraTheme { EpisodePageRoot({ finish() }) { Page() } } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(ASKED, asked)
    }

    override fun onStart() {
        super.onStart()
        refresh()
    }

    private fun refresh() {
        access = LocalVideos.access(this)
        if (access == LocalVideos.Access.NONE) return
        lifecycleScope.launch {
            videos = withContext(Dispatchers.IO) { runCatching { LocalVideos.read(this@LocalVideosActivity) }.getOrDefault(emptyList()) }
        }
    }

    @Composable
    private fun Page() {
        val search = rememberPageSearch()
        val all = videos
        val query = search.query.trim()
        val folders = LocalVideos.folders(all.orEmpty().filter { HistoryRules.matches(it.name, query) })
        val none = access == LocalVideos.Access.NONE
        SettingsPage(
            title = stringResource(R.string.local_title),
            actions = {
                if (access == LocalVideos.Access.SOME) TextButton(onClick = { ask.launch(LocalVideos.permissions()) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.local_choose_more)) }
                if (!none && !all.isNullOrEmpty()) SearchAction(search)
            },
            search = search,
            empty = when {
                none -> {
                    { EmptyState(Icons.Rounded.VideoLibrary, stringResource(R.string.local_allow_title), stringResource(R.string.local_allow_hint), stringResource(R.string.local_allow) to { ask.launch(LocalVideos.permissions()) }) }
                }
                all == null -> null
                all.isEmpty() -> {
                    { EmptyState(Icons.Rounded.VideoLibrary, stringResource(R.string.local_none), stringResource(R.string.local_none_hint)) }
                }
                folders.isEmpty() -> {
                    { EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.r2l_history_no_match, query), stringResource(R.string.r3_lists_no_match_hint)) }
                }
                else -> null
            },
        ) {
            if (none) return@SettingsPage
            if (all == null) return@SettingsPage loading()
            for ((folder, list) in folders) {
                header(folder.ifEmpty { "/" }, key = "h:$folder")
                group(key = folder) {
                    list.forEachIndexed { i, v ->
                        custom(v.uri, PageBlock.TYPE_LINK) { shapes ->
                            SegmentedListItem(
                                onClick = { startActivity(LocalVideos.play(this@LocalVideosActivity, list, i)) },
                                shapes = shapes,
                                verticalAlignment = Alignment.CenterVertically,
                                leadingContent = { Still(v) },
                                supportingContent = {
                                    Text(line(LocalContext.current, v), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                colors = settingsRowColors(),
                                content = { Text(v.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val ASKED = "asked"

        fun intent(context: Context): Intent = Intent(context, LocalVideosActivity::class.java)
    }
}

/** "1:42:10 · 2.1 GB". */
private fun line(context: Context, v: LocalVideo): String = listOfNotNull(
    v.durationMs.takeIf { it > 0 }?.let { android.text.format.DateUtils.formatElapsedTime(it / 1000) },
    android.text.format.Formatter.formatShortFileSize(context, v.sizeBytes),
).joinToString(" \u00B7 ")

/** A frame of the video, as Android keeps it. */
@Composable
private fun Still(v: LocalVideo) {
    val context = LocalContext.current.applicationContext
    val art by produceState<Bitmap?>(null, v.uri) { value = withContext(Dispatchers.IO) { runCatching { still(context, v.uri) }.getOrNull() } }
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(96.dp, 54.dp).clip(LumoraTileDefaults.WideShape).background(cs.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        val b = art
        if (b != null) Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Rounded.Movie, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(24.dp))
    }
}

@Suppress("DEPRECATION")
private fun still(context: Context, uri: String): Bitmap? {
    val u = Uri.parse(uri)
    if (Build.VERSION.SDK_INT >= 29) return context.contentResolver.loadThumbnail(u, Size(384, 216), null)
    return MediaStore.Video.Thumbnails.getThumbnail(context.contentResolver, android.content.ContentUris.parseId(u), MediaStore.Video.Thumbnails.MINI_KIND, null)
}
