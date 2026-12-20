@file:OptIn(ExperimentalMaterial3Api::class)

package com.fahadali.lumora.ui.moods

import android.content.Context
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.core.os.bundleOf
import com.fahadali.lumora.R
import com.fahadali.lumora.data.moods.TonightPlanner
import com.fahadali.lumora.ui.lumen.LumoraPrefs
import com.fahadali.lumora.ui.m3e.components.LumoraTimePickerDialog
import com.fahadali.lumora.ui.m3e.components.rememberLumoraTimePickerState
import com.fahadali.lumora.ui.m3e.settings.M3eDialogFragment
import java.util.Calendar

/**
 * "I go to bed at…" (docs/DESIGN_IDENTITY.md "As built" G.5): the kit's M3E time picker
 * ([LumoraTimePickerDialog]: the dial and the typed input) in a dialog that survives a fold
 * (CLAUDE.md W2-D, the kit's fold rule): it is built only from its arguments ([ARG_PROFILE],
 * [ARG_CURRENT]), the time on the picker is rememberSaveable state, and it answers with the fragment
 * result [KEY_RESULT] (the card that opened it is gone after a fold; the page behind re-plans
 * Tonight from it).
 *
 * Save saves the time (LumoraPrefs.setBedtime, per profile); Default clears it (23:30, or 00:30 on
 * Friday and Saturday nights); Cancel changes nothing.
 */
class BedtimeDialog : M3eDialogFragment() {

    /** The picker on screen (for [save] / [setTimeForTest]); its time is the composition's saved state. */
    private var picker: TimePickerState? = null

    @Composable
    override fun Content() {
        val args = requireArguments()
        val start = remember { TonightPlanner.parse(args.getString(ARG_CURRENT)) ?: defaultNow() }
        val state = rememberLumoraTimePickerState(start.first, start.second)
        picker = state
        LumoraTimePickerDialog(
            state = state,
            title = stringResource(R.string.lumora_bedtime_title),
            onConfirm = { h, m -> answer(format(h, m)) },
            onDismiss = { dismiss() },
            neutralLabel = stringResource(R.string.lumora_bedtime_default),
            onNeutral = { answer(null) },
        )
    }

    /** Save, as its button: the time on the picker. */
    fun save() {
        val p = picker ?: return
        answer(format(p.hour, p.minute))
    }

    /** Default, as its button: back to tonight's default bedtime. */
    fun useDefault() = answer(null)

    /** The time a finger would have set (screen tests). */
    internal fun setTimeForTest(hour: Int, minute: Int) {
        picker?.let { it.hour = hour; it.minute = minute }
    }

    /** The time on the picker, as "HH:mm" (screen tests). */
    internal fun timeForTest(): String? = picker?.let { format(it.hour, it.minute) }

    override fun onDestroyView() {
        picker = null
        super.onDestroyView()
    }

    /** Saves [hhmm] for the profile (null: back to the default) and tells the page behind, then closes. */
    private fun answer(hhmm: String?) {
        val args = arguments ?: return
        val profileId = args.getLong(ARG_PROFILE, -1L)
        if (profileId >= 0) LumoraPrefs.setBedtime(requireContext().applicationContext, profileId, hhmm)
        result(KEY_RESULT, bundleOf(RESULT_PROFILE to profileId, RESULT_BEDTIME to hhmm))
        dismiss()
    }

    /** Tonight's default bedtime, for a picker with no time set yet. */
    private fun defaultNow(): Pair<Int, Int> {
        val c = Calendar.getInstance()
        // Before 06:00 it is still last night (TonightPlanner).
        if (c.get(Calendar.HOUR_OF_DAY) < 6) c.add(Calendar.DAY_OF_YEAR, -1)
        return TonightPlanner.defaultBedtime(c.get(Calendar.DAY_OF_WEEK))
    }

    companion object {
        const val TAG = "lumora_bedtime"

        /** The fragment result: [RESULT_PROFILE] (Long) and [RESULT_BEDTIME] ("HH:mm", or null for the default). */
        const val KEY_RESULT = "lumora_bedtime"
        const val RESULT_PROFILE = "profile"
        const val RESULT_BEDTIME = "bedtime"

        private const val ARG_PROFILE = "profile"
        private const val ARG_CURRENT = "current"

        /** "HH:mm" of [hour]:[minute]. */
        fun format(hour: Int, minute: Int): String = "%02d:%02d".format(java.util.Locale.ROOT, hour, minute)

        /**
         * Opens the picker for [profileId] at [current] ("HH:mm"; null: tonight's default). Does nothing
         * when it is already open or the activity's state is saved.
         */
        fun show(context: Context, profileId: Long, current: String?) {
            val fm = M3eDialogFragment.managerOf(context) ?: return
            val dialog = BedtimeDialog().apply {
                arguments = bundleOf(ARG_PROFILE to profileId, ARG_CURRENT to current)
            }
            M3eDialogFragment.show(fm, dialog, TAG)
        }
    }
}
