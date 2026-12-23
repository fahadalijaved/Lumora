package com.fahadali.lumora.tv

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.fahadali.lumora.R
import com.fahadali.lumora.data.stremio.StremioProfiles
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.ui.main.AvatarDrawable
import com.fahadali.lumora.ui.main.FaceCrop
import com.fahadali.lumora.ui.main.ProfileLight

/**
 * The picture just chosen for a profile, in its shape, to be put right (2026-12-23, the owner, of a hero without his head): "Use it" has the
 * remote, so one press is enough when the face was found; Move hands the arrows to the picture until OK; Closer and Wider do what they say.
 */
internal class TvPlacePicture(
    private val act: TvMainActivity,
    look: StremioProfiles.Look,
    private val from: Bitmap,
    start: FaceCrop.Square,
    private val onKeep: (FaceCrop.Square) -> Unit,
) {
    private val worn = ProfileLight.worn(look)
    private val light = ProfileLight.halo(look)
    private val drawing = AvatarDrawable.of(worn, photo = from).apply { part = start }

    /** Where it is going, and where it is on the way there. */
    private var part = start
    private var shown = start
    private var glide: ValueAnimator? = null
    private var moving = false

    private val picture = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_XY; setImageDrawable(drawing) }
    private val stage = object : FrameLayout(act) {
        override fun drawChild(canvas: android.graphics.Canvas, child: View, drawingTime: Long): Boolean {
            TvHalo.draw(canvas, child)
            return super.drawChild(canvas, child, drawingTime)
        }
    }.apply { clipChildren = false; addView(picture, FrameLayout.LayoutParams(act.dp(SIZE_DP), act.dp(SIZE_DP), Gravity.CENTER)) }
    private val says = act.tvText(18f, TvColors.TEXT2, lines = 2).apply { gravity = Gravity.CENTER; setText(R.string.tv_place_right) }
    private val use = act.tvPill(act.getString(R.string.tv_place_use), R.drawable.tv_ic_check)
    private val move = act.tvPill(act.getString(R.string.tv_place_move), R.drawable.tv_ic_move)
    private val closer = act.tvPill(act.getString(R.string.tv_place_closer), R.drawable.tv_ic_closer)
    private val wider = act.tvPill(act.getString(R.string.tv_place_wider), R.drawable.tv_ic_wider)

    private val root = FrameLayout(act).apply { isClickable = true; clipChildren = false; alpha = 0f }
    private val overlay = TvOverlay(act, root)

    fun open() {
        TvHalo.attach(picture, act.dp(SIZE_DP) * 0.4f, act.dp(60).toFloat(), act.dp(SIZE_DP) * 0.1f)
        TvHalo.light(picture, REST, light)
        root.addView(TvGlowPage(act).apply { wear(ProfileLight.palette(worn.copy(photo = null)), act.resources.displayMetrics.widthPixels / 2f) }, FrameLayout.LayoutParams(-1, -1))
        root.addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            addView(stage, LinearLayout.LayoutParams(act.dp(SIZE_DP + 100), act.dp(SIZE_DP + 70)))
            addView(says, LinearLayout.LayoutParams(-2, -2))
            addView(act.tvButtonRow(use, move, closer, wider), LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(24) })
        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        use.setOnClickListener { onKeep(part); shut() }
        move.setOnClickListener { letMove(true) }
        closer.setOnClickListener { to(part.moved(0f, 0f, ZOOM, from.width, from.height)) }
        wider.setOnClickListener { to(part.moved(0f, 0f, 1f / ZOOM, from.width, from.height)) }
        picture.setOnKeyListener { _, code, e -> moving && arrows(code, e) }
        overlay.onBack = { if (moving) letMove(false) else shut() }
        overlay.open()
        use.requestFocus()
        root.animate().alpha(1f).setDuration(200).withEndAction { if (overlay.isOpen) overlay.hideBehind() }.start()
    }

    private fun shut() = overlay.close { then -> root.animate().alpha(0f).setDuration(180).withEndAction { then() }.start() }

    /** The arrows are the picture's, or the buttons' again. */
    private fun letMove(on: Boolean) {
        moving = on
        picture.isFocusable = on
        says.setText(if (on) R.string.tv_place_arrows else R.string.tv_place_right)
        if (on) picture.requestFocus() else use.requestFocus()
        TvHalo.light(picture, if (on) 1f else REST, light)
        picture.animate().scaleX(if (on) 1.05f else 1f).scaleY(if (on) 1.05f else 1f).setDuration(160).setInterpolator(Motion.EMPHASIZED).start()
        stage.invalidate()
    }

    private fun arrows(code: Int, e: KeyEvent): Boolean {
        // The part that shows goes where the arrow points, as a finger on a map would not: Up shows what is higher up.
        val (dx, dy) = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -STEP to 0f
            KeyEvent.KEYCODE_DPAD_RIGHT -> STEP to 0f
            KeyEvent.KEYCODE_DPAD_UP -> 0f to -STEP
            KeyEvent.KEYCODE_DPAD_DOWN -> 0f to STEP
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                // On the way up: its release would press "Use it".
                if (e.action == KeyEvent.ACTION_UP) letMove(false)
                return true
            }
            else -> return false
        }
        if (e.action == KeyEvent.ACTION_DOWN) to(part.moved(dx, dy, 1f, from.width, from.height))
        return true
    }

    private fun to(next: FaceCrop.Square) {
        val was = shown
        part = next
        glide?.cancel()
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = GLIDE_MS
            interpolator = Motion.EMPHASIZED
            addUpdateListener { a ->
                shown = was.towards(next, a.animatedValue as Float)
                drawing.part = shown
            }
            start()
        }
    }

    private companion object {
        const val SIZE_DP = 250
        const val REST = 0.7f
        const val STEP = 0.06f
        const val ZOOM = 1.25f
        const val GLIDE_MS = 160L
    }
}
