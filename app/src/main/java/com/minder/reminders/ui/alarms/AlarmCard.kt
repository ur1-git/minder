package com.minder.reminders.ui.alarms

import android.app.TimePickerDialog
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minder.reminders.alarm.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun AlarmCard(
    alarm: Alarm, onTime: (LocalDateTime) -> Unit, onLabel: (String) -> Unit,
    onDelete: () -> Unit, onOpen: () -> Unit, focused: Boolean = true,
    onSchedule: (AlarmSchedule) -> Unit = {}, onSkip: () -> Unit = {}
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val haptics = rememberAlarmHaptics()
    var label by rememberSaveable(alarm.id) { mutableStateOf(alarm.label) }
    var editingLabel by rememberSaveable(alarm.id) { mutableStateOf(false) }
    var dirty by rememberSaveable(alarm.id) { mutableStateOf(false) }
    var hadNameFocus by remember(alarm.id) { mutableStateOf(false) }
    var settingsOpen by rememberSaveable(alarm.id) { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    val saveName by rememberUpdatedState(onLabel)
    fun finishName() {
        if (dirty) { dirty = false; saveName(label) }
        editingLabel = false
        hadNameFocus = false
    }
    LaunchedEffect(alarm.label, editingLabel) { if (!editingLabel) label = alarm.label }
    LaunchedEffect(editingLabel) { if (editingLabel) nameFocus.requestFocus() }
    DisposableEffect(alarm.id) { onDispose { if (dirty) saveName(label) } }
    LaunchedEffect(focused) { if (!focused && editingLabel) { finishName(); focus.clearFocus() } }
    var drag by remember(alarm.id) { mutableFloatStateOf(0f) }
    var dragging by remember(alarm.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var settleJob by remember(alarm.id) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val settling = remember(alarm.id) { Animatable(0f) }
    val delete by rememberUpdatedState(onDelete)
    val editable = focused && alarm.state != AlarmState.RINGING
    val skipped = alarm.skippedTime != null
    val skipLabel = if (skipped) "Undo skip" else "Skip"
    val canSkip = focused && alarm.canSkip
    val latestFocused by rememberUpdatedState(focused)
    val latestCanSkip by rememberUpdatedState(canSkip)
    val skipAction by rememberUpdatedState<() -> Unit>({
        focus.clearFocus()
        finishName()
        haptics.action()
        onSkip()
    })
    fun openSettings() { focus.clearFocus(); finishName(); settingsOpen = true }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).testTag("alarm-card-${alarm.id}")
        .semantics {
            selected = focused
            if (focused) customActions = buildList {
                add(CustomAccessibilityAction("Delete alarm") { focus.clearFocus(); delete(); true })
                if (editable) add(CustomAccessibilityAction("Alarm settings") { openSettings(); true })
                if (canSkip) add(CustomAccessibilityAction(skipLabel) { skipAction(); true })
            }
        }) {
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        val rightSwipe = drag >= 0
        val colors = MaterialTheme.colorScheme
        val cardColor = if (skipped) colors.background else colors.surface
        val cardTextColor = if (skipped) colors.onSurfaceVariant else colors.onSurface
        Box(Modifier.matchParentSize().background(if (rightSwipe) Color(0xFFBCDDFB) else Color(0xFFB3261E))
            .padding(24.dp).clearAndSetSemantics {},
            contentAlignment = if (drag >= 0) Alignment.CenterStart else Alignment.CenterEnd) {
            Text(if (rightSwipe) skipLabel else "Delete", color = if (rightSwipe) Color(0xFF173650) else Color.White)
        }
        Surface(shape = RoundedCornerShape(24.dp), color = cardColor, contentColor = cardTextColor,
            border = if (skipped) BorderStroke(1.dp, colors.surfaceVariant) else null,
            modifier = Modifier.fillMaxSize().graphicsLayer { translationX = if (dragging) drag else settling.value }
                .pointerInput(alarm.id) {
                    detectHorizontalDragGestures(onDragStart = {
                        settleJob?.cancel(); focus.clearFocus()
                        drag = settling.value; dragging = true
                    }, onDragCancel = {
                        val release = drag
                        settleJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            settling.snapTo(release); dragging = false; settling.animateTo(0f, tween(180))
                        }
                    }, onDragEnd = {
                        val release = drag
                        val remove = latestFocused && release < -size.width * 0.35f
                        val skip = latestCanSkip && release > size.width * 0.35f
                        val toggleSkip = skipAction
                        settleJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            settling.snapTo(release); dragging = false
                            settling.animateTo(if (remove) -size.width.toFloat() else 0f, tween(180))
                            if (remove) { haptics.confirm(); delete() }
                            else if (skip) toggleSkip()
                        }
                    }) { change, amount ->
                        if (latestFocused) {
                            change.consume()
                            val rightLimit = if (latestCanSkip) size.width.toFloat() else 0f
                            drag = (drag + amount).coerceIn(-size.width.toFloat(), rightLimit)
                        }
                    }
                }) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.Center) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(Modifier.weight(1.15f), verticalAlignment = Alignment.CenterVertically) {
                        fun pickTime() {
                            focus.clearFocus()
                            TimePickerDialog(context, { _, hour, minute ->
                                haptics.action(); onTime(alarm.time.withHour(hour).withMinute(minute))
                            }, alarm.time.hour, alarm.time.minute, true).show()
                        }
                        NumberWheel(alarm.time.hour, "Hour", alarm.id + "hour", enabled = editable, modulus = 24,
                            format = { "%02d".format(if (it == 0) 24 else it) },
                            onValue = { focus.clearFocus(); onTime(alarm.time.withHour(it)) }, onClick = { pickTime() },
                            modifier = Modifier.weight(1f), visibleRows = 2f, rowHeight = 36.dp, textSize = 30.sp)
                        Text(":", fontSize = 26.sp)
                        NumberWheel(alarm.time.minute, "Minute", alarm.id + "minute", enabled = editable, modulus = 60,
                            onValue = { focus.clearFocus(); onTime(alarm.time.withMinute(it)) }, onClick = { pickTime() },
                            modifier = Modifier.weight(1f), visibleRows = 2f, rowHeight = 36.dp, textSize = 30.sp)
                    }
                    val nameModifier = Modifier.weight(1f).height(80.dp * fontScale).testTag("label-${alarm.id}")
                    if (editingLabel) {
                        OutlinedTextField(value = label, onValueChange = {
                            label = it.replace('\n', ' ').replace('\r', ' ').take(AlarmPolicy.MAX_LABEL_LENGTH); dirty = true
                        }, modifier = nameModifier.focusRequester(nameFocus).onFocusChanged {
                            if (it.isFocused) hadNameFocus = true
                            else if (hadNameFocus) finishName()
                        }.onPreviewKeyEvent {
                            if (it.key == Key.Enter || it.key == Key.NumPadEnter) {
                                if (it.type == KeyEventType.KeyUp) { finishName(); focus.clearFocus() }; true
                            } else false
                        }.semantics { contentDescription = "Alarm name" },
                            enabled = editable, minLines = 2, maxLines = 2,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { finishName(); focus.clearFocus() }),
                            shape = RoundedCornerShape(14.dp))
                    } else {
                        Surface(onClick = { editingLabel = true; haptics.action() }, enabled = editable,
                            shape = RoundedCornerShape(14.dp), color = colors.surfaceVariant, contentColor = cardTextColor,
                            modifier = nameModifier.semantics { contentDescription = "Alarm name" }) {
                            Box(Modifier.padding(12.dp), contentAlignment = Alignment.CenterStart) {
                                Text(label.ifBlank { "Alarm name" }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Surface(onClick = { if (alarm.state == AlarmState.RINGING) onOpen() else openSettings() }, enabled = focused,
                        color = cardColor, contentColor = cardTextColor, shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).testTag("schedule-${alarm.id}")) {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(if (alarm.state == AlarmState.RINGING) "Ringing · tap to open" else alarm.scheduleSummary(),
                                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                            val date = when {
                                alarm.skippedTime != null -> "Skipped · " + alarm.skippedTime.format(dateFormat)
                                alarm.isRepeating || alarm.snoozedUntil > 0 -> "Next: " + alarm.time.format(dateFormat)
                                else -> alarm.time.format(dateFormat)
                            }
                            Text(date,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (alarm.canSkip) {
                        TextButton(onClick = skipAction, enabled = canSkip,
                            modifier = Modifier.testTag("skip-${alarm.id}"),
                            contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text(skipLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = { openSettings() }, enabled = editable, modifier = Modifier.testTag("repeat-${alarm.id}")
                        .semantics { contentDescription = "Alarm settings, repeat ${if (alarm.isRepeating) "enabled" else "disabled"}" }) {
                        RepeatSymbol(alarm.isRepeating)
                    }
                }
            }
        }
    }
    if (settingsOpen) AlarmScheduleDialog(alarm, onSave = onSchedule, onClose = { settingsOpen = false })
}

@Composable
private fun RepeatSymbol(enabled: Boolean) {
    val color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(24.dp)) {
        val stroke = 2.dp.toPx()
        fun line(x: Float, y: Float, endX: Float, endY: Float) =
            drawLine(color, Offset(size.width * x, size.height * y), Offset(size.width * endX, size.height * endY), stroke)
        line(.18f, .32f, .82f, .32f); line(.82f, .32f, .65f, .15f); line(.82f, .32f, .65f, .49f)
        line(.82f, .68f, .18f, .68f); line(.18f, .68f, .35f, .51f); line(.18f, .68f, .35f, .85f)
        if (!enabled) line(.15f, .12f, .88f, .88f)
    }
}
