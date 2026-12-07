package com.mel.jarvis.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.FlipToFront
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.mel.jarvis.AppState
import com.mel.jarvis.Lang
import com.mel.jarvis.tr
import kotlin.math.roundToInt

/*
 * The home screen as a small design tool. Every section is a block on a snap grid (4 columns, 8 dp rows):
 * in edit mode a block is tapped to select it, dragged to move it, and resized from its corner handles;
 * the properties panel sets its exact size, spacing, card look, text scale, accent colour and layer order.
 * Every change can be undone.
 */

private val MARGIN = 8.dp

/** Grid geometry for the current screen width. */
private class Grid(val cellW: Dp, val unit: Dp, val cellPx: Float, val unitPx: Float)

@Composable
fun HomeGrid(
    state: AppState, editing: Boolean, selected: String?, onSelect: (String?) -> Unit, bottomInset: Dp,
    content: @Composable (item: HomeItem, w: Dp, h: Dp) -> Unit,
) {
    val scroll = rememberScrollState()
    // positions are absolute: the grid runs left to right in both languages (sections get theirs back inside)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val d = LocalDensity.current
            val cellW = (maxWidth - MARGIN * 2) / GRID_COLS
            val unit = GRID_ROW_DP.dp
            val g = Grid(cellW, unit, with(d) { cellW.toPx() }, with(d) { unit.toPx() })
            val shown = state.home.filter { it.visible }
            val rows = shown.maxOfOrNull { it.row + it.h } ?: 0
            // in edit mode leave room below, to drag blocks further down
            val contentH = unit * rows + if (editing) unit * 16 else 8.dp
            val screenH = maxHeight
            state.homeRowsFit = ((screenH - 8.dp) / unit).toInt()
            Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(maxOf(contentH + bottomInset, screenH))
                    .then(if (editing) Modifier.pointerInput(Unit) { detectTapGestures { onSelect(null) } } else Modifier)) {
                    if (editing) GridDots(g)
                    shown.forEach { item ->
                        key(item.id) { Block(state, item, g, editing, item.id == selected, onSelect, content) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GridDots(g: Grid) {
    Canvas(Modifier.fillMaxSize()) {
        val m = MARGIN.toPx()
        val dot = Color.White.copy(alpha = 0.10f)
        var y = 0f
        var r = 0
        while (y < size.height) {
            if (r % 4 == 0) for (c in 0..GRID_COLS) drawCircle(dot, 1.6f, Offset(m + c * g.cellPx, y))
            y += g.unitPx; r++
        }
        for (c in 0..GRID_COLS) drawLine(Color.White.copy(alpha = 0.04f), Offset(m + c * g.cellPx, 0f), Offset(m + c * g.cellPx, size.height), 1f)
    }
}

@Composable
private fun Block(
    state: AppState, item: HomeItem, g: Grid, editing: Boolean, selected: Boolean, onSelect: (String?) -> Unit,
    content: @Composable (HomeItem, Dp, Dp) -> Unit,
) {
    val w = g.cellW * item.w
    val h = g.unit * item.h
    val accent = ACCENTS.getOrElse(item.accent) { ACCENTS[0] }
    val shape = RoundedCornerShape(item.radius.dp)
    Box(Modifier.offset(MARGIN + g.cellW * item.col, g.unit * item.row).size(w, h)) {
        Box(
            Modifier.fillMaxSize().padding(item.gap.dp)
                .then(if (item.glow) Modifier.edgeGlow(accent, item.radius.dp) else Modifier)
                .graphicsLayer { alpha = item.alpha }
                .then(if (item.card) Modifier.clip(shape).background(C.glass) else Modifier)
                .then(if (item.border) Modifier.border(1.dp, accent.copy(alpha = 0.55f), shape) else Modifier)
                .padding(item.pad.dp),
            contentAlignment = Alignment.Center,
        ) {
            val d = LocalDensity.current
            CompositionLocalProvider(
                LocalAccent provides accent,
                LocalDensity provides Density(d.density, d.fontScale * item.text),
                LocalLayoutDirection provides Lang.dir,
            ) {
                val inset = (item.gap * 2 + item.pad * 2).dp
                content(item, (w - inset).coerceAtLeast(0.dp), (h - inset).coerceAtLeast(0.dp))
            }
        }
        if (editing) EditOverlay(state, item, g, selected, onSelect)
    }
}

/** Edit mode: the frame, the name tag, drag-to-move, and (when selected) the four resize handles. */
@Composable
private fun EditOverlay(state: AppState, item: HomeItem, g: Grid, selected: Boolean, onSelect: (String?) -> Unit) {
    val id = item.id
    Box(
        Modifier.fillMaxSize()
            .border(if (selected) 2.dp else 1.dp, if (selected) C.teal else Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
            .background(if (selected) C.teal.copy(alpha = 0.05f) else Color.Transparent)
            .pointerInput(id) { detectTapGestures { onSelect(id) } }
            .pointerInput(id) {
                var start = item
                var acc = Offset.Zero
                detectDragGestures(
                    onDragStart = {
                        start = state.home.firstOrNull { it.id == id } ?: return@detectDragGestures
                        state.checkpoint(); onSelect(id); acc = Offset.Zero
                    },
                    onDrag = { ch, dd ->
                        ch.consume(); acc += dd
                        state.setItem(id, save = false) {
                            it.copy(col = (start.col + (acc.x / g.cellPx).roundToInt()).coerceIn(0, GRID_COLS - it.w),
                                row = (start.row + (acc.y / g.unitPx).roundToInt()).coerceAtLeast(0))
                        }
                    },
                    onDragEnd = { state.saveLayout() }, onDragCancel = { state.saveLayout() },
                )
            },
    ) {
        // name tag, like a frame's name in a design tool
        T(item.section.label + if (item.id != item.section.name) " ·2" else "", 10, if (selected) C.ink else C.text, FontWeight.Medium, maxLines = 1,
            modifier = Modifier.padding(4.dp).clip(RoundedCornerShape(4.dp))
                .background(if (selected) C.teal else Color(0xCC2E3035)).padding(horizontal = 6.dp, vertical = 2.dp))
        if (selected) {
            Handle(state, id, g, left = true, top = true, Modifier.align(Alignment.TopStart))
            Handle(state, id, g, left = false, top = true, Modifier.align(Alignment.TopEnd))
            Handle(state, id, g, left = true, top = false, Modifier.align(Alignment.BottomStart))
            Handle(state, id, g, left = false, top = false, Modifier.align(Alignment.BottomEnd))
            // live size readout
            T("${item.w}×${item.h * GRID_ROW_DP}dp", 10, C.teal, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color(0xE61C1D21)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}

/** A corner handle: drags that corner, snapping to the grid (left/top corners move the block's edge). */
@Composable
private fun Handle(state: AppState, id: String, g: Grid, left: Boolean, top: Boolean, modifier: Modifier) {
    Box(modifier.size(34.dp).pointerInput(id, left, top) {
        var s: HomeItem? = null
        var acc = Offset.Zero
        detectDragGestures(
            onDragStart = { s = state.home.firstOrNull { it.id == id }; state.checkpoint(); acc = Offset.Zero },
            onDrag = { ch, dd ->
                ch.consume(); acc += dd
                val st = s ?: return@detectDragGestures
                val dx = (acc.x / g.cellPx).roundToInt()
                val dy = (acc.y / g.unitPx).roundToInt()
                state.setItem(id, save = false) {
                    var c = st.col; var w = st.w; var r = st.row; var h = st.h
                    if (left) { c = (st.col + dx).coerceIn(0, st.col + st.w - 1); w = st.w + st.col - c }
                    else w = (st.w + dx).coerceIn(1, GRID_COLS - st.col)
                    if (top) { r = (st.row + dy).coerceIn(0, st.row + st.h - MIN_ROWS); h = st.h + st.row - r }
                    else h = (st.h + dy).coerceAtLeast(MIN_ROWS)
                    it.copy(col = c, w = w, row = r, h = h)
                }
            },
            onDragEnd = { state.saveLayout() }, onDragCancel = { state.saveLayout() },
        )
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(Color.White).border(2.dp, C.teal, CircleShape))
    }
}

private const val MIN_ROWS = 3

// --- toolbar -------------------------------------------------------------------------

@Composable
fun EditToolbar(state: AppState, onAdd: () -> Unit, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp))
        .background(Color(0xFF222428)).border(1.dp, C.stroke, RoundedCornerShape(14.dp)).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ToolButton(Icons.AutoMirrored.Outlined.Undo, tr("Undo", "تراجع"), state.undoStack.isNotEmpty()) { state.undo() }
        ToolButton(Icons.AutoMirrored.Outlined.Redo, tr("Redo", "إعادة"), state.redoStack.isNotEmpty()) { state.redo() }
        ToolButton(Icons.Outlined.Add, tr("Add", "إضافة"), true, onAdd)
        ToolButton(Icons.Outlined.FitScreen, tr("Fit", "ملاءمة"), true) { state.fitHome() }
        ToolButton(Icons.Outlined.RestartAlt, tr("Reset", "افتراضي"), true) { state.checkpoint(); state.resetHome() }
        Spacer(Modifier.weight(1f))
        Row(Modifier.clip(RoundedCornerShape(50)).background(C.teal).clickable(onClick = onDone).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Check, null, tint = C.ink, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            T(tr("Done", "تم"), 14, C.ink, FontWeight.Bold)
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Column(Modifier.alpha(if (enabled) 1f else 0.35f).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 7.dp, vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = C.text, modifier = Modifier.size(20.dp))
        T(label, 10, C.sub, maxLines = 1)
    }
}

// --- add panel -----------------------------------------------------------------------

@Composable
fun AddPanel(state: AppState, modifier: Modifier, onPicked: (String) -> Unit, onClose: () -> Unit) {
    PanelShell(modifier, tr("Add a section", "إضافة قسم"), onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            HomeSection.entries.forEach { s ->
                val hidden = state.home.firstOrNull { it.section == s && !it.visible }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPicked(state.addSection(s)) }
                    .padding(vertical = 10.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(s.label, 15, C.text, modifier = Modifier.weight(1f), maxLines = 1)
                    T(if (hidden != null) tr("Show", "إظهار") else tr("Add copy", "إضافة نسخة"), 13, C.teal)
                }
            }
        }
    }
}

// --- properties panel ------------------------------------------------------------------

private val TABS = listOf(tr("Layout", "التخطيط"), tr("Style", "الشكل"), tr("Text", "النص"), tr("Arrange", "الترتيب"))

@Composable
fun PropertiesPanel(state: AppState, id: String, modifier: Modifier, onClose: () -> Unit, onSelect: (String?) -> Unit) {
    val item = state.home.firstOrNull { it.id == id } ?: return
    var tab by remember { mutableIntStateOf(0) }
    fun edit(f: (HomeItem) -> HomeItem) { state.checkpoint(); state.setItem(id, f = f) }
    PanelShell(modifier, item.section.label, onClose) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TABS.forEachIndexed { i, t ->
                    T(t, 13, if (tab == i) C.ink else C.sub, FontWeight.Medium, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (tab == i) C.teal else C.track)
                            .clickable { tab = i }.padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                when (tab) {
                    0 -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Stepper("X", "${item.col}", Modifier.weight(1f), { edit { it.copy(col = (it.col - 1).coerceAtLeast(0)) } }) {
                                edit { it.copy(col = (it.col + 1).coerceAtMost(GRID_COLS - it.w)) } }
                            Stepper("Y", "${item.row * GRID_ROW_DP}", Modifier.weight(1f), { edit { it.copy(row = (it.row - 1).coerceAtLeast(0)) } }) {
                                edit { it.copy(row = it.row + 1) } }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Stepper(tr("W", "ع"), "${item.w}/$GRID_COLS", Modifier.weight(1f), { edit { it.copy(w = (it.w - 1).coerceAtLeast(1)) } }) {
                                edit { it.copy(w = (it.w + 1).coerceAtMost(GRID_COLS - it.col)) } }
                            Stepper(tr("H", "ط"), "${item.h * GRID_ROW_DP}", Modifier.weight(1f), { edit { it.copy(h = (it.h - 1).coerceAtLeast(MIN_ROWS)) } }) {
                                edit { it.copy(h = it.h + 1) } }
                        }
                        SliderRow(state, tr("Padding", "الحشو الداخلي"), item.pad.toFloat(), 0f..40f, "${item.pad}dp") { v -> state.setItem(id, false) { it.copy(pad = v.roundToInt()) } }
                        SliderRow(state, tr("Margin", "الهامش الخارجي"), item.gap.toFloat(), 0f..32f, "${item.gap}dp") { v -> state.setItem(id, false) { it.copy(gap = v.roundToInt()) } }
                    }
                    1 -> {
                        SwitchRow(tr("Card background", "خلفية بطاقة"), item.card) { edit { it.copy(card = !it.card) } }
                        SliderRow(state, tr("Opacity", "الشفافية"), item.alpha, 0.15f..1f, "${(item.alpha * 100).roundToInt()}%") { v -> state.setItem(id, false) { it.copy(alpha = v) } }
                        SliderRow(state, tr("Corner radius", "استدارة الزوايا"), item.radius.toFloat(), 0f..40f, "${item.radius}dp") { v -> state.setItem(id, false) { it.copy(radius = v.roundToInt()) } }
                        SwitchRow(tr("Border", "إطار"), item.border) { edit { it.copy(border = !it.border) } }
                        SwitchRow(tr("Glow", "توهج"), item.glow) { edit { it.copy(glow = !it.glow) } }
                    }
                    2 -> {
                        SliderRow(state, tr("Text size", "حجم النص"), item.text, 0.7f..1.6f, "${(item.text * 100).roundToInt()}%") { v -> state.setItem(id, false) { it.copy(text = (v * 20).roundToInt() / 20f) } }
                        T(tr("Accent colour", "لون التمييز"), 13, C.sub, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ACCENTS.forEachIndexed { i, c ->
                                Box(Modifier.size(32.dp).clip(CircleShape).background(c)
                                    .border(if (item.accent == i) 3.dp else 0.dp, Color.White, CircleShape)
                                    .clickable { edit { it.copy(accent = i) } })
                            }
                        }
                    }
                    else -> {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ArrangeButton(Icons.Outlined.KeyboardArrowUp, tr("Forward", "للأمام")) { state.checkpoint(); state.moveLayer(id, +1) }
                            ArrangeButton(Icons.Outlined.KeyboardArrowDown, tr("Backward", "للخلف")) { state.checkpoint(); state.moveLayer(id, -1) }
                            ArrangeButton(Icons.Outlined.FlipToFront, tr("To front", "للمقدمة")) { state.checkpoint(); state.moveLayer(id, 99) }
                            ArrangeButton(Icons.Outlined.FlipToBack, tr("To back", "للخلفية")) { state.checkpoint(); state.moveLayer(id, -99) }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ArrangeButton(Icons.Outlined.ContentCopy, tr("Duplicate", "تكرار")) { state.checkpoint(); onSelect(state.duplicate(id)) }
                            ArrangeButton(Icons.Outlined.VisibilityOff, tr("Hide", "إخفاء")) { state.checkpoint(); state.hide(id); onSelect(null) }
                            if (item.id != item.section.name)
                                ArrangeButton(Icons.Outlined.DeleteOutline, tr("Delete", "حذف")) { state.checkpoint(); state.remove(id); onSelect(null) }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun PanelShell(modifier: Modifier, title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides Lang.dir) {
        Column(modifier.fillMaxWidth().height(PANEL_H).clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(Color(0xF71C1D21)).border(1.dp, C.stroke, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .pointerInput(Unit) { detectTapGestures { } }) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 3.dp, height = 14.dp).clip(RoundedCornerShape(2.dp)).background(C.teal))
                Spacer(Modifier.width(8.dp))
                T(title, 15, C.text, FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, tr("Close", "إغلاق"), tint = C.sub, modifier = Modifier.size(20.dp))
                }
            }
            content()
        }
    }
}

