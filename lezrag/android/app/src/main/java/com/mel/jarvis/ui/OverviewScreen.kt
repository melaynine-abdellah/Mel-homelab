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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Public
import com.mel.jarvis.Screen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.mel.jarvis.objects
import kotlinx.coroutines.delay

@Composable
fun OverviewScreen(state: AppState) {
    Column(Modifier.fillMaxSize()) {
        OverviewBody(state, Modifier.weight(1f), onBack = { state.back() })
        BottomBar(state, Tab.OVERVIEW)
    }
}

/** The host server's page without the tab bar. Without [hero], [topGap] leaves room at the top for the home scene, zoomed onto it. */
@Composable
fun OverviewBody(state: AppState, modifier: Modifier, hero: Boolean = true,
        topGap: androidx.compose.ui.unit.Dp = 0.dp, onBack: () -> Unit) {
    val o = state.overview
    val node = o?.optJSONObject("node")
    var cpu by remember { mutableStateOf<List<Float>>(emptyList()) }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { state.api.cpu() }.onSuccess { a -> cpu = a.objects().map { it.optDouble("cpu_pct").toFloat() } }
            delay(60_000)
        }
    }
    val cpuNow = node?.optDouble("cpu_pct") ?: 0.0
    Column(modifier) {
        Header(tr("Overview", "نظرة عامة"), node?.optString("name") ?: "mel", onBack, Icons.Outlined.Public) { state.go(Screen.Browser()) }
        OfflineBanner(state)
        if (o == null) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                if (!hero) Spacer(Modifier.height(topGap))
                LezragLoader(tr("Reading the server…", "جارٍ قراءة السيرفر…"), Modifier.height(230.dp).padding(top = 40.dp))
                SkeletonTiles(2)
            }
            return@Column
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            if (!hero) Spacer(Modifier.height(topGap))
            else HostHero(o.arr("alerts").any { it.optString("key").startsWith("node") || it.optString("key").startsWith("pve") },
                Modifier.fillMaxWidth().height(230.dp))
            T("Proxmox · " + (node?.optLong("uptime_s")?.let { tr("up ", "يعمل منذ ") + upFor(it) } ?: "…"), 14, C.sub,
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp), align = androidx.compose.ui.text.style.TextAlign.Center)
            InsightLinks(state)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Tile(tr("CPU", "المعالج"), Modifier.weight(1f)) {
                    Gauge(cpuNow.toFloat() / 100f)
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Pill(if (cpuNow < 70) tr("Within safe range", "ضمن الحد الآمن") else tr("High", "مرتفع"), if (cpuNow < 70) C.teal else C.amber)
                    }
                }
                Tile(tr("CPU load", "حمل المعالج"), Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T(pct(cpu.lastOrNull()?.toDouble() ?: cpuNow), 40, weight = FontWeight.Light, modifier = Modifier.weight(1f))
                        val load = node?.optJSONArray("loadavg")?.optString(0)?.toDoubleOrNull() ?: 0.0
                        val cores = node?.optInt("cores", 1) ?: 1
                        Pill(if (load < cores) tr("No risk", "لا خطر") else tr("High", "مرتفع"), if (load < cores) C.teal else C.amber, size = 13)
                    }
                    Spark(cpu, Modifier.fillMaxWidth().height(90.dp).padding(top = 10.dp))
                    T(tr("Last hour", "آخر ساعة"), 13, C.sub)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Tile(tr("RAM", "الرام"), Modifier.weight(1f)) {
                    val used = node?.optDouble("ram_used_gib") ?: 0.0
                    val total = node?.optDouble("ram_total_gib") ?: 1.0
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.Bottom) {
                            T("%.1f".format(used), 44, weight = FontWeight.Light)
                            T(" / %.1f GiB".format(total), 15, C.sub, modifier = Modifier.padding(bottom = 8.dp))
                        }
                    }
                    Bar((used / total).toFloat())
                    Spacer(Modifier.height(10.dp))
                    Pill(tr("${pct(100 * used / total)} used", "${pct(100 * used / total)} مستخدم"), size = 13)
                }
                Tile(tr("Storage", "التخزين"), Modifier.weight(1f)) {
                    o.arr("storage").forEach { s ->
                        Row(Modifier.fillMaxWidth()) {
                            T(s.optString("storage"), 16, C.sub, modifier = Modifier.weight(1f))
                            T(pct(s.optDouble("used_pct")), 22, weight = FontWeight.Light)
                        }
                        Bar((s.optDouble("used_pct") / 100).toFloat())
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }
            HardwareCard(state)
            SectionTitle(tr("Services", "الخدمات"))
            services(o).sortedBy { it.up }.forEach { s ->
                GlassCard(Modifier.fillMaxWidth().padding(bottom = 12.dp), border = if (s.up) C.stroke else C.red.copy(alpha = 0.6f),
                    padding = PaddingValues(horizontal = 22.dp, vertical = 18.dp), onClick = { state.go(Screen.Browser(s.address)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(statusColor(s.up))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            T(s.name, 19)
                            T(s.address, 13, C.sub)
                        }
                        T(if (s.up) "\u2066" + (if ((s.ms ?: 0.0) < 1) "<1 ms" else "%.0f ms".format(s.ms)) + "\u2069" else tr("Not responding", "لا ترد"), 18, if (s.up) C.sub else C.red)
                    }
                }
            }
        }
    }
}

