@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.ui.stremio

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.os.bundleOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.common.Hud
import com.fahadali.lumora.ui.m3e.components.rememberArt
import com.fahadali.lumora.ui.m3e.components.LumoraDialogMainAction
import com.fahadali.lumora.ui.m3e.settings.FormDialog
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment

/**
 * Phone Stremio sign-in, the same link flow as the TV: Stremio makes a short code; signing in on
 * Stremio's site (where Google / Apple / email all work) and approving it hands this app the
 * session key. "Continue on stremio.com" opens that page here; the QR is for approving from another
 * device that's already signed in. No password ever passes through the app. Email + password stays
 * one tap away.
 *
 * A Material 3 dialog that survives a fold ([M3eDialogFragment]). The sign-in itself runs in
 * [StremioLinkSession]; this only shows it, so a fold re-attaches to the same code (the session is
 * only stopped when the user closes the dialog, never when it is rebuilt). How it ended goes back
 * as [KEY_RESULT] on the activity's FragmentManager.
 */
class StremioLinkDialog : M3eDialogFragment() {

    private val profileId get() = requireArguments().getLong(ARG_PROFILE, -1)

    @Composable
    override fun Content() {
        val args = requireArguments()
        val enterAfter = args.getBoolean(ARG_ENTER)
        val offerSkip = args.getBoolean(ARG_SKIP)
        val id = profileId
        val flow = remember(id) { StremioLinkSession.attach(app, id) }
        val s by flow.collectAsStateWithLifecycle()
        // Signed in: once (the session is forgotten here, so a rebuilt dialog starts afresh).
        LaunchedEffect(s.done) {
            if (!s.done || !isAdded) return@LaunchedEffect
            StremioLinkSession.forget(id)
            Hud.show(requireContext(), getString(R.string.stremio_link_done, s.email.orEmpty(), s.imported))
            result(KEY_RESULT, resultOf(id.takeIf { it >= 0 }, enterAfter, skipped = false))
            dismiss()
        }
        // Closed by the user (not rebuilt for a fold): stop asking Stremio for the code.
        val close = {
            StremioLinkSession.stop(id)
            dismiss()
        }
        FormDialog(
            onDismissRequest = close,
            confirmButton = {
                TextButton(onClick = {
                    StremioLinkSession.stop(id)
                    val act = activity
                    dismiss()
                    if (act != null) PasswordSignInDialog.show(act, id.takeIf { it >= 0 }, enterAfter)
                }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.stremio_link_password)) }
            },
            dismissButton = { TextButton(onClick = close, shapes = ButtonDefaults.shapes()) { Text(stringResource(android.R.string.cancel)) } },
            title = { Text(stringResource(R.string.stremio_link_title)) },
            text = {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(R.string.stremio_link_intro),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // The main action: the kit's dialog pill with Lumora's halo (as Play a link and
                    // Delete?), not a plain filled button of its own.
                    LumoraDialogMainAction(
                        label = stringResource(R.string.stremio_link_open),
                        onClick = { s.link?.let { l -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l))) } } },
                        enabled = s.link != null && !s.done,
                        modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                        fillWidth = true,
                    )
                    Text(
                        stringResource(R.string.stremio_link_other_device),
                        modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    QrCode(s.qr, waiting = s.code == null, modifier = Modifier.padding(top = 10.dp))
                    val code = s.code
                    if (code != null) {
                        SelectionContainer(Modifier.padding(top = 10.dp)) {
                            Text(
                                code,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 24.sp,
                                    letterSpacing = 0.25.em,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Text(
                        s.status ?: stringResource(R.string.stremio_link_waiting),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (offerSkip) {
                        FilledTonalButton(
                            onClick = {
                                StremioLinkSession.stop(id)
                                result(KEY_RESULT, resultOf(id.takeIf { it >= 0 }, enterAfter, skipped = true))
                                dismiss()
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            shapes = ButtonDefaults.shapes(),
                        ) { Text(stringResource(R.string.stremio_link_skip)) }
                    }
                }
            },
        )
    }

    /** The QR on white (it must read as a code whatever the theme), the M3E indicator until there is one. */
    @Composable
    private fun QrCode(url: String?, waiting: Boolean, modifier: Modifier = Modifier) {
        val px = with(LocalDensity.current) { QR_DP.dp.roundToPx() }
        val bitmap = rememberArt(url, px, px)
        Box(
            modifier
                .size(QR_DP.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                    // A QR's modules stay crisp scaled up.
                    filterQuality = FilterQuality.None,
                )
            } else if (waiting) {
                LoadingIndicator(Modifier.size(48.dp))
            }
        }
    }

    companion object {
        const val TAG = "stremio_link"
        /** How a sign-in ended: [RESULT_PROFILE], [RESULT_ENTER] (open the profile now), [RESULT_SKIPPED]. */
        const val KEY_RESULT = "stremio_signed_in"
        const val RESULT_PROFILE = "profile"
        const val RESULT_ENTER = "enter"
        const val RESULT_SKIPPED = "skipped"
        private const val ARG_PROFILE = "profile"
        private const val ARG_ENTER = "enter"
        private const val ARG_SKIP = "skip"
        private const val QR_DP = 164

        fun resultOf(profileId: Long?, enter: Boolean, skipped: Boolean) =
            bundleOf(RESULT_PROFILE to (profileId ?: -1L), RESULT_ENTER to enter, RESULT_SKIPPED to skipped)

        /**
         * [enterAfter]: the profile is opened once signed in (the "Who's watching?" tap that led
         * here). [offerSkip]: a "Use without an account" button.
         */
        fun show(context: Context, profileId: Long?, enterAfter: Boolean = false, offerSkip: Boolean = false) {
            val fm = managerOf(context) ?: return
            show(fm, StremioLinkDialog().apply {
                arguments = bundleOf(ARG_PROFILE to (profileId ?: -1L), ARG_ENTER to enterAfter, ARG_SKIP to offerSkip)
            }, TAG)
        }
    }
}
