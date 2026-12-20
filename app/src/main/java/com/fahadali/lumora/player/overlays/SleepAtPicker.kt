package com.fahadali.lumora.player.overlays

import android.os.Bundle
import androidx.fragment.app.FragmentManager
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.m3e.components.TimePickerDialogFragment

/**
 * Sleep timer › At a time… (W2-PLAYER-OVERLAYS): the kit's fold-safe M3E time picker
 * ([TimePickerDialogFragment]: dial or typed, 12 / 24 hours as the phone says), built only from its
 * arguments and answering on [REQUEST] as a fragment result, so a fold mid-pick keeps the picker
 * and its time, and the recreated player hears the answer.
 */
object SleepAtPicker {
    const val REQUEST = "player_sleep_at"
    const val TAG = "player_sleep_at_picker"

    /** Opens it at [hour]:[minute] (once: a second tap while it's up does nothing). */
    fun show(fm: FragmentManager, hour: Int, minute: Int) {
        if (fm.isStateSaved) return
        TimePickerDialogFragment.show(
            fm,
            TimePickerDialogFragment.newInstance(REQUEST, hour, minute, titleRes = R.string.sleep_timer),
            TAG,
        )
    }

    /** The time Saved in [result] (hour 0..23, minute); null for any other answer. */
    fun picked(result: Bundle): Pair<Int, Int>? {
        if (result.getString(TimePickerDialogFragment.KEY_ACTION) != TimePickerDialogFragment.ACTION_SAVE) return null
        return result.getInt(TimePickerDialogFragment.KEY_HOUR) to result.getInt(TimePickerDialogFragment.KEY_MINUTE)
    }
}
