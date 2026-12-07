package com.mel.jarvis.ui

import com.mel.jarvis.tr
import com.mel.jarvis.Lang

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mel.jarvis.AppState
import com.mel.jarvis.Screen
import com.mel.jarvis.plain
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Saved conversations with Jarvis (shared with the web page): open, rename, delete, search. */
@Composable
fun ChatsScreen(state: AppState) {
    var q by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf<JSONObject?>(null) }
    var renaming by remember { mutableStateOf<JSONObject?>(null) }
    var deleting by remember { mutableStateOf<JSONObject?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(q) { if (q.isNotEmpty()) delay(300); state.loadRecent(q.trim()); loading = false }

    Column(Modifier.fillMaxSize()) {
        Header(tr("Conversations", "المحادثات"), tr("${state.recentChats.size} saved", "${state.recentChats.size} محادثة محفوظة"), { state.back() }, Icons.Outlined.EditNote) {
            state.newChat(); state.back(); if (state.top !is Screen.Chat) state.go(Screen.Chat())
        }
        // search
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp).clip(RoundedCornerShape(50))
            .background(C.glass).border(1.dp, C.stroke, RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, tint = C.sub, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) T(tr("Search conversations…", "ابحث في المحادثات…"), 16, C.sub)
                BasicTextField(q, { q = it }, singleLine = true, cursorBrush = SolidColor(C.teal),
                    textStyle = TextStyle(color = C.text, fontSize = 16.sp), modifier = Modifier.fillMaxWidth())
            }
        }
        val now = System.currentTimeMillis() / 1000.0
        val groups = state.recentChats.groupBy { c ->
            val age = now - c.optDouble("updated")
            when { age < 86400 -> tr("Today", "اليوم"); age < 2 * 86400 -> tr("Yesterday", "أمس"); age < 7 * 86400 -> tr("This week", "هذا الأسبوع"); else -> tr("Older", "أقدم") }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (loading && state.recentChats.isEmpty()) item { SkeletonEvents(6) }
            if (!loading && state.recentChats.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.ChatBubbleOutline, null, tint = C.sub, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(12.dp))
                    T(if (q.isBlank()) tr("No conversations yet", "لا محادثات بعد") else tr("No results", "لا نتائج"), 18, C.sub)
                }
            }
            groups.forEach { (label, list) ->
                item(key = "h-$label") { T(label, 14, C.sub, modifier = Modifier.padding(top = 8.dp, start = 6.dp)) }
                items(list, key = { it.optString("id") }) { c ->
                    ChatRow(c, c.optString("id") == state.session, { state.openChat(c.optString("id")) }, { menu = c })
                }
            }
        }
    }

    menu?.let { c ->
        AlertDialog(onDismissRequest = { menu = null }, containerColor = C.code,
            title = { Text(c.optString("title"), color = C.text, maxLines = 2) },
            text = {
                Column {
                    MenuRow(Icons.Outlined.Edit, tr("Rename", "إعادة تسمية")) { renaming = c; menu = null }
                    MenuRow(Icons.Outlined.DeleteOutline, tr("Delete", "حذف"), C.red) { deleting = c; menu = null }
                }
            }, confirmButton = {}, dismissButton = { TextButton({ menu = null }) { Text(tr("Close", "إغلاق"), color = C.sub) } })
    }
    renaming?.let { c ->
        var title by remember(c) { mutableStateOf(c.optString("title")) }
        AlertDialog(onDismissRequest = { renaming = null }, containerColor = C.code,
            title = { Text(tr("Conversation name", "اسم المحادثة"), color = C.text) },
            text = {
                BasicTextField(title, { title = it }, singleLine = true, cursorBrush = SolidColor(C.teal),
                    textStyle = TextStyle(color = C.text, fontSize = 17.sp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.glass)
                        .border(1.dp, C.stroke, RoundedCornerShape(14.dp)).padding(14.dp))
            },
            confirmButton = {
                TextButton({
                    val id = c.optString("id"); val t = title.trim(); renaming = null
                    if (t.isNotEmpty()) scope.launch {
                        runCatching { state.api.chatRename(id, t) }.onFailure { state.toast = tr("Could not rename", "تعذّرت إعادة التسمية") }
                        if (id == state.session) state.chatTitle = t
                        state.loadRecent(q.trim())
                    }
                }) { Text(tr("Save", "حفظ"), color = C.teal) }
            },
            dismissButton = { TextButton({ renaming = null }) { Text(tr("Cancel", "إلغاء"), color = C.sub) } })
    }
    deleting?.let { c ->
        AlertDialog(onDismissRequest = { deleting = null }, containerColor = C.code,
            title = { Text(tr("Delete the conversation?", "حذف المحادثة؟"), color = C.text) },
            text = { Text(tr("“${c.optString("title")}” and its messages will be deleted from the server for good, in the app and the browser.", "«${c.optString("title")}» ستُحذف مع رسائلها من السيرفر نهائياً، من التطبيق والمتصفح."), color = C.sub) },
            confirmButton = {
                TextButton({
                    val id = c.optString("id"); deleting = null
                    scope.launch {
                        runCatching { state.api.chatDelete(id) }.onSuccess {
                            if (id == state.session) state.newChat()
                            state.toast = tr("Conversation deleted", "حُذفت المحادثة")
                        }.onFailure { state.toast = tr("Could not delete: ${it.message}", "تعذّر الحذف: ${it.message}") }
                        state.loadRecent(q.trim())
                    }
                }) { Text(tr("Delete", "حذف"), color = C.red) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(tr("Cancel", "إلغاء"), color = C.sub) } })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(c: JSONObject, current: Boolean, onOpen: () -> Unit, onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(if (current) C.glassStrong else C.glass)
        .border(1.dp, if (current) C.teal.copy(alpha = 0.5f) else C.stroke, RoundedCornerShape(22.dp))
        .combinedClickable(onClick = onOpen, onLongClick = onMenu).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(if (c.optString("source") == "web") Icons.Outlined.Laptop else Icons.Outlined.PhoneAndroid, null,
            tint = if (current) C.teal else C.sub, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            T(c.optString("title"), 17, weight = FontWeight.Medium, maxLines = 1)
            val last = plain(c.optString("last")).replace('\n', ' ')
            if (last.isNotBlank()) T(last, 14, C.sub, maxLines = 1)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            T(ago(c.optDouble("updated")), 13, C.sub)
            val n = c.optInt("count")
            T(if (!Lang.ar) "$n message" + (if (n == 1) "" else "s") else when (n) { 1 -> "رسالة"; 2 -> "رسالتان"; in 3..10 -> "$n رسائل"; else -> "$n رسالة" }, 12, C.sub)
        }
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable(onClick = onMenu), contentAlignment = Alignment.Center) {
            T("⋮", 20, C.sub)
        }
    }
}

@Composable
private fun MenuRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: androidx.compose.ui.graphics.Color = C.text, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        T(label, 17, color)
    }
}
