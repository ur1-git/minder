package com.minder.reminders

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import java.io.File
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.minder.reminders.alarm.Alarm
import com.minder.reminders.ui.alarms.AlarmCarousel
import com.minder.reminders.ui.theme.MinderTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDateTime

/** Isolated UI fixtures never modify the phone's saved alarms. */
class AlarmCarouselTest {
    @get:Rule val compose = createComposeRule()
    private val time = LocalDateTime.of(2030, 1, 1, 10, 0)
    private var changes = 0
    private lateinit var removeForTest: (String) -> Unit

    private fun show(count: Int = 3, missed: Int = 0) {
        compose.setContent {
            var alarms by remember { mutableStateOf(List(count) { Alarm(id = "card-$it", time = time.plusHours(it.toLong()), state = if (it < missed) com.minder.reminders.alarm.AlarmState.MISSED else com.minder.reminders.alarm.AlarmState.SCHEDULED) }) }
            var requested by remember { mutableStateOf<String?>(null) }
            SideEffect { removeForTest = { id -> alarms = alarms.filterNot { it.id == id } } }
            MinderTheme {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    Row {
                        Button(onClick = {
                            alarms = alarms + Alarm(id = "new", time = time.plusMinutes(30))
                            requested = "new"
                        }, modifier = Modifier.testTag("create")) { Text("Create") }
                        Button(onClick = { requested = "card-${count - 1}" }, modifier = Modifier.testTag("last")) { Text("Last") }
                    }
                    AlarmCarousel(alarms, requested, { requested = null },
                        onTime = { id, new ->
                            changes++
                            alarms = alarms.map { if (it.id == id) it.copy(time = new) else it }
                        }, onLabel = { _, _ -> changes++ },
                        onDelete = { id -> alarms = alarms.filterNot { it.id == id } }, onOpen = {},
                        modifier = Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }

    private fun card(id: String) = compose.onNodeWithTag("alarm-card-$id")
    private fun swipeCard(up: Boolean, fraction: Float = 0.85f) {
        compose.onNodeWithTag("alarm-carousel").performTouchInput {
            // Use the right margin, outside wheels and text fields.
            val start = Offset(width - 8f, if (up) height * 0.8f else height * 0.2f)
            swipe(start, start + Offset(0f, (if (up) -1 else 1) * 184.dp.toPx() * fraction), 500)
        }
        compose.waitForIdle()
    }

    @Test fun newAlarmScrollsToItsSortedPositionAndUnlocksOnlyThatCard() {
        show()
        compose.onNodeWithTag("last").performClick()
        card("card-2").assertIsSelected()
        compose.onNodeWithTag("create").performClick()
        card("new").assertIsSelected()
        compose.onNodeWithTag("label-new").assertIsEnabled()
        compose.onNodeWithTag("label-card-1").assertIsNotEnabled()
    }

    @Test fun distantNewAlarmTravelsBackToItsSortedPosition() {
        show(count = 8)
        compose.onNodeWithTag("last").performClick()
        card("card-7").assertIsSelected()
        compose.onNodeWithTag("create").performClick()
        card("new").assertIsSelected()
    }

    @Test fun focusedWheelEditsTimeWithoutMovingToAnotherCard() {
        show()
        compose.onNodeWithTag("wheel-card-0hour").performTouchInput {
            val start = Offset(center.x, height * 0.8f)
            swipe(start, start + Offset(0f, -36.dp.toPx()), 500)
        }
        compose.waitForIdle()
        card("card-0").assertIsSelected()
        compose.onNodeWithTag("wheel-card-0hour").assertContentDescriptionEquals("Hour 11")
        compose.runOnIdle { assertEquals(1, changes) }
    }

    @Test fun minuteDragsStayOnCardAndScheduleIsClickableWithoutDateWheel() {
        show()
        compose.onNodeWithTag("wheel-card-0minute").performTouchInput {
            swipe(center, center + Offset(0f, -36.dp.toPx()), 300)
        }
        compose.waitForIdle()
        card("card-0").assertIsSelected()
        compose.onNodeWithTag("wheel-card-0date").assertDoesNotExist()
        compose.onNodeWithTag("schedule-card-0").performClick()
        compose.onNodeWithText("Alarm settings").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        swipeCard(true)
        card("card-1").assertIsSelected()
        compose.runOnIdle { assertEquals(1, changes) }
    }

    @Test fun swipeSnapsToNextCardAndBlocksPreviousInputs() {
        show()
        swipeCard(true)
        card("card-1").assertIsSelected()
        compose.onNodeWithTag("label-card-0").assertIsNotEnabled()
        compose.onNodeWithTag("label-card-1").assertIsEnabled()
        swipeCard(false)
        card("card-0").assertIsSelected()
    }

    @Test fun tappingNeighborFocusesItWithoutEditingIt() {
        show()
        compose.onNodeWithTag("focus-card-1").performClick()
        card("card-1").assertIsSelected()
        compose.onNodeWithTag("label-card-1").assertIsEnabled()
        compose.runOnIdle { assertEquals(0, changes) }
    }

    @Test fun smallSwipeChangesCardsInBothDirections() {
        show()
        swipeCard(true, 0.28f)
        card("card-1").assertIsSelected()
        // Leave a repeatable visual artifact for inspecting the three-card layout.
        val preview = compose.onNodeWithTag("alarm-carousel").captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "carousel-preview.png").outputStream().use {
            preview.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        swipeCard(false, 0.28f)
        card("card-0").assertIsSelected()
    }

    @Test fun shortSwipeReturnsToNearestCard() {
        show()
        swipeCard(true, 0.04f)
        card("card-0").assertIsSelected()
    }

    @Test fun editingTimeAcrossSortOrderKeepsSameAlarmFocused() {
        show()
        repeat(4) {
            val actions = compose.onNodeWithTag("wheel-card-0hour").fetchSemanticsNode().config[SemanticsActions.CustomActions]
            compose.runOnIdle { actions.first { it.label == "Increase Hour" }.action() }
            compose.waitForIdle()
        }
        compose.waitForIdle()
        card("card-0").assertIsSelected()
        compose.runOnIdle { assertEquals(4, changes) }
    }

    @Test fun sectionHeadingsAreNotSnapTargetsAndCardHeightStaysFixed() {
        show(count = 3, missed = 1)
        compose.onAllNodesWithText("Missed").assertCountEquals(1)
        compose.onAllNodesWithText("Upcoming").assertCountEquals(1)
        val height = card("card-0").fetchSemanticsNode().boundsInRoot.height
        compose.onAllNodesWithText("×").assertCountEquals(0)
        swipeCard(true)
        card("card-1").assertIsSelected()
        assertEquals(height, card("card-1").fetchSemanticsNode().boundsInRoot.height, 1f)
        swipeCard(false)
        card("card-0").assertIsSelected()
    }

    @Test fun deletingCardAnimatesItsNeighborIntoTheGap() {
        show(count = 4)
        val before = card("card-1").fetchSemanticsNode().boundsInRoot.center.y
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { removeForTest("card-0") }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(80)
        val during = card("card-1").fetchSemanticsNode().boundsInRoot.center.y
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val after = card("card-1").fetchSemanticsNode().boundsInRoot.center.y
        assertTrue("Neighbor must move toward the deleted card", after < before - 20)
        assertTrue("Deletion must show an intermediate position", during > after + 1 && during < before - 1)
        card("card-1").assertIsSelected()
    }

    @Test fun deletingFocusedLastCardSelectsRemainingNeighbor() {
        show()
        compose.onNodeWithTag("last").performClick()
        card("card-2").performTouchInput {
            swipe(Offset(width * .85f, 20f), Offset(width * .15f, 20f), 500)
        }
        compose.waitForIdle()
        card("card-2").assertDoesNotExist()
        card("card-1").assertIsSelected()
    }
}
