package com.delusions.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.delusions.camera.ui.theme.CameraTokens

/** Compact optical switch with a 48dp interactive target and no Material switch chrome. */
@Composable
fun OpticalToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = modifier.size(CameraTokens.Control.minimumTouchTarget)
            .toggleable(value = checked, role = Role.Switch, onValueChange = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onCheckedChange(it) }),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(width = CameraTokens.Control.toggleWidth, height = CameraTokens.Control.toggleHeight)) {
            val left = CameraTokens.Space.xs.toPx()
            val top = CameraTokens.Space.xs.toPx()
            val trackWidth = CameraTokens.Control.toggleTrackWidth.toPx()
            val trackHeight = CameraTokens.Control.toggleTrackHeight.toPx()
            drawRoundRect(
                color = if (checked) CameraTokens.Palette.accent else CameraTokens.Palette.surfaceRaised,
                topLeft = Offset(left, top),
                size = Size(trackWidth, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f)
            )
            drawRoundRect(
                color = CameraTokens.Palette.hairline,
                topLeft = Offset(left, top),
                size = Size(trackWidth, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f),
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(
                color = if (checked) CameraTokens.Palette.darkAccentContent else CameraTokens.Palette.primary,
                radius = CameraTokens.Control.toggleKnobRadius.toPx(),
                center = Offset(
                    x = if (checked) left + trackWidth - CameraTokens.Space.sm.toPx() else left + CameraTokens.Control.toggleKnobRadius.toPx(),
                    y = top + trackHeight / 2f
                )
            )
        }
    }
}
