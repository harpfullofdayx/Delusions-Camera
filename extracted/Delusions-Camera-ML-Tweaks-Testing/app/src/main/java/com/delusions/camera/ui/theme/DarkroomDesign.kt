package com.delusions.camera.ui.theme

import androidx.compose.ui.unit.dp

/**
 * Backwards-compatible names for screens that have not yet migrated to CameraTokens.
 * New UI code must reference CameraTokens directly.
 */
@Deprecated("Use CameraTokens.Palette")
object DarkroomPalette {
    val background = CameraTokens.Palette.black
    val surface = CameraTokens.Palette.surface
    val raisedSurface = CameraTokens.Palette.surfaceRaised
    val primaryText = CameraTokens.Palette.primary
    val secondaryText = CameraTokens.Palette.secondary
    val divider = CameraTokens.Palette.hairline
    val active = CameraTokens.Palette.accent
    val onActive = CameraTokens.Palette.darkAccentContent
    val dimOverlay = CameraTokens.Palette.scrim
}

@Deprecated("Use CameraTokens.Space")
object DarkroomSpacing {
    val pageGutter = CameraTokens.Space.pageGutter
    val compactGutter = CameraTokens.Space.compactGutter
    val hairline = CameraTokens.Space.hairline
    val gridGap = CameraTokens.Space.gridGap
    val controlHeight = 48.dp
    val navigationHeight = 56.dp
    val panelRadius = CameraTokens.Radius.indicator
}

@Deprecated("Use CameraTokens.Type")
object DarkroomType {
    val display = CameraTokens.Type.hudPrimary
    val section = CameraTokens.Type.section
    val body = CameraTokens.Type.telemetry
    val caption = CameraTokens.Type.micro
    val tracking = CameraTokens.Type.primaryTracking
}
