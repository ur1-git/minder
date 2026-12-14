package com.minder.reminders.alarm

import java.time.LocalDate
import java.time.MonthDay
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class ScheduleType(val title: String) { ONCE("Once"), WEEKLY("Weekly"), MONTHLY("Monthly"), YEARLY("Yearly") }

data class AlarmSchedule(
    val type: ScheduleType = ScheduleType.ONCE,
    val date: LocalDate = LocalDate.now(),
    val weekDays: Set<DayOfWeek> = emptySet(),
    val monthDays: Set<Int> = emptySet(),
    val yearDays: Set<MonthDay> = emptySet()
) {
    val valid: Boolean get() = when (type) {
        ScheduleType.ONCE -> true
        ScheduleType.WEEKLY -> weekDays.isNotEmpty()
        ScheduleType.MONTHLY -> monthDays.isNotEmpty() && monthDays.all { it in 1..31 }
        ScheduleType.YEARLY -> yearDays.isNotEmpty()
    }
    fun matches(date: LocalDate): Boolean = when (type) {
        ScheduleType.ONCE -> false
        ScheduleType.WEEKLY -> date.dayOfWeek in weekDays
        ScheduleType.MONTHLY -> date.dayOfMonth in monthDays
        ScheduleType.YEARLY -> MonthDay.from(date) in yearDays
    }
}

enum class AlarmState { SCHEDULED, RINGING, MISSED }

data class Alarm(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "",
    val time: LocalDateTime = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).plusMinutes(5),
    val state: AlarmState = AlarmState.SCHEDULED,
    val startedAt: Long = 0L,
    val repeatDays: Set<DayOfWeek> = emptySet(),
    val repeatTime: LocalTime = time.toLocalTime(),
    val snoozedUntil: Long = 0L,
    val scheduleType: ScheduleType = if (repeatDays.isEmpty()) ScheduleType.ONCE else ScheduleType.WEEKLY,
    val monthDays: Set<Int> = emptySet(),
    val yearDays: Set<MonthDay> = emptySet(),
    val skippedTime: LocalDateTime? = null
) {
    val isRepeating get() = scheduleType != ScheduleType.ONCE
    val canSkip get() = isRepeating && state == AlarmState.SCHEDULED && snoozedUntil == 0L
    fun schedule() = AlarmSchedule(scheduleType, time.toLocalDate(), repeatDays, monthDays, yearDays)
    fun triggerAt(zone: ZoneId = ZoneId.systemDefault()): Long =
        if (snoozedUntil > 0) snoozedUntil else time.atZone(zone).toInstant().toEpochMilli()
}

object AlarmPolicy {
    const val MAX_LABEL_LENGTH = 500
    const val RING_DURATION = 5 * 60 * 1000L
    fun isFuture(time: LocalDateTime, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()) =
        time.atZone(zone).toInstant().toEpochMilli() > now

    fun edited(alarm: Alarm, time: LocalDateTime, now: Long = System.currentTimeMillis()): Alarm =
        alarm.copy(time = time, repeatTime = time.toLocalTime(), snoozedUntil = 0,
            state = if (isFuture(time, now)) AlarmState.SCHEDULED else AlarmState.MISSED, startedAt = 0)
            .let { if (it.isRepeating) nextRepeat(it, now)!! else it }

    fun withSchedule(alarm: Alarm, schedule: AlarmSchedule, now: Long = System.currentTimeMillis()): Alarm {
        require(schedule.valid) { "Choose at least one date" }
        val updated = alarm.copy(scheduleType = schedule.type, repeatDays = schedule.weekDays,
            monthDays = schedule.monthDays, yearDays = schedule.yearDays, snoozedUntil = 0,
            time = schedule.date.atTime(alarm.repeatTime), startedAt = 0, skippedTime = null)
        return if (updated.isRepeating) nextRepeat(updated, now)!!
        else updated.copy(state = if (isFuture(updated.time, now)) AlarmState.SCHEDULED else AlarmState.MISSED)
    }

    /** Search actual calendar dates: missing month days and non-leap February 29 are skipped. */
    fun nextRepeat(alarm: Alarm, now: Long): Alarm? {
        if (!alarm.isRepeating) return null
        val schedule = alarm.schedule()
        require(schedule.valid) { "Repeating alarms need at least one date" }
        val zone = ZoneId.systemDefault()
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        // Eight years also covers the leap-day gap across a non-leap century (e.g. 2100).
        val next = generateSequence(today) { it.plusDays(1) }.takeWhile { it <= today.plusYears(8) }
            .filter { schedule.matches(it) }.map { it.atTime(alarm.repeatTime) }
            .first { isFuture(it, now, zone) }
        return alarm.copy(time = next, state = AlarmState.SCHEDULED, startedAt = 0,
            snoozedUntil = 0, skippedTime = null)
    }

    fun skipNext(alarm: Alarm, now: Long): Alarm? {
        if (!alarm.canSkip || alarm.skippedTime != null || alarm.triggerAt() <= now) return null
        return nextRepeat(alarm, alarm.triggerAt())?.copy(skippedTime = alarm.time)
    }

    fun undoSkip(alarm: Alarm, now: Long): Alarm? {
        val skipped = alarm.skippedTime ?: return null
        if (!alarm.canSkip || !isFuture(skipped, now)) return null
        return alarm.copy(time = skipped, skippedTime = null)
    }

    fun missed(alarm: Alarm, now: Long): Alarm =
        nextRepeat(alarm, now) ?: alarm.copy(state = AlarmState.MISSED)

    fun snoozed(alarm: Alarm, minutes: Int, now: Long): Alarm = alarm.copy(
        time = java.time.Instant.ofEpochMilli(now).plusSeconds(minutes * 60L).atZone(ZoneId.systemDefault()).toLocalDateTime(),
        state = AlarmState.SCHEDULED, startedAt = 0, snoozedUntil = now + minutes * 60_000L)

    fun restore(alarm: Alarm, now: Long, afterBoot: Boolean = false): Alarm = when {
        afterBoot && (alarm.state == AlarmState.RINGING || alarm.triggerAt() <= now) -> missed(alarm, now)
        alarm.state == AlarmState.RINGING && now >= alarm.startedAt + RING_DURATION -> missed(alarm, now)
        alarm.state == AlarmState.SCHEDULED && now - alarm.triggerAt() >= RING_DURATION -> missed(alarm, now)
        alarm.skippedTime?.let { !isFuture(it, now) } == true -> alarm.copy(skippedTime = null)
        else -> alarm
    }
}
