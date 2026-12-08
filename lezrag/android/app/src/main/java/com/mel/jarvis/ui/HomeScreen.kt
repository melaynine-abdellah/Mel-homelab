package com.mel.jarvis.ui

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import com.mel.jarvis.tr
import com.mel.jarvis.Lang

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.mel.jarvis.AppState
import com.mel.jarvis.Screen
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

/** Countdown text "mm:ss" until [expires] (unix seconds), ticking every second. */
@Composable
fun countdown(expires: Double): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expires) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val left = max(0, (expires - now / 1000.0).toInt())
    return "%02d:%02d".format(left / 60, left % 60)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(state: AppState) {
    val o = state.overview
    val node = TimeMachine.pastNode(o?.optJSONObject("node"))
    val cts = TimeMachine.pastCts(containers(o))
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { TimeMachine.exit() } }
    val svcDown = services(o).filter { !it.up }
    val alerts = o.arr("alerts")
    val approvals = o.arr("approvals")
    val ctIps = cts.mapNotNull { it.ip }.toSet()
    // a down service inside a container is that container's problem: count it once
    val problems = cts.count { it.problem != null } + svcDown.count { it.address.substringBefore(':') !in ctIps } + alerts.count { !it.optString("key").startsWith("ct.") && !it.optString("key").startsWith("svc.") }

    LaunchedEffect(Unit) { state.loadRecent() }
    LaunchedEffect(Unit) {      // the shipped layout fills this phone's screen exactly
        kotlinx.coroutines.delay(400)
        if (state.fitPending && state.homeRowsFit > 0) { state.fitPending = false; state.fitHome(); state.undoStack.removeLastOrNull() }
    }
    var editing by state::homeEditing
    var selected by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(editing) {
        when { adding -> adding = false; selected != null -> selected = null; else -> editing = false }
    }

    // a server opened in place: the camera flies to its building, the rest of home fades out, then its
    // details and the tab bar come in. Back runs it in reverse.
    val cam = remember { androidx.compose.animation.core.Animatable(if (state.homeFocus != null) 1f else 0f) }
    val panel = remember { androidx.compose.animation.core.Animatable(if (state.homeFocus != null) 1f else 0f) }
    val scope = rememberCoroutineScope()
    var focusJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val smooth = androidx.compose.animation.core.FastOutSlowInEasing
    fun focus(key: String) {
        if (editing) return
        TimeMachine.exit()
        focusJob?.cancel()
        focusJob = scope.launch {
            if (state.homeFocus != null && state.homeFocus != key) panel.animateTo(0f, androidx.compose.animation.core.tween(200))
            state.homeFocus = key
            launch { kotlinx.coroutines.delay(520); panel.animateTo(1f, androidx.compose.animation.core.tween(450, easing = smooth)) }
            cam.animateTo(1f, androidx.compose.animation.core.tween(850, easing = smooth))
        }
    }
    fun unfocus() {
        focusJob?.cancel()
        focusJob = scope.launch {
            panel.animateTo(0f, androidx.compose.animation.core.tween(280, easing = smooth))
            cam.animateTo(0f, androidx.compose.animation.core.tween(750, easing = smooth))
            state.homeFocus = null
        }
    }
    androidx.activity.compose.BackHandler(state.homeFocus != null) { unfocus() }
    val fade = 1f - (cam.value * 1.6f).coerceAtMost(1f)
    var homeOrigin by remember { mutableStateOf(Offset.Zero) }
    var homeSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val gapPx = homeSize.height * 0.34f                         // room left at the top for the zoomed building
    val headerPx = with(dens) { 80.dp.toPx() }
    val focusAt = homeOrigin + Offset(homeSize.width / 2f, headerPx + gapPx / 2f)

    Box(Modifier.fillMaxSize().onGloballyPositioned { homeOrigin = it.positionInRoot(); homeSize = it.size }) {
    Column(Modifier.fillMaxSize()) {
        // top bar (long-press the name to edit the screen like a design tool)
        Row(Modifier.fillMaxWidth().graphicsLayer { alpha = fade }.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Icons.Outlined.Menu, { state.tab(Screen.Settings) }, Modifier.popIn(0))
            var snaps by remember { mutableStateOf(0) }
            val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
            LaunchedEffect(Intro.startedAt) { if (Intro.startedAt != 0L) { kotlinx.coroutines.delay(700); snaps++ } }   // one snap each time the app opens
            Row(Modifier.weight(1f).popIn(1).clip(RoundedCornerShape(50))
                .combinedClickable(onClick = {
                    snaps++
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                }, onLongClick = { editing = !editing; selected = null; adding = false }),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                SnapLogo(Modifier.size(38.dp), C.teal, loop = false, snapKey = snaps.takeIf { it > 0 }, stroke = 4.4f)
                Spacer(Modifier.width(10.dp))
                T(tr("Lezrag", "لزرگ"), 26, weight = FontWeight.Bold)
            }
            // edit the layout (also: long-press the title)
            CircleButton(if (editing) Icons.Outlined.Check else Icons.Outlined.DashboardCustomize,
                { editing = !editing; selected = null; adding = false }, Modifier.popIn(2), size = 48.dp,
                tint = if (editing) C.ink else C.text, fill = if (editing) C.teal else C.glass)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.popIn(3)) {
                CircleButton(Icons.Outlined.NotificationsNone, { state.tab(Screen.Alerts) })
                if (alerts.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).size(12.dp).clip(CircleShape).background(C.red))
            }
        }
        if (editing) EditToolbar(state, onAdd = { adding = true; selected = null }) { editing = false; selected = null; adding = false }
        else OfflineBanner(state)
        Box(Modifier.weight(1f)) {
            HomeGrid(state, editing, selected, { selected = it; if (it != null) adding = false },
                bottomInset = if (editing && (selected != null || adding)) PANEL_H else 0.dp) { item, w, h ->
                Box(Modifier.graphicsLayer { alpha = if (item.section == HomeSection.CLUSTER) 1f else fade }) {
                    Section(state, item, w, h, o, node, cts, alerts, approvals, problems,
                        focusK = cam.value, focusAt = focusAt, onFocus = { focus(it) })
                }
            }
            if (editing && adding) AddPanel(state, Modifier.align(Alignment.BottomCenter), { selected = it; adding = false }) { adding = false }
            selected?.let { id ->
                if (editing) PropertiesPanel(state, id, Modifier.align(Alignment.BottomCenter), { selected = null }) { selected = it }
            }
        }
    }

    // the opened server, over the zoomed scene
    val fv = state.homeFocus
    if (fv != null && panel.value > 0f) {
        val pk = panel.value
        val gap = with(dens) { gapPx.toDp() }
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = pk }
            .background(Brush.verticalGradient(
                0f to Color.Transparent,
                ((headerPx + gapPx * 0.85f) / homeSize.height.coerceAtLeast(1)).coerceIn(0f, 1f) to Color.Transparent,
                ((headerPx + gapPx * 1.15f) / homeSize.height.coerceAtLeast(1)).coerceIn(0f, 1f) to C.bgBottom.copy(alpha = 0.94f),
                1f to C.bgBottom.copy(alpha = 0.97f)))) {
            val m = Modifier.weight(1f).graphicsLayer { translationY = (1 - pk) * 80f }
            androidx.compose.runtime.key(fv) {
                when {
                    fv == "host" -> OverviewBody(state, m, hero = false, topGap = gap, onBack = { unfocus() })
                    fv == "power" -> HardwareBody(state, m, hero = false, topGap = gap, onBack = { unfocus() })
                    fv == "router" -> NetworkBody(state, m, hero = false, topGap = gap, onBack = { unfocus() })
                    else -> ContainerBody(state, fv.removePrefix("ct:").toInt(), m, hero = false, topGap = gap, onBack = { unfocus() })
                }
            }
            val tab = when (fv) { "host" -> Tab.OVERVIEW; "power" -> Tab.HARDWARE; "router" -> Tab.NETWORK; else -> Tab.ACTIONS }
            BottomBar(state, tab, Modifier.graphicsLayer { translationY = (1 - pk) * 120f }) { t ->
                if (t == Tab.HOME) unfocus()
                else { state.homeFocus = null; scope.launch { cam.snapTo(0f); panel.snapTo(0f) }; state.tab(t.screen) }
            }
        }
    }
    }
}

