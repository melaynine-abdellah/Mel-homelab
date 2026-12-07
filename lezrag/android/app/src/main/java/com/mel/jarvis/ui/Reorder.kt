package com.mel.jarvis.ui

import com.mel.jarvis.tr

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * A short list the owner reorders by dragging the handle each row gets ([DragHandle] with the
 * modifier passed to [row]). Not lazy: meant for a handful of items inside a scrolling screen.
 * [onMove] is called with (from, to) each time the dragged row passes half of its neighbour.
 */
@Composable
fun <T> ReorderList(
    items: List<T>, key: (T) -> Any, onMove: (Int, Int) -> Unit, spacing: Dp = 8.dp,
    onDragEnd: () -> Unit = {},
    row: @Composable (item: T, handle: Modifier, dragging: Boolean) -> Unit,
) {
    val current by rememberUpdatedState(items)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onDragEnd)
    var dragKey by remember { mutableStateOf<Any?>(null) }
    var dy by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<Any, Int>() }
    val gap = with(LocalDensity.current) { spacing.toPx() }
    val haptic = LocalHapticFeedback.current

    Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
        items.forEach { item ->
            val k = key(item)
            androidx.compose.runtime.key(k) {
            val dragging = k == dragKey
            val handle = Modifier.pointerInput(k) {
                detectDragGestures(
                    onDragStart = { dragKey = k; dy = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                    onDragEnd = { dragKey = null; dy = 0f; end() },
                    onDragCancel = { dragKey = null; dy = 0f; end() },
                ) { change, amount ->
                    change.consume()
                    dy += amount.y
                    val list = current
                    val i = list.indexOfFirst { key(it) == dragKey }
                    if (i < 0) return@detectDragGestures
                    if (dy > 0 && i < list.lastIndex) {
                        val h = (heights[key(list[i + 1])] ?: 0) + gap
                        if (dy > h / 2) { move(i, i + 1); dy -= h }
                    } else if (dy < 0 && i > 0) {
                        val h = (heights[key(list[i - 1])] ?: 0) + gap
                        if (-dy > h / 2) { move(i, i - 1); dy += h }
                    }
                }
            }
            Box(Modifier.onSizeChanged { heights[k] = it.height }.zIndex(if (dragging) 1f else 0f)
                .graphicsLayer {
                    translationY = if (dragging) dy else 0f
                    val s = if (dragging) 1.03f else 1f
                    scaleX = s; scaleY = s
                    alpha = if (dragging) 0.92f else 1f
                }) { row(item, handle, dragging) }
            }
        }
    }
}

/** The grip the owner drags. */
@Composable
fun DragHandle(modifier: Modifier) =
    Box(modifier.size(44.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
        Icon(Icons.Outlined.DragIndicator, tr("Drag", "اسحب"), tint = C.sub, modifier = Modifier.size(26.dp))
    }

fun <T> MutableList<T>.move(from: Int, to: Int) { if (from != to) add(to, removeAt(from)) }
