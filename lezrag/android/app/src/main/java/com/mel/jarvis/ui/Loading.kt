package com.mel.jarvis.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

// =====================================================================================
//  Skeletons: grey placeholder shapes with a light sweeping across, shown in place of
//  each component while its data loads (instead of a plain "Loading…").
// =====================================================================================

/** A soft band of light sweeping across the component, in the reading direction. */
fun Modifier.shimmer(base: Color = C.track, highlight: Color = Color(0xFF3A3D43)): Modifier = composed {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val t by rememberInfiniteTransition(label = "shimmer").animateFloat(
        -1f, 2f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x",
    )
    drawWithContent {
        val w = size.width
        val band = w * 0.6f
        val p = if (rtl) 1f - t else t
        val x = p * w
        drawRect(base)
        drawRect(Brush.linearGradient(listOf(Color.Transparent, highlight, Color.Transparent),
            start = Offset(x - band, 0f), end = Offset(x + band, size.height * 0.4f)))
    }
}

/** One grey placeholder shape. */
@Composable
fun Bone(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    Box(modifier.clip(shape).shimmer())
}

/** A few lines of placeholder text, the last one shorter. */
@Composable
fun SkeletonLines(lines: Int = 3, modifier: Modifier = Modifier, height: Dp = 12.dp, gap: Dp = 10.dp) {
    val widths = listOf(1f, 0.85f, 0.92f, 0.7f, 0.95f, 0.6f)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        repeat(lines) { i ->
            val f = if (i == lines - 1 && lines > 1) 0.55f else widths[i % widths.size]
            Bone(Modifier.fillMaxWidth(f).height(height), RoundedCornerShape(height / 2))
        }
    }
}

/** A card with a picture, a title, a subtitle and two bars: shaped like a container card. */
@Composable
fun SkeletonCard(modifier: Modifier = Modifier, picture: Boolean = true, bars: Boolean = true) {
    GlassCard(modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (picture) { Bone(Modifier.size(64.dp), RoundedCornerShape(12.dp)); Spacer(Modifier.width(14.dp)) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Bone(Modifier.fillMaxWidth(0.55f).height(16.dp))
                    Bone(Modifier.fillMaxWidth(0.35f).height(12.dp))
                }
                Bone(Modifier.width(70.dp).height(26.dp), RoundedCornerShape(50))
            }
            if (bars) {
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    repeat(2) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Bone(Modifier.fillMaxWidth(0.5f).height(10.dp))
                            Bone(Modifier.fillMaxWidth().height(6.dp), RoundedCornerShape(50))
                        }
                    }
                }
            }
        }
    }
}

/** A list row: a dot, a line of text and something short at the end. */
@Composable
fun SkeletonRow(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Bone(Modifier.size(10.dp), CircleShape)
        Spacer(Modifier.width(10.dp))
        Bone(Modifier.weight(1f).height(13.dp))
        Spacer(Modifier.width(24.dp))
        Bone(Modifier.width(44.dp).height(11.dp))
    }
}

/** [count] list rows, each fading a little more, so the list reads as "more to come". */
@Composable
fun SkeletonList(count: Int = 5, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        repeat(count) { i -> SkeletonRow(Modifier.padding(vertical = 2.dp).then(Modifier.alphaOf(1f - i * 0.12f))) }
    }
}

/** An event row in a glass card (alerts, history). */
@Composable
fun SkeletonEvents(count: Int = 5) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(count) { i ->
            GlassCard(Modifier.fillMaxWidth().alphaOf(1f - i * 0.14f), padding = PaddingValues(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Bone(Modifier.size(40.dp), CircleShape)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Bone(Modifier.fillMaxWidth(0.7f).height(14.dp))
                        Bone(Modifier.fillMaxWidth(0.4f).height(11.dp))
                    }
                }
            }
        }
    }
}

