package com.mel.jarvis.ui

import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.pow
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipPath

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import com.mel.jarvis.Prefs
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.geometry.Rect
import kotlin.math.atan2
import com.mel.jarvis.tr
import kotlin.math.hypot
import kotlin.math.roundToInt

/*
 * The home screen's centerpiece, in the style of a control-room dashboard: a dark isometric floor with a
 * faint grid, the Proxmox host on a lit platform in the middle, every container on its own platform around
 * it, joined to the host by pipes with light flowing along them (grey when stopped, red when in trouble),
 * and a small floating card over each platform. Each container gets a building that hints at what it does:
 * towers for web apps, a block for an app, drums for storage, a hall for builds, a glowing core for Lezrag itself.
 */

private const val W = 20f                      // side of the default floor in grid units (the automatic places assume it)

/** A footprint on the floor: its back corner (x, y) and its side [s], in grid units. */
data class Spot(val x: Float, val y: Float, val s: Float) {
    val cx get() = x + s / 2
    val cy get() = y + s / 2
    /** Drawing order: the larger, the nearer the viewer. */
    val depth get() = x + y + s
}

private fun Triple<Float, Float, Float>.spot() = Spot(first, second, third)

/** The owner's arrangement of the drawing: the preset ("auto" = the one made for this many servers), the floor's
 *  side if they changed it, and the places they moved things to (keys "host", "router", "power", "ct:<vmid>").
 *  Anything not moved keeps its place in the preset. Saved on the phone. */
data class SceneLayout(val floor: Float? = null, val preset: String = "auto", val spots: Map<String, Spot> = emptyMap()) {
    fun encode(): String = JSONObject().apply {
        floor?.let { put("floor", it.toDouble()) }
        put("preset", preset)
        put("spots", JSONObject().apply {
            spots.forEach { (k, v) -> put(k, JSONArray().put(v.x.toDouble()).put(v.y.toDouble()).put(v.s.toDouble())) }
        })
    }.toString()

    companion object {
        const val MIN_FLOOR = 12f
        const val MAX_FLOOR = 40f
        fun decode(s: String): SceneLayout = if (s.isBlank()) SceneLayout() else runCatching {
            val o = JSONObject(s)
            val sp = o.optJSONObject("spots") ?: JSONObject()
            SceneLayout(if (o.has("floor")) o.getDouble("floor").toFloat().coerceIn(MIN_FLOOR, MAX_FLOOR) else null,
                o.optString("preset", "auto"),
                sp.keys().asSequence().associateWith { k ->
                    val a = sp.getJSONArray(k)
                    Spot(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat())
                })
        }.getOrDefault(SceneLayout())
    }
}

/** Platform footprints (x, y, size) around the host; screen top, right, left, bottom, lower right, lower left. */
private val SLOTS = listOf(
    Triple(1.6f, 1.6f, 4f), Triple(14.4f, 1.6f, 4f), Triple(1.6f, 14.4f, 4f),
    Triple(14.4f, 14.4f, 4f), Triple(15.2f, 8f, 4f), Triple(8f, 15.2f, 4f), Triple(1.0f, 7.8f, 4f),
)

/** Platforms for [n] servers: the fixed places up to seven, then a ring of smaller platforms around the host that
 *  leaves the router's corner free, so any number of new servers shows up on its own. */
private fun slotsFor(n: Int): List<Triple<Float, Float, Float>> {
    if (n <= SLOTS.size) return SLOTS.take(n)
    val all = ring(n + 1)                       // one place more: the power unit takes the one at the front
    return all.filterIndexed { i, _ -> i != frontIndex(n + 1) }
}

/** [m] places on a ring around the host, leaving the router's arc at the back free. */
private fun ring(m: Int, side: Float? = null): List<Triple<Float, Float, Float>> {
    val s = side ?: (4f * 7f / m).coerceIn(1.6f, 3.2f)
    val r = 7.6f
    // angles measured on the floor around the host centre; skip the arc pointing at the router (x≈10, y small)
    val skip = Math.toRadians(-90.0)
    return (0 until m).map { i ->
        val a = skip + Math.toRadians(30.0) + i * Math.toRadians(300.0) / (m - 1).coerceAtLeast(1)
        val cx = 10f + r * kotlin.math.cos(a).toFloat(); val cy = 10f + r * kotlin.math.sin(a).toFloat()
        Triple((cx - s / 2).coerceIn(0.3f, W - s - 0.3f), (cy - s / 2).coerceIn(0.3f, W - s - 0.3f), s)
    }
}

/** The ring place nearest the front of the floor (angle 45°, the screen's bottom). */
private fun frontIndex(m: Int) = ((105.0 / 300.0) * (m - 1)).roundToInt().coerceIn(0, m - 1)

/** Card place for a platform the owner moved (or past the fixed places): under its front corner when it stands in
 *  front of the host, else above it; and how far it leans left of its stem. */
private fun cardRule(s: Spot, host: Spot, floor: Float): Pair<Boolean, Float> =
    (s.depth > host.depth + 2f) to (0.5f + ((s.x - s.y) / floor).coerceIn(-0.35f, 0.35f))

private const val HX = 7.4f; private const val HY = 7.4f; private const val HS = 5.2f   // host platform
private const val RX = 8.4f; private const val RY = 0.9f; private const val RS = 3.2f   // the router, at the back

/** Power and cooling of the host, drawn as the power & cooling unit. */
class HwView(val watts: Double, val cpuC: Double, val diskC: Double, val profile: String)

/** Seconds per fan turn: the cooling profile sets the pace, heat speeds it up. */
private fun fanTurnMs(hw: HwView): Int {
    val base = when (hw.profile) { "quiet" -> 3600; "balanced" -> 1500; "performance" -> 650; else -> 1500 }
    val heat = when { hw.cpuC >= 85 -> 0.5; hw.cpuC >= 70 -> 0.75; else -> 1.0 }
    return (base * heat).toInt()
}

/** The power & cooling unit: its own small building at the front of the floor. Up to five servers it has the
 *  front place; with six or seven it stands in the gap between the lower-left and front platforms; past seven
 *  the ring keeps a place for it. */
private fun powerSlot(n: Int) = when {
    n <= 5 -> Triple(8.4f, 15.6f, 3.4f)
    n <= SLOTS.size -> Triple(12.2f, 15.7f, 2.0f)
    else -> ring(n + 1)[frontIndex(n + 1)]
}

/** The automatic place of everything in the drawing. */
private fun autoSpots(cts: List<Ct>): Map<String, Spot> = buildMap {
    put("host", Spot(HX, HY, HS)); put("router", Spot(RX, RY, RS)); put("power", powerSlot(cts.size).spot())
    val slots = slotsFor(cts.size)
    cts.forEachIndexed { i, ct -> put("ct:${ct.vmid}", slots[i].spot()) }
}

private fun overlaps(a: Spot, b: Spot) =
    a.x < b.x + b.s - 0.05f && b.x < a.x + a.s - 0.05f && a.y < b.y + b.s - 0.05f && b.y < a.y + a.s - 0.05f

/** How the cards sit: next to their buildings, or docked around the edges with a line to each building. */
private enum class CardMode { NEAR, FRAME }

private const val AUTO = "auto"

/** A ready-made arrangement made for up to [cap] servers, so every card stays readable. */
private class Preset(
    val id: String, val en: String, val ar: String, val cap: Int, val floor: Float, val cards: CardMode,
    val place: (List<Ct>) -> Map<String, Spot>, val card: (Int) -> Pair<Boolean, Float>? = { null },
)

/** Up to four servers: large platforms on the four sides of the host. */
private val LARGE_SLOTS = listOf(Spot(1.0f, 1.0f, 4.8f), Spot(14.2f, 1.0f, 4.8f), Spot(1.0f, 14.2f, 4.8f), Spot(14.2f, 14.2f, 4.8f))
private val LARGE_CARD = listOf(false to 0.5f, false to 0.5f, false to 0.5f, true to 0.5f)

private fun largePlaces(cts: List<Ct>): Map<String, Spot> = buildMap {
    put("host", Spot(HX, HY, HS)); put("router", Spot(RX, RY, RS)); put("power", Spot(8.4f, 15.6f, 3.4f))
    cts.forEachIndexed { i, ct -> put("ct:${ct.vmid}", LARGE_SLOTS[i]) }
}

/** Any number of servers on a ring around the host, as large as the ring allows; the power unit keeps the front. */
private fun ringPlaces(cts: List<Ct>): Map<String, Spot> = buildMap {
    put("host", Spot(HX, HY, HS)); put("router", Spot(RX, RY, RS))
    val m = cts.size + 1
    val spacing = 7.6f * Math.toRadians(300.0).toFloat() / (m - 1).coerceAtLeast(1)
    val pts = ring(m, (spacing * 0.78f).coerceIn(1.6f, 3.6f))
    val f = frontIndex(m)
    put("power", pts[f].spot())
    pts.filterIndexed { i, _ -> i != f }.forEachIndexed { i, sp -> put("ct:${cts[i].vmid}", sp.spot()) }
}

private val PRESETS = listOf(
    Preset("large", "Large", "كبير", 4, W, CardMode.NEAR, ::largePlaces) { LARGE_CARD.getOrNull(it) },
    Preset("classic", "Classic", "كلاسيكي", 7, W, CardMode.NEAR, ::autoSpots) { CARD.getOrNull(it) },
    Preset("ring", "Ring + cards", "حلقة وبطاقات", 16, W, CardMode.FRAME, ::ringPlaces),
)

/** The chosen preset; "auto" takes the first one made for this many servers. */
private fun presetFor(id: String, n: Int) =
    PRESETS.firstOrNull { it.id == id } ?: PRESETS.firstOrNull { n <= it.cap } ?: PRESETS.last()

