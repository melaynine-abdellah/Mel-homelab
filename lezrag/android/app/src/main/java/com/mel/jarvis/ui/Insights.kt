package com.mel.jarvis.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mel.jarvis.AppState
import com.mel.jarvis.Screen
import com.mel.jarvis.objects
import com.mel.jarvis.tr
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* Storage, forecasts and the time machine: the same data as the web page's insights.js
   (/api/app/storage, /api/app/forecast, /api/app/timeline). */

// ---------------------------------------------------------------------------------------------- shared

private class Level(val color: Color, val label: String, val rank: Int)

private fun level(name: String?): Level = when (name) {
    "crit" -> Level(C.red, tr("Within a week", "خلال أسبوع"), 0)
    "warn" -> Level(C.amber, tr("Within a month", "خلال شهر"), 1)
    "info" -> Level(C.blue, tr("Worth knowing", "للعلم"), 2)
    else -> Level(C.teal, tr("All good", "كل شيء جيد"), 3)
}

private fun gb(g: Double): String = when {
    g >= 1024 -> "%.2f TiB".format(g / 1024)
    g >= 10 -> "%.0f GiB".format(g)
    else -> "%.1f GiB".format(g)
}

private fun stateColor(s: String) = when (s) { "bad" -> C.red; "warn" -> C.amber; else -> C.teal }

@Composable
private fun UsageBar(pct: Double, color: Color = LocalAccent.current, height: Int = 6) {
    val col = if (pct >= 90) C.red else if (pct >= 80) C.amber else color
    Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(50)).background(C.track)) {
        Box(Modifier.fillMaxWidth((pct / 100).toFloat().coerceIn(0.01f, 1f)).height(height.dp).clip(RoundedCornerShape(50)).background(col))
    }
}

@Composable
private fun SmallPill(text: String, color: Color) =
    T(text, 12, color, maxLines = 1, modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f))
        .padding(horizontal = 10.dp, vertical = 3.dp))

@Composable
private fun CardHead(icon: ImageVector, title: String, color: Color = LocalAccent.current, end: @Composable () -> Unit = {}) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
        T(title, 16, weight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 2)
        end()
    }

@Composable
private fun MiniStat(label: String, value: String, color: Color, modifier: Modifier) =
    GlassCard(modifier, padding = PaddingValues(14.dp)) {
        Column { T(label, 13, C.sub, maxLines = 1); T(value, 22, color, FontWeight.Bold, maxLines = 1) }
    }

