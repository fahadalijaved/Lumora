package com.fahadali.lumora.tv

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import coil3.load
import coil3.request.crossfade
import com.fahadali.lumora.R
import com.fahadali.lumora.app
import com.fahadali.lumora.ui.common.Motion
import com.fahadali.lumora.work.RefreshScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Stremio sign-in without typing (what Stremio's own TV app does): a QR code and a short code.
 * Scan it with the phone (or open link.stremio.com and enter the code), approve, and the TV picks
 * up the account: its addons, library and Continue watching. Email + password stays as a fallback.
 */
object TvStremioLink {

    fun show(activity: Activity, profileId: Long, beforeRefresh: suspend () -> Unit = {}, onDone: () -> Unit = {}) {
        val act = activity as ComponentActivity
        val ctx = activity
        val repo = ctx.app.stremioFor(profileId)

        TvLight.set(null)
        val root = FrameLayout(ctx).apply { background = TvLight.restingPage(); alpha = 0f; isClickable = true; clipChildren = false }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        root.addView(row, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        column.addView(ctx.tvText(36f, bold = true, lines = 2).apply { setText(R.string.tv_link_title); typeface = TV_TITLE })
        column.addView(ctx.tvText(17f, TvColors.TEXT2, lines = 4).apply {
            setText(R.string.tv_link_steps)
            setLineSpacing(ctx.dp(6).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(20) })
        column.addView(ctx.tvText(15f, TvColors.TEXT3).apply { setText(R.string.tv_link_or) },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(28) })
        val code = ctx.tvText(44f, bold = true).apply {
            typeface = TV_HEAVY
            letterSpacing = 0.35f
            gravity = Gravity.CENTER
            setPadding(ctx.dp(28), ctx.dp(12), ctx.dp(20), ctx.dp(12))
            background = GradientDrawable().apply { cornerRadius = ctx.dp(18).toFloat(); setColor(TvLight.bone) }
            text = "····"
        }
        column.addView(code, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(12) })
        val status = ctx.tvText(15f, TvColors.TEXT2, lines = 2).apply { setText(R.string.tv_link_waiting) }
        column.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.dp(22) })

        lateinit var close: (Boolean) -> Unit
        val password = ctx.tvPill(ctx.getString(R.string.tv_link_password), R.drawable.tv_ic_edit).apply {
            setOnClickListener {
                close(false)
                com.fahadali.lumora.ui.stremio.AddonsFragment.promptPasswordSignIn(ctx, act.lifecycleScope, onDone = onDone, profileId = profileId)
            }
        }
        val cancel = ctx.tvPill(ctx.getString(android.R.string.cancel)).apply { setOnClickListener { close(false) } }
        column.addView(ctx.tvButtonRow(password, cancel), LinearLayout.LayoutParams(-2, -2).apply { topMargin = ctx.dp(32) })
        row.addView(column, LinearLayout.LayoutParams(ctx.dp(500), -2))

        val qrSize = ctx.dp(300)
        val qr = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(ctx.dp(18), ctx.dp(18), ctx.dp(18), ctx.dp(18))
            background = GradientDrawable().apply { cornerRadius = ctx.dp(28).toFloat(); setColor(0xFFFFFFFF.toInt()) }
            elevation = ctx.dp(16).toFloat()
        }
        row.addView(qr, LinearLayout.LayoutParams(qrSize, qrSize).apply { marginStart = ctx.dp(80) })

        val overlay = TvOverlay(act, root)
        var job: Job? = null
        close = { signedIn ->
            job?.cancel()
            (act as? TvMainActivity)?.wearLight()
            overlay.close { done ->
                root.animate().alpha(0f).setDuration(220).withEndAction {
                    done()
                    if (signedIn) onDone()
                }.start()
            }
        }
        overlay.onBack = { close(false) }
        overlay.open()
        root.animate().alpha(1f).setDuration(240).withEndAction { if (overlay.isOpen) overlay.hideBehind() }.start()
        row.translationY = ctx.dp(24).toFloat()
        row.animate().translationY(0f).setDuration(420).setInterpolator(Motion.DECELERATE).start()
        password.requestFocus()

        job = act.lifecycleScope.launch {
            while (true) {
                // A code lasts a few minutes: make a fresh one when it runs out.
                val link = try {
                    repo.linkCode()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    status.text = ctx.getString(R.string.tv_link_failed, e.message ?: "")
                    delay(5000)
                    continue
                }
                code.text = link.code
                qr.load(link.qrImage) { crossfade(true) }
                status.setText(R.string.tv_link_waiting)
                val until = System.currentTimeMillis() + CODE_LIFETIME_MS
                var key: String? = null
                while (key == null && System.currentTimeMillis() < until) {
                    delay(POLL_MS)
                    key = runCatching { repo.linkRead(link.code) }.getOrNull()
                }
                if (key == null) continue
                status.setText(R.string.tv_link_signing_in)
                try {
                    repo.signInWithKey(key)
                    val n = runCatching { repo.importFromAccount() }.getOrDefault(0)
                    beforeRefresh()
                    RefreshScheduler.refreshNow(ctx, profileId)
                    status.text = ctx.getString(R.string.tv_link_done, repo.accountEmail.orEmpty(), n)
                    code.animate().scaleX(1.08f).scaleY(1.08f).setDuration(160).withEndAction {
                        code.animate().scaleX(1f).scaleY(1f).setDuration(220).start()
                    }.start()
                    delay(1400)
                    close(true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    status.text = ctx.getString(R.string.tv_link_failed, e.message ?: "")
                    delay(4000)
                    continue
                }
                break
            }
        }
    }

    private const val POLL_MS = 2500L
    private const val CODE_LIFETIME_MS = 4 * 60 * 1000L
}
