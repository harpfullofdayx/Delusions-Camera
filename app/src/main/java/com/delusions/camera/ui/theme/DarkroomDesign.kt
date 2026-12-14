package com.delusions.camera.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared visual tokens for DELUSIONS UI/UX Revamp 4.0.
 * DARKROOM is intentionally restrained: near-black surfaces, paper-white active states,
 * quiet secondary text, and thin separators. Avoid decorative gradients and neon accents.
 */
object DarkroomPalette {
    val background = Color(0xFF080808)
    val surface = Color(0xFF151515)
    val raisedSurface = Color(0xFF1B1B1B)
    val primaryText = Color(0xFFF2F2F2)
    val secondaryText = Color(0xFF888888)
    val divider = Color(0xFF292929)
    val active = Color(0xFFF2F2F2)
    val onActive = Color(0xFF080808)
    val dimOverlay = Color(0x99000000)
}

object DarkroomSpacing {
    val pageGutter = 18.dp
    val compactGutter = 10.dp
    val hairline = 1.dp
    val gridGap = 2.dp
    val controlHeight = 42.dp
    val navigationHeight = 54.dp
    val panelRadius = 4.dp
}

object DarkroomType {
    val display = 23.sp
    val section = 13.sp
    val body = 12.sp
    val caption = 9.sp
    val tracking = 1.1.sp
}