/** Two cards on the overview page: the storage page and the forecasts (with what needs attention). */
@Composable
fun InsightLinks(state: AppState) {
    var f by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(Unit) { runCatching { state.api.forecast() }.onSuccess { f = it } }
    val urgent = f.arr("items").filter { level(it.optString("level")).rank <= 1 }
    Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassCard(Modifier.weight(1f), padding = PaddingValues(14.dp), onClick = { state.go(Screen.Storage) }) {
            Column {
                Icon(Icons.Outlined.Storage, null, tint = LocalAccent.current, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(6.dp)); T(tr("Storage", "التخزين"), 15, weight = FontWeight.Bold)
                T(tr("Disks, spaces, backups", "الأقراص والمساحات والنسخ"), 12, C.sub, maxLines = 1)
            }
        }
        GlassCard(Modifier.weight(1f), padding = PaddingValues(14.dp), onClick = { state.go(Screen.Forecast) },
            border = if (urgent.isNotEmpty()) level(urgent.first().optString("level")).color else C.stroke) {
            Column {
                Icon(Icons.Outlined.Timeline, null, tint = if (urgent.isNotEmpty()) level(urgent.first().optString("level")).color else LocalAccent.current,
                    modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(6.dp)); T(tr("Forecasts", "التنبؤات"), 15, weight = FontWeight.Bold)
                T(if (f == null) "…" else if (urgent.isEmpty()) tr("Nothing due within a month", "لا شيء خلال شهر")
                    else tr("${urgent.size} need attention", "${urgent.size} تحتاج انتباهاً"), 12,
                    if (urgent.isEmpty()) C.sub else level(urgent.first().optString("level")).color, maxLines = 1)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------- storage

@Composable
fun StorageScreen(state: AppState) {
    var o by remember { mutableStateOf<JSONObject?>(null) }
    var f by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { state.api.storage() }.onSuccess { o = it }.onFailure { if (o == null) state.toast = it.message }
            runCatching { state.api.forecast() }.onSuccess { f = it }
            delay(120_000)
        }
    }
    val fc = f.arr("items").associateBy { it.optString("key") }
    /** The forecast for [key] in a few words: "full in about 8 months", "stable at 7%"… */
    fun eta(key: String): Pair<String, Color>? {
        val i = fc[key] ?: return null
        val title = i.optString("title")
        val m = Regex("(full|يمتلئ|stable|مستقر).*$").find(title)
        val short = m?.value ?: if (":" in title) title.substringAfterLast(":").trim() else title
        return short to level(i.optString("level")).color
    }
    Column(Modifier.fillMaxSize()) {
        Header(tr("Storage", "التخزين"), tr("Every disk and every space", "كل قرص وكل مساحة"), { state.back() }, LezragIcon) {
            state.go(Screen.Chat(tr("How is the server's storage? Anything filling up, any disk to worry about, and are the backups fine?",
                "كيف حال التخزين في السيرفر؟ هل يمتلئ شيء، هل هناك قرص يقلق، وهل النسخ الاحتياطية بخير؟")))
        }
        val d = o
        if (d == null) {
            Column(Modifier.weight(1f).padding(horizontal = 18.dp)) { SkeletonTiles(3) }
        } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val disks = d.arr("disks")
            val worst = disks.map { it.optString("state") }.let { s -> if ("bad" in s) "bad" else if ("warn" in s) "warn" else "ok" }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniStat(tr("Disks", "الأقراص"), "${disks.size} · ${gb(disks.sumOf { it.optDouble("size_gib") })}", C.text, Modifier.weight(1f))
                MiniStat(tr("Disk health", "صحة الأقراص"),
                    when (worst) { "bad" -> tr("Failing", "يتعطل"); "warn" -> tr("Watch", "مراقبة"); else -> tr("Healthy", "سليمة") },
                    stateColor(worst), Modifier.weight(1f))
            }
            SectionTitle(tr("Physical disks", "الأقراص الفعلية"), modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            disks.forEach { DiskCard(it) }
            SectionTitle(tr("Spaces", "المساحات"), modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardHead(Icons.Outlined.Storage, tr("Proxmox storages", "مخازن Proxmox"))
                    d.arr("pools").forEach { p ->
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    T(p.optString("name"), 15, weight = FontWeight.Bold)
                                    T("${p.optString("type")} · ${p.optString("content").replace(",", ", ")}", 12, C.sub, maxLines = 1)
                                }
                                eta("storage." + p.optString("name"))?.let { (t, c) -> SmallPill(t, c) }
                            }
                            Spacer(Modifier.height(6.dp)); UsageBar(p.optDouble("used_pct")); Spacer(Modifier.height(4.dp))
                            T("${gb(p.optDouble("used_gib"))} / ${gb(p.optDouble("total_gib"))} · ${pct(p.optDouble("used_pct"))} · " +
                                tr("free ", "فارغ ") + gb(p.optDouble("free_gib")), 12, C.sub)
                        }
                    }
                }
            }
            d.optJSONObject("thin")?.let { th -> ThinCard(th, eta("thin.meta")) }
            GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardHead(Icons.Outlined.ViewInAr, tr("Each container's disk", "قرص كل حاوية"))
                    d.arr("containers").forEach { c ->
                        Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable { state.go(Screen.Container(c.optInt("vmid"))) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                T(c.optString("name"), 15, weight = FontWeight.Bold); Spacer(Modifier.width(6.dp))
                                T("#${c.optInt("vmid")}" + (if (c.optBoolean("running")) "" else " · " + tr("stopped", "متوقفة")), 12, C.sub,
                                    modifier = Modifier.weight(1f))
                                eta("ct.${c.optInt("vmid")}.disk")?.let { (t, col) -> SmallPill(t, col) }
                            }
                            Spacer(Modifier.height(6.dp)); UsageBar(c.optDouble("used_pct")); Spacer(Modifier.height(4.dp))
                            T("${gb(c.optDouble("used_gib"))} / ${gb(c.optDouble("size_gib"))} · ${pct(c.optDouble("used_pct"))}", 12, C.sub)
                        }
                    }
                }
            }
            BackupsCard(d.optJSONObject("backups"))
            Spacer(Modifier.height(8.dp))
        }
        BottomBar(state, Tab.STORAGE)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiskCard(d: JSONObject) {
    val st = d.optString("state")
    val icon = when (d.optString("role")) { "system" -> Icons.Outlined.Dns; "backup" -> Icons.Outlined.Backup; else -> Icons.Outlined.SdStorage }
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp), border = if (st == "ok") C.stroke else stateColor(st)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHead(icon, d.optString("model"), stateColor(st)) {
                SmallPill(when (st) { "bad" -> tr("Failing", "يتعطل"); "warn" -> tr("Watch", "مراقبة"); else -> tr("Healthy", "سليم") }, stateColor(st))
            }
            Row {
                Column(Modifier.weight(1f)) { T(tr("Size", "السعة"), 12, C.sub); T(gb(d.optDouble("size_gib")), 20, weight = FontWeight.Bold) }
                Column(Modifier.weight(1.3f)) { T(tr("Role", "الدور"), 12, C.sub); T(d.optString("role_label"), 15, weight = FontWeight.Medium, maxLines = 2) }
                Column(Modifier.weight(0.9f)) {
                    T(tr("Heat", "الحرارة"), 12, C.sub)
                    val t = d.optDouble("temp_c", Double.NaN)
                    T(if (t.isNaN()) "–" else "${t.toInt()}°C", 20, if (t >= 50) C.red else if (t >= 45) C.amber else C.text, FontWeight.Bold)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                fun n(k: String) = if (d.isNull(k)) "–" else d.optInt(k).toString()
                listOf(tr("Unreadable sectors", "قطاعات معلّقة") to "pending", tr("Replaced", "مستبدلة") to "reallocated",
                    tr("Cable errors", "أخطاء الكابل") to "crc_errors").forEach { (label, k) ->
                    Row { T("$label ", 12, C.sub); T(n(k), 12, if (d.optInt(k) > 0) C.amber else C.teal, FontWeight.Bold) }
                }
                if (!d.isNull("power_on_hours")) Row {
                    T(tr("On for ", "يعمل منذ "), 12, C.sub)
                    T("%.1f".format(d.optDouble("power_on_hours") / 8766) + tr(" years", " سنة"), 12, weight = FontWeight.Bold)
                }
            }
            T("${d.optString("dev")} · ${d.optString("serial")} · ${d.optString("type")}" +
                (if (d.isNull("rpm")) "" else " · ${d.optString("rpm")} rpm"), 12, C.sub)
            d.optString("why").takeIf { it.isNotBlank() && it != "null" }?.let { T(it, 14, stateColor(st)) }
        }
    }
}

