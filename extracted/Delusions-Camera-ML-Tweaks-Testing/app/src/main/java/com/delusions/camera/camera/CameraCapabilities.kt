package com.delusions.camera.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.CameraSelector
import java.util.Locale

data class LensOption(
    val cameraId: String,
    val label: String,
    val multiplier: String,
    val facing: Int,
    val focalLengthMm: Float?,
    val physicalCameraId: String? = null,
    val physicalCameraIds: List<String> = emptyList()
)

object CameraCapabilities {
    fun discoverLenses(context: Context): List<LensOption> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val discovered = mutableListOf<LensOption>()

        manager.cameraIdList.forEach { cameraId ->
            val characteristics = try {
                manager.getCameraCharacteristics(cameraId)
            } catch (_: Exception) {
                return@forEach
            }
            val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
                ?: return@forEach
            val focalLengths = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            val primaryFocal = focalLengths?.minOrNull()
            val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { characteristics.physicalCameraIds.sorted() }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            discovered += LensOption(
                cameraId = cameraId,
                label = if (facing == CameraCharacteristics.LENS_FACING_FRONT) "FRONT" else "MAIN",
                multiplier = primaryFocal?.let { String.format(Locale.US, "%.1f mm", it) } ?: "AUTO",
                facing = facing,
                focalLengthMm = primaryFocal,
                physicalCameraId = null,
                physicalCameraIds = physicalIds
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                physicalIds.forEachIndexed { index, physicalId ->
                    val physical = runCatching {
                        manager.getCameraCharacteristics(physicalId)
                    }.getOrNull() ?: return@forEachIndexed
                    val physicalFacing = physical.get(CameraCharacteristics.LENS_FACING) ?: facing
                    val physicalFocal = physical.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()
                    discovered += LensOption(
                        cameraId = cameraId,
                        label = if (physicalFacing == CameraCharacteristics.LENS_FACING_FRONT) "FRONT ${index + 1}" else "MODULE ${index + 1}",
                        multiplier = physicalFocal?.let { String.format(Locale.US, "%.1f mm", it) } ?: "PHYSICAL",
                        facing = physicalFacing,
                        focalLengthMm = physicalFocal,
                        physicalCameraId = physicalId,
                        physicalCameraIds = physicalIds
                    )
                }
            }
        }

        return discovered
            .distinctBy { Triple(it.cameraId, it.physicalCameraId, it.facing) }
            .sortedWith(
                compareBy<LensOption> { if (it.facing == CameraCharacteristics.LENS_FACING_BACK) 0 else 1 }
                    .thenBy { it.focalLengthMm ?: Float.MAX_VALUE }
                    .thenBy { it.physicalCameraId ?: "" }
            )
    }

    fun discoverJpegResolutions(context: Context, lens: LensOption?): List<String> {
        if (lens == null) return emptyList()
        return runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val characteristics = if (lens.physicalCameraId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                manager.getCameraCharacteristics(lens.physicalCameraId)
            } else {
                manager.getCameraCharacteristics(lens.cameraId)
            }
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            map?.getOutputSizes(ImageFormat.JPEG)
                ?.map { size -> "${size.width}×${size.height}" }
                ?.distinct()
                ?.sortedByDescending { value ->
                    val parts = value.split("×")
                    parts[0].toLong() * parts[1].toLong()
                }
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    fun resolutionPreferenceKey(lens: LensOption?): String =
        "resolution_${lens?.cameraId ?: "auto"}_${lens?.physicalCameraId ?: "logical"}"

    fun cameraSelectorForId(cameraId: String): CameraSelector =
        CameraSelector.Builder().addCameraFilter { cameraInfos ->
            cameraInfos.filter { info ->
                try { Camera2CameraInfo.from(info).cameraId == cameraId } catch (_: Exception) { false }
            }
        }.build()
}
