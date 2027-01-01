package com.delusions.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import com.delusions.camera.ui.theme.CameraTokens

/**
 * Camera-grade horizontal control. The visual track is drawn once per frame;
 * input is mapped directly to the supplied range without Material Slider chrome.
 */
@Composable
fun OpticalSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val haptics = LocalHapticFeedback.current
    var lastMajorHapticTick by remember { mutableIntStateOf(-1) }
    val horizontalInsetPx = with(LocalDensity.current) { CameraTokens.Space.controlInset.toPx() }
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val clampedValue = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val fraction = ((clampedValue - valueRange.start) / span).coerceIn(0f, 1f)

    fun valueAt(x: Float, width: Float): Float {
        val inset = horizontalInsetPx
        val usable = (width - inset * 2f).coerceAtLeast(1f)
        val position = ((x - inset) / usable).coerceIn(0f, 1f)
        return valueRange.start + span * position
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(CameraTokens.Control.minimumTouchTarget)
            .sizeIn(minWidth = CameraTokens.Control.minimumTouchTarget, minHeight = CameraTokens.Control.minimumTouchTarget)
            .semantics {
                // Progress semantics expose the range without relying on a non-existent Compose Slider role.
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(clampedValue, valueRange)
                setProgress { requested ->
                    latestOnValueChange(requested.coerceIn(valueRange.start, valueRange.endInclusive))
                    true
                }
            }
            .pointerInput(valueRange.start, valueRange.endInclusive) {
                detectTapGestures { point ->
                    latestOnValueChange(valueAt(point.x, size.width.toFloat()))
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
            .pointerInput(valueRange.start, valueRange.endInclusive) {
                detectDragGestures(
                    onDragStart = { point ->
                        val initial = valueAt(point.x, size.width.toFloat())
                        latestOnValueChange(initial)
                        lastMajorHapticTick = (((initial - valueRange.start) / span) * 20f).toInt() / 5
                    }
                ) { change, _ ->
                    val nextValue = valueAt(change.position.x, size.width.toFloat())
                    latestOnValueChange(nextValue)
                    val tick = (((nextValue - valueRange.start) / span) * 20f).toInt() / 5
                    if (tick != lastMajorHapticTick) {
                        lastMajorHapticTick = tick
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    change.consume()
                }
            }
    ) {
        val left = CameraTokens.Space.sm.toPx()
        val right = size.width - left
        val y = size.height / 2f
        val trackWidth = (right - left).coerceAtLeast(1f)
        val activeX = left + trackWidth * fraction
        val tickCount = 20

        drawLine(
            color = CameraTokens.Palette.hairline,
            start = Offset(left, y),
            end = Offset(right, y),
            strokeWidth = CameraTokens.Space.xxs.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = CameraTokens.Palette.accent,
            start = Offset(left, y),
            end = Offset(activeX, y),
            strokeWidth = CameraTokens.Space.xxs.toPx(),
            cap = StrokeCap.Round
        )
        for (index in 0..tickCount) {
            val x = left + trackWidth * index / tickCount
            val major = index % 5 == 0
            val halfHeight = if (major) CameraTokens.Space.xs.toPx() else CameraTokens.Space.xxs.toPx()
            drawLine(
                color = CameraTokens.Palette.secondary,
                start = Offset(x, y - halfHeight),
                end = Offset(x, y + halfHeight),
                strokeWidth = CameraTokens.Space.xxs.toPx() * 0.5f
            )
        }
        drawCircle(
            color = CameraTokens.Palette.primary,
            radius = CameraTokens.Space.xs.toPx(),
            center = Offset(activeX, y)
        )
        drawCircle(
            color = CameraTokens.Palette.accent,
            radius = CameraTokens.Space.xxs.toPx(),
            center = Offset(activeX, y)
        )
    }
}
