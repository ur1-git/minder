package com.minder.reminders

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.minder.reminders.alarm.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AlarmRingingScreenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun fullScreenSnoozeSchedulesAndClosesRingingScreen() {
        val store = AlarmStore(context)
        val alarm = Alarm(label = "Snooze screen test", state = AlarmState.RINGING,
            startedAt = System.currentTimeMillis())
        store.put(alarm)
        val scenario = ActivityScenario.launch<RingingActivity>(Intent(context, RingingActivity::class.java)
            .putExtra("id", alarm.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            compose.onNodeWithText("Snooze ${AlarmSettings(context).snoozeMinutes} min").performClick()
            compose.waitUntil(5000) { store.get(alarm.id)?.state == AlarmState.SCHEDULED }
            assertTrue(store.get(alarm.id)!!.triggerAt() > System.currentTimeMillis())
            compose.waitUntil(5000) { scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        } finally {
            scenario.close()
            AlarmScheduler(context).cancel(alarm)
            store.remove(alarm.id)
        }
    }

    @Test fun fullScreenMissKeepsOneTimeAlarmAndClosesRingingScreen() {
        val store = AlarmStore(context)
        val alarm = Alarm(label = "Miss screen test", state = AlarmState.RINGING,
            startedAt = System.currentTimeMillis())
        store.put(alarm)
        val scenario = ActivityScenario.launch<RingingActivity>(Intent(context, RingingActivity::class.java)
            .putExtra("id", alarm.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            compose.onNodeWithText("Miss").performScrollTo().performClick()
            compose.waitUntil(5000) { store.get(alarm.id)?.state == AlarmState.MISSED }
            assertEquals(alarm.copy(state = AlarmState.MISSED), store.get(alarm.id))
            compose.waitUntil(5000) { scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        } finally {
            scenario.close()
            AlarmScheduler(context).cancel(alarm)
            store.remove(alarm.id)
        }
    }
}
