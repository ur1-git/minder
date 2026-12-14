package com.minder.reminders

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.minder.reminders.alarm.Alarm
import com.minder.reminders.alarm.AlarmPolicy
import com.minder.reminders.ui.theme.MinderTheme
import com.minder.reminders.ui.alarms.AlarmCard
import com.minder.reminders.ui.alarms.NumberWheel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AlarmWheelTest {
    @get:Rule val compose = createComposeRule()
    private var committed = 0
    private var rowPx = 0f

    private fun wheel(initial: Int, modulus: Int = 24) {
        committed = initial
        compose.setContent {
            var value by remember { mutableIntStateOf(initial) }
            rowPx = with(LocalDensity.current) { 56.dp.toPx() }
            MinderTheme {
                NumberWheel(value, "Hour", "test", modulus = modulus,
                    onValue = { value = it; committed = it })
            }
        }
    }

    private fun drag(rows: Float) {
        compose.onNodeWithTag("wheel-test").performTouchInput {
            val start = Offset(center.x, if (rows > 0) height * 0.8f else height * 0.2f)
            swipe(start, start + Offset(0f, -rowPx * rows), durationMillis = 500)
        }
        compose.waitForIdle()
    }

    @Test fun neighborsAppearOnlyDuringDragAndDisappearAfterSettling() {
        wheel(10)
        compose.onAllNodesWithText("09", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("wheel-test").performTouchInput {
            down(center)
            moveBy(Offset(0f, -rowPx * 0.6f))
        }
        compose.waitForIdle()
        compose.onAllNodesWithText("09", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithTag("wheel-test").performTouchInput { up() }
        compose.waitForIdle()
        compose.onAllNodesWithText("09", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun upwardDragCyclesFrom23ThroughMidnightTo1WithoutChangingOtherFields() {
        wheel(23)
        drag(1f)
        compose.runOnIdle { assertEquals(0, committed) }
        drag(1f)
        compose.runOnIdle { assertEquals(1, committed) }
    }

    @Test fun downwardDragWrapsFrom1ThroughMidnightTo23() {
        wheel(1)
        drag(-1f)
        compose.runOnIdle { assertEquals(0, committed) }
        drag(-1f)
        compose.runOnIdle { assertEquals(23, committed) }
    }

    @Test fun multiRowDragAccumulatesEveryStep() {
        wheel(10)
        drag(2f)
        compose.runOnIdle { assertEquals(12, committed) }
    }

    @Test fun minutesWrapIndependently() {
        wheel(59, 60)
        drag(1f)
        compose.runOnIdle { assertEquals(0, committed) }
    }
    @Test fun rapidConsecutivePartialDragsAlwaysResolveAndRemainEditable() {
        wheel(10)
        repeat(12) {
            drag(0.6f)
            compose.onAllNodesWithText("${String.format("%02d", (committed + 23) % 24)}", useUnmergedTree = true).assertCountEquals(0)
        }
        compose.runOnIdle { assertEquals(22, committed) }
    }

    @Test fun cancelledDragRestoresValueAndNextGestureStillWorks() {
        wheel(10)
        compose.onNodeWithTag("wheel-test").performTouchInput {
            down(center)
            moveBy(Offset(0f, -rowPx * 0.7f))
            cancel()
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(10, committed) }
        compose.onAllNodesWithText("09", useUnmergedTree = true).assertCountEquals(0)
        drag(1f)
        compose.runOnIdle { assertEquals(11, committed) }
    }

    @Test fun enabledChangeMidGestureCannotStrandWheelBetweenValues() {
        var setEnabled: (Boolean) -> Unit = {}
        compose.setContent {
            var enabled by remember { mutableStateOf(true) }
            var value by remember { mutableIntStateOf(10) }
            rowPx = with(LocalDensity.current) { 56.dp.toPx() }
            SideEffect { setEnabled = { enabled = it } }
            MinderTheme {
                NumberWheel(value, "Hour", "test", enabled = enabled, modulus = 24,
                    onValue = { value = it; committed = it })
            }
        }
        compose.onNodeWithTag("wheel-test").performTouchInput {
            down(center)
            moveBy(Offset(0f, -rowPx * 0.7f))
        }
        compose.runOnIdle { setEnabled(false) }
        compose.onNodeWithTag("wheel-test").performTouchInput { up() }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(11, committed); setEnabled(true) }
        compose.waitForIdle()
        compose.onAllNodesWithText("10", useUnmergedTree = true).assertCountEquals(0)
        drag(1f)
        compose.runOnIdle { assertEquals(12, committed) }
    }

    @Test fun inlineLongNameSavesWithDoneAndOnFocusLoss() {
        val longName = "A long alarm name that wraps onto two lines and scrolls inside the editor without leaving the card"
        var saved = ""
        compose.setContent {
            var name by remember { mutableStateOf("") }
            MinderTheme {
                AlarmCard(com.minder.reminders.alarm.Alarm(id = "label", label = name),
                    onTime = {}, onLabel = { saved = it; name = it }, onDelete = {}, onOpen = {})
            }
        }
        compose.onNodeWithTag("label-label").performClick().performTextInput(longName)
        compose.onNodeWithTag("label-label").performImeAction()
        compose.runOnIdle { assertEquals(longName, saved) }
        compose.onNodeWithTag("label-label").performClick().performTextReplacement("Save on blur")
        compose.onNodeWithTag("schedule-label").performClick()
        compose.runOnIdle { assertEquals("Save on blur", saved) }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("label-label").assertTextContains("Save on blur")
    }

    @Test fun weeklyDialogSavesOnlySelectedDays() {
        var selected: com.minder.reminders.alarm.AlarmSchedule? = null
        compose.setContent {
            MinderTheme {
                AlarmCard(com.minder.reminders.alarm.Alarm(id = "repeat"), onTime = {}, onLabel = {},
                    onDelete = {}, onOpen = {}, onSchedule = { selected = it })
            }
        }
        compose.onNodeWithTag("repeat-repeat").performClick()
        compose.onNodeWithTag("schedule-type").performClick()
        compose.onNodeWithTag("type-WEEKLY").performClick()
        compose.onNodeWithTag("save-schedule").assertIsNotEnabled()
        compose.onNodeWithTag("repeat-day-1").performScrollTo().performClick()
        compose.onNodeWithTag("repeat-day-5").performScrollTo().performClick()
        compose.onNodeWithTag("save-schedule").performClick()
        compose.runOnIdle { assertEquals(setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.FRIDAY), selected?.weekDays) }
    }

    @Test fun yearlyDialogSelectsSeveralAnnualDatesAndCancelDoesNotSave() {
        var selection: com.minder.reminders.alarm.AlarmSchedule? = null
        compose.setContent {
            MinderTheme {
                AlarmCard(com.minder.reminders.alarm.Alarm(id = "year"), onTime = {}, onLabel = {},
                    onDelete = {}, onOpen = {}, onSchedule = { selection = it })
            }
        }
        compose.onNodeWithTag("schedule-year").performClick()
        compose.onNodeWithTag("schedule-type").performClick()
        compose.onNodeWithTag("type-YEARLY").performClick()
        compose.onNodeWithTag("year-month-2").performScrollTo().performClick()
        compose.onNodeWithTag("schedule-day-29").performScrollTo()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("29", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(1, layout.lineCount)
        assertEquals("Day text was clipped inside ${layout.size}", false, layout.didOverflowWidth)
        compose.onNodeWithTag("schedule-day-29").performClick()
        compose.onNodeWithTag("year-month-12").performScrollTo().performClick()
        compose.onNodeWithTag("schedule-day-25").performScrollTo().performClick()
        compose.onNodeWithTag("save-schedule").performClick()
        compose.runOnIdle { assertEquals(setOf(java.time.MonthDay.of(2, 29), java.time.MonthDay.of(12, 25)), selection?.yearDays) }
        selection = null
        compose.onNodeWithTag("schedule-year").performClick()
        compose.onNodeWithTag("schedule-type").performClick()
        compose.onNodeWithTag("type-MONTHLY").performClick()
        compose.onNodeWithTag("schedule-day-31").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(null, selection) }
    }

    @Test fun rightSwipeSkipsRepeatingAlarmAndButtonUndoesSkip() {
        var deleted = false
        val original = Alarm(id = "right", repeatDays = java.time.DayOfWeek.entries.toSet())
        compose.setContent {
            var alarm by remember { mutableStateOf(original) }
            MinderTheme {
                AlarmCard(alarm, onTime = {}, onLabel = {}, onDelete = { deleted = true }, onOpen = {},
                    onSkip = {
                        val now = original.triggerAt() - 1
                        alarm = AlarmPolicy.skipNext(alarm, now) ?: AlarmPolicy.undoSkip(alarm, now)!!
                    })
            }
        }
        compose.onNodeWithTag("alarm-card-right").performTouchInput {
            swipe(Offset(width * .15f, 20f), Offset(width * .85f, 20f), 500)
        }
        compose.onNodeWithText("Alarm settings").assertDoesNotExist()
        compose.onNodeWithText("Skipped", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("skip-right").assertTextEquals("Undo skip")
        compose.onNodeWithTag("skip-right").performClick()
        compose.onNodeWithText("Skipped", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("skip-right").assertTextEquals("Skip")
        compose.runOnIdle { assertEquals(false, deleted) }
    }

    @Test fun rightSwipeDoesNothingForOnceButScheduleStillOpens() {
        compose.setContent {
            MinderTheme {
                AlarmCard(Alarm(id = "once"), onTime = {}, onLabel = {}, onDelete = {}, onOpen = {},
                    onSkip = { error("A one-time alarm cannot be skipped") })
            }
        }
        compose.onNodeWithTag("alarm-card-once").performTouchInput {
            swipe(Offset(width * .15f, 20f), Offset(width * .85f, 20f), 500)
        }
        compose.onNodeWithTag("skip-once").assertDoesNotExist()
        compose.onNodeWithText("Alarm settings").assertDoesNotExist()
        compose.onNodeWithTag("schedule-once").performClick()
        compose.onNodeWithTag("choose-date").performClick()
        compose.onNodeWithText("OK").assertIsDisplayed()
    }

    @Test fun swipeDeleteMovesCardAwayAndCommitsDeletion() {
        var deleted = false
        val alarm = com.minder.reminders.alarm.Alarm(id = "swipe-test")
        compose.setContent {
            MinderTheme {
                AlarmCard(alarm, onTime = {}, onLabel = {}, onDelete = { deleted = true }, onOpen = {})
            }
        }
        compose.onNodeWithTag("alarm-card-swipe-test").performTouchInput {
            val start = Offset(width * 0.85f, 30f)
            swipe(start, Offset(width * 0.15f, 30f), 500)
        }
        compose.waitForIdle()
        compose.runOnIdle { org.junit.Assert.assertTrue(deleted) }
    }

    @Test fun shortSwipeReturnsCardWithoutDeleting() {
        var deleted = false
        val alarm = com.minder.reminders.alarm.Alarm(id = "swipe-test")
        compose.setContent {
            MinderTheme {
                AlarmCard(alarm, onTime = {}, onLabel = {}, onDelete = { deleted = true }, onOpen = {})
            }
        }
        compose.onNodeWithTag("alarm-card-swipe-test").performTouchInput {
            val start = Offset(width * 0.8f, 30f)
            swipe(start, Offset(width * 0.65f, 30f), 500)
        }
        compose.waitForIdle()
        compose.runOnIdle { org.junit.Assert.assertFalse(deleted) }
    }
}
