package com.minder.reminders.alarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime

/** Device-protected storage lets the boot receiver restore alarms before the first unlock. */
class AlarmStore(context: Context) {
    val preferences = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("alarms", Context.MODE_PRIVATE)

    fun all(): List<Alarm> = synchronized(lock) {
        val data = JSONArray(preferences.getString("items", "[]"))
        List(data.length()) { index ->
            val item = data.getJSONObject(index)
            Alarm(item.getString("id"), item.getString("label"),
                LocalDateTime.parse(item.getString("time")),
                AlarmState.valueOf(item.getString("state")), item.optLong("startedAt"),
                item.optString("repeatDays", "").split(",").filter { it.isNotBlank() }
                    .map { java.time.DayOfWeek.of(it.toInt()) }.toSet(),
                java.time.LocalTime.parse(item.optString("repeatTime", LocalDateTime.parse(item.getString("time")).toLocalTime().toString())),
                item.optLong("snoozedUntil"),
                ScheduleType.valueOf(item.optString("scheduleType",
                    if (item.optString("repeatDays", "").isBlank()) "ONCE" else "WEEKLY")),
                item.optString("monthDays", "").split(",").filter { it.isNotBlank() }.map { it.toInt() }.toSet(),
                item.optString("yearDays", "").split(",").filter { it.isNotBlank() }.map { java.time.MonthDay.parse(it) }.toSet(),
                item.optString("skippedTime", "").takeIf { it.isNotBlank() }?.let(LocalDateTime::parse))
        }.sortedBy { it.time }
    }

    fun get(id: String) = all().find { it.id == id }

    fun put(alarm: Alarm) = synchronized(lock) {
        save(all().filterNot { it.id == alarm.id } + alarm)
    }

    fun remove(id: String) = synchronized(lock) { save(all().filterNot { it.id == id }) }

    private fun save(alarms: List<Alarm>) {
        val data = JSONArray()
        alarms.forEach { alarm ->
            data.put(JSONObject().put("id", alarm.id).put("label", alarm.label)
                .put("time", alarm.time.toString()).put("state", alarm.state.name)
                .put("startedAt", alarm.startedAt)
                .put("repeatDays", alarm.repeatDays.sortedBy { it.value }.joinToString(",") { it.value.toString() })
                .put("repeatTime", alarm.repeatTime.toString()).put("snoozedUntil", alarm.snoozedUntil)
                .put("scheduleType", alarm.scheduleType.name)
                .put("monthDays", alarm.monthDays.sorted().joinToString(","))
                .put("yearDays", alarm.yearDays.sorted().joinToString(","))
                .put("skippedTime", alarm.skippedTime?.toString()))
        }
        // Commit before handing work to Android, including during a boot broadcast.
        check(preferences.edit().putString("items", data.toString()).commit()) { "Could not save alarms" }
    }

    companion object { private val lock = Any() }
}
