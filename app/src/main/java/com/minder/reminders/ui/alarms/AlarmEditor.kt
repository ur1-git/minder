package com.minder.reminders.ui.alarms

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.minder.reminders.alarm.*
import java.time.LocalDateTime

/** Small screen state holder. Receivers/services remain the owners of alarm delivery.
 * Always read the latest record before editing: a receiver may have changed its state.
 */
internal class AlarmEditor(private val context: Context) {
    private val store = AlarmStore(context)
    private val scheduler = AlarmScheduler(context)
    val preferences get() = store.preferences
    var alarms by mutableStateOf(store.all())
        private set
    var message by mutableStateOf<String?>(null)

    fun reload() { alarms = store.all() }
    fun canSchedule() = scheduler.canSchedule()
    fun restore() { scheduler.restore(); reload() }

    fun add(): String {
        val alarm = Alarm()
        store.put(alarm)
        schedule(alarm)
        reload()
        trace("add", alarm)
        return alarm.id
    }

    fun updateTime(id: String, time: LocalDateTime) {
        val alarm = store.get(id) ?: return
        if (alarm.state == AlarmState.RINGING || alarm.time == time) return
        val updated = AlarmPolicy.edited(alarm, time)
        scheduler.cancel(alarm)
        store.put(updated)
        if (updated.state == AlarmState.SCHEDULED) schedule(updated)
        reload()
        trace("edit-time", updated)
    }

    fun updateSchedule(id: String, selection: AlarmSchedule) {
        val alarm = store.get(id) ?: return
        if (alarm.state == AlarmState.RINGING || selection == alarm.schedule()) return
        val updated = AlarmPolicy.withSchedule(alarm, selection)
        scheduler.cancel(alarm)
        store.put(updated)
        if (updated.state == AlarmState.SCHEDULED) schedule(updated)
        reload()
    }

    fun toggleSkip(shown: Alarm) {
        val alarm = store.get(shown.id) ?: return
        if (alarm.triggerAt() != shown.triggerAt() || alarm.skippedTime != shown.skippedTime) return
        val now = System.currentTimeMillis()
        val updated = if (shown.skippedTime == null) AlarmPolicy.skipNext(alarm, now)
            else AlarmPolicy.undoSkip(alarm, now)
        if (updated == null) return
        store.put(updated)
        scheduler.cancel(alarm)
        schedule(updated)
        reload()
    }

    fun rename(id: String, label: String) {
        val alarm = store.get(id) ?: return
        if (alarm.state == AlarmState.RINGING) return
        store.put(alarm.copy(label = label.take(AlarmPolicy.MAX_LABEL_LENGTH)))
        reload()
    }

    fun delete(id: String): Alarm? {
        val alarm = store.get(id) ?: return null
        scheduler.cancel(alarm)
        store.remove(id)
        AlarmService.refresh(context)
        reload()
        trace("delete", alarm)
        return alarm
    }

    fun undoDelete(alarm: Alarm) {
        if (store.get(alarm.id) != null) return
        // Reconcile elapsed/ringing occurrences; Undo must never replay an expired alarm.
        val restored = AlarmPolicy.restore(alarm, System.currentTimeMillis())
        store.put(restored)
        when (restored.state) {
            AlarmState.SCHEDULED -> schedule(restored)
            AlarmState.RINGING -> { scheduler.expire(restored); AlarmService.resumeIfRinging(context) }
            AlarmState.MISSED -> Unit
        }
        reload()
    }

    private fun schedule(alarm: Alarm) {
        if (!scheduler.schedule(alarm)) message = "Saved. Allow precise alarms to activate it."
    }

    private fun trace(action: String, alarm: Alarm) {
        // Keep names out of logs; IDs connect UI actions with stored records.
        Log.d("AlarmEditor", "$action id=${alarm.id} time=${alarm.time} state=${alarm.state}")
    }
}
