package com.mel.jarvis.ui

import com.mel.jarvis.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mel.jarvis.AppState
import org.json.JSONObject

private val CARD_STATUS = mapOf("done" to tr("Done", "نُفّذ"), "failed" to tr("Failed", "فشل التنفيذ"), "denied" to tr("You denied it", "رفضته"),
    "expired" to tr("Expired", "انتهت المهلة"), "running" to tr("Running", "جارٍ التنفيذ"))

/** A request from Jarvis, shown inside the conversation: what it wants to run, approve / deny. */
@Composable
fun ApprovalCard(state: AppState, id: String) {
    var a by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(id, reload) {
        runCatching { state.api.approval(id) }.onSuccess { a = it; err = null }.onFailure { err = it.message }
    }

    val status = a?.optString("status") ?: ""
    val pending = status == "pending"
    val border = when (status) { "pending" -> C.amber; "done" -> C.teal; "" -> C.stroke; else -> C.red }

    GlassCard(Modifier.fillMaxWidth(), border = border.copy(alpha = 0.55f)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, null, tint = C.amber, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                T(tr("Approval request · $id", "طلب موافقة · $id"), 16, C.amber, FontWeight.Bold, modifier = Modifier.weight(1f))
                if (pending) T(countdown(a!!.optDouble("expires")), 15, C.sub)
                else if (status.isNotEmpty()) Pill(CARD_STATUS[status] ?: status, border, size = 13)
            }
            val d = a
            if (d == null) {
                if (err != null) T(tr("Could not load the request: $err", "تعذّر تحميل الطلب: $err"), 15, C.sub)
                else SkeletonLines(3)
                return@Column
            }
            val args = d.optJSONObject("args") ?: JSONObject()
            if (d.optString("tool") == "run_command") {
                val target = args.optString("target")
                T(if (target == "host") tr("Command on the server (root)", "أمر على السيرفر (root)") else tr("Command in container $target (root)", "أمر داخل الحاوية $target (root)"), 17, weight = FontWeight.Medium)
                args.optString("reason").takeIf { it.isNotBlank() }?.let { T(it, 15, C.sub) }
                CodeBlock(args.optString("command"))
            } else {
                T(d.optString("tool"), 17, weight = FontWeight.Medium)
                T(d.optString("plan").lines().drop(1).joinToString("\n").take(600), 15, C.sub)
            }
            // what happened after the decision
            d.optString("result").takeIf { it.isNotBlank() && it != "null" }?.let { res ->
                val out = runCatching { JSONObject(res) }.getOrNull()
                if (out != null && out.has("output")) {
                    T(tr("Result · exit ${out.optInt("exit_code")}", "النتيجة · exit ${out.optInt("exit_code")}"), 14, if (out.optInt("exit_code") == 0) C.teal else C.red)
                    CodeBlock(out.optString("output").ifBlank { tr("(no output)", "(لا مخرجات)") }.takeLast(3000))
                } else CodeBlock(res.take(1500))
            }
            if (pending) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(if (state.chatBusy) tr("Running…", "جارٍ التنفيذ…") else tr("Approve", "موافقة"), Icons.Outlined.Fingerprint, {
                        if (!state.chatBusy) state.decideInChat(id, true) { reload++ }
                    }, Modifier.weight(1.2f))
                    OutlineButton(tr("Deny", "رفض"), C.red, Icons.Outlined.Close, {
                        if (!state.chatBusy) state.decideInChat(id, false) { reload++ }
                    }, Modifier.weight(1f))
                }
            }
        }
    }
}