@Composable
private fun ThinCard(th: JSONObject, metaEta: Pair<String, Color>?) {
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CardHead(Icons.Outlined.Storage, tr("Container pool (LVM thin)", "مخزن الحاويات (LVM thin)")) { T(th.optString("name"), 12, C.sub) }
            @Composable fun line(label: String, nums: String, p: Double, end: Pair<String, Color>? = null, color: Color = LocalAccent.current) = Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(label, 14, modifier = Modifier.weight(1f)); T(nums, 12, C.sub)
                    end?.let { (t, c) -> Spacer(Modifier.width(6.dp)); SmallPill(t, c) }
                }
                Spacer(Modifier.height(6.dp)); UsageBar(p, color)
            }
            line(tr("Data written", "البيانات المكتوبة"), "${gb(th.optDouble("used_gib"))} / ${gb(th.optDouble("size_gib"))}", th.optDouble("used_pct"))
            line(tr("Metadata", "بيانات الوصف"), "${th.optDouble("meta_used_mib")} / ${th.optDouble("meta_size_mib").toInt()} MiB", th.optDouble("meta_pct"), metaEta)
            line(tr("Promised to containers", "الموعود للحاويات"), "${gb(th.optDouble("allocated_gib"))} / ${gb(th.optDouble("size_gib"))}",
                th.optDouble("allocated_pct"), color = C.purple)
            val a = th.optDouble("allocated_pct"); val u = th.optDouble("used_pct")
            T(tr("The containers' disks could grow to ${pct(a)} of the pool. Only what they write takes space (${pct(u)} now).",
                "أقراص الحاويات يمكن أن تكبر حتى ${pct(a)} من المخزن. لا يأخذ المساحة إلا ما تكتبه فعلاً (${pct(u)} الآن)."), 12, C.sub)
        }
    }
}

@Composable
private fun BackupsCard(b: JSONObject?) {
    val count = b?.optInt("count") ?: 0
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHead(Icons.Outlined.Backup, tr("Backups", "النسخ الاحتياطية"), if (count > 0) LocalAccent.current else C.amber) {
                T("$count · ${gb(b?.optDouble("total_gib") ?: 0.0)}", 12, C.sub)
            }
            if (count == 0) T(tr("No backups yet.", "لا توجد نسخ احتياطية بعد."), 14, C.amber)
            b.arr("per_ct").forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T(c.optString("name"), 15)
                        T("#${c.optInt("vmid")}" + (c.optString("storage").takeIf { it.isNotBlank() && it != "null" }?.let { " · $it" } ?: ""), 12, C.sub)
                    }
                    val age = if (c.isNull("age_h")) null else c.optDouble("age_h")
                    if (!c.isNull("size_gib")) { T(gb(c.optDouble("size_gib")), 12, C.sub); Spacer(Modifier.width(8.dp)) }
                    SmallPill(when {
                        age == null -> tr("never", "أبداً")
                        age < 1 -> tr("less than an hour ago", "منذ أقل من ساعة")
                        age < 48 -> tr("${age.toInt()} h ago", "منذ ${age.toInt()} ساعة")
                        else -> tr("${(age / 24).toInt()} days ago", "منذ ${(age / 24).toInt()} يوماً")
                    }, when { age == null -> C.red; age > 26 -> C.amber; else -> C.teal })
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------- forecasts

