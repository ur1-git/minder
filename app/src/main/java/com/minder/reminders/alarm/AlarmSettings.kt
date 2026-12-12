package com.minder.reminders.alarm

import android.content.Context

/** Available before unlock, just like alarm records. */
class AlarmSettings(context: Context) {
    private val preferences = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("alarm_settings", Context.MODE_PRIVATE)
    var snoozeMinutes: Int
        get() = preferences.getInt("snooze_minutes", 10).takeIf { it in SNOOZE_OPTIONS } ?: 10
        set(value) { require(value in SNOOZE_OPTIONS); preferences.edit().putInt("snooze_minutes", value).apply() }
    var progressiveAlarms: Boolean
        get() = preferences.getBoolean("progressive_alarms", false)
        set(value) { preferences.edit().putBoolean("progressive_alarms", value).apply() }
    var vibrate: Boolean
        get() = preferences.getBoolean("vibrate", true)
        set(value) { preferences.edit().putBoolean("vibrate", value).apply() }
    companion object { val SNOOZE_OPTIONS = listOf(5, 10, 15, 30) }
}
