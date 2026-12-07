package com.mel.jarvis.ui

import com.mel.jarvis.tr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.mel.jarvis.AppState
import kotlinx.coroutines.launch
import org.json.JSONObject

private val TOOL_TITLE = mapOf(
    "rollback_container" to (tr("Snapshot restore", "استرجاع لقطة") to tr("Restore the container", "استرجاع الحاوية")),
    "force_stop_container" to (tr("Force stop", "إيقاف قسري") to tr("Stop the container now", "إيقاف الحاوية فوراً")),
    "delete_snapshot" to (tr("Delete snapshot", "حذف لقطة") to tr("Delete snapshot", "حذف لقطة")),
    "propose_runbook_change" to (tr("Runbook change", "تعديل دفتر تشغيل") to tr("Update runbook", "تحديث دفتر")),
    "run_command" to (tr("Run a command", "تنفيذ أمر") to tr("Run a command", "تنفيذ أمر")),
)

@Composable
fun ApprovalScreen(state: AppState, id: String) {
    var a by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun load() { runCatching { state.api.approval(id) }.onSuccess { a = it; err = null }.onFailure { err = it.message } }
    LaunchedEffect(id) { load() }

    fun decide(approve: Boolean) {
        val go = {
            busy = true
            scope.launch {
                runCatching { state.api.decide(id, approve) }
                    .onSuccess { state.toast = if (approve) tr("Approved", "تمت الموافقة") else tr("Request denied", "رُفض الطلب") }
                    .onFailure { state.toast = it.message }
                load(); busy = false; state.refresh()
            }
            Unit
        }
        if (approve) state.authenticate(tr("Approve Lezrag's request $id", "الموافقة على طلب لزرگ $id")) { go() } else go()
    }

    val tool = a?.optString("tool") ?: ""
    val (kind, verb) = TOOL_TITLE[tool] ?: (tr("Approval request", "طلب موافقة") to tool)
    val args = a?.optJSONObject("args") ?: JSONObject()
    val isCmd = tool == "run_command"
    val vmid = if (isCmd) args.optString("target").toIntOrNull() ?: 0 else args.optInt("vmid", 0)
    val ct = containers(state.overview).firstOrNull { it.vmid == vmid }
    val status = a?.optString("status") ?: ""
    val pending = status == "pending"

    Column(Modifier.fillMaxSize()) {
        Header(tr("Approval request", "طلب موافقة"), kind, null, Icons.Outlined.Close) { state.back() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (a == null) {
                if (err != null) T(tr("Could not load the request: $err", "تعذّر تحميل الطلب: $err"), 16, C.sub, modifier = Modifier.padding(20.dp))
                else { LezragLoader(); SkeletonCard(picture = false); SkeletonLines(4) }
                return@Column
            }
            val title = when (tool) {
                "rollback_container" -> "$verb ${ct?.name ?: vmid}"
                "propose_runbook_change" -> "$verb ${args.optString("name")}"
                "run_command" -> if (vmid > 0) tr("Command in ${ct?.name ?: vmid}", "أمر داخل ${ct?.name ?: vmid}") else tr("Command on the server", "أمر على السيرفر")
                else -> verb + if (vmid > 0) " ${ct?.name ?: vmid}" else ""
            }
            // headline card with the countdown ring
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T(title, 22, weight = FontWeight.Bold)
                        when (tool) {
                            "rollback_container" -> T(tr("To snapshot ${args.optString("snapshot")}", "إلى اللقطة ${args.optString("snapshot")}"), 16, C.sub)
                            "propose_runbook_change" -> DiffCount(a!!.optString("diff"))
                            "run_command" -> T(if (vmid > 0) tr("Container $vmid · root", "الحاوية $vmid · root") else "host · root", 16, C.sub)
                            else -> if (vmid > 0) T(tr("Container $vmid", "الحاوية $vmid"), 16, C.sub)
                        }
                        if (!pending) Pill(STATUS[status] ?: status, if (status == "done") C.teal else if (status == "running") C.amber else C.red,
                            Modifier.padding(top = 10.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    if (pending) Ring(a!!.optDouble("expires"), a!!.optDouble("created"), 128.dp)
                }
            }
            if (vmid > 0) GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircleButton(Icons.Outlined.ViewInAr, {}, size = 52.dp, tint = C.teal)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        T(tr("Target container", "الحاوية المستهدفة"), 14, C.sub)
                        T("$vmid · ${ct?.name ?: ""}", 18, weight = FontWeight.Medium)
                    }
                    if (ct != null) Pill(if (ct.running) tr("Running", "تعمل") else tr("Stopped", "متوقفة"), if (ct.running) C.teal else C.red, dot = true)
                }
            }
            if (isCmd) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CardLabel(tr("The command that will run", "الأمر الذي سيُنفَّذ"))
                        CodeBlock(args.optString("command"))
                    }
                }
                args.optString("reason").takeIf { it.isNotBlank() }?.let {
                    GlassCard(Modifier.fillMaxWidth()) { Column { CardLabel(tr("Why", "لماذا")); T(it, 17) } }
                }
                if (pending) GlassCard(Modifier.fillMaxWidth(), border = C.amber.copy(alpha = 0.45f)) {
                    T(tr("It runs as root exactly as written, with no snapshot first. Read the command carefully before approving.", "يُنفَّذ بصلاحيات root كما هو مكتوب، ولا تُؤخذ لقطة قبله. اقرأ الأمر جيداً قبل الموافقة."), 16)
                }
            } else if (tool == "propose_runbook_change") {
                DiffCard(args.optString("name"), a!!.optString("diff"))
                args.optString("reason").takeIf { it.isNotBlank() }?.let {
                    GlassCard(Modifier.fillMaxWidth()) { Column { CardLabel(tr("Why this change", "لماذا هذا التعديل")); T(it, 17) } }
                }
                GlassCard(Modifier.fillMaxWidth()) { CardLabel(tr("Approving only saves the runbook; it doesn't run its steps.", "الموافقة تحفظ الدفتر فقط ولا تنفّذ خطواته.")) }
            } else {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CardLabel(tr("What will happen", "ماذا سيحدث"))
                        T(WHAT[tool] ?: a!!.optString("description"), 17)
                    }
                }
                if (tool in setOf("rollback_container", "force_stop_container")) GlassCard(Modifier.fillMaxWidth(), border = C.teal.copy(alpha = 0.35f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.PhotoCamera, null, tint = C.teal, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(14.dp))
                        T(tr("Before running, Lezrag takes an automatic snapshot of the current state, so you can go back to it.", "قبل التنفيذ يأخذ لزرگ لقطة تلقائية للحالة الحالية، فيمكنك العودة إليها."), 16)
                    }
                }
            }
            a!!.optString("result").takeIf { it.isNotBlank() && it != "null" }?.let { res ->
                val out = if (isCmd) runCatching { org.json.JSONObject(res) }.getOrNull() else null
                if (out != null) {
                    T(tr("Result · exit ${out.optInt("exit_code")}", "النتيجة · exit ${out.optInt("exit_code")}"), 15, if (out.optInt("exit_code") == 0) C.teal else C.red)
                    CodeBlock(out.optString("output").ifBlank { tr("(no output)", "(لا مخرجات)") }.takeLast(4000))
                } else CodeBlock(res.take(1200))
            }
            Spacer(Modifier.height(8.dp))
        }
        if (a != null && pending) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PrimaryButton(if (busy) tr("Running…", "جارٍ التنفيذ…") else tr("Approve", "موافقة"), Icons.Outlined.Fingerprint, { if (!busy) decide(true) }, Modifier.weight(1.15f))
                OutlineButton(tr("Deny", "رفض"), C.red, Icons.Outlined.Close, { if (!busy) decide(false) }, Modifier.weight(1f))
            }
            if (state.prefs.biometric) T(tr("Approving needs your fingerprint", "الموافقة تتطلب بصمتك"), 14, C.sub, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                align = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

private val STATUS = mapOf("done" to tr("Done", "نُفّذ"), "failed" to tr("Failed", "فشل التنفيذ"), "denied" to tr("Denied", "مرفوض"), "expired" to tr("Expired", "انتهت المهلة"), "running" to tr("Running", "جارٍ التنفيذ"))

private val WHAT = mapOf(
    "rollback_container" to tr("The container stops and goes back to the snapshot. Every change since the snapshot is lost, then it starts again.", "ستتوقف الحاوية وتعود إلى حالة اللقطة. كل التغييرات بعد اللقطة ستضيع، ثم تعمل من جديد."),
    "force_stop_container" to tr("The container stops at once without a clean shutdown, like pulling the plug. Unsaved data may be lost.", "ستتوقف الحاوية فوراً دون إغلاق منظّم، كفصل الكهرباء. قد تضيع البيانات غير المحفوظة."),
    "delete_snapshot" to tr("The snapshot is deleted for good; you won't be able to go back to it.", "ستُحذف اللقطة نهائياً ولن تستطيع العودة إليها."),
)

@Composable
private fun Ring(expires: Double, created: Double, size: Dp) {
    val text = countdown(expires)
    val total = (expires - created).coerceAtLeast(1.0)
    val left = (expires - System.currentTimeMillis() / 1000.0).coerceIn(0.0, total)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            drawArc(Color.White.copy(alpha = 0.08f), 0f, 360f, false, style = Stroke(10f))
            drawArc(C.amber, -90f, (360 * left / total).toFloat(), false, style = Stroke(12f, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(text, 30, weight = FontWeight.Light)
            T(tr("left", "متبقية"), 13, C.sub)
        }
    }
}

@Composable
private fun DiffCount(diff: String) {
    val lines = diff.lines()
    val plus = lines.count { it.startsWith("+") && !it.startsWith("+++") }
    val minus = lines.count { it.startsWith("-") && !it.startsWith("---") }
    Row { T("+$plus", 18, C.teal); Spacer(Modifier.width(10.dp)); T("−$minus", 18, C.red) }
}

@Composable
private fun DiffCard(name: String, diff: String) {
    Column(Modifier.fillMaxWidth().glass()) {
        Row(Modifier.fillMaxWidth().background(C.glass).padding(horizontal = 20.dp, vertical = 14.dp)) {
            T(tr("Changes", "التغييرات"), 15, C.sub, modifier = Modifier.weight(1f))
            T("runbooks/$name.md", 15, C.sub)
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(Modifier.fillMaxWidth().background(C.code).padding(vertical = 8.dp)) {
                diff.lines().filterNot { it.startsWith("---") || it.startsWith("+++") || it.startsWith("@@") }.forEach { l ->
                    val (bg, fg) = when {
                        l.startsWith("+") -> Color(0xFF173F35) to Color(0xFF7FE8C8)
                        l.startsWith("-") -> Color(0xFF3B2A2D) to Color(0xFFF59A9A)
                        else -> Color.Transparent to Color(0xFFB8C9C6)
                    }
                    T(l.ifBlank { " " }, 14, fg, mono = true, modifier = Modifier.fillMaxWidth().background(bg)
                        .padding(horizontal = 16.dp, vertical = 5.dp))
                }
            }
        }
    }
}
