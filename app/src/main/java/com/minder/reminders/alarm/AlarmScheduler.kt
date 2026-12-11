package com.minder.reminders.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.minder.reminders.MainActivity

class AlarmScheduler(private val context: Context) {
    private val manager = context.getSystemService(AlarmManager::class.java)
    fun canSchedule() = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()

    private fun operation(alarm: Alarm, action: String): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, AlarmReceiver::class.java).setAction(action)
            .setData(Uri.parse("minder://$action/${alarm.id}"))
            .putExtra("id", alarm.id).putExtra("trigger", alarm.triggerAt()),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun schedule(alarm: Alarm): Boolean {
        if (!canSchedule()) return false
        val show = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(alarm.triggerAt(), show), operation(alarm, FIRE))
            true
        } catch (_: SecurityException) { false }
    }

    fun expire(alarm: Alarm) {
        if (canSchedule()) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                alarm.startedAt + AlarmPolicy.RING_DURATION, operation(alarm, EXPIRE))
        }
    }

    fun cancel(alarm: Alarm) {
        manager.cancel(operation(alarm, FIRE))
        stopRinging(alarm)
    }

    fun stopRinging(alarm: Alarm) {
        manager.cancel(operation(alarm, EXPIRE))
        context.getSystemService(android.app.NotificationManager::class.java).cancel(AlarmService.notificationId(alarm.id))
    }

    /** Finish one occurrence without deleting a weekly alarm. */
    fun finishOccurrence(alarm: Alarm, now: Long = System.currentTimeMillis(), dismissed: Boolean = false) {
        val store = AlarmStore(context)
        cancel(alarm)
        val next = AlarmPolicy.nextRepeat(alarm, now)
        if (next != null) { store.put(next); schedule(next) }
        else if (dismissed) store.remove(alarm.id)
        else store.put(alarm.copy(state = AlarmState.MISSED))
    }

    fun restore(afterBoot: Boolean = false) {
        val store = AlarmStore(context)
        val now = System.currentTimeMillis()
        store.all().forEach { original ->
            val alarm = AlarmPolicy.restore(original, now, afterBoot)
            if (alarm != original) store.put(alarm)
            when (alarm.state) {
                AlarmState.SCHEDULED -> schedule(alarm)
                AlarmState.RINGING -> expire(alarm)
                AlarmState.MISSED -> cancel(alarm)
            }
        }
    }

    companion object {
        const val FIRE = "com.minder.reminders.FIRE"
        const val EXPIRE = "com.minder.reminders.EXPIRE"
        const val SNOOZE = "com.minder.reminders.SNOOZE"
        const val DISMISS = "com.minder.reminders.DISMISS"
        const val MISS = "com.minder.reminders.MISS"
    }
}
