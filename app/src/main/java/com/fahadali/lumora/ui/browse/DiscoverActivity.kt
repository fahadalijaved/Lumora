package com.fahadali.lumora.ui.browse

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.data.db.ChannelEntity
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.details.FieldHost
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.BreathingField
import com.fahadali.lumora.ui.lumen.LumenHost
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.lumen.PaletteStore
import com.fahadali.lumora.ui.m3e.LumoraTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Discover (phone, Stremio profiles): one catalog of the profile's addons as an endless poster
 * grid, by type, catalog and genre or year: [Movies ▾] [Popular · Cinemeta ▾] [Genre ▾]. Stremio's
 * Discover and Netflix's categories, in Material 3 Expressive (W1-DISCOVER, [DiscoverScreen]): the
 * kit's collapsing bar, filter chips, poster tiles, still long-press menu and empty states.
 *
 * The grid loads a page at a time as it scrolls (no end at 100 titles), with a footer that says
 * when it is loading, when a page failed (Try again), and when it really is the end. While the
 * first page of a new choice loads, still poster-shaped tiles stand where the posters will be.
 * The choices and the pages live in [DiscoverViewModel] (a fold or a trip out comes back to the
 * same page); which menu or sheet is open is the page's saved state.
 *
 * Lumora light (round 2 critics: from a palette-coloured Movies / Series tab into a flat neutral
 * page read as another app): the grid's lead title (its first tile, per answer on screen) gives
 * the page its palette, from Coil's cache only (PaletteStore: network disabled, once per title,
 * asked a moment after the tile is up, never on bind), shown on the activity's LumenHost (the
 * scheme follows: LumoraTheme) and, with Living art on, as the breathing field behind the page
 * (the window's background null, the field's drift woken by touches). No backdrop is fetched: the
 * field takes the backdrop only if it is already cached, else the poster on screen.
 */
class DiscoverActivity : AppCompatActivity() {

    private val vm: DiscoverViewModel by viewModels()

    private lateinit var lumen: LumenHost
    private lateinit var field: BreathingField
    private lateinit var fieldHost: FieldHost
    private var livingArt by mutableStateOf(true)
    private var savedWindowBackground: android.graphics.drawable.Drawable? = null

    /** The lead title the page's colours came from (or are being asked for), its palette and art. */
    private var leadKey: String? = null
    private var leadPalette: ArtPalette? = null
    private var leadBackdrop: String? = null
    private var leadPoster: String? = null
    private var leadJob: Job? = null
    private var firstFrameDrawn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lumen = LumenHost.of(this)
        lumen.restore(savedInstanceState)
        PaletteStore.preload(this)

        // The breathing field behind, the page over it (as the title page).
        field = BreathingField(this)
        fieldHost = FieldHost(this).apply { addView(field) }
        val compose = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                // Living art turned over in Settings: the theme reads it again.
                key(livingArt) {
                    LumoraTheme { DiscoverRoute(this@DiscoverActivity, vm, livingArt, ::lead) { finish() } }
                }
            }
        }
        val root = FrameLayout(this)
        root.addView(fieldHost, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(compose, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        root.post { firstFrameDrawn = true }
        applyLivingArt()
    }

    override fun onStart() {
        super.onStart()
        if (::lumen.isInitialized && LumoraPrefs.livingArt(this) != livingArt) applyLivingArt()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::lumen.isInitialized) lumen.save(outState)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (livingArt && ev.actionMasked == MotionEvent.ACTION_DOWN && ::field.isInitialized) field.touched()
        return super.dispatchTouchEvent(ev)
    }

    /** Living art on: the field behind the page, the window's background null. Off: the theme's surface. */
    private fun applyLivingArt() {
        val on = LumoraPrefs.livingArt(this)
        livingArt = on
        fieldHost.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            if (savedWindowBackground == null) savedWindowBackground = window.decorView.background
            window.setBackgroundDrawable(null)
            showField(animate = false)
        } else {
            savedWindowBackground?.let { window.setBackgroundDrawable(it) }
            savedWindowBackground = null
        }
    }

    /**
     * The grid's lead title is [ch]: its palette (memory at once, else asked once from Coil's cache
     * a moment later, and once more if its poster wasn't in yet) becomes the page's.
     */
    private fun lead(ch: ChannelEntity) {
        val key = PaletteStore.keyFor(ch.url)
        if (key == leadKey) return
        leadKey = key
        leadJob?.cancel()
        val backdrop = TitleArt.backdrop(ch.url)
        val poster = ch.logo
        PaletteStore.cached(key)?.let {
            take(it, backdrop, poster, animate = firstFrameDrawn)
            return
        }
        leadJob = lifecycleScope.launch {
            for (wait in LEAD_ASKS_MS) {
                delay(wait)
                val p = try {
                    PaletteStore.of(this@DiscoverActivity, key, backdrop = backdrop, poster = poster)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (p != null) {
                    if (leadKey == key) take(p, backdrop, poster, animate = true)
                    return@launch
                }
            }
        }
    }

    private fun take(p: ArtPalette, backdrop: String?, poster: String?, animate: Boolean) {
        leadPalette = p
        leadBackdrop = backdrop
        leadPoster = poster
        lumen.show(p, this, animate)
        showField(animate)
    }

    private fun showField(animate: Boolean) {
        if (!livingArt) return
        field.show(leadPalette ?: lumen.palette.value.takeIf { it.source != ArtPalette.Source.SYSTEM }, leadBackdrop, leadPoster, animate)
    }

    companion object {
        /** When the lead title's palette is asked from Coil's cache: after its poster had a moment, then once more. */
        private val LEAD_ASKS_MS = longArrayOf(800L, 2_500L)

        private const val EXTRA_PLAYLIST_ID = DiscoverViewModel.EXTRA_PLAYLIST_ID
        private const val EXTRA_TYPE = DiscoverViewModel.EXTRA_TYPE
        private const val EXTRA_ADDON = DiscoverViewModel.EXTRA_ADDON
        private const val EXTRA_CATALOG = DiscoverViewModel.EXTRA_CATALOG
        private const val EXTRA_GENRE = DiscoverViewModel.EXTRA_GENRE

        /**
         * Discover for a Stremio profile. [type]: "movie" / "series" (Stremio.TYPE_*, the same as
         * Kind.MOVIE / SERIES). [addonBase] + [catalogId]: a catalog to start on (Addon.base and
         * CatalogDef.id, e.g. from StremioRepository.catalogFor for a Home row's See all); without
         * them, the profile's first catalog (Cinemeta's Popular), or the first that knows [genre].
         * [genre]: a genre (or year) to start on, in any addon's spelling ("Science Fiction" finds
         * "Sci-Fi"); one the catalog doesn't list opens on all genres.
         */
        fun intent(
            context: Context,
            playlistId: Long,
            type: String,
            addonBase: String? = null,
            catalogId: String? = null,
            genre: String? = null,
        ): Intent = Intent(context, DiscoverActivity::class.java)
            .putExtra(EXTRA_PLAYLIST_ID, playlistId)
            .putExtra(EXTRA_TYPE, type)
            .putExtra(EXTRA_ADDON, addonBase)
            .putExtra(EXTRA_CATALOG, catalogId)
            .putExtra(EXTRA_GENRE, genre)
    }
}
