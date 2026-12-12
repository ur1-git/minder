package com.minder.reminders.ui.alarms

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.minder.reminders.alarm.Alarm
import com.minder.reminders.alarm.AlarmState
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.LocalDateTime
import kotlin.math.abs

private fun LazyListLayoutInfo.center() = (viewportStartOffset + viewportEndOffset) / 2f

private fun LazyListLayoutInfo.nearest(): LazyListItemInfo? {
    val center = center()
    var closest: LazyListItemInfo? = null
    var closestDistance = Float.POSITIVE_INFINITY
    for (item in visibleItemsInfo) {
        if (item.contentType != "alarm") continue
        val distance = abs(item.offset + item.size / 2f - center)
        if (distance < closestDistance) {
            closest = item
            closestDistance = distance
        }
    }
    return closest
}

/** A compact list gives deletion/reordering real placement animations and keeps neighbors visible.
 * Scroll position is read in drawing, not composition; only focus changes recompose the cards.
 */
@Composable
internal fun AlarmCarousel(
    alarms: List<Alarm>, requestedAlarmId: String?, onRequestHandled: (String) -> Unit,
    onTime: (String, LocalDateTime) -> Unit, onLabel: (String, String) -> Unit,
    onDelete: (String) -> Unit, onOpen: (String) -> Unit, modifier: Modifier = Modifier,
    onSchedule: (String, com.minder.reminders.alarm.AlarmSchedule) -> Unit = { _, _ -> }
) {
    val ordered = remember(alarms) {
        alarms.sortedWith(compareBy<Alarm> { when (it.state) { AlarmState.MISSED -> 0; AlarmState.RINGING -> 1; AlarmState.SCHEDULED -> 2 } }.thenBy { it.time }.thenBy { it.id })
    }
    // Headings are separate list items. Navigation and snapping only target alarm IDs.
    val entries = remember(ordered) {
        buildList<Pair<String, Alarm?>> {
            var previous: AlarmState? = null
            var previousDay: LocalDate? = null
            ordered.forEach { alarm ->
                if (previous != alarm.state) {
                    add("section-${alarm.state}" to null)
                    previous = alarm.state
                }
                val day = alarm.time.toLocalDate()
                if (alarm.state == AlarmState.SCHEDULED && day != previousDay) {
                    add("day-$day" to null)
                    previousDay = day
                }
                add(alarm.id to alarm)
            }
        }
    }
    val currentEntries by rememberUpdatedState(entries)
    val pages by rememberUpdatedState(ordered)
    val ids = remember(ordered) { ordered.map { it.id } }
    val alarmPositions = remember(ids) { ids.withIndex().associate { it.value to it.index } }
    val list = rememberLazyListState()
    var focusedId by rememberSaveable { mutableStateOf(ordered.firstOrNull()?.id) }
    var navigating by remember { mutableStateOf(false) }
    var previousIds by remember { mutableStateOf(ids) }
    val currentFocus by rememberUpdatedState(focusedId)
    val requestHandled by rememberUpdatedState(onRequestHandled)
    val haptics = rememberAlarmHaptics()
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val centeredId by remember { derivedStateOf { list.layoutInfo.nearest()?.key as? String } }
    val scrolling = list.isScrollInProgress
    // The moving center drives haptics, while editors only care about the settled card.
    val settledId by remember { derivedStateOf { if (list.isScrollInProgress) null else centeredId } }

    LaunchedEffect(list, haptics) {
        snapshotFlow { centeredId }.drop(1).collect { haptics.tick() }
    }
    LaunchedEffect(scrolling) {
        if (scrolling) focus.clearFocus()
    }
    LaunchedEffect(settledId) {
        if (settledId != null && !navigating) focusedId = settledId
    }
    LaunchedEffect(ids, requestedAlarmId) {
        val oldIndex = previousIds.indexOf(focusedId).coerceAtLeast(0)
        val targetId = requestedAlarmId ?: focusedId?.takeIf { it in ids } ?: ids.getOrNull(oldIndex.coerceAtMost(ids.lastIndex))
        previousIds = ids
        val target = ids.indexOf(targetId)
        if (target >= 0) {
            snapshotFlow { list.layoutInfo.nearest() != null }.first { it }
            navigating = true
            try {
                list.animateScrollToItem(entries.indexOfFirst { it.first == targetId })
                focusedId = targetId
            } finally {
                navigating = false
                requestedAlarmId?.let { requestHandled(it) }
            }
        } else requestedAlarmId?.let { requestHandled(it) }
    }

    val density = LocalDensity.current
    val threshold = with(density) { 24.dp.toPx() }
    val flickVelocity = with(density) { 180.dp.toPx() }
    val snap = remember(list, threshold, flickVelocity) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                if (pages.isEmpty()) return 0f
                val layout = list.layoutInfo
                val nearest = layout.nearest() ?: return 0f
                val anchor = layout.visibleItemsInfo.firstOrNull { it.key == currentFocus }
                val displacement = anchor?.let { layout.center() - it.offset - it.size / 2f } ?: 0f
                val direction = when {
                    abs(displacement) >= threshold -> if (displacement > 0) 1 else -1
                    abs(initialVelocity) >= flickVelocity -> if (initialVelocity > 0) 1 else -1
                    else -> 0
                }
                val target = if (anchor != null && abs(pages.indexOfFirst { it.id == nearest.key } - pages.indexOfFirst { it.id == anchor.key }) <= 1) {
                    (pages.indexOfFirst { it.id == anchor.key } + direction).coerceIn(0, pages.lastIndex)
                } else pages.indexOfFirst { it.id == nearest.key }
                val targetKey = pages[target].id
                val targetInfo = layout.visibleItemsInfo.firstOrNull { it.key == targetKey }
                val targetIndex = currentEntries.indexOfFirst { it.first == targetKey }
                val headingHeight = with(density) { 28.dp.toPx() }
                val between = if (targetIndex >= nearest.index) nearest.index until targetIndex else targetIndex until nearest.index
                val travel = between.sumOf { index ->
                    ((if (currentEntries[index].second == null) headingHeight else nearest.size.toFloat()) + layout.mainAxisItemSpacing).toDouble()
                }.toFloat() * if (targetIndex >= nearest.index) 1 else -1
                val distance = targetInfo?.let { it.offset + it.size / 2f - layout.center() }
                    ?: (travel + nearest.offset + nearest.size / 2f - layout.center())
                var previous = 0f
                animate(0f, distance, animationSpec = tween(210, easing = FastOutSlowInEasing)) { value, _ ->
                    scrollBy(value - previous)
                    previous = value
                }
                return 0f
            }
        }
    }
    BoxWithConstraints(modifier.testTag("alarm-carousel")) {
        val cardHeight = (176.dp * density.fontScale.coerceAtLeast(1f)).coerceAtMost(maxHeight)
        LazyColumn(
            state = list, flingBehavior = snap,
            contentPadding = PaddingValues(vertical = ((maxHeight - cardHeight) / 2).coerceAtLeast(0.dp)),
            verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()
        ) {
            items(entries, key = { it.first }, contentType = { if (it.second == null) "heading" else "alarm" }) { entry ->
                val alarm = entry.second
                if (alarm == null) {
                    val title = when (entry.first) {
                        "section-MISSED" -> "Missed"
                        "section-RINGING" -> "Ringing"
                        "section-SCHEDULED" -> "Incoming"
                        else -> LocalDate.parse(entry.first.removePrefix("day-"))
                            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
                    }
                    Row(Modifier.fillMaxWidth().height(28.dp).padding(horizontal = 28.dp).testTag(entry.first),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HorizontalDivider(Modifier.weight(1f))
                        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { heading() })
                        HorizontalDivider(Modifier.weight(1f))
                    }
                    return@items
                }
                val index = alarmPositions.getValue(alarm.id)
                val active = alarm.id == settledId
                Box(Modifier.animateItem(
                    fadeInSpec = tween(160), placementSpec = tween(240, easing = FastOutSlowInEasing), fadeOutSpec = tween(160)
                ).fillMaxWidth().height(cardHeight).padding(horizontal = 20.dp).graphicsLayer {
                    val info = list.layoutInfo
                    val item = info.visibleItemsInfo.firstOrNull { it.key == alarm.id }
                    val distance = item?.let { abs(it.offset + it.size / 2f - info.center()) / (it.size + info.mainAxisItemSpacing) } ?: 1f
                    val scale = (1f - distance * 0.14f).coerceIn(0.76f, 1f)
                    scaleX = scale
                    scaleY = scale
                    alpha = (1f - distance * 0.22f).coerceIn(0.45f, 1f)
                }.semantics {
                    stateDescription = if (active) "Focused alarm, ${index + 1} of ${ordered.size}" else "Swipe to focus alarm"
                }) {
                    AlarmCard(alarm, focused = active,
                        onTime = { onTime(alarm.id, it) }, onLabel = { onLabel(alarm.id, it) },
                        onDelete = { onDelete(alarm.id) }, onOpen = { onOpen(alarm.id) },
                        onSchedule = { onSchedule(alarm.id, it) })
                    if (!active && !scrolling) {
                        Box(Modifier.matchParentSize().testTag("focus-${alarm.id}").clickable {
                            scope.launch {
                                val info = list.layoutInfo
                                val item = info.visibleItemsInfo.firstOrNull { it.key == alarm.id } ?: return@launch
                                list.animateScrollBy(item.offset + item.size / 2f - info.center(),
                                    tween(210, easing = FastOutSlowInEasing))
                            }
                        }.semantics { contentDescription = "Focus alarm ${index + 1}" })
                    }
                }
            }
        }
    }
}