/** One section's content, filling the block it was given on the grid ([w] x [h]). */
@Composable
private fun Section(
    state: AppState, item: HomeItem, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp,
    o: org.json.JSONObject?, node: org.json.JSONObject?, cts: List<Ct>, alerts: List<org.json.JSONObject>,
    approvals: List<org.json.JSONObject>, problems: Int,
    focusK: Float = 0f, focusAt: Offset? = null, onFocus: (String) -> Unit = {},
) {
    val accent = LocalAccent.current
    val hv = h.value
    val large = hv >= defaultRows(item.section) * GRID_ROW_DP * 1.2f
    fun rows(per: Float, chrome: Float) = ((hv - chrome) / per).toInt().coerceAtLeast(1)
    if (o == null && item.section in NEEDS_OVERVIEW) { HomeSkeleton(item.section, w, hv); return }
    when (item.section) {
        HomeSection.STATS -> KpiRow(node, cts, hv >= 150f) { state.go(Screen.Storage) }
        HomeSection.TITLE -> Column(Modifier.fillMaxWidth().popIn(4).padding(horizontal = if (w < 300.dp) 22.dp else 0.dp),
            horizontalAlignment = if (w < 300.dp) Alignment.Start else Alignment.CenterHorizontally) {
            T(node?.optString("name") ?: "…", (hv * 0.44f).toInt().coerceIn(18, 80), weight = FontWeight.Bold, maxLines = 1)
            T("Proxmox · " + (node?.optLong("uptime_s")?.let { tr("up ", "يعمل منذ ") + upFor(it) } ?: tr("connecting", "جارٍ الاتصال")),
                (hv * 0.17f).toInt().coerceIn(11, 22), C.sub, maxLines = 1)
        }
        HomeSection.CLUSTER -> {
            val ram = node?.let { 100.0 * it.optDouble("ram_used_gib") / it.optDouble("ram_total_gib", 1.0) }
            val past = TimeMachine.on
            val tmAlerts = if (past) TimeMachine.alertsNow().keys else emptySet()
            Box(Modifier.fillMaxSize()) {
            IsoScene(
                Modifier.fillMaxSize().then(if (past) Modifier.graphicsLayer { alpha = 0.9f } else Modifier),
                hostName = node?.optString("name") ?: "Proxmox",
                hostLine1 = tr("CPU", "المعالج") + "  " + (node?.optDouble("cpu_pct")?.let { pct(it) } ?: "—") +
                    "  ·  " + tr("RAM", "رام") + "  " + (ram?.let { pct(it) } ?: "—"),
                hostLine2 = node?.optLong("uptime_s")?.let { tr("up ", "يعمل منذ ") + upFor(it) } ?: "",
                hostAlert = if (past) tmAlerts.any { it.startsWith("node") || it.startsWith("pve") }
                    else alerts.any { it.optString("key").startsWith("node") || it.optString("key").startsWith("pve") },
                cts = cts,
                net = rememberNetView(state),
                hw = TimeMachine.pastHw(rememberHwView(state)),
                onHardware = { onFocus("power") },
                onNetwork = { onFocus("router") },
                onHost = { onFocus("host") },
                onContainer = { ct, _ -> onFocus("ct:${ct.vmid}") },
                focus = state.homeFocus, focusK = focusK, focusAt = focusAt,
            )
            if (state.homeFocus == null && focusK == 0f)
                TimeMachineBar(state, Modifier.align(if (past) Alignment.BottomCenter else Alignment.BottomStart).padding(if (past) 0.dp else 12.dp).padding(bottom = 8.dp))
            }
        }
        HomeSection.USAGE -> UsagePanel(cts, rows(36f, 80f)) { state.go(Screen.Container(it.vmid)) }
        HomeSection.TREND -> TrendPanel(state, (hv - 120f).coerceAtLeast(40f).dp)
        HomeSection.STATUS -> Box(Modifier.fillMaxWidth().popIn(5), contentAlignment = Alignment.Center) {
            val pending = approvals.firstOrNull()
            when {
                pending != null -> StatusPill(tr("Pending approval · ", "طلب موافقة معلّق · ") + countdown(pending.optDouble("expires")), C.red) {
                    state.go(Screen.Approval(pending.optString("id")))
                }
                o == null -> StatusPill(tr("Connecting…", "جارٍ الاتصال…"), C.sub) {}
                problems > 0 -> StatusPill(
                    if (problems == 1) tr("One service is down", "عطل في خدمة واحدة") else tr("Problems: $problems", "أعطال: $problems"), C.red
                ) { state.tab(Screen.Alerts) }
                else -> StatusPill(tr("All systems running", "كل شيء يعمل"), accent) {}
            }
        }
        HomeSection.MENU -> ArcMenu(state, approvals.firstOrNull()?.optString("id"), alerts.size, compact = hv < 200f)
        HomeSection.SERVICES -> HomeCard(tr("Services", "الخدمات"), { state.tab(Screen.Overview) }) {
            val sv = services(o)
            if (sv.isEmpty()) T(tr("No monitored services", "لا خدمات مراقَبة"), 15, C.sub)
            sv.sortedBy { it.up }.take(rows(32f, 90f)).forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                    Dot(if (s.up) accent else C.red, 9.dp); Spacer(Modifier.width(10.dp))
                    T(s.name, 16, modifier = Modifier.weight(1f), maxLines = 1)
                    T(if (s.up) "${s.ms?.let { if (it < 10) "%.1f".format(it) else "%.0f".format(it) } ?: "–"} ms" else tr("Not responding", "لا ترد"), 14, if (s.up) C.sub else C.red)
                }
            }
        }
        HomeSection.ALERTS -> HomeCard(tr("Active alerts", "التنبيهات النشطة"), { state.tab(Screen.Alerts) }) {
            if (alerts.isEmpty()) T(tr("No alerts. Everything works ✓", "لا تنبيهات. كل شيء يعمل ✓"), 15, accent)
            alerts.take(rows(32f, 90f)).forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                    Dot(if (a.optString("severity") == "critical") C.red else C.amber, 9.dp); Spacer(Modifier.width(10.dp))
                    T(a.optString("message"), 15, maxLines = if (large) 3 else 1)
                }
            }
        }
        HomeSection.NETWORK -> NetworkCard(state, accent)
        HomeSection.CHATS -> HomeCard(tr("Recent conversations", "آخر المحادثات"), { state.go(Screen.Chats) }) {
            if (state.recentChats.isEmpty()) T(tr("No conversations yet", "لا محادثات بعد"), 15, C.sub)
            state.recentChats.take(rows(36f, 90f)).forEach { c ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { state.openChat(c.optString("id")) }
                    .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(c.optString("title"), 16, maxLines = 1, modifier = Modifier.weight(1f))
                    T(ago(c.optDouble("updated")), 13, C.sub)
                }
            }
        }
    }
}

