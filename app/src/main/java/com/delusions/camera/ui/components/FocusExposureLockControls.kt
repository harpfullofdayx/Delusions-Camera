package com.delusions.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delusions.camera.ui.theme.CameraTokens

@Composable
fun FocusExposureLockControls(
    focusLocked: Boolean,
    exposureLocked: Boolean,
    enabled: Boolean,
    onFocusLock: () -> Unit,
    onExposureLock: () -> Unit,
    onCombinedLock: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LockChip("AF", focusLocked, enabled, onFocusLock)
        LockChip("AE", exposureLocked, enabled, onExposureLock)
        LockChip("AF + AE", focusLocked && exposureLocked, enabled, onCombinedLock)
    }
}

@Composable
private fun LockChip(label: String, active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text = if (active) "● $label" else label,
        color = when {
            !enabled -> CameraTokens.Palette.secondary.copy(alpha = 0.45f)
            active -> CameraTokens.Palette.accent
            else -> CameraTokens.Palette.primary
        },
        fontSize = 9.sp,
        letterSpacing = 0.6.sp,
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 42.dp)
            .background(CameraTokens.Palette.scrim, RoundedCornerShape(4.dp))
            .border(1.dp, if (active) CameraTokens.Palette.accent.copy(alpha = 0.7f) else CameraTokens.Palette.hairline, RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 7.dp)
    )
}
