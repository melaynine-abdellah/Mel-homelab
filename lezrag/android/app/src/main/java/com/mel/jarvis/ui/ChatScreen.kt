package com.mel.jarvis.ui

import com.mel.jarvis.tr

import android.media.MediaRecorder
import android.os.Build
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mel.jarvis.AppState
import com.mel.jarvis.ChatMsg
import com.mel.jarvis.isCommandReply
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun ChatScreen(state: AppState, prefill: String?) {
    var input by remember { mutableStateOf(prefill ?: "") }
    var recording by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(state.chat.size, state.chatBusy) {
        val n = state.chat.size + (if (state.chatBusy) 1 else 0)
        if (n > 0) list.animateScrollToItem(n - 1)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Header(state.chatTitle ?: tr("Lezrag", "لزرگ"), "mel · " + if (state.error == null) tr("online", "متصل") else tr("offline", "غير متصل"), { state.back() },
            Icons.Outlined.History) { state.go(com.mel.jarvis.Screen.Chats) }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.chat.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    T(tr("Ask me about the server", "اسألني عن السيرفر"), 20, weight = FontWeight.Medium)
                    T(tr("Status, problems, logs, or ask me to do something.", "الحالة، الأعطال، السجلات، أو اطلب تنفيذ فعل."), 15, C.sub)
                }
            }
            items(state.chat) { m -> if (m.approval != null) ApprovalCard(state, m.approval) else Bubble(state, m) }
            if (state.chatBusy) item { Thinking(state.chatStatus) }
        }
        if (!recording) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.clip(RoundedCornerShape(50)).background(C.teal).clickable { com.mel.jarvis.CallActivity.start(state.activity) }
                    .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Call, null, tint = C.ink, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    T(tr("Call Lezrag", "اتصل بلزرگ"), 16, C.ink, FontWeight.Bold)
                }
                if (state.chat.isNotEmpty() && !state.chatBusy) Row(Modifier.clip(RoundedCornerShape(50)).background(C.teal.copy(alpha = 0.14f))
                    .border(1.dp, C.teal.copy(alpha = 0.5f), RoundedCornerShape(50)).clickable { state.newChat(); state.toast = tr("New conversation", "محادثة جديدة") }
                    .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.EditNote, null, tint = C.teal, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    T(tr("New conversation", "محادثة جديدة"), 16, C.teal)
                }
                listOf(tr("Server status", "حالة السيرفر"), tr("What isn't working?", "ما الذي لا يعمل؟"), tr("Recent problems", "آخر الأعطال"), tr("Container usage", "استهلاك الحاويات")).forEach { q ->
                    T(q, 16, modifier = Modifier.clip(RoundedCornerShape(50)).background(C.glass)
                        .border(1.dp, C.stroke, RoundedCornerShape(50)).clickable { state.send(q) }
                        .padding(horizontal = 18.dp, vertical = 10.dp))
                }
            }
            InputBar(input, { input = it }, onSend = { state.send(input); input = "" }, onMic = {
                if (state.activity.hasMic()) recording = true else state.activity.askMic()
            })
        } else {
            VoicePanel(onCancel = { recording = false }, onDone = { f -> recording = false; state.sendVoice(f) }, onError = {
                recording = false; state.toast = it
            })
        }
    }
}

@Composable
private fun Bubble(state: AppState, m: ChatMsg) {
    if (!m.mine && !m.error && isCommandReply(m.text)) {
        CommandBubble(m.text)
        return
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.Start else Alignment.End) {
        val shape = RoundedCornerShape(26.dp)
        Box(
            Modifier.widthIn(max = 320.dp).clip(shape)
                .background(if (m.mine) C.tealDim else C.glass)
                .border(1.dp, if (m.mine) C.teal.copy(alpha = 0.45f) else if (m.error) C.amber.copy(alpha = 0.5f) else C.stroke, shape)
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            SelectionContainer { T(m.text, 17, if (m.error) C.amber else C.text) }
        }
        if (!m.mine && !m.error && m.run.isNotEmpty()) Row(Modifier.padding(top = 4.dp, end = 8.dp)) {
            Rate(m.rating == 1, if (m.rating == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                tr("Good answer", "إجابة جيدة")) { state.rate(m, 1) }
            Rate(m.rating == -1, if (m.rating == -1) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                tr("Bad answer", "إجابة سيئة")) { state.rate(m, -1) }
        }
    }
}

/** A command typed in the chat and its output: the first line ("$ command   [where]") in teal, then the output
 *  as a terminal prints it, in columns that scroll sideways instead of wrapping, left to right in Arabic too. */
@Composable
private fun CommandBubble(text: String) {
    val head = text.substringBefore('\n')
    val body = text.substringAfter('\n', "")
    val shape = RoundedCornerShape(18.dp)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            Modifier.fillMaxWidth().clip(shape).background(C.glass).border(1.dp, C.stroke, shape)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            SelectionContainer {
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    T(head, 14, C.teal, mono = true)
                    if (body.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        T(body, 12, C.text, mono = true, lineHeight = 17)
                    }
                }
            }
        }
    }
}

@Composable
private fun Rate(on: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(20.dp), tint = if (on) C.teal else C.sub)
    }
}

