package com.minder.reminders

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.minder.reminders.alarm.Alarm
import com.minder.reminders.alarm.AlarmScheduler
import com.minder.reminders.alarm.AlarmStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime

class AlarmScreenTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = AlarmStore(context)
    private val originalIds = store.all().map { it.id }.toSet()
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @After fun cleanupOnlyTestAlarms() {
        store.all().filterNot { it.id in originalIds }.forEach {
            AlarmScheduler(context).cancel(it)
            store.remove(it.id)
        }
    }

    @Test fun addPersistsAlarmAndFocusesItsEditableCard() {
        compose.onNodeWithTag("add-alarm").performClick()
        compose.waitForIdle()
        val created = store.all().filterNot { it.id in originalIds }
        assertEquals(1, created.size)
        val id = created.single().id
        compose.onNodeWithTag("alarm-card-$id").assertIsSelected()
        compose.onNodeWithTag("label-$id").assertIsEnabled().performClick()
        compose.onNodeWithTag("label-$id").performTextInput("UI test")
        compose.onNodeWithTag("label-$id").performImeAction()
        compose.waitForIdle()
        assertEquals("UI test", store.get(id)?.label)
    }
    @Test fun settingsSaveSnoozeDurationAndReopenWithSavedChoice() {
        val settings = com.minder.reminders.alarm.AlarmSettings(context)
        val original = settings.snoozeMinutes
        try {
            compose.onNodeWithTag("settings").performClick()
            compose.onNodeWithContentDescription("15 minute snooze").performClick()
            compose.onNodeWithText("Done").performClick()
            assertEquals(15, settings.snoozeMinutes)
            compose.onNodeWithTag("settings").performClick()
            compose.onNodeWithContentDescription("15 minute snooze").assertIsSelected()
            compose.onNodeWithText("Done").performClick()
        } finally { settings.snoozeMinutes = original }
    }

    @Test fun swipeDeleteUndoRestoresSameAlarmAndSchedule() {
        compose.onNodeWithTag("add-alarm").performClick()
        compose.waitForIdle()
        val alarm = store.all().single { it.id !in originalIds }
        compose.onNodeWithTag("label-${alarm.id}").performClick().performTextInput("Undo me")
        compose.onNodeWithTag("label-${alarm.id}").performImeAction()
        val saved = store.get(alarm.id)!!
        compose.onNodeWithTag("alarm-card-${alarm.id}").performTouchInput {
            swipe(androidx.compose.ui.geometry.Offset(width * .85f, 20f), androidx.compose.ui.geometry.Offset(width * .15f, 20f), 500)
        }
        compose.waitForIdle()
        assertEquals(null, store.get(alarm.id))
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(saved, store.get(alarm.id))
        compose.onNodeWithTag("alarm-card-${alarm.id}").assertIsSelected().assertIsDisplayed()
    }

    @Test fun skipButtonSavesTheNextDailyOccurrenceAndUndoRestoresTheOriginal() {
        val alarm = Alarm(time = LocalDateTime.now().plusHours(1), repeatDays = DayOfWeek.entries.toSet())
        compose.runOnIdle { store.put(alarm) }
        val button = compose.onNodeWithTag("skip-${alarm.id}")
        button.performClick()
        compose.runOnIdle {
            assertEquals(alarm.copy(time = alarm.time.plusDays(1), skippedTime = alarm.time), store.get(alarm.id))
        }
        button.performClick()
        compose.runOnIdle { assertEquals(alarm, store.get(alarm.id)) }
    }

}
