package com.mel.jarvis.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mel.jarvis.AppState
import com.mel.jarvis.Screen
import com.mel.jarvis.objects
import com.mel.jarvis.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** bytes → "1.2 MB" */
fun fmtBytes(b: Double): String = when {
    b >= 1e9 -> "%.1f GB".format(b / 1e9)
    b >= 1e6 -> "%.1f MB".format(b / 1e6)
    b >= 1e3 -> "%.0f KB".format(b / 1e3)
    else -> "%.0f B".format(b)
}

private val PARTS get() = listOf(
    tr("Traffic", "الحركة"), tr("Devices", "الأجهزة"), tr("Sites", "المواقع"),
    tr("Files", "الملفات"), tr("Captures", "الالتقاط"), tr("Blocked", "المحظور"),
)

/** Starts blocking [body] (an ip or a domain): this needs approval, so it opens the approval screen. */
private suspend fun block(state: AppState, body: JSONObject) {
    runCatching { state.api.netPost("/block", body) }
        .onSuccess { r ->
            val id = r.optString("pending_approval")
            if (id.isNotEmpty()) state.go(Screen.Approval(id)) else state.toast = tr("Blocked", "تم الحظر")
        }
        .onFailure { state.toast = it.message }
}

@Composable
fun NetworkScreen(state: AppState) {
    Column(Modifier.fillMaxSize()) {
        NetworkBody(state, Modifier.weight(1f), onBack = { state.back() })
        BottomBar(state, Tab.NETWORK)
    }
}

/** The network page without the tab bar. Without [hero], [topGap] leaves room at the top for the home scene, zoomed onto it. */
@Composable
fun NetworkBody(state: AppState, modifier: Modifier, hero: Boolean = true,
        topGap: androidx.compose.ui.unit.Dp = 0.dp, onBack: () -> Unit) {
    var ov by remember { mutableStateOf<JSONObject?>(null) }
    var rates by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var wan by remember { mutableStateOf<JSONObject?>(null) }
    var part by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        while (true) {
            runCatching { JSONObject(state.api.net()) }.onSuccess { ov = it }.onFailure { if (ov == null) state.toast = it.message }
            runCatching { JSONArray(state.api.net("/rates?minutes=60")).objects() }.onSuccess { rates = it }
            runCatching { JSONObject(state.api.net("/wan?minutes=60")) }.onSuccess { wan = it }
            delay(20_000)
        }
    }
    val o = ov
    Column(modifier) {
        Header(tr("Network", "الشبكة"),
            if (o == null) tr("Loading…", "جارٍ التحميل…")
            else tr("${o.optInt("devices_online")} devices · ${o.optInt("connections")} connections",
                "${o.optInt("devices_online")} أجهزة · ${o.optInt("connections")} اتصال"),
            onBack, LezragIcon) {
            state.go(Screen.Chat(tr("Look at the network now: who is using it, anything unusual, and what you'd advise.",
                "افحص الشبكة الآن: من يستخدمها، وهل هناك شيء غير طبيعي، وما نصيحتك.")))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!hero) item { Spacer(Modifier.height(topGap)) }
            if (hero) item {
                val nic = o.arr("interfaces").firstOrNull { it.optString("iface") == "nic0" }
                val sec = o?.optJSONObject("security")
                NetworkHero(o?.let {
                    NetView(it.optInt("devices"), it.optInt("devices_online"), fmtBytes((nic?.optDouble("rx") ?: 0.0) / 3600),
                        fmtBytes((nic?.optDouble("tx") ?: 0.0) / 3600),
                        listOf("port_scans", "failed_logins", "big_transfers").sumOf { k -> sec.arr(k).size } > 0)
                }, Modifier.fillMaxWidth().height(200.dp))
            }
            item { InternetCard(state, wan) }
            item { SecurityCard(state, o?.optJSONObject("security")) }
            item { TrafficChart(rates) }
            item { Kpis(o) }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PARTS.forEachIndexed { i, l ->
                        val on = part == i
                        T(l, 16, if (on) C.ink else C.text, if (on) FontWeight.Bold else FontWeight.Normal,
                            Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else C.glass)
                                .border(1.dp, if (on) Color.White else C.stroke, RoundedCornerShape(50))
                                .clickable { part = i }.padding(horizontal = 20.dp, vertical = 10.dp))
                    }
                }
            }
            item {
                when (part) {
                    0 -> TrafficPart(o)
                    1 -> DevicesPart(state)
                    2 -> SitesPart(state, o)
                    3 -> FilesPart(state)
                    4 -> CapturesPart(state)
                    else -> BlockedPart(state)
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun SecurityCard(state: AppState, sec: JSONObject?) {
    val scans = sec.arr("port_scans"); val logins = sec.arr("failed_logins"); val big = sec.arr("big_transfers")
    val n = scans.size + logins.size + big.size
    val color = if (n > 0) C.red else LocalAccent.current
    GlassCard(Modifier.fillMaxWidth(), border = if (n > 0) C.red.copy(alpha = 0.6f) else C.stroke, padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Shield, null, tint = color, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                T(if (n == 0) tr("No scans, break-in attempts or big uploads", "لا فحص منافذ ولا محاولات دخول ولا رفع كبير")
                  else tr("$n security events", "$n أحداث أمنية"), 16, if (n > 0) C.red else C.text, FontWeight.Medium, Modifier.weight(1f))
            }
            scans.forEach { T(tr("Port scan from ${it.optString("who")}", "فحص منافذ من ${it.optString("who")}"), 15, C.sub) }
            logins.forEach { T(tr("${it.optInt("count")} failed logins from ${it.optString("who")}", "${it.optInt("count")} محاولة دخول فاشلة من ${it.optString("who")}"), 15, C.sub) }
            big.forEach { T(tr("${it.optString("size")}: ${it.optString("from")} → ${it.optString("to")}", "${it.optString("size")}: ${it.optString("from")} ← ${it.optString("to")}"), 15, C.sub) }
            if (n > 0) PrimaryButton(tr("Ask Lezrag", "اسأل لزرگ"), LezragIcon, {
                state.go(Screen.Chat(tr("Investigate the current network security events and tell me if I should block anything.",
                    "حقّق في الأحداث الأمنية الحالية على الشبكة وأخبرني هل يجب حظر شيء.")))
            }, Modifier.fillMaxWidth().padding(top = 6.dp))
        }
    }
}