/** Sections drawn from /api/app/overview: a skeleton of their own shape until it first arrives. */
private val NEEDS_OVERVIEW = setOf(HomeSection.STATS, HomeSection.TITLE, HomeSection.CLUSTER, HomeSection.USAGE,
    HomeSection.TREND, HomeSection.SERVICES, HomeSection.ALERTS)

@Composable
private fun HomeSkeleton(section: HomeSection, w: androidx.compose.ui.unit.Dp, hv: Float) {
    when (section) {
        HomeSection.CLUSTER -> LezragLoaderFill(tr("Connecting to the server…", "جارٍ الاتصال بالسيرفر…"), size = 84.dp)
        HomeSection.STATS -> Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Bone(Modifier.size(28.dp), CircleShape)
                    Bone(Modifier.fillMaxWidth(0.6f).height(18.dp))
                    Bone(Modifier.fillMaxWidth(0.8f).height(6.dp), RoundedCornerShape(50))
                }
            }
        }
        HomeSection.TITLE -> Column(Modifier.fillMaxWidth().padding(horizontal = if (w < 300.dp) 22.dp else 0.dp),
            horizontalAlignment = if (w < 300.dp) Alignment.Start else Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Bone(Modifier.width(if (w < 300.dp) 90.dp else 150.dp).height((hv * 0.3f).coerceIn(14f, 40f).dp))
            Bone(Modifier.width(if (w < 300.dp) 120.dp else 190.dp).height(10.dp))
        }
        else -> GlassCard(Modifier.fillMaxSize().padding(horizontal = 18.dp), padding = PaddingValues(18.dp)) {
            Column {
                Bone(Modifier.width(110.dp).height(14.dp))
                Spacer(Modifier.height(14.dp))
                SkeletonList(((hv - 80f) / 34f).toInt().coerceIn(1, 8))
            }
        }
    }
}

