package com.delusions.camera.ui.screen

import androidx.camera.core.UseCase
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import com.delusions.camera.video.VideoEffectProcessor
import com.delusions.camera.video.VideoRecorderController
import com.delusions.camera.ui.theme.CameraTokens
import androidx.compose.foundation.text.BasicTextField
import com.delusions.camera.ui.components.OpticalToggle
import com.delusions.camera.ui.components.OpticalSlider
import com.delusions.camera.ui.components.OpticalTextButton
import com.delusions.camera.ui.components.ViewfinderGuides
import com.delusions.camera.ui.components.FocusIndicator
import com.delusions.camera.ui.components.CameraControlDeck
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.camera.core.ImageAnalysis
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
import com.delusions.camera.segmentation.SelfieSegmentationEngine
import com.delusions.camera.segmentation.SegmentationTarget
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

private fun unbindOwned(provider: ProcessCameraProvider?, vararg useCases: UseCase?) {
    val owned = useCases.filterNotNull()
    if (provider != null && owned.isNotEmpty()) runCatching { provider.unbind(*owned.toTypedArray()) }
}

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

private fun createMlKitOverlay(confidence: FloatArray, width: Int, height: Int, backgroundTarget: Boolean): Bitmap {
    val pixels = IntArray(width * height)
    for (index in pixels.indices) {
        val personConfidence = confidence[index].coerceIn(0f, 1f)
        val selectedConfidence = if (backgroundTarget) 1f - personConfidence else personConfidence
        val alpha = (selectedConfidence * 178f).toInt().coerceIn(0, 178)
        pixels[index] = android.graphics.Color.argb(alpha, 225, 28, 48)
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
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
    segmentationTarget: SegmentationTarget,
    onSegmentationTargetChange: (SegmentationTarget) -> Unit,
    captureFeedback: Boolean,
    onCaptureReady: (ImageCapture?) -> Unit,
    onPreviewSizeChanged: (Int, Int) -> Unit,
    onResolutionApplied: (String) -> Unit,
    videoMode: Boolean,
    onVideoModeChange: (Boolean) -> Unit,
    video: VideoRecorderController,
    modeLocked: Boolean,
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
    var boundImageAnalysis by remember { mutableStateOf<ImageAnalysis?>(null) }
    var boundVideoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    val videoProcessor = remember { if (Build.VERSION.SDK_INT >= 33) VideoEffectProcessor() else null }
    var mlKitPanelOpen by remember { mutableStateOf(false) }
    var mlKitStreaming by remember { mutableStateOf(false) }
    var mlKitStatus by remember { mutableStateOf("PAUSED") }
    var mlKitLatencyMs by remember { mutableLongStateOf(0L) }
    var mlKitOverlayBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val mlKitEngine = remember {
        SelfieSegmentationEngine(
            onMask = { bitmap, elapsed ->
                mlKitOverlayBitmap = bitmap
                mlKitLatencyMs = elapsed
                mlKitStatus = "STREAMING · ${elapsed} MS"
            },
            onError = { message ->
                mlKitStatus = "FAILED · ${message.take(42)}"
                DebugLog.warn("ML_KIT", "Selfie segmentation failed: $message")
            }
        )
    }
    val imageAnalysisExecutor = remember { Executors.newSingleThreadExecutor() }

    LaunchedEffect(mlKitPanelOpen, mlKitStreaming, segmentationTarget) {
        val active = (mlKitPanelOpen && mlKitStreaming) || segmentationTarget != SegmentationTarget.NONE
        mlKitEngine.setEnabled(active)
        mlKitStatus = if (active) "STARTING STREAM…" else "PAUSED"
        if (!active) {
            // Do not recycle a published mask here: Compose/RenderThread may still be sampling it.
            mlKitOverlayBitmap = null
        }
    }

    DisposableEffect(mlKitEngine, imageAnalysisExecutor) {
        onDispose {
            mlKitEngine.close()
            imageAnalysisExecutor.shutdown()
            // Published masks are released by GC after Compose and RenderThread drop their references.
        }
    }

    if (videoProcessor != null && Build.VERSION.SDK_INT >= 33) {
        DisposableEffect(videoProcessor) { onDispose { videoProcessor.release() } }
        LaunchedEffect(lookState.look, adjustments, segmentationTarget, camera, previewView?.width, previewView?.height) {
            val view = previewView ?: return@LaunchedEffect
            videoProcessor.update(
                lookState.look, adjustments, segmentationTarget, view.width, view.height,
                camera?.cameraInfo?.lensFacing == CameraSelector.LENS_FACING_FRONT
            )
        }
        LaunchedEffect(mlKitOverlayBitmap) { videoProcessor.setMask(mlKitOverlayBitmap) }
    }

    // The flash button acts as a torch in video mode.
    LaunchedEffect(camera, videoMode, cameraState.flash) {
        camera?.takeIf { it.cameraInfo.hasFlashUnit() }
            ?.cameraControl?.enableTorch(videoMode && cameraState.flash == FlashSetting.ON)
    }

    DisposableEffect(previewView, video.isRecording) {
        previewView?.keepScreenOn = video.isRecording
        onDispose { previewView?.keepScreenOn = false }
    }

    // A PreviewView can leave composition when the user opens another screen.
    // Release only the use cases owned by this composable, not every CameraX use case.
    DisposableEffect(previewView) {
        onDispose {
            bindGeneration++
            val provider = boundProvider
            val preview = boundPreview
            val imageCapture = boundImageCapture
            val imageAnalysis = boundImageAnalysis
            video.stop()
            unbindOwned(provider, preview, imageCapture, imageAnalysis, boundVideoCapture)
            boundVideoCapture = null
            video.videoCapture = null
            boundProvider = null
            boundPreview = null
            boundImageCapture = null
            boundImageAnalysis = null
            camera = null
            onCaptureReady(null)
        }
    }

    // v0.1.1 layout fix kept: preview and overlays share one root Box that receives the caller's modifier.
    Box(
        modifier = modifier
            .clipToBounds()
            // Tap to focus + meter.
            .pointerInput(camera, previewView) {
                detectTapGestures { offset ->
                    val cam = camera
                    val view = previewView
                    if (cam != null && view != null) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        cameraState.focusTap = offset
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

        if (mlKitPanelOpen && mlKitStreaming) mlKitOverlayBitmap?.let { maskBitmap ->
            Image(
                bitmap = maskBitmap.asImageBitmap(),
                contentDescription = "ML Kit segmentation overlay",
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(225, 28, 48)),
                // The bitmap is already rendered in PreviewView coordinates.
                // Fill the same bounds exactly so the mask stays registered to the subject.
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
        }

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
        Column(
            modifier = Modifier.align(Alignment.TopStart).padding(CameraTokens.Space.sm),
            verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
        ) {
            Box(
                modifier = Modifier
                    .background(
                        if (mlKitPanelOpen) CameraTokens.Palette.accent else CameraTokens.Palette.surfaceRaised,
                        RoundedCornerShape(CameraTokens.Radius.panel)
                    )
                    .clickable(role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        mlKitPanelOpen = !mlKitPanelOpen
                    }
                    .padding(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.sm)
            ) {
                Text(
                    "ML KIT",
                    color = if (mlKitPanelOpen) CameraTokens.Palette.darkAccentContent else CameraTokens.Palette.primary,
                    fontSize = CameraTokens.Type.telemetry,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = CameraTokens.Type.telemetryTracking
                )
            }

            if (mlKitPanelOpen) {
                Surface(
                    color = CameraTokens.Palette.scrim.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(CameraTokens.Radius.panel),
                    tonalElevation = 0.dp
                ) {
                    Column(
                        modifier = Modifier.widthIn(min = 190.dp, max = 248.dp).padding(CameraTokens.Space.sm),
                        verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
                    ) {
                        Text(
                            "SELFIE SEGMENTATION",
                            color = CameraTokens.Palette.primary,
                            fontSize = CameraTokens.Type.micro,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = CameraTokens.Type.telemetryTracking
                        )
                        Text(
                            mlKitStatus,
                            color = if (mlKitStreaming) CameraTokens.Palette.accent else CameraTokens.Palette.secondary,
                            fontSize = CameraTokens.Type.micro,
                            fontFamily = FontFamily.Monospace
                        )
                        Button(
                            onClick = {
                                mlKitStreaming = !mlKitStreaming
                                mlKitStatus = if (mlKitStreaming) "PAUSED" else "STARTING STREAM…"
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 34.dp),
                            contentPadding = PaddingValues(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.xs)
                        ) {
                            Text(if (mlKitStreaming) "STOP STREAM" else "START LIVE MASK", fontSize = CameraTokens.Type.micro)
                        }
                        Text("CAPTURE REGION", color = CameraTokens.Palette.secondary, fontSize = CameraTokens.Type.micro, letterSpacing = CameraTokens.Type.telemetryTracking)
                        Row(horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.xxs), modifier = Modifier.fillMaxWidth()) {
                            listOf(SegmentationTarget.NONE, SegmentationTarget.PERSON, SegmentationTarget.BACKGROUND).forEach { target ->
                                val selected = segmentationTarget == target
                                TextButton(
                                    onClick = { onSegmentationTargetChange(target) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = CameraTokens.Space.xxs, vertical = CameraTokens.Space.xxs)
                                ) {
                                    Text(
                                        when (target) { SegmentationTarget.NONE -> "OFF"; SegmentationTarget.PERSON -> "PERSON"; SegmentationTarget.BACKGROUND -> "BG" },
                                        color = if (selected) CameraTokens.Palette.accent else CameraTokens.Palette.secondary,
                                        fontSize = CameraTokens.Type.micro,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                        Text(
                            if (segmentationTarget == SegmentationTarget.NONE) "CAPTURE: FULL IMAGE" else "CAPTURE: ${segmentationTarget.name} ONLY",
                            color = CameraTokens.Palette.primary,
                            fontSize = CameraTokens.Type.micro,
                            fontFamily = FontFamily.Monospace
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (mlKitOverlayBitmap == null) "WAITING FOR MASK" else "${previewView?.width ?: 0}×${previewView?.height ?: 0} · ${mlKitLatencyMs}ms",
                                color = CameraTokens.Palette.secondary,
                                fontSize = CameraTokens.Type.micro,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                mlKitOverlayBitmap = null
                                mlKitStatus = if (mlKitStreaming) "STREAMING…" else "PAUSED"
                            }) { Text("CLEAR", fontSize = CameraTokens.Type.micro) }
                        }
                        Text(
                            "PERSON / BACKGROUND MASK · NOT FACE ID",
                            color = CameraTokens.Palette.secondary,
                            fontSize = 9.sp,
                            letterSpacing = CameraTokens.Type.telemetryTracking
                        )
                    }
                }
            }
        }

        Text(
            if (videoMode) "VIDEO ▸ PHOTO" else "PHOTO ▸ VIDEO",
            color = CameraTokens.Palette.primary,
            fontSize = CameraTokens.Type.telemetry,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.BottomEnd).padding(CameraTokens.Space.sm)
                .background(CameraTokens.Palette.scrim, RoundedCornerShape(CameraTokens.Radius.panel))
                .clickable(enabled = !modeLocked, role = Role.Button) { onVideoModeChange(!videoMode) }
                .padding(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.sm)
        )
        if (video.isRecording) {
            val seconds = video.durationNanos / 1_000_000_000L
            Text(
                String.format(Locale.US, "● REC %02d:%02d", seconds / 60, seconds % 60),
                color = Color(225, 28, 48),
                fontSize = CameraTokens.Type.telemetry,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.align(Alignment.TopCenter).padding(CameraTokens.Space.sm)
                    .background(CameraTokens.Palette.scrim, RoundedCornerShape(CameraTokens.Radius.panel))
                    .padding(CameraTokens.Space.xs)
            )
        }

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
            point = cameraState.focusTap
        )
        if (cameraState.hasFlash) {
            IconButton(
                onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); cameraState.flash = cameraState.flash.next() },
                modifier = Modifier.align(Alignment.TopEnd).sizeIn(minWidth = CameraTokens.Control.minimumTouchTarget, minHeight = CameraTokens.Control.minimumTouchTarget)
            ) {
                Icon(
                    imageVector = when (cameraState.flash) {
                        FlashSetting.OFF -> Icons.Default.FlashOff
                        FlashSetting.AUTO -> Icons.Default.FlashAuto
                        FlashSetting.ON -> Icons.Default.FlashOn
                    },
                    contentDescription = "Flash",
                    tint = CameraTokens.Palette.primary
                )
            }
        }

        if (cameraState.maxZoom > cameraState.minZoom) {
            Text(
                String.format(Locale.US, "%.1f×", cameraState.zoomRatio),
                color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = CameraTokens.Space.sm)
                    .background(CameraTokens.Palette.scrim, RoundedCornerShape(CameraTokens.Radius.preview))
                    .sizeIn(minWidth = CameraTokens.Control.minimumTouchTarget, minHeight = CameraTokens.Control.minimumTouchTarget)
                    .clickable(role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        camera?.cameraControl?.setZoomRatio(1f.coerceIn(cameraState.minZoom, cameraState.maxZoom))
                    }
                    .padding(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.xs)
            )
        }
    }

    LaunchedEffect(camera) {
        cameraState.focusTap = null
    }

    LaunchedEffect(cameraState.focusTap) {
        if (cameraState.focusTap != null) {
            delay(1200)
            cameraState.focusTap = null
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
    LaunchedEffect(previewView, lookState.look, monitorState.falseColor, adjustments, segmentationTarget, mlKitOverlayBitmap) {
        val view = previewView ?: return@LaunchedEffect
        val ok = PreviewEffects.apply(view, lookState.look, monitorState.falseColor, adjustments, segmentationTarget, mlKitOverlayBitmap)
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
    LaunchedEffect(selectedCameraId, selectedPhysicalCameraId, selectedResolution, availableResolutionSizes, previewView, jpegQuality, videoMode) {
        val requestId = ++bindGeneration
        val view = previewView ?: return@LaunchedEffect
        val targetCameraId = selectedCameraId
        val targetPhysicalCameraId = selectedPhysicalCameraId

        // ImageProxy -> PreviewView CoordinateTransform is only valid when all use cases
        // share the PreviewView's ViewPort. PreviewView.viewPort is null until layout
        // has produced a real output geometry, so never bind ImageAnalysis without it.
        var sharedViewPort = view.viewPort
        var viewportWaitFrames = 0
        while ((view.width <= 0 || view.height <= 0 || sharedViewPort == null) && viewportWaitFrames < 300) {
            delay(16)
            sharedViewPort = view.viewPort
            viewportWaitFrames++
        }
        if (requestId != bindGeneration) return@LaunchedEffect
        val stableViewPort = sharedViewPort
        if (view.width <= 0 || view.height <= 0 || stableViewPort == null) {
            cameraState.status = "PREVIEW GEOMETRY UNAVAILABLE · CAMERA NOT BOUND"
            DebugLog.error("SEGMENTATION", "Refusing CameraX bind: PreviewView has no stable ViewPort; coordinate mapping would be undefined")
            return@LaunchedEffect
        }

        // Invalidate the previous capture immediately and release only our previous use cases.
        onCaptureReady(null)
        camera = null
        val previousProvider = boundProvider
        val previousPreview = boundPreview
        val previousCapture = boundImageCapture
        val previousAnalysis = boundImageAnalysis
        video.stop()
        video.videoCapture = null
        unbindOwned(previousProvider, previousPreview, previousCapture, previousAnalysis, boundVideoCapture)
        boundVideoCapture = null
        boundProvider = null
        boundPreview = null
        boundImageCapture = null
        boundImageAnalysis = null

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
            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            imageAnalysis.setAnalyzer(imageAnalysisExecutor) { imageProxy -> mlKitEngine.analyze(imageProxy, view) }
            if (videoMode) {
                // Video: Preview + VideoCapture + ML Kit analysis. No ImageCapture, to stay within stream limits.
                try {
                    if (targetPhysicalCameraId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        Camera2Interop.Extender(previewBuilder).setPhysicalCameraId(targetPhysicalCameraId)
                    }
                    val preview = previewBuilder.build().also { it.surfaceProvider = view.surfaceProvider }
                    val recorder = Recorder.Builder()
                        .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD)))
                        .build()
                    val videoBuilder = VideoCapture.Builder(recorder)
                    if (targetPhysicalCameraId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        Camera2Interop.Extender(videoBuilder).setPhysicalCameraId(targetPhysicalCameraId)
                    }
                    val videoCapture = videoBuilder.build()
                    val selector = if (targetCameraId != null) CameraCapabilities.cameraSelectorForId(targetCameraId)
                        else CameraSelector.DEFAULT_BACK_CAMERA
                    val useCases = UseCaseGroup.Builder().apply {
                        setViewPort(stableViewPort)
                        addUseCase(preview)
                        addUseCase(videoCapture)
                        addUseCase(imageAnalysis)
                        videoProcessor?.let { addEffect(it.effect) }
                    }.build()
                    val bound = provider.bindToLifecycle(lifecycleOwner, selector, useCases)
                    boundProvider = provider
                    boundPreview = preview
                    boundImageAnalysis = imageAnalysis
                    boundVideoCapture = videoCapture
                    video.videoCapture = videoCapture
                    camera = bound
                    cameraState.hasFlash = bound.cameraInfo.hasFlashUnit()
                    cameraState.status = "VIDEO READY"
                } catch (e: Exception) {
                    DebugLog.exception("VIDEO", "CameraX video bind failed", e)
                    cameraState.status = "VIDEO UNSUPPORTED ON THIS LENS · ${e.javaClass.simpleName}"
                }
                return@addListener
            }
            if (cameraState.status.startsWith("VIDEO")) cameraState.status = "PHOTO / READY"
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
                val requestedUseCases = UseCaseGroup.Builder().apply {
                    setViewPort(stableViewPort)
                    addUseCase(preview)
                    addUseCase(imageCapture)
                    addUseCase(imageAnalysis)
                }.build()
                DebugLog.info("RENDER_PARITY", "CameraX shared ViewPort=true" + " · PreviewView=" + view.width + "x" + view.height)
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
                    val fallbackViewPort = stableViewPort
                    val fallbackUseCases = UseCaseGroup.Builder().apply {
                        setViewPort(fallbackViewPort)
                        addUseCase(fallbackPreview)
                        addUseCase(fallbackCapture)
                        addUseCase(imageAnalysis)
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
                            setViewPort(fallbackViewPort)
                            addUseCase(fallbackPreview)
                            addUseCase(autoCapture)
                            addUseCase(imageAnalysis)
                        }.build()
                        val autoCamera = provider.bindToLifecycle(lifecycleOwner, selector, autoUseCases)
                        boundProvider = provider
                        boundPreview = fallbackPreview
                        boundImageCapture = autoCapture
                        boundImageAnalysis = imageAnalysis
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
                    boundImageAnalysis = imageAnalysis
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
                boundImageAnalysis = imageAnalysis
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
                boundImageAnalysis = null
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



