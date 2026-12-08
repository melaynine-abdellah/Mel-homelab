package com.mel.jarvis.ui

import com.mel.jarvis.tr
import com.mel.jarvis.Lang

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.mel.jarvis.AppState
import com.mel.jarvis.Screen
import com.mel.jarvis.objects
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

// --- data pulled out of /api/app/overview ---------------------------------------

data class Ct(
    val vmid: Int, val name: String, val running: Boolean, val ramPct: Double, val diskPct: Double,
    val ip: String?, val uptime: String, val problem: String?,
    val desc: String = "",                   // what it is for (Proxmox Notes, "en: …" / "ar: …" lines)
    val tags: List<String> = emptyList(),    // Proxmox tags: apps, data, lab, agent… pick its drawing
)

/** The server's description in the app's language: the "ar:" / "en:" line of its Notes, or the whole Notes. */
fun Ct.describe(): String {
    val lines = desc.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val want = if (com.mel.jarvis.Lang.ar) "ar:" else "en:"
    return lines.firstOrNull { it.lowercase().startsWith(want) }?.substring(3)?.trim()
        ?: lines.filterNot { it.lowercase().startsWith("en:") || it.lowercase().startsWith("ar:") }.joinToString(" ")
            .ifEmpty { lines.firstOrNull()?.substringAfter(':')?.trim().orEmpty() }
}

data class Svc(val name: String, val address: String, val up: Boolean, val ms: Double?)

fun JSONObject?.arr(key: String): List<JSONObject> = (this?.opt(key) as? JSONArray)?.objects() ?: emptyList()

private val NICE = mapOf("minio" to "MinIO", "minio-console" to "MinIO console", "coolify" to "Coolify",
    "filebrowser" to "FileBrowser", "laravel" to "Laravel", "web-apps-http" to "Web apps",
    "apps-front" to "Apps (nginx front)", "apps-https" to "Apps HTTPS", "mariadb" to "MariaDB",
    "postgres" to "PostgreSQL", "redis" to "Redis")

fun niceService(n: String) = NICE[n] ?: n.replaceFirstChar { it.uppercase() }

fun services(o: JSONObject?) = o.arr("services").map {
    Svc(niceService(it.optString("service")), it.optString("address"), it.optBoolean("up"),
        if (it.isNull("latency_ms")) null else it.optDouble("latency_ms"))
}

fun containers(o: JSONObject?): List<Ct> {
    val svcs = services(o)
    val alerts = o.arr("alerts")
    val order = CtOrder.ids
    return o.arr("containers").filter { it.optString("type") == "lxc" }
        .sortedBy { val i = order.indexOf(it.optInt("vmid")); if (i < 0) 10_000 + it.optInt("vmid") else i }.map { c ->
        val vmid = c.optInt("vmid")
        val ip = c.optString("ip").takeIf { it.isNotBlank() && it != "null" }
        val running = c.optString("status") == "running"
        val down = svcs.firstOrNull { !it.up && ip != null && it.address.startsWith("$ip:") }
        val alert = alerts.firstOrNull { it.optString("key").startsWith("ct.$vmid") }
        Ct(vmid, c.optString("name"), running, c.optDouble("ram_pct", 0.0), c.optDouble("disk_pct", 0.0), ip,
            c.optString("uptime"),
            when {
                !running -> tr("Stopped", "متوقفة")
                down != null -> tr("${down.name} not responding", "${down.name} لا ترد")
                alert != null -> alert.optString("message")
                else -> null
            },
            c.optString("description").takeUnless { it == "null" }.orEmpty(),
            (c.opt("tags") as? JSONArray)?.let { t -> (0 until t.length()).map { t.optString(it).lowercase() } }.orEmpty())
    }
}

fun pct(v: Double) = if (v >= 10 || v == 0.0) "${v.toInt()}%" else "%.1f%%".format(v).replace(".0%", "%")

fun upFor(seconds: Long): String {
    val d = seconds / 86400; val h = (seconds % 86400) / 3600; val m = (seconds % 3600) / 60
    if (!Lang.ar) return when {
        d > 0 -> "${d}d ${h}h"
        h > 0 -> "${h}h ${m}m"
        else -> "${m}m"
    }
    val days = when (d) { 0L -> ""; 1L -> "يوم"; 2L -> "يومين"; in 3..10 -> "$d أيام"; else -> "$d يوماً" }
    val hours = when (h) { 0L -> ""; 1L -> "ساعة"; 2L -> "ساعتين"; in 3..10 -> "$h ساعات"; else -> "$h ساعة" }
    return when {
        days.isNotEmpty() && hours.isNotEmpty() -> "$days و$hours"
        days.isNotEmpty() -> days
        hours.isNotEmpty() -> hours
        else -> "$m دقيقة"
    }
}

