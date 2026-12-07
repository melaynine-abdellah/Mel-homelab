package com.mel.jarvis.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp

/** لزرگ (Lezrag) logo, a snapping hand, as an icon (the same drawing as res/drawable/ic_mark.xml). */
private val LOGO_PATHS = listOf(
    "M178 124.2 L188 127.8",
    "M191.3 108.3 L198.5 118.4",
    "M215.5 104.9 L209.9 115.6",
    "M198.7 152.9 L236.4 130.3 A5.8 5.8 0 0 0 231.3 119.6 L190.8 146.2 Q188.9 147.6 187.2 146 L178.8 137.6 Q174 133.6 169.4 138.6 Q167.4 142 169.6 145.4 L188.9 166.9 L163.4 194.8 L224.6 163.2 Q229.4 160.6 228.3 155.4 Q226.4 150.8 221.6 152.6 L219.4 153.6",
    "M212.2 144.2 Q222 144.6 221.8 150.6 Q221.4 155 216.5 156.8 L208 159.8"
)

val LezragIcon: ImageVector by lazy {
    ImageVector.Builder("lezrag", 24.dp, 24.dp, 104f, 104f).apply {
        group(translationX = -149f, translationY = -98f) {
            LOGO_PATHS.forEach {
                addPath(pathData = addPathNodes(it), stroke = SolidColor(Color.White), strokeLineWidth = 5f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
        }
    }.build()
}
