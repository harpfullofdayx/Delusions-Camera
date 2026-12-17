package com.delusions.camera.ui.screen

import com.delusions.camera.ui.theme.CameraTokens
import androidx.compose.foundation.text.BasicTextField
import com.delusions.camera.ui.components.OpticalToggle
import com.delusions.camera.ui.components.OpticalSlider
import com.delusions.camera.ui.components.OpticalTextButton
import com.delusions.camera.ui.components.ViewfinderGuides
import com.delusions.camera.ui.components.FocusIndicator
import com.delusions.camera.ui.components.CameraControlDeck
import androidx.compose.ui.geometry.Offset
import android.Manifest
import android.content.ContentValues
import android.graphics.Bitmap
import android.content.Context
import android.media.MediaActionSound
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import android.os.Looper
import android.view.ViewGroup
import android.util.Size
import android.graphics.ImageFormat
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.ZoomState
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Observer
import com.delusions.camera.ui.theme.DarkroomPalette
import com.delusions.camera.look.Look
import com.delusions.camera.look.LookCategory
import com.delusions.camera.look.ColorRange
import com.delusions.camera.look.ImageAdjustments
import com.delusions.camera.look.UserProfile
import com.delusions.camera.state.ProfileStore
import java.util.UUID
import com.delusions.camera.look.LookPhotoSaver
import com.delusions.camera.look.JpegPrivacy
import com.delusions.camera.look.MetadataOptions
import com.delusions.camera.diagnostics.DebugLog
import com.delusions.camera.diagnostics.DebugLevel
import com.delusions.camera.diagnostics.DebugEntry
import com.delusions.camera.diagnostics.ProfilingMode
import com.delusions.camera.diagnostics.ProfilingOptions
import android.content.ClipData
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import java.io.File
import java.util.concurrent.Executors
import com.delusions.camera.preview.PreviewEffects
import com.delusions.camera.camera.CameraCapabilities
import com.delusions.camera.camera.LensOption
import com.delusions.camera.state.CameraSessionState
import com.delusions.camera.state.FlashSetting
import com.delusions.camera.state.LookState
import com.delusions.camera.state.MonitorState
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.exp

private fun resolutionSizeForMode(option: String, sizes: List<String>): Size? {
    val parsed = sizes.mapNotNull { value ->
        val parts = value.split("×")
        if (parts.size != 2) null else {
            val w = parts[0].toIntOrNull(); val h = parts[1].toIntOrNull()
            if (w != null && h != null && w > 0 && h > 0) Size(w, h) else null
        }
    }.sortedByDescending { it.width.toLong() * it.height.toLong() }
    if (parsed.isEmpty()) return null
    if (option == "MAX" || option.startsWith("MAX ·")) return parsed.first()
    val dimensions = option.substringAfter("·", "").trim()
    if (dimensions.isBlank()) return null
    val parts = dimensions.split("×")
    if (parts.size != 2) return null
    val width = parts[0].toIntOrNull() ?: return null
    val height = parts[1].toIntOrNull() ?: return null
    return parsed.firstOrNull { it.width == width && it.height == height }
}