/** Internet line quality, last hour: loss at each step of the path (router → provider → internet) and a loss bar per minute. */
@Composable
private fun InternetCard(state: AppState, w: JSONObject?) {
    val roles = w?.optJSONObject("roles")
    val inet = roles?.optJSONObject("internet")
    val loss = inet?.takeIf { !it.isNull("loss_pct") }?.optDouble("loss_pct")
    val accent = LocalAccent.current
    val color = when { loss == null -> C.sub; loss >= 5 -> C.red; loss >= 2 -> C.amber; else -> accent }
    GlassCard(Modifier.fillMaxWidth(), border = if (loss != null && loss >= 5) C.red.copy(alpha = 0.6f) else C.stroke, padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardLabel(tr("Internet line, last hour", "خط الإنترنت، آخر ساعة"), Modifier.weight(1f))
                if (loss != null) T(tr("$loss% loss", "فقد $loss%"), 15, color, FontWeight.Medium)
            }
            if (w == null || loss == null) { T(tr("Measuring… (once a minute)", "جارٍ القياس… (مرة كل دقيقة)"), 14, C.sub); Spacer(Modifier.height(8.dp)); SkeletonList(2); return@Column }
            T(w.optString("verdict"), 14, C.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("router" to tr("Router", "الراوتر"), "isp" to tr("Provider", "المزوّد"), "internet" to tr("Internet", "الإنترنت")).forEach { (k, label) ->
                    val r = roles.optJSONObject(k)
                    val l = r?.takeIf { !it.isNull("loss_pct") }?.optDouble("loss_pct")
                    val c = when { l == null -> C.sub; l >= 5 -> C.red; l >= 2 -> C.amber; else -> accent }
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.04f)).padding(10.dp)) {
                        T(label, 13, C.sub)
                        T(if (l == null) "–" else "$l%", 17, c, FontWeight.SemiBold)
                        T(r?.takeIf { !it.isNull("avg_ms") }?.let { "${it.optDouble("avg_ms").toInt()} ms" } ?: "", 12, C.sub)
                    }
                }
            }
            // one bar per minute: height = loss to the internet
            val pts = w.arr("points").filter { it.optString("role") == "internet" }
            if (pts.size >= 2) Canvas(Modifier.fillMaxWidth().height(44.dp)) {
                val bw = size.width / pts.size
                pts.forEachIndexed { i, p ->
                    val sent = p.optInt("sent").coerceAtLeast(1); val pl = p.optInt("lost") * 100.0 / sent
                    val c = when { pl >= 5 -> C.red; pl >= 2 -> C.amber; else -> accent.copy(alpha = 0.5f) }
                    val h = if (pl <= 0) 2f else (size.height * (0.15 + 0.85 * (pl / 100.0).coerceAtMost(1.0))).toFloat()
                    drawRect(c, Offset(i * bw + bw * 0.15f, size.height - h), Size(bw * 0.7f, h))
                }
            }
            if (loss >= 2) PrimaryButton(tr("Ask Lezrag", "اسأل لزرگ"), LezragIcon, {
                state.go(Screen.Chat(tr("Check the internet line quality and tell me where the fault is and what to do.",
                    "افحص جودة خط الإنترنت وأخبرني أين الخلل وماذا أفعل.")))
            }, Modifier.fillMaxWidth().padding(top = 4.dp))
        }
    }
}