@Composable
fun Tile(title: String, modifier: Modifier, content: @Composable () -> Unit) {
    GlassCard(modifier.aspectRatio(0.82f), padding = PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth()) {
                CardLabel(title, Modifier.weight(1f))
                T("↗", 15, C.sub)
            }
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
fun Bar(f: Float, color: Color = C.teal) {
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(C.track)) {
        Box(Modifier.fillMaxWidth(f.coerceIn(0.03f, 1f)).height(8.dp).clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.55f), color))))
    }
}

@Composable
private fun Gauge(f: Float) {
    Box(Modifier.fillMaxWidth().height(130.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val sweep = 260f
            drawArc(Brush.sweepGradient(listOf(C.teal.copy(alpha = 0.3f), C.amber.copy(alpha = 0.3f), C.red.copy(alpha = 0.3f), C.teal.copy(alpha = 0.3f))),
                140f, sweep, false, style = Stroke(16f, cap = StrokeCap.Round))
            drawArc(C.teal, 140f, (sweep * f).coerceAtLeast(6f), false, style = Stroke(22f, cap = StrokeCap.Round))
        }
        T(pct((f * 100).toDouble()), 38, weight = FontWeight.Light)
    }
}

@Composable
private fun Spark(values: List<Float>, modifier: Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val max = (values.max() * 1.3f).coerceAtLeast(5f)
        val pts = values.mapIndexed { i, v -> Offset(size.width * i / (values.size - 1), size.height * (1 - v / max)) }
        val line = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
        val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(area, Brush.verticalGradient(listOf(C.teal.copy(alpha = 0.35f), C.teal.copy(alpha = 0.05f))))
        drawPath(line, C.teal, style = Stroke(4f, cap = StrokeCap.Round))
        drawCircle(C.teal.copy(alpha = 0.3f), 16f, pts.last())
        drawCircle(C.teal, 8f, pts.last())
    }
}


/** Power and the hottest core, live; opens the Power & heat page. */
@Composable
private fun HardwareCard(state: AppState) {
    var h by remember { mutableStateOf<org.json.JSONObject?>(null) }
    LaunchedEffect(Unit) {
        while (true) { runCatching { state.api.hardware(60) }.onSuccess { h = it }; kotlinx.coroutines.delay(30_000) }
    }
    SectionTitle(tr("Power & heat", "الطاقة والحرارة"))
    GlassCard(Modifier.fillMaxWidth().padding(bottom = 4.dp), onClick = { state.go(Screen.Hardware) },
        padding = PaddingValues(horizontal = 22.dp, vertical = 18.dp)) {
        val c = h?.optDouble("cpu_max_c") ?: 0.0
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T(h?.let { "%.1f W".format(it.optDouble("package_w")) } ?: "–", 24, LocalAccent.current, FontWeight.Bold)
                T(tr("CPU + memory", "المعالج والذاكرة"), 13, C.sub)
            }
            Column(Modifier.weight(1f)) {
                T(if (h == null) "–" else "${c.toInt()}°C", 24, heatColor(c), FontWeight.Bold)
                T(tr("hottest core", "أسخن نواة"), 13, C.sub)
            }
            Column(Modifier.weight(1f)) {
                T(h?.optString("profile")?.let { when (it) { "quiet" -> tr("Quiet", "هادئ"); "balanced" -> tr("Balanced", "متوازن"); "performance" -> tr("Performance", "أداء"); else -> "–" } } ?: "–", 18, weight = FontWeight.Medium)
                T(tr("cooling", "التبريد"), 13, C.sub)
            }
        }
    }
}