/** A minimized section: one thin row; tap to bring it back to medium size. */
@Composable
private fun Minimized(label: String, onExpand: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp).clip(RoundedCornerShape(50)).background(C.glass)
        .border(1.dp, C.stroke, RoundedCornerShape(50)).clickable(onClick = onExpand).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        T(label, 14, C.sub, modifier = Modifier.weight(1f), maxLines = 1)
        Icon(Icons.Outlined.UnfoldMore, tr("Expand", "تكبير"), tint = C.sub, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun HomeCard(title: String, onOpen: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        SectionTitle(title, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp))
        GlassCard(Modifier.fillMaxWidth(), onClick = onOpen, padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            Column { content() }
        }
    }
}

/** Four KPI gauges in a row: a ringed round icon (the ring fills with the value) over the figure and its label. */
@Composable
private fun KpiRow(node: org.json.JSONObject?, cts: List<Ct>, large: Boolean, onStorage: () -> Unit = {}) {
    val ram = node?.let { 100.0 * it.optDouble("ram_used_gib") / it.optDouble("ram_total_gib", 1.0) }
    val disk = node?.let { 100.0 * it.optDouble("disk_used_gib") / it.optDouble("disk_total_gib", 1.0) }
    val cpu = node?.optDouble("cpu_pct")
    val running = cts.count { it.running }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        Kpi(Icons.Outlined.Memory, cpu?.let { pct(it) } ?: "—", tr("CPU", "المعالج"), cpu, LocalAccent.current, large, 10)
        Kpi(Icons.Outlined.SdStorage, ram?.let { pct(it) } ?: "—", tr("RAM", "الرام"), ram, C.blue, large, 11)
        Box(Modifier.clip(RoundedCornerShape(16.dp)).clickable { onStorage() }) {
            Kpi(Icons.Outlined.Storage, disk?.let { pct(it) } ?: "—", tr("Disk", "القرص"), disk, C.amber, large, 12)
        }
        Kpi(Icons.Outlined.ViewInAr, if (cts.isEmpty()) "—" else "$running/${cts.size}", tr("Running", "تعمل"),
            if (cts.isEmpty()) null else 100.0 * running / cts.size, if (running < cts.size) C.red else LocalAccent.current, large, 13)
    }
}

