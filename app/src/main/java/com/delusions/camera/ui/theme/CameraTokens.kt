package com.delusions.camera.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Single source of truth for the DELUSIONS optical-hardware interface.
 * Screen composables should use these tokens instead of local visual constants.
 */
object CameraTokens {
    object Palette {
        val black = Color(0xFF050505)
        val pureBlack = Color(0xFF000000)
        val surface = Color(0xFF111111)
        val surfaceRaised = Color(0xFF191919)
        val hudSurface = Color(0xD90E0E0E)
        val primary = Color(0xFFECECEC)
        val secondary = Color(0xFF6E6E73)
        val hairline = Color.White.copy(alpha = 0.14f)
        val accent = Color(0xFFECECEC)
        val darkAccentContent = Color(0xFF080808)
        val scrim = Color(0xB3050505)
        val danger = Color(0xFFECECEC)
        val warning = Color(0xFFECECEC)
        val performance = Color(0xFF6E6E73)
    }

    object Space {
        val zero: Dp = 0.dp
        val xxs: Dp = 2.dp
        val xs: Dp = 4.dp
        val sm: Dp = 8.dp
        val md: Dp = 12.dp
        val lg: Dp = 16.dp
        val xl: Dp = 24.dp
        val xxl: Dp = 32.dp
        val pageGutter: Dp = 16.dp
        val compactGutter: Dp = 8.dp
        val hairline: Dp = 1.dp
        val gridGap: Dp = 2.dp
        val controlInset: Dp = 8.dp
    }

    object Type {
        val hudPrimary: TextUnit = 13.sp
        val telemetry: TextUnit = 11.sp
        val section: TextUnit = 10.sp
        val micro: TextUnit = 9.sp
        val primaryTracking: TextUnit = 1.2.sp
        val telemetryTracking: TextUnit = 0.5.sp
        val sectionTracking: TextUnit = 1.8.sp
    }

    object Radius {
        val indicator: Dp = 2.dp
        val panel: Dp = 6.dp
        val preview: Dp = 8.dp
        val capsule: Dp = 2.dp
    }

    object Control {
        val minimumTouchTarget: Dp = 48.dp
        val shutterDiameter: Dp = 76.dp
        val compactShutterDiameter: Dp = 72.dp
        val focusReticleDiameter: Dp = 64.dp
        val toolDockHeight: Dp = 64.dp
        val headerHeight: Dp = 40.dp
        val iconVisual: Dp = 20.dp
        val iconButton: Dp = 48.dp
        val toggleWidth: Dp = 40.dp
        val toggleHeight: Dp = 32.dp
        val toggleTrackWidth: Dp = 32.dp
        val toggleTrackHeight: Dp = 24.dp
        val toggleKnobRadius: Dp = 8.dp
        val gridSwatch: Dp = 24.dp
        val colorSwatchInactive: Dp = 20.dp
        val colorRangeMarkActive: Dp = 16.dp
        val colorRangeMarkInactive: Dp = 4.dp
        val colorRangeMarkHeight: Dp = 2.dp
        val sheetHandleWidth: Dp = 32.dp
        val viewfinderMaxWidth: Dp = 900.dp
        val sheetMaxWidth: Dp = 760.dp
        val toolDockMaxWidth: Dp = 620.dp
        val compactHeightBreakpoint: Dp = 620.dp
        val veryCompactHeightBreakpoint: Dp = 500.dp
        val wideScreenBreakpoint: Dp = 600.dp
        val profileCardWidth: Dp = 148.dp
        val bottomDeckFraction = 0.33f
    }
}