/** Two tiles side by side, each with a label, a big figure and a bar (overview, hardware). */
@Composable
fun SkeletonTiles(rows: Int = 2) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(2) {
                    GlassCard(Modifier.weight(1f), padding = PaddingValues(18.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Bone(Modifier.fillMaxWidth(0.45f).height(12.dp))
                            Bone(Modifier.fillMaxWidth(0.7f).height(36.dp), RoundedCornerShape(10.dp))
                            Bone(Modifier.fillMaxWidth().height(8.dp), RoundedCornerShape(50))
                            Bone(Modifier.fillMaxWidth(0.5f).height(22.dp), RoundedCornerShape(50))
                        }
                    }
                }
            }
        }
    }
}

/** Lines of monospaced log text. */
@Composable
fun SkeletonCode(lines: Int = 6) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.code).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        val w = listOf(0.9f, 0.65f, 0.8f, 0.45f, 0.75f, 0.55f, 0.85f)
        repeat(lines) { Bone(Modifier.fillMaxWidth(w[it % w.size]).height(10.dp), RoundedCornerShape(3.dp)) }
    }
}

/** A small inline placeholder for a single value (a header subtitle, a figure). */
@Composable
fun SkeletonText(width: Dp = 120.dp, height: Dp = 12.dp) = Bone(Modifier.width(width).height(height), RoundedCornerShape(height / 2))

private fun Modifier.alphaOf(a: Float) = this.then(Modifier.alpha(a.coerceIn(0.2f, 1f)))

// =====================================================================================
//  The snapping logo: the hand winds up, snaps, and the three sparks burst out of
//  the fingertips, then settle back where the logo draws them.
// =====================================================================================

private val HAND = listOf(
    "M198.7 152.9 L236.4 130.3 A5.8 5.8 0 0 0 231.3 119.6 L190.8 146.2 Q188.9 147.6 187.2 146 L178.8 137.6 Q174 133.6 169.4 138.6 Q167.4 142 169.6 145.4 L188.9 166.9 L163.4 194.8 L224.6 163.2 Q229.4 160.6 228.3 155.4 Q226.4 150.8 221.6 152.6 L219.4 153.6",
)
private const val THUMB = "M212.2 144.2 Q222 144.6 221.8 150.6 Q221.4 155 216.5 156.8 L208 159.8"

/** The three spark lines, from their outer end to the end next to the fingers. */
private val SPARKS = listOf(
    Offset(178f, 124.2f) to Offset(188f, 127.8f),
    Offset(191.3f, 108.3f) to Offset(198.5f, 118.4f),
    Offset(215.5f, 104.9f) to Offset(209.9f, 115.6f),
)
private val SNAP_POINT = Offset(201f, 128f)     // where the sparks point to: the fingertips
private val WRIST = Offset(186f, 178f)          // the hand turns around here