@Composable
private fun Kpi(icon: ImageVector, value: String, label: String, fill: Double?, color: Color, large: Boolean, order: Int) {
    val warn = fill != null && label != tr("Running", "تعمل") && fill >= 90
    val col = if (warn) C.red else color
    val ring = if (large) 74.dp else 50.dp
    Column(Modifier.popIn(order), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(ring), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = 3.dp.toPx()
                val inset = sw / 2 + 1f
                val arcSize = androidx.compose.ui.geometry.Size(size.width - 2 * inset, size.height - 2 * inset)
                drawArc(C.track, 0f, 360f, false, Offset(inset, inset), arcSize, style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                if (fill != null) drawArc(col, -90f, (fill / 100).toFloat().coerceIn(0.02f, 1f) * 360f, false, Offset(inset, inset), arcSize,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
            Box(Modifier.size(ring - 16.dp).clip(CircleShape).background(col.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = col, modifier = Modifier.size(ring * 0.36f))
            }
        }
        Spacer(Modifier.height(6.dp))
        T(value, if (large) 25 else 18, C.text, FontWeight.Bold, maxLines = 1)
        T(label, 12, C.sub, maxLines = 1)
    }
}

/** Ranking of containers by RAM: numbered colored badge, name, segmented bar, value. */
@Composable
private fun UsagePanel(cts: List<Ct>, maxRows: Int, onOpen: (Ct) -> Unit) {
    val ranked = cts.filter { it.running }.sortedByDescending { it.ramPct }.take(maxRows)
    val palette = listOf(LocalAccent.current, C.blue, C.amber, Color(0xFFB07CF2), Color(0xFF5FD39A))
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        SectionTitle(tr("Memory use", "استهلاك الذاكرة"), tr("by container", "حسب الحاوية"), Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp))
        GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
            Column {
                if (ranked.isEmpty()) T(tr("No running containers", "لا حاويات تعمل"), 14, C.sub)
                ranked.forEachIndexed { i, ct ->
                    val col = if (ct.problem != null) C.red else palette[i % palette.size]
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onOpen(ct) }.padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(col.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                            T("${i + 1}", 12, col, FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                        T(ct.name, 14, C.text, maxLines = 1, modifier = Modifier.width(96.dp))
                        Segments((ct.ramPct / 100).toFloat(), col, Modifier.weight(1f).height(10.dp))
                        Spacer(Modifier.width(10.dp))
                        T(pct(ct.ramPct), 13, C.sub, maxLines = 1, modifier = Modifier.width(40.dp), align = androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
            }
        }
    }
}

/** A bar made of small blocks, the lit ones up to [frac]. */
@Composable
private fun Segments(frac: Float, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val n = 20
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        val lit = (frac.coerceIn(0f, 1f) * n).let { if (frac > 0f && it < 1f) 1 else it.roundToInt() }
        for (k in 0 until n) {
            val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - (k + 1) * w - k * gap else k * (w + gap)
            drawRoundRect(if (k < lit) color.copy(alpha = 0.45f + 0.55f * (k + 1) / n) else C.track,
                Offset(x, 0f), androidx.compose.ui.geometry.Size(w, size.height), androidx.compose.ui.geometry.CornerRadius(2f, 2f))
        }
    }
}