/** Server internet traffic over the last hour, per minute: in (accent) and out (blue). */
@Composable
private fun TrafficChart(rates: List<JSONObject>) {
    val nic = rates.filter { it.optString("iface") == "nic0" || it.optString("iface") == "tailscale0" }
        .groupBy { it.optLong("t") }.toSortedMap().values
        .map { g -> g.sumOf { it.optDouble("rx") } to g.sumOf { it.optDouble("tx") } }
    val accent = LocalAccent.current
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardLabel(tr("Server traffic, last hour", "حركة السيرفر، آخر ساعة"), Modifier.weight(1f))
                val last = nic.lastOrNull()
                if (last != null) {
                    T("↓ ${fmtBytes(last.first / 60)}/s", 14, accent); Spacer(Modifier.width(10.dp))
                    T("↑ ${fmtBytes(last.second / 60)}/s", 14, C.blue)
                }
            }
            Spacer(Modifier.height(10.dp))
            if (nic.size < 2) T(tr("Collecting… (one point a minute)", "جارٍ الجمع… (نقطة كل دقيقة)"), 14, C.sub, modifier = Modifier.height(120.dp))
            else Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                val max = nic.maxOf { maxOf(it.first, it.second) }.coerceAtLeast(1.0)
                fun line(values: List<Double>, color: Color) {
                    val step = size.width / (values.size - 1)
                    val p = Path()
                    values.forEachIndexed { i, v ->
                        val x = i * step; val y = size.height - (v / max * size.height * 0.92).toFloat()
                        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                    val fill = Path().apply { addPath(p); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                    drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), Color.Transparent)))
                    drawPath(p, color, style = Stroke(3f))
                }
                for (k in 1..3) drawLine(Color.White.copy(alpha = 0.05f), Offset(0f, size.height * k / 4), Offset(size.width, size.height * k / 4))
                line(nic.map { it.second }, C.blue)
                line(nic.map { it.first }, accent)
            }
        }
    }
}