@Composable
fun ForecastScreen(state: AppState) {
    var f by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { runCatching { state.api.forecast() }.onSuccess { f = it }.onFailure { state.toast = it.message } }
    Column(Modifier.fillMaxSize()) {
        Header(tr("Forecasts", "التنبؤات"), tr("What will happen at this pace", "ما سيحدث بهذا الإيقاع"), { state.back() }, LezragIcon) {
            state.go(Screen.Chat(tr("Look at the forecasts: what will fill up or fail first, and what should I do about it now?",
                "انظر في التنبؤات: ما الذي سيمتلئ أو يتعطل أولاً، وماذا أفعل الآن؟")))
        }
        val d = f
        if (d == null) Column(Modifier.weight(1f).padding(horizontal = 18.dp)) { SkeletonTiles(3) }
        else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val items = d.arr("items")
            val by = items.groupBy { level(it.optString("level")).rank }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("crit" to tr("A week", "أسبوع"), "warn" to tr("A month", "شهر"), "info" to tr("To know", "للعلم"),
                    "ok" to tr("Good", "جيد")).forEachIndexed { i, (k, label) ->
                    MiniStat(label, "${by[i]?.size ?: 0}", level(k).color, Modifier.weight(1f))
                }
            }
            if ((by[0].orEmpty() + by[1].orEmpty()).isEmpty()) GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CheckCircle, null, tint = C.teal, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(10.dp))
                    Column {
                        T(tr("Nothing due within a month", "لا شيء متوقع خلال شهر"), 15, weight = FontWeight.Bold)
                        T(tr("Lezrag checks every hour and tells you a week ahead.", "لزرگ يفحص كل ساعة ويخبرك قبلها بأسبوع."), 13, C.sub)
                    }
                }
            }
            listOf(0 to tr("Needs attention", "يحتاج انتباهاً"), 1 to tr("Needs attention", "يحتاج انتباهاً"),
                2 to tr("Worth knowing", "للعلم"), 3 to tr("All good", "كل شيء جيد")).forEach { (rank, title) ->
                val list = by[rank].orEmpty()
                if (list.isNotEmpty()) {
                    if (rank != 1 || by[0].isNullOrEmpty()) SectionTitle(title, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
                    list.forEach { ForecastCard(it) }
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                T(if (busy) tr("Recalculating…", "جارٍ إعادة الحساب…") else tr("Recalculate now", "أعد الحساب الآن"), 14, C.text,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(C.glass).border(1.dp, C.stroke, RoundedCornerShape(50))
                        .clickable(enabled = !busy) {
                            busy = true
                            scope.launch {
                                runCatching { state.api.forecast(refresh = true) }.onSuccess { f = it }.onFailure { state.toast = it.message }
                                busy = false
                            }
                        }.padding(horizontal = 18.dp, vertical = 9.dp))
            }
            Spacer(Modifier.height(8.dp))
        }
        BottomBar(state, Tab.FORECAST)
    }
}

@Composable
private fun ForecastCard(it: JSONObject) {
    val lv = level(it.optString("level"))
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp), border = if (lv.rank <= 1) lv.color else C.stroke) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardHead(Icons.Outlined.Timeline, it.optString("title"), lv.color) { SmallPill(lv.label, lv.color) }
            T(it.optString("detail"), 14, if (lv.rank <= 2) lv.color else C.sub)
            val series = it.optJSONArray("series")
            if (it.optString("series_kind") == "hours") HoursChart(series, it.optDouble("now"))
            else if (series != null && series.length() >= 2) TrendChart(it, lv.color)
        }
    }
}

private fun pairs(a: JSONArray?): List<Pair<Double, Double>> =
    if (a == null) emptyList() else (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { it.optDouble(0) to it.optDouble(1) } }

