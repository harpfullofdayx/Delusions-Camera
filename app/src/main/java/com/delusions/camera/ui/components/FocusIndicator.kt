package com.delusions.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.delusions.camera.ui.theme.CameraTokens
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.delusions.camera.ui.theme.CameraTokens
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.roundToInt

/** Screen-only AF/AE target. Coordinates are local PreviewView pixels. */
@Composable
fun FocusIndicator(
    point: Offset?,
    focusLocked: Boolean,
    exposureLocked: Boolean,
    modifier: Modifier = Modifier
) {
    if (point == null) return
    val diameter = with(LocalDensity.current) { CameraTokens.Control.focusReticleDiameter.toPx() }
    Box(
        modifier = modifier
            .offset { IntOffset((point.x - diameter / 2f).roundToInt(), (point.y - diameter / 2f).roundToInt()) }
            .size(CameraTokens.Control.focusReticleDiameter)
    ) {
        Canvas(Modifier.size(CameraTokens.Control.focusReticleDiameter)) {
            val color = CameraTokens.Palette.primary
            val stroke = CameraTokens.Space.xxs.toPx() * 0.8f
            val inset = CameraTokens.Space.xs.toPx() - CameraTokens.Space.xxs.toPx() * 0.5f
            val corner = CameraTokens.Space.md.toPx()
            val left = inset
            val top = inset
            val right = size.width - inset
            val bottom = size.height - inset
            // Four optical corner marks leave the center open for the subject.
            drawLine(color, Offset(left, top), Offset(left + corner, top), stroke)
            drawLine(color, Offset(left, top), Offset(left, top + corner), stroke)
            drawLine(color, Offset(right - corner, top), Offset(right, top), stroke)
            drawLine(color, Offset(right, top), Offset(right, top + corner), stroke)
            drawLine(color, Offset(left, bottom - corner), Offset(left, bottom), stroke)
            drawLine(color, Offset(left, bottom), Offset(left + corner, bottom), stroke)
            drawLine(color, Offset(right - corner, bottom), Offset(right, bottom), stroke)
            drawLine(color, Offset(right, bottom - corner), Offset(right, bottom), stroke)
            drawCircle(color, CameraTokens.Space.xxs.toPx(), Offset(size.width / 2f, size.height / 2f))
        }
    }
}
