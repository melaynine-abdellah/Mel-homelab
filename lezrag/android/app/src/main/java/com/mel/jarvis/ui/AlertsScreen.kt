package com.mel.jarvis.ui

import com.mel.jarvis.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mel.jarvis.AppState
import com.mel.jarvis.Screen
import com.mel.jarvis.objects
import com.mel.jarvis.plain
import kotlinx.coroutines.delay
import org.json.JSONObject

private data class Look(val label: String, val color: Color, val icon: ImageVector, val group: Int)

private fun look(kind: String) = when (kind) {
    "alert" -> Look(tr("Alert", "تنبيه"), C.red, Icons.Outlined.WarningAmber, 1)
    "task_failed" -> Look(tr("Failed task", "مهمة فاشلة"), C.red, Icons.Outlined.Close, 1)
    "diagnosis" -> Look(tr("Diagnosis", "تشخيص"), C.amber, Icons.Outlined.Search, 2)
    "resolved" -> Look(tr("Recovery", "تعافٍ"), C.teal, Icons.Outlined.Check, 1)
    "reboot" -> Look(tr("Server restart", "إعادة تشغيل السيرفر"), C.purple, Icons.Outlined.PowerSettingsNew, 1)
    "approval" -> Look(tr("Approve", "موافقة"), C.teal, Icons.Outlined.VerifiedUser, 3)
    else -> Look(kind, C.sub, LezragIcon, 3)
}

@Composable
fun AlertsScreen(state: AppState) {
    var events by remember { mutableStateOf<List<JSONObject>?>(null) }
    var filter by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { state.api.events(80) }.onSuccess { events = it.objects() }.onFailure { if (events == null) state.toast = it.message }
            delay(20_000)
        }
    }
    val active = state.overview.arr("alerts")
    Column(Modifier.fillMaxSize()) {
        Header(tr("Alerts", "التنبيهات"), when (active.size) { 0 -> tr("No active alerts", "لا تنبيهات قائمة"); 1 -> tr("1 active alert", "تنبيه قائم واحد"); 2 -> tr("2 active alerts", "تنبيهان قائمان"); else -> tr("${active.size} active alerts", "${active.size} تنبيهات قائمة") },
            { state.back() }, Icons.Outlined.FilterList) { filter = (filter + 1) % 4 }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(active) { a ->
                GlassCard(Modifier.fillMaxWidth(), border = C.red.copy(alpha = 0.6f), padding = PaddingValues(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircleButton(Icons.Outlined.WarningAmber, {}, size = 60.dp, tint = C.red)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            T(a.optString("message"), 17, weight = FontWeight.Medium)
                            T(sinceText(a.optString("since")), 14, C.sub)
                        }
                        Dot(C.red)
                    }
                }
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(tr("All", "الكل"), tr("Faults", "الأعطال"), tr("Diagnoses", "التشخيصات"), tr("Actions", "الأفعال")).forEachIndexed { i, l ->
                        val on = filter == i
                        T(l, 17, if (on) C.ink else C.text, if (on) FontWeight.Bold else FontWeight.Normal,
                            Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else C.glass)
                                .border(1.dp, if (on) Color.White else C.stroke, RoundedCornerShape(50))
                                .clickable { filter = i }.padding(horizontal = 22.dp, vertical = 10.dp))
                    }
                }
            }
            val shown = events.orEmpty().filter { filter == 0 || look(it.optString("kind")).group == filter }
            if (events == null) item { SkeletonEvents(6) }
            else if (shown.isEmpty()) item { T(tr("Nothing here yet.", "لا شيء هنا بعد."), 16, C.sub, modifier = Modifier.padding(20.dp)) }
            items(shown, key = { it.optInt("id") }) { e -> EventRow(state, e) }
        }
        BottomBar(state, Tab.ALERTS)
    }
}

@Composable
private fun EventRow(state: AppState, e: JSONObject) {
    val l = look(e.optString("kind"))
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 4.dp).size(56.dp).clip(CircleShape).border(1.5.dp, l.color.copy(alpha = 0.8f), CircleShape),
            contentAlignment = Alignment.Center) { Icon(l.icon, null, tint = l.color, modifier = Modifier.size(26.dp)) }
        Spacer(Modifier.width(12.dp))
        GlassCard(Modifier.weight(1f), padding = PaddingValues(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    T(l.label, 18, l.color, FontWeight.Bold, Modifier.weight(1f))
                    T(ago(e.optDouble("ts")), 14, C.sub)
                }
                if (e.optString("kind") == "diagnosis") Diagnosis(state, e)
                else T(e.optString("message"), 17)
            }
        }
    }
}

/** Splits the diagnosis text into the cause / evidence / steps sections the prompt asks for. */
@Composable
private fun Diagnosis(state: AppState, e: JSONObject) {
    val text = plain(e.optString("message"))
    fun section(name: String, vararg next: String): String {
        val start = text.indexOf(name).takeIf { it >= 0 } ?: return ""
        val from = start + name.length
        val end = next.map { text.indexOf(it, from) }.filter { it >= 0 }.minOrNull() ?: text.length
        return text.substring(from, end).trim().trimStart(':', ' ').trim()
    }
    val cause = section(tr("Likely cause", "السبب المرجّح"), tr("Evidence", "الدليل"), tr("Suggested fix", "الحل المقترح"))
    val evidence = section(tr("Evidence", "الدليل"), tr("Suggested fix", "الحل المقترح"))
    val fix = section(tr("Suggested fix", "الحل المقترح"))
    if (cause.isEmpty()) { T(text, 16); return }
    CardLabel(tr("Likely cause", "السبب المرجّح"))
    T(cause, 17)
    if (evidence.isNotEmpty()) {
        CardLabel(tr("Evidence", "الدليل"))
        // a line with no Arabic in it is a log quote: show it as code; the rest is prose
        val (code, prose) = evidence.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .partition { l -> l.none { c -> c in '\u0600'..'\u06FF' } }
        if (prose.isNotEmpty()) T(prose.joinToString("\n"), 15, C.sub)
        if (code.isNotEmpty()) CodeBlock(code.joinToString("\n").trim())
    }
    if (fix.isNotEmpty()) {
        CardLabel(tr("Suggested fix", "الحل المقترح"))
        val steps = fix.lines().map { it.trim() }.filter { Regex("^\\d+[.)-]").containsMatchIn(it) }
        if (steps.isEmpty()) T(fix, 16)
        steps.forEachIndexed { i, s ->
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 3.dp)) {
                Box(Modifier.size(30.dp).clip(CircleShape).background(C.tealDim), contentAlignment = Alignment.Center) { T("${i + 1}", 14, C.teal) }
                Spacer(Modifier.width(10.dp))
                T(s.replace(Regex("^\\d+[.)-]\\s*"), "").substringBefore("→").trim(), 16)
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    PrimaryButton(tr("Ask Lezrag to do it", "اطلب من لزرگ التنفيذ"), LezragIcon, {
        state.go(Screen.Chat(tr("Carry out the suggested fix for the diagnosis “${e.optString("key")}” step by step, and ask for my approval where needed.", "نفّذ الحل المقترح لتشخيص «${e.optString("key")}» خطوة بخطوة، واطلب موافقتي على ما يحتاجها.")))
    }, Modifier.fillMaxWidth())
}

/** "2026-12-05 02:09" (server local time) → "3 h ago", in the app's language. */
private fun sinceText(since: String): String = runCatching {
    val t = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).parse(since)!!.time / 1000.0
    ago(t)
}.getOrDefault(tr("since $since", "منذ $since"))