/** A free place shown while previewing a preset full. */
private fun placeholder(i: Int) = Ct(-100 - i, tr("Free place ${i + 1}", "مكان فارغ ${i + 1}"), false, 0.0, 0.0, null, "", null)

/** A card to place: whose it is, the point on the drawing it belongs to, and where it would sit near it. */
private class CardPlan(val key: Int, val anchor: Offset, val below: Boolean, val lean: Float)

/** Cards next to their buildings, then pushed apart until none covers another. */
private fun nearRects(plans: List<CardPlan>, sizes: Map<Int, IntSize>, d: Float, w: Float, h: Float, clamp: Boolean): Map<Int, Rect> {
    val stem = 10f * d; val pad = 5f * d
    fun keep(r: Rect): Rect {
        if (!clamp || r.width == 0f) return r
        val dx = if (r.width > w - 2 * pad) pad - r.left else (pad - r.left).coerceAtLeast(0f) + (w - pad - r.right).coerceAtMost(0f)
        val dy = (pad - r.top).coerceAtLeast(0f) + (h - pad - r.bottom).coerceAtMost(0f)
        return r.translate(dx, dy)
    }
    val rs = plans.map { pl ->
        val sz = sizes[pl.key] ?: IntSize(0, 0)
        val left = pl.anchor.x - sz.width * pl.lean
        val top = if (pl.below) pl.anchor.y + stem else pl.anchor.y - sz.height - stem
        keep(Rect(left, top, left + sz.width, top + sz.height))
    }.toMutableList()
    for (round in 0 until 80) {
        var moved = false
        for (i in rs.indices) for (j in i + 1 until rs.size) {
            val a = rs[i]; val b = rs[j]
            if (a.width == 0f || b.width == 0f) continue
            val ox = minOf(a.right, b.right) - maxOf(a.left, b.left) + pad
            val oy = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top) + pad
            if (ox <= 0f || oy <= 0f) continue
            moved = true
            // the shorter way out: sideways when they barely overlap across, else up and down
            if (ox < oy * 0.6f) {
                val sx = ox / 2f * (if (a.center.x <= b.center.x) 1f else -1f)
                rs[i] = keep(a.translate(-sx, 0f)); rs[j] = keep(b.translate(sx, 0f))
            } else {
                val sy = oy / 2f * (if (a.center.y <= b.center.y) 1f else -1f)
                rs[i] = keep(a.translate(0f, -sy)); rs[j] = keep(b.translate(0f, sy))
            }
        }
        if (!moved) break
    }
    return plans.indices.associate { plans[it].key to rs[it] }
}

/** Docking places around the box's edges (sides: 0 top, 1 right, 2 bottom, 3 left) and the room left inside them. */
private class Frame(val slots: List<Rect>, val sides: List<Int>, val inner: Rect)

/** Places for [n] cards of up to [cw] x [ch] around the edges: the top and bottom first, the sides when needed.
 *  The top right corner ([resW] x [resH]) stays free for the buttons. Null when they don't all fit. */
private fun frameSlots(n: Int, cw: Float, ch: Float, d: Float, w: Float, h: Float, resW: Float, resH: Float): Frame? {
    val m = 4f * d; val g = 6f * d
    val topW = w - 2 * m - resW
    val nTop = ((topW + g) / (cw + g)).toInt()
    val nBottom = ((w - 2 * m + g) / (cw + g)).toInt()
    if (nTop < 1 || nBottom < 1) return null
    val sideTop = m + ch + g; val sideBottom = h - m - ch - g
    val rightTop = maxOf(sideTop, resH)
    val nLeft = ((sideBottom - sideTop + g) / (ch + g)).toInt().coerceAtLeast(0)
    val nRight = ((sideBottom - rightTop + g) / (ch + g)).toInt().coerceAtLeast(0)
    fun row(count: Int, x0: Float, width: Float, y: Float) = (0 until count).map { i ->
        val x = if (count > 1) x0 + i * (width - cw) / (count - 1) else x0 + (width - cw) / 2
        Rect(x, y, x + cw, y + ch)
    }
    fun col(count: Int, x: Float, y0: Float, y1: Float) = (0 until count).map { i ->
        val y = if (count > 1) y0 + i * (y1 - y0 - ch) / (count - 1) else (y0 + y1 - ch) / 2
        Rect(x, y, x + cw, y + ch)
    }
    // clockwise: top left to right, right side down, bottom right to left, left side up
    val top = row(nTop, m, topW, m).map { it to 0 }
    val right = col(nRight, w - m - cw, rightTop, sideBottom).map { it to 1 }
    val bottom = row(nBottom, m, w - 2 * m, h - m - ch).reversed().map { it to 2 }
    val left = col(nLeft, m, sideTop, sideBottom).reversed().map { it to 3 }
    val all = if (n <= top.size + bottom.size) top + bottom else top + right + bottom + left
    if (n > all.size || n == 0) return null
    val picked = (0 until n).map { all[((it + 0.5f) * all.size / n).toInt().coerceIn(0, all.size - 1)] }
    val used = picked.map { it.second }.toSet()
    val inner = Rect(if (3 in used) m + cw + g else m, if (0 in used) m + ch + g else m,
        if (1 in used) w - m - cw - g else w - m, if (2 in used) h - m - ch - g else h - m)
    return Frame(picked.map { it.first }, picked.map { it.second }, inner)
}

/** Each card docked at the place across from its building: both go round in the same order, turned to the
 *  shortest total line, so the lines don't cross. */
private fun dock(plans: List<CardPlan>, f: Frame, sizes: Map<Int, IntSize>): Map<Int, Rect> {
    val c = f.inner.center
    fun ang(o: Offset) = atan2(o.y - c.y, o.x - c.x)
    val ps = plans.sortedBy { ang(it.anchor) }
    val order = f.slots.indices.sortedBy { ang(f.slots[it].center) }
    val n = ps.size
    var best = 0; var bestCost = Float.MAX_VALUE
    for (r in 0 until n) {
        var cost = 0f
        for (i in 0 until n) cost += (ps[i].anchor - f.slots[order[(i + r) % n]].center).getDistance()
        if (cost < bestCost) { bestCost = cost; best = r }
    }
    return ps.indices.associate { i ->
        val k = order[(i + best) % n]; val slot = f.slots[k]; val sz = sizes[ps[i].key] ?: IntSize(0, 0)
        val left = when (f.sides[k]) { 1 -> slot.right - sz.width; 3 -> slot.left; else -> slot.center.x - sz.width / 2f }
        val top = when (f.sides[k]) { 0 -> slot.top; 2 -> slot.bottom - sz.height; else -> slot.center.y - sz.height / 2f }
        ps[i].key to Rect(left, top, left + sz.width, top + sz.height)
    }
}

class NetView(val devices: Int, val online: Int, val down: String, val up: String, val alert: Boolean)

/** Where the home devices stand beside the router (in the router's own units): two short columns. */
private val PUCKS = listOf(3.8f to 0.1f, 4.8f to 0.1f, 3.8f to 1.0f, 4.8f to 1.0f, 3.8f to 1.9f, 4.8f to 1.9f, 3.8f to 2.8f, 4.8f to 2.8f)

private class P(val cx: Float, val cy: Float, val u: Float) {
    fun o(x: Float, y: Float, z: Float = 0f) = Offset(cx + (x - y) * 0.866f * u, cy + (x + y) * 0.5f * u - z * u)
    /** The floor point (x, y) seen at screen point [s], assuming it stands [z] high. */
    fun floorAt(s: Offset, z: Float = 0f): Offset {
        val a = (s.x - cx) / (0.866f * u); val b = (s.y + z * u - cy) / (0.5f * u)
        return Offset((a + b) / 2f, (b - a) / 2f)
    }
}

/** A projection whose unit is [sp]'s side / [design]: drawing code made for a [design]-sized footprint at (0, 0)
 *  lands, scaled, on [sp]. */
private fun local(p: P, sp: Spot, design: Float): P { val b = p.o(sp.x, sp.y); return P(b.x, b.y, p.u * sp.s / design) }

/** The floor of side [floor] (centred where the default one is) fitted to w x h. */
private fun projection(w: Float, h: Float, floor: Float): P {
    val k = floor / W
    val u = minOf(w / (29f * k), h / (29.5f * k))  // the floor's far corners may leave the box; the buildings and cards stay in
    val cy = h / 2f + 0.45f * k * u - 10f * u      // the floor's centre (10, 10) sits a little under the box's centre
    return P(w / 2f, cy, u)
}

/** The floor [lo..hi] fitted inside [r] (the room the docked cards leave). */
private fun fitInto(r: Rect, lo: Float, hi: Float): P {
    val f = fit(r.width, r.height, lo, lo, hi, hi, 3.5f)
    return P(f.cx + r.left, f.cy + r.top, f.u)
}

/** [p] zoomed by [zoom] about the box's centre and moved by [pan]. */
private fun zoomed(p: P, w: Float, h: Float, zoom: Float, pan: Offset) =
    P(w / 2f + (p.cx - w / 2f) * zoom + pan.x, h / 2f + (p.cy - h / 2f) * zoom + pan.y, p.u * zoom)

/** The frontmost thing whose footprint is under [at] (a building's body counts too). */
private fun hitTest(p: P, spots: Map<String, Spot>, at: Offset): String? {
    var best: String? = null
    var bestD = Float.NEGATIVE_INFINITY
    for (z in listOf(0f, 1f, 2f)) {
        val f = p.floorAt(at, z)
        spots.forEach { (k, s) ->
            val m = 0.15f
            if (f.x in s.x - m..s.x + s.s + m && f.y in s.y - m..s.y + s.s + m && s.depth > bestD) { bestD = s.depth; best = k }
        }
    }
    return best
}

/** Accent of the scene being drawn (set at the start of each drawing pass). */
private var AC = Color(0xFF22E0BF)

