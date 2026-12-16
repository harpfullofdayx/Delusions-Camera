package com.delusions.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delusions.camera.ui.theme.CameraTokens

@Composable
fun CameraControlDeck(
    onSwitchCamera: () -> Unit,
    shutter: @Composable () -> Unit,
    falseColorEnabled: Boolean,
    falseColorSupported: Boolean,
    onFalseColorToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            modifier = Modifier.size(48.dp).background(CameraTokens.Palette.surfaceRaised, CircleShape),
            onClick = onSwitchCamera
        ) {
            Icon(Icons.Default.FlipCameraAndroid, contentDescription = "Switch camera", tint = CameraTokens.Palette.primary)
        }
        Box(contentAlignment = Alignment.Center) { shutter() }
        Box(
            Modifier.size(48.dp).background(
                if (falseColorEnabled && falseColorSupported) CameraTokens.Palette.accent else CameraTokens.Palette.surfaceRaised,
                CircleShape
            ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "FC",
                color = if (!falseColorSupported) CameraTokens.Palette.secondary else if (falseColorEnabled) Color.Black else CameraTokens.Palette.primary,
                fontSize = 14.sp,
                modifier = Modifier
            )
            Box(Modifier.matchParentSize().background(Color.Transparent).then(
                if (falseColorSupported) Modifier.clickableCompat(onFalseColorToggle) else Modifier
            ))
        }
    }
}

private fun Modifier.clickableCompat(onClick: () -> Unit): Modifier =
    androidx.compose.foundation.clickable(onClick = onClick)