private fun ease(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
private fun outBack(x: Float): Float { val t = x.coerceIn(0f, 1f) - 1; return 1 + t * t * (2.7f * t + 1.7f) }
private fun span(p: Float, a: Float, b: Float) = ((p - a) / (b - a)).coerceIn(0f, 1f)

/**
 * The Lezrag logo doing its finger snap.
 *
 * [loop] repeats the snap, with [pause] ms between snaps (a loading indicator, the chat orb).
 * Otherwise the logo rests and snaps once each time [snapKey] changes (a tap on it).
 */
@Composable
fun SnapLogo(
    modifier: Modifier = Modifier,
    color: Color = C.teal,
    loop: Boolean = true,
    pause: Long = 450,
    snapKey: Any? = null,
    stroke: Float = 5f,
) {
    val p = remember { Animatable(if (loop) 0f else 1f) }
    if (loop) LaunchedEffect(pause) {
        while (true) { p.snapTo(0f); p.animateTo(1f, tween(1250, easing = LinearEasing)); delay(pause) }
    } else LaunchedEffect(snapKey) {
        if (snapKey != null) { p.snapTo(0f); p.animateTo(1f, tween(1250, easing = LinearEasing)) }
        else if (p.value < 1f) p.animateTo(1f, tween(((1 - p.value) * 1250).toInt(), easing = LinearEasing))   // was looping: finish the snap
    }
    val hand = remember { HAND.map { PathParser().parsePathString(it).toPath() } }
    val thumb = remember { PathParser().parsePathString(THUMB).toPath() }

    Canvas(modifier) {
        val k = p.value
        // wind up (0 → .28), snap (.28 → .36), settle with a little wobble (.36 → .7)
        val rot = when {
            k < 0.28f -> -11f * ease(k / 0.28f)
            k < 0.36f -> -11f + 18f * ease(span(k, 0.28f, 0.36f))
            else -> 7f * (1 - outBack(span(k, 0.36f, 0.7f)))
        }
        val sc = when {
            k < 0.28f -> 1f - 0.06f * ease(k / 0.28f)
            k < 0.36f -> 0.94f + 0.14f * ease(span(k, 0.28f, 0.36f))
            else -> 1f + 0.08f * (1 - ease(span(k, 0.36f, 0.62f)))
        }
        // the middle finger presses into the thumb, then slips off it at the snap
        val press = if (k < 0.32f) ease(k / 0.28f) else 1 - ease(span(k, 0.32f, 0.42f))
        val s = size.minDimension / 104f
        val st = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)

        translate((size.width - 104f * s) / 2, (size.height - 104f * s) / 2) {
            scale(s, s, pivot = Offset.Zero) {
                translate(-149f, -98f) {
                    // the snap flash: a ring growing out of the fingertips
                    val f = span(k, 0.33f, 0.62f)
                    if (f in 0.001f..0.999f) {
                        drawCircle(color.copy(alpha = 0.55f * (1 - f)), radius = 4f + 20f * ease(f), center = SNAP_POINT,
                            style = Stroke(2.2f * (1 - f) + 0.6f))
                    }
                    rotate(rot, pivot = WRIST) {
                        scale(sc, sc, pivot = WRIST) {
                            hand.forEach { drawPath(it, color, style = st) }
                            translate(-2.2f * press, 1.6f * press) { drawPath(thumb, color, style = st) }
                        }
                    }
                    // sparks: pulled in during the wind-up, burst out at the snap, back in place at the end
                    SPARKS.forEach { (outer, inner) ->
                        val dx = outer.x - inner.x; val dy = outer.y - inner.y
                        val len = hypot(dx, dy); val ux = dx / len; val uy = dy / len
                        var a: Float; var from: Float; var to: Float      // distances from the inner end, outward
                        when {
                            k < 0.28f -> { val r = 1 - ease(k / 0.28f); a = r; from = 0f; to = len * r }
                            k < 0.34f -> { a = 0f; from = 0f; to = 0f }
                            k < 0.72f -> {
                                val q = span(k, 0.34f, 0.72f)
                                val fly = sin(PI.toFloat() * q) * 7f      // shoots out, then comes back
                                a = 1f; from = fly * 0.9f; to = len * outBack(q) + fly
                            }
                            else -> { a = 1f; from = 0f; to = len }
                        }
                        if (a > 0.01f && to - from > 0.3f) drawLine(color.copy(alpha = color.alpha * a),
                            Offset(inner.x + ux * from, inner.y + uy * from), Offset(inner.x + ux * to, inner.y + uy * to),
                            strokeWidth = stroke, cap = StrokeCap.Round)
                    }
                }
            }
        }
    }
}

/** A full loader: the snapping logo with a line under it, centred in the space it is given. */
@Composable
fun LezragLoader(text: String? = null, modifier: Modifier = Modifier, size: Dp = 72.dp) {
    val glow by rememberInfiniteTransition(label = "ld").animateFloat(0.35f, 0.8f,
        infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "a")
    Column(modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SnapLogo(Modifier.size(size).glow(C.teal, size / 3))
        if (text != null) {
            Spacer(Modifier.height(10.dp))
            T(text, 14, C.sub.copy(alpha = glow))
        }
    }
}

/** The loader filling a whole block (a home section, a screen body). */
@Composable
fun LezragLoaderFill(text: String? = null, size: Dp = 72.dp) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LezragLoader(text, size = size) }
}