/** History (solid), the projection (dashed) and the limit (red dashes). */
@Composable
private fun TrendChart(it: JSONObject, color: Color) {
    val hist = pairs(it.optJSONArray("series"))
    val proj = pairs(it.optJSONArray("proj"))
    val limit = if (it.isNull("limit")) null else it.optDouble("limit")
    val accent = LocalAccent.current
    val t0 = hist.first().first
    val tNow = hist.last().first
    // as on the web page: the projection runs at most 2.5 times the history's span, so the history stays readable
    val t1 = (if (proj.size == 2) maxOf(tNow + (tNow - t0) * 0.25, minOf(proj[1].first, tNow + (tNow - t0) * 2.5)) else tNow)
        .coerceAtLeast(t0 + 1)
    val projEnd = if (proj.size == 2) {
        val (a, b) = proj
        val k = ((t1 - a.first) / (b.first - a.first).coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
        a.first + (b.first - a.first) * k to a.second + (b.second - a.second) * k
    } else null
    val vmax = (listOfNotNull(limit) + hist.map { it.second }).maxOrNull()?.coerceAtLeast(1e-6) ?: 1.0
    val sameYear = SimpleDateFormat("yyyy", Locale.US).let { it.format(Date((t0 * 1000).toLong())) == it.format(Date((t1 * 1000).toLong())) }
    val fmt = SimpleDateFormat("d MMM", Locale.getDefault())
    val fmtEnd = SimpleDateFormat(if (sameYear) "d MMM" else "d MMM yyyy", Locale.getDefault())
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        fun x(t: Double) = ((t - t0) / (t1 - t0) * size.width).toFloat()
        fun y(v: Double) = (size.height - v / (vmax * 1.08) * size.height).toFloat()
        limit?.let { l -> drawLine(C.red.copy(alpha = 0.7f), Offset(0f, y(l)), Offset(size.width, y(l)), 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))) }
        val p = Path()
        hist.forEachIndexed { i, (t, v) -> if (i == 0) p.moveTo(x(t), y(v)) else p.lineTo(x(t), y(v)) }
        drawPath(Path().apply { addPath(p); lineTo(x(hist.last().first), size.height); lineTo(x(t0), size.height); close() },
            Brush.verticalGradient(listOf((if (color == C.teal) accent else color).copy(alpha = 0.25f), Color.Transparent)))
        drawPath(p, if (color == C.teal) accent else color, style = Stroke(3f, cap = StrokeCap.Round))
        if (projEnd != null) drawLine(Color.White.copy(alpha = 0.7f), Offset(x(proj[0].first), y(proj[0].second)),
            Offset(x(projEnd.first), y(projEnd.second)), 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        val nx = x(tNow)
        drawLine(Color.White.copy(alpha = 0.25f), Offset(nx, 0f), Offset(nx, size.height), 1.5f)
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) { Row {
        T(fmt.format(Date((t0 * 1000).toLong())), 11, C.sub, modifier = Modifier.weight(1f))
        T(tr("now", "الآن"), 11, C.sub, modifier = Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.Center)
        T(fmtEnd.format(Date((t1 * 1000).toLong())), 11, C.sub, modifier = Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.End)
    } }
}

/** Loss by hour of the day: the bad hours stand out. */
@Composable
private fun HoursChart(series: JSONArray?, avg: Double) {
    val pts = pairs(series)
    if (pts.isEmpty()) return
    val max = pts.maxOf { it.second }.coerceAtLeast(1.0)
    val accent = LocalAccent.current
    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
        val bw = size.width / 24
        val ay = size.height - (avg / max * size.height).toFloat()
        drawLine(C.red.copy(alpha = 0.5f), Offset(0f, ay), Offset(size.width, ay), 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)))
        pts.forEach { (h, v) ->
            val bh = (v / max * size.height).toFloat().coerceAtLeast(1f)
            val col = if (v > avg * 3 && v >= 2) C.red else accent
            drawRoundRect(col.copy(alpha = 0.85f), Offset(h.toFloat() * bw + bw * 0.15f, size.height - bh),
                androidx.compose.ui.geometry.Size(bw * 0.7f, bh), androidx.compose.ui.geometry.CornerRadius(3f))
        }
    }
    // four 6-hour segments, each label at its hour's place (left to right in both languages, like the bars)
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Row { listOf("00:00", "06:00", "12:00", "18:00").forEach { T(it, 11, C.sub, modifier = Modifier.weight(1f)) } }
    }
}

// ---------------------------------------------------------------------------------------------- time machine

/** The home drawing replaying the past: [frame] is what the home sections show while it is on. */
object TimeMachine {
    var on by mutableStateOf(false)
    var hours by mutableIntStateOf(24)
    var data by mutableStateOf<JSONObject?>(null)
    var idx by mutableIntStateOf(0)
    var playing by mutableStateOf(false)
    var loading by mutableStateOf(false)
    private var frames: List<JSONObject> = emptyList()
    private var events: List<JSONObject> = emptyList()
    private var job: Job? = null

    val size get() = frames.size
    fun frame(): JSONObject? = if (on) frames.getOrNull(idx) else null
    fun times(): List<Long> = frames.map { it.optLong("t") }
    fun eventsList() = events
    fun cpuAt(i: Int): Double = frames.getOrNull(i)?.optDouble("cpu", 0.0) ?: 0.0

    fun load(state: AppState, h: Int, scope: kotlinx.coroutines.CoroutineScope) {
        hours = h; loading = true; on = true; stop()
        scope.launch {
            runCatching { state.api.timeline(h) }.onSuccess { d ->
                data = d
                frames = d.arr("frames"); events = d.arr("events")
                idx = (frames.size - 1).coerceAtLeast(0)
                if (frames.isEmpty()) { state.toast = tr("No history yet", "لا سجل بعد"); exit() }
            }.onFailure { state.toast = it.message; exit() }
            loading = false
        }
    }

