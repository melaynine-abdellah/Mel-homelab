package com.mel.jarvis.ui

import com.mel.jarvis.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mel.jarvis.AppState
import com.mel.jarvis.Screen
import com.mel.jarvis.objects
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun ContainersScreen(state: AppState) {
    val cts = containers(state.overview)
    Column(Modifier.fillMaxSize()) {
        Header(tr("Containers", "الحاويات"), tr("Actions", "الأفعال"), { state.back() }, null)
        OfflineBanner(state)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.overview == null) repeat(4) { SkeletonCard() }
            cts.forEach { ct ->
                val bad = ct.problem != null
                GlassCard(Modifier.fillMaxWidth(), border = if (bad) C.red.copy(alpha = 0.55f) else C.stroke,
                    padding = PaddingValues(18.dp), onClick = { state.go(Screen.Container(ct.vmid)) }) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1C1D21))
                                .border(1.dp, C.stroke, RoundedCornerShape(12.dp))) { ContainerHero(ct, Modifier.fillMaxSize()) }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                T(ct.name, 19, weight = FontWeight.Medium)
                                T("${ct.vmid} · ${ct.ip ?: "—"}", 14, C.sub)
                            }
                            Pill(ct.problem ?: tr("Running", "تعمل"), if (bad) C.red else C.teal, dot = true, size = 13)
                        }
                        if (ct.describe().isNotEmpty()) { Spacer(Modifier.height(10.dp)); T(ct.describe(), 14, C.sub, maxLines = 3) }
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Column(Modifier.weight(1f)) { T(tr("RAM ${pct(ct.ramPct)}", "الرام ${pct(ct.ramPct)}"), 13, C.sub); Bar((ct.ramPct / 100).toFloat()) }
                            Column(Modifier.weight(1f)) { T(tr("Disk ${pct(ct.diskPct)}", "القرص ${pct(ct.diskPct)}"), 13, C.sub); Bar((ct.diskPct / 100).toFloat()) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        BottomBar(state, Tab.ACTIONS)
    }
}

@Composable
fun ContainerScreen(state: AppState, vmid: Int) {
    Column(Modifier.fillMaxSize()) {
        ContainerBody(state, vmid, Modifier.weight(1f), onBack = { state.back() })
        BottomBar(state, Tab.ACTIONS)
    }
}

/**
 * A container's page without the tab bar: its own screen, or opened in place on the home screen.
 * [hero] draws the container at the top; without it, [topGap] leaves empty room there (the home scene,
 * zoomed onto the building, shows through) that the content scrolls up over.
 */
