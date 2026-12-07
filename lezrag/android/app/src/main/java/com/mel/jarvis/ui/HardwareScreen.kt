package com.mel.jarvis.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Toys
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mel.jarvis.AppState
import com.mel.jarvis.Screen
import com.mel.jarvis.objects
import com.mel.jarvis.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Colour for a temperature: cool → accent, warm → amber, hot → red. */
@Composable
fun heatColor(c: Double): Color = when { c >= 85 -> C.red; c >= 70 -> C.amber; else -> LocalAccent.current }

private val PROFILES = listOf("quiet", "balanced", "performance")
private fun profileLabel(p: String) = when (p) {
    "quiet" -> tr("Quiet", "هادئ"); "balanced" -> tr("Balanced", "متوازن"); else -> tr("Performance", "أداء")
}
private fun profileText(p: String) = when (p) {
    "quiet" -> tr("25 W limit, no turbo: coolest and quietest, slower under load.", "حد 25 واط بلا تربو: الأبرد والأهدأ، وأبطأ تحت الضغط.")
    "balanced" -> tr("45 W limit with turbo: cooler, little speed lost.", "حد 45 واط مع التربو: أبرد مع خسارة قليلة في السرعة.")
    else -> tr("Full 65 W and turbo: fastest and warmest; the fans work hardest.", "65 واط كاملة مع التربو: الأسرع والأدفأ، والمراوح تعمل أكثر.")
}

@Composable
fun HardwareScreen(state: AppState) {
    Column(Modifier.fillMaxSize()) {
        HardwareBody(state, Modifier.weight(1f), onBack = { state.back() })
        BottomBar(state, Tab.HARDWARE)
    }
}

/** The power & heat page without the tab bar. Without [hero], [topGap] leaves room at the top for the home scene, zoomed onto it. */
@Composable
fun HardwareBody(state: AppState, modifier: Modifier, hero: Boolean = true,
        topGap: androidx.compose.ui.unit.Dp = 0.dp, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var d by remember { mutableStateOf<JSONObject?>(null) }
    var range by remember { mutableIntStateOf(60) }
    var busy by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(range) {
        while (true) {
            runCatching { state.api.hardware(range) }.onSuccess { d = it }.onFailure { if (d == null) state.toast = it.message }
            delay(15_000)
        }
    }
    val o = d
    val cpuMax = o?.optDouble("cpu_max_c") ?: 0.0
    val profile = o?.optString("profile")?.takeIf { it in PROFILES } ?: "performance"
    Column(modifier) {
        Header(tr("Power & heat", "الطاقة والحرارة"),
            if (o == null) tr("Loading…", "جارٍ التحميل…")
            else "${"%.1f".format(o.optDouble("package_w"))} W · ${cpuMax.toInt()}°C · ${profileLabel(profile)}",
            onBack, LezragIcon) {
            state.go(Screen.Chat(tr("How are the server's power use and temperatures? Anything to worry about, and which cooling profile do you advise?",
                "كيف استهلاك الطاقة ودرجات الحرارة في السيرفر؟ هل هناك ما يقلق، وأي وضع تبريد تنصح به؟")))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!hero) Spacer(Modifier.height(topGap - 14.dp))
            // headline figures
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Big(Icons.Outlined.Bolt, o?.let { "%.1f".format(it.optDouble("package_w")) } ?: "–", "W", tr("CPU + memory now", "المعالج والذاكرة الآن"),
                    LocalAccent.current, Modifier.weight(1f))
                Big(Icons.Outlined.Thermostat, if (o == null) "–" else "${cpuMax.toInt()}", "°C", tr("Hottest core", "أسخن نواة"),
                    heatColor(cpuMax), Modifier.weight(1f))
            }
            HistoryChart(o?.optJSONArray("history"), range) { range = it }
            ServersPower(state, o)
            Temperatures(o)
            Cooling(o, profile, busy) { p ->
                busy = p
                scope.launch {
                    runCatching { state.api.setCooling(p) }
                        .onSuccess { state.toast = tr("Cooling: ${profileLabel(p)}", "التبريد: ${profileLabel(p)}"); d = runCatching { state.api.hardware(range) }.getOrNull() ?: d }
                        .onFailure { state.toast = it.message }
                    busy = null
                }
            }
            T(tr("Power is measured by the CPU itself (package and memory). The whole PC at the wall draws roughly 15–25 W more (board, disk, power supply). A server's share is estimated from its CPU time.",
                "الطاقة يقيسها المعالج نفسه (المعالج والذاكرة). الجهاز كله من المقبس يستهلك نحو 15–25 واط إضافية (اللوحة والقرص ومزود الطاقة). حصة كل سيرفر تقدير من وقت المعالج الذي استخدمه."),
                13, C.sub, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Big(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, unit: String, label: String, color: Color, modifier: Modifier) {
    GlassCard(modifier, padding = PaddingValues(16.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = color, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(6.dp))
                T(label, 13, C.sub, maxLines = 1)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                T(value, 34, color, FontWeight.Bold); Spacer(Modifier.width(4.dp)); T(unit, 16, C.sub, modifier = Modifier.padding(bottom = 7.dp))
            }
        }
    }
}