/** Height / width of the scene box: the floor plus room for cards above and below it. */
const val SCENE_ASPECT = 29.5f / 35.5f

/** Where each slot's card goes: above its building, or under the platform's front corner (front slots,
 *  so they never cover the host); and how far the card leans left of its stem (0.5 = centred). */
private val CARD = listOf(false to 0.5f, false to 0.5f, false to 0.5f, true to 0.8f, true to 0.15f, true to 0.85f, false to 0.5f)

private enum class Kind { WEB, APP, STORAGE, BUILD, LEZRAG, LAB, OTHER }

private fun kindOf(ct: Ct) = when {
    // the role tag set in Proxmox wins; the name is the fallback
    "agent" in ct.tags -> Kind.LEZRAG
    "lab" in ct.tags || "study" in ct.tags -> Kind.LAB
    "data" in ct.tags || "storage" in ct.tags || "db" in ct.tags -> Kind.STORAGE
    "apps" in ct.tags || "web" in ct.tags -> Kind.WEB
    "build" in ct.tags || "ci" in ct.tags -> Kind.BUILD
    ct.vmid == 202 || ct.name.contains("jarvis") || ct.name.contains("lezrag") -> Kind.LEZRAG
    ct.name.contains("lab") || ct.name.contains("study") -> Kind.LAB
    ct.name.contains("back") || ct.name.contains("data") || ct.name.contains("db") -> Kind.STORAGE
    ct.name.contains("commercial") -> Kind.WEB
    ct.name.contains("storage") || ct.name.contains("minio") || ct.name.contains("nas") -> Kind.STORAGE
    ct.name.contains("build") || ct.name.contains("ci") -> Kind.BUILD
    ct.name.contains("web") || ct.name.contains("coolify") -> Kind.WEB
    ct.name.contains("app") || ct.name.contains("laravel") -> Kind.APP
    else -> Kind.OTHER
}

/** Height of each kind's building, for placing its card above it. */
private fun topOf(k: Kind) = when (k) { Kind.WEB -> 3.4f; Kind.APP -> 2.4f; Kind.STORAGE -> 2.0f; Kind.BUILD -> 1.8f; Kind.LEZRAG -> 3.6f; Kind.LAB -> 2.9f; Kind.OTHER -> 2f }

private const val MIN_ZOOM = 0.6f
private const val MAX_ZOOM = 5f

/**
 * The drawing. Pinch to zoom and move it (one finger moves it too once zoomed in); the buttons zoom, fit it back and
 * open the layout editor, where any building — servers, the host, the router, the power unit — is dragged to a new
 * place and resized, and the floor made larger or smaller. The arrangement is kept on the phone.
 */