/** CPU over the last hour as a soft area chart. */
@Composable
private fun TrendPanel(state: AppState, chartH: androidx.compose.ui.unit.Dp) {
    var points by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<List<Float>>(emptyList()) }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { state.api.cpu() }.onSuccess { a ->
                points = (0 until a.length()).map { a.getJSONObject(it).optDouble("cpu_pct").toFloat() }.filter { !it.isNaN() }
            }
            delay(60_000)
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        SectionTitle(tr("CPU trend", "منحنى المعالج"), tr("last hour", "آخر ساعة"), Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp))
        GlassCard(Modifier.fillMaxWidth(), onClick = { state.tab(Screen.Overview) },
            padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    T(points.lastOrNull()?.let { pct(it.toDouble()) } ?: "—", 24, C.text, FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    T(tr("now", "الآن") + (points.maxOrNull()?.let { "  ·  " + tr("peak ", "الذروة ") + pct(it.toDouble()) } ?: ""), 12, C.sub,
                        modifier = Modifier.padding(bottom = 4.dp))
                }
                Spacer(Modifier.height(8.dp))
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
                ) { AreaChart(points, Modifier.fillMaxWidth().height(chartH)) }
            }
        }
    }
}

@Composable
private fun AreaChart(points: List<Float>, modifier: Modifier) {
    val ac = LocalAccent.current
    Canvas(modifier) {
        val grid = Color.White.copy(alpha = 0.05f)
        for (k in 0..3) { val y = size.height * k / 3; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f) }
        if (points.size < 2) return@Canvas
        val top = maxOf(10f, points.max() * 1.25f)
        fun pt(i: Int) = Offset(size.width * i / (points.size - 1), size.height * (1 - points[i] / top))
        val line = androidx.compose.ui.graphics.Path().apply {
            moveTo(pt(0).x, pt(0).y)
            for (i in 1 until points.size) {
                val a = pt(i - 1); val b = pt(i); val mx = (a.x + b.x) / 2
                cubicTo(mx, a.y, mx, b.y, b.x, b.y)
            }
        }
        val area = androidx.compose.ui.graphics.Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(area, Brush.verticalGradient(listOf(ac.copy(alpha = 0.35f), ac.copy(alpha = 0f))))
        drawPath(line, ac, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        val last = pt(points.size - 1)
        drawCircle(ac.copy(alpha = 0.3f), 7.dp.toPx(), last)
        drawCircle(ac, 3.5.dp.toPx(), last)
    }
}