@Composable
fun ContainerBody(state: AppState, vmid: Int, modifier: Modifier, hero: Boolean = true,
                  topGap: androidx.compose.ui.unit.Dp = 0.dp, onBack: () -> Unit) {
    var d by remember { mutableStateOf<JSONObject?>(null) }
    var logs by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, String>?>(null) }   // action to label
    var busy by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    suspend fun load() { runCatching { state.api.container(vmid) }.onSuccess { d = it }.onFailure { state.toast = it.message } }
    LaunchedEffect(vmid) {
        load()
        logs = runCatching { state.api.logs(vmid) }.getOrElse { tr("Could not read the logs: ${it.message}", "تعذّر قراءة السجلات: ${it.message}") }
    }
    val ct = containers(state.overview).firstOrNull { it.vmid == vmid }
    val running = d?.optString("status")?.let { it == "running" } ?: ct?.running ?: true
    val self = vmid == 202

    fun act(action: String, name: String = "") {
        busy = action
        scope.launch {
            runCatching { state.api.action(vmid, action, name) }
                .onSuccess { r ->
                    val res = r.optJSONObject("result")
                    val pending = res?.optString("pending_approval").orEmpty()
                    if (pending.isNotBlank()) state.go(Screen.Approval(pending))
                    else state.toast = tr("Done: ${ACTION_LABEL[action]}", "تم: ${ACTION_LABEL[action]}")
                }
                .onFailure { state.toast = it.message }
            busy = null
            load(); state.refresh()
        }
    }

    Column(modifier) {
        Header(d?.optString("name") ?: ct?.name ?: "…", tr("Container $vmid", "الحاوية $vmid"), onBack, Icons.Outlined.Tune) { state.go(Screen.Chat(tr("How is container $vmid?", "ما حالة الحاوية $vmid؟"))) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            if (hero) Box(Modifier.fillMaxWidth().height(300.dp)) {
                (ct ?: Ct(vmid, d?.optString("name") ?: "", running, 0.0, 0.0, null, "", null)).let {
                    ContainerHero(it, Modifier.fillMaxSize().padding(bottom = 24.dp))
                }
                GlassCard(Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomLeft).padding(start = 4.dp, bottom = 8.dp), fill = Color(0xE61C1D21), padding = PaddingValues(16.dp)) {
                    Column {
                        T(tr("RAM ", "رام ") + "\u2066${d?.optDouble("ram_used_gib") ?: "—"} / ${d?.optDouble("ram_total_gib")?.let { "%.0f".format(it) } ?: "—"} GiB\u2069", 17)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.clip(RoundedCornerShape(50)).background(C.glass).border(1.dp, C.stroke, RoundedCornerShape(50))
                            .clickable { scope.launch { logs = runCatching { state.api.logs(vmid) }.getOrElse { it.message } } }
                            .padding(horizontal = 26.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Outlined.Notes, null, tint = C.text, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            T(tr("Logs", "السجلات"), 17, weight = FontWeight.Medium)
                        }
                    }
                }
            }
            else Spacer(Modifier.height(topGap))
            ServerPower(state, vmid)
            ct?.describe()?.takeIf { it.isNotEmpty() }?.let { about ->
                GlassCard(Modifier.fillMaxWidth().padding(top = 4.dp), padding = PaddingValues(16.dp)) {
                    Column { CardLabel(tr("What it's for", "وظيفته")); Spacer(Modifier.height(4.dp)); T(about, 15) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill(if (running) tr("Running", "تعمل") else tr("Stopped", "متوقفة"), if (running) C.teal else C.red, dot = true)
                Spacer(Modifier.weight(1f))
                val ip = ct?.ip ?: "—"
                T("IP $ip · " + tr("uptime", "مدة التشغيل") + " ${d?.optString("uptime") ?: "—"}", 15, C.sub)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Metric(tr("RAM", "الرام"), d?.optDouble("ram_pct") ?: ct?.ramPct ?: 0.0, Modifier.weight(1f))
                Metric(tr("Disk", "القرص"), d?.optDouble("disk_pct") ?: ct?.diskPct ?: 0.0, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                ActionButton(tr("Start", "تشغيل"), Icons.Outlined.PlayArrow, C.teal, enabled = !running) { act("start") }
                ActionButton(tr("Off", "إيقاف"), Icons.Outlined.Stop, C.red, enabled = running && !self) { confirm = "shutdown" to tr("Stop the container", "إيقاف الحاوية") }
                ActionButton(tr("Restart", "إعادة تشغيل"), Icons.Outlined.Refresh, C.amber, enabled = running && !self) { confirm = "reboot" to tr("Restart the container", "إعادة تشغيل الحاوية") }
                ActionButton(tr("Snapshot", "لقطة"), Icons.Outlined.PhotoCamera, C.teal) { act("snapshot") }
                ActionButton(tr("Terminal", "طرفية"), Icons.Outlined.Terminal, C.text, enabled = running) {
                    state.go(com.mel.jarvis.Screen.Terminal("$vmid"))
                }
            }
            busy?.let { T(tr("${ACTION_LABEL[it]}…", "جارٍ ${ACTION_LABEL[it]}…"), 15, C.teal, modifier = Modifier.padding(bottom = 10.dp)) }
            // its web services: open them in the app's browser to check them
            val ip = ct?.ip
            val web = services(state.overview).filter { ip != null && it.address.startsWith("$ip:") &&
                it.address.substringAfterLast(':') !in setOf("3306", "5432", "6379", "9000", "443") }
            if (web.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                web.forEach { s ->
                    Row(Modifier.clip(RoundedCornerShape(50)).background(C.glass).border(1.dp, C.stroke, RoundedCornerShape(50))
                        .clickable { state.go(Screen.Browser(s.address)) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Icon(Icons.Outlined.Public, null, tint = if (s.up) C.teal else C.red, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        T(s.name, 15)
                    }
                }
            }
            val snaps = (d?.opt("snapshots") as? org.json.JSONArray)?.objects().orEmpty().reversed()
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardLabel(tr("Snapshots", "اللقطات"))
                    if (snaps.isEmpty()) T(tr("No snapshots for this container.", "لا لقطات لهذه الحاوية."), 16, C.sub)
                    snaps.take(6).forEach { s ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                T(s.optString("name"), 18)
                                T(s.optString("time"), 14, C.sub)
                            }
                            if (!self) T(tr("Restore", "استرجاع"), 17, C.amber, FontWeight.Medium,
                                Modifier.clip(RoundedCornerShape(50)).background(C.glass).border(1.dp, C.stroke, RoundedCornerShape(50))
                                    .clickable { act("rollback", s.optString("name")) }.padding(horizontal = 20.dp, vertical = 10.dp))
                        }
                    }
                }
            }
            SectionTitle(tr("Last log lines", "آخر سطور السجل"))
            val lg = logs
            if (lg == null) SkeletonCode()
            else CodeBlock(lg.takeLast(2500).ifBlank { tr("No warnings or errors in the log.", "لا تحذيرات أو أخطاء في السجل.") })
            Spacer(Modifier.height(12.dp))
        }
    }
    confirm?.let { (action, label) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = C.glass, titleContentColor = C.text, textContentColor = C.sub,
            title = { T(label + tr("?", "؟"), 20, weight = FontWeight.Bold) },
            text = { T(tr("Container $vmid will stop for a moment. The action is logged and you get a notification.", "الحاوية $vmid ستتوقف مؤقتاً. يُسجَّل الفعل ويصلك إشعار."), 16, C.sub) },
            confirmButton = { TextButton({ confirm = null; act(action) }) { T(tr("Yes", "نعم"), 17, C.teal) } },
            dismissButton = { TextButton({ confirm = null }) { T(tr("Cancel", "إلغاء"), 17, C.sub) } },
        )
    }
}