fun ago(ts: Double): String {
    val s = (System.currentTimeMillis() / 1000.0 - ts).toLong()
    return when {
        s < 60 -> tr("now", "الآن")
        s < 3600 -> tr("${s / 60}m ago", "منذ ${s / 60} د")
        s < 86400 -> tr("${s / 3600}h ago", "منذ ${s / 3600} س")
        s < 172800 -> tr("Yesterday", "أمس")
        s < 259200 -> tr("2 days ago", "قبل يومين")
        else -> tr("${s / 86400} days ago", "قبل ${s / 86400} أيام")
    }
}

/** The owner's container order (set by dragging in the customize screen), used everywhere containers are listed. */
object CtOrder { val ids = androidx.compose.runtime.mutableStateListOf<Int>() }

// --- home sections (the owner reorders, resizes and hides them) ------------------------

enum class HomeSection(val label: String, val defaultSize: Int, val defaultOn: Boolean) {
    STATS(tr("Gauges (CPU, RAM, disk)", "المؤشرات (المعالج، الرام، القرص)"), 1, true),
    TITLE(tr("Server name and uptime", "اسم السيرفر ومدة التشغيل"), 1, true),
    CLUSTER(tr("Server and containers drawing", "رسم السيرفر والحاويات"), 2, true),
    STATUS(tr("Status bar", "شريط الحالة"), 1, true),
    USAGE(tr("Memory ranking", "ترتيب استهلاك الذاكرة"), 1, true),
    TREND(tr("CPU trend", "منحنى المعالج"), 1, true),
    MENU(tr("Round menu and Lezrag button", "القائمة الدائرية وزر لزرگ"), 2, true),
    SERVICES(tr("Services", "الخدمات"), 1, false),
    ALERTS(tr("Active alerts", "التنبيهات النشطة"), 1, false),
    CHATS(tr("Recent conversations", "آخر المحادثات"), 1, false),
    NETWORK(tr("Network", "الشبكة"), 1, false),
}

/** The home grid: [GRID_COLS] columns across the screen, rows of [GRID_ROW_DP] dp. */
const val GRID_COLS = 4
const val GRID_ROW_DP = 8

/** Default height of each section, in grid rows, when it spans the full width. */
fun defaultRows(s: HomeSection) = when (s) {
    HomeSection.STATS -> 15; HomeSection.TITLE -> 11; HomeSection.CLUSTER -> 38; HomeSection.STATUS -> 8
    HomeSection.USAGE -> 30; HomeSection.TREND -> 24; HomeSection.MENU -> 13; HomeSection.SERVICES -> 24
    HomeSection.ALERTS -> 20; HomeSection.CHATS -> 24; HomeSection.NETWORK -> 17
}

/** Accent colours a section can take (index 0 = the app's teal). */
val ACCENTS = listOf(
    androidx.compose.ui.graphics.Color(0xFF22E0BF), androidx.compose.ui.graphics.Color(0xFF3D9DF2),
    androidx.compose.ui.graphics.Color(0xFFE8C24A), androidx.compose.ui.graphics.Color(0xFFB07CF2),
    androidx.compose.ui.graphics.Color(0xFF5FD39A), androidx.compose.ui.graphics.Color(0xFFF0625F),
    androidx.compose.ui.graphics.Color(0xFFE8EAED),
)

/**
 * One block on the home screen, placed on the grid like a design tool's layer: position and size in grid
 * cells, and its own look. The list order is the layer order (later = on top). [id] is unique, so a
 * section can appear more than once (duplicates).
 */
data class HomeItem(
    val section: HomeSection, val size: Int = 1, val visible: Boolean = true,
    val id: String = section.name,
    val col: Int = 0, val row: Int = 0, val w: Int = GRID_COLS, val h: Int = defaultRows(section),
    val pad: Int = 0,               // inner padding, dp
    val gap: Int = 0,               // space around it, dp
    val card: Boolean = false,      // dark card behind it
    val alpha: Float = 1f,          // opacity of the whole block
    val radius: Int = 16,           // card corner radius, dp
    val border: Boolean = false,
    val glow: Boolean = false,
    val text: Float = 1f,           // text scale
    val accent: Int = 0,            // index in ACCENTS
)

val SIZE_LABELS = listOf(tr("Small", "مصغّر"), tr("Medium", "وسط"), tr("Large", "كبير"))

