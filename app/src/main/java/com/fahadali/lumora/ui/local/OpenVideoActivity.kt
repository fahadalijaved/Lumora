package com.fahadali.lumora.ui.local

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import com.fahadali.lumora.R
import com.fahadali.lumora.player.PlayerActivity

/** "Open with Lumora" on a video in another app (a file manager, a chat, a browser): straight to the player. */
class OpenVideoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        if (uri == null || uri.scheme !in SCHEMES) {
            Toast.makeText(this, R.string.local_open_failed, Toast.LENGTH_LONG).show()
        } else {
            val item = PlayerActivity.QueueItem(LocalVideos.title(nameOf(uri)), "", uri.toString(), null, null)
            val play = PlayerActivity.queueIntent(this, -1, listOf(item), 0)
            if (uri.scheme == "content") {
                // The other app's permission goes along with the file.
                play.clipData = ClipData.newRawUri(null, uri)
                play.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(play)
        }
        finish()
    }

    private fun nameOf(uri: Uri): String {
        val said = if (uri.scheme != "content") null else runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return said?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()
    }

    private companion object {
        val SCHEMES = setOf("content", "file", "http", "https")
    }
}
