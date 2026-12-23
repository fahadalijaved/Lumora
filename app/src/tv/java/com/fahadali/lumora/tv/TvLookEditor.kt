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
import coil3.request.crossfade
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
import com.fahadali.lumora.ui.main.ProfileLight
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

    private val big = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP; round() }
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

    private fun ImageView.round() {
        clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setOval(0, 0, v.width, v.height)
        }
    }

    fun open() {
        TvHalo.attach(big, act.dp(BIG_DP) / 2f, act.dp(44).toFloat())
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
            put(head(R.string.avatar_symbol, 0), 16)
            put(signs, 8)
            put(act.tvButtonRow(film, phone), 18)
            put(act.tvButtonRow(done), 12)
        }, FrameLayout.LayoutParams(act.dp(RIGHT_DP), -2, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = act.dp(40) })
        StremioProfiles.PALETTE.forEach { c ->
            disc(colours, kept.color == c, show = { AvatarDrawable(ProfileSigns.NONE, c, circle = true) }, on = { kept.copy(color = c, photo = null) }, name = null)
        }
        (listOf(ProfileSigns.INITIAL) + (0 until ProfileSigns.COUNT)).forEach { s ->
            disc(signs, kept.photo == null && kept.avatar == s, show = { AvatarDrawable.of(kept.copy(avatar = s, photo = null), circle = true) }, on = { kept.copy(avatar = s, photo = null) }, name = null)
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

    /** One thing to choose: [show] draws it, [on] is the look it would make. */
    private fun disc(into: ViewGroup, chosen: Boolean, show: () -> AvatarDrawable, on: () -> StremioProfiles.Look, name: String?) {
        val v = ImageView(act).apply {
            isFocusable = true
            contentDescription = name
            setImageDrawable(show())
            foreground = Ring(act.dp(3).toFloat()).also { it.on = chosen }
        }
        TvHalo.attach(v, act.dp(DISC_DP) / 2f, act.dp(14).toFloat())
        v.setTag(R.id.tv_saved_color, show)
        v.setOnFocusChangeListener { _, has ->
            v.animate().scaleX(if (has) 1.16f else 1f).scaleY(if (has) 1.16f else 1f).setDuration(150).setInterpolator(Motion.EMPHASIZED).start()
            TvHalo.light(v, if (has) 1f else 0f, ProfileLight.halo(on().copy(photo = null)))
            if (has) preview(on())
        }
        v.setOnClickListener {
            keep(on())
            (0 until into.childCount).forEach { i -> (into.getChildAt(i).foreground as? Ring)?.let { r -> r.on = into.getChildAt(i) === v; r.invalidateSelf() } }
        }
        into.addView(v, GridLayout.LayoutParams().apply { width = act.dp(DISC_DP); height = act.dp(DISC_DP); marginEnd = act.dp(GAP_DP); bottomMargin = act.dp(GAP_DP) })
    }

    private fun keep(look: StremioProfiles.Look) {
        val colour = look.color != kept.color
        // A photo no longer worn is no longer kept.
        if (kept.photo != null && look.photo == null) kept.photo?.let { runCatching { File(it).delete() } }
        kept = look
        store.setLook(p.id, look)
        preview(look)
        // The signs stand on the colour chosen.
        if (colour) (0 until signs.childCount).forEach { i ->
            @Suppress("UNCHECKED_CAST") ((signs.getChildAt(i) as ImageView).also { v -> v.setImageDrawable((v.getTag(R.id.tv_saved_color) as () -> AvatarDrawable)()) })
        }
    }

    private fun preview(look: StremioProfiles.Look) {
        val photo = look.photo?.let { BitmapFactory.decodeFile(it) }
        if (photo != null) big.setImageBitmap(photo) else big.setImageDrawable(AvatarDrawable.of(look, circle = true))
        val halo = ProfileLight.halo(look)
        big.foreground = if (photo != null) AvatarDrawable.ring(halo) else null
        TvHalo.light(big, 1f, halo)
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
        fun shut() = layer.close { then -> panel.animate().alpha(0f).setDuration(180).withEndAction { then() }.start() }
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
                val v = ImageView(act).apply { isFocusable = true; scaleType = ImageView.ScaleType.MATRIX; round(); foreground = Ring(act.dp(3).toFloat()) }
                TvHalo.attach(v, act.dp(FACE_DP) / 2f, act.dp(16).toFloat())
                v.setOnFocusChangeListener { _, has ->
                    v.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f).setDuration(150).setInterpolator(Motion.EMPHASIZED).start()
                    TvHalo.light(v, if (has) 1f else 0f)
                    (v.foreground as Ring).let { it.on = has; it.invalidateSelf() }
                }
                v.load(url) {
                    crossfade(true)
                    listener(onSuccess = { _, r -> v.imageMatrix = face(r.image.width, r.image.height, act.dp(FACE_DP)) }, onError = { _, _ -> v.isVisible = false })
                }
                v.setOnClickListener { act.lifecycleScope.launch { if (wear(url)) shut() } }
                body.addView(v, GridLayout.LayoutParams().apply { width = act.dp(FACE_DP); height = act.dp(FACE_DP); marginEnd = act.dp(18); bottomMargin = act.dp(18) })
            }
            body.getChildAt(0)?.requestFocus()
        }
    }

    /** The part of a poster people are on: its width, from a little under its top. */
    private fun face(w: Int, h: Int, to: Int) = android.graphics.Matrix().apply {
        // A little closer than the whole width: the title's letters at the foot stay out.
        val k = to / (w * FACE_W)
        setScale(k, k)
        postTranslate(-(w * k - to) / 2f, -(h * k - to).coerceAtLeast(0f) * FACE_AT)
    }

    private suspend fun wear(url: String): Boolean {
        val r = SingletonImageLoader.get(act).execute(ImageRequest.Builder(act).data(url).size(780, 1170).allowHardware(false).build()) as? SuccessResult ?: return false
        val from = r.image.toBitmap()
        return photo(withContext(Dispatchers.Default) {
            val side = (minOf(from.width, from.height) * FACE_W).toInt()
            Bitmap.createBitmap(from, (from.width - side) / 2, ((from.height - side) * FACE_AT).toInt(), side, side)
        })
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
        (0 until signs.childCount).forEach { i -> (signs.getChildAt(i).foreground as? Ring)?.let { it.on = false; it.invalidateSelf() } }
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
            val ok = b != null && withContext(Dispatchers.Main) { photo(b.let { s -> val m = minOf(s.width, s.height); Bitmap.createBitmap(s, (s.width - m) / 2, (s.height - m) / 2, m, m) }) }
            if (ok) Result.success(p.name) else Result.failure(IllegalStateException(act.getString(R.string.tv_r3_shell_page_bad)))
        },
    ), onAdded = {}, onTyped = {})

    /** A ring just inside a disc's edge: what is chosen. */
    private class Ring(private val thick: Float) : android.graphics.drawable.Drawable() {
        var on = false
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = thick; color = 0xFFFFFFFF.toInt() }
        override fun draw(canvas: Canvas) {
            if (on) canvas.drawOval(bounds.left + thick / 2, bounds.top + thick / 2, bounds.right - thick / 2, bounds.bottom - thick / 2, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(c: android.graphics.ColorFilter?) { paint.colorFilter = c }
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private companion object {
        const val BIG_DP = 220
        const val RIGHT_DP = 560
        const val DISC_DP = 46
        const val GAP_DP = 11
        const val COLOUR_COLUMNS = 8
        const val SIGN_COLUMNS = 8
        const val FILM_COLUMNS = 4
        const val FACE_DP = 96
        const val FILMS = 40
        const val PANEL_DP = 520
        const val PHOTO_PX = 512
        /** How far down a poster the circle sits: 0 its top, 1 its foot. */
        const val FACE_AT = 0.2f
        /** How much of its width the circle shows. */
        const val FACE_W = 0.84f
    }
}
