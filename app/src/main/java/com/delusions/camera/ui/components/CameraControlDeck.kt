package com.delusions.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.delusions.camera.ui.theme.CameraTokens

@Composable
fun CameraControlDeck(
    onSwitchCamera: () -> Unit,
    falseColorEnabled: Boolean,
    falseColorSupported: Boolean,
    onFalseColorToggle: () -> Unit,
    videoMode: Boolean,
    modeLocked: Boolean,
    onVideoModeToggle: () -> Unit,
    modifier: Modifier = Modifier,
    shutter: @Composable () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            modifier = Modifier.size(CameraTokens.Control.iconButton).background(CameraTokens.Palette.surfaceRaised, RoundedCornerShape(CameraTokens.Radius.panel)),
            onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSwitchCamera() }
        ) {
            Icon(Icons.Default.FlipCameraAndroid, contentDescription = "Switch camera", tint = CameraTokens.Palette.primary)
        }
        Box(contentAlignment = Alignment.Center) { shutter() }
        Row(horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(CameraTokens.Control.iconButton).background(
                    if (falseColorEnabled && falseColorSupported) CameraTokens.Palette.accent else CameraTokens.Palette.surfaceRaised,
                    CircleShape
                ).semantics { contentDescription = "False color monitor"; role = Role.Button }
                    .clickable(enabled = falseColorSupported, role = Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onFalseColorToggle() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "FC",
                    color = if (!falseColorSupported) CameraTokens.Palette.secondary else if (falseColorEnabled) CameraTokens.Palette.darkAccentContent else CameraTokens.Palette.primary,
                    fontSize = CameraTokens.Type.telemetry
                )
            }
            Box(
                Modifier.size(CameraTokens.Control.iconButton)
                    .background(if (videoMode) CameraTokens.Palette.accent else CameraTokens.Palette.surfaceRaised, CircleShape)
                    .semantics { contentDescription = if (videoMode) "Switch to photo mode" else "Switch to video mode"; role = Role.Button }
                    .clickable(enabled = !modeLocked, role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onVideoModeToggle()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (videoMode) Icons.Default.PhotoCamera else Icons.Default.Videocam,
                    contentDescription = null,
                    tint = if (videoMode) CameraTokens.Palette.darkAccentContent else CameraTokens.Palette.primary
                )
            }
        }
    }
}
