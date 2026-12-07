package com.mel.jarvis.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Graphite control-room palette: dark grey panels, hairline borders, one teal accent. */
object C {
    val bgTop = Color(0xFF26282C)
    val bgBottom = Color(0xFF17181B)
    val teal = Color(0xFF22E0BF)
    val tealDeep = Color(0xFF17B89C)
    val tealDim = Color(0xFF1B3A36)
    val red = Color(0xFFF0625F)
    val amber = Color(0xFFE8C24A)
    val blue = Color(0xFF3D9DF2)
    val purple = Color(0xFFA98BF5)
    val text = Color(0xFFE8EAED)
    val sub = Color(0xFF8B9098)
    val glass = Color(0xFF222428)          // panel fill
    val glassStrong = Color(0xFF2B2D32)
    val stroke = Color(0x17FFFFFF)         // hairline border
    val code = Color(0xFF141518)
    val ink = Color(0xFF0E1012)
    val track = Color(0xFF2E3035)          // empty part of bars
}

val Mono = FontFamily.Monospace

fun Modifier.screenBackground() = background(Brush.verticalGradient(listOf(C.bgTop, C.bgBottom)))

fun Modifier.glass(shape: Shape = RoundedCornerShape(16.dp), border: Color = C.stroke, fill: Color = C.glass) =
    clip(shape).background(fill).border(BorderStroke(1.dp, border), shape)

/** Glow strength across the app: the owner asked for less (1 = the old, brighter look). */
const val GLOW = 0.15f

/** A soft halo around a rounded card, drawn outside it only (no shadow showing through the glass). */
fun Modifier.edgeGlow(color: Color, corner: Dp, spread: Dp = 14.dp) = drawBehind {
    val steps = 7
    for (i in steps downTo 1) {
        val g = spread.toPx() * i / steps
        drawRoundRect(
            color.copy(alpha = 0.05f * GLOW * (steps - i + 1) / steps),
            topLeft = androidx.compose.ui.geometry.Offset(-g, -g),
            size = androidx.compose.ui.geometry.Size(size.width + 2 * g, size.height + 2 * g),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx() + g),
            style = androidx.compose.ui.graphics.drawscope.Stroke(spread.toPx() / steps + 1f),
        )
    }
}

fun Modifier.glow(color: Color, radius: Dp = 18.dp) = drawBehind {
    val r = size.minDimension / 2 + radius.toPx() * 0.6f
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.35f * GLOW), Color.Transparent), radius = r), radius = r)
}

/** The bright spot on the round orbs (was almost white; softer now). */
val OrbHighlight = Color(0xFF5FD9C4)

@Composable
fun T(
    text: String, size: Int = 16, color: Color = C.text, weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier, align: TextAlign? = null, mono: Boolean = false, maxLines: Int = Int.MAX_VALUE,
    lineHeight: Int = 0,
) = Text(
    text, modifier = modifier, color = color, maxLines = maxLines, textAlign = align,
    style = TextStyle(
        fontSize = size.sp, fontWeight = weight, fontFamily = if (mono) Mono else FontFamily.Default,
        lineHeight = if (lineHeight > 0) lineHeight.sp else (size * 1.45).sp,
    ),
)

@Composable
fun GlassCard(
    modifier: Modifier = Modifier, border: Color = C.stroke, fill: Color = C.glass,
    padding: PaddingValues = PaddingValues(20.dp), onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .then(if (border != C.stroke) Modifier.edgeGlow(border, 16.dp) else Modifier)
            .glass(shape, border, fill)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding)
    ) { content() }
}

@Composable
fun CircleButton(
    icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 60.dp,
    tint: Color = C.text, fill: Color = C.glass, border: Color = C.stroke,
) {
    Box(
        modifier.size(size).clip(CircleShape).background(fill).border(1.dp, border, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.42f)) }
}

@Composable
fun Pill(text: String, color: Color = C.teal, modifier: Modifier = Modifier, dot: Boolean = false, size: Int = 14) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(8.dp))
        }
        T(text, size, color)
    }
}

@Composable
fun Dot(color: Color, size: Dp = 10.dp) =
    Box(Modifier.size(size).glow(color, 6.dp).clip(CircleShape).background(color))

@Composable
fun PrimaryButton(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(
        modifier.height(62.dp).shadow(2.dp, RoundedCornerShape(50), ambientColor = C.teal, spotColor = C.teal)
            .clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(listOf(Color(0xFF5FF0D6), C.tealDeep)))
            .clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = C.ink, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
        }
        T(text, 19, C.ink, FontWeight.Bold)
    }
}

@Composable
fun OutlineButton(text: String, color: Color, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.height(62.dp).clip(RoundedCornerShape(50)).background(C.glass)
            .border(1.5.dp, color.copy(alpha = 0.6f), RoundedCornerShape(50)).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
        }
        T(text, 19, color, FontWeight.Bold)
    }
}

/** Screen header: back on the right (RTL start), title in the middle, an icon on the left. */
@Composable
fun Header(title: String, subtitle: String, onBack: (() -> Unit)?, icon: ImageVector?, onIcon: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) CircleButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, onBack)
        else Spacer(Modifier.size(60.dp))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            T(subtitle, 15, C.sub)
            T(title, 24, C.text, FontWeight.Bold)
        }
        if (icon != null) CircleButton(icon, onIcon) else Spacer(Modifier.size(60.dp))
    }
}

/** Section heading: a small teal marker, the title, and an optional faint subtitle (as in control-room dashboards). */
@Composable
fun SectionTitle(text: String, subtitle: String? = null, modifier: Modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 10.dp)) =
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 3.dp, height = 14.dp).clip(RoundedCornerShape(2.dp)).background(LocalAccent.current))
        Spacer(Modifier.width(8.dp))
        T(text, 15, C.text, FontWeight.Bold)
        if (subtitle != null) { Spacer(Modifier.width(8.dp)); T(subtitle, 12, C.sub.copy(alpha = 0.6f), maxLines = 1) }
    }

/** The accent colour of the section being drawn (a home block can have its own; teal elsewhere). */
val LocalAccent = androidx.compose.runtime.staticCompositionLocalOf { Color(0xFF22E0BF) }

/** A small heading inside a card: teal marker and a quiet label. */
@Composable
fun CardLabel(text: String, modifier: Modifier = Modifier) =
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 3.dp, height = 12.dp).clip(RoundedCornerShape(2.dp)).background(LocalAccent.current))
        Spacer(Modifier.width(8.dp))
        T(text, 14, C.sub, FontWeight.Medium)
    }

@Composable
fun CodeBlock(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.code).padding(16.dp)) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
        ) {
            T(text, 13, Color(0xFFB8C9C6), mono = true, modifier = Modifier.fillMaxWidth(), lineHeight = 20)
        }
    }
}

fun statusColor(ok: Boolean?) = when (ok) { true -> C.teal; false -> C.red; null -> C.sub }