@Composable
fun IsoScene(
    modifier: Modifier, hostName: String, hostLine1: String, hostLine2: String, hostAlert: Boolean,
    cts: List<Ct>, onHost: (Offset) -> Unit, onContainer: (Ct, Offset) -> Unit,
    net: NetView? = null, onNetwork: (Offset) -> Unit = {},
    hw: HwView? = null, onHardware: (Offset) -> Unit = {},
    focus: String? = null, focusK: Float = 0f, focusAt: Offset? = null,
) {
    // where the scene sits on screen, so a tap can report the building's position (the zoom transition grows from it)
    var origin by remember { mutableStateOf(Offset.Zero) }
    val anim = rememberInfiniteTransition(label = "scene")
    val flow by anim.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "flow")
    val pulse by anim.animateFloat(0.6f, 1f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "pulse")
    val fanAnim = rememberInfiniteTransition(label = "fans")
    val turn = hw?.let { fanTurnMs(it) } ?: 2000
    val spin by fanAnim.animateFloat(0f, 360f, infiniteRepeatable(tween(turn, easing = LinearEasing)), label = "spin")
    val accent = LocalAccent.current
    AC = accent
    val cardSizes = remember { mutableStateMapOf<Int, IntSize>() }

    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var layout by remember { mutableStateOf(SceneLayout.decode(prefs.sceneLayout)) }
    fun save(l: SceneLayout) { layout = l; prefs.sceneLayout = l.encode() }
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var panelH by remember { mutableStateOf(0) }
    var preview by remember { mutableStateOf(false) }

    val preset = presetFor(layout.preset, cts.size)
    // previewing fills the preset's free places, to see it full
    val shown = if (preview) cts + (cts.size until preset.cap).map { placeholder(it) } else cts
    val floorSide = layout.floor ?: preset.floor
    val lo = 10f - floorSide / 2; val hi = 10f + floorSide / 2
    val auto = if (shown.size <= preset.cap) preset.place(shown) else autoSpots(shown)
    val keys = buildList {
        add("host"); if (net != null) add("router"); if (hw != null) add("power")
        shown.forEach { add("ct:${it.vmid}") }
    }
    // the place of each thing: the owner's, else the automatic one; kept on the floor
    val spots = keys.associateWith { k ->
        val s = layout.spots[k] ?: auto.getValue(k)
        val side = s.s.coerceAtMost(floorSide)
        Spot(s.x.coerceIn(lo, hi - side), s.y.coerceIn(lo, hi - side), side)
    }
    val host = spots.getValue("host")
    val byKey = shown.associateBy { "ct:${it.vmid}" }
    // the opening scan: a glowing front grows from the host out to the floor's edges, showing what it passes
    val scan = introProgress(INTRO_SCAN, INTRO_SCAN_MS)
    val revealing = scan < 1f
    val scanMax = maxOf(host.cx - lo, hi - host.cx, host.cy - lo, hi - host.cy) + 0.8f
    val scanR = (1 - (1 - scan).let { it * it * it }) * scanMax          // fast out of the host, slowing at the edges
    /** How far the scan has shown the thing at [s]: 0 hidden → 1 fully there. */
    fun revealOf(s: Spot?): Float = if (!revealing || s == null) 1f
        else ((scanR - maxOf(kotlin.math.abs(s.cx - host.cx), kotlin.math.abs(s.cy - host.cy))) / 2.4f).coerceIn(0f, 1f)
    val clash = if (!editing) emptySet() else keys.filter { a -> keys.any { b -> b != a && overlaps(spots.getValue(a), spots.getValue(b)) } }.toSet()
    fun nameOf(k: String) = when (k) {
        "host" -> hostName; "router" -> tr("Router", "الراوتر"); "power" -> tr("Power & cooling", "الطاقة والتبريد")
        else -> byKey[k]?.name ?: k
    }

    // absolute positions: the drawing is laid out left-to-right in both languages
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.clipToBounds().onGloballyPositioned { origin = it.positionInRoot() }) {
            val d = LocalDensity.current
            val w = with(d) { maxWidth.toPx() }
            val h = with(d) { maxHeight.toPx() }
            val controlsW = with(d) { 48.dp.toPx() }; val controlsH = with(d) { 170.dp.toPx() }
            // the cards: docked around the edges (the drawing fits inside them), or next to their buildings
            val cw = maxOf((cardSizes.values.maxOfOrNull { it.width } ?: 0).toFloat(), 120f * d.density)
            val ch = maxOf((cardSizes.values.maxOfOrNull { it.height } ?: 0).toFloat(), 50f * d.density)
            val nCards = shown.size + (if (net != null) 1 else 0)
            val frame = if (preset.cards == CardMode.FRAME) frameSlots(nCards, cw, ch, d.density, w, h, controlsW, controlsH) else null
            val base = if (frame != null) fitInto(frame.inner, lo, hi) else projection(w, h, floorSide)
            // the camera flies to a focused building: it grows to about half the width and moves to [focusAt]
            val fs = focus?.let { spots[it] }
            val p = if (fs == null || focusK <= 0f) zoomed(base, w, h, zoom, pan) else {
                val c = Offset(w / 2f, h / 2f)
                val q = base.o(fs.cx, fs.cy, (byKey[focus]?.let { topOf(kindOf(it)) } ?: 2f) * fs.s / 8f)
                val z = ((0.5f * w) / (1.732f * fs.s * base.u)).coerceIn(1.3f, 4.5f)
                val dst = focusAt?.let { it - origin } ?: Offset(w / 2f, h * 0.3f)
                val zz = zoom * (z / zoom).pow(focusK)                  // even zoom speed (in log space)
                val from = c + (q - c) * zoom + pan
                val at = from + (dst - from) * focusK                   // the building glides to its place
                zoomed(base, w, h, zz, at - c - (q - c) * zz)
            }
            val unfocus = 1f - (focusK * 1.6f).coerceAtMost(1f)       // what fades away while focused
            val byKeyNow by rememberUpdatedState(byKey)
            val onContainerNow by rememberUpdatedState(onContainer)
            val pNow by rememberUpdatedState(p)
            val spotsNow by rememberUpdatedState(spots)
            val slop = LocalViewConfiguration.current.touchSlop

            Box(Modifier.fillMaxSize().pointerInput(editing) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // the buttons and the editor panel handle their own touches
                    if (down.position.x > size.width - controlsW && down.position.y < controlsH) return@awaitEachGesture
                    if (editing && down.position.y > size.height - panelH) return@awaitEachGesture
                    val grab = if (editing) hitTest(pNow, spotsNow, down.position) else null
                    var live = grab?.let { spotsNow[it] }
                    var total = Offset.Zero
                    var dragging = false
                    var pinched = false
                    var childTook = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.isEmpty()) { childTook = ev.changes.any { it.isConsumed }; break }
                        if (pressed.size >= 2) {
                            // pinch: zoom about the fingers' centre, and follow them
                            pinched = true; live = null
                            val c = ev.calculateCentroid(useCurrent = true)
                            val nz = (zoom * ev.calculateZoom()).coerceIn(MIN_ZOOM, MAX_ZOOM)
                            val k = nz / zoom
                            val centre = Offset(size.width / 2f, size.height / 2f)
                            pan = c + (centre + pan - c) * k - centre + ev.calculatePan()
                            zoom = nz
                            ev.changes.forEach { it.consume() }
                        } else if (!pinched) {
                            val ch = pressed[0]
                            val dlt = ch.positionChange()
                            total += dlt
                            if (!dragging && total.getDistance() > slop) dragging = true
                            if (dragging) {
                                val g = live
                                if (g != null && grab != null) {
                                    val u = pNow.u
                                    val a = dlt.x / (0.866f * u); val b = dlt.y / (0.5f * u)
                                    live = g.copy(x = g.x + (a + b) / 2f, y = g.y + (b - a) / 2f)
                                    layout = layout.copy(spots = layout.spots + (grab to live!!))
                                    ch.consume()
                                } else if (editing || zoom > 1.01f) { pan += dlt; ch.consume() }
                            }
                        }
                    }
                    // a tap on a server's building (not on a card or button) opens it, like its card
                    if (!editing && !dragging && !pinched && !childTook) {
                        val hit = hitTest(pNow, spotsNow, down.position)
                        val ct = hit?.let { byKeyNow[it] }
                        if (ct != null && ct.vmid >= 0) onContainerNow(ct, origin + down.position)
                    }
                    if (editing && !pinched) {
                        val g = live
                        if (grab != null && dragging && g != null) {
                            // settle on a tenth of a grid unit, on the floor
                            fun snap(v: Float) = (v * 10f).roundToInt() / 10f
                            save(layout.copy(spots = layout.spots + (grab to
                                Spot(snap(g.x).coerceIn(lo, hi - g.s), snap(g.y).coerceIn(lo, hi - g.s), g.s))))
                        }
                        if (!dragging) selected = grab           // a tap picks a building (or clears the pick)
                        else if (grab != null) selected = grab
                    }
                }
            }) {
                Canvas(Modifier.fillMaxSize()) {
                    AC = accent
                    fun diamond(r: Float, x0: Float = lo, x1: Float = hi) = androidx.compose.ui.graphics.Path().apply {
                        val a = (host.cx - r).coerceAtLeast(x0); val b = (host.cx + r).coerceAtMost(x1)
                        val c = (host.cy - r).coerceAtLeast(x0); val e = (host.cy + r).coerceAtMost(x1)
                        p.o(a, c).let { moveTo(it.x, it.y) }; p.o(b, c).let { lineTo(it.x, it.y) }
                        p.o(b, e).let { lineTo(it.x, it.y) }; p.o(a, e).let { lineTo(it.x, it.y) }; close()
                    }
                    val ground: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
                        floor(p, lo, hi, editing)
                        if (hw != null) powerCable(p, spots.getValue("power"), host, flow)
                        if (net != null) uplink(p, net, spots.getValue("router"), host, flow)
                        shown.forEach { ct -> pipe(p, spots.getValue("ct:${ct.vmid}"), host, ct, flow) }
                    }
                    if (revealing) {
                        if (scanR > 0.01f) clipPath(diamond(scanR)) { ground() }
                    } else ground()
                    // back to front, so nearer buildings cover farther ones
                    keys.sortedBy { spots.getValue(it).depth }.forEach { k ->
                        val s = spots.getValue(k)
                        val a = revealOf(s)
                        if (a <= 0f) return@forEach
                        val dim = if (fs != null && k != focus) 1f - 0.75f * focusK else 1f   // the others step back
                        val draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
                            when (k) {
                                "host" -> host(local(p, s, HS), hostAlert, pulse)
                                "router" -> router(local(p, s, RS), net!!, pulse)
                                "power" -> powerUnit(p, s, hw, spin, pulse)
                                else -> platform(p, s.x, s.y, s.s, byKey.getValue(k), pulse, flow = flow)
                            }
                        }
                        if (k == focus && focusK > 0f) {
                            // the focused server: a glowing footprint under it
                            val pts = listOf(p.o(s.x, s.y, 0.03f), p.o(s.x + s.s, s.y, 0.03f), p.o(s.x + s.s, s.y + s.s, 0.03f), p.o(s.x, s.y + s.s, 0.03f))
                            poly(pts, AC.copy(alpha = 0.16f * focusK), AC.copy(alpha = 0.9f * focusK), 2.5f)
                        }
                        if (a >= 1f && dim >= 1f) draw() else {
                            // rises out of the floor and lights up as the scan reaches it
                            if (a < 1f) {
                                val flash = 4f * a * (1 - a)
                                val pts = listOf(p.o(s.x, s.y, 0.03f), p.o(s.x + s.s, s.y, 0.03f), p.o(s.x + s.s, s.y + s.s, 0.03f), p.o(s.x, s.y + s.s, 0.03f))
                                poly(pts, AC.copy(alpha = 0.22f * flash), AC.copy(alpha = 0.8f * flash), 2f)
                            }
                            drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size),
                                androidx.compose.ui.graphics.Paint().apply { alpha = a * dim })
                            translate(0f, (1 - a) * (1 - a) * 1.4f * p.u) { draw() }
                            drawContext.canvas.restore()
                        }
                    }
                    // the scan's front: a bright line with a soft glow, kept on the floor
                    if (revealing && scanR > 0.05f) {
                        val fade = 1f - ((scan - 0.82f) / 0.18f).coerceIn(0f, 1f)
                        val front = diamond(scanR, -999f, 999f)
                        clipPath(diamond(999f)) {
                            clipPath(front) {
                                drawPath(front, AC.copy(alpha = 0.16f * fade), style = androidx.compose.ui.graphics.drawscope.Stroke(1.6f * p.u))
                                drawPath(front, AC.copy(alpha = 0.10f * fade), style = androidx.compose.ui.graphics.drawscope.Stroke(4f * p.u))
                            }
                            listOf(22f to 0.05f, 12f to 0.12f, 5f to 0.32f, 2f to 1f).forEach { (sw, al) ->
                                drawPath(front, AC.copy(alpha = al * fade), style = androidx.compose.ui.graphics.drawscope.Stroke(sw,
                                    join = androidx.compose.ui.graphics.StrokeJoin.Round))
                            }
                        }
                    }
                    if (editing) keys.forEach { k ->
                        val col = when { k in clash -> C.red; k == selected -> AC; else -> Color.White.copy(alpha = 0.35f) }
                        footprint(p, spots.getValue(k), col, strong = k == selected || k in clash)
                    }
                }
                // floating cards, each centred over its building with a short stem down to it
                val hc = p.o(host.cx, host.cy, 1.6f * host.s / HS)
                if (!editing) Box(Modifier.absoluteOffset { IntOffset((hc.x - 0.58f * host.s * p.u).roundToInt(), (hc.y - 0.48f * host.s * p.u).roundToInt()) }
                    .size(with(d) { (1.15f * host.s * p.u).toDp() }, with(d) { (0.96f * host.s * p.u).toDp() }).clickable { onHost(origin + hc) })
                val rs = spots["router"]
                val rk = (rs?.s ?: RS) / RS
                /** A card comes in just after its building has risen. */
                fun cardReveal(key: Int): Float =
                    ((revealOf(if (key == -2) rs else spots["ct:$key"]) - 0.5f) * 2f).coerceIn(0f, 1f) * unfocus
                val plans = buildList {
                    shown.forEachIndexed { i, ct ->
                        val k = "ct:${ct.vmid}"
                        val s = spots.getValue(k)
                        val (below, lean) = (if (k !in layout.spots && shown.size <= preset.cap) preset.card(i) else null)
                            ?: cardRule(s, host, floorSide)
                        val top = p.o(s.cx, s.cy, 0.35f + topOf(kindOf(ct)) * s.s / 4f)
                        add(CardPlan(ct.vmid, if (below && frame == null) p.o(s.x + s.s, s.y + s.s, 0f) else top, below, lean))
                    }
                    if (rs != null) add(CardPlan(-2, p.o(rs.cx, rs.y + 1.0f * rk, 2.5f * rk), false, 0.62f))
                }
                val rects = if (frame != null) dock(plans, frame, cardSizes)
                            else nearRects(plans, cardSizes, d.density, w, h, zoom <= 1.01f)
                // a line from each card to its building
                Canvas(Modifier.fillMaxSize()) {
                    plans.forEach { pl ->
                        val r = rects[pl.key] ?: return@forEach
                        if (r.width == 0f) return@forEach
                        if (cardReveal(pl.key) < 1f) return@forEach
                        val q = Offset(pl.anchor.x.coerceIn(r.left, r.right), pl.anchor.y.coerceIn(r.top, r.bottom))
                        if (q != pl.anchor) drawLine(Color.White.copy(alpha = if (frame != null) 0.3f else 0.25f), q, pl.anchor, 1.5f)
                        drawCircle(AC.copy(alpha = 0.9f), 3f, pl.anchor)
                    }
                }
                @Composable
                fun Card(key: Int, content: @Composable () -> Unit) {
                    val r = rects[key] ?: Rect.Zero
                    val a = cardReveal(key)
                    Box(Modifier.absoluteOffset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                        .graphicsLayer { alpha = a; translationY = (1 - a) * 18f }
                        .onSizeChanged { cardSizes[key] = it }) { content() }
                }
                shown.forEach { ct ->
                    val s = spots.getValue("ct:${ct.vmid}")
                    Card(ct.vmid) {
                        if (ct.vmid < 0) SceneCard(ct.name, listOf(tr("RAM", "رام") + "  —", tr("Disk", "قرص") + "  —"), C.sub, enabled = false) {}
                        else SceneCard(ct.name, listOf(
                            ct.problem?.take(28) ?: (tr("RAM", "رام") + "  ${pct(ct.ramPct)}"),
                            if (ct.problem != null) "#${ct.vmid}" else (tr("Disk", "قرص") + "  ${pct(ct.diskPct)}"),
                        ), colorOf(ct), enabled = !editing) { onContainer(ct, origin + p.o(s.cx, s.cy, 1.4f)) }
                    }
                }
                if (hw != null && !editing) {
                    val ps = spots.getValue("power")
                    val pc = p.o(ps.cx, ps.cy, 0.4f * ps.s)
                    Box(Modifier.absoluteOffset { IntOffset((pc.x - 0.9f * ps.s * p.u).roundToInt(), (pc.y - 0.75f * ps.s * p.u).roundToInt()) }
                        .size(with(d) { (1.8f * ps.s * p.u).toDp() }, with(d) { (1.5f * ps.s * p.u).toDp() }).clickable { onHardware(origin + pc) })
                }
                if (net != null && rs != null) {
                    val rc = p.o(rs.cx, rs.cy, 0.8f * rk)
                    if (!editing) Box(Modifier.absoluteOffset { IntOffset((rc.x - 2.5f * rk * p.u).roundToInt(), (rc.y - 2.5f * rk * p.u).roundToInt()) }
                        .size(with(d) { (5f * rk * p.u).toDp() }, with(d) { (4f * rk * p.u).toDp() }).clickable { onNetwork(origin + rc) })
                    Card(-2) {
                        SceneCard(tr("Network", "الشبكة"), listOf(
                            if (net.alert) tr("Security alert", "تنبيه أمني") else tr("${net.online} devices", "${net.online} أجهزة"),
                            "↓ ${net.down}/s  ↑ ${net.up}/s",
                        ), if (net.alert) C.red else C.blue, enabled = !editing) { onNetwork(origin + rc) }
                    }
                }
            }

            // zoom in / out, fit, and the layout editor
            Column(Modifier.align(Alignment.TopEnd).graphicsLayer { alpha = unfocus }.padding(top = 4.dp, end = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SceneButton(Icons.Outlined.Add, tr("Zoom in", "تكبير")) {
                    val nz = (zoom * 1.3f).coerceAtMost(MAX_ZOOM); pan *= nz / zoom; zoom = nz
                }
                SceneButton(Icons.Outlined.Remove, tr("Zoom out", "تصغير"), order = 7) {
                    val nz = (zoom / 1.3f).coerceAtLeast(MIN_ZOOM); pan *= nz / zoom; zoom = nz
                }
                SceneButton(Icons.Outlined.CenterFocusStrong, tr("Fit", "ملاءمة"), on = zoom != 1f || pan != Offset.Zero, order = 8) {
                    zoom = 1f; pan = Offset.Zero
                }
                SceneButton(if (editing) Icons.Outlined.Check else Icons.Outlined.Edit, tr("Edit layout", "تعديل الترتيب"), on = editing, order = 9) {
                    editing = !editing; selected = null
                }
            }
            if (preview && !editing) {
                CompositionLocalProvider(LocalLayoutDirection provides com.mel.jarvis.Lang.dir) {
                    Box(Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(50)).background(Color(0xE61C1D21))
                        .border(1.dp, AC.copy(alpha = 0.7f), RoundedCornerShape(50)).clickable { preview = false }
                        .padding(horizontal = 10.dp, vertical = 5.dp)) {
                        T(tr("Preview · tap to end", "معاينة · انقر للإنهاء"), 12, AC)
                    }
                }
            }
            if (editing) {
                CompositionLocalProvider(LocalLayoutDirection provides com.mel.jarvis.Lang.dir) {
                    LayoutPanel(
                        Modifier.align(Alignment.BottomCenter).onSizeChanged { panelH = it.height },
                        selectedName = selected?.let { nameOf(it) },
                        size = selected?.let { spots[it]?.s },
                        sizeRange = if (selected == "host") 3f..9f else 1.5f..8f,
                        moved = selected != null && selected in layout.spots,
                        floor = floorSide, clashes = clash.size,
                        presets = listOf(Triple(AUTO, tr("Auto", "تلقائي") + " (" + tr(presetFor(AUTO, cts.size).en, presetFor(AUTO, cts.size).ar) + ")", true)) +
                            PRESETS.map { Triple(it.id, tr(it.en, it.ar) + " · " + tr("up to ${it.cap}", "حتى ${it.cap}"), cts.size <= it.cap) },
                        activePreset = layout.preset, preview = preview,
                        onPreset = { id -> save(SceneLayout(preset = id)); selected = null },
                        onPreview = { preview = !preview },
                        onSize = { v ->
                            val k = selected ?: return@LayoutPanel
                            val s = spots.getValue(k)
                            // grow or shrink about the centre
                            layout = layout.copy(spots = layout.spots + (k to Spot(s.x + (s.s - v) / 2, s.y + (s.s - v) / 2, v)))
                        },
                        onFloor = { layout = layout.copy(floor = it) },
                        onCommit = { save(layout) },
                        onAuto = { selected?.let { k -> save(layout.copy(spots = layout.spots - k)) } },
                        onReset = { save(SceneLayout(preset = layout.preset)); selected = null },
                        onDone = { editing = false; selected = null },
                    )
                }
            } else if (panelH != 0) panelH = 0
        }
    }
}