@Composable
private fun Kpis(o: JSONObject?) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(
            tr("Devices", "أجهزة") to "${o?.optInt("devices_online") ?: "–"}",
            tr("Connections", "اتصالات") to "${o?.optInt("connections") ?: "–"}",
            tr("DNS lookups", "استعلامات") to "${o?.optInt("dns_lookups") ?: "–"}",
            tr("Files", "ملفات") to "${o?.optInt("files") ?: "–"}",
        ).forEach { (l, v) ->
            GlassCard(Modifier.weight(1f), padding = PaddingValues(vertical = 12.dp, horizontal = 6.dp)) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    T(v, 20, LocalAccent.current, FontWeight.Bold)
                    T(l, 12, C.sub, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Row2(title: String, sub: String, right: String = "", color: Color = C.text, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(title, 16, color, FontWeight.Medium, maxLines = 1)
            if (sub.isNotEmpty()) T(sub, 13, C.sub, maxLines = 2)
        }
        if (right.isNotEmpty()) T(right, 14, C.sub)
        trailing()
    }
}

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Column { CardLabel(title); Spacer(Modifier.height(6.dp)); content() }
    }
}

@Composable
private fun TrafficPart(o: JSONObject?) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val ifs = o.arr("interfaces")
        val max = ifs.maxOfOrNull { it.optDouble("rx") + it.optDouble("tx") }?.coerceAtLeast(1.0) ?: 1.0
        Panel(tr("By container (last hour)", "حسب الحاوية (آخر ساعة)")) {
            if (ifs.isEmpty()) T(tr("No data yet", "لا بيانات بعد"), 14, C.sub)
            ifs.forEach { i ->
                Column(Modifier.padding(vertical = 6.dp)) {
                    Row { T(i.optString("name"), 15, modifier = Modifier.weight(1f)); T("↓ ${i.optString("in")}   ↑ ${i.optString("out")}", 13, C.sub) }
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(C.track)) {
                        Box(Modifier.fillMaxWidth(((i.optDouble("rx") + i.optDouble("tx")) / max).toFloat().coerceIn(0.01f, 1f))
                            .height(5.dp).clip(RoundedCornerShape(50)).background(LocalAccent.current))
                    }
                }
            }
        }
        Panel(tr("Who talks to whom", "من يتواصل مع من")) {
            val pairs = o.arr("top_pairs").take(15)
            if (pairs.isEmpty()) T(tr("Nothing yet", "لا شيء بعد"), 14, C.sub)
            pairs.forEach { p -> Row2(p.optString("from"), "→ " + p.optString("to"), p.optString("size")) }
        }
    }
}

/** Loads a network part as JSON whenever [key] changes. */
@Composable
private fun <R> load(state: AppState, path: String, key: Any = path, parse: (String) -> R): R? {
    var data by remember(key) { mutableStateOf<R?>(null) }
    LaunchedEffect(key) {
        runCatching { parse(state.api.net(path)) }.onSuccess { data = it }.onFailure { state.toast = it.message }
    }
    return data
}

@Composable
private fun DevicesPart(state: AppState) {
    var reload by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<JSONObject?>(null) }
    val devs = load(state, "/devices", "dev$reload") { JSONArray(it).objects() }
    Panel(tr("Devices on the home network", "الأجهزة على شبكة المنزل")) {
        if (devs == null) { T(tr("Scanning…", "جارٍ الفحص…"), 14, C.sub); SkeletonList(4) }
        devs.orEmpty().sortedWith(compareByDescending<JSONObject> { it.optBoolean("online") }.thenBy { it.optString("ip").split(".").lastOrNull()?.toIntOrNull() ?: 999 })
            .forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(if (d.optBoolean("online")) LocalAccent.current else C.sub, 8.dp)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        Row2(deviceName(d), "${d.optString("ip")} · ${d.optString("vendor").take(28)}", onClick = { open = d }) {
                            if (!d.optBoolean("trusted")) Pill(tr("unknown", "غير معروف"), C.amber, size = 11)
                        }
                    }
                }
            }
    }
    open?.let { d -> DeviceDialog(state, d, { open = null }) { open = null; reload++ } }
}