const val HOME_VERSION = 2

/** The home screen as it ships: a slim header, the server drawing big in the middle, the gauges and the menu.
 *  Everything else is hidden (Add brings it back). */
fun defaultHome(): List<HomeItem> {
    val on = listOf(
        HomeItem(HomeSection.TITLE, col = 0, row = 0, w = 2, h = 8),
        HomeItem(HomeSection.STATUS, col = 2, row = 0, w = 2, h = 8),
        HomeItem(HomeSection.CLUSTER, row = 8, h = 62),
        HomeItem(HomeSection.STATS, row = 70, h = 14),
        HomeItem(HomeSection.MENU, row = 84, h = 14),
    )
    return on + HomeSection.entries.filter { s -> on.none { it.section == s } }.map { HomeItem(it, visible = false, row = 98) }
}

fun parseHome(raw: String): List<HomeItem> {
    if (raw.isBlank()) return defaultHome()
    if (raw.trimStart().startsWith("[")) runCatching {
        val a = org.json.JSONArray(raw)
        val items = (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val sec = HomeSection.entries.firstOrNull { it.name == o.optString("s") } ?: return@mapNotNull null
            HomeItem(sec, 1, o.optBoolean("v", true), o.optString("id", sec.name),
                o.optInt("c"), o.optInt("r"), o.optInt("w", GRID_COLS).coerceIn(1, GRID_COLS), o.optInt("h", defaultRows(sec)).coerceAtLeast(3),
                o.optInt("pad"), o.optInt("gap"), o.optBoolean("card"), o.optDouble("a", 1.0).toFloat(), o.optInt("rad", 16),
                o.optBoolean("bd"), o.optBoolean("gl"), o.optDouble("t", 1.0).toFloat(), o.optInt("ac").coerceIn(0, ACCENTS.size - 1))
        }.distinctBy { it.id }
        // sections added to the app since the layout was saved: hidden, at the bottom
        val bottom = items.maxOfOrNull { it.row + it.h } ?: 0
        // sections added to the app since the layout was saved: at the bottom, shown if they are on by default
        var y = bottom
        return items + HomeSection.entries.filter { s -> items.none { it.section == s } }.map {
            HomeItem(it, visible = it.defaultOn, row = y).also { n -> if (n.visible) y += n.h }
        }
    }
    // the old list format (or nothing saved): stack the sections one under another
    val saved = raw.split(",").mapNotNull { e ->
        val p = e.split(":")
        val sec = HomeSection.entries.firstOrNull { it.name == p.getOrNull(0) } ?: return@mapNotNull null
        HomeItem(sec, p.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 2) ?: sec.defaultSize, p.getOrNull(2) != "0")
    }.distinctBy { it.section }
    val all = saved + HomeSection.entries.filter { s -> saved.none { it.section == s } }.map { HomeItem(it, it.defaultSize, it.defaultOn) }
    var y = 0
    return all.map { it ->
        val h = when { it.size == 0 -> 7; it.size == 2 && it.section != HomeSection.CLUSTER -> defaultRows(it.section) * 13 / 10; else -> defaultRows(it.section) }
        val placed = it.copy(size = 1, row = y, h = h)
        if (it.visible) y += h
        placed
    }.let { list -> list.map { if (it.visible) it else it.copy(row = y) } }
}

fun formatHome(items: List<HomeItem>): String = org.json.JSONArray().apply {
    items.forEach { i ->
        put(org.json.JSONObject().put("s", i.section.name).put("id", i.id).put("v", i.visible)
            .put("c", i.col).put("r", i.row).put("w", i.w).put("h", i.h).put("pad", i.pad).put("gap", i.gap)
            .put("card", i.card).put("a", i.alpha.toDouble()).put("rad", i.radius).put("bd", i.border).put("gl", i.glow)
            .put("t", i.text.toDouble()).put("ac", i.accent))
    }
}.toString()

fun overlaps(a: HomeItem, b: HomeItem) = a.col < b.col + b.w && b.col < a.col + a.w && a.row < b.row + b.h && b.row < a.row + a.h

/** Pull visible blocks up into empty space (after one is hidden or deleted), keeping their columns. */
fun compact(items: List<HomeItem>): List<HomeItem> {
    val out = items.toMutableList()
    out.indices.filter { out[it].visible }.sortedBy { out[it].row }.forEach { i ->
        var it = out[i]
        while (it.row > 0) {
            val up = it.copy(row = it.row - 1)
            if (out.indices.any { j -> j != i && out[j].visible && overlaps(up, out[j]) }) break
            it = up
        }
        out[i] = it
    }
    return out
}

