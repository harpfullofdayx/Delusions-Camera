package com.delusions.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.hapticfeedback.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.delusions.camera.look.Look
import com.delusions.camera.ui.theme.CameraTokens

/**
 * Drag-driven effect dial. Each crossed detent selects one Look and emits a light haptic tick.
 * It intentionally avoids a long horizontal chip strip.
 */
@Composable
fun QuickLookDial(
    looks: List<Look>,
    selected: Look,
    onSelect: (Look) -> Unit,
    modifier: Modifier = Modifier
) {
    if (looks.isEmpty()) return

    val haptics = LocalHapticFeedback.current
    val currentIndex = looks.indexOf(selected).coerceAtLeast(0)
    val latestIndex by rememberUpdatedState(currentIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val stepPx = with(LocalDensity.current) { 28.dp.toPx() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CameraTokens.Palette.surface, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                looks[currentIndex].label.uppercase(),
                color = CameraTokens.Palette.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.2.sp
            )
            Text(
                "  ${currentIndex + 1}/${looks.size}",
                color = CameraTokens.Palette.secondary,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Canvas(
            Modifier.fillMaxWidth().height(32.dp)
                .pointerInput(looks) {
                    var activeIndex = latestIndex
                    var accumulated = 0f
                    detectDragGestures(
                        onDragStart = {
                            activeIndex = latestIndex
                            accumulated = 0f
                        }
                    ) { change, dragAmount ->
                        accumulated += dragAmount.x
                        val detents = (accumulated / stepPx).toInt()
                        if (detents != 0) {
                            val nextIndex = (activeIndex - detents).coerceIn(0, looks.lastIndex)
                            accumulated -= detents * stepPx
                            if (nextIndex != activeIndex) {
                                activeIndex = nextIndex
                                latestOnSelect(looks[activeIndex])
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else {
                                accumulated = 0f
                            }
                        }
                        change.consume()
                    }
                }
        ) {
            val centerX = size.width / 2f
            val centerY = size.height / 2f
            val spacing = 12.dp.toPx()
            for (index in -10..10) {
                val major = index == 0 || index % 5 == 0
                val halfHeight = when {
                    index == 0 -> 13.dp.toPx()
                    major -> 8.dp.toPx()
                    else -> 4.dp.toPx()
                }
                val x = centerX + index * spacing
                drawLine(
                    color = if (index == 0) CameraTokens.Palette.accent else CameraTokens.Palette.secondary,
                    start = Offset(x, centerY - halfHeight),
                    end = Offset(x, centerY + halfHeight),
                    strokeWidth = if (index == 0) 2.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