/** Watts (accent) and the hottest core (amber), one point a minute. */
@Composable
private fun HistoryChart(h: JSONArray?, range: Int, onRange: (Int) -> Unit) {
    val pts = h?.objects().orEmpty().let { all -> if (all.size > 240) all.filterIndexed { i, _ -> i % (all.size / 240 + 1) == 0 } else all }
    val accent = LocalAccent.current
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardLabel(tr("History", "السجل"), Modifier.weight(1f))
                listOf(60 to tr("1 h", "1 س"), 1440 to tr("24 h", "24 س"), 10080 to tr("7 d", "7 أيام")).forEach { (m, l) ->
                    val on = range == m
                    T(l, 13, if (on) C.ink else C.sub, if (on) FontWeight.Bold else FontWeight.Normal,
                        Modifier.padding(start = 6.dp).clip(RoundedCornerShape(50)).background(if (on) Color.White else C.glass)
                            .clickable { onRange(m) }.padding(horizontal = 12.dp, vertical = 5.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row { T("— " + tr("watts", "واط"), 12, accent); Spacer(Modifier.width(14.dp)); T("— " + tr("hottest core °C", "أسخن نواة °م"), 12, C.amber) }
            Spacer(Modifier.height(8.dp))
            if (pts.size < 2) T(tr("Collecting… (one point a minute)", "جارٍ الجمع… (نقطة كل دقيقة)"), 14, C.sub, modifier = Modifier.height(130.dp))
            else Canvas(Modifier.fillMaxWidth().height(130.dp)) {
                fun line(values: List<Double>, max: Double, color: Color, fill: Boolean) {
                    val step = size.width / (values.size - 1)
                    val p = Path()
                    values.forEachIndexed { i, v ->
                        val x = i * step; val y = size.height - (v / max * size.height * 0.92).toFloat()
                        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                    if (fill) drawPath(Path().apply { addPath(p); lineTo(size.width, size.height); lineTo(0f, size.height); close() },
                        Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), Color.Transparent)))
                    drawPath(p, color, style = Stroke(3f, cap = StrokeCap.Round))
                }
                for (k in 1..3) drawLine(Color.White.copy(alpha = 0.05f), Offset(0f, size.height * k / 4), Offset(size.width, size.height * k / 4))
                val w = pts.map { it.optDouble("w", 0.0) }
                line(w, (w.maxOrNull() ?: 1.0).coerceAtLeast(10.0) * 1.15, accent, true)
                line(pts.map { it.optDouble("cpu_c", 0.0) }, 100.0, C.amber, false)
            }
            if (pts.isNotEmpty()) {
                val w = pts.map { it.optDouble("w", 0.0) }
                Spacer(Modifier.height(8.dp))
                T(tr("Average ${"%.1f".format(w.average())} W · peak ${"%.1f".format(w.max())} W · ${"%.0f".format(w.sum() / 60)} Wh",
                    "المتوسط ${"%.1f".format(w.average())} واط · الذروة ${"%.1f".format(w.max())} واط · ${"%.0f".format(w.sum() / 60)} واط·ساعة"), 13, C.sub)
            }
        }
    }
}

