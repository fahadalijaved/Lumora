package com.fahadali.lumora.tv

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.data.sync.SyncHub
import com.fahadali.lumora.data.sync.SyncInvite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings › Phone and TV on the TV (the owner, 2026-12-26): the phones it is paired with, and the page that pairs one: a
 * number to type on the phone, or a QR code for its camera. The door is open only while that page is up ([SyncHub.invite]).
 */
object TvPhones {
    fun open(act: ComponentActivity, onChange: () -> Unit) {
        val hub = act.app.sync
        val phones = hub.peers.all().filterNot { it.tv }
        if (phones.isEmpty()) return PairPage(act, onChange).open()
        TvMenu.show(act, act.getString(R.string.devices), null, phones.map { p ->
            TvMenu.Item(p.name, R.drawable.tv_ic_check) {
                TvMenu.show(act, p.name, act.getString(R.string.devices_remove_line), listOf(
                    TvMenu.Item(act.getString(R.string.tv_sync_remove), R.drawable.tv_ic_close) {
                        act.app.appScope.launch {
                            hub.remove(p.id)
                            withContext(Dispatchers.Main) { onChange() }
                        }
                    },
                ))
            }
        } + TvMenu.Item(act.getString(R.string.tv_sync_add), R.drawable.tv_ic_add) { PairPage(act, onChange).open() })
    }

    /** Straight to the code ("Who's watching?" on a new TV). */
    fun pair(act: ComponentActivity) = PairPage(act) {}.open()

    private class PairPage(private val act: ComponentActivity, private val onChange: () -> Unit) {
        private val hub = act.app.sync
        private val root = FrameLayout(act).apply {
            setBackgroundColor(TvLight.deep)
            clipChildren = false
            isClickable = true
            // No screensaver while somebody looks for their phone.
            keepScreenOn = true
        }
        private val overlay = TvOverlay(act, root)
        private val steps = act.tvText(17f, TvColors.TEXT2, lines = 6).apply { setLineSpacing(act.dp(6).toFloat(), 1f) }
        private val number = act.tvText(38f, bold = true).apply {
            typeface = TV_HEAVY
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setPadding(act.dp(28), act.dp(12), act.dp(28), act.dp(12))
            background = TvLit(TvLight::card).apply { cornerRadius = act.dp(20).toFloat() }
        }
        private val wifi = act.tvText(15f, TvColors.TEXT2, lines = 4).apply {
            text = act.getString(R.string.tv_r3_shell_phone_same_wifi) + "\n" + act.getString(R.string.tv_sync_newest)
        }
        private val qr = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER }
        private val card = FrameLayout(act).apply {
            background = GradientDrawable().apply { cornerRadius = act.dp(28).toFloat(); setColor(0xFFFFFFFF.toInt()) }
            addView(qr, FrameLayout.LayoutParams(-1, -1))
        }
        private val again = act.tvPill(act.getString(R.string.tv_r3_shell_phone_again), R.drawable.tv_ic_refresh)
        private val cancel = act.tvPill(act.getString(R.string.cancel))
        private val jobs = ArrayList<Job>()
        private var drawn: SyncInvite? = null
        private var open = true
        // Asleep, Home, another app: the door closes with the page.
        private val stopWatch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) close(animated = false) }

        fun open() {
            val words = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                addView(act.tvText(36f, bold = true, lines = 2).apply { typeface = TV_HEAVY; setText(R.string.tv_sync_title) })
                addView(steps, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(16) })
                addView(number, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(24) })
                addView(wifi, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(18) })
                addView(act.tvButtonRow(again, cancel), LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(24) })
            }
            root.addView(LinearLayout(act).apply {
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                clipToPadding = false
                addView(words, LinearLayout.LayoutParams(act.dp(520), -2))
                addView(card, LinearLayout.LayoutParams(act.dp(QR), act.dp(QR)).apply { marginStart = act.dp(64) })
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            again.setOnClickListener { start() }
            cancel.setOnClickListener { close() }
            overlay.onBack = { close() }
            overlay.open()
            overlay.hideBehind()
            act.lifecycle.addObserver(stopWatch)
            start()
        }

        private fun start() {
            jobs.forEach { it.cancel() }
            jobs.clear()
            drawn = null
            again.isVisible = false
            jobs += act.lifecycleScope.launch {
                if (!withContext(Dispatchers.IO) { hub.invite() }) return@launch says(R.string.tv_r3_shell_phone_no_network)
                if (!open) return@launch hub.uninvite()
                cancel.requestFocus()
                hub.shown.collect { s -> if (s != null) show(s) }
            }
            jobs += act.lifecycleScope.launch {
                delay(LIFETIME_MS)
                hub.uninvite()
                says(R.string.tv_r3_shell_phone_closed_time)
            }
        }

        private suspend fun show(s: SyncHub.Shown) {
            s.paired?.let { p ->
                TvNotice.show(act, act.getString(R.string.devices_paired, p.name))
                close()
                return
            }
            val n = s.number
            if (n == null) {
                // The QR code still works; a new number starts over.
                steps.setText(R.string.tv_sync_over)
                if (!again.isVisible) { again.isVisible = true; again.requestFocus() }
            } else {
                steps.setText(R.string.tv_sync_steps)
                // In two halves: six digits are read over in one look.
                number.text = "${n.take(3)} ${n.drop(3)}"
            }
            number.isVisible = n != null
            wifi.isVisible = true
            val invite = s.invite ?: return
            if (invite != drawn) {
                drawn = invite
                val px = act.dp(QR) - 2 * act.dp(10)
                val picture = withContext(Dispatchers.Default) { picture(invite.link(), px) }
                qr.setImageDrawable(BitmapDrawable(act.resources, picture).apply { isFilterBitmap = false })
            }
            card.isVisible = true
        }

        /** Nothing to pair with any more, and why. */
        private fun says(why: Int) {
            jobs.lastOrNull()?.takeIf { why != R.string.tv_r3_shell_phone_closed_time }?.cancel()
            steps.setText(why)
            number.isVisible = false
            wifi.isVisible = false
            card.isVisible = false
            again.isVisible = true
            again.requestFocus()
        }

        private fun picture(text: String, most: Int): Bitmap {
            val m = TvPhoneForm.qr(text)
            val k = (most / m.size).coerceAtLeast(1)
            val side = m.size * k
            val pixels = IntArray(side * side) { i -> if (m[i / side / k][i % side / k]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
            // No density: exactly its pixels, never rescaled into blur.
            return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).apply { density = Bitmap.DENSITY_NONE }
        }

        private fun close(animated: Boolean = true) {
            if (!open) return
            open = false
            jobs.forEach { it.cancel() }
            act.lifecycle.removeObserver(stopWatch)
            act.app.appScope.launch(Dispatchers.IO) { hub.uninvite() }
            if (!animated) overlay.close() else overlay.close { done -> root.animate().alpha(0f).setDuration(140).withEndAction { done() }.start() }
            onChange()
        }
    }

    private const val QR = 300
    private const val LIFETIME_MS = 10 * 60 * 1000L
}