private fun deviceName(d: JSONObject) = d.optString("name").ifEmpty { d.optString("hostname") }.ifEmpty {
    d.optString("vendor").takeUnless { it.startsWith("(") }?.split(" ", ",")?.firstOrNull()?.ifEmpty { null } ?: d.optString("ip")
}

@Composable
private fun DeviceDialog(state: AppState, d: JSONObject, close: () -> Unit, saved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(d.optString("name").ifEmpty { d.optString("hostname") }) }
    val ip = d.optString("ip")
    val dns = load(state, "/dns?minutes=1440&client=$ip") { JSONObject(it).arr("lookups") }
    AlertDialog(onDismissRequest = close, containerColor = C.code,
        title = { Text(deviceName(d), color = C.text) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("$ip · ${d.optString("mac")}", 14, C.sub, mono = true)
                T(d.optString("vendor"), 14, C.sub)
                if (d.optBoolean("private_mac")) T(tr("Uses a private (random) MAC — a phone or laptop.", "يستخدم عنوان MAC عشوائياً — هاتف أو حاسوب."), 13, C.sub)
                CardLabel(tr("Name", "الاسم"))
                BasicTextField(name, { name = it }, singleLine = true, cursorBrush = SolidColor(C.teal),
                    textStyle = TextStyle(color = C.text, fontSize = 17.sp),
                    modifier = Modifier.fillMaxWidth().glass(RoundedCornerShape(12.dp)).padding(12.dp))
                CardLabel(tr("Sites it looked up today", "المواقع التي طلبها اليوم"))
                when {
                    dns == null -> SkeletonList(3)
                    dns.isEmpty() -> T(tr("None — it doesn't use Lezrag's DNS yet.", "لا شيء — لا يستخدم DNS لزرگ بعد."), 14, C.sub)
                    else -> dns.take(25).forEach { T("${it.optString("domain")}  ×${it.optInt("count")}", 14, mono = true) }
                }
            }
        },
        confirmButton = {
            TextButton({
                scope.launch {
                    runCatching { state.api.netPost("/devices/" + d.optString("mac"), JSONObject().put("name", name.trim()).put("trusted", true)) }
                        .onSuccess { saved() }.onFailure { state.toast = it.message }
                }
            }) { Text(tr("Save", "حفظ"), color = C.teal) }
        },
        dismissButton = {
            Row {
                TextButton({ scope.launch { close(); block(state, JSONObject().put("ip", ip).put("reason", "blocked from the app: ${deviceName(d)}")) } }) {
                    Text(tr("Block", "حظر"), color = C.red)
                }
                TextButton(close) { Text(tr("Close", "إغلاق"), color = C.sub) }
            }
        })
}

@Composable
private fun SitesPart(state: AppState, o: JSONObject?) {
    val scope = rememberCoroutineScope()
    val dns = load(state, "/dns?minutes=1440") { JSONObject(it) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (dns != null && !dns.optBoolean("dns_in_use")) {
            GlassCard(Modifier.fillMaxWidth(), border = C.amber.copy(alpha = 0.5f), padding = PaddingValues(16.dp)) {
                T(tr("To see the sites every home device visits, set the router's DHCP DNS to 192.168.100.53.",
                    "لرؤية المواقع التي تزورها كل أجهزة المنزل، اجعل DNS في إعدادات DHCP بالراوتر 192.168.100.53."), 15)
            }
        }
        Panel(tr("Sites the home looked up (24 h)", "المواقع التي طُلبت (24 س)")) {
            val rows = dns.arr("lookups")
            if (dns == null) SkeletonList(3)
            else if (rows.isEmpty()) T(tr("Nothing yet", "لا شيء بعد"), 14, C.sub)
            rows.take(60).forEach { r ->
                val blocked = r.optBoolean("blocked")
                Row2(r.optString("domain"), "${r.optString("device")} · ${r.optString("last")}", "×${r.optInt("count")}",
                    if (blocked) C.red else C.text) {
                    if (!blocked) Icon(Icons.Outlined.Block, null, tint = C.sub, modifier = Modifier.padding(start = 8.dp).size(22.dp).clickable {
                        scope.launch { block(state, JSONObject().put("domain", r.optString("domain")).put("reason", "blocked from the app")) }
                    })
                }
            }
        }
        Panel(tr("Secure sites the server's containers opened", "المواقع الآمنة التي فتحتها الحاويات")) {
            val s = o.arr("top_sites")
            if (s.isEmpty()) T(tr("Nothing yet", "لا شيء بعد"), 14, C.sub)
            s.take(30).forEach { Row2(it.optString("name"), "", "×${it.optInt("n")}") }
        }
    }
}

