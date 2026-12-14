package com.minder.reminders

import com.minder.reminders.alarm.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class AlarmPolicyTest {
    private val time = LocalDateTime.of(2026, 10, 20, 9, 30)

    @Test fun skipSchedulesOnlyTheFollowingOccurrenceAndCanBeUndoneBeforeTheDeadline() {
        val alarm = Alarm(time = time, repeatDays = java.time.DayOfWeek.entries.toSet())
        val due = alarm.triggerAt()
        val skipped = AlarmPolicy.skipNext(alarm, due - 1)!!
        assertEquals(time.plusDays(1), skipped.time)
        assertEquals(time, skipped.skippedTime)
        assertEquals(alarm, AlarmPolicy.undoSkip(skipped, due - 1))
        assertNull(AlarmPolicy.skipNext(skipped, due - 1))
        assertNull(AlarmPolicy.undoSkip(skipped, due))
        assertEquals(skipped, AlarmPolicy.restore(skipped, due - 1, afterBoot = true))
        assertEquals(skipped.copy(skippedTime = null), AlarmPolicy.restore(skipped, due, afterBoot = true))
    }

    @Test fun skipUsesTheNextSelectedDateForSparseSchedules() {
        val monthly = Alarm(time = time, scheduleType = ScheduleType.MONTHLY, monthDays = setOf(20))
        val yearly = Alarm(time = time, scheduleType = ScheduleType.YEARLY,
            yearDays = setOf(java.time.MonthDay.from(time)))
        assertEquals(time.plusMonths(1), AlarmPolicy.skipNext(monthly, monthly.triggerAt() - 1)?.time)
        assertEquals(time.plusYears(1), AlarmPolicy.skipNext(yearly, yearly.triggerAt() - 1)?.time)
    }

    @Test fun skipIsUnavailableForOnceAndOccurrencesThatHaveAlreadyStarted() {
        val once = Alarm(time = time)
        val recurring = Alarm(time = time, repeatDays = setOf(time.dayOfWeek))
        val due = recurring.triggerAt()
        assertNull(AlarmPolicy.skipNext(once, due - 1))
        assertNull(AlarmPolicy.skipNext(recurring, due))
        assertNull(AlarmPolicy.skipNext(recurring.copy(state = AlarmState.RINGING), due - 1))
        assertNull(AlarmPolicy.skipNext(AlarmPolicy.snoozed(recurring, 5, due), due))
    }

    @Test fun futureAlarmSurvivesRestore() {
        val alarm = Alarm(time = time)
        assertEquals(alarm, AlarmPolicy.restore(alarm, alarm.triggerAt() - 1))
    }

    @Test fun overdueAlarmBecomesMissedWithoutChangingIdentityOrLabel() {
        val alarm = Alarm(time = time, label = "Tea")
        val restored = AlarmPolicy.restore(alarm, alarm.triggerAt() + AlarmPolicy.RING_DURATION)
        assertEquals(alarm.copy(state = AlarmState.MISSED), restored)
    }

    @Test fun justDueAlarmIsNotPrematurelyMarkedMissedByActivityResume() {
        val alarm = Alarm(time = time)
        assertEquals(alarm, AlarmPolicy.restore(alarm, alarm.triggerAt() + 100))
    }

    @Test fun unansweredRingingExpiresAtFiveMinutes() {
        val alarm = Alarm(time = time, state = AlarmState.RINGING, startedAt = 1000)
        assertEquals(AlarmState.RINGING, AlarmPolicy.restore(alarm, 300999).state)
        assertEquals(AlarmState.MISSED, AlarmPolicy.restore(alarm, 301000).state)
    }

    @Test fun missedAlarmNeverBecomesScheduledOnClockChange() {
        val alarm = Alarm(time = time, state = AlarmState.MISSED)
        assertEquals(alarm, AlarmPolicy.restore(alarm, 0))
    }

    @Test fun alarmsFollowLocalClockAcrossTimezoneChanges() {
        val alarm = Alarm(time = time)
        assertEquals(7_200_000L, alarm.triggerAt(ZoneId.of("UTC")) - alarm.triggerAt(ZoneId.of("Europe/Madrid")))
    }

    @Test fun futureTimeClassificationSeparatesPastAndPresent() {
        val now = time.atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertFalse(AlarmPolicy.isFuture(time, now, ZoneId.of("UTC")))
        assertFalse(AlarmPolicy.isFuture(time.minusMinutes(1), now, ZoneId.of("UTC")))
        assertTrue(AlarmPolicy.isFuture(time.plusMinutes(1), now, ZoneId.of("UTC")))
    }

    @Test fun dateAdjustmentsHandleYearRolloverAndLeapDay() {
        assertEquals(LocalDateTime.of(2027, 1, 1, 0, 0), LocalDateTime.of(2026, 12, 31, 23, 59).plusMinutes(1))
        assertEquals(29, LocalDateTime.of(2028, 2, 28, 9, 0).plusDays(1).dayOfMonth)
    }
    @Test fun lockedBootMarksInterruptedRingingMissed() {
        val alarm = Alarm(time = time, state = AlarmState.RINGING, startedAt = 1000)
        assertEquals(AlarmState.MISSED, AlarmPolicy.restore(alarm, 2000, afterBoot = true).state)
    }

    @Test fun lockedBootMarksAlarmsElapsedWhilePoweredOffMissed() {
        val alarm = Alarm(time = time)
        assertEquals(AlarmState.MISSED, AlarmPolicy.restore(alarm, alarm.triggerAt() + 1, afterBoot = true).state)
    }

    @Test fun unlockingAfterBootDoesNotInterruptAnAlarmThatJustStarted() {
        val alarm = Alarm(time = time, state = AlarmState.RINGING, startedAt = 1000)
        assertEquals(AlarmState.RINGING, AlarmPolicy.restore(alarm, 2000, afterBoot = false).state)
    }

    @Test fun futureAlarmSurvivesLockedBoot() {
        val alarm = Alarm(time = time)
        assertEquals(alarm, AlarmPolicy.restore(alarm, alarm.triggerAt() - 1, afterBoot = true))
    }
    @Test fun editingToPastSavesMissedInsteadOfRejectingTime() {
        val alarm = Alarm(time = time, label = "Keep me")
        val past = time.minusHours(1)
        val edited = AlarmPolicy.edited(alarm, past, alarm.triggerAt())
        assertEquals(past, edited.time)
        assertEquals(AlarmState.MISSED, edited.state)
        assertEquals(alarm.id, edited.id)
        assertEquals("Keep me", edited.label)
    }

    @Test fun editingMissedToFutureReactivatesIt() {
        val alarm = Alarm(time = time, state = AlarmState.MISSED)
        val edited = AlarmPolicy.edited(alarm, time.plusHours(1), alarm.triggerAt())
        assertEquals(AlarmState.SCHEDULED, edited.state)
        assertEquals(0L, edited.startedAt)
    }
    @Test fun repeatDismissalFindsNextSelectedWeekdayAtOriginalTime() {
        val monday = LocalDateTime.of(2030, 1, 7, 9, 30)
        val alarm = Alarm(time = monday, repeatDays = setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.FRIDAY))
        val next = AlarmPolicy.nextRepeat(alarm, alarm.triggerAt())!!
        assertEquals(monday.plusDays(4), next.time)
        assertEquals(AlarmState.SCHEDULED, next.state)
    }

    @Test fun snoozeDoesNotShiftRepeatingAlarmWallTime() {
        val alarm = Alarm(time = time, state = AlarmState.RINGING,
            repeatDays = java.time.DayOfWeek.entries.toSet())
        val snoozed = AlarmPolicy.snoozed(alarm, 10, alarm.triggerAt())
        assertEquals(time.plusMinutes(10), snoozed.time)
        assertEquals(time.toLocalTime(), snoozed.repeatTime)
        assertEquals(time.plusDays(1), AlarmPolicy.nextRepeat(snoozed, snoozed.triggerAt())!!.time)
    }

    @Test fun overdueRepeatAndBootRecoverySkipToFutureOccurrence() {
        val alarm = Alarm(time = time, repeatDays = setOf(time.dayOfWeek))
        val restored = AlarmPolicy.restore(alarm, alarm.triggerAt() + 1, afterBoot = true)
        assertEquals(time.plusWeeks(1), restored.time)
        assertEquals(AlarmState.SCHEDULED, restored.state)
    }

    @Test fun repeatCanUseLaterTimeTodayAndSkipsExactCurrentTime() {
        val alarm = Alarm(time = time, repeatDays = setOf(time.dayOfWeek))
        assertEquals(time, AlarmPolicy.nextRepeat(alarm, alarm.triggerAt() - 1)!!.time)
        assertEquals(time.plusWeeks(1), AlarmPolicy.nextRepeat(alarm, alarm.triggerAt())!!.time)
    }

    @Test fun snoozeUsesElapsedMinutesEvenAcrossAmbiguousLocalClock() {
        val alarm = Alarm(time = time)
        val now = java.time.Instant.parse("2026-10-25T01:55:00Z").toEpochMilli()
        val snoozed = AlarmPolicy.snoozed(alarm, 10, now)
        assertEquals(now + 600_000, snoozed.triggerAt(ZoneId.of("Europe/Madrid")))
        assertEquals(now + 600_000, snoozed.triggerAt(ZoneId.of("UTC")))
    }

    @Test fun editingRepeatTimeUsesNextMatchingWeekday() {
        val monday = LocalDateTime.of(2030, 1, 7, 9, 30)
        val alarm = Alarm(time = monday, repeatDays = setOf(java.time.DayOfWeek.MONDAY))
        val edited = AlarmPolicy.edited(alarm, monday.plusDays(1), alarm.triggerAt() - 1)
        assertEquals(monday, edited.time)
    }

    @Test fun monthly31SkipsFebruaryAndAprilWithoutClamping() {
        val alarm = Alarm(time = LocalDateTime.of(2030, 1, 31, 9, 0),
            scheduleType = ScheduleType.MONTHLY, monthDays = setOf(31))
        val march = AlarmPolicy.nextRepeat(alarm, alarm.triggerAt())!!
        assertEquals(LocalDateTime.of(2030, 3, 31, 9, 0), march.time)
        assertEquals(LocalDateTime.of(2030, 5, 31, 9, 0), AlarmPolicy.nextRepeat(march, march.triggerAt())!!.time)
    }

    @Test fun monthlySeveralDaysFindsNextDayInSameMonthThenRollsYear() {
        val alarm = Alarm(time = LocalDateTime.of(2030, 12, 1, 9, 0),
            scheduleType = ScheduleType.MONTHLY, monthDays = setOf(1, 15))
        val next = AlarmPolicy.nextRepeat(alarm, alarm.triggerAt())!!
        assertEquals(alarm.time.withDayOfMonth(15), next.time)
        assertEquals(LocalDateTime.of(2031, 1, 1, 9, 0), AlarmPolicy.nextRepeat(next, next.triggerAt())!!.time)
    }

    @Test fun yearlySupportsSeveralDatesAndSkipsNonLeapFebruary29() {
        val alarm = Alarm(time = LocalDateTime.of(2028, 2, 29, 9, 0), scheduleType = ScheduleType.YEARLY,
            yearDays = setOf(java.time.MonthDay.of(2, 29), java.time.MonthDay.of(12, 25)))
        val next = AlarmPolicy.nextRepeat(alarm, alarm.triggerAt())!!
        assertEquals(LocalDateTime.of(2028, 12, 25, 9, 0), next.time)
        assertEquals(LocalDateTime.of(2029, 12, 25, 9, 0), AlarmPolicy.nextRepeat(next, next.triggerAt())!!.time)
    }

    @Test fun leapDayOnlyFindsNextLeapYearEvenAcross2100() {
        val alarm = Alarm(time = LocalDateTime.of(2096, 2, 29, 9, 0), scheduleType = ScheduleType.YEARLY,
            yearDays = setOf(java.time.MonthDay.of(2, 29)))
        assertEquals(LocalDateTime.of(2104, 2, 29, 9, 0), AlarmPolicy.nextRepeat(alarm, alarm.triggerAt())!!.time)
    }

    @Test fun switchingToOnceUsesSelectedDateAndDisablesRecurrence() {
        val alarm = Alarm(time = time, repeatDays = java.time.DayOfWeek.entries.toSet())
        val result = AlarmPolicy.withSchedule(alarm, AlarmSchedule(date = time.toLocalDate().plusDays(3)), alarm.triggerAt())
        assertEquals(time.plusDays(3), result.time)
        assertFalse(result.isRepeating)
        assertNull(AlarmPolicy.nextRepeat(result, result.triggerAt()))
    }

    @Test fun bootAndTimeoutAdvanceMonthlyAndYearlySchedules() {
        for (alarm in listOf(
            Alarm(time = time, scheduleType = ScheduleType.MONTHLY, monthDays = setOf(20)),
            Alarm(time = time, scheduleType = ScheduleType.YEARLY, yearDays = setOf(java.time.MonthDay.from(time))))) {
            val result = AlarmPolicy.restore(alarm, alarm.triggerAt() + AlarmPolicy.RING_DURATION, afterBoot = true)
            assertEquals(AlarmState.SCHEDULED, result.state)
            assertTrue(result.triggerAt() > alarm.triggerAt())
            assertEquals(alarm.repeatTime, result.repeatTime)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyRecurringSelectionCannotBeScheduled() {
        AlarmPolicy.withSchedule(Alarm(time = time), AlarmSchedule(type = ScheduleType.MONTHLY), 0)
    }

}
