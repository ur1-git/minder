package com.minder.reminders.ui.alarms

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.minder.reminders.alarm.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

private val scheduleSaver = listSaver<AlarmSchedule, String>(
    save = { listOf(it.type.name, it.date.toString(), it.weekDays.joinToString(",") { d -> d.value.toString() },
        it.monthDays.joinToString(","), it.yearDays.joinToString(",")) },
    restore = { AlarmSchedule(ScheduleType.valueOf(it[0]), LocalDate.parse(it[1]),
        it[2].split(",").filter(String::isNotEmpty).map { d -> DayOfWeek.of(d.toInt()) }.toSet(),
        it[3].split(",").filter(String::isNotEmpty).map(String::toInt).toSet(),
        it[4].split(",").filter(String::isNotEmpty).map(MonthDay::parse).toSet()) })

@Composable
internal fun AlarmScheduleDialog(alarm: Alarm, onSave: (AlarmSchedule) -> Unit, onClose: () -> Unit) {
    var draft by rememberSaveable(alarm.id, stateSaver = scheduleSaver) { mutableStateOf(alarm.schedule()) }
    var choosingType by remember { mutableStateOf(false) }
    var choosingDate by rememberSaveable(alarm.id) { mutableStateOf(false) }
    var month by rememberSaveable(alarm.id) { mutableIntStateOf(alarm.time.monthValue) }
    val locale = Locale.getDefault()
    AlertDialog(onDismissRequest = onClose, title = { Text("Alarm settings") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    OutlinedButton(onClick = { choosingType = true }, modifier = Modifier.fillMaxWidth().testTag("schedule-type")) {
                        Text("${draft.type.title} ▾")
                    }
                    DropdownMenu(expanded = choosingType, onDismissRequest = { choosingType = false }) {
                        ScheduleType.entries.forEach { type ->
                            DropdownMenuItem(text = { Text(type.title) }, modifier = Modifier.testTag("type-${type.name}"),
                                onClick = { draft = draft.copy(type = type); choosingType = false })
                        }
                    }
                }
                when (draft.type) {
                    ScheduleType.ONCE -> {
                        Text("Ring on one date.")
                        OutlinedButton(onClick = { choosingDate = true }, modifier = Modifier.testTag("choose-date")) {
                            Text(draft.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
                        }
                    }
                    ScheduleType.WEEKLY -> {
                        DayOfWeek.entries.forEach { day ->
                            Row(Modifier.fillMaxWidth().clickable {
                                draft = draft.copy(weekDays = draft.weekDays.toggle(day))
                            }, verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = day in draft.weekDays, modifier = Modifier.testTag("repeat-day-${day.value}"),
                                    onCheckedChange = { draft = draft.copy(weekDays = draft.weekDays.toggle(day)) })
                                Text(day.getDisplayName(TextStyle.FULL, locale))
                            }
                        }
                    }
                    ScheduleType.MONTHLY -> {
                        Text("Choose days of the month.")
                        DayGrid(31, draft.monthDays) { draft = draft.copy(monthDays = draft.monthDays.toggle(it)) }
                        Text("Months without a chosen day are skipped.", style = MaterialTheme.typography.bodySmall)
                    }
                    ScheduleType.YEARLY -> {
                        Text("Choose one or more annual dates.")
                        Month.entries.chunked(3).forEach { months ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                months.forEach { m ->
                                    FilterChip(selected = month == m.value, onClick = { month = m.value },
                                        label = { Text(m.getDisplayName(TextStyle.SHORT, locale)) },
                                        modifier = Modifier.weight(1f).testTag("year-month-${m.value}"))
                                }
                            }
                        }
                        DayGrid(Month.of(month).length(true), draft.yearDays.filter { it.monthValue == month }.map { it.dayOfMonth }.toSet()) {
                            draft = draft.copy(yearDays = draft.yearDays.toggle(MonthDay.of(month, it)))
                        }
                        if (draft.yearDays.isNotEmpty()) {
                            Text("Selected: " + draft.yearDays.sorted().joinToString(", ") {
                                it.format(DateTimeFormatter.ofPattern("d MMM", locale))
                            }, modifier = Modifier.testTag("year-dates"))
                        }
                        Text("February 29 rings only in leap years.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!draft.valid) Text("Choose at least one day.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = draft.valid, onClick = { onSave(draft); onClose() },
            modifier = Modifier.testTag("save-schedule")) { Text("Save") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
    if (choosingDate) {
        AlarmDatePicker(draft.date, onSelect = { draft = draft.copy(date = it) },
            onClose = { choosingDate = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlarmDatePicker(date: LocalDate, onSelect: (LocalDate) -> Unit, onClose: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = minOf(1900, date.year)..maxOf(2100, date.year)
    )
    val colors = MaterialTheme.colorScheme
    val pickerColors = DatePickerDefaults.colors(containerColor = colors.surface)
    DatePickerDialog(onDismissRequest = onClose, colors = pickerColors,
        confirmButton = {
            TextButton(enabled = state.selectedDateMillis != null, onClick = {
                state.selectedDateMillis?.let { onSelect(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()) }
                onClose()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }) {
        DatePicker(state = state, colors = pickerColors, showModeToggle = false,
            modifier = Modifier.verticalScroll(rememberScrollState()))
    }
}

private fun <T> Set<T>.toggle(value: T) = if (value in this) this - value else this + value

@Composable
private fun DayGrid(days: Int, selected: Set<Int>, onSelect: (Int) -> Unit) {
    val gap = 4.dp
    val minimumDayWidth = 48.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = ((maxWidth + gap) / (minimumDayWidth + gap)).toInt().coerceIn(1, 7)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            (1..days).toList().chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { day ->
                        val checked = day in selected
                        Surface(selected = checked, onClick = { onSelect(day) }, shape = RoundedCornerShape(8.dp),
                            color = if (checked) colors.primary else colors.surfaceVariant,
                            contentColor = if (checked) colors.onPrimary else colors.onSurface,
                            modifier = Modifier.weight(1f).testTag("schedule-day-$day")
                                .semantics { contentDescription = "Day $day" }) {
                            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                Text(day.toString(), modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.labelSmall,
                                    textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

internal fun Alarm.scheduleSummary(): String = when (scheduleType) {
    ScheduleType.ONCE -> "Once"
    ScheduleType.WEEKLY -> repeatDays.sortedBy { it.value }.joinToString(" · ") {
        it.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    }
    ScheduleType.MONTHLY -> "Monthly · " + monthDays.sorted().joinToString(", ")
    ScheduleType.YEARLY -> "Yearly · " + yearDays.sorted().joinToString(", ") {
        it.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
    }
}