val PANEL_H = 280.dp

@Composable
private fun Stepper(label: String, value: String, modifier: Modifier, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(modifier.padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(C.track), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clickable(onClick = onMinus), contentAlignment = Alignment.Center) { T("−", 18, C.text) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            T(label, 10, C.sub); T(value, 14, C.text, FontWeight.Bold, maxLines = 1)
        }
        Box(Modifier.size(38.dp).clickable(onClick = onPlus), contentAlignment = Alignment.Center) { T("+", 18, C.text) }
    }
}

/** A slider; the layout is recorded for undo once per drag of the thumb. */
@Composable
private fun SliderRow(state: AppState, label: String, value: Float, range: ClosedFloatingPointRange<Float>, readout: String, onChange: (Float) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 4.dp)) {
        Row { T(label, 13, C.sub, modifier = Modifier.weight(1f)); T(readout, 13, C.text, FontWeight.Medium) }
        Slider(value, { v -> if (!dragging) { dragging = true; state.checkpoint() }; onChange(v) }, valueRange = range,
            onValueChangeFinished = { dragging = false; state.saveLayout() }, modifier = Modifier.height(32.dp),
            colors = SliderDefaults.colors(thumbColor = C.teal, activeTrackColor = C.teal, inactiveTrackColor = C.track))
    }
}

@Composable
private fun SwitchRow(label: String, on: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        T(label, 14, C.text, modifier = Modifier.weight(1f))
        Switch(on, { onToggle() }, colors = SwitchDefaults.colors(checkedTrackColor = C.teal, checkedThumbColor = C.ink,
            uncheckedTrackColor = C.track, uncheckedThumbColor = C.sub, uncheckedBorderColor = C.stroke))
    }
}

@Composable
private fun ArrangeButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.width(78.dp).clip(RoundedCornerShape(12.dp)).background(C.track).clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = C.text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        T(label, 11, C.sub, maxLines = 1)
    }
}
