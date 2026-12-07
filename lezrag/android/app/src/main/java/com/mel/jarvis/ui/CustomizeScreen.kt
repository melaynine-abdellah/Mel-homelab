package com.mel.jarvis.ui

import com.mel.jarvis.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mel.jarvis.AppState
import org.json.JSONObject

/**
 * Everything the owner arranges by dragging: home sections (with size and visibility),
 * bottom bar tabs, container order, and the terminal's quick command buttons.
 */
@Composable
fun CustomizeScreen(state: AppState) {
    var confirmReset by remember { mutableStateOf(false) }
    var editQuick by remember { mutableIntStateOf(-2) }      // -2 closed, -1 new, else index
    LaunchedEffect(Unit) { state.loadQuick() }

    Column(Modifier.fillMaxSize()) {
        Header(tr("Customize", "تخصيص الواجهة"), tr("Drag ⠿ to reorder", "اسحب ⠿ لتغيير الترتيب"), { state.back() }, Icons.Outlined.RestartAlt) { confirmReset = true }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {

            Section(tr("Home screen", "الشاشة الرئيسية"), tr("Layer order (top of the list = at the back) and visibility. To move, resize and style the sections, open the editor:", "ترتيب الطبقات (أعلى القائمة = في الخلف) والإظهار. لتحريك الأقسام وتغيير حجمها وشكلها، افتح المحرر:"))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.teal)
                .clickable { state.homeEditing = true; state.tab(com.mel.jarvis.Screen.Home) }.padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                T(tr("Edit the home screen layout", "تعديل تصميم الشاشة الرئيسية"), 16, C.ink, FontWeight.Bold)
            }
            ReorderList(state.home, { it.id }, { a, b -> state.home.move(a, b) }, onDragEnd = { state.saveLayout() }) { item, handle, dragging ->
                val i = state.home.indexOf(item)
                Row(rowModifier(dragging, item.visible), verticalAlignment = Alignment.CenterVertically) {
                    DragHandle(handle)
                    Column(Modifier.weight(1f)) {
                        T(item.section.label, 16, if (item.visible) C.text else C.sub, FontWeight.Medium)
                    }
                    Toggle(item.visible) { state.home[i] = item.copy(visible = !item.visible); state.saveLayout() }
                }
            }

            Section(tr("Bottom bar", "الشريط السفلي"), tr("Order the buttons and hide what you don't use. Home and Settings always stay.", "رتّب الأزرار وأخفِ ما لا تستعمله. الرئيسية والإعدادات تبقيان دائماً."))
            ReorderList(state.tabs, { it.first }, { a, b -> state.tabs.move(a, b) }, onDragEnd = { state.saveLayout() }) { (tab, on), handle, dragging ->
                val i = state.tabs.indexOfFirst { it.first == tab }
                Row(rowModifier(dragging, on), verticalAlignment = Alignment.CenterVertically) {
                    DragHandle(handle)
                    Box(Modifier.size(40.dp).clip(CircleShape).background(C.glass), contentAlignment = Alignment.Center) {
                        Icon(tab.icon, null, tint = if (on) C.teal else C.sub, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    T(tab.label, 16, if (on) C.text else C.sub, FontWeight.Medium, modifier = Modifier.weight(1f))
                    if (tab.locked) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Lock, tr("Fixed", "ثابت"), tint = C.sub, modifier = Modifier.size(20.dp))
                    } else Toggle(on) { state.tabs[i] = tab to !on; state.saveLayout() }
                }
            }

            Section(tr("Container order", "ترتيب الحاويات"), tr("They appear in this order on Home, in Containers and in the terminal.", "بهذا الترتيب تظهر في الرئيسية وقائمة الحاويات والطرفية."))
            val cts = containers(state.overview)
            // work on ids so the order survives refreshes of the overview
            LaunchedEffect(cts.map { it.vmid }.toSet()) {
                val ids = cts.map { it.vmid }
                if (ids.isNotEmpty() && CtOrder.ids.toSet() != ids.toSet()) { CtOrder.ids.clear(); CtOrder.ids.addAll(ids) }
            }
            if (cts.isEmpty()) SkeletonList(4)
            else {
                ReorderList(CtOrder.ids.toList(), { it }, { a, b -> CtOrder.ids.move(a, b) }, onDragEnd = { state.saveLayout() }) { vmid, handle, dragging ->
                    val ct = cts.firstOrNull { it.vmid == vmid }
                    Row(rowModifier(dragging, true), verticalAlignment = Alignment.CenterVertically) {
                        DragHandle(handle)
                        Dot(if (ct?.problem == null) C.teal else C.red, 9.dp)
                        Spacer(Modifier.width(12.dp))
                        T(ct?.name ?: "$vmid", 16, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        T("$vmid", 15, C.sub)
                        Spacer(Modifier.width(10.dp))
                    }
                }
            }

            Section(tr("Quick commands", "الأوامر السريعة"), tr("Buttons at the top of the terminal that run a command in one tap. Shared with the web page.", "أزرار في أعلى الطرفية، تنفّذ الأمر بضغطة. مشتركة مع واجهة الويب."))
            ReorderList(state.quick.toList(), { it.optString("label") + "\u0000" + it.optString("command") },
                { a, b -> state.quick.move(a, b) }, onDragEnd = { state.saveQuick() }) { q, handle, dragging ->
                val i = state.quick.indexOf(q)
                Row(rowModifier(dragging, true), verticalAlignment = Alignment.CenterVertically) {
                    DragHandle(handle)
                    Column(Modifier.weight(1f)) {
                        T(q.optString("label"), 16, weight = FontWeight.Medium)
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            T(q.optString("command"), 13, C.sub, mono = true, maxLines = 1, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    IconBtn(Icons.Outlined.Edit, C.sub) { editQuick = i }
                    IconBtn(Icons.Outlined.DeleteOutline, C.red) { state.quick.removeAt(i); state.saveQuick() }
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).border(1.dp, C.stroke, RoundedCornerShape(20.dp))
                .clickable { editQuick = -1 }.padding(16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Add, null, tint = C.teal, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                T(tr("New quick command", "أمر سريع جديد"), 16, C.teal)
            }
            Spacer(Modifier.height(30.dp))
        }
    }

    if (confirmReset) AlertDialog(onDismissRequest = { confirmReset = false }, containerColor = C.code,
        title = { Text(tr("Reset the layout?", "الترتيب الأصلي؟"), color = C.text) },
        text = { Text(tr("Puts the Home sections, bottom bar and container order back as they were. Quick commands don't change.", "يعيد أقسام الرئيسية والشريط السفلي وترتيب الحاويات كما كانت. الأوامر السريعة لا تتغيّر."), color = C.sub) },
        confirmButton = { TextButton({ state.resetLayout(); confirmReset = false; state.toast = tr("Layout reset", "أُعيد الترتيب الأصلي") }) { Text(tr("Reset", "إعادة"), color = C.teal) } },
        dismissButton = { TextButton({ confirmReset = false }) { Text(tr("Cancel", "إلغاء"), color = C.sub) } })

    if (editQuick > -2) {
        val old = state.quick.getOrNull(editQuick)
        var label by remember(editQuick) { mutableStateOf(old?.optString("label") ?: "") }
        var cmd by remember(editQuick) { mutableStateOf(old?.optString("command") ?: "") }
        AlertDialog(onDismissRequest = { editQuick = -2 }, containerColor = C.code,
            title = { Text(if (old == null) tr("New quick command", "أمر سريع جديد") else tr("Edit command", "تعديل الأمر"), color = C.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Input(label, { label = it }, tr("Name, e.g. Disk", "الاسم، مثلاً: المساحة"))
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Input(cmd, { cmd = it }, "df -h", mono = true)
                    }
                }
            },
            confirmButton = {
                TextButton({
                    if (label.isNotBlank() && cmd.isNotBlank()) {
                        val o = JSONObject().put("label", label.trim()).put("command", cmd.trim())
                        if (old == null) state.quick.add(o) else state.quick[editQuick] = o
                        state.saveQuick()
                    }
                    editQuick = -2
                }) { Text(tr("Save", "حفظ"), color = C.teal) }
            },
            dismissButton = { TextButton({ editQuick = -2 }) { Text(tr("Cancel", "إلغاء"), color = C.sub) } })
    }
}

@Composable
private fun Section(title: String, sub: String) {
    Column(Modifier.padding(top = 14.dp, bottom = 2.dp)) {
        T(title, 19, weight = FontWeight.Bold)
        T(sub, 14, C.sub)
    }
}

private fun rowModifier(dragging: Boolean, on: Boolean) = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
    .background(if (dragging) Color(0xFF263230) else C.glass)
    .border(1.dp, if (dragging) C.teal.copy(alpha = 0.7f) else if (on) C.stroke else C.stroke.copy(alpha = 0.06f), RoundedCornerShape(20.dp))
    .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)

@Composable
private fun Choice(label: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else C.glass)
        .border(1.dp, if (on) Color.White else C.stroke, RoundedCornerShape(50)).clickable(onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 6.dp)) {
        T(label, 13, if (on) C.ink else C.text, if (on) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
private fun Toggle(on: Boolean, onClick: () -> Unit) =
    IconBtn(if (on) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, if (on) C.teal else C.sub, onClick)

@Composable
private fun IconBtn(icon: ImageVector, tint: Color, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Input(value: String, onValue: (String) -> Unit, hint: String, mono: Boolean = false) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.glass).border(1.dp, C.stroke, RoundedCornerShape(14.dp)).padding(14.dp)) {
        if (value.isEmpty()) T(hint, 15, C.sub, mono = mono)
        BasicTextField(value, onValue, cursorBrush = SolidColor(C.teal),
            textStyle = TextStyle(color = C.text, fontSize = 16.sp, fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default),
            modifier = Modifier.fillMaxWidth())
    }
}