@Composable
private fun FilesPart(state: AppState) {
    val files = load(state, "/files") { JSONArray(it).objects() }
    val http = load(state, "/http?minutes=60") { JSONArray(it).objects() }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel(tr("Files that crossed the network (24 h)", "الملفات التي عبرت الشبكة (24 س)")) {
            if (files == null) SkeletonList(4)
            else if (files.isEmpty()) T(tr("None seen. Files inside HTTPS are encrypted and can't be seen.", "لم يُرَ شيء. الملفات داخل HTTPS مشفّرة ولا يمكن رؤيتها."), 14, C.sub)
            files.orEmpty().take(60).forEach { f ->
                Row2(f.optString("file"), "${f.optString("protocol")} · ${f.optString("who")} ${if (f.optString("direction") == "up") "↑" else "↓"} ${f.optString("server")} · ${f.optString("time")}", f.optString("size"))
            }
        }
        Panel(tr("Plain web requests (last hour)", "طلبات الويب غير المشفّرة (آخر ساعة)")) {
            if (http.isNullOrEmpty()) T(tr("None", "لا شيء"), 14, C.sub)
            http.orEmpty().take(40).forEach { h ->
                Row2("${h.optString("method")} ${h.optString("url")}", "${h.optString("client")} → ${h.optString("server")} · ${h.optString("time")}",
                    if (h.isNull("status")) "" else h.optString("status"))
            }
        }
    }
}

@Composable
private fun CapturesPart(state: AppState) {
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var seconds by remember { mutableIntStateOf(60) }
    var report by remember { mutableStateOf<String?>(null) }
    val caps = load(state, "/captures", "cap$reload") { JSONArray(it).objects() }
    LaunchedEffect(caps) { if (caps.orEmpty().any { it.optBoolean("running") }) { delay(8_000); reload++ } }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel(tr("Record the server's traffic", "تسجيل حركة السيرفر")) {
            T(tr("Saves every packet for a while, then Lezrag pulls out the conversations, protocols and any files.",
                "يحفظ كل الحزم لمدة، ثم يستخرج لزرگ المحادثات والبروتوكولات وأي ملفات."), 14, C.sub)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 300).forEach { s ->
                    val on = seconds == s
                    T(if (s < 60) "${s}s" else "${s / 60}m", 15, if (on) C.ink else C.text, if (on) FontWeight.Bold else FontWeight.Normal,
                        Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else C.glass).border(1.dp, C.stroke, RoundedCornerShape(50))
                            .clickable { seconds = s }.padding(horizontal = 18.dp, vertical = 8.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            PrimaryButton(tr("Start recording", "ابدأ التسجيل"), Icons.Outlined.FiberManualRecord, {
                scope.launch {
                    runCatching { state.api.netPost("/capture", JSONObject().put("seconds", seconds)) }
                        .onSuccess { state.toast = tr("Recording…", "جارٍ التسجيل…"); reload++ }.onFailure { state.toast = it.message }
                }
            }, Modifier.fillMaxWidth())
        }
        Panel(tr("Recordings", "التسجيلات")) {
            if (caps.isNullOrEmpty()) T(tr("None yet", "لا شيء بعد"), 14, C.sub)
            caps.orEmpty().forEach { c ->
                val running = c.optBoolean("running")
                Row2(c.optString("name").removePrefix("cap-").removeSuffix(".pcap"), fmtBytes(c.optDouble("size")) + " · " + ago(c.optDouble("time")),
                    if (running) tr("recording…", "يسجّل…") else tr("Open", "افتح"), if (running) C.amber else C.text,
                    onClick = if (running) null else ({ report = c.optString("name") }))
            }
        }
    }
    report?.let { CaptureReport(state, it) { report = null } }
}