@Composable
private fun SceneButton(icon: ImageVector, label: String, on: Boolean = false, order: Int = 6, onClick: () -> Unit) {
    Box(Modifier.popIn(order).size(34.dp).clip(CircleShape).background(Color(0xD91C1D21))
        .border(1.dp, if (on) AC.copy(alpha = 0.8f) else C.stroke, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (on) AC else C.text, modifier = Modifier.size(18.dp))
    }
}

/** The layout editor: the picked building's size, the floor's size, and resets. */
@Composable
private fun LayoutPanel(
    modifier: Modifier, selectedName: String?, size: Float?, sizeRange: ClosedFloatingPointRange<Float>, moved: Boolean,
    floor: Float, clashes: Int, presets: List<Triple<String, String, Boolean>>, activePreset: String, preview: Boolean,
    onPreset: (String) -> Unit, onPreview: () -> Unit, onSize: (Float) -> Unit, onFloor: (Float) -> Unit, onCommit: () -> Unit,
    onAuto: () -> Unit, onReset: () -> Unit, onDone: () -> Unit,
) {
    val colors = SliderDefaults.colors(thumbColor = AC, activeTrackColor = AC, inactiveTrackColor = C.stroke)
    Column(modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xF21C1D21))
        .border(1.dp, C.stroke, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
        T(selectedName ?: tr("Drag a building to move it · tap to pick it · pinch to zoom",
            "اسحب أي مبنى لتحريكه · انقر لاختياره · اقرص للتكبير"),
            if (selectedName != null) 14 else 12, if (selectedName != null) C.text else C.sub,
            if (selectedName != null) FontWeight.Bold else FontWeight.Normal, maxLines = 2)
        // ready-made arrangements, each made for a number of servers
        Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { (id, label, ok) -> Chip(label, id == activePreset, ok) { onPreset(id) } }
            Chip(tr("Preview full", "معاينة ممتلئة"), preview, true, onPreview)
        }
        if (size != null) SliderRow(tr("Size", "الحجم"), size, sizeRange, colors, onSize, onCommit)
        SliderRow(tr("Floor", "الأرضية"), floor, SceneLayout.MIN_FLOOR..SceneLayout.MAX_FLOOR, colors, onFloor, onCommit)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (moved) PanelText(tr("Auto place", "مكان تلقائي"), C.sub, onAuto)
            PanelText(tr("Reset all", "إعادة الكل"), C.sub, onReset)
            Spacer(Modifier.weight(1f))
            if (clashes > 0) T(tr("$clashes overlapping", "$clashes متداخلة"), 12, C.red, modifier = Modifier.padding(end = 10.dp))
            PanelText(tr("Done", "تم"), AC, onDone)
        }
    }
}

@Composable
private fun SliderRow(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, colors: androidx.compose.material3.SliderColors,
    onChange: (Float) -> Unit, onCommit: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        T(label, 12, C.sub, modifier = Modifier.width(62.dp), maxLines = 1)
        Slider(value, onChange, Modifier.weight(1f).height(32.dp), valueRange = range, onValueChangeFinished = onCommit, colors = colors)
        T("%.1f".format(value), 12, C.sub, modifier = Modifier.width(38.dp), align = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1)
    }
}

@Composable
private fun Chip(label: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) AC.copy(alpha = 0.16f) else Color.Transparent)
        .border(1.dp, if (on) AC.copy(alpha = 0.8f) else C.stroke, RoundedCornerShape(50))
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 11.dp, vertical = 6.dp)) {
        T(label, 12, when { !enabled -> C.sub.copy(alpha = 0.45f); on -> AC; else -> C.text }, maxLines = 1)
    }
}

@Composable
private fun PanelText(text: String, color: Color, onClick: () -> Unit) =
    T(text, 13, color, FontWeight.Bold, Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp))

private fun colorOf(ct: Ct) = when { ct.problem != null -> C.red; !ct.running -> C.sub; else -> AC }

@Composable
private fun SceneCard(title: String, lines: List<String>, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        Modifier.widthIn(max = 132.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xE61C1D21))
            .border(1.dp, if (color == C.red) C.red.copy(alpha = 0.6f) else C.stroke, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 9.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            T(title, 12, C.text, FontWeight.Bold, maxLines = 1)
        }
        CompositionLocalProvider(LocalLayoutDirection provides com.mel.jarvis.Lang.dir) {
            lines.filter { it.isNotBlank() }.forEach { T(it, 11, if (color == C.red) C.red else C.sub, maxLines = 1, lineHeight = 15) }
        }
    }
}

// --- drawing -------------------------------------------------------------------------------