    fun exit() { stop(); on = false; data = null; frames = emptyList(); events = emptyList() }

    fun stop() { playing = false; job?.cancel(); job = null }

    fun play(scope: kotlinx.coroutines.CoroutineScope) {
        if (playing) { stop(); return }
        if (idx >= frames.size - 1) idx = 0
        playing = true
        val step = (frames.size / 240).coerceAtLeast(1)
        job = scope.launch {
            while (playing && idx < frames.size - 1) { delay(50); idx = (idx + step).coerceAtMost(frames.size - 1) }
            playing = false
        }
    }

    /** Alerts firing at the frame shown: those already firing when the window opens, then each alert/recovery. */
    fun alertsNow(): Map<String, String> {
        val f = frame() ?: return emptyMap()
        val active = LinkedHashMap<String, String>()
        data?.optJSONObject("initial")?.let { o -> o.keys().forEach { k -> active[k] = o.optString(k) } }
        val t = f.optLong("t")
        for (e in events) {
            if (e.optLong("t") > t) break
            val k = e.optString("key").takeIf { it.isNotBlank() && it != "null" } ?: continue
            when (e.optString("kind")) { "alert" -> active[k] = e.optString("msg"); "resolved" -> active.remove(k) }
        }
        return active
    }

    /** Events within the frame's step either side (for the chips under the bar). */
    fun eventsNear(): List<JSONObject> {
        val f = frame() ?: return emptyList()
        val step = (data?.optLong("step") ?: 60L).coerceAtLeast(60L) * 3
        return events.filter { kotlin.math.abs(it.optLong("t") - f.optLong("t")) <= step }.takeLast(3)
    }

    /** The overview's node as it was then (enough for the home figures). */
    fun pastNode(live: JSONObject?): JSONObject? {
        val f = frame() ?: return live
        return JSONObject(live?.toString() ?: "{}").apply {
            put("cpu_pct", f.optDouble("cpu", 0.0))
            put("ram_used_gib", f.optDouble("ram", 0.0)); put("ram_total_gib", 100.0)
            put("disk_used_gib", f.optDouble("disk", 0.0)); put("disk_total_gib", 100.0)
            if (!f.isNull("load")) put("loadavg", JSONArray().put(f.optDouble("load")))
        }
    }

    /** The containers as they were then: running or not, memory and disk, and their alert. */
    fun pastCts(live: List<Ct>): List<Ct> {
        val f = frame() ?: return live
        val cts = f.optJSONObject("ct") ?: return live
        val alerts = alertsNow()
        return live.map { c ->
            val v = cts.optJSONArray(c.vmid.toString()) ?: return@map c
            val run = v.optInt(0) == 1
            c.copy(running = run, ramPct = v.optDouble(2, 0.0), diskPct = if (v.isNull(3)) c.diskPct else v.optDouble(3),
                problem = when {
                    !run -> tr("Stopped", "متوقفة")
                    else -> alerts.entries.firstOrNull { it.key.startsWith("ct.${c.vmid}") }?.value
                })
        }
    }

    fun pastHw(live: HwView?): HwView? {
        val f = frame() ?: return live
        if (f.isNull("w") && f.isNull("cc")) return live
        return HwView(f.optDouble("w", live?.watts ?: 0.0), f.optDouble("cc", live?.cpuC ?: 0.0),
            f.optDouble("dc", live?.diskC ?: 0.0), f.optString("prof").takeIf { it.isNotBlank() && it != "null" } ?: live?.profile ?: "")
    }
}

private fun evColor(kind: String) = when (kind) {
    "alert", "task_failed" -> C.red; "resolved" -> C.teal; "reboot" -> C.amber; "network" -> C.blue; else -> C.purple
}