@Composable
private fun StatusPill(text: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.padding(vertical = 6.dp).clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.10f))
            .border(1.5.dp, color.copy(alpha = 0.55f), RoundedCornerShape(50)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(color, 8.dp)
        Spacer(Modifier.width(9.dp))
        T(text, 14, weight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun ArcMenu(state: AppState, approval: String?, alertCount: Int, compact: Boolean = false) {
    val pulse by rememberInfiniteTransition(label = "orb").animateFloat(
        0.96f, 1.04f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "s",
    )
    if (compact) { CompactMenu(state, approval, alertCount, pulse); return }
    Box(Modifier.fillMaxWidth().height(250.dp)) {
        // the big arc behind the menu
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color.White.copy(alpha = 0.035f), size.width * 0.78f, Offset(size.width / 2, size.height + size.width * 0.5f))
            drawCircle(Color.White.copy(alpha = 0.08f), size.width * 0.78f, Offset(size.width / 2, size.height + size.width * 0.5f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            MenuBubble(tr("Overview", "نظرة عامة"), Icons.Outlined.PieChart, Modifier.padding(top = 46.dp).popIn(14)) { state.tab(Screen.Overview) }
            MenuBubble(tr("Actions", "الأفعال"), Icons.Outlined.Apps, Modifier.popIn(15)) { state.tab(Screen.Containers) }
            MenuBubble(tr("Alerts", "التنبيهات"), Icons.Outlined.WarningAmber, Modifier.padding(top = 46.dp).popIn(16), alertCount) { state.tab(Screen.Alerts) }
        }
        val red = approval != null
        val core = if (red) C.red else LocalAccent.current
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).popIn(17).size(118.dp).scale(pulse)
                .border(1.dp, core.copy(alpha = 0.35f), CircleShape).padding(10.dp)
                .border(1.5.dp, core.copy(alpha = 0.55f), CircleShape).padding(8.dp)
                .glow(core, 22.dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(OrbHighlight, core, core.copy(alpha = 0.7f)),
                    center = Offset(70f, 60f), radius = 220f))
                .clickable { if (approval != null) state.go(Screen.Approval(approval)) else state.go(Screen.Chat()) },
            contentAlignment = Alignment.Center,
        ) {
            if (red) Icon(Icons.Outlined.VerifiedUser, null, tint = Color.White, modifier = Modifier.size(40.dp))
            else SnapLogo(Modifier.size(44.dp), Color.White, pause = 3500)
        }
    }
}

/** Medium size: one row of small buttons around Jarvis's orb. */
@Composable
private fun CompactMenu(state: AppState, approval: String?, alertCount: Int, pulse: Float) {
    val core = if (approval != null) C.red else LocalAccent.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        CircleButton(Icons.Outlined.PieChart, { state.tab(Screen.Overview) }, Modifier.popIn(14), size = 56.dp)
        CircleButton(Icons.Outlined.Apps, { state.tab(Screen.Containers) }, Modifier.popIn(15), size = 56.dp)
        Box(Modifier.popIn(16).size(84.dp).scale(pulse).glow(core, 18.dp).clip(CircleShape)
            .background(Brush.radialGradient(listOf(OrbHighlight, core, core.copy(alpha = 0.7f)), center = Offset(50f, 44f), radius = 160f))
            .clickable { if (approval != null) state.go(Screen.Approval(approval)) else state.go(Screen.Chat()) },
            contentAlignment = Alignment.Center) {
            if (approval != null) Icon(Icons.Outlined.VerifiedUser, null, tint = Color.White, modifier = Modifier.size(32.dp))
            else SnapLogo(Modifier.size(36.dp), Color.White, pause = 3500)
        }
        Box(Modifier.popIn(17)) {
            CircleButton(Icons.Outlined.WarningAmber, { state.tab(Screen.Alerts) }, size = 56.dp)
            if (alertCount > 0) Box(Modifier.align(Alignment.TopEnd).size(14.dp).clip(CircleShape).background(C.red))
        }
        CircleButton(Icons.Outlined.Call, { com.mel.jarvis.CallActivity.start(state.activity) }, Modifier.popIn(18), size = 56.dp, tint = LocalAccent.current)
    }
}

