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
import com.delusions.camera.ui.theme.CameraTokens

/** Compact optical switch with a 48dp interactive target and no Material switch chrome. */
@Composable
fun OpticalToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.size(48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(width = 42.dp, height = 32.dp)) {
            val left = 2.dp.toPx()
            val top = 6.dp.toPx()
            val trackWidth = 38.dp.toPx()
            val trackHeight = 20.dp.toPx()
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
                radius = 7.dp.toPx(),
                center = Offset(
                    x = if (checked) left + trackWidth - 10.dp.toPx() else left + 10.dp.toPx(),
                    y = top + trackHeight / 2f
                )
            )
        }
    }
}