private fun DrawScope.poly(pts: List<Offset>, fill: Brush?, edge: Color? = null, edgeW: Float = 1f) {
    val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
    if (fill != null) drawPath(path, fill)
    if (edge != null) drawPath(path, edge, style = Stroke(edgeW))
}

private fun DrawScope.poly(pts: List<Offset>, fill: Color, edge: Color? = null, edgeW: Float = 1f) =
    poly(pts, androidx.compose.ui.graphics.SolidColor(fill), edge, edgeW)

/** A projection that fits the floor patch [x0..x1] x [y0..y1], plus things up to [top] high, into w x h. */
private fun fit(w: Float, h: Float, x0: Float, y0: Float, x1: Float, y1: Float, top: Float): P {
    val wU = (x1 - x0 + y1 - y0) * 0.866f
    val topU = minOf((x0 + y0) * 0.5f, (x0 + x1 + y0 + y1) * 0.25f - top)
    val hU = (x1 + y1) * 0.5f - topU
    val u = minOf(w / wU, h / hU) * 0.94f
    val xc = ((x0 - y1) + (x1 - y0)) / 2f * 0.866f
    return P(w / 2f - xc * u, (h - hU * u) / 2f - topU * u, u)
}

/** A patch of the floor that fades out at its edges, with a soft pool of [glow] light in the middle. */
private fun DrawScope.patch(p: P, x0: Float, y0: Float, x1: Float, y1: Float, glow: Color, pulse: Float) {
    val c = p.o((x0 + x1) / 2, (y0 + y1) / 2)
    val r = (x1 - x0) * 0.9f * p.u
    drawCircle(Brush.radialGradient(listOf(Color(0xFF2A2C31), Color(0x00202226)), c, r), r, c)
    val grid = Color.White.copy(alpha = 0.05f)
    var g = x0
    while (g <= x1) { drawLine(grid, p.o(g, y0), p.o(g, y1), 1f); g += 1f }
    g = y0
    while (g <= y1) { drawLine(grid, p.o(x0, g), p.o(x1, g), 1f); g += 1f }
    // fade the grid's outer edge into the background
    drawCircle(Brush.radialGradient(listOf(Color.Transparent, Color.Transparent, Color(0xFF1D1E22)), c, r * 1.05f), r * 1.6f, c)
    drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.18f * pulse), Color.Transparent), c, r * 0.6f), r * 0.6f, c)
}

/** One container's platform and building, large: the top of its detail page (the home scene zooms into it). */
@Composable
fun ContainerHero(ct: Ct, modifier: Modifier) {
    val heroAnim = rememberInfiniteTransition(label = "hero")
    val pulse by heroAnim.animateFloat(0.6f, 1f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "p")
    val flow by heroAnim.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "f")
    Canvas(modifier) {
        AC = Color(0xFF22E0BF)
        val top = 0.35f + topOf(kindOf(ct)) + 0.7f
        val p = fit(size.width, size.height, -2.5f, -2.5f, 6.5f, 6.5f, top)
        patch(p, -2.5f, -2.5f, 6.5f, 6.5f, colorOf(ct), pulse)
        platform(p, 0f, 0f, 4f, ct, pulse, hero = true, flow = flow)
    }
}

/** The Proxmox host's platform and racks, large: the top of the Overview page. */
@Composable
fun HostHero(alert: Boolean, modifier: Modifier) {
    val pulse by rememberInfiniteTransition(label = "hero").animateFloat(0.6f, 1f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "p")
    Canvas(modifier) {
        AC = Color(0xFF22E0BF)
        val x0 = -2.5f; val y0 = -2.5f; val x1 = HS + 2.5f; val y1 = HS + 2.5f
        val p = fit(size.width, size.height, x0, y0, x1, y1, 4.2f)
        patch(p, x0, y0, x1, y1, if (alert) C.red else AC, pulse)
        host(p, alert, pulse)
    }
}

private fun DrawScope.floor(p: P, lo: Float, hi: Float, editing: Boolean) {
    val corners = listOf(p.o(lo, lo), p.o(hi, lo), p.o(hi, hi), p.o(lo, hi))
    poly(corners, Brush.verticalGradient(listOf(Color(0xFF1E1F23), Color(0xFF25272B)), corners[0].y, corners[2].y))
    // the grid: every 2 units, every unit while the layout is being edited
    val grid = Color.White.copy(alpha = if (editing) 0.07f else 0.045f)
    val step = if (editing) 1f else 2f
    var g = lo
    while (g <= hi + 0.01f) {
        drawLine(grid, p.o(g, lo), p.o(g, hi), 1f)
        drawLine(grid, p.o(lo, g), p.o(hi, g), 1f)
        g += step
    }
    if (editing) poly(corners, null, AC.copy(alpha = 0.45f), 1.5f)
}

/** A footprint's outline on the floor, while editing the layout. */
private fun DrawScope.footprint(p: P, s: Spot, col: Color, strong: Boolean) {
    val pts = listOf(p.o(s.x, s.y, 0.02f), p.o(s.x + s.s, s.y, 0.02f), p.o(s.x + s.s, s.y + s.s, 0.02f), p.o(s.x, s.y + s.s, 0.02f))
    if (strong) poly(pts, col.copy(alpha = 0.12f), col, 2.5f) else poly(pts, null, col, 1.2f)
}

/** A line along the grid from [a] to [b] (x first, then y), a little above the floor. */
private fun P.lPath(a: Offset, b: Offset) = listOf(o(a.x, a.y, 0.05f), o(b.x, a.y, 0.05f), o(b.x, b.y, 0.05f))

/** Light running along a path: [dots] of it, at [flow]. */
private fun DrawScope.runLight(pts: List<Offset>, flow: Float, col: Color, dots: Int, r: Float, halo: Boolean) {
    val lens = (0 until pts.size - 1).map { hypot(pts[it + 1].x - pts[it].x, pts[it + 1].y - pts[it].y) }
    val total = lens.sum().coerceAtLeast(1f)
    for (k in 0 until dots) {
        var at = ((flow + k / dots.toFloat()) % 1f) * total
        var seg = 0
        while (seg < lens.size - 1 && at > lens[seg]) { at -= lens[seg]; seg++ }
        val f = (at / lens[seg].coerceAtLeast(1f)).coerceIn(0f, 1f)
        val pos = Offset(pts[seg].x + (pts[seg + 1].x - pts[seg].x) * f, pts[seg].y + (pts[seg + 1].y - pts[seg].y) * f)
        if (halo) drawCircle(col.copy(alpha = 0.25f), r * 2.3f, pos)
        drawCircle(col, r, pos)
    }
}

/** A pipe along [pts]: dark casing, a coloured core. */
private fun DrawScope.pipeLine(pts: List<Offset>, col: Color, alpha: Float) {
    for (i in 0 until pts.size - 1) {
        drawLine(Color(0xFF121316), pts[i], pts[i + 1], 9f, StrokeCap.Round)
        drawLine(Color(0xFF3A3C42), pts[i], pts[i + 1], 6f, StrokeCap.Round)
        drawLine(col.copy(alpha = alpha), pts[i], pts[i + 1], 2f, StrokeCap.Round)
    }
}

/** A glowing cable from the power unit to the host, with current flowing in it. */
private fun DrawScope.powerCable(p: P, unit: Spot, host: Spot, flow: Float) {
    val pts = p.lPath(Offset(unit.cx, unit.cy), Offset(host.cx, host.cy))
    for (i in 0 until pts.size - 1) drawLine(AC.copy(alpha = 0.25f), pts[i], pts[i + 1], 3f, StrokeCap.Round)
    runLight(pts, flow, AC, 1, 0.16f * p.u, halo = false)
}

/** The power & cooling unit: a dark cabinet, a screen with the readouts on its right face, one big fan on its left. */
private fun DrawScope.powerUnit(p: P, slot: Spot, hw: HwView?, spin: Float, pulse: Float) {
    val (x, y, s) = slot
    val acc = AC
    val h = s * 0.8f
    slab(p, x - 0.3f, y - 0.3f, s + 0.6f, 0.3f, acc, lit = true, pulse = pulse)
    box(p, x, y, 0.3f, s, s, h, Color(0xFF34373D))
    val x1 = x + s; val y1 = y + s; val z0 = 0.3f; val z1 = 0.3f + h
    // vents on top
    for (k in 1..3) { val yy = y + s * k / 4f; drawLine(Color.Black.copy(alpha = 0.35f), p.o(x + 0.4f, yy, z1), p.o(x1 - 0.4f, yy, z1), 2f) }
    // screen on the right face (x = x1)
    val m = 0.3f
    poly(listOf(p.o(x1, y + m, z0 + m), p.o(x1, y1 - m, z0 + m), p.o(x1, y1 - m, z1 - m), p.o(x1, y + m, z1 - m)),
        Color(0xFF0E1013), acc.copy(alpha = 0.45f), 1.5f)
    if (hw != null) {
        val heat = if (hw.cpuC >= 85) C.red else if (hw.cpuC >= 70) C.amber else acc
        val ym = y + s / 2; val zm = z0 + h / 2
        isoText(p, x1, ym, zm + h * 0.16f, "⚡ ${hw.watts.roundToInt()} W", acc, 0.17f * s)
        isoText(p, x1, ym, zm - h * 0.22f, "${hw.cpuC.roundToInt()}°C", heat, 0.17f * s)
    }
    // one big fan on the left face (y = y1)
    val fx = x + s / 2; val zc = z0 + h / 2; val r = minOf(s, h) * 0.38f
    val rim = (0..40).map { i -> val a = i / 40f * 2 * Math.PI; p.o(fx + r * kotlin.math.cos(a).toFloat(), y1, zc + r * kotlin.math.sin(a).toFloat()) }
    poly(rim, Color(0xFF111316), acc.copy(alpha = 0.35f), 1.5f)
    val blade = if (hw == null) Color.White.copy(alpha = 0.25f) else acc.copy(alpha = 0.8f)
    val hub = p.o(fx, y1, zc)
    for (b in 0 until 5) {
        val a0 = Math.toRadians((spin + b * 72f).toDouble()); val a1 = a0 + 0.6
        fun at(a: Double, k: Float) = p.o(fx + k * r * kotlin.math.cos(a).toFloat(), y1, zc + k * r * kotlin.math.sin(a).toFloat())
        poly(listOf(hub, at(a0, 0.9f), at((a0 + a1) / 2, 0.95f), at(a1, 0.9f)), blade)
    }
    drawCircle(Color(0xFF34373D), 0.14f * s * p.u, hub)
}