@Composable
private fun Thinking(status: String) {
    val t by rememberInfiniteTransition(label = "dots").animateFloat(0f, 3f, infiniteRepeatable(tween(1200)), label = "d")
    val shimmer by rememberInfiniteTransition(label = "sk").animateFloat(0.25f, 0.6f,
        infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "s")
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SnapLogo(Modifier.size(30.dp), C.teal, pause = 250)
            Spacer(Modifier.width(10.dp))
            T(status, 16, C.teal.copy(alpha = 0.5f + shimmer * 0.8f))
            Spacer(Modifier.width(6.dp))
            repeat(3) { i ->
                Box(Modifier.padding(horizontal = 3.dp).size(7.dp).clip(CircleShape)
                    .background(C.teal.copy(alpha = if (t.toInt() == i) 1f else 0.35f)))
            }
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth(0.8f).glass().padding(20.dp)) {
            SkeletonLines(3, height = 12.dp, gap = 12.dp)
        }
    }
}

@Composable
private fun InputBar(text: String, onText: (String) -> Unit, onSend: () -> Unit, onMic: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, bottom = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(50)).background(C.glass).border(1.dp, C.stroke, RoundedCornerShape(50))
                .padding(start = 22.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (text.isEmpty()) T(tr("Message Lezrag…", "اكتب إلى لزرگ…"), 17, C.sub)
                BasicTextField(text, onText, textStyle = TextStyle(color = C.text, fontSize = 17.sp),
                    cursorBrush = SolidColor(C.teal), maxLines = 5, modifier = Modifier.fillMaxWidth())
            }
            CircleButton(Icons.Outlined.Mic, onMic, size = 50.dp, tint = C.teal)
            Spacer(Modifier.width(8.dp))
            CircleButton(Icons.AutoMirrored.Outlined.Send, onSend, size = 50.dp)
        }
        Spacer(Modifier.width(10.dp))
        Orb(70.dp, LezragIcon, onSend)
    }
}

@Composable
fun Orb(size: androidx.compose.ui.unit.Dp, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, color: Color = C.teal) {
    Box(
        Modifier.size(size).border(1.dp, color.copy(alpha = 0.4f), CircleShape).padding(6.dp).glow(color, 12.dp).clip(CircleShape)
            .background(Brush.radialGradient(listOf(OrbHighlight, color, color.copy(alpha = 0.75f)),
                center = Offset(40f, 36f), radius = 160f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.38f)) }
}

/** Records with MediaRecorder (AAC in .m4a, which Whisper accepts) and draws the live level. */
@Composable
private fun VoicePanel(onCancel: () -> Unit, onDone: (File) -> Unit, onError: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val file = remember { File(ctx.cacheDir, "voice-${System.currentTimeMillis()}.m4a") }
    val levels = remember { mutableStateListOf<Float>().apply { repeat(28) { add(0.1f) } } }
    var seconds by remember { mutableIntStateOf(0) }
    var level by remember { mutableFloatStateOf(0f) }
    val rec = remember {
        runCatching {
            (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()).apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16000)
                setAudioEncodingBitRate(48000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
        }.getOrNull()
    }
    var finished by remember { mutableStateOf(false) }
    fun stop(): Boolean = runCatching { rec?.stop(); true }.getOrDefault(false).also { rec?.release(); finished = true }
    DisposableEffect(Unit) { onDispose { if (!finished) { runCatching { rec?.stop() }; rec?.release(); file.delete() } } }
    LaunchedEffect(rec) {
        if (rec == null) { onError(tr("Could not start the microphone", "تعذّر تشغيل الميكروفون")); return@LaunchedEffect }
        var ticks = 0
        while (true) {
            delay(80)
            level = (runCatching { rec.maxAmplitude }.getOrDefault(0) / 12000f).coerceIn(0.06f, 1f)
            levels.removeAt(0); levels.add(level)
            if (++ticks % 12 == 0) seconds++
            if (seconds >= 120) break
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(40.dp)).background(Color(0xF01C1D21))
            .border(1.5.dp, C.teal.copy(alpha = 0.35f), RoundedCornerShape(40.dp)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Pill(tr("Listening · %02d:%02d", "يستمع · %02d:%02d").format(seconds / 60, seconds % 60), dot = true)
        Spacer(Modifier.height(20.dp))
        T(tr("Speak… I'll turn your voice into text and send it to Lezrag", "تكلّم… سأحوّل صوتك إلى نص وأرسله للزرگ"), 20, align = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            val n = levels.size
            val step = size.width / n
            levels.forEachIndexed { i, l ->
                val h = size.height * (0.12f + 0.88f * l)
                val x = step * i + step / 2
                drawLine(C.teal, Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2), step * 0.42f, cap = StrokeCap.Round)
            }
        }
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Icons.Outlined.Check, { if (stop() && file.length() > 0) onDone(file) else onError(tr("The recording is too short", "التسجيل قصير جداً")) }, size = 64.dp, tint = C.teal)
            Orb(96.dp, LezragIcon, { if (stop() && file.length() > 0) onDone(file) else onError(tr("The recording is too short", "التسجيل قصير جداً")) })
            CircleButton(Icons.Outlined.Close, { stop(); file.delete(); onCancel() }, size = 64.dp)
        }
    }
}
