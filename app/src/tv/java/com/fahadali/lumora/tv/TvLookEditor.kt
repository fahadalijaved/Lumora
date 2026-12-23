package com.fahadali.lumora.tv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import coil3.SingletonImageLoader
import coil3.load
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.data.db.PlaylistEntity
import com.fahadali.lumora.data.stremio.StremioProfiles
import com.fahadali.lumora.data.stremio.TitleArt
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.common.Titles
import com.fahadali.lumora.ui.main.AvatarDrawable
import com.fahadali.lumora.ui.main.FaceCrop
import com.fahadali.lumora.ui.main.ProfileLight
import com.fahadali.lumora.ui.main.ProfileShapes
import com.fahadali.lumora.ui.main.ProfileSigns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A profile's picture (2026-12-23, the owner: "you can't even change the profile icons in the TV app"): its light, the sign on it or
 * its first letter, a picture out of a film, or a photo sent from the phone. What the remote stands on shows at once in the big
 * one at the left; OK keeps it. [onDone]: closed, whatever was kept is saved.
 */
internal class TvLookEditor(private val act: TvMainActivity, private val p: PlaylistEntity, private val onDone: () -> Unit) {
    private val store get() = act.app.stremioProfiles
    private var kept: StremioProfiles.Look = store.look(p.id, p.name)

