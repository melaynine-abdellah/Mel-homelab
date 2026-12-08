package com.mel.jarvis.ui

import com.mel.jarvis.tr
import com.mel.jarvis.Lang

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mel.jarvis.AppState
import com.mel.jarvis.PushService
import com.mel.jarvis.normalizeServer
import com.mel.jarvis.Screen
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope

@Composable
fun SettingsScreen(state: AppState) {
    val p = state.prefs
    var server by remember { mutableStateOf(p.server) }
    var token by remember { mutableStateOf(p.token) }
    var day by remember { mutableStateOf(p.dayLevel) }
    var night by remember { mutableStateOf(p.nightLevel) }
    var summary by remember { mutableStateOf(p.morningSummary) }
    var bio by remember { mutableStateOf(p.biometric) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        Header(tr("Settings", "الإعدادات"), tr("Lezrag", "لزرگ"), if (state.stack.size > 1) ({ state.back() }) else null, Icons.Outlined.Shield)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            SectionTitle(tr("Connection", "الاتصال"))
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Field(Icons.Outlined.Dns, tr("Server address", "عنوان الخادم"), server, { server = it }, KeyboardType.Uri)
                    Field(Icons.Outlined.Key, tr("Access token", "رمز الدخول"), token, { token = it }, KeyboardType.Password, secret = true)
                    if (!normalizeServer(server).startsWith("https://")) T(
                        tr("Not encrypted. Use the Tailscale address (…ts.net) for HTTPS.",
                            "غير مشفّر. استخدم عنوان Tailscale (…ts.net) للاتصال عبر HTTPS."), 14, C.amber)
                    PrimaryButton(tr("Save and connect", "حفظ واتصال"), null, {
                        server = normalizeServer(server)
                        token = token.trim()
                        p.server = server; p.token = token
                        scope.launch {
                            state.refresh()
                            if (state.error == null) {
                                state.toast = tr("Connected to Lezrag", "متصل بلزرگ")
                                PushService.start(state.activity)
                                if (state.stack.size == 1) state.tab(Screen.Home)
                            } else state.toast = tr("Could not connect: ${state.error}", "تعذّر الاتصال: ${state.error}")
                        }
                    }, Modifier.fillMaxWidth())
                }
            }
            SectionTitle(tr("Notifications", "الإشعارات"))
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.LightMode, null, tint = C.amber, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(10.dp)); T(tr("Day", "نهاراً"), 18)
                    }
                    Segments(listOf(tr("All", "الكل"), tr("Important", "المهم"), tr("Urgent", "العاجل")), day) { day = it; p.dayLevel = it }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.DarkMode, null, tint = C.teal, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(10.dp)); T(tr("Night · %02d:00 – %02d:00", "ليلاً · %02d:00 – %02d:00").format(p.nightFrom, p.nightTo), 18)
                    }
                    Segments(listOf(tr("All", "الكل"), tr("Important", "المهم"), tr("Urgent only", "العاجل فقط")), night) { night = it; p.nightLevel = it }
                    T(tr("Approval requests always reach you.", "طلبات الموافقة تصلك دائماً."), 14, C.sub)
                }
            }
            Spacer(Modifier.height(14.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    ToggleRow(tr("Morning summary", "ملخص الصباح"), tr("Every day", "كل يوم"), summary) { summary = it; p.morningSummary = it }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T(tr("Send time (set on the server)", "وقت الإرسال (من الخادم)"), 16, C.sub, modifier = Modifier.weight(1f))
                        T("07:00", 44, C.teal, FontWeight.Light)
                    }
                }
            }
            SectionTitle(tr("Lezrag calls", "اتصال لزرگ"))
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    T(tr("The phone rings like a call for alerts and approval requests; Lezrag talks to you and you answer by voice.", "يرنّ الهاتف كمكالمة عند التنبيهات وطلبات الموافقة، ويكلّمك لزرگ بصوته وتردّ عليه بصوتك."), 15, C.sub)
                    var call by remember { mutableStateOf(p.callMode) }
                    Segments(listOf(tr("Off", "إيقاف"), tr("Emergencies", "الطارئة"), tr("Important", "المهمة")), call) { call = it; p.callMode = it }
                    T(tr("Critical outages (a container or service down) always call, even when this is Off.",
                        "الأعطال الحرجة (حاوية أو خدمة متوقفة) تتصل دائماً، حتى لو كان هذا على إيقاف."), 14, C.sub)
                    if (!com.mel.jarvis.Caller.canRingFullScreen(state.activity)) {
                        OutlineButton(tr("Allow the call screen over the lock screen", "السماح بشاشة المكالمة فوق القفل"), C.amber, null, {
                            runCatching {
                                Intro.keep = true
                                state.activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                    android.net.Uri.parse("package:" + state.activity.packageName)))
                            }
                        }, Modifier.fillMaxWidth())
                    }
                    OutlineButton(tr("Test a call (in 5 seconds)", "جرّب الاتصال (بعد 5 ثوانٍ)"), C.teal, null, {
                        state.toast = tr("Lock the screen now; Lezrag will call in 5 seconds", "أقفل الشاشة الآن، سيتصل لزرگ بعد 5 ثوانٍ")
                        val ctx = state.activity.applicationContext
                        state.activity.lifecycleScope.launch {
                            kotlinx.coroutines.delay(5000)
                            com.mel.jarvis.Caller.ring(ctx, com.mel.jarvis.Kind.ALERT, tr("⚠️ Lezrag: test", "⚠️ لزرگ: اختبار"),
                                tr("This is a test call. Everything on the server is working.", "هذا اتصال تجريبي. كل شيء يعمل على السيرفر."), null)
                        }
                    }, Modifier.fillMaxWidth())
                }
            }
            SectionTitle(tr("Interface", "الواجهة"))
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    T(tr("Language", "اللغة"), 18)
                    T(tr("The app, the web page, notifications and Lezrag's answers and voice.", "التطبيق وصفحة الويب والإشعارات وردود لزرگ وصوته."), 14, C.sub)
                    Spacer(Modifier.height(12.dp))
                    Segments(listOf("English", "العربية"), if (Lang.ar) 1 else 0) { i ->
                        val code = if (i == 1) "ar" else "en"
                        if (code != Lang.code) scope.launch {
                            runCatching { state.api.setLang(code) }
                                .onFailure { state.toast = tr("The server didn't get the change: ", "لم يصل التغيير إلى الخادم: ") + it.message }
                            com.mel.jarvis.Lang.switchTo(state.activity.applicationContext, code)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            GlassCard(Modifier.fillMaxWidth(), onClick = { state.go(com.mel.jarvis.Screen.Customize) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.DashboardCustomize, null, tint = C.teal, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        T(tr("Customize", "تخصيص الواجهة"), 18)
                        T(tr("Drag to order Home, the bar, containers and quick commands", "ترتيب الرئيسية والشريط والحاويات والأوامر السريعة بالسحب"), 14, C.sub)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            GlassCard(Modifier.fillMaxWidth(), onClick = { state.go(com.mel.jarvis.Screen.Chats) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.History, null, tint = C.teal, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        T(tr("Conversation history", "سجل المحادثات"), 18)
                        T(tr("All your conversations with Lezrag, from the phone and the browser", "كل محادثاتك مع لزرگ، من الهاتف والمتصفح"), 14, C.sub)
                    }
                }
            }
            SectionTitle(tr("Security", "الأمان"))
            GlassCard(Modifier.fillMaxWidth()) {
                ToggleRow(tr("Fingerprint to approve", "بصمة عند الموافقة"), tr("For risky actions", "للأفعال الخطيرة"), bio) { bio = it; p.biometric = it }
            }
            Spacer(Modifier.height(14.dp))
            GlassCard(Modifier.fillMaxWidth(), onClick = { state.activity.askBatteryExemption() }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.BatteryChargingFull, null, tint = C.teal, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        T(tr("Allow running in the background", "السماح بالعمل في الخلفية"), 18)
                        T(tr("So battery saver doesn't stop alerts", "حتى لا يوقف موفّر البطارية وصول التنبيهات"), 14, C.sub)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        BottomBar(state, Tab.SETTINGS)
    }
}

@Composable
private fun Field(icon: ImageVector, label: String, value: String, onValue: (String) -> Unit, type: KeyboardType, secret: Boolean = false) {
    var show by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(C.glass).border(1.dp, C.stroke, CircleShape)
            .clickable(enabled = secret) { show = !show }, contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = C.teal, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            T(label, 15, C.sub)
            androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                BasicTextField(value, onValue, singleLine = true, cursorBrush = SolidColor(C.teal),
                    textStyle = TextStyle(color = C.text, fontSize = 17.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
                    visualTransformation = if (secret && !show) PasswordVisualTransformation() else VisualTransformation.None,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun Segments(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color(0x55000000)).padding(6.dp)) {
        labels.forEachIndexed { i, l ->
            val on = i == selected
            Box(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.Transparent)
                .clickable { onSelect(i) }.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                T(l, 17, if (on) C.ink else C.text, if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(title, 19)
            T(sub, 15, C.sub)
        }
        Switch(on, onChange, colors = SwitchDefaults.colors(
            checkedTrackColor = C.teal, checkedThumbColor = Color.White, uncheckedTrackColor = C.glass, uncheckedBorderColor = C.stroke))
    }
}
