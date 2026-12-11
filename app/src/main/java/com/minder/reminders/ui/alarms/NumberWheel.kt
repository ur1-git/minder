package com.minder.reminders.ui.alarms

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** One row of travel equals one value. No velocity or flinging: release snaps to the nearest row.
 * Keep the entire drag local and commit once so sorting/persistence cannot interrupt the gesture.
 */
@Composable
internal fun NumberWheel(
    value: Int, name: String, wheelKey: String, modifier: Modifier = Modifier,
    enabled: Boolean = true, modulus: Int? = null,
    format: (Int) -> String = { "%02d".format(it) }, onValue: (Int) -> Unit,
    onClick: () -> Unit = {},
    visibleRows: Float = 3f, rowHeight: androidx.compose.ui.unit.Dp = 56.dp, textSize: androidx.compose.ui.unit.TextUnit = 48.sp
) {
    var selected by remember(wheelKey) { mutableIntStateOf(value) }
    var residual by remember(wheelKey) { mutableFloatStateOf(0f) }
    var dragging by remember(wheelKey) { mutableStateOf(false) }
    val latestValue by rememberUpdatedState(value)
    val commit by rememberUpdatedState(onValue)
    val click by rememberUpdatedState(onClick)
    val isEnabled by rememberUpdatedState(enabled)
    val haptics = rememberAlarmHaptics()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scaledRowHeight = rowHeight * density.fontScale.coerceAtLeast(1f)
    val rowPx = with(density) { scaledRowHeight.toPx() }
    val offset = if (dragging) residual else 0f
    val showNeighbors = dragging
    fun wrap(number: Int) = if (modulus != null) Math.floorMod(number, modulus) else number
    LaunchedEffect(value) { if (!dragging) selected = value }
    Box(modifier.height(scaledRowHeight * visibleRows).clipToBounds().testTag("wheel-$wheelKey")
        .pointerInput(wheelKey, rowPx) {
            // A wheel owns a gesture from down to up. Consume movement in the initial
            // pass before either ancestor scroll/delete recognizer can claim it.
            // Focus/enabled changes never restart a recognizer halfway through a drag.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!isEnabled) return@awaitEachGesture
                down.consume()
                selected = latestValue
                residual = 0f
                var travel = 0f
                var moved = false
                var released = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        // Compose represents ACTION_CANCEL as already-consumed up changes.
                        if (change.isConsumed) break
                        val amount = change.position.y - change.previousPosition.y
                        change.consume()
                        travel += amount
                        if (!moved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            moved = true
                            dragging = true
                            residual = travel
                        } else if (moved) residual += amount
                        if (moved) {
                            while (abs(residual) >= rowPx) {
                                val direction = if (residual < 0) 1 else -1
                                selected = wrap(selected + direction)
                                residual += rowPx * direction
                                haptics.tick()
                            }
                        }
                        if (!change.pressed) { released = true; break }
                        if (event.changes.count { it.pressed } > 1) break
                    }
                    if (released) {
                        if (moved) {
                            if (abs(residual) >= rowPx / 2) {
                                selected = wrap(selected + if (residual < 0) 1 else -1)
                                haptics.tick()
                            }
                            // Reset all visual state before persistence can reorder the card.
                            val result = selected
                            residual = 0f
                            dragging = false
                            commit(result)
                        } else { haptics.action(); click() }
                    }
                } finally {
                    residual = 0f
                    dragging = false
                    selected = latestValue
                }
            }
        }
        .semantics(mergeDescendants = true) {
            contentDescription = "$name ${format(selected)}"
            if (!enabled) disabled()
            if (enabled) onClick { click(); true }
            if (enabled) customActions = listOf(
                CustomAccessibilityAction("Increase $name") { haptics.tick(); commit(wrap(latestValue + 1)); true },
                CustomAccessibilityAction("Decrease $name") { haptics.tick(); commit(wrap(latestValue - 1)); true })
        }) {
        Box(Modifier.fillMaxWidth().height(scaledRowHeight).align(Alignment.Center)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(12.dp)))
        for (relative in if (showNeighbors) -2..2 else 0..0) {
            val distance = relative + offset / rowPx
            val opacity = if (relative == 0 || showNeighbors) (1f - abs(distance) * 0.65f).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().height(scaledRowHeight).align(Alignment.Center)
                .graphicsLayer { translationY = relative * rowPx + offset; alpha = opacity }, contentAlignment = Alignment.Center) {
                Text(format(wrap(selected + relative)), fontSize = textSize,
                    fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
