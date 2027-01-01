package com.delusions.camera.state

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset

enum class FlashSetting(val imageCaptureMode: Int) {
    OFF(ImageCapture.FLASH_MODE_OFF),
    AUTO(ImageCapture.FLASH_MODE_AUTO),
    ON(ImageCapture.FLASH_MODE_ON),
    TORCH(ImageCapture.FLASH_MODE_OFF);

    fun next(): FlashSetting {
        val all = values()
        return all[(ordinal + 1) % all.size]
    }
}

/**
 * Camera State: which camera is used, what it can do, and its current basic settings.
 * Knows nothing about Looks or monitoring tools. (Named *SessionState* to avoid a clash with
 * androidx.camera.core.CameraState.)
 */
@Stable
class CameraSessionState {
    var lens by mutableIntStateOf(CameraSelector.LENS_FACING_BACK)

    // Capabilities of the currently bound camera, filled in after binding.
    var hasFlash by mutableStateOf(false)
    var minZoom by mutableFloatStateOf(1f)
    var maxZoom by mutableFloatStateOf(1f)

    // Current settings.
    var flash by mutableStateOf(FlashSetting.OFF)
    var zoomRatio by mutableFloatStateOf(1f)

    // Transient UI feedback.
    var focusTap by mutableStateOf<Offset?>(null)
    var status by mutableStateOf("PHOTO / READY")
}