@OptIn(ExperimentalCamera2Interop::class)
@Composable
fun CameraScreen(
    cameraState: CameraSessionState,
    selectedCameraId: String?,
    selectedPhysicalCameraId: String?,
    selectedResolution: String,
    availableResolutionSizes: List<String>,
    showGrid: Boolean,
    gridOpacity: Float,
    gridColor: Color,
    showCrosshair: Boolean,
    showHorizon: Boolean,
    jpegQuality: Int,
    lookState: LookState,
    monitorState: MonitorState,
    adjustments: ImageAdjustments,
    captureFeedback: Boolean,
    onCaptureReady: (ImageCapture?) -> Unit,
    onPreviewSizeChanged: (Int, Int) -> Unit,
    onResolutionApplied: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var bindGeneration by remember { mutableIntStateOf(0) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundPreview by remember { mutableStateOf<Preview?>(null) }
    var boundImageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    // A PreviewView can leave composition when the user opens another screen.
    // Release only the use cases owned by this composable, not every CameraX use case.
    DisposableEffect(previewView) {
        onDispose {
            bindGeneration++
            val provider = boundProvider
            val preview = boundPreview
            val imageCapture = boundImageCapture
            if (provider != null && preview != null && imageCapture != null) {
                runCatching { provider.unbind(preview, imageCapture) }
            }
            boundProvider = null
            boundPreview = null
            boundImageCapture = null
            camera = null
            onCaptureReady(null)
        }
    }
    var focusLocked by remember { mutableStateOf(false) }
    var exposureLocked by remember { mutableStateOf(false) }
    var lastFocusOffset by remember { mutableStateOf<Offset?>(null) }

    fun applyMeteringLocks(lockAf: Boolean, lockAe: Boolean): Boolean {
        val cam = camera ?: return false
        val view = previewView ?: return false
        val offset = lastFocusOffset ?: return false
        if (!lockAf && !lockAe) {
            cam.cameraControl.cancelFocusAndMetering()
            return true
        }
        val point = view.meteringPointFactory.createPoint(offset.x, offset.y)
        val flags = (if (lockAf) FocusMeteringAction.FLAG_AF else 0) or
            (if (lockAe) FocusMeteringAction.FLAG_AE else 0)
        val action = FocusMeteringAction.Builder(point, flags).disableAutoCancel().build()
        if (!cam.cameraInfo.isFocusMeteringSupported(action)) return false
        cam.cameraControl.startFocusAndMetering(action)
        return true
    }

    // v0.1.1 layout fix kept: preview and overlays share one root Box that receives the caller's modifier.
    Box(
        modifier = modifier
            .clipToBounds()
            // Tap to focus + meter.
            .pointerInput(camera, previewView, focusLocked, exposureLocked) {
                detectTapGestures { offset ->
                    val cam = camera
                    val view = previewView
                    if (cam != null && view != null) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        lastFocusOffset = offset
                        cameraState.focusTap = offset
                        if (focusLocked || exposureLocked) {
                            runCatching { cam.cameraControl.cancelFocusAndMetering() }
                            focusLocked = false
                            exposureLocked = false
                        }
                        val point = view.meteringPointFactory.createPoint(offset.x, offset.y)
                        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                            .setAutoCancelDuration(4, TimeUnit.SECONDS).build()
                        if (cam.cameraInfo.isFocusMeteringSupported(action)) cam.cameraControl.startFocusAndMetering(action)
                    }
                }
            }
            // Pinch to zoom.
            .pointerInput(camera) {
                detectTransformGestures { _, _, zoomChange, _ ->
                    val cam = camera
                    val zoom = cam?.cameraInfo?.zoomState?.value
                    if (cam != null && zoom != null) {
                        val target = (zoom.zoomRatio * zoomChange).coerceIn(zoom.minZoomRatio, zoom.maxZoomRatio)
                        cam.cameraControl.setZoomRatio(target)
                    }
                }
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize().clipToBounds().background(CameraTokens.Palette.pureBlack, RoundedCornerShape(CameraTokens.Radius.indicator)),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    // COMPATIBLE (TextureView) is required: the preview RenderEffect does not work on a SurfaceView.
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                        if (view.width > 0 && view.height > 0) onPreviewSizeChanged(view.width, view.height)
                    }
                    previewView = this
                }
            }
        )

        AnimatedVisibility(
            visible = captureFeedback,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize().background(CameraTokens.Palette.primary.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
                Surface(color = CameraTokens.Palette.scrim.copy(alpha = 0.86f), shape = RoundedCornerShape(CameraTokens.Radius.panel)) {
                    Text("✓  SAVED TO GALLERY", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry, letterSpacing = CameraTokens.Type.telemetryTracking,
                        modifier = Modifier.padding(horizontal = CameraTokens.Space.lg, vertical = CameraTokens.Space.md))
                }
            }
        }

        ViewfinderGuides(
            showGrid = showGrid,
            gridOpacity = gridOpacity,
            gridColor = gridColor,
            showCrosshair = showCrosshair,
            showHorizon = showHorizon,
            active = true,
            modifier = Modifier.fillMaxSize()
        )
        // The viewfinder remains live while image processing runs in the background.
        if (monitorState.falseColor) {
            Text(
                "FALSE COLOR  ·  MONITOR ONLY  ·  NOT SAVED",
                color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry,
                modifier = Modifier.align(Alignment.TopStart).padding(CameraTokens.Space.sm)
                    .background(CameraTokens.Palette.scrim.copy(alpha = 0.8f), RoundedCornerShape(CameraTokens.Radius.panel)).padding(CameraTokens.Space.xs)
            )
        }

        FocusIndicator(
            point = if (focusLocked || exposureLocked) lastFocusOffset else cameraState.focusTap,
            focusLocked = focusLocked,
            exposureLocked = exposureLocked
        )
        if (cameraState.hasFlash) {
            IconButton(
                onClick = { cameraState.flash = cameraState.flash.next() },
                modifier = Modifier.align(Alignment.TopEnd).sizeIn(minWidth = CameraTokens.Control.minimumTouchTarget, minHeight = CameraTokens.Control.minimumTouchTarget)
            ) {
                Icon(
                    imageVector = when (cameraState.flash) {
                        FlashSetting.OFF -> Icons.Default.FlashOff
                        FlashSetting.AUTO -> Icons.Default.FlashAuto
                        FlashSetting.ON -> Icons.Default.FlashOn
                    },
                    contentDescription = "Flash",
                    tint = Color.White
                )
            }
        }

        if (cameraState.maxZoom > cameraState.minZoom) {
            Text(
                String.format(Locale.US, "%.1f×", cameraState.zoomRatio),
                color = Color.White, fontSize = CameraTokens.Type.telemetry,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = CameraTokens.Space.sm)
                    .background(CameraTokens.Palette.scrim, RoundedCornerShape(CameraTokens.Radius.preview))
                    .sizeIn(minWidth = CameraTokens.Control.minimumTouchTarget, minHeight = CameraTokens.Control.minimumTouchTarget)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        camera?.cameraControl?.setZoomRatio(1f.coerceIn(cameraState.minZoom, cameraState.maxZoom))
                    }
                    .padding(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.xs)
            )
        }
    }

    LaunchedEffect(camera) {
        focusLocked = false
        exposureLocked = false
        lastFocusOffset = null
        cameraState.focusTap = null
    }

    LaunchedEffect(cameraState.focusTap, focusLocked, exposureLocked) {
        if (cameraState.focusTap != null && !focusLocked && !exposureLocked) {
            delay(1200)
            if (!focusLocked && !exposureLocked) cameraState.focusTap = null
        }
    }

    DisposableEffect(camera) {
        val cam = camera
        if (cam == null) {
            onDispose { }
        } else {
            val zoomLiveData = cam.cameraInfo.zoomState
            val observer = Observer<ZoomState> { z ->
                cameraState.zoomRatio = z.zoomRatio
                cameraState.minZoom = z.minZoomRatio
                cameraState.maxZoom = z.maxZoomRatio
            }
            zoomLiveData.observe(lifecycleOwner, observer)
            onDispose {
                zoomLiveData.removeObserver(observer)
                runCatching { cam.cameraControl.cancelFocusAndMetering() }
            }
        }
    }

    // Preview-only effect (Look and/or False Color). If it cannot be applied, both are switched off
    // so the saved photo can never get a Look the preview is not showing.
    LaunchedEffect(previewView, lookState.look, monitorState.falseColor, adjustments) {
        val view = previewView ?: return@LaunchedEffect
        val ok = PreviewEffects.apply(view, lookState.look, monitorState.falseColor, adjustments)
        if (!ok) {
            DebugLog.error("PREVIEW", PreviewEffects.lastError ?: "Preview effect application failed")
            lookState.look = Look.NONE
            monitorState.falseColor = false
            previewError = PreviewEffects.lastError ?: "Unknown preview effect error"
        }
    }

    // Diagnostic dialog: show the complete exception instead of a truncated Toast.
    previewError?.let { error ->
        AlertDialog(
            onDismissRequest = { previewError = null },
            title = { Text("Preview effect error") },
            text = {
                SelectionContainer {
                    Text(error)
                }
            },
            confirmButton = {
                OpticalTextButton(onClick = { previewError = null }) {
                    Text("CLOSE")
                }
            }
        )
    }

    // CameraX experiment: bind the selected Camera2 ID and report the provider inventory on failure.
    LaunchedEffect(selectedCameraId, selectedPhysicalCameraId, selectedResolution, availableResolutionSizes, previewView, jpegQuality) {
        val requestId = ++bindGeneration
        val view = previewView ?: return@LaunchedEffect
        val targetCameraId = selectedCameraId
        val targetPhysicalCameraId = selectedPhysicalCameraId

        // Invalidate the previous capture immediately and release only our previous use cases.
        onCaptureReady(null)
        camera = null
        val previousProvider = boundProvider
        val previousPreview = boundPreview
        val previousCapture = boundImageCapture
        if (previousProvider != null && previousPreview != null && previousCapture != null) {
            runCatching { previousProvider.unbind(previousPreview, previousCapture) }
        }
        boundProvider = null
        boundPreview = null
        boundImageCapture = null

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            // A newer camera configuration or disposal may have superseded this async callback.
            if (requestId != bindGeneration) return@addListener
            val provider = try {
                providerFuture.get()
            } catch (e: Exception) {
                if (requestId == bindGeneration) {
                    camera = null
                    onCaptureReady(null)
                    cameraState.status = "CAMERAX PROVIDER FAILED · ${e.javaClass.simpleName}"
                    DebugLog.exception("CAMERA", "CameraX provider initialization failed", e)
                }
                return@addListener
            }
            if (requestId != bindGeneration) return@addListener
            val previewBuilder = Preview.Builder()
            val imageCaptureBuilder = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setJpegQuality(jpegQuality)
            if (resolutionSizeForMode(selectedResolution, availableResolutionSizes) != null) {
                val size = resolutionSizeForMode(selectedResolution, availableResolutionSizes)!!
                // Filter CameraX candidates to the exact requested JPEG size.
                // This also supports non-4:3 / non-16:9 sizes advertised by Camera2.
                val exactResolutionSelector = ResolutionSelector.Builder()
                    .setResolutionFilter { supportedSizes, _ ->
                        supportedSizes.filter { it.width == size.width && it.height == size.height }
                    }
                    .build()
                // Request the same selected stream size for Preview and ImageCapture.
                // CameraX may reject this combination on devices with constrained stream tables;
                // the existing AUTO fallback keeps the camera usable in that case.
                previewBuilder.setResolutionSelector(exactResolutionSelector)
                imageCaptureBuilder.setResolutionSelector(exactResolutionSelector)
            }
            if (targetPhysicalCameraId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Camera2Interop.Extender(previewBuilder).setPhysicalCameraId(targetPhysicalCameraId)
                Camera2Interop.Extender(imageCaptureBuilder).setPhysicalCameraId(targetPhysicalCameraId)
            }
            val preview = previewBuilder.build().also { it.surfaceProvider = view.surfaceProvider }
            val imageCapture = imageCaptureBuilder.build()
            try {
                val selector = if (targetCameraId != null) CameraCapabilities.cameraSelectorForId(targetCameraId)
                    else CameraSelector.DEFAULT_BACK_CAMERA
                val sharedViewPort = view.viewPort
                val requestedUseCases = UseCaseGroup.Builder().apply {
                    if (sharedViewPort != null) setViewPort(sharedViewPort)
                    addUseCase(preview)
                    addUseCase(imageCapture)
                }.build()
                DebugLog.info("RENDER_PARITY", "CameraX shared ViewPort=" + (sharedViewPort != null) + " · PreviewView=" + view.width + "x" + view.height)
                val bound = try {
                    provider.bindToLifecycle(lifecycleOwner, selector, requestedUseCases)
                } catch (requestedError: Exception) {
                    if (selectedResolution == "MAX" && availableResolutionSizes.isEmpty()) throw requestedError
                    // If the high-resolution Preview stream combination is unsupported,
                    // retry with an automatic Preview while preserving the requested photo size.
                    val fallbackPreview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                    val fallbackCaptureBuilder = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setJpegQuality(jpegQuality)
                    val fallbackRequestedSize = resolutionSizeForMode(selectedResolution, availableResolutionSizes)
                    if (fallbackRequestedSize != null) {
                        fallbackCaptureBuilder.setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setResolutionFilter { supportedSizes, _ ->
                                    supportedSizes.filter { it.width == fallbackRequestedSize.width && it.height == fallbackRequestedSize.height }
                                }
                                .build()
                        )
                    }
                    val fallbackCapture = fallbackCaptureBuilder.build()
                    val fallbackViewPort = view.viewPort
                    val fallbackUseCases = UseCaseGroup.Builder().apply {
                        if (fallbackViewPort != null) setViewPort(fallbackViewPort)
                        addUseCase(fallbackPreview)
                        addUseCase(fallbackCapture)
                    }.build()
                    val fallbackCamera = try {
                        provider.bindToLifecycle(lifecycleOwner, selector, fallbackUseCases)
                    } catch (captureSizeError: Exception) {
                        // Last resort: AUTO for both use cases, never leave the camera unbound.
                        val autoCapture = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                            .setJpegQuality(jpegQuality)
                            .build()
                        val autoUseCases = UseCaseGroup.Builder().apply {
                            if (fallbackViewPort != null) setViewPort(fallbackViewPort)
                            addUseCase(fallbackPreview)
                            addUseCase(autoCapture)
                        }.build()
                        val autoCamera = provider.bindToLifecycle(lifecycleOwner, selector, autoUseCases)
                        boundProvider = provider
                        boundPreview = fallbackPreview
                        boundImageCapture = autoCapture
                        cameraState.status = "REQUESTED SIZE UNSUPPORTED · AUTO ACTIVE"
                        onCaptureReady(autoCapture)
                        onResolutionApplied(autoCapture.resolutionInfo?.resolution?.let { "${it.width}×${it.height}" } ?: "UNKNOWN")
                        camera = autoCamera
                        cameraState.hasFlash = autoCamera.cameraInfo.hasFlashUnit()
                        DebugLog.info("RENDER_PARITY", "CameraX AUTO fallback · Preview=${fallbackPreview.resolutionInfo?.resolution} · ImageCapture=${autoCapture.resolutionInfo?.resolution}")
                        return@addListener
                    }
                    boundProvider = provider
                    boundPreview = fallbackPreview
                    boundImageCapture = fallbackCapture
                    val fallbackActual = fallbackCapture.resolutionInfo?.resolution
                    cameraState.status = "PREVIEW AUTO · CAPTURE ${fallbackActual?.width ?: 0}×${fallbackActual?.height ?: 0}"
                    onCaptureReady(fallbackCapture)
                    onResolutionApplied(fallbackActual?.let { "${it.width}×${it.height}" } ?: "UNKNOWN")
                    camera = fallbackCamera
                    cameraState.hasFlash = fallbackCamera.cameraInfo.hasFlashUnit()
                    DebugLog.info("RENDER_PARITY", "CameraX Preview AUTO fallback · Preview=${fallbackPreview.resolutionInfo?.resolution} · ImageCapture=${fallbackActual}")
                    return@addListener
                }
                boundProvider = provider
                boundPreview = preview
                boundImageCapture = imageCapture
                camera = bound
                cameraState.hasFlash = bound.cameraInfo.hasFlashUnit()
                val actual = imageCapture.resolutionInfo?.resolution
                val previewActual = preview.resolutionInfo?.resolution
                DebugLog.info("RENDER_PARITY", "CameraX stream sizes · Preview=${previewActual?.width ?: 0}x${previewActual?.height ?: 0} · ImageCapture=${actual?.width ?: 0}x${actual?.height ?: 0}")
                onResolutionApplied(actual?.let { "${it.width}×${it.height}" } ?: "UNKNOWN")
                val requestedSize = resolutionSizeForMode(selectedResolution, availableResolutionSizes)
                if (requestedSize != null && actual != null &&
                    (actual.width != requestedSize.width || actual.height != requestedSize.height)) {
                    cameraState.status = "SIZE MISMATCH · ACTUAL ${actual.width}×${actual.height}"
                }
                DebugLog.info("CAMERA", "CameraX bound · actual resolution ${actual?.width ?: 0}x${actual?.height ?: 0}")
                onCaptureReady(imageCapture)
            } catch (e: Exception) {
                if (requestId != bindGeneration) return@addListener
                camera = null
                boundProvider = null
                boundPreview = null
                boundImageCapture = null
                onCaptureReady(null)
                onResolutionApplied("—")
                val exposedIds = runCatching {
                    provider.availableCameraInfos.mapNotNull { info ->
                        runCatching { Camera2CameraInfo.from(info).cameraId }.getOrNull()
                    }.distinct().sorted().joinToString(", ").ifBlank { "NONE" }
                }.getOrDefault("UNKNOWN")
                DebugLog.exception("CAMERA", "CameraX bind failed: ${e.javaClass.simpleName}", e)
                cameraState.status = "CAMERAX CANNOT BIND ID ${targetCameraId ?: "DEFAULT"} · EXPOSED IDS: $exposedIds · ${e.javaClass.simpleName}: ${e.message ?: "no details"}"
            }
        }, ContextCompat.getMainExecutor(context))
    }
}



