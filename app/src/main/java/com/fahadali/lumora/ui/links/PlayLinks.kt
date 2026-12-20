package com.fahadali.lumora.ui.links

import android.content.Context
import android.content.ContextWrapper
import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import androidx.preference.PreferenceManager
import com.fahadali.lumora.data.m3u.M3uEntry
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * "Play a link": paste one or more stream links (HLS / DASH / TS, with optional
 * `|User-Agent=..&drmScheme=clearkey&drmLicense=kid:key` suffixes, names on the line above)
 * and play them straight away as a zappable list. Recent links are kept for one-tap replay.
 *
 * The dialog is [PlayLinksDialog] (M3E, survives a fold); this object opens it and keeps the
 * Recent links (Gson, under [KEY] in the default preferences).
 */
object PlayLinks {
    private const val KEY = "recent_links"
    private const val MAX = 40

    /**
     * One Recent link, as Gson stores it. Its name and fields are the stored JSON's keys:
     * proguard-rules.pro keeps them (`PlayLinks$Saved`); never rename them.
     */
    internal data class Saved(
        val name: String, val url: String, val ua: String?, val ref: String?,
        val headers: Map<String, String>?, val drmType: String?, val drmKey: String?, val manifest: String?,
    ) {
        fun toEntry() = M3uEntry(
            name = name, url = url, duration = -1, userAgent = ua, referrer = ref,
            headers = headers.orEmpty(), drmType = drmType, drmKey = drmKey, manifestType = manifest,
        )
    }

    /** Opens "Play a link" on [context]'s activity (MainActivity's menu). */
    fun show(context: Context) {
        var c: Context? = context
        while (c is ContextWrapper && c !is FragmentActivity) c = c.baseContext
        val fm = M3eDialogFragment.managerOf(c as? FragmentActivity ?: return) ?: return
        M3eDialogFragment.show(fm, PlayLinksDialog(), PlayLinksDialog.TAG)
    }

    /** The Recent links, newest first. */
    internal fun load(context: Context): List<Saved> = runCatching {
        val json = PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, null) ?: return emptyList()
        Gson().fromJson<List<Saved>>(json, object : TypeToken<List<Saved>>() {}.type).orEmpty()
    }.getOrDefault(emptyList())

    /** [entries] at the top of the Recent links (a link played again moves up), [MAX] kept. */
    internal fun remember(context: Context, entries: List<M3uEntry>) {
        val new = entries.map {
            Saved(it.name, it.url, it.userAgent, it.referrer, it.headers.takeIf { h -> h.isNotEmpty() }, it.drmType, it.drmKey, it.manifestType)
        }
        val merged = (new + load(context).filter { old -> new.none { it.url == old.url } }).take(MAX)
        PreferenceManager.getDefaultSharedPreferences(context).edit { putString(KEY, Gson().toJson(merged)) }
    }

    /** Forgets every Recent link. */
    internal fun clear(context: Context) {
        PreferenceManager.getDefaultSharedPreferences(context).edit { remove(KEY) }
    }
}