@Composable
private fun CaptureReport(state: AppState, name: String, close: () -> Unit) {
    val r = load(state, "/captures/$name") { JSONObject(it) }
    AlertDialog(onDismissRequest = close, containerColor = C.code,
        title = { Text(tr("Recording report", "تقرير التسجيل"), color = C.text) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (r == null) { LezragLoader(tr("Analysing…", "جارٍ التحليل…"), size = 56.dp); return@Column }
                CardLabel(tr("Conversations", "المحادثات"))
                r.arr("conversations").take(15).forEach { T("${it.optString("a")} ⇄ ${it.optString("b")}  ${it.optString("bytes")}", 13, mono = true) }
                val sites = r.arr("sites")
                if (sites.isNotEmpty()) {
                    CardLabel(tr("Sites", "المواقع"))
                    sites.take(20).forEach { T(it.optString("name", it.toString()), 13, mono = true) }
                }
                CardLabel(tr("Files found", "الملفات المستخرجة"))
                val files = r.arr("files")
                if (files.isEmpty()) T(tr("None", "لا شيء"), 13, C.sub)
                files.take(30).forEach { T("${it.optString("proto")}  ${it.optString("name")}  ${fmtBytes(it.optDouble("size"))}\n${it.optString("type")}", 13, mono = true) }
                CardLabel(tr("Protocols", "البروتوكولات"))
                val protos = (r.opt("protocols") as? JSONArray)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                CodeBlock(protos.take(14).joinToString("\n") { it.replace(Regex("\\s{2,}"), "  ") })
            }
        },
        confirmButton = {
            TextButton({ close(); state.go(Screen.Chat(tr("Explain the capture report $name: what happened on the network and anything suspicious.",
                "اشرح تقرير التسجيل $name: ماذا حدث على الشبكة وهل هناك شيء مريب."))) }) { Text(tr("Ask Lezrag", "اسأل لزرگ"), color = C.teal) }
        },
        dismissButton = { TextButton(close) { Text(tr("Close", "إغلاق"), color = C.sub) } })
}

@Composable
private fun BlockedPart(state: AppState) {
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val b = load(state, "/blocked", "bl$reload") { JSONObject(it) }
    fun unblock(body: JSONObject) = scope.launch {
        runCatching { state.api.netPost("/unblock", body) }.onSuccess { state.toast = tr("Unblocked", "أُلغي الحظر"); reload++ }
            .onFailure { state.toast = it.message }
    }
    Panel(tr("Blocked", "المحظور")) {
        T(tr("Blocking always asks for your approval first. The router, the server and the containers can't be blocked.",
            "الحظر يطلب موافقتك دائماً. لا يمكن حظر الراوتر ولا السيرفر ولا الحاويات."), 13, C.sub)
        Spacer(Modifier.height(6.dp))
        val ips = b.arr("ips")
        val doms = (b?.opt("domains") as? JSONArray)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        if (b != null && ips.isEmpty() && doms.isEmpty()) T(tr("Nothing is blocked", "لا شيء محظور"), 15, C.sub)
        ips.forEach { i ->
            Row2(i.optString("ip"), i.optString("reason").ifEmpty { ago(i.optDouble("since")) }) {
                TextButton({ unblock(JSONObject().put("ip", i.optString("ip"))) }) { Text(tr("Unblock", "إلغاء"), color = C.teal) }
            }
        }
        doms.forEach { d ->
            Row2(d, tr("domain (home DNS)", "نطاق (DNS المنزل)")) {
                TextButton({ unblock(JSONObject().put("domain", d)) }) { Text(tr("Unblock", "إلغاء"), color = C.teal) }
            }
        }
    }
}