// --- bottom navigation --------------------------------------------------------------

enum class Tab(val icon: ImageVector, val screen: Screen, val label: String, val defaultOn: Boolean = true, val locked: Boolean = false) {
    HOME(Icons.Outlined.Home, Screen.Home, tr("Home", "الرئيسية"), locked = true),
    OVERVIEW(Icons.Outlined.PieChart, Screen.Overview, tr("Overview", "نظرة عامة")),
    ACTIONS(Icons.Outlined.Apps, Screen.Containers, tr("Containers", "الحاويات")),
    ALERTS(Icons.Outlined.WarningAmber, Screen.Alerts, tr("Alerts", "التنبيهات")),
    NETWORK(Icons.Outlined.Lan, Screen.Network, tr("Network", "الشبكة"), defaultOn = false),
    BROWSER(Icons.Outlined.Public, Screen.Browser(), tr("Browser", "المتصفح"), defaultOn = false),
    HARDWARE(Icons.Outlined.Thermostat, Screen.Hardware, tr("Power & heat", "الطاقة والحرارة"), defaultOn = false),
    STORAGE(Icons.Outlined.Storage, Screen.Storage, tr("Storage", "التخزين"), defaultOn = false),
    FORECAST(Icons.Outlined.Timeline, Screen.Forecast, tr("Forecasts", "التنبؤات"), defaultOn = false),
    CHAT(LezragIcon, Screen.Chat(), tr("Chat", "المحادثة"), defaultOn = false),
    TERMINAL(Icons.Outlined.Terminal, Screen.Terminal(), tr("Terminal", "الطرفية")),
    SETTINGS(Icons.Outlined.Tune, Screen.Settings, tr("Settings", "الإعدادات"), locked = true),
}

/** "HOME,OVERVIEW,…": shown tabs in order; empty = the defaults */
fun parseTabs(raw: String): List<Pair<Tab, Boolean>> {
    if (raw.isBlank()) return Tab.entries.map { it to it.defaultOn }
    val shown = raw.split(",").mapNotNull { n -> Tab.entries.firstOrNull { it.name == n } }.distinct()
    val all = shown + Tab.entries.filter { it !in shown }
    return all.map { it to (it in shown || it.locked) }
}

fun formatTabs(tabs: List<Pair<Tab, Boolean>>) = tabs.filter { it.second }.joinToString(",") { it.first.name }

@Composable
fun BottomBar(state: AppState, current: Tab, modifier: Modifier = Modifier, onTab: ((Tab) -> Unit)? = null) {
    Row(
        modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth()
            .clip(RoundedCornerShape(50)).background(Color(0xE61C1D21)).border(1.dp, C.stroke, RoundedCornerShape(50))
            .padding(8.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        state.tabs.filter { it.second }.map { it.first }.forEach { t ->
            val on = t == current
            val badge = t == Tab.ALERTS && state.overview.arr("alerts").isNotEmpty()
            Box {
                Box(
                    Modifier.size(52.dp)
                        .then(if (on) Modifier.shadow(2.dp, CircleShape, ambientColor = Color.White, spotColor = Color.White) else Modifier)
                        .clip(CircleShape).background(if (on) Color.White else C.glass)
                        .border(1.dp, if (on) Color.White else C.stroke, CircleShape)
                        .clickable { onTab?.invoke(t) ?: state.tab(t.screen) },
                    contentAlignment = Alignment.Center,
                ) { Icon(t.icon, null, tint = if (on) C.ink else C.text, modifier = Modifier.size(26.dp)) }
                if (badge) Box(Modifier.align(Alignment.TopEnd).size(12.dp).clip(CircleShape).background(C.red))
            }
        }
    }
}

@Composable
fun BoxScope.Toast(state: AppState) {
    val msg = state.toast ?: return
    LaunchedEffect(msg) { delay(2800); state.toast = null }
    Box(
        Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp, start = 24.dp, end = 24.dp)
            .clip(RoundedCornerShape(20.dp)).background(Color(0xF01C1D21)).border(1.dp, C.stroke, RoundedCornerShape(20.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) { T(msg, 15) }
}

/** A banner shown when the API cannot be reached. */
@Composable
fun OfflineBanner(state: AppState) {
    val e = state.error ?: return
    GlassCard(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp), border = C.amber.copy(alpha = 0.5f),
        padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        T(tr("Can't reach Lezrag: $e", "لا أصل إلى لزرگ: $e"), 14, C.amber, maxLines = 2)
    }
}