    private val big = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_XY }
    private val stage = object : FrameLayout(act) {
        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            TvHalo.draw(canvas, child)
            return super.drawChild(canvas, child, drawingTime)
        }
    }.apply {
        clipChildren = false
        clipToPadding = false
        addView(big, FrameLayout.LayoutParams(act.dp(BIG_DP), act.dp(BIG_DP), Gravity.CENTER))
    }
    private val colours = grid(COLOUR_COLUMNS)
    private val shapes = grid(COLOUR_COLUMNS)
    private val signs = grid(SIGN_COLUMNS)
    private val film = act.tvPill(act.getString(R.string.tv_avatar_film), R.drawable.tv_ic_movies)
    private val phone = act.tvPill(act.getString(R.string.tv_avatar_phone), R.drawable.tv_ic_phone)
    private val done = act.tvPill(act.getString(R.string.done), R.drawable.tv_ic_check)

    private val root = FrameLayout(act).apply {
        isClickable = true
        clipChildren = false
        alpha = 0f
    }
    /** The page behind, in the light of the picture as it would be. */
    private val page = TvGlowPage(act)
    private val overlay = TvOverlay(act, root)

    private fun grid(columns: Int) = object : GridLayout(act) {
        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            TvHalo.draw(canvas, child)
            return super.drawChild(canvas, child, drawingTime)
        }
    }.apply { columnCount = columns; clipChildren = false; clipToPadding = false }

    fun open() {
        TvHalo.attach(big, act.dp(BIG_DP) * 0.4f, act.dp(60).toFloat(), act.dp(BIG_DP) * 0.1f)
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        root.addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            addView(stage, LinearLayout.LayoutParams(act.dp(BIG_DP + 110), act.dp(BIG_DP + 110)))
            addView(act.tvText(30f).apply { typeface = TV_TITLE; text = p.name; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(act.dp(300), -2))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = act.dp(40) })
        fun head(text: Int, top: Int) = act.tvText(17f, TvColors.TEXT2).apply { typeface = TV_TITLE; setText(text); tag = top }
        root.addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            fun put(v: View, top: Int) = addView(v, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(top) })
            put(head(R.string.m3p_editor_colour, 0), 0)
            put(colours, 8)
            put(head(R.string.avatar_shape, 0), 14)
            put(shapes, 8)
            put(head(R.string.avatar_symbol, 0), 14)
            put(signs, 8)
            put(act.tvButtonRow(film, phone), 18)
            put(act.tvButtonRow(done), 12)
        }, FrameLayout.LayoutParams(act.dp(RIGHT_DP), -2, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = act.dp(40) })
        StremioProfiles.PALETTE.forEach { c ->
            disc(colours, chosen = { kept.color == c }, show = { swatch(c) }, on = { kept.copy(color = c) })
        }
        (0 until ProfileShapes.COUNT).forEach { i ->
            disc(shapes, chosen = { kept.shape == i }, show = { AvatarDrawable(ProfileSigns.NONE, kept.color, shape = i) }, on = { kept.copy(shape = i) })
        }
        (listOf(ProfileSigns.INITIAL) + (0 until ProfileSigns.COUNT)).forEach { s ->
            disc(signs, chosen = { kept.photo == null && kept.avatar == s }, show = { AvatarDrawable.of(kept.copy(avatar = s, photo = null)) }, on = { kept.copy(avatar = s, photo = null) })
        }
        film.setOnClickListener { fromFilm() }
        phone.setOnClickListener { fromPhone() }
        done.setOnClickListener { close() }
        // Among the buttons it is the one that is kept again.
        listOf(film, phone, done).forEach { b ->
            val lit = b.onFocusChangeListener
            b.setOnFocusChangeListener { v, has -> lit?.onFocusChange(v, has); if (has) preview(kept) }
        }
        overlay.onBack = { close() }
        overlay.open()
        preview(kept)
        root.animate().alpha(1f).setDuration(200).withEndAction { if (overlay.isOpen) overlay.hideBehind() }.start()
        val i = StremioProfiles.PALETTE.indexOf(kept.color).coerceAtLeast(0)
        colours.getChildAt(i)?.requestFocus()
    }

    private fun close() = overlay.close { then ->
        root.animate().alpha(0f).setDuration(180).withEndAction { then(); act.wearLight(); onDone() }.start()
    }

    /** One thing to choose: [show] draws it, [on] is the look it would make, [chosen]: it is what is kept. */
    private class Choice(val v: ImageView, val chosen: () -> Boolean, val show: () -> android.graphics.drawable.Drawable)

    /** A colour to choose, bright enough to be told from the next one across a room. */
    private fun swatch(c: Int) = AvatarDrawable.tones(c).let { t ->
        android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(t.rim, t.top)).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
    }

    private val choices = ArrayList<Choice>()

    private fun disc(into: ViewGroup, chosen: () -> Boolean, show: () -> android.graphics.drawable.Drawable, on: () -> StremioProfiles.Look) {
        val size = act.dp(DISC_DP)
        val v = ImageView(act).apply { isFocusable = true; scaleType = ImageView.ScaleType.FIT_XY; fadesWhole() }
        TvHalo.attach(v, size * 0.4f, act.dp(16).toFloat(), size * 0.1f)
        val c = Choice(v, chosen, show)
        choices += c
        v.setOnFocusChangeListener { _, has ->
            v.animate().scaleX(if (has) 1.22f else 1f).scaleY(if (has) 1.22f else 1f).setDuration(150).setInterpolator(Motion.EMPHASIZED).start()
            dress(c)
            if (has) preview(on())
        }
        v.setOnClickListener { keep(on()) }
        into.addView(v, GridLayout.LayoutParams().apply { width = size; height = size; marginEnd = act.dp(GAP_DP); bottomMargin = act.dp(GAP_DP) })
        v.setImageDrawable(show())
        dress(c)
    }

    /** The chosen one is lit, the others stand back; the one the remote is on is whole and in full light. */
    private fun dress(c: Choice) {
        val on = c.chosen()
        c.v.alpha = if (on || c.v.isFocused) 1f else if (c.v.parent === colours) 0.8f else 0.62f
        TvHalo.light(c.v, if (c.v.isFocused) 1f else if (on) 0.7f else 0f, ProfileLight.halo(kept.copy(photo = null)))
    }

    private fun keep(look: StremioProfiles.Look) {
        // A photo no longer worn is no longer kept.
        if (kept.photo != null && look.photo == null) kept.photo?.let { runCatching { File(it).delete() } }
        kept = look
        store.setLook(p.id, look)
        preview(look)
        // Shapes and signs stand in the colour and shape chosen.
        choices.forEach { it.v.setImageDrawable(it.show()); dress(it) }
    }

    /** [look] in the big one at the left, and the page in its light. */
    private fun preview(look: StremioProfiles.Look) {
        val photo = look.photo?.let { BitmapFactory.decodeFile(it) }
        big.setImageDrawable(AvatarDrawable.of(ProfileLight.worn(look), photo = photo))
        TvHalo.light(big, 1f, ProfileLight.halo(look))
        stage.invalidate()
        val palette = ProfileLight.palette(look)
        page.wear(palette, act.dp(40 + (BIG_DP + 110) / 2).toFloat())
        TvLight.set(palette)
        TvFocus.relight()
    }

    // ── A picture out of a film ──

    private fun fromFilm() {
        val body = grid(FILM_COLUMNS)
        val panel = FrameLayout(act).apply { setBackgroundColor(0xB3000000.toInt()); isClickable = true; alpha = 0f }
        val scroll = object : ScrollView(act) {
            override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int = super.computeScrollDeltaToGetChildRectOnScreen(Rect(rect.left, rect.top - act.dp(70), rect.right, rect.bottom + act.dp(70)))
        }.apply {
            isVerticalScrollBarEnabled = false
            isFocusable = false
            background = TvLit(TvLight::sheet).apply { cornerRadius = act.dp(28).toFloat() }
            clipToOutline = true
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                setPadding(act.dp(30), act.dp(28), act.dp(22), act.dp(30))
                addView(act.tvText(26f, lines = 2).apply { typeface = TV_TITLE; setText(R.string.tv_avatar_film) })
                addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(18) })
            })
        }
        panel.addView(scroll, FrameLayout.LayoutParams(act.dp(PANEL_DP), -1, Gravity.END).apply { setMargins(0, act.dp(16), 0, act.dp(16)); marginEnd = act.dp(16) })
        val layer = TvOverlay(act, panel)
        fun shut(after: () -> Unit = {}) = layer.close { then -> panel.animate().alpha(0f).setDuration(180).withEndAction { then(); after() }.start() }
        layer.onBack = { shut() }
        layer.open()
        panel.isFocusable = true
        panel.defaultFocusHighlightEnabled = false
        panel.requestFocus()
        panel.animate().alpha(1f).setDuration(180).start()
        act.lifecycleScope.launch {
            // What is being watched and what is kept, then what everybody watches.
            val watching = act.repo.observeContinueWatching(p.id).first().map { it.url to it.poster }
            val mine = listOf(Kind.SERIES, Kind.MOVIE).flatMap { k -> act.repo.observeFavoriteRow(p.id, k).first() }.map { it.url to it.logo }
            val top = act.repo.heroPicks(p.id, null).first().map { it.url to it.logo }
            val all = (watching + mine + top).mapNotNull { (u, poster) -> (TitleArt.imdbId(u)?.let { "https://images.metahub.space/poster/medium/$it/img" } ?: poster)?.takeIf { it.isNotBlank() } }.distinct().take(FILMS)
            if (!layer.isOpen) return@launch
            all.forEach { url ->
                val v = ImageView(act).apply { isFocusable = true; scaleType = ImageView.ScaleType.FIT_XY }
                TvHalo.attach(v, act.dp(FACE_DP) * 0.4f, act.dp(24).toFloat(), act.dp(FACE_DP) * 0.1f)
                v.setImageDrawable(AvatarDrawable(ProfileSigns.NONE, kept.color, shape = kept.shape))
                v.alpha = 0.35f
                v.setOnFocusChangeListener { _, has ->
                    v.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f).setDuration(150).setInterpolator(Motion.EMPHASIZED).start()
                    TvHalo.light(v, if (has) 1f else 0f)
                }
                act.lifecycleScope.launch {
                    val face = try { face(url, 342, 513) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                    if (face == null) v.isVisible = false
                    else { v.setImageDrawable(AvatarDrawable.of(kept, photo = face)); v.animate().alpha(1f).setDuration(200).start() }
                }
                v.setOnClickListener { act.lifecycleScope.launch { if (poster(url, 780, 1170)?.let { wear(it) } == true) shut(::place) } }
                body.addView(v, GridLayout.LayoutParams().apply { width = act.dp(FACE_DP); height = act.dp(FACE_DP); marginEnd = act.dp(18); bottomMargin = act.dp(18) })
            }
            body.getChildAt(0)?.requestFocus()
        }
    }

    private suspend fun poster(url: String, w: Int, h: Int): Bitmap? =
        (SingletonImageLoader.get(act).execute(ImageRequest.Builder(act).data(url).size(w, h).allowHardware(false).build()) as? SuccessResult)?.image?.toBitmap()

    /** The part of the poster at [url] somebody's face is on. */
    private suspend fun face(url: String, w: Int, h: Int): Bitmap? = poster(url, w, h)?.let { withContext(Dispatchers.Default) { FaceCrop.find(it).of(it) } }

    /** The picture just chosen, whole, and the part of it that is worn. */
    private var chosen: Pair<Bitmap, FaceCrop.Square>? = null

    /** [from] on the profile, the part with a face on it: at once. [place] then asks whether that is the right one. */
    private suspend fun wear(from: Bitmap): Boolean {
        val part = withContext(Dispatchers.Default) { FaceCrop.find(from) }
        chosen = from to part
        return photo(part.of(from))
    }

    private fun place() {
        val (from, part) = chosen ?: return
        chosen = null
        if (overlay.isOpen) TvPlacePicture(act, kept, from, part) { to -> act.lifecycleScope.launch { photo(to.of(from)) } }.open()
    }

    private suspend fun photo(square: Bitmap): Boolean = try {
        val file = File(act.filesDir, "profile_${p.id}.jpg")
        withContext(Dispatchers.IO) {
            val fit = if (square.width > PHOTO_PX) Bitmap.createScaledBitmap(square, PHOTO_PX, PHOTO_PX, true) else square
            file.outputStream().use { fit.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }
        // Not through [keep]: the file is the same one, only what is in it is new.
        kept = kept.copy(photo = file.path)
        store.setLook(p.id, kept)
        preview(kept)
        choices.forEach(::dress)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("Lumora", "profile photo not saved", e)
        false
    }

    // ── A photo from the phone ──

    private fun fromPhone() = TvAddFromPhone.link(act, TvAddFromPhone.LinkAsk(
        act.getString(R.string.tv_avatar_phone), act.getString(R.string.tv_photo_steps), act.getString(R.string.tv_photo_page), act.getString(R.string.tv_photo_page_lead),
        act.getString(R.string.tv_photo_page_pick), photo = true,
        take = { data ->
            val bytes = runCatching { android.util.Base64.decode(data.substringAfter("base64,", ""), android.util.Base64.DEFAULT) }.getOrNull()
            val b = bytes?.takeIf { it.isNotEmpty() }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            val ok = b != null && withContext(Dispatchers.Main) { wear(b) }
            if (ok) Result.success(p.name) else Result.failure(IllegalStateException(act.getString(R.string.tv_r3_shell_page_bad)))
        },
    ), onAdded = ::place, onTyped = {})

    private companion object {
        const val BIG_DP = 220
        const val RIGHT_DP = 560
        const val DISC_DP = 38
        const val GAP_DP = 8
        const val COLOUR_COLUMNS = 12
        const val SIGN_COLUMNS = 12
        const val FILM_COLUMNS = 4
        const val FACE_DP = 96
        const val FILMS = 40
        const val PANEL_DP = 520
        const val PHOTO_PX = 512
    }
}
