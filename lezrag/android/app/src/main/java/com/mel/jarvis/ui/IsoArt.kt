package com.mel.jarvis.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.min

/** One block on the isometric platform, in grid units (platform is 10 x 10). */
data class IsoBlock(
    val x: Float, val y: Float, val w: Float, val d: Float, val h: Float,
    val color: Color = C.teal, val slots: Int = 0, val vents: Boolean = false,
)

/** Where each container's block sits; index 0 is the tall host tower. */
val HOME_LAYOUT = listOf(
    IsoBlock(2.6f, 1.6f, 3.0f, 3.0f, 7.2f, vents = true),     // host
    IsoBlock(6.2f, 3.4f, 3.0f, 3.0f, 3.6f, slots = 4),        // container slots follow
    IsoBlock(0.6f, 5.4f, 2.6f, 2.0f, 1.3f, slots = 1),
    IsoBlock(4.0f, 6.4f, 2.2f, 2.2f, 1.0f, slots = 1),
    IsoBlock(4.0f, 6.4f, 2.2f, 2.2f, 0.9f),                   // stacked: z handled below
    IsoBlock(7.0f, 7.3f, 1.8f, 1.6f, 0.9f, slots = 1),
)

class Iso(val cx: Float, val cy: Float, val u: Float) {
    fun p(x: Float, y: Float, z: Float) = Offset(cx + (x - y) * 0.866f * u, cy + (x + y) * 0.5f * u - z * u)
}

private fun DrawScope.face(pts: List<Offset>, brush: Brush, edge: Color) {
    val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
    drawPath(path, brush)
    drawPath(path, edge, style = Stroke(1.2f))
}

/**
 * Isometric server cluster. Returns nothing; [dots] receives the screen position of each
 * block's status light so the caller can draw chips and leader lines to it.
 */
@Composable
fun IsoServer(
    modifier: Modifier, blocks: List<IsoBlock>, stackedIndex: Int = 4, scale: Float = 1f,
    centerY: Float = 0.22f,
) {
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0.55f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "p",
    )
    Canvas(modifier) {
        val iso = isoFor(size.width, size.height, scale, centerY)
        // halo
        drawCircle(
            Brush.radialGradient(listOf(C.teal.copy(alpha = 0.18f * GLOW), Color.Transparent), iso.p(5f, 5f, 0f), size.width * 0.6f),
            size.width * 0.6f, iso.p(5f, 5f, 0f),
        )
        // platform
        box(iso, IsoBlock(0f, 0f, 10f, 10f, 0.5f), z0 = -0.5f, platform = true, pulse = pulse)
        blocks.withIndex().sortedBy { (_, b) -> b.x + b.y + b.w + b.d }.forEach { (i, b) ->
            box(iso, b, baseZ(blocks, i, stackedIndex), pulse = pulse)
        }
        isoDots(size.width, size.height, blocks, stackedIndex, scale, centerY).forEachIndexed { i, o ->
            val c = blocks[i].color
            drawCircle(c.copy(alpha = 0.25f * GLOW * pulse), 14f, o)
            drawCircle(Color.White, 7f, o)
            drawCircle(c, 7f, o, style = Stroke(3f))
        }
    }
}

fun isoFor(w: Float, h: Float, scale: Float, @Suppress("UNUSED_PARAMETER") centerY: Float): Iso {
    // the cluster spans 17.3 units across and ~15.4 units tall (tower top to platform tip)
    val u = min(w / 18.5f, h / 16.5f) * scale
    return Iso(w / 2f, h / 2f - 2.6f * u, u)
}

private fun baseZ(blocks: List<IsoBlock>, i: Int, stackedIndex: Int) =
    if (i == stackedIndex && blocks.size > 3) blocks[3].h + 0.15f else 0f

/** Screen position of each block's status light, for chips and leader lines. */
fun isoDots(w: Float, h: Float, blocks: List<IsoBlock>, stackedIndex: Int = 4, scale: Float = 1f, centerY: Float = 0.22f): List<Offset> {
    val iso = isoFor(w, h, scale, centerY)
    return blocks.mapIndexed { i, b -> iso.p(b.x + b.w * 0.5f, b.y + b.d * 0.5f, baseZ(blocks, i, stackedIndex) + b.h) }
}