/** Off: one small button on the drawing. On: the date, the ranges, the bar with the events on it, and what was firing. */
@Composable
fun TimeMachineBar(state: AppState, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val accent = LocalAccent.current
    if (!TimeMachine.on) {
        Row(modifier.clip(RoundedCornerShape(50)).background(C.glassStrong.copy(alpha = 0.92f)).border(1.dp, C.stroke, RoundedCornerShape(50))
            .clickable { TimeMachine.load(state, 24, scope) }.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.History, null, tint = accent, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            T(tr("Time machine", "آلة الزمن"), 13)
        }
        return
    }
    val f = TimeMachine.frame()
    val times = TimeMachine.times()
    Column(modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(18.dp))
        .background(C.bgBottom.copy(alpha = 0.94f)).border(1.dp, C.amber.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.History, null, tint = C.amber, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                if (f == null) T(if (TimeMachine.loading) tr("Loading the past…", "جارٍ تحميل الماضي…") else "–", 14, C.sub)
                else {
                    val t = f.optLong("t")
                    T(SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(t * 1000)), 15, weight = FontWeight.Bold, maxLines = 1)
                    T(ago(t.toDouble()), 12, C.sub, maxLines = 1)
                }
            }
            T(tr("Live", "مباشر"), 13, C.ink, FontWeight.Bold, Modifier.clip(RoundedCornerShape(50)).background(accent)
                .clickable { TimeMachine.exit() }.padding(horizontal = 14.dp, vertical = 6.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1 to tr("1 h", "1 س"), 6 to tr("6 h", "6 س"), 24 to tr("24 h", "24 س"), 168 to tr("7 d", "7 أيام")).forEach { (h, l) ->
                val sel = TimeMachine.hours == h
                T(l, 12, if (sel) C.ink else C.sub, if (sel) FontWeight.Bold else FontWeight.Normal,
                    Modifier.clip(RoundedCornerShape(50)).background(if (sel) Color.White else C.glass)
                        .clickable(enabled = !TimeMachine.loading && !sel) { TimeMachine.load(state, h, scope) }
                        .padding(horizontal = 10.dp, vertical = 4.dp))
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(50)).background(C.glass).clickable(enabled = times.size > 1) { TimeMachine.play(scope) },
                contentAlignment = Alignment.Center) {
                Icon(if (TimeMachine.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = C.text, modifier = Modifier.size(20.dp))
            }
        }
        if (times.size > 1) TimeWheel(times)
        val alerts = TimeMachine.alertsNow().values.toList()
        val near = TimeMachine.eventsNear()
        if (f != null) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (alerts.isEmpty()) T(tr("No alerts then", "لا تنبيهات حينها"), 12, C.teal, maxLines = 1)
            else alerts.take(2).forEach { T("● $it", 12, C.red, maxLines = 1) }
            val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
            near.forEach { e -> T(clock.format(Date(e.optLong("t") * 1000)) + " · " + e.optString("msg"), 12, evColor(e.optString("kind")), maxLines = 1) }
            val prof = f.optString("prof").takeIf { it.isNotBlank() && it != "null" }
            val bits = listOfNotNull(
                if (f.isNull("w")) null else "%.1f W".format(f.optDouble("w")),
                if (f.isNull("cc")) null else "${f.optInt("cc")}°C",
                prof,
                if (f.isNull("wan")) null else tr("internet loss ", "فقد الإنترنت ") + pct(f.optDouble("wan")))
            if (bits.isNotEmpty()) T(bits.joinToString(" · "), 12, C.sub, maxLines = 1)
        }
    }
}

/** Frames per tick on the wheel, and the time between long ticks, for each range (frames are a minute apart for
 *  1–24 h, half an hour for 7 days). */
private fun wheelScale(hours: Int): Pair<Int, Long> = when (hours) {
    1 -> 1 to 600L                 // a tick a minute, long ones every 10 minutes
    6 -> 5 to 3600L                // 5 minutes, every hour
    24 -> 15 to 3 * 3600L          // 15 minutes, every 3 hours
    else -> 4 to 86400L            // 2 hours, every day
}

/** A tick's colour from how busy the CPU was: calm blue → amber → red. */
private fun loadColor(cpu: Double): Color {
    val calm = Color(0xFF8E9BFF); val warm = Color(0xFFE8C24A)
    val k = (cpu / 40.0).coerceIn(0.0, 1.0).toFloat()
    return if (cpu >= 70) C.red else androidx.compose.ui.graphics.lerp(calm, warm, k)
}

/**
 * The time machine's scroll wheel: ticks on an arc that turn under a fixed needle. Drag it (it keeps turning when
 * flung and settles on a tick), with a light click at each tick. Long ticks mark round hours (days on 7 days); a dot
 * over a tick is something that happened then. The time at the needle is above it.
 */
