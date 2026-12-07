package com.mel.jarvis.ui

import com.mel.jarvis.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mel.jarvis.AppState
import com.mel.jarvis.TermEntry
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * The owner's own terminal: one root command at a time, on the host or in a container.
 * Locked behind the fingerprint (once per app visit); every command is audited on the server.
 */
@Composable
fun TerminalScreen(state: AppState, initialTarget: String?) {
    LaunchedEffect(initialTarget) { if (initialTarget != null) state.termTarget = initialTarget }
    Column(Modifier.fillMaxSize().imePadding()) {
        Header(tr("Terminal", "الطرفية"), tr("Direct root commands", "أوامر root مباشرة"), { state.back() }, Icons.Outlined.DeleteSweep) { state.term.clear() }
        if (!state.termUnlocked) Locked(state) else Console(state)
    }
}

@Composable
private fun Locked(state: AppState) {
    LaunchedEffect(Unit) { state.unlockTerminal() }
    Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Icon(Icons.Outlined.Terminal, null, tint = C.teal, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        T(tr("Terminal locked", "الطرفية مقفلة"), 22, weight = FontWeight.Bold)
        T(tr("Commands run as root on the server. Unlock with your fingerprint.", "الأوامر تعمل بصلاحيات root على السيرفر. افتحها ببصمتك."), 16, C.sub,
            align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
        PrimaryButton(tr("Unlock with fingerprint", "فتح بالبصمة"), Icons.Outlined.Fingerprint, { state.unlockTerminal() }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Console(state: AppState) {
    var input by remember { mutableStateOf("") }
    var histIdx by remember { mutableStateOf(-1) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    LaunchedEffect(state.term.size) { if (state.term.isNotEmpty()) list.animateScrollToItem(state.term.lastIndex) }
    LaunchedEffect(Unit) { state.loadQuick() }

    // where commands run: the host or one container
    val targets = listOf("host" to tr("Server", "السيرفر")) + containers(state.overview).map { "${it.vmid}" to "${it.vmid} · ${it.name}" }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        targets.forEach { (id, label) ->
            val on = id == state.termTarget
            Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else C.glass)
                .border(1.dp, if (on) Color.White else C.stroke, RoundedCornerShape(50))
                .clickable { state.termTarget = id }.padding(horizontal = 16.dp, vertical = 9.dp)) {
                T(label, 15, if (on) C.ink else C.text, if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }

    // quick commands: tap to run (edit and reorder them in Settings › Customize)
    if (state.quick.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.quick.forEach { q ->
            Box(Modifier.clip(RoundedCornerShape(50)).border(1.dp, C.teal.copy(alpha = 0.45f), RoundedCornerShape(50))
                .clickable(enabled = !state.termBusy) { state.activity.lifecycleScope.launch { state.runCommand(q.optString("command")) } }
                .padding(horizontal = 14.dp, vertical = 8.dp)) { T(q.optString("label"), 14, C.teal) }
        }
        Box(Modifier.clip(RoundedCornerShape(50)).border(1.dp, C.stroke, RoundedCornerShape(50))
            .clickable { state.go(com.mel.jarvis.Screen.Customize) }.padding(horizontal = 14.dp, vertical = 8.dp)) { T(tr("Edit", "تعديل"), 14, C.sub) }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(22.dp)).background(C.code).border(1.dp, C.stroke, RoundedCornerShape(22.dp)),
            state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.term.isEmpty()) item {
                Mono(tr("# Type a command and press send. e.g. df -h  ·  systemctl status minio", "# اكتب أمراً ثم اضغط إرسال. مثال: df -h  ·  systemctl status minio"), C.sub)
            }
            items(state.term) { e -> Entry(e) }
        }
        // input line
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(50))
            .background(C.glass).border(1.dp, C.stroke, RoundedCornerShape(50)).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Mono(prompt(state.termTarget), C.teal)
            Spacer(Modifier.width(8.dp))
            val send = {
                val cmd = input.trim()
                if (cmd.isNotEmpty() && !state.termBusy) {
                    input = ""; histIdx = -1
                    state.activity.lifecycleScope.launch { state.runCommand(cmd) }
                }
            }
            BasicTextField(input, { input = it }, singleLine = true, cursorBrush = SolidColor(C.teal),
                textStyle = TextStyle(color = C.text, fontSize = 16.sp, fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false,
                    capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.weight(1f))
            // previous command (like the up arrow)
            Box(Modifier.size(44.dp).clip(CircleShape).clickable {
                val past = state.term.map { it.command }.distinct()
                if (past.isNotEmpty()) { histIdx = (histIdx + 1) % past.size; input = past[past.lastIndex - histIdx] }
            }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.History, null, tint = C.sub, modifier = Modifier.size(22.dp)) }
            Box(Modifier.size(48.dp).clip(CircleShape).background(if (state.termBusy) C.glass else C.teal).clickable { send() },
                contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.Send, null, tint = if (state.termBusy) C.sub else C.ink, modifier = Modifier.size(22.dp))
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}

private fun prompt(target: String) = if (target == "host") "root@mel#" else "ct$target#"

@Composable
private fun Entry(e: TermEntry) {
    Column {
        Mono("${prompt(e.target)} ${e.command}", C.teal)
        when {
            e.running -> Mono("…", C.sub)
            e.error != null -> Mono(e.error, C.red)
            else -> {
                if (e.output.isNotBlank()) Mono(e.output, Color(0xFFD5E2DF))
                if (e.exit != 0) Mono("[exit ${e.exit}]", C.red)
            }
        }
    }
}

@Composable
private fun Mono(text: String, color: Color) =
    androidx.compose.material3.Text(text, color = color, fontSize = 13.5.sp, fontFamily = FontFamily.Monospace, lineHeight = 19.sp)
