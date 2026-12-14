package com.minder.reminders.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = AlarmStore(context)
        val scheduler = AlarmScheduler(context)
        val id = intent.getStringExtra("id") ?: return
        val alarm = store.get(id) ?: return
        if (intent.action in setOf(AlarmScheduler.SNOOZE, AlarmScheduler.DISMISS) &&
            intent.hasExtra("trigger") && intent.getLongExtra("trigger", -1) != alarm.triggerAt()) return
        when (intent.action) {
            AlarmScheduler.FIRE -> {
                // Ignore already delivered, cancelled, or stale alarms following an edit.
                if (alarm.state != AlarmState.SCHEDULED || alarm.triggerAt() != intent.getLongExtra("trigger", -1)) return
                val now = System.currentTimeMillis()
                if (now < alarm.triggerAt()) { scheduler.schedule(alarm); return }
                if (now - alarm.triggerAt() >= AlarmPolicy.RING_DURATION) {
                    scheduler.finishOccurrence(alarm, now); return
                }
                val ringing = alarm.copy(state = AlarmState.RINGING, startedAt = now, skippedTime = null)
                store.put(ringing)
                scheduler.expire(ringing)
                ContextCompat.startForegroundService(context, Intent(context, AlarmService::class.java))
            }
            AlarmScheduler.EXPIRE -> {
                if (alarm.state != AlarmState.RINGING) return
                // An old expiration must not end a newly rescheduled occurrence.
                if (System.currentTimeMillis() < alarm.startedAt + AlarmPolicy.RING_DURATION) return
                scheduler.finishOccurrence(alarm)
                AlarmService.refresh(context)
            }
            AlarmScheduler.SNOOZE -> {
                if (alarm.state != AlarmState.RINGING || !scheduler.canSchedule()) return
                val snoozed = AlarmPolicy.snoozed(alarm, AlarmSettings(context).snoozeMinutes, System.currentTimeMillis())
                // Do not stop the current occurrence until Android accepts its replacement.
                if (!scheduler.schedule(snoozed)) return
                store.put(snoozed)
                scheduler.stopRinging(alarm)
                AlarmService.refresh(context)
            }
            AlarmScheduler.DISMISS -> {
                scheduler.finishOccurrence(alarm, dismissed = true)
                AlarmService.refresh(context)
            }
            AlarmScheduler.MISS -> {
                if (alarm.state != AlarmState.RINGING || alarm.triggerAt() != intent.getLongExtra("trigger", -1L)) return
                scheduler.finishOccurrence(alarm)
                AlarmService.refresh(context)
            }
        }
    }
}

class RestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf(Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED")) {
            AlarmScheduler(context).restore(intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED)
            if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
                AlarmService.refresh(context)
            }
        }
    }
}