@Composable
private fun TimeWheel(times: List<Long>) {
    val n = times.size
    val (perTick, majorS) = wheelScale(TimeMachine.hours)
    val pos = remember(TimeMachine.data) { androidx.compose.animation.core.Animatable(TimeMachine.idx.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val events = TimeMachine.eventsList()
    val accent = LocalAccent.current
    // the wheel's position drives the frame shown; play and range changes move the wheel
    LaunchedEffect(pos) {
        var lastTick = Int.MIN_VALUE
        androidx.compose.runtime.snapshotFlow { pos.value }.collect { v ->
            val i = v.toInt().coerceIn(0, n - 1)
            if (i != TimeMachine.idx) TimeMachine.idx = i
            val tick = kotlin.math.round(v / perTick).toInt()
            if (lastTick != Int.MIN_VALUE && tick != lastTick && (dragging || pos.isRunning))
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            lastTick = tick
        }
    }
    LaunchedEffect(TimeMachine.idx) {
        if (!dragging && !pos.isRunning && kotlin.math.abs(pos.value - TimeMachine.idx) >= 1f) pos.snapTo(TimeMachine.idx.toFloat())
    }
    val clock = SimpleDateFormat(if (TimeMachine.hours >= 168) "EEE HH:mm" else "HH:mm", Locale.getDefault())
    val tz = java.util.TimeZone.getDefault()

    Box(Modifier.fillMaxWidth().height(104.dp)) {
        Canvas(Modifier.fillMaxSize().pointerInput(n, perTick) {
            val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
            detectHorizontalDragGestures(
                onDragStart = { TimeMachine.stop(); dragging = true; tracker.resetTracking(); scope.launch { pos.stop() } },
                onDragEnd = {
                    dragging = false
                    val pxPerTick = 10.dp.toPx()
                    val v = -tracker.calculateVelocity().x / pxPerTick * perTick        // frames per second
                    scope.launch {
                        pos.updateBounds(0f, (n - 1).toFloat())
                        val rest = androidx.compose.animation.core.exponentialDecay<Float>(frictionMultiplier = 1.6f).calculateTargetValue(pos.value, v)
                        val snapped = (kotlin.math.round(rest / perTick.toFloat()) * perTick).coerceIn(0f, (n - 1).toFloat())
                        pos.animateTo(snapped, androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 60f), v)
                    }
                },
                onDragCancel = { dragging = false },
            ) { change, dx ->
                tracker.addPosition(change.uptimeMillis, change.position)
                val pxPerTick = 10.dp.toPx()
                scope.launch { pos.snapTo((pos.value - dx / pxPerTick * perTick).coerceIn(0f, (n - 1).toFloat())) }
            }
        }) {
            val w = size.width
            // a clearly curved arc at any width: ticks 10 dp apart, the ends 66 dp below the top
            val r = (w * 0.6f).coerceIn(180.dp.toPx(), 420.dp.toPx())
            val stepRad = 10.dp.toPx() / r
            val maxRad = minOf(kotlin.math.acos(1f - 66.dp.toPx() / r), kotlin.math.asin(((w / 2 - 12.dp.toPx()) / r).coerceAtMost(1f)))
            val apex = 40.dp.toPx()
            val cx = w / 2; val cy = apex + r
            val centre = pos.value / perTick                       // in ticks
            val span = (maxRad / stepRad).toInt() + 1
            val minor = 13.dp.toPx(); val major = 22.dp.toPx()
            for (j in kotlin.math.floor(centre - span).toInt()..kotlin.math.ceil(centre + span).toInt()) {
                val fi = j * perTick
                if (fi < 0 || fi > n - 1) continue
                val th = (j - centre) * stepRad
                if (kotlin.math.abs(th) > maxRad) continue
                val sin = kotlin.math.sin(th); val cos = kotlin.math.cos(th)
                val t = times[fi]
                val local = t + tz.getOffset(t * 1000) / 1000
                val prevLocal = local - (times.getOrElse(fi - perTick) { t - perTick * 60L } .let { t - it })
                val isMajor = local / majorS != prevLocal / majorS
                val len = if (isMajor) major else minor
                val fade = 1f - (kotlin.math.abs(th) / maxRad).let { it * it } * 0.9f
                val col = if (isMajor) Color.White else loadColor(TimeMachine.cpuAt(fi))
                drawLine(col.copy(alpha = fade * if (isMajor) 0.9f else 0.75f),
                    Offset(cx + r * sin, cy - r * cos), Offset(cx + (r - len) * sin, cy - (r - len) * cos),
                    (if (isMajor) 2.6f else 2f) * density * 0.9f, cap = StrokeCap.Round)
                // something happened within this tick
                val tEnd = times.getOrElse(fi + perTick) { t + perTick * 60L }
                val ev = events.lastOrNull { it.optLong("t") in t until tEnd }
                if (ev != null) {
                    val rr = r + 7.dp.toPx()
                    drawCircle(evColor(ev.optString("kind")).copy(alpha = fade), 3.dp.toPx(), Offset(cx + rr * sin, cy - rr * cos))
                }
            }
            // the needle
            drawLine(accent.copy(alpha = 0.25f), Offset(cx, apex - 14.dp.toPx()), Offset(cx, apex + 30.dp.toPx()), 9.dp.toPx(), cap = StrokeCap.Round)
            drawLine(Color.White, Offset(cx, apex - 14.dp.toPx()), Offset(cx, apex + 30.dp.toPx()), 3.dp.toPx(), cap = StrokeCap.Round)
        }
        val i = TimeMachine.idx.coerceIn(0, n - 1)
        T(clock.format(Date(times[i] * 1000)), 17, Color.White, FontWeight.Bold, maxLines = 1,
            modifier = Modifier.align(Alignment.TopCenter))
        // the wheel's ends: how far back the range goes, and now
        T(tr("◀ earlier", "◀ أقدم"), 10, C.sub.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.BottomStart))
        T(tr("later ▶", "أحدث ▶"), 10, C.sub.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.BottomEnd))
    }
}
