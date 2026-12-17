package com.delusions.camera.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delusions.camera.ui.theme.CameraTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Screen-only composition guides. Kept in the same bounds as PreviewView so the
 * existing FIT_CENTER fit, tap-to-focus coordinates and saved-photo pipeline
 * are not changed by the UI refactor.
 */
@Composable
fun ViewfinderGuides(
    showGrid: Boolean,
    gridOpacity: Float,
    gridColor: Color,
    showCrosshair: Boolean,
    showHorizon: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var horizonRoll by remember { mutableFloatStateOf(0f) }
    var hasRotationSensor by remember { mutableStateOf(false) }

    DisposableEffect(showHorizon, active) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        hasRotationSensor = sensor != null
        var filteredRoll = 0f
        var lastSensorTimestamp = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val matrix = FloatArray(9)
                val orientation = FloatArray(3)
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                SensorManager.getOrientation(matrix, orientation)
                val targetRoll = orientation[2]
                if (lastSensorTimestamp == 0L) {
                    filteredRoll = targetRoll
                } else {
                    val deltaSeconds = ((event.timestamp - lastSensorTimestamp).coerceAtLeast(0L) / 1_000_000_000f)
                        .coerceIn(0f, 0.25f)
                    val pi = PI.toFloat()
                    val fullTurn = pi * 2f
                    var delta = targetRoll - filteredRoll
                    while (delta > pi) delta -= fullTurn
                    while (delta < -pi) delta += fullTurn
                    val smoothing = 1f - exp(-deltaSeconds / 0.12f)
                    filteredRoll += delta * smoothing
                }
                lastSensorTimestamp = event.timestamp
                horizonRoll = filteredRoll
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (showHorizon && active && sensor != null) {
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose { manager.unregisterListener(listener) }
    }

    Box(modifier = modifier) {
        if (active && (showGrid || showCrosshair || (showHorizon && hasRotationSensor))) {
            Canvas(Modifier.fillMaxSize()) {
                if (showGrid) {
                    val thirdW = size.width / 3f
                    val thirdH = size.height / 3f
                    val guide = gridColor.copy(alpha = gridOpacity.coerceIn(0f, 1f))
                    for (i in 1..2) {
                        drawLine(guide, Offset(thirdW * i, 0f), Offset(thirdW * i, size.height), strokeWidth = CameraTokens.Space.xxs.toPx() * 0.5f)
                        drawLine(guide, Offset(0f, thirdH * i), Offset(size.width, thirdH * i), strokeWidth = CameraTokens.Space.hairline.toPx())
                    }
                }
                val center = Offset(size.width / 2f, size.height / 2f)
                if (showCrosshair) {
                    val arm = CameraTokens.Space.md.toPx()
                    val crosshair = CameraTokens.Palette.primary.copy(alpha = 0.9f)
                    drawLine(crosshair, Offset(center.x - arm, center.y), Offset(center.x + arm, center.y), CameraTokens.Space.xxs.toPx())
                    drawLine(crosshair, Offset(center.x, center.y - arm), Offset(center.x, center.y + arm), CameraTokens.Space.xxs.toPx())
                    drawCircle(crosshair, CameraTokens.Space.xxs.toPx(), center)
                }
                if (showHorizon && hasRotationSensor) {
                    val dx = cos(horizonRoll) * size.width * 0.42f
                    val dy = sin(horizonRoll) * size.width * 0.42f
                    drawLine(CameraTokens.Palette.primary, Offset(center.x - dx, center.y + dy),
                        Offset(center.x + dx, center.y - dy), CameraTokens.Space.xxs.toPx())
                }
            }
        }
        if (active && showHorizon && !hasRotationSensor) {
            Text(
                "HORIZON SENSOR UNAVAILABLE",
                color = CameraTokens.Palette.primary,
                fontSize = CameraTokens.Type.micro,
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(CameraTokens.Space.sm)
                    .background(CameraTokens.Palette.scrim, RoundedCornerShape(CameraTokens.Radius.indicator))
                    .padding(CameraTokens.Space.xs)
            )
        }
    }
}
