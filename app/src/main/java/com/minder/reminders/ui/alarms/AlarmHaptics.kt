package com.minder.reminders.ui.alarms

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/** Uses the system's touch-feedback preference; no vibration permission or custom waveform. */
internal class AlarmHaptics(private val view: View) {
    fun tick() { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    fun action() { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
    fun confirm() { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
}

@Composable
internal fun rememberAlarmHaptics(): AlarmHaptics {
    val view = LocalView.current
    return remember(view) { AlarmHaptics(view) }
}