private fun DrawScope.box(iso: Iso, b: IsoBlock, z0: Float = 0f, platform: Boolean = false, pulse: Float = 1f) {
    val x0 = b.x; val x1 = b.x + b.w; val y0 = b.y; val y1 = b.y + b.d; val z1 = z0 + b.h
    val alert = b.color == C.red
    val tint = if (alert) Color(0xFF5A2A2E) else Color(0xFF2C4A4B)
    val top = Brush.linearGradient(listOf(tint.copy(alpha = 1f).lighten(0.25f), tint), iso.p(x0, y0, z1), iso.p(x1, y1, z1))
    val left = Brush.verticalGradient(listOf(tint.darken(0.35f), tint.darken(0.6f)), iso.p(x0, y1, z1).y, iso.p(x1, y1, z0).y)
    val right = Brush.verticalGradient(listOf(tint.darken(0.15f), tint.darken(0.45f)), iso.p(x1, y0, z1).y, iso.p(x1, y1, z0).y)
    val edge = Color.White.copy(alpha = 0.10f)
    // face x = x1 (front-right), face y = y1 (front-left), top
    face(listOf(iso.p(x1, y0, z0), iso.p(x1, y1, z0), iso.p(x1, y1, z1), iso.p(x1, y0, z1)), right, edge)
    face(listOf(iso.p(x0, y1, z0), iso.p(x1, y1, z0), iso.p(x1, y1, z1), iso.p(x0, y1, z1)), left, edge)
    face(listOf(iso.p(x0, y0, z1), iso.p(x1, y0, z1), iso.p(x1, y1, z1), iso.p(x0, y1, z1)), top, edge)

    val glow = (if (alert) C.red else C.teal).copy(alpha = 0.3f * pulse)
    if (platform) {
        // glowing front edges of the platform
        drawLine(glow, iso.p(x0, y1, z0 + 0.25f), iso.p(x1, y1, z0 + 0.25f), 4f)
        drawLine(glow, iso.p(x1, y0, z0 + 0.25f), iso.p(x1, y1, z0 + 0.25f), 4f)
        drawLine(C.teal.copy(alpha = 0.25f * GLOW), iso.p(x0, y1, z0 + 0.25f), iso.p(x1, y1, z0 + 0.25f), 14f)
        drawLine(C.teal.copy(alpha = 0.25f * GLOW), iso.p(x1, y0, z0 + 0.25f), iso.p(x1, y1, z0 + 0.25f), 14f)
        return
    }
    // a light strip down the front-right face
    drawLine(glow, iso.p(x1, y0 + b.d * 0.3f, z0 + b.h * 0.12f), iso.p(x1, y0 + b.d * 0.3f, z1 - b.h * 0.12f), 4f)
    if (b.vents) {
        val n = 14
        for (i in 0 until n) {
            val z = z0 + b.h * (0.25f + 0.6f * i / n)
            drawLine(Color.Black.copy(alpha = 0.55f), iso.p(x0 + b.w * 0.2f, y1, z), iso.p(x0 + b.w * 0.75f, y1, z - 0.25f), 5f)
        }
        // top grille
        drawLine(glow.copy(alpha = 0.4f), iso.p(x0 + 0.6f, y0 + 1.1f, z1), iso.p(x1 - 0.6f, y0 + 1.1f, z1), 2f)
        drawLine(glow.copy(alpha = 0.4f), iso.p(x0 + 0.6f, y0 + 1.6f, z1), iso.p(x1 - 0.6f, y0 + 1.6f, z1), 2f)
    }
    for (s in 0 until b.slots) {
        val zt = z0 + b.h * (0.85f - s * (0.75f / b.slots.coerceAtLeast(1)))
        val zb = zt - b.h * 0.12f
        face(
            listOf(iso.p(x0 + 0.2f, y1, zb), iso.p(x1 - 0.3f, y1, zb), iso.p(x1 - 0.3f, y1, zt), iso.p(x0 + 0.2f, y1, zt)),
            Brush.linearGradient(listOf(Color(0xFF0E1A1C), Color(0xFF13262A))), Color.White.copy(alpha = 0.06f),
        )
        drawLine(glow, iso.p(x1 - 0.9f, y1, (zt + zb) / 2), iso.p(x1 - 0.5f, y1, (zt + zb) / 2 - 0.05f), 5f)
    }
}

private fun Color.darken(f: Float) = Color(red * (1 - f), green * (1 - f), blue * (1 - f), alpha)
private fun Color.lighten(f: Float) = Color(red + (1 - red) * f, green + (1 - green) * f, blue + (1 - blue) * f, alpha)

/** Dashed leader line from a chip to a block's light. */
fun DrawScope.leader(from: Offset, to: Offset, color: Color) =
    drawLine(color.copy(alpha = 0.6f), from, to, 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f)))