@Composable
private fun MenuBubble(label: String, icon: ImageVector, modifier: Modifier, badge: Int = 0, onClick: () -> Unit) {
    Column(
        modifier.size(116.dp).clip(CircleShape).background(C.glass).border(1.dp, C.stroke, CircleShape).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        T(label, 15, C.text)
        Spacer(Modifier.height(8.dp))
        Box {
            Box(Modifier.size(50.dp).clip(CircleShape).background(C.glass).border(1.dp, C.stroke, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = C.text, modifier = Modifier.size(24.dp))
            }
            if (badge > 0) Box(Modifier.align(Alignment.TopEnd).absoluteOffset(10.dp, (-4).dp).size(22.dp).clip(CircleShape).background(C.red),
                contentAlignment = Alignment.Center) { T("$badge", 12, Color.White, FontWeight.Bold) }
        }
    }
}


/** Home block: devices online, connections, the server's current traffic and any security events. */
@Composable
private fun NetworkCard(state: AppState, accent: Color) {
    var o by remember { mutableStateOf<org.json.JSONObject?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { org.json.JSONObject(state.api.net("?minutes=10")) }.onSuccess { o = it }
            kotlinx.coroutines.delay(30_000)
        }
    }
    val sec = o?.optJSONObject("security")
    val events = listOf("port_scans", "failed_logins", "big_transfers").sumOf { sec.arr(it).size }
    val nic = o.arr("interfaces").firstOrNull { it.optString("iface") == "nic0" }
    HomeCard(tr("Network", "الشبكة"), { state.go(Screen.Network) }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(
                tr("devices", "أجهزة") to "${o?.optInt("devices_online") ?: "–"}",
                tr("connections", "اتصالات") to "${o?.optInt("connections") ?: "–"}",
                tr("in · 10 min", "وارد · 10 د") to (nic?.optString("in") ?: "–"),
                tr("out · 10 min", "صادر · 10 د") to (nic?.optString("out") ?: "–"),
            ).forEach { (l, v) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) { T(v, 18, accent, FontWeight.Bold); T(l, 12, C.sub) }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (events > 0) T(tr("⚠ $events security events — tap to see", "⚠ $events أحداث أمنية — اضغط للعرض"), 14, C.red)
        else T(tr("No scans or break-in attempts", "لا فحص منافذ ولا محاولات دخول"), 14, C.sub)
    }
}


/** The home network for the drawing: devices, the server's internet traffic, security events (polled). */
@Composable
private fun rememberHwView(state: AppState): HwView? {
    var o by remember { mutableStateOf<org.json.JSONObject?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { state.api.hardware(10) }.onSuccess { o = it }
            kotlinx.coroutines.delay(30_000)
        }
    }
    val h = o ?: return null
    val now = h.optJSONObject("now") ?: h
    val profile = now.optString("profile").ifEmpty { h.optString("profile") }
    return HwView(now.optDouble("package_w", 0.0), now.optDouble("cpu_max_c", 0.0),
        now.optJSONArray("disk_temps")?.let { a -> (0 until a.length()).maxOfOrNull { a.getJSONObject(it).optDouble("c") } } ?: 0.0,
        profile)
}

@Composable
private fun rememberNetView(state: AppState): NetView? {
    var o by remember { mutableStateOf<org.json.JSONObject?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { org.json.JSONObject(state.api.net("?minutes=10")) }.onSuccess { o = it }
            kotlinx.coroutines.delay(30_000)
        }
    }
    val n = o ?: return null
    val sec = n.optJSONObject("security")
    val nic = n.arr("interfaces").firstOrNull { it.optString("iface") == "nic0" }
    return NetView(
        devices = n.optInt("devices"), online = n.optInt("devices_online"),
        down = fmtBytes((nic?.optDouble("rx") ?: 0.0) / 600), up = fmtBytes((nic?.optDouble("tx") ?: 0.0) / 600),
        alert = listOf("port_scans", "failed_logins", "big_transfers").sumOf { sec.arr(it).size } > 0,
    )
}