/** Text on a right face (x fixed) centred at (y, z): it runs along the face's edge and leans with it. */
private fun DrawScope.isoText(p: P, x: Float, y: Float, z: Float, text: String, col: Color, size: Float = 1.15f) {
    val c = p.o(x, y, z)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb((col.alpha * 255).toInt(), (col.red * 255).toInt(), (col.green * 255).toInt(), (col.blue * 255).toInt())
        textSize = size * p.u
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        textAlign = android.graphics.Paint.Align.CENTER
        setShadowLayer(0.3f * size * p.u, 0f, 0f, color)
    }
    drawContext.canvas.nativeCanvas.apply {
        save()
        translate(c.x, c.y)
        // text x runs toward decreasing y on the face: (0.866, -0.5); text y stays vertical
        concat(android.graphics.Matrix().apply { setValues(floatArrayOf(0.866f, 0f, 0f, -0.5f, 1f, 0f, 0f, 0f, 1f)) })
        drawText(text, 0f, 0.35f * size * p.u, paint)
        restore()
    }
}

/** A box from (x, y, z0) of size w x d x h; [top] is the colour of its lit face. */
private fun DrawScope.box(p: P, x: Float, y: Float, z0: Float, w: Float, d: Float, h: Float, top: Color, edge: Color = Color.White.copy(alpha = 0.07f)) {
    val x1 = x + w; val y1 = y + d; val z1 = z0 + h
    poly(listOf(p.o(x1, y, z0), p.o(x1, y1, z0), p.o(x1, y1, z1), p.o(x1, y, z1)), top.shade(0.72f), edge)   // right face
    poly(listOf(p.o(x, y1, z0), p.o(x1, y1, z0), p.o(x1, y1, z1), p.o(x, y1, z1)), top.shade(0.52f), edge)   // left face
    poly(listOf(p.o(x, y, z1), p.o(x1, y, z1), p.o(x1, y1, z1), p.o(x, y1, z1)), top, edge)                  // top
}

private fun Color.shade(f: Float) = Color(red * f, green * f, blue * f, alpha)

private val STRUCT = Color(0xFF4A4D54)      // lit top of a building
private val SLAB = Color(0xFF34363B)        // platform top

/** The host: a slab with a lit edge and three server racks, drawn at (0, 0) with side [HS] (see [local]). */
private fun DrawScope.host(p: P, alert: Boolean, pulse: Float) {
    val accent = if (alert) C.red else AC
    // light pooled on the floor under it
    val c = p.o(HS / 2, HS / 2)
    drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.16f * pulse), Color.Transparent), c, HS * 1.3f * p.u), HS * 1.3f * p.u, c)
    slab(p, 0f, 0f, HS, 0.5f, accent, lit = true, pulse = pulse)
    val racks = listOf(2.9f, 2.5f, 2.1f)
    racks.forEachIndexed { i, rh ->
        val rx = 0.6f + i * 1.45f
        box(p, rx, 0.7f, 0.5f, 1.15f, 3.8f, rh, STRUCT)
        // rack lights on the left face
        for (k in 0 until 5) {
            val z = 0.5f + rh * (0.2f + 0.15f * k)
            drawLine(accent.copy(alpha = 0.55f), p.o(rx + 0.25f, 4.5f, z), p.o(rx + 0.85f, 4.5f, z), 2.2f)
        }
    }
}

/** A platform slab; lit ones get a glowing outline (the host, or a container in trouble). */
private fun DrawScope.slab(p: P, x: Float, y: Float, s: Float, h: Float, accent: Color, lit: Boolean, pulse: Float) {
    box(p, x, y, 0f, s, s, h, if (lit) accent.copy(alpha = 1f).let { Color(0xFF2E3236) } else SLAB)
    val top = listOf(p.o(x, y, h), p.o(x + s, y, h), p.o(x + s, y + s, h), p.o(x, y + s, h))
    if (lit) {
        poly(top, null, accent.copy(alpha = 0.85f * pulse), 2.5f)
        poly(top, null, accent.copy(alpha = 0.18f * pulse), 9f)
        // inner grid on the lit top
        for (k in 1 until 4) {
            val f = s * k / 4
            drawLine(accent.copy(alpha = 0.12f), p.o(x + f, y, h), p.o(x + f, y + s, h), 1f)
            drawLine(accent.copy(alpha = 0.12f), p.o(x, y + f, h), p.o(x + s, y + f, h), 1f)
        }
    } else poly(top, null, Color.White.copy(alpha = 0.10f), 1.2f)
}

private fun DrawScope.platform(p0: P, x0: Float, y0: Float, s0: Float, ct: Ct, pulse: Float, hero: Boolean = false, flow: Float = 0f) {
    val col = colorOf(ct)
    val bad = ct.problem != null
    slab(p0, x0, y0, s0, 0.35f, col, lit = bad || (hero && ct.running), pulse = pulse)
    // buildings are drawn for a 4-unit platform: a smaller platform gets a scaled-down copy
    val k = s0 / 4f
    val base = p0.o(x0, y0)
    val p = if (k == 1f) p0 else P(base.x, base.y, p0.u * k)
    val x = if (k == 1f) x0 else 0f; val y = if (k == 1f) y0 else 0f; val s = 4f
    val z = 0.35f / k
    val win = if (ct.running) col.copy(alpha = if (bad) 0.8f else 0.5f) else Color.White.copy(alpha = 0.12f)
    when (kindOf(ct)) {
        Kind.WEB -> listOf(Triple(0.5f, 0.6f, 3.4f), Triple(2.2f, 0.5f, 2.4f), Triple(1.0f, 2.3f, 1.6f)).forEach { (bx, by, bh) ->
            box(p, x + bx, y + by, z, 1.3f, 1.3f, bh, STRUCT)
            var k = 0.4f
            while (k < bh - 0.2f) { drawLine(win, p.o(x + bx + 0.2f, y + by + 1.3f, z + k), p.o(x + bx + 1.1f, y + by + 1.3f, z + k), 1.8f); k += 0.45f }
        }
        Kind.APP -> {
            box(p, x + 0.5f, y + 0.6f, z, 3.0f, 1.6f, 2.4f, STRUCT)
            box(p, x + 0.9f, y + 2.5f, z, 2.2f, 1.0f, 1.2f, STRUCT)
            for (k in 0 until 4) drawLine(win, p.o(x + 0.8f, y + 2.2f, z + 0.5f + k * 0.45f), p.o(x + 3.2f, y + 2.2f, z + 0.5f + k * 0.45f), 1.8f)
        }
        Kind.STORAGE -> listOf(0.6f to 0.6f, 2.2f to 0.6f, 0.6f to 2.2f, 2.2f to 2.2f).forEach { (bx, by) ->
            drum(p, x + bx + 0.6f, y + by + 0.6f, z, 0.6f, 1.6f, win)
        }
        Kind.BUILD -> {
            box(p, x + 0.4f, y + 0.8f, z, 3.2f, 2.4f, 1.2f, STRUCT)
            box(p, x + 0.4f, y + 0.8f, z + 1.2f, 3.2f, 0.8f, 0.45f, STRUCT.shade(1.1f))
            for (k in 0 until 5) drawLine(win, p.o(x + 0.7f + k * 0.6f, y + 3.2f, z + 0.3f), p.o(x + 0.7f + k * 0.6f, y + 3.2f, z + 0.9f), 2f)
        }
        Kind.LEZRAG -> core(p, x + s / 2, y + s / 2, z, col, ct.running, pulse, flow)
        Kind.LAB -> {      // a bit of everything: an app tower, a database drum, a small workshop
            val k = s / 4f
            box(p, x + 0.4f * k, y + 0.5f * k, z, 1.4f * k, 1.4f * k, 2.6f * k, STRUCT)
            var w = 0.4f * k
            while (w < 2.4f * k) { drawLine(win, p.o(x + 0.6f * k, y + 1.9f * k, z + w), p.o(x + 1.6f * k, y + 1.9f * k, z + w), 1.8f); w += 0.45f * k }
            drum(p, x + 2.9f * k, y + 1.2f * k, z, 0.6f * k, 1.4f * k, win)
            box(p, x + 0.6f * k, y + 2.4f * k, z, 2.8f * k, 1.2f * k, 0.9f * k, STRUCT)
            for (j in 0 until 4) drawLine(win, p.o(x + (0.9f + j * 0.6f) * k, y + 3.6f * k, z + 0.25f * k), p.o(x + (0.9f + j * 0.6f) * k, y + 3.6f * k, z + 0.65f * k), 2f)
        }
        Kind.OTHER -> box(p, x + 1f, y + 1f, z, 2f, 2f, 2f, STRUCT)
    }
}

