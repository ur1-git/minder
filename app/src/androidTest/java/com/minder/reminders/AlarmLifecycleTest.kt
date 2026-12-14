package com.minder.reminders

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.minder.reminders.alarm.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
class AlarmLifecycleTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = AlarmStore(context)
    private val created = mutableListOf<Alarm>()

    private fun save(alarm: Alarm): Alarm {
        created.add(alarm)
        store.put(alarm)
        return alarm
    }

    @After fun cleanup() {
        created.forEach { AlarmScheduler(context).cancel(it); store.remove(it.id) }
    }

    @Test fun alarmSurvivesStoreRecreationInDeviceProtectedStorage() {
        val alarm = save(Alarm(label = "Tea ☕", time = LocalDateTime.now().plusHours(1)))
        assertEquals(alarm, AlarmStore(context.createDeviceProtectedStorageContext()).get(alarm.id))
    }

    @Test fun staleDeliveryAfterEditCannotStartRinging() {
        val alarm = save(Alarm(time = LocalDateTime.now().plusMinutes(10)))
        store.put(alarm.copy(time = alarm.time.plusMinutes(5)))
        AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.FIRE)
            .putExtra("id", alarm.id).putExtra("trigger", alarm.triggerAt()))
        assertEquals(AlarmState.SCHEDULED, store.get(alarm.id)?.state)
        assertEquals(alarm.time.plusMinutes(5), store.get(alarm.id)?.time)
    }

    @Test fun skippedOccurrenceSurvivesStorageAndItsOldBroadcastDoesNotRing() {
        val alarm = Alarm(time = LocalDateTime.now().plusMinutes(10),
            repeatDays = java.time.DayOfWeek.entries.toSet())
        val skipped = save(AlarmPolicy.skipNext(alarm, alarm.triggerAt() - 1)!!)
        AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.FIRE)
            .putExtra("id", alarm.id).putExtra("trigger", alarm.triggerAt()))
        assertEquals(skipped, AlarmStore(context).get(alarm.id))
    }

    @Test fun dismissRemovesOnlyItsOwnAlarm() {
        val first = save(Alarm(time = LocalDateTime.now().plusMinutes(10)))
        val second = save(Alarm(time = LocalDateTime.now().plusMinutes(20)))
        AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.DISMISS).putExtra("id", first.id))
        assertNull(store.get(first.id))
        assertEquals(second, store.get(second.id))
    }

    @Test fun expirationMarksUnansweredAlarmMissed() {
        val alarm = save(Alarm(time = LocalDateTime.now().minusMinutes(10), state = AlarmState.RINGING,
            startedAt = System.currentTimeMillis() - AlarmPolicy.RING_DURATION - 1000))
        AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.EXPIRE).putExtra("id", alarm.id))
        assertEquals(AlarmState.MISSED, store.get(alarm.id)?.state)
    }

    @Test fun staleExpirationDoesNotEndAnotherOccurrence() {
        val alarm = save(Alarm(state = AlarmState.RINGING, startedAt = System.currentTimeMillis()))
        AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.EXPIRE).putExtra("id", alarm.id))
        assertEquals(AlarmState.RINGING, store.get(alarm.id)?.state)
    }

    @Test fun deliveryAfterDeletionDoesNotRecreateAlarm() {
        val alarm = save(Alarm())
        store.remove(alarm.id)
        AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.FIRE)
            .putExtra("id", alarm.id).putExtra("trigger", alarm.triggerAt()))
        assertNull(store.get(alarm.id))
    }
    @Test fun repeatFieldsSurvivePersistenceAndDismissSchedulesNextOccurrence() {
        val alarm = save(Alarm(time = LocalDateTime.now().minusMinutes(1), state = AlarmState.RINGING,
            startedAt = System.currentTimeMillis(), repeatDays = java.time.DayOfWeek.entries.toSet()))
        assertEquals(alarm, AlarmStore(context).get(alarm.id))
        AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.DISMISS).putExtra("id", alarm.id))
        val next = store.get(alarm.id)!!
        assertEquals(AlarmState.SCHEDULED, next.state)
        assertEquals(alarm.repeatTime, next.time.toLocalTime())
        assertTrue(next.triggerAt() > System.currentTimeMillis())
    }

    @Test fun snoozeKeepsAlarmAndRepeatTimeButRejectsStaleNotificationActions() {
        val alarm = save(Alarm(time = LocalDateTime.now(), state = AlarmState.RINGING,
            startedAt = System.currentTimeMillis(), repeatDays = java.time.DayOfWeek.entries.toSet()))
        val before = System.currentTimeMillis()
        AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.SNOOZE)
            .putExtra("id", alarm.id).putExtra("trigger", alarm.triggerAt()))
        val snoozed = store.get(alarm.id)!!
        assertEquals(AlarmState.SCHEDULED, snoozed.state)
        assertEquals(alarm.repeatTime, snoozed.repeatTime)
        assertTrue(snoozed.triggerAt() >= before + AlarmSettings(context).snoozeMinutes * 60_000L)
        AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.DISMISS)
            .putExtra("id", alarm.id).putExtra("trigger", alarm.triggerAt()))
        assertEquals(snoozed, store.get(alarm.id))
    }

    @Test fun repeatExpirationAdvancesInsteadOfLeavingAlarmMissed() {
        val alarm = save(Alarm(time = LocalDateTime.now().minusMinutes(10), state = AlarmState.RINGING,
            startedAt = System.currentTimeMillis() - AlarmPolicy.RING_DURATION - 1000,
            repeatDays = java.time.DayOfWeek.entries.toSet()))
        AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.EXPIRE).putExtra("id", alarm.id))
        assertEquals(AlarmState.SCHEDULED, store.get(alarm.id)?.state)
        assertTrue(store.get(alarm.id)!!.triggerAt() > System.currentTimeMillis())
    }

    @Test fun missRejectsStaleActionsAndAdvancesRepeatingAlarm() {
        val alarm = save(Alarm(time = LocalDateTime.now().minusMinutes(1), state = AlarmState.RINGING,
            startedAt = System.currentTimeMillis(), repeatDays = java.time.DayOfWeek.entries.toSet()))
        val miss = Intent().setAction(AlarmScheduler.MISS).putExtra("id", alarm.id)
        val receiver = AlarmReceiver()
        receiver.onReceive(context, miss.putExtra("trigger", alarm.triggerAt() - 60_000L))
        assertEquals(alarm, store.get(alarm.id))
        receiver.onReceive(context, miss.putExtra("trigger", alarm.triggerAt()))
        val next = store.get(alarm.id)!!
        assertEquals(AlarmState.SCHEDULED, next.state)
        assertEquals(alarm.repeatTime, next.time.toLocalTime())
        assertTrue(next.triggerAt() > System.currentTimeMillis())
        receiver.onReceive(context, miss.putExtra("trigger", next.triggerAt()))
        assertEquals(next, store.get(alarm.id))
    }

    @Test fun monthlyAndYearlyPersistAndAdvanceAfterDismissal() {
        val time = LocalDateTime.now().minusMinutes(1)
        for (alarm in listOf(
            Alarm(time = time, state = AlarmState.RINGING, startedAt = System.currentTimeMillis(),
                scheduleType = ScheduleType.MONTHLY, monthDays = setOf(1, 15, 31)),
            Alarm(time = time, state = AlarmState.RINGING, startedAt = System.currentTimeMillis(),
                scheduleType = ScheduleType.YEARLY, yearDays = setOf(java.time.MonthDay.of(2, 29), java.time.MonthDay.of(12, 25))))) {
            save(alarm)
            assertEquals(alarm, AlarmStore(context).get(alarm.id))
            AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.DISMISS).putExtra("id", alarm.id))
            val next = store.get(alarm.id)!!
            assertEquals(AlarmState.SCHEDULED, next.state)
            assertEquals(alarm.scheduleType, next.scheduleType)
            assertEquals(alarm.monthDays, next.monthDays)
            assertEquals(alarm.yearDays, next.yearDays)
            assertTrue(next.triggerAt() > System.currentTimeMillis())
        }
    }

    @Test fun legacyRecordsWithoutScheduleTypeLoadAsOnceOrWeekly() {
        val storage = context.createDeviceProtectedStorageContext()
        val isolatedContext = object : android.content.ContextWrapper(context) {
            override fun createDeviceProtectedStorageContext(): android.content.Context = this
            override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences =
                storage.getSharedPreferences("migration_test", mode)
        }
        try {
            val isolated = AlarmStore(isolatedContext)
            val once = Alarm()
            val weekly = Alarm(repeatDays = setOf(java.time.DayOfWeek.MONDAY))
            isolated.put(once); isolated.put(weekly)
            val data = org.json.JSONArray(isolated.preferences.getString("items", "[]"))
            for (index in 0 until data.length()) {
                data.getJSONObject(index).apply { remove("scheduleType"); remove("monthDays"); remove("yearDays") }
            }
            isolated.preferences.edit().putString("items", data.toString()).commit()
            assertEquals(once, isolated.get(once.id))
            assertEquals(weekly, isolated.get(weekly.id))
        } finally { storage.deleteSharedPreferences("migration_test") }
    }

    @Test fun realScheduledAlarmPostsNotificationAndPlaysAudio() {
        val alarm = save(Alarm(label = "Delivery test", time = LocalDateTime.now().plusSeconds(3)))
        assertTrue(AlarmScheduler(context).schedule(alarm))
        val deadline = android.os.SystemClock.elapsedRealtime() + 12000
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        val audio = context.getSystemService(android.media.AudioManager::class.java)
        var delivered = false
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            val notification = manager.activeNotifications.any { it.id == AlarmService.notificationId(alarm.id) }
            val playing = audio.activePlaybackConfigurations.any {
                it.audioAttributes.usage == android.media.AudioAttributes.USAGE_ALARM
            }
            if (notification && playing) { delivered = true; break }
            android.os.SystemClock.sleep(100)
        }
        try {
            assertEquals(AlarmState.RINGING, store.get(alarm.id)?.state)
            assertTrue("An actual system alarm must post a notification and play alarm audio", delivered)
            android.os.SystemClock.sleep(3000)
            assertTrue("Alarm audio must continue until a ringing action", audio.activePlaybackConfigurations.any {
                it.audioAttributes.usage == android.media.AudioAttributes.USAGE_ALARM
            })
            val id = AlarmService.notificationId(alarm.id)
            val notification = manager.activeNotifications.first { it.id == id }.notification
            notification.actions.single { it.title == "Miss" }.actionIntent.send()
            val missDeadline = android.os.SystemClock.elapsedRealtime() + 5000
            while (android.os.SystemClock.elapsedRealtime() < missDeadline &&
                (store.get(alarm.id)?.state != AlarmState.MISSED || manager.activeNotifications.any { it.id == id })) {
                android.os.SystemClock.sleep(100)
            }
            assertEquals(AlarmState.MISSED, store.get(alarm.id)?.state)
            assertFalse(manager.activeNotifications.any { it.id == id })
        } finally {
            AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.DISMISS).putExtra("id", alarm.id))
        }
    }
    @Test fun reopeningRecoversRingingAfterServiceStopped() {
        val alarm = save(Alarm(label = "Recovery test", state = AlarmState.RINGING,
            startedAt = System.currentTimeMillis()))
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        try {
            val deadline = android.os.SystemClock.elapsedRealtime() + 8000
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            while (android.os.SystemClock.elapsedRealtime() < deadline &&
                manager.activeNotifications.none { it.id == AlarmService.notificationId(alarm.id) }) {
                android.os.SystemClock.sleep(100)
            }
            assertTrue("Opening the app must recover an interrupted ringing service",
                manager.activeNotifications.any { it.id == AlarmService.notificationId(alarm.id) })
        } finally {
            AlarmReceiver().onReceive(context, Intent().setAction(AlarmScheduler.DISMISS).putExtra("id", alarm.id))
            scenario.close()
        }
    }
}