private val ACTION_LABEL = mapOf("start" to tr("Starting", "التشغيل"), "shutdown" to tr("Stopping", "الإيقاف"), "reboot" to tr("Restarting", "إعادة التشغيل"),
    "snapshot" to tr("Taking a snapshot", "أخذ لقطة"), "rollback" to tr("Requesting a restore", "طلب الاسترجاع"))

@Composable
private fun Metric(label: String, v: Double, modifier: Modifier) {
    GlassCard(modifier, padding = PaddingValues(horizontal = 18.dp, vertical = 16.dp)) {
        Column {
            CardLabel(label)
            T(pct(v), 30, weight = FontWeight.Bold, modifier = Modifier.padding(vertical = 4.dp))
            Bar((v / 100).toFloat(), if (v >= 90) C.red else if (v >= 75) C.amber else C.teal)
        }
    }
}

@Composable
private fun ActionButton(label: String, icon: ImageVector, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Column(Modifier.alpha(if (enabled) 1f else 0.35f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(color.copy(alpha = 0.10f)).border(1.dp, color.copy(alpha = 0.30f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = color, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(8.dp))
        T(label, 15, C.sub)
    }
}


/** This server's estimated power and CPU share, with the machine's hottest core (shared by all servers). */
@Composable
private fun ServerPower(state: AppState, vmid: Int) {
    var h by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(vmid) {
        while (true) { runCatching { state.api.hardware(10) }.onSuccess { h = it }; kotlinx.coroutines.delay(30_000) }
    }
    val me = (h?.optJSONArray("containers"))?.objects()?.firstOrNull { it.optInt("vmid") == vmid }
    GlassCard(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), onClick = { state.go(Screen.Hardware) }, padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T(me?.let { "%.2f W".format(it.optDouble("watts")) } ?: "–", 20, C.teal, FontWeight.Bold)
                T(tr("power (estimate)", "الطاقة (تقدير)"), 12, C.sub)
            }
            Column(Modifier.weight(1f)) {
                T(me?.let { "%.1f%%".format(it.optDouble("cpu_share")) } ?: "–", 20, weight = FontWeight.Bold)
                T(tr("of the CPU", "من المعالج"), 12, C.sub)
            }
            Column(Modifier.weight(1f)) {
                val c = h?.optDouble("cpu_max_c") ?: 0.0
                T(if (h == null) "–" else "${c.toInt()}°C", 20, heatColor(c), FontWeight.Bold)
                T(tr("CPU (shared)", "المعالج (مشترك)"), 12, C.sub)
            }
        }
    }
}
