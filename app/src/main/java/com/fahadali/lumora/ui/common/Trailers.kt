package com.fahadali.lumora.ui.common

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import com.fahadali.lumora.R

/**
 * YouTube trailers (P21): their thumbnails and opening them. A tap that nothing can open says so
 * ("No app can play this trailer") instead of doing nothing (it sat in a runCatching).
 */
object Trailers {

    /**
     * The trailer's 320 x 180 thumbnail (~10 KB). i.ytimg.com, not MetaHub: it never takes one of
     * the artwork host's connections. Load it on bind only; never prefetch it.
     */
    fun thumb(ytId: String): String = "https://i.ytimg.com/vi/${ytId.trim()}/mqdefault.jpg"

    /**
     * Opens the trailer: the YouTube app through its verified link on Samsung, else a browser.
     * False (and a notice) when nothing can. Tried, not resolved first: with targetSdk 36's package
     * visibility, resolveActivity() answers null for apps the manifest doesn't declare, everywhere.
     */
    fun open(context: Context, ytId: String): Boolean {
        val id = ytId.trim()
        if (id.isEmpty()) {
            Hud.show(context, R.string.r2k_trailer_no_app)
            return false
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + Uri.encode(id)))
        if (activityOf(context) == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            Hud.show(context, R.string.r2k_trailer_no_app)
            false
        } catch (_: SecurityException) {
            // The only handler refuses outside callers (a locked-down browser): the same for the user.
            Hud.show(context, R.string.r2k_trailer_no_app)
            false
        }
    }

    private fun activityOf(context: Context): Activity? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
}