@Composable
private fun ServersPower(state: AppState, o: JSONObject?) {
    val rows = o.arr("containers")
    val host = o?.optDouble("host_w") ?: 0.0
    val max = (rows.maxOfOrNull { it.optDouble("watts") } ?: 0.0).coerceAtLeast(host).coerceAtLeast(0.5)
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Column {
            CardLabel(tr("Power per server (estimate)", "الطاقة لكل سيرفر (تقدير)"))
            Spacer(Modifier.height(6.dp))
            rows.forEach { r ->
                PowerRow(r.optString("name"), r.optDouble("watts"), tr("${"%.1f".format(r.optDouble("cpu_share"))}% of the CPU", "${"%.1f".format(r.optDouble("cpu_share"))}% من المعالج"), max) {
                    state.go(Screen.Container(r.optInt("vmid")))
                }
            }
            if (o != null) PowerRow(tr("Idle & host", "الخمول والمضيف"), host, tr("baseline of the machine", "الاستهلاك الأساسي للجهاز"), max, C.sub) {}
        }
    }
}

@Composable
private fun PowerRow(name: String, w: Double, sub: String, max: Double, color: Color = LocalAccent.current, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { T(name, 15, maxLines = 1); T(sub, 12, C.sub, maxLines = 1) }
            T("${"%.2f".format(w)} W", 15, color, FontWeight.Medium)
        }
        Spacer(Modifier.height(5.dp))
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(C.track)) {
            Box(Modifier.fillMaxWidth((w / max).toFloat().coerceIn(0.01f, 1f)).height(5.dp).clip(RoundedCornerShape(50)).background(color))
        }
    }
}

@Composable
private fun Temperatures(o: JSONObject?) {
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardLabel(tr("Temperatures", "درجات الحرارة"))
            val rows = o.arr("cpu_temps").map { it.optString("label").replace("Package id 0", tr("CPU package", "حزمة المعالج")) to it.optDouble("c") } +
                o.arr("board_temps").mapIndexed { i, r -> tr("Board ${i + 1}", "اللوحة ${i + 1}") to r.optDouble("c") } +
                o.arr("disk_temps").map { tr("Disk ${it.optString("label")}", "القرص ${it.optString("label")}") to it.optDouble("c") }
            if (rows.isEmpty()) SkeletonList(4)
            rows.forEach { (label, c) ->
                val col = heatColor(c)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(label, 14, modifier = Modifier.width(120.dp), maxLines = 1)
                    Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(50)).background(C.track)) {
                        Box(Modifier.fillMaxWidth((c / 100).toFloat().coerceIn(0.02f, 1f)).height(8.dp).clip(RoundedCornerShape(50))
                            .background(Brush.horizontalGradient(listOf(col.copy(alpha = 0.5f), col))))
                    }
                    T("${c.toInt()}°C", 14, col, FontWeight.Medium, Modifier.width(56.dp), align = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
            T(tr("Safe below 70°C · warm 70–85°C · hot above 85°C (the CPU slows itself at 100°C)",
                "آمن تحت 70°م · دافئ 70–85°م · ساخن فوق 85°م (يبطئ المعالج نفسه عند 100°م)"), 12, C.sub)
        }
    }
}

@Composable
private fun Cooling(o: JSONObject?, profile: String, busy: String?, onPick: (String) -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Toys, null, tint = LocalAccent.current, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(8.dp))
                CardLabel(tr("Fans and cooling", "المراوح والتبريد"))
            }
            val fans = o.arr("fans")
            if (fans.isNotEmpty()) fans.forEach { f -> Row { T(f.optString("label"), 14, modifier = Modifier.weight(1f)); T("${f.optInt("rpm")} rpm", 14, C.sub) } }
            else T(tr("This Lenovo's board runs its fans itself and doesn't let software read or set their speed. The cooling profile below is the control: less power means less heat, and the board slows the fans on its own.",
                "لوحة جهاز Lenovo هذا تدير مراوحها بنفسها ولا تسمح للبرامج بقراءة سرعتها أو ضبطها. وضع التبريد أدناه هو وسيلة التحكم: طاقة أقل تعني حرارة أقل، فتخفّض اللوحة سرعة المراوح وحدها."), 14, C.sub)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(C.glass).border(1.dp, C.stroke, RoundedCornerShape(50)).padding(4.dp)) {
                PROFILES.forEach { p ->
                    val on = p == profile
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.Transparent)
                        .clickable(enabled = busy == null && !on) { onPick(p) }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        T(if (busy == p) "…" else profileLabel(p), 14, if (on) C.ink else C.text, if (on) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            T(profileText(profile), 14)
            if (o != null) T(tr("Power limit now: ${o.optDouble("limit_w").toInt()} W", "حد الطاقة الآن: ${o.optDouble("limit_w").toInt()} واط"), 12, C.sub)
        }
    }
}