/** An upright cylinder (storage drum) centred at (cx, cy). */
private fun DrawScope.drum(p: P, cx: Float, cy: Float, z: Float, r: Float, h: Float, ring: Color) {
    val rx = r * 1.2247f * p.u; val ry = r * 0.7071f * p.u
    val b = p.o(cx, cy, z); val t = p.o(cx, cy, z + h)
    drawRect(Brush.horizontalGradient(listOf(STRUCT.shade(0.5f), STRUCT.shade(0.8f), STRUCT.shade(0.55f)), b.x - rx, b.x + rx),
        Offset(b.x - rx, t.y), Size(2 * rx, b.y - t.y))
    drawOval(STRUCT.shade(0.55f), Offset(b.x - rx, b.y - ry), Size(2 * rx, 2 * ry))
    drawOval(STRUCT, Offset(t.x - rx, t.y - ry), Size(2 * rx, 2 * ry))
    drawOval(ring, Offset(t.x - rx, t.y - ry), Size(2 * rx, 2 * ry), style = Stroke(1.5f))
    val m = p.o(cx, cy, z + h * 0.45f)
    drawArc(ring, 0f, 180f, false, Offset(m.x - rx, m.y - ry), Size(2 * rx, 2 * ry), style = Stroke(1.5f))
}

/**
 * Lezrag itself: a round two-step plinth and, floating over it, the glowing orb the app shows everywhere (its chat
 * button), lit from below, with a ring around it and a satellite on the ring. Red when it has a problem; grey and
 * still when stopped. [flow] (0..1, looping) turns the satellite; [pulse] breathes the glow.
 */
private fun DrawScope.core(p: P, cx: Float, cy: Float, z: Float, col: Color, on: Boolean, pulse: Float, flow: Float) {
    val tone = if (on) col else C.sub
    drum(p, cx, cy, z, 1.45f, 0.32f, tone.copy(alpha = 0.3f))
    drum(p, cx, cy, z + 0.32f, 0.95f, 0.28f, tone.copy(alpha = if (on) 0.85f else 0.3f))
    val padTop = z + 0.6f
    val c = p.o(cx, cy, padTop + 1.7f)                 // the orb's centre
    val r = 0.72f * p.u
    val base = p.o(cx, cy, padTop)
    // its shadow on the plinth, and the light rising to it
    drawOval(Color.Black.copy(alpha = 0.35f), Offset(base.x - r * 0.9f, base.y - r * 0.3f), Size(r * 1.8f, r * 0.6f))
    if (on) drawRect(Brush.verticalGradient(listOf(tone.copy(alpha = 0.3f * pulse), tone.copy(alpha = 0f)), c.y, base.y),
        Offset(base.x - r * 0.32f, c.y), Size(r * 0.64f, base.y - c.y))
    // the ring: a level circle around the orb (its back half behind the orb, its front half in front)
    val rx = 1.3f * 1.2247f * p.u; val ry = 1.3f * 0.7071f * p.u
    val ringTL = Offset(c.x - rx, c.y - ry); val ringSize = Size(2 * rx, 2 * ry)
    val ringCol = tone.copy(alpha = if (on) 0.6f else 0.25f)
    val a = flow * 2f * Math.PI.toFloat()
    val sat = Offset(c.x + rx * kotlin.math.cos(a), c.y + ry * kotlin.math.sin(a))
    val satFront = kotlin.math.sin(a) > 0f
    val satR = 0.13f * p.u
    drawArc(ringCol, 180f, 180f, false, ringTL, ringSize, style = Stroke(1.6f))
    if (on && !satFront) drawCircle(Color.White.copy(alpha = 0.45f), satR, sat)
    // the orb: a soft halo, then the sphere lit from the upper left
    if (on) drawCircle(Brush.radialGradient(listOf(tone.copy(alpha = 0.32f * pulse), Color.Transparent), c, r * 2.6f), r * 2.6f, c)
    val hi = if (on) androidx.compose.ui.graphics.lerp(Color.White, tone, 0.45f) else tone.shade(1.25f)
    drawCircle(Brush.radialGradient(listOf(hi, tone, tone.shade(0.4f)), c + Offset(-r * 0.35f, -r * 0.4f), r * 1.55f), r, c)
    drawCircle(Color.White.copy(alpha = 0.08f), r, c, style = Stroke(1f))
    drawArc(ringCol, 0f, 180f, false, ringTL, ringSize, style = Stroke(1.8f))
    if (on && satFront) {
        drawCircle(tone.copy(alpha = 0.35f), satR * 2.2f, sat)
        drawCircle(Color.White, satR, sat)
    }
}

/** A lattice mast with a light on top (no longer drawn: Lezrag is a [core] now). */
private fun DrawScope.mast(p: P, cx: Float, cy: Float, z: Float, h: Float, col: Color, on: Boolean) {
    val line = Color(0xFFB8BCC4).copy(alpha = 0.75f)
    val base = 1.1f; val topR = 0.25f
    fun leg(sx: Float, sy: Float, f: Float): Offset {
        val r = base + (topR - base) * f
        return p.o(cx + sx * r, cy + sy * r, z + h * f)
    }
    val legs = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)
    legs.forEach { (sx, sy) -> drawLine(line, leg(sx, sy, 0f), leg(sx, sy, 1f), 1.6f) }
    val levels = 5
    for (l in 0..levels) {
        val f = l / levels.toFloat()
        for (i in legs.indices) {
            val a = legs[i]; val b = legs[(i + 1) % 4]
            drawLine(line.copy(alpha = 0.5f), leg(a.first, a.second, f), leg(b.first, b.second, f), 1f)
            if (l < levels) drawLine(line.copy(alpha = 0.35f), leg(a.first, a.second, f), leg(b.first, b.second, (l + 1) / levels.toFloat()), 0.8f)
        }
    }
    // cross arms
    for (f in listOf(0.62f, 0.82f)) {
        val r = 1.5f - f
        drawLine(line, p.o(cx - r * 1.6f, cy + r * 1.6f, z + h * f), p.o(cx + r * 1.6f, cy - r * 1.6f, z + h * f), 1.4f)
    }
    val tip = p.o(cx, cy, z + h + 0.2f)
    if (on) drawCircle(col.copy(alpha = 0.25f), 9f, tip)
    drawCircle(if (on) col else C.sub, 3.5f, tip)
}

/** A pipe from the host to a container platform, with light flowing out to running containers. */
private fun DrawScope.pipe(p: P, slot: Spot, host: Spot, ct: Ct, flow: Float) {
    val pts = p.lPath(Offset(host.cx, host.cy), Offset(slot.cx, slot.cy))
    val col = colorOf(ct)
    pipeLine(pts, col, if (ct.running) 0.75f else 0.25f)
    if (ct.running) runLight(pts, flow, col, 3, 3f, halo = true)
}

/** The line from the router into the host, with the internet's traffic flowing in. */
private fun DrawScope.uplink(p: P, net: NetView, router: Spot, host: Spot, flow: Float) {
    val col = if (net.alert) C.red else C.blue
    val pts = p.lPath(Offset(router.cx, router.cy), Offset(host.cx, host.cy))
    pipeLine(pts, col, 0.75f)
    runLight(pts, flow, col, 3, 3f, halo = true)
}

/** The home router on its platform, antennas and Wi-Fi waves, and the home devices standing beside it; drawn at
 *  (0, 0) with side [RS] (see [local]). */
private fun DrawScope.router(p: P, net: NetView, pulse: Float) {
    val col = if (net.alert) C.red else C.blue
    slab(p, 0f, 0f, RS, 0.3f, col, lit = true, pulse = pulse)
    val z = 0.3f
    box(p, 0.5f, 0.9f, z, 2.2f, 1.4f, 0.55f, STRUCT)
    for (k in 0 until 5) drawCircle(col.copy(alpha = if (k < 4) 0.9f else 0.35f), 2.4f, p.o(0.85f + k * 0.38f, 2.3f, z + 0.3f))
    val line = Color(0xFFB8BCC4).copy(alpha = 0.8f)
    for (ax in listOf(0.8f, 2.4f)) {
        drawLine(line, p.o(ax, 1.1f, z + 0.55f), p.o(ax, 1.1f, z + 2.0f), 2.2f, StrokeCap.Round)
        drawCircle(col, 2.6f, p.o(ax, 1.1f, z + 2.0f))
    }
    // Wi-Fi waves rising from between the antennas
    val c = p.o(1.6f, 1.1f, z + 1.6f)
    for (k in 1..3) {
        val r = k * 0.55f * p.u
        drawArc(col.copy(alpha = (0.75f - k * 0.18f) * pulse), 225f, 90f, false, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r),
            style = Stroke(2.2f, cap = StrokeCap.Round))
    }
    // the home devices: one small block each, lit while online, wired faintly to the router
    PUCKS.take(net.devices.coerceAtMost(PUCKS.size)).forEachIndexed { i, (x, y) ->
        val on = i < net.online
        drawLine(col.copy(alpha = if (on) 0.3f else 0.1f), p.o(RS, y + 0.27f, 0.05f), p.o(x, y + 0.27f, 0.05f), 1.2f)
        box(p, x, y, 0f, 0.55f, 0.55f, 0.22f, if (on) Color(0xFF3B4048) else SLAB)
        if (on) {
            val t = p.o(x + 0.27f, y + 0.27f, 0.22f)
            drawCircle(col.copy(alpha = 0.25f), 6f, t); drawCircle(col, 2.4f, t)
        }
    }
}

/** The router and its devices, large: the top of the Network page (the home drawing zooms into it). */
@Composable
fun NetworkHero(net: NetView?, modifier: Modifier) {
    val anim = rememberInfiniteTransition(label = "nethero")
    val pulse by anim.animateFloat(0.6f, 1f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "p")
    Canvas(modifier) {
        AC = Color(0xFF22E0BF)
        val v = net ?: NetView(8, 8, "", "", false)
        val x0 = -1.5f; val y0 = -1.5f; val x1 = 7.1f; val y1 = RS + 1.5f
        val p = fit(size.width, size.height, x0, y0, x1, y1, 3.2f)
        patch(p, x0, y0, x1, y1, if (v.alert) C.red else C.blue, pulse)
        router(p, v, pulse)
    }
}
