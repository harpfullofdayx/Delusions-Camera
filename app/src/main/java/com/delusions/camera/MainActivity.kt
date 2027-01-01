package com.delusions.camera

import com.delusions.camera.ui.theme.CameraTokens
import androidx.compose.foundation.text.BasicTextField
import com.delusions.camera.ui.components.OpticalToggle
import com.delusions.camera.ui.components.OpticalTextButton
import com.delusions.camera.ui.components.OpticalSlider
import com.delusions.camera.ui.components.ViewfinderGuides
import com.delusions.camera.ui.components.FocusIndicator
import com.delusions.camera.ui.components.CameraControlDeck
import com.delusions.camera.ui.screen.CameraScreen
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role

import android.Manifest
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Typeface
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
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
import com.delusions.camera.look.Look
import com.delusions.camera.video.VideoRecorderController
import com.delusions.camera.look.LookCategory
import com.delusions.camera.look.ColorRange
import com.delusions.camera.look.ImageAdjustments
import com.delusions.camera.look.UserProfile
import com.delusions.camera.state.ProfileStore
import java.util.UUID
import com.delusions.camera.look.LookPhotoSaver
import com.delusions.camera.look.JpegPrivacy
import com.delusions.camera.look.MetadataOptions
import com.delusions.camera.segmentation.SegmentationTarget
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

private val Bg = CameraTokens.Palette.black
private val Panel = CameraTokens.Palette.surface
private val Red = CameraTokens.Palette.primary
private val Muted = CameraTokens.Palette.secondary
private val Hairline = CameraTokens.Palette.hairline
private val Accent = CameraTokens.Palette.accent
private val OnAccent = CameraTokens.Palette.darkAccentContent
private val Chip = CameraTokens.Palette.surfaceRaised

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(9, 9, 9)
        window.navigationBarColor = android.graphics.Color.rgb(9, 9, 9)
        enableImmersiveMode()
        DebugLog.initialize(applicationContext)
        setContent { DelusionsApp() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveMode()
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}



@Composable
private fun DelusionsApp() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val prefs = remember { context.getSharedPreferences("delusions_settings", Context.MODE_PRIVATE) }
    var permission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    LaunchedEffect(Unit) { DebugLog.info("APP", "Delusions ${BuildConfig.VERSION_NAME} started · Android API ${Build.VERSION.SDK_INT}") }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permission = it
    }
    var legacyStoragePermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        )
    }
    val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        legacyStoragePermission = granted
        if (!granted) Toast.makeText(context, "Storage permission is required to save photos on Android 8-9", Toast.LENGTH_LONG).show()
    }

    // Three independent state holders (see docs/ARCHITECTURE_0.1.2.md):
    //  - cameraState:  camera, capabilities, basic settings
    //  - lookState:    artistic Look  (preview + saved photo)
    //  - monitorState: monitoring     (preview only, never reaches a photo)
    val cameraState = remember { CameraSessionState() }
    val lookState = remember {
        LookState().apply {
            look = runCatching {
                Look.valueOf(prefs.getString("last_selected_look", Look.NONE.name) ?: Look.NONE.name)
            }.getOrDefault(Look.NONE)
        }
    }
    val monitorState = remember { MonitorState() }
    var adjustments by remember { mutableStateOf(ImageAdjustments.DEFAULT) }
    var segmentationTarget by remember { mutableStateOf(SegmentationTarget.NONE) }
    var showColorMixer by remember { mutableStateOf(false) }
    val profileStore = remember { ProfileStore(context) }
    var profiles by remember { mutableStateOf(profileStore.load()) }
    val exportProfilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            runCatching { profileStore.exportTo(uri, profiles) }
                .onSuccess { Toast.makeText(context, "Profiles backup exported", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
    val importProfilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                profiles = profileStore.importFrom(uri, profiles)
                profileStore.save(profiles)
            }.onSuccess {
                Toast.makeText(context, "Profiles imported", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Import failed: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
    var showImageControls by remember { mutableStateOf(false) }
    var showProfiles by remember { mutableStateOf(false) }
    var showLooks by remember { mutableStateOf(false) }
    var profileName by remember { mutableStateOf("") }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoMode by remember { mutableStateOf(false) }
    var mlKitStreaming by remember { mutableStateOf(false) }
    val video = remember { VideoRecorderController() }
    val audioPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(context, "Video will be recorded without sound", Toast.LENGTH_LONG).show()
    }
    var previewReferenceWidth by remember { mutableIntStateOf(0) }
    var previewReferenceHeight by remember { mutableIntStateOf(0) }
    val lensOptions = remember(permission) { if (permission) runCatching { CameraCapabilities.discoverLenses(context) }.getOrDefault(emptyList()) else emptyList() }
    var lastSelectedLook by remember {
        mutableStateOf(
            runCatching {
                Look.valueOf(prefs.getString("last_selected_look", Look.NONE.name) ?: Look.NONE.name)
            }.getOrDefault(Look.NONE)
        )
    }
    var selectedCameraId by remember {
        mutableStateOf(prefs.getString("camera_id", null))
    }
    var selectedPhysicalCameraId by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showDebugConsole by remember { mutableStateOf(false) }
    var processingStage by remember { mutableStateOf<String?>(null) }
    var processingProgress by remember { mutableFloatStateOf(0f) }
    var captureInProgress by remember { mutableStateOf(false) }
    var showWaitDialog by remember { mutableStateOf(false) }
    var gridOpacity by remember { mutableFloatStateOf(prefs.getFloat("grid_opacity", 0.45f).coerceIn(0.1f, 1f)) }
    var gridColor by remember { mutableIntStateOf(prefs.getInt("grid_color", CameraTokens.Palette.primary.toArgb())) }
    var showCrosshair by remember { mutableStateOf(prefs.getBoolean("show_crosshair", false)) }
    var showHorizon by remember { mutableStateOf(prefs.getBoolean("show_horizon", false)) }

    // System Back and Android edge-swipe Back return through the in-app screen stack.
    BackHandler(enabled = showLooks || showImageControls || showProfiles || showSettings || showColorMixer || showDebugConsole) {
        when {
            showColorMixer -> showColorMixer = false
            showLooks -> showLooks = false
            showImageControls -> showImageControls = false
            showProfiles -> showProfiles = false
            showDebugConsole -> showDebugConsole = false
            showSettings -> showSettings = false
        }
    }
    var showGrid by remember { mutableStateOf(prefs.getBoolean("show_grid", false)) }
    var noExif by remember { mutableStateOf(prefs.getBoolean("no_exif", false)) }
    var metadataDateTime by remember { mutableStateOf(prefs.getBoolean("metadata_datetime", true)) }
    var metadataCamera by remember { mutableStateOf(prefs.getBoolean("metadata_camera", true)) }
    var metadataLocation by remember { mutableStateOf(prefs.getBoolean("metadata_location", true)) }
    var metadataAdditional by remember { mutableStateOf(prefs.getBoolean("metadata_additional", true)) }
    val metadataOptions = MetadataOptions(metadataDateTime, metadataCamera, metadataLocation, metadataAdditional)
    var jpegQuality by remember { mutableIntStateOf(prefs.getInt("jpeg_quality", 95).coerceIn(50, 100)) }
    var photoFormat by remember { mutableStateOf((prefs.getString("photo_format", "JPEG") ?: "JPEG").let { if (it == "HEIF" && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) "JPEG" else it }) }
    var timerSeconds by remember { mutableIntStateOf(prefs.getInt("timer_seconds", 0).coerceIn(0, 10)) }
    var shutterSoundEnabled by remember { mutableStateOf(prefs.getBoolean("shutter_sound", true)) }
    var signatureFrameEnabled by remember { mutableStateOf(prefs.getBoolean("signature_frame_enabled", true)) }
    var signatureFrameColor by remember { mutableStateOf(prefs.getString("signature_frame_color", "WHITE") ?: "WHITE") }
    var signatureText by remember { mutableStateOf(prefs.getString("signature_text", "Made with Delusions®") ?: "Made with Delusions®") }
    var signatureFont by remember { mutableStateOf(prefs.getString("signature_font", "CURSIVE") ?: "CURSIVE") }
    var captureFeedback by remember { mutableStateOf(false) }
    val shutterSound = remember { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) } }
    DisposableEffect(shutterSound) { onDispose { shutterSound.release() } }
    val captureScope = rememberCoroutineScope()
    var countdown by remember { mutableIntStateOf(0) }
    val reportCaptureStatus: (String) -> Unit = { status ->
        cameraState.status = status
        if (status.startsWith("SAVED") || status.contains("FAILED")) {
            processingStage = null
            processingProgress = 0f
            if (captureInProgress) {
                captureInProgress = false
                DebugLog.endProcessing()
            }
            showWaitDialog = false
        }
        if (status.startsWith("SAVED")) {
            captureFeedback = true
            captureScope.launch {
                delay(1100)
                captureFeedback = false
            }
        }
    }
    val selectedLens = lensOptions.firstOrNull {
        it.cameraId == selectedCameraId && it.physicalCameraId == selectedPhysicalCameraId
    } ?: lensOptions.firstOrNull {
        it.facing == CameraCharacteristics.LENS_FACING_BACK && it.physicalCameraId == null
    }

    DisposableEffect(selectedLens?.cameraId, cameraState.flash) {
        val activityWindow = (context as? android.app.Activity)?.window
        val useScreenTorch = selectedLens?.facing == CameraCharacteristics.LENS_FACING_FRONT &&
            cameraState.flash == FlashSetting.TORCH
        val previousBrightness = activityWindow?.attributes?.screenBrightness ?: -1f
        if (useScreenTorch && activityWindow != null) {
            activityWindow.attributes = activityWindow.attributes.apply { screenBrightness = 1f }
        }
        onDispose {
            if (useScreenTorch && activityWindow != null) {
                activityWindow.attributes = activityWindow.attributes.apply { screenBrightness = previousBrightness }
            }
        }
    }

    var availableResolutionSizes by remember { mutableStateOf(emptyList<String>()) }
    var resolutionOptions by remember { mutableStateOf(listOf("AUTO")) }
    var selectedResolution by remember { mutableStateOf("AUTO") }
    var actualCaptureResolution by remember { mutableStateOf("—") }
    LaunchedEffect(selectedLens?.cameraId, selectedLens?.physicalCameraId) {
        val available = CameraCapabilities.discoverJpegResolutions(context, selectedLens)
        availableResolutionSizes = available
        val discoveredOptions = available.mapNotNull(::resolutionOptionLabel)
            .distinctBy { it.substringBefore(" MP") }
        resolutionOptions = discoveredOptions.ifEmpty { listOf("AUTO") }
        val key = CameraCapabilities.resolutionPreferenceKey(selectedLens)
        val saved = prefs.getString(key, "MAX") ?: "MAX"
        selectedResolution = when {
            saved == "MAX" -> resolutionOptions.first()
            saved in resolutionOptions -> saved
            else -> resolutionOptions.first()
        }
    }

    LaunchedEffect(Unit) {
        if (!permission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val opticalTypography = androidx.compose.material3.Typography().copy(
        displayLarge = TextStyle(fontSize = CameraTokens.Type.hudPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking),
        displayMedium = TextStyle(fontSize = CameraTokens.Type.hudPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking),
        displaySmall = TextStyle(fontSize = CameraTokens.Type.hudPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking),
        headlineLarge = TextStyle(fontSize = CameraTokens.Type.hudPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking),
        headlineMedium = TextStyle(fontSize = CameraTokens.Type.hudPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking),
        headlineSmall = TextStyle(fontSize = CameraTokens.Type.hudPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking),
        titleLarge = TextStyle(fontSize = CameraTokens.Type.hudPrimary, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = CameraTokens.Type.telemetry, fontWeight = FontWeight.Medium),
        titleSmall = TextStyle(fontSize = CameraTokens.Type.telemetry, fontWeight = FontWeight.Medium),
        bodyLarge = TextStyle(fontSize = CameraTokens.Type.telemetry),
        bodyMedium = TextStyle(fontSize = CameraTokens.Type.telemetry),
        bodySmall = TextStyle(fontSize = CameraTokens.Type.section),
        labelLarge = TextStyle(fontSize = CameraTokens.Type.telemetry, fontWeight = FontWeight.Medium),
        labelMedium = TextStyle(fontSize = CameraTokens.Type.section, fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace)
    )
    val opticalShapes = androidx.compose.material3.Shapes(
        small = RoundedCornerShape(CameraTokens.Radius.panel),
        medium = RoundedCornerShape(CameraTokens.Radius.panel),
        large = RoundedCornerShape(CameraTokens.Radius.preview)
    )
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Bg, surface = Panel, surfaceVariant = CameraTokens.Palette.surfaceRaised,
            primary = CameraTokens.Palette.accent, onPrimary = CameraTokens.Palette.darkAccentContent,
            secondary = CameraTokens.Palette.secondary, onSecondary = CameraTokens.Palette.darkAccentContent,
            tertiary = CameraTokens.Palette.primary, onTertiary = CameraTokens.Palette.darkAccentContent,
            outline = Hairline, outlineVariant = Hairline,
            onBackground = CameraTokens.Palette.primary, onSurface = CameraTokens.Palette.primary
        ),
        typography = opticalTypography,
        shapes = opticalShapes
    ) {
        if (showDebugConsole) {
            DebugConsoleScreen(onBack = { showDebugConsole = false })
        } else if (showSettings) {
            SettingsScreen(
                showGrid = showGrid,
                gridOpacity = gridOpacity,
                gridColor = gridColor,
                showCrosshair = showCrosshair,
                showHorizon = showHorizon,
                noExif = noExif,
                metadataOptions = metadataOptions,
                onMetadataDateTimeChange = { metadataDateTime = it; prefs.edit().putBoolean("metadata_datetime", it).apply() },
                onMetadataCameraChange = { metadataCamera = it; prefs.edit().putBoolean("metadata_camera", it).apply() },
                onMetadataLocationChange = { metadataLocation = it; prefs.edit().putBoolean("metadata_location", it).apply() },
                onMetadataAdditionalChange = { metadataAdditional = it; prefs.edit().putBoolean("metadata_additional", it).apply() },
                jpegQuality = jpegQuality,
                currentLook = lookState.look,
                currentAdjustments = adjustments,
                photoFormat = photoFormat,
                onPhotoFormatChange = { value ->
                    photoFormat = value
                    prefs.edit().putString("photo_format", value).apply()
                },
                resolutionOptions = resolutionOptions,
                selectedResolution = selectedResolution,
                actualCaptureResolution = actualCaptureResolution,
                onResolutionChange = { value ->
                    selectedResolution = value
                    prefs.edit().putString(CameraCapabilities.resolutionPreferenceKey(selectedLens), value).apply()
                },
                timerSeconds = timerSeconds,
                shutterSoundEnabled = shutterSoundEnabled,
                signatureFrameEnabled = signatureFrameEnabled,
                signatureFrameColor = signatureFrameColor,
                signatureText = signatureText,
                signatureFont = signatureFont,
                onSignatureFontChange = { signatureFont = it; prefs.edit().putString("signature_font", it).apply() },
                onSignatureFrameEnabledChange = { signatureFrameEnabled = it; prefs.edit().putBoolean("signature_frame_enabled", it).apply() },
                onSignatureFrameColorChange = { signatureFrameColor = it; prefs.edit().putString("signature_frame_color", it).apply() },
                onSignatureTextChange = { signatureText = it; prefs.edit().putString("signature_text", it).apply() },
                onShutterSoundChange = { shutterSoundEnabled = it; prefs.edit().putBoolean("shutter_sound", it).apply() },
                onJpegQualityChange = { jpegQuality = it; prefs.edit().putInt("jpeg_quality", it).apply() },
                onTimerChange = { timerSeconds = it; prefs.edit().putInt("timer_seconds", it).apply() },
                onNoExifChange = { noExif = it; prefs.edit().putBoolean("no_exif", it).apply() },
                onGridChange = { showGrid = it; prefs.edit().putBoolean("show_grid", it).apply() },
                onGridOpacityChange = { gridOpacity = it; prefs.edit().putFloat("grid_opacity", it).apply() },
                onGridColorChange = { gridColor = it; prefs.edit().putInt("grid_color", it).apply() },
                onCrosshairChange = { showCrosshair = it; prefs.edit().putBoolean("show_crosshair", it).apply() },
                onHorizonChange = { showHorizon = it; prefs.edit().putBoolean("show_horizon", it).apply() },
                onOpenDebug = { showDebugConsole = true },
                onResetDefaults = {
                    showGrid = false; gridOpacity = 0.45f; gridColor = CameraTokens.Palette.primary.toArgb(); showCrosshair = false; showHorizon = false
                    noExif = false; metadataDateTime = true; metadataCamera = true; metadataLocation = true; metadataAdditional = true
                    jpegQuality = 95; photoFormat = "JPEG"; timerSeconds = 0; shutterSoundEnabled = true
                    signatureFrameEnabled = true; signatureFrameColor = "WHITE"; signatureText = "Made with Delusions®"; signatureFont = "CURSIVE"
                    prefs.edit().remove("signature_frame_enabled").remove("signature_frame_color").remove("signature_text").remove("signature_font").remove("show_grid").remove("grid_opacity").remove("grid_color").remove("show_crosshair").remove("show_horizon").remove("no_exif").remove("metadata_datetime").remove("metadata_camera").remove("metadata_location").remove("metadata_additional").remove("jpeg_quality").remove("photo_format").remove("timer_seconds").remove("shutter_sound").apply()
                },
                onBack = { showSettings = false }
            )
        } else BoxWithConstraints(Modifier.fillMaxSize().background(Bg)) {
            // Responsive layout uses dp constraints rather than raw pixel resolution.
            val compactHeight = maxHeight < CameraTokens.Control.compactHeightBreakpoint
            val veryCompactHeight = maxHeight < CameraTokens.Control.veryCompactHeightBreakpoint
            val wideScreen = maxWidth >= CameraTokens.Control.wideScreenBreakpoint
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val panelOpen = showColorMixer || showLooks || showImageControls || showProfiles
            Column(
            Modifier.widthIn(max = if (wideScreen) CameraTokens.Control.viewfinderMaxWidth else CameraTokens.Control.viewfinderMaxWidth).fillMaxSize().align(Alignment.Center)
                .background(Bg).padding(horizontal = if (wideScreen) CameraTokens.Space.xl else CameraTokens.Space.sm)
                .padding(top = if (compactHeight) CameraTokens.Space.zero else CameraTokens.Space.xs),
            verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
        ) {
            // REVAMP 2.0: compact brand rail keeps the viewfinder visually dominant.
            Row(
                Modifier.fillMaxWidth().height(if (veryCompactHeight) CameraTokens.Space.xxl else if (compactHeight) CameraTokens.Control.headerHeight else CameraTokens.Control.headerHeight),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "DELUSIONS",
                    color = CameraTokens.Palette.primary,
                    fontSize = CameraTokens.Type.hudPrimary,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = CameraTokens.Type.primaryTracking
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)) {
                    val lookActive = lookState.look != Look.NONE
                    Text(
                        if (!lookActive) "ORIGINAL" else lookState.look.name.replace('_', ' '),
                        color = if (lookActive) OnAccent else CameraTokens.Palette.secondary,
                        fontSize = CameraTokens.Type.telemetry,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = CameraTokens.Type.telemetryTracking,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        modifier = Modifier
                            .background(if (lookActive) Accent else Chip, RoundedCornerShape(CameraTokens.Radius.panel))
                            .padding(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.xs)
                    )
                    IconButton(enabled = !video.isRecording, onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); showSettings = true }, modifier = Modifier.size(CameraTokens.Control.iconButton)) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = CameraTokens.Palette.primary, modifier = Modifier.size(CameraTokens.Control.iconVisual))
                    }
                }
            }

            if (permission) {
                CameraScreen(
                    cameraState = cameraState,
                    selectedCameraId = selectedLens?.cameraId,
                    selectedPhysicalCameraId = selectedLens?.physicalCameraId,
                    isFrontCamera = selectedLens?.facing == CameraCharacteristics.LENS_FACING_FRONT,
                    selectedResolution = selectedResolution,
                    availableResolutionSizes = availableResolutionSizes,
                    showGrid = showGrid,
                    gridOpacity = gridOpacity,
                    gridColor = Color(android.graphics.Color.red(gridColor) / 255f, android.graphics.Color.green(gridColor) / 255f, android.graphics.Color.blue(gridColor) / 255f, android.graphics.Color.alpha(gridColor) / 255f),
                    showCrosshair = showCrosshair,
                    showHorizon = showHorizon,
                    jpegQuality = jpegQuality,
                    lookState = lookState,
                    monitorState = monitorState,
                    adjustments = adjustments,
                    segmentationTarget = segmentationTarget,
                    onSegmentationTargetChange = { segmentationTarget = it },
                    captureFeedback = captureFeedback,
                    onCaptureReady = { capture = it },
                    onPreviewSizeChanged = { width, height -> previewReferenceWidth = width; previewReferenceHeight = height },
                    onResolutionApplied = { actualCaptureResolution = it },
                    videoMode = videoMode,
                    video = video,
                    mlKitStreaming = mlKitStreaming,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            } else {
                Box(Modifier.weight(1f).fillMaxWidth().background(Panel, RoundedCornerShape(CameraTokens.Radius.preview)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("CAMERA PERMISSION REQUIRED", color = CameraTokens.Palette.primary)
                        Spacer(Modifier.height(CameraTokens.Space.sm))
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }, modifier = Modifier.heightIn(min = CameraTokens.Control.minimumTouchTarget)) { Text("GRANT ACCESS") }
                    }
                }
            }

            // Keep dock and shutter slots in layout while a panel is open. The sheet overlays them,
            // preserving the viewfinder's exact bounds and crop instead of letting it expand.
            // Primary creative tools: camera remains the home screen, tools open as focused sheets.
                // REVAMP 2.0: dedicated floating tool dock with a clear active state.
                Row(
                    Modifier.fillMaxWidth().widthIn(max = CameraTokens.Control.toolDockMaxWidth).align(Alignment.CenterHorizontally)
                        .height(CameraTokens.Control.toolDockHeight)
                        .background(CameraTokens.Palette.surface, RoundedCornerShape(CameraTokens.Radius.panel))
                        .border(1.dp, Hairline, RoundedCornerShape(CameraTokens.Radius.panel))
                        .padding(horizontal = CameraTokens.Space.xs, vertical = CameraTokens.Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ToolButton("LOOKS", Icons.Default.AutoAwesome, showLooks, if (PreviewEffects.isSupported) ({ showLooks = true; showColorMixer = false; showImageControls = false; showProfiles = false }) else null, Modifier.weight(1f))
                    ToolButton("CONTROL", Icons.Default.Tune, showImageControls, if (PreviewEffects.isSupported) ({ showImageControls = true; showLooks = false; showColorMixer = false; showProfiles = false }) else null, Modifier.weight(1f))
                    ToolButton("COLOR", Icons.Default.Palette, showColorMixer, if (PreviewEffects.isSupported) ({ showColorMixer = true; showLooks = false; showImageControls = false; showProfiles = false }) else null, Modifier.weight(1f))
                    ToolButton("PRESETS", Icons.Default.Layers, showProfiles, if (PreviewEffects.isSupported) ({ showProfiles = true; showLooks = false; showImageControls = false; showColorMixer = false }) else null, Modifier.weight(1f))
                }
                if (!PreviewEffects.isSupported) {
                    Text(
                        "LIVE EFFECT PREVIEW REQUIRES ANDROID 13+",
                        color = Muted,
                        fontSize = CameraTokens.Type.micro,
                        letterSpacing = CameraTokens.Type.telemetryTracking,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }

                CameraControlDeck(
                    onSwitchCamera = switchCamera@{
                        if (video.isRecording) return@switchCamera
                        val targetFacing = if (selectedLens?.facing == CameraCharacteristics.LENS_FACING_FRONT) CameraCharacteristics.LENS_FACING_BACK else CameraCharacteristics.LENS_FACING_FRONT
                        val target = lensOptions.firstOrNull { it.facing == targetFacing && it.physicalCameraId == null }
                        if (target != null) {
                            selectedCameraId = target.cameraId
                            selectedPhysicalCameraId = null
                            prefs.edit().putString("camera_id", target.cameraId).remove("physical_camera_id").apply()
                        } else Toast.makeText(context, "Camera unavailable", Toast.LENGTH_SHORT).show()
                    },
                    falseColorEnabled = monitorState.falseColor,
                    falseColorSupported = PreviewEffects.isSupported,
                    onFalseColorToggle = { monitorState.falseColor = !monitorState.falseColor },
                    videoMode = videoMode,
                    modeLocked = video.isRecording || captureInProgress,
                    onVideoModeToggle = {
                        videoMode = !videoMode
                        if (videoMode && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                ) {
                    val shutterShape = if (videoMode && video.isRecording) RoundedCornerShape(8.dp) else CircleShape
                    Box(
                        Modifier.size(if (veryCompactHeight || compactHeight) CameraTokens.Control.compactShutterDiameter else CameraTokens.Control.shutterDiameter)
                            .border(2.dp, CameraTokens.Palette.primary, shutterShape)
                            .padding(CameraTokens.Space.sm)
                            .background(Red, shutterShape)
                    ) {
                        Surface(
                            onClick = captureClick@{
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !legacyStoragePermission) {
                                    legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                    return@captureClick
                                }
                                if (videoMode) {
                                    if (video.isRecording) video.stop()
                                    else video.start(context, reportCaptureStatus)
                                }
                                else if (captureInProgress) showWaitDialog = true
                                else {
                                    val imageCapture = capture
                                    if (imageCapture == null) Toast.makeText(context, "CameraX is starting or unavailable…", Toast.LENGTH_SHORT).show()
                                    else {
                                        captureInProgress = true
                                        DebugLog.beginProcessing()
                                        captureScope.launch {
                                            for (remaining in timerSeconds downTo 1) {
                                                countdown = remaining
                                                cameraState.status = "CAPTURE IN $remaining"
                                                delay(1000)
                                            }
                                            countdown = 0
                                            if (shutterSoundEnabled) shutterSound.play(MediaActionSound.SHUTTER_CLICK)
                                            val readyCapture = imageCapture
                                            if (cameraState.hasFlash) readyCapture.flashMode = cameraState.flash.imageCaptureMode
                                            val look = lookState.look
                                            if (photoFormat == "PNG") {
                                                LookPhotoSaver.capture(
                                                    context = context,
                                                    imageCapture = readyCapture,
                                                    look = look,
                                                    noExif = noExif,
                                                    jpegQuality = jpegQuality,
                                                    adjustments = adjustments,
                                                    segmentationTarget = segmentationTarget,
                                                    signatureFrameEnabled = signatureFrameEnabled,
                                                    signatureFrameColor = signatureFrameColor,
                                                    signatureText = signatureText,
                                                    signatureFont = signatureFont,
                                                    outputFormat = Bitmap.CompressFormat.PNG,
                                                    metadataOptions = metadataOptions,
                                                    previewWidth = previewReferenceWidth,
                                                    previewHeight = previewReferenceHeight,
                                                    onStatus = reportCaptureStatus,
                                                    onProgress = { stage, value -> if (captureInProgress) { processingStage = stage; processingProgress = value } }
                                                )
                                            } else if (photoFormat == "HEIF") {
                                                LookPhotoSaver.capture(
                                                    context = context,
                                                    imageCapture = readyCapture,
                                                    look = look,
                                                    noExif = noExif,
                                                    jpegQuality = jpegQuality,
                                                    adjustments = adjustments,
                                                    segmentationTarget = segmentationTarget,
                                                    signatureFrameEnabled = signatureFrameEnabled,
                                                    signatureFrameColor = signatureFrameColor,
                                                    signatureText = signatureText,
                                                    outputFormat = Bitmap.CompressFormat.JPEG,
                                                    outputHeif = true,
                                                    metadataOptions = metadataOptions,
                                                    previewWidth = previewReferenceWidth,
                                                    previewHeight = previewReferenceHeight,
                                                    onStatus = reportCaptureStatus,
                                                    onProgress = { stage, value -> if (captureInProgress) { processingStage = stage; processingProgress = value } }
                                                )
                                            } else if (look == Look.NONE && adjustments.isDefault && segmentationTarget == SegmentationTarget.NONE && !noExif && metadataOptions.isFull && !signatureFrameEnabled) {
                                                takePlainPhoto(context, readyCapture, cameraState, noExif, reportCaptureStatus) { stage, value -> processingStage = stage; processingProgress = value }
                                            } else {
                                                LookPhotoSaver.capture(
                                                    context = context,
                                                    imageCapture = readyCapture,
                                                    look = look,
                                                    noExif = noExif,
                                                    jpegQuality = jpegQuality,
                                                    adjustments = adjustments,
                                                    segmentationTarget = segmentationTarget,
                                                    signatureFrameEnabled = signatureFrameEnabled,
                                                    signatureFrameColor = signatureFrameColor,
                                                    signatureText = signatureText,
                                                    outputFormat = Bitmap.CompressFormat.JPEG,
                                                    metadataOptions = metadataOptions,
                                                    previewWidth = previewReferenceWidth,
                                                    previewHeight = previewReferenceHeight,
                                                    onStatus = reportCaptureStatus,
                                                    onProgress = { stage, value ->
                                                        if (captureInProgress) {
                                                            processingStage = stage
                                                            processingProgress = value
                                                            DebugLog.perf("PROCESSING", "$stage ${(value * 100).toInt()}%")
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                            color = Color.Transparent, modifier = Modifier.fillMaxSize(), shape = shutterShape
                        ) {}
                    }
                }
                Text(if (countdown > 0) "●  $countdown" else cameraState.status, color = if (countdown > 0) CameraTokens.Palette.primary else Muted, fontSize = CameraTokens.Type.telemetry, letterSpacing = CameraTokens.Type.telemetryTracking, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            // Panel layer is a sibling overlay, not a Column child: it cannot participate in
            // measurement or steal height from the camera preview.
            if (panelOpen) {
                Box(
                    Modifier.fillMaxSize().background(CameraTokens.Palette.pureBlack.copy(alpha = 0.58f)).clickable {
                        showColorMixer = false
                        showLooks = false
                        showImageControls = false
                        showProfiles = false
                    }
                )
                Column(
                    Modifier.fillMaxWidth().widthIn(max = CameraTokens.Control.sheetMaxWidth)
                        .heightIn(max = this@BoxWithConstraints.maxHeight * 0.72f).align(Alignment.BottomCenter).padding(bottom = CameraTokens.Space.sm)
                        .background(CameraTokens.Palette.hudSurface, RoundedCornerShape(topStart = CameraTokens.Radius.panel, topEnd = CameraTokens.Radius.panel))
                        .border(1.dp, CameraTokens.Palette.primary.copy(alpha = 0.10f), RoundedCornerShape(topStart = CameraTokens.Radius.panel, topEnd = CameraTokens.Radius.panel))
                        .verticalScroll(rememberScrollState())
                        .padding(top = CameraTokens.Space.sm, bottom = CameraTokens.Space.md),
                    verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
                ) {
                    Box(Modifier.width(CameraTokens.Control.sheetHandleWidth).height(CameraTokens.Space.xs).align(Alignment.CenterHorizontally).background(CameraTokens.Palette.secondary, RoundedCornerShape(CameraTokens.Radius.panel)))
                    when {
                        showColorMixer -> ColorMixerScreen(value = adjustments.colorMixer, onChange = { adjustments = adjustments.copy(colorMixer = it) }, onBack = { showColorMixer = false })
                        showLooks -> LooksScreen(
                            current = lookState.look,
                            onSelect = {
                                lookState.look = it
                                lastSelectedLook = it
                                prefs.edit().putString("last_selected_look", it.name).apply()
                            },
                            onBack = { showLooks = false }
                        )
                        showImageControls -> ImageControlScreen(value = adjustments, onChange = { adjustments = it }, onReset = { adjustments = ImageAdjustments.DEFAULT }, segmentationTarget = segmentationTarget, onSegmentationTargetChange = { segmentationTarget = it }, mlKitStreaming = mlKitStreaming, onMlKitStreamingChange = { mlKitStreaming = it }, onBack = { showImageControls = false })
                        showProfiles -> ProfilesScreen(
                            profiles = profiles,
                            onExport = { exportProfilesLauncher.launch("DELUSIONS_PROFILES.json") },
                            onImport = { importProfilesLauncher.launch(arrayOf("application/json", "text/json")) },
                            currentLook = lookState.look,
                            currentAdjustments = adjustments,
                            onApply = { p -> lookState.look = p.look; lastSelectedLook = p.look; prefs.edit().putString("last_selected_look", p.look.name).apply(); adjustments = p.adjustments; showProfiles = false },
                            onSave = { name ->
                                val p = UserProfile(UUID.randomUUID().toString(), name.ifBlank { "MY PROFILE" }, lookState.look, adjustments)
                                profiles = profiles + p
                                profileStore.save(profiles)
                            },
                            onRename = { p, name ->
                                profiles = profiles.map { if (it.id == p.id) it.copy(name = name) else it }
                                profileStore.save(profiles)
                            },
                            onDuplicate = { p ->
                                val copy = p.copy(id = UUID.randomUUID().toString(), name = p.name + " COPY", favorite = false)
                                profiles = profiles + copy
                                profileStore.save(profiles)
                            },
                            onFavorite = { p ->
                                profiles = profiles.map { if (it.id == p.id) it.copy(favorite = !it.favorite) else it }
                                profileStore.save(profiles)
                            },
                            onDelete = { p ->
                                profiles = profiles.filterNot { it.id == p.id }
                                profileStore.save(profiles)
                            },
                            onBack = { showProfiles = false }
                        )
                    }
                }
            }
        }
        }
        if (showWaitDialog) {
            AlertDialog(
                onDismissRequest = { showWaitDialog = false },
                title = { Text("PLEASE WAIT") },
                text = { Text("Подождите завершения снимка. Новая операция временно недоступна.") },
                confirmButton = {
                    OpticalTextButton(onClick = { showWaitDialog = false }) { Text("OK") }
                }
            )
        }
    }
}

/** Original 0.1.0/0.1.1 save path (CameraX -> MediaStore directly), moved here unchanged. Used when no Look is active. */
private val plainPhotoExecutor = Executors.newSingleThreadExecutor()

private fun takePlainPhoto(
    context: Context,
    imageCapture: ImageCapture,
    cameraState: CameraSessionState,
    noExif: Boolean,
    onStatus: (String) -> Unit,
    onProgress: ((String, Float) -> Unit)? = null
) {
    val appContext = context.applicationContext
    val mainExecutor = ContextCompat.getMainExecutor(appContext)
    val safeProgress: ((String, Float) -> Unit)? = onProgress?.let { callback ->
        { stage, value -> mainExecutor.execute { callback(stage, value) } }
    }
    safeProgress?.invoke("CAPTURING", 0f)
    DebugLog.info("CAMERA", "Direct CameraX capture started")
    val name = "DELUSIONS_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val temp = try {
        File.createTempFile("plain_capture_", ".jpg", appContext.cacheDir)
    } catch (error: Exception) {
        cameraState.status = "CAPTURE FAILED"
        safeProgress?.invoke("FAILED", 1f)
        onStatus("CAPTURE FAILED")
        DebugLog.exception("CAMERA", "Could not create temporary capture file", error)
        return
    }

    val options = ImageCapture.OutputFileOptions.Builder(temp).build()
    imageCapture.takePicture(options, mainExecutor, object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
            safeProgress?.invoke("SAVING", 0.25f)
            DebugLog.info("STORAGE", "CameraX image received; gallery publishing queued")
            plainPhotoExecutor.execute {
                var clean: File? = null
                val ok = try {
                    val candidate = if (noExif) {
                        clean = File.createTempFile("private_", ".jpg", appContext.cacheDir)
                        check(JpegPrivacy.stripMetadata(temp, clean!!)) { "JPEG privacy filtering failed" }
                        clean!!
                    } else {
                        temp
                    }
                    com.delusions.camera.storage.GalleryStorage.save(
                        context = appContext,
                        source = candidate,
                        displayName = "$name.jpg",
                        mimeType = "image/jpeg"
                    )
                } catch (error: Exception) {
                    DebugLog.exception("STORAGE", "Direct photo save failed", error)
                    false
                } finally {
                    temp.delete()
                    clean?.delete()
                }

                mainExecutor.execute {
                    val status = when {
                        !ok -> "SAVE FAILED"
                        noExif -> "SAVED / NO EXIF"
                        else -> "SAVED"
                    }
                    cameraState.status = status
                    safeProgress?.invoke(if (ok) "COMPLETE" else "FAILED", 1f)
                    DebugLog.perf("STORAGE", "Direct photo save ${if (ok) "completed" else "failed"}")
                    onStatus(status)
                    Toast.makeText(
                        appContext,
                        when {
                            !ok -> "Save failed"
                            noExif -> "Saved without metadata"
                            else -> "Saved to Pictures/DELUSIONS"
                        },
                        if (ok) Toast.LENGTH_SHORT else Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        override fun onError(exception: ImageCaptureException) {
            temp.delete()
            safeProgress?.invoke("FAILED", 1f)
            DebugLog.error("CAMERA", "Direct capture failed: ${exception.javaClass.simpleName}")
            onStatus("CAPTURE FAILED")
            Toast.makeText(appContext, "Capture failed: ${exception.message}", Toast.LENGTH_LONG).show()
        }
    })
}

@Composable
private fun ToolButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(CameraTokens.Radius.panel)
    val tint = if (selected) Accent else CameraTokens.Palette.secondary
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(shape)
            .background(if (selected) Accent.copy(alpha = 0.16f) else Color.Transparent, shape)
            .sizeIn(minWidth = CameraTokens.Control.minimumTouchTarget, minHeight = CameraTokens.Control.minimumTouchTarget)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() } else Modifier)
            .padding(horizontal = CameraTokens.Space.xxs, vertical = CameraTokens.Space.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(CameraTokens.Control.iconVisual))
        Spacer(Modifier.height(CameraTokens.Space.xs))
        Text(label, color = tint, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.telemetryTracking, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Column(
        modifier
            .background(CameraTokens.Palette.surface, RoundedCornerShape(CameraTokens.Radius.panel))
            .border(1.dp, Hairline, RoundedCornerShape(CameraTokens.Radius.panel))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(CameraTokens.Space.sm)
    ) {
        Text(value, color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace)
        Text(label, color = Muted, fontSize = CameraTokens.Type.section, letterSpacing = CameraTokens.Type.sectionTracking)
    }
}

private fun resolutionOptionLabel(value: String): String? {
    val parts = value.split("×")
    if (parts.size != 2) return null
    val width = parts[0].toIntOrNull() ?: return null
    val height = parts[1].toIntOrNull() ?: return null
    if (width <= 0 || height <= 0) return null
    val megapixels = (width.toLong() * height.toLong() + 500_000L) / 1_000_000L
    return "$megapixels MP · $value"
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


private fun signatureFontFamily(key: String): FontFamily {
    val (family, style) = when (key) {
        "SERIF" -> "serif" to Typeface.NORMAL
        "EDITORIAL" -> "serif" to Typeface.BOLD_ITALIC
        "SANS" -> "sans-serif" to Typeface.NORMAL
        "CONDENSED" -> "sans-serif-condensed" to Typeface.NORMAL
        "TYPEWRITER" -> "serif-monospace" to Typeface.NORMAL
        "CURSIVE" -> "cursive" to Typeface.NORMAL
        "HAND" -> "casual" to Typeface.NORMAL
        "GOTHIC" -> "fantasy" to Typeface.NORMAL
        "CASUAL" -> "sans-serif-black" to Typeface.NORMAL
        "MONO" -> "monospace" to Typeface.NORMAL
        else -> "cursive" to Typeface.NORMAL
    }
    return FontFamily(Typeface.create(family, style))
}

@Composable
private fun SettingsScreen(
    showGrid: Boolean,
    gridOpacity: Float,
    gridColor: Int,
    showCrosshair: Boolean,
    showHorizon: Boolean,
    noExif: Boolean,
    metadataOptions: MetadataOptions,
    onMetadataDateTimeChange: (Boolean) -> Unit,
    onMetadataCameraChange: (Boolean) -> Unit,
    onMetadataLocationChange: (Boolean) -> Unit,
    onMetadataAdditionalChange: (Boolean) -> Unit,
    jpegQuality: Int,
    currentLook: Look,
    currentAdjustments: ImageAdjustments,
    photoFormat: String,
    onPhotoFormatChange: (String) -> Unit,
    resolutionOptions: List<String>,
    selectedResolution: String,
    actualCaptureResolution: String,
    onResolutionChange: (String) -> Unit,
    timerSeconds: Int,
    shutterSoundEnabled: Boolean,
    signatureFrameEnabled: Boolean,
    signatureFrameColor: String,
    signatureText: String,
    signatureFont: String,
    onSignatureFontChange: (String) -> Unit,
    onSignatureFrameEnabledChange: (Boolean) -> Unit,
    onSignatureFrameColorChange: (String) -> Unit,
    onSignatureTextChange: (String) -> Unit,
    onShutterSoundChange: (Boolean) -> Unit,
    onJpegQualityChange: (Int) -> Unit,
    onTimerChange: (Int) -> Unit,
    onNoExifChange: (Boolean) -> Unit,
    onGridChange: (Boolean) -> Unit,
    onGridOpacityChange: (Float) -> Unit,
    onGridColorChange: (Int) -> Unit,
    onCrosshairChange: (Boolean) -> Unit,
    onHorizonChange: (Boolean) -> Unit,
    onOpenDebug: () -> Unit,
    onResetDefaults: () -> Unit,
    onBack: () -> Unit
 ) {
    val haptics = LocalHapticFeedback.current
    var confirmReset by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState())
            .padding(horizontal = CameraTokens.Space.lg, vertical = CameraTokens.Space.md),
        verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xxs)) {
                Text("SETTINGS", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.hudPrimary, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking)
                Text("DELUSIONS  /  DEVICE CONFIGURATION", color = Muted, fontSize = CameraTokens.Type.telemetry, letterSpacing = CameraTokens.Type.telemetryTracking)
            }
            OpticalTextButton(onClick = onBack) { Text("DONE", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry) }
        }

        Column(
            Modifier.fillMaxWidth()
                .background(CameraTokens.Palette.surface, RoundedCornerShape(CameraTokens.Radius.preview))
                .border(1.dp, Hairline, RoundedCornerShape(CameraTokens.Radius.preview))
                .padding(CameraTokens.Space.lg),
            verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
        ) {
            Text("THE DARKROOM", color = CameraTokens.Palette.secondary, fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace, letterSpacing = CameraTokens.Type.telemetryTracking)
            Text("Make every frame\nyours.", color = CameraTokens.Palette.primary, fontSize = 27.sp, lineHeight = 31.sp, fontWeight = FontWeight.SemiBold)
            Text("Capture, output and signature controls in one place.", color = Muted, fontSize = CameraTokens.Type.telemetry)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("ACTIVE LOOK", color = Muted, fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace)
                Text(currentLook.label.uppercase(), color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace)
            }
        }

        SettingsSectionTitle("CAPTURE & OUTPUT")
        Column(verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
            Text("FILE FORMAT", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.Medium)
            var formatMenuExpanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(
                    onClick = { formatMenuExpanded = true },
                    modifier = Modifier.heightIn(min = CameraTokens.Control.minimumTouchTarget),
                    shape = RoundedCornerShape(CameraTokens.Radius.panel),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CameraTokens.Palette.primary),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CameraTokens.Palette.hairline),
                    contentPadding = PaddingValues(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.sm)
                ) { Text(photoFormat, fontSize = CameraTokens.Type.telemetry) }
                DropdownMenu(
                    expanded = formatMenuExpanded,
                    onDismissRequest = { formatMenuExpanded = false },
                    modifier = Modifier.background(CameraTokens.Palette.surface, RoundedCornerShape(CameraTokens.Radius.panel))
                        .border(1.dp, CameraTokens.Palette.hairline, RoundedCornerShape(CameraTokens.Radius.panel)),
                    containerColor = CameraTokens.Palette.surface,
                    tonalElevation = 0.dp
                ) {
                    (listOf("JPEG", "PNG") + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) listOf("HEIF") else emptyList()).forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                onPhotoFormatChange(option)
                                formatMenuExpanded = false
                            }
                        )
                    }
                }
            }
            Text(when (photoFormat) { "PNG" -> "Lossless PNG"; "HEIF" -> "HEIF · encoded from processed image"; else -> "JPEG · adjustable quality and metadata" }, color = Muted, fontSize = CameraTokens.Type.telemetry)
        }
        Column(verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
            Text("PHOTO RESOLUTION", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.Medium)
            var resolutionMenuExpanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(
                    onClick = { resolutionMenuExpanded = true },
                    modifier = Modifier.heightIn(min = CameraTokens.Control.minimumTouchTarget),
                    shape = RoundedCornerShape(CameraTokens.Radius.panel),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CameraTokens.Palette.primary),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CameraTokens.Palette.hairline),
                    contentPadding = PaddingValues(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.sm)
                ) { Text(selectedResolution, fontSize = CameraTokens.Type.telemetry) }
                DropdownMenu(
                    expanded = resolutionMenuExpanded,
                    onDismissRequest = { resolutionMenuExpanded = false },
                    modifier = Modifier.background(CameraTokens.Palette.surface, RoundedCornerShape(CameraTokens.Radius.panel))
                        .border(1.dp, CameraTokens.Palette.hairline, RoundedCornerShape(CameraTokens.Radius.panel)),
                    containerColor = CameraTokens.Palette.surface,
                    tonalElevation = 0.dp
                ) {
                    resolutionOptions.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                onResolutionChange(option)
                                resolutionMenuExpanded = false
                            }
                        )
                    }
                }
            }
            Text("REQUESTED  $selectedResolution    ·    ACTUAL  $actualCaptureResolution", color = Muted, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace)
            Text("Options are discovered from this camera's advertised JPEG sizes. CameraX confirms the selected size when binding; unsupported combinations fall back to AUTO and report the actual size.", color = Muted, fontSize = CameraTokens.Type.telemetry)
        }
        if (photoFormat != "PNG") {
            Column(verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xxs)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (photoFormat == "HEIF") "HEIF QUALITY" else "JPEG QUALITY", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.Medium)
                    Text("$jpegQuality%", color = Muted, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace)
                }
                OpticalSlider(label = "JPEG QUALITY", value = jpegQuality.toFloat(), valueRange = 50f..100f,
                    onValueChange = { onJpegQualityChange(it.toInt().coerceIn(50, 100)) })
            }
        }
        SettingToggle("SHUTTER SOUND", "Play a shutter click when taking a photo", shutterSoundEnabled, onShutterSoundChange)
        Column(verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
            Text("SELF TIMER", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.Medium)
            Row(horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)) {
                listOf(0, 3, 5, 10).forEach { seconds ->
                    MonoChoiceChip(label = if (seconds == 0) "OFF" else "${seconds}s", selected = timerSeconds == seconds, onClick = { onTimerChange(seconds) })
                }
            }
        }

        SettingsSectionTitle("SIGNATURE FRAME")
        SettingToggle("SIGNATURE FRAME", "Add a Delusions instant-photo border to exported photos", signatureFrameEnabled, onSignatureFrameEnabledChange)
        if (signatureFrameEnabled) {
            Column(
                Modifier.fillMaxWidth()
                    .background(CameraTokens.Palette.surface, RoundedCornerShape(CameraTokens.Radius.panel))
                    .border(1.dp, Hairline, RoundedCornerShape(CameraTokens.Radius.panel))
                    .padding(CameraTokens.Space.md),
                verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)
            ) {
                Text("FRAME FINISH", color = CameraTokens.Palette.secondary, fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace, letterSpacing = CameraTokens.Type.telemetryTracking)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)) {
                    listOf("WHITE", "BLACK").forEach { finish ->
                        val selected = signatureFrameColor == finish
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(CameraTokens.Radius.panel))
                                .background(if (selected) CameraTokens.Palette.surfaceRaised else Color.Transparent)
                                .border(if (selected) 1.dp else 0.5.dp, if (selected) CameraTokens.Palette.primary else Hairline, RoundedCornerShape(CameraTokens.Radius.panel))
                                .clickable { onSignatureFrameColorChange(finish) }
                                .padding(CameraTokens.Space.sm),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(Modifier.fillMaxWidth().height(78.dp).background(if (finish == "WHITE") Color(0xFFEDEBE6) else Color(0xFF090909), RoundedCornerShape(2.dp)).padding(7.dp)) {
                                Box(Modifier.fillMaxSize().background(Color(0xFF777777)))
                                Text("PHOTO", Modifier.align(Alignment.BottomCenter), color = if (finish == "WHITE") Color.Black else Color.White, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
                            }
                            Text(if (finish == "WHITE") "CLASSIC / WHITE" else "DARKROOM / BLACK", color = if (selected) CameraTokens.Palette.primary else Muted, fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                Text("AUTHOR SIGNATURE", color = CameraTokens.Palette.secondary, fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace, letterSpacing = CameraTokens.Type.telemetryTracking)
                OutlinedTextField(
                    value = signatureText,
                    onValueChange = { onSignatureTextChange(it.take(32)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = signatureFontFamily(signatureFont), fontSize = 22.sp, color = CameraTokens.Palette.primary),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CameraTokens.Palette.primary,
                        unfocusedBorderColor = Hairline,
                        cursorColor = CameraTokens.Palette.primary
                    )
                )
                Text("TYPEFACE", color = CameraTokens.Palette.secondary, fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace, letterSpacing = CameraTokens.Type.telemetryTracking)
                val signatureFonts = listOf("SERIF" to "CLASSIC SERIF", "EDITORIAL" to "EDITORIAL", "SANS" to "MODERN SANS", "CONDENSED" to "CONDENSED", "TYPEWRITER" to "TYPEWRITER", "CURSIVE" to "CURSIVE", "HAND" to "HANDWRITTEN", "GOTHIC" to "BLACKLETTER", "CASUAL" to "CASUAL", "MONO" to "MONOSPACE")
                Column(verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
                    signatureFonts.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
                            pair.forEach { (key, label) ->
                                val selected = signatureFont == key
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(CameraTokens.Radius.panel))
                                    .background(if (selected) CameraTokens.Palette.surfaceRaised else Color.Transparent)
                                    .border(1.dp, if (selected) CameraTokens.Palette.primary else Hairline, RoundedCornerShape(CameraTokens.Radius.panel))
                                    .clickable { onSignatureFontChange(key) }.padding(CameraTokens.Space.sm),
                                    verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xxs)) {
                                    Text("Made with Delusions®", fontFamily = signatureFontFamily(key), fontSize = 17.sp,
                                        color = CameraTokens.Palette.primary, maxLines = 1)
                                    Text(label, color = if (selected) CameraTokens.Palette.primary else Muted,
                                        fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
                Text("The selected style is applied to exported frames.", color = Muted, fontSize = CameraTokens.Type.telemetry)
            }
        }

        SettingsSectionTitle("METADATA CONTROL")
        SettingToggle("REMOVE DESCRIPTIVE METADATA", "Remove selected descriptive EXIF categories from the exported image", noExif, onNoExifChange)
        if (!noExif) {
            SettingToggle("DATE & TIME", "Capture date and original date", metadataOptions.dateTime, onMetadataDateTimeChange)
            SettingToggle("CAMERA INFORMATION", "Camera, lens, exposure, ISO and focal length", metadataOptions.cameraInfo, onMetadataCameraChange)
            SettingToggle("LOCATION / GPS", "Coordinates, altitude and GPS timestamps", metadataOptions.location, onMetadataLocationChange)
            SettingToggle("ADDITIONAL", "Author, copyright, descriptions and software tags", metadataOptions.additional, onMetadataAdditionalChange)
        } else {
            Text("Individual metadata preferences are preserved and will return when removal is disabled.", color = Muted, fontSize = CameraTokens.Type.telemetry)
        }
        Text("Color profile and normalized orientation remain technical image data.", color = Muted, fontSize = CameraTokens.Type.telemetry)

        SettingsSectionTitle("VIEWFINDER")
        SettingToggle("RULE OF THIRDS", "Composition grid · never included in saved photos", showGrid, onGridChange)
        if (showGrid) {
            Text("GRID OPACITY · ${(gridOpacity * 100).toInt()}%", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry)
            OpticalSlider(label = "GRID OPACITY", value = gridOpacity, valueRange = 0.1f..1f, onValueChange = onGridOpacityChange)
            Text("GRID COLOR", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry)
            Row(horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)) {
                listOf(CameraTokens.Palette.primary, Color.Yellow, Color.Cyan, Color.Red).forEach { swatch ->
                    Box(
                        Modifier.size(CameraTokens.Control.minimumTouchTarget)
                            .semantics { contentDescription = "Grid guide color"; role = Role.Button }
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onGridColorChange(swatch.toArgb())
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier.size(CameraTokens.Control.gridSwatch).background(swatch, RoundedCornerShape(CameraTokens.Radius.panel))
                                .border(
                                    if (gridColor == swatch.toArgb()) 2.dp else 1.dp,
                                    CameraTokens.Palette.primary,
                                    RoundedCornerShape(CameraTokens.Radius.panel)
                                )
                        )
                    }
                }
            }
        }
        SettingToggle("CENTER CROSSHAIR", "Center alignment guide", showCrosshair, onCrosshairChange)
        SettingToggle("HORIZON LEVEL", "Sensor-based roll indicator · availability depends on device sensors", showHorizon, onHorizonChange)

        SettingsSectionTitle("DIAGNOSTICS")
        OutlinedButton(onClick = onOpenDebug, modifier = Modifier.fillMaxWidth().heightIn(min = CameraTokens.Control.minimumTouchTarget)) { Text("OPEN DEBUG CONSOLE") }
        OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.fillMaxWidth().heightIn(min = CameraTokens.Control.minimumTouchTarget)) { Text("RESET ALL SETTINGS TO DEFAULTS") }
        if (confirmReset) {
            AlertDialog(
                onDismissRequest = { confirmReset = false },
                title = { Text("RESET SETTINGS?") },
                text = { Text("Capture, metadata and viewfinder preferences will return to their defaults. Camera selection and LOOK memory will be kept.") },
                confirmButton = { OpticalTextButton(onClick = { onResetDefaults(); confirmReset = false }) { Text("RESET") } },
                dismissButton = { OpticalTextButton(onClick = { confirmReset = false }) { Text("CANCEL") } }
            )
        }
        Spacer(Modifier.height(CameraTokens.Space.sm))
    }
}

@Composable
private fun DebugConsoleScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(DebugLog.snapshot()) }
    var query by remember { mutableStateOf("") }
    var level by remember { mutableStateOf("ALL") }
    var profilingMode by remember { mutableStateOf(DebugLog.getProfilingMode()) }
    var profilingOptions by remember { mutableStateOf(DebugLog.getProfilingOptions()) }
    fun updateProfilingOptions(next: ProfilingOptions) {
        profilingOptions = next
        DebugLog.setProfilingOptions(next)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(DebugLog.exportText()) }
                    ?: error("Cannot open export destination")
            }.onSuccess { Toast.makeText(context, "Debug log exported", Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            entries = DebugLog.snapshot()
            delay(500)
        }
    }
    val visible = entries.filter {
        (level == "ALL" || it.level.name == level) &&
            (query.isBlank() || it.message.contains(query, true) || it.category.contains(query, true))
    }
    Column(
        Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState())
            .padding(horizontal = CameraTokens.Space.lg, vertical = CameraTokens.Space.md),
        verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("DEBUG CONSOLE", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.hudPrimary, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.sectionTracking)
                Text("BUILD ${BuildConfig.VERSION_NAME} · ANDROID ${Build.VERSION.SDK_INT} · ${DebugLog.totalEntryCount()} EVENTS", color = Muted, fontSize = CameraTokens.Type.micro)
            }
            OpticalTextButton(onClick = onBack) { Text("DONE", color = CameraTokens.Palette.primary) }
        }
        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("SEARCH LOGS") })
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
            listOf("ALL", "INFO", "WARN", "ERROR", "PERF").forEach { item ->
                MonoChoiceChip(label = item, selected = level == item, onClick = { level = item })
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
            Text("PIPELINE PROFILING", color = Muted, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.telemetryTracking)
            Row(horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)) {
                ProfilingMode.values().forEach { item ->
                    MonoChoiceChip(label = if (item == ProfilingMode.NORMAL) "NORMAL" else "DEEP PROFILING", selected = profilingMode == item, onClick = { profilingMode = item; DebugLog.setProfilingMode(item) })
                }
            }
            Text(DebugLog.deviceSummary(), color = Muted, fontSize = CameraTokens.Type.micro)
        }
        Text("DIAGNOSTIC CATEGORIES", color = Muted, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.telemetryTracking)
        SettingToggle("PIPELINE", "Capture stages, queues and processing flow", profilingOptions.pipeline) {
            updateProfilingOptions(profilingOptions.copy(pipeline = it))
        }
        SettingToggle("PIXEL COUNTERS", "Pixel totals, throughput and block counters", profilingOptions.pixelCounters) {
            updateProfilingOptions(profilingOptions.copy(pixelCounters = it))
        }
        SettingToggle("PIXEL TRACE", "Record source/output values at one selected pixel", profilingOptions.pixelTrace) {
            updateProfilingOptions(profilingOptions.copy(pixelTrace = it))
        }
        if (profilingOptions.pixelTrace) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)) {
                OutlinedTextField(
                    value = if (profilingOptions.tracePixelX < 0) "" else profilingOptions.tracePixelX.toString(),
                    onValueChange = { value ->
                        val parsed = value.toIntOrNull()?.coerceAtLeast(0) ?: -1
                        updateProfilingOptions(profilingOptions.copy(tracePixelX = parsed))
                    },
                    modifier = Modifier.weight(1f), singleLine = true, label = { Text("TRACE PIXEL X") }
                )
                OutlinedTextField(
                    value = if (profilingOptions.tracePixelY < 0) "" else profilingOptions.tracePixelY.toString(),
                    onValueChange = { value ->
                        val parsed = value.toIntOrNull()?.coerceAtLeast(0) ?: -1
                        updateProfilingOptions(profilingOptions.copy(tracePixelY = parsed))
                    },
                    modifier = Modifier.weight(1f), singleLine = true, label = { Text("TRACE PIXEL Y") }
                )
            }
            Text("Coordinates are zero-based. The pixel must be inside the captured image.", color = Muted, fontSize = CameraTokens.Type.micro)
        }
        SettingToggle("MEMORY", "Heap, native allocation and garbage collection", profilingOptions.memory) {
            updateProfilingOptions(profilingOptions.copy(memory = it))
        }
        SettingToggle("THREADS", "Thread CPU time and worker/task diagnostics", profilingOptions.threads) {
            updateProfilingOptions(profilingOptions.copy(threads = it))
        }
        SettingToggle("EFFECT INTERNALS", "Per-effect timing and internal processing stages", profilingOptions.effectInternals) {
            updateProfilingOptions(profilingOptions.copy(effectInternals = it))
        }
        SettingToggle("OUTPUT", "Encoding, metadata and gallery write diagnostics", profilingOptions.output) {
            updateProfilingOptions(profilingOptions.copy(output = it))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)) {
            OutlinedButton(onClick = {
                val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clip.setPrimaryClip(ClipData.newPlainText("DELUSIONS DEBUG LOG", DebugLog.exportText()))
                Toast.makeText(context, "All logs copied", Toast.LENGTH_SHORT).show()
            }, modifier = Modifier.weight(1f).heightIn(min = CameraTokens.Control.minimumTouchTarget)) { Text("COPY ALL") }
            OutlinedButton(onClick = { exportLauncher.launch(DebugLog.exportFileName()) }, modifier = Modifier.weight(1f).heightIn(min = CameraTokens.Control.minimumTouchTarget)) { Text("EXPORT TXT") }
            OutlinedButton(onClick = { DebugLog.clear(); entries = emptyList() }, modifier = Modifier.weight(1f).heightIn(min = CameraTokens.Control.minimumTouchTarget)) { Text("CLEAR") }
        }
        Text("SHOWING ${visible.size} / ${DebugLog.totalEntryCount()} TOTAL · UI LIMIT 1500", color = Muted, fontSize = CameraTokens.Type.micro)
        if (visible.isEmpty()) {
            Text("NO LOG ENTRIES", color = Muted, fontSize = CameraTokens.Type.telemetry, modifier = Modifier.padding(vertical = CameraTokens.Space.xl))
        } else {
            visible.asReversed().forEach { entry ->
                Column(Modifier.fillMaxWidth().background(CameraTokens.Palette.surface, RoundedCornerShape(CameraTokens.Radius.preview)).padding(CameraTokens.Space.sm), verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm), verticalAlignment = Alignment.CenterVertically) {
                        val tint = when (entry.level) { DebugLevel.ERROR -> CameraTokens.Palette.primary; DebugLevel.WARN -> CameraTokens.Palette.warning; DebugLevel.PERF -> CameraTokens.Palette.performance; else -> CameraTokens.Palette.secondary }
                        Text(entry.level.name, color = tint, fontSize = CameraTokens.Type.micro, fontWeight = FontWeight.Bold)
                        Text(entry.category, color = Muted, fontSize = CameraTokens.Type.micro)
                        Spacer(Modifier.weight(1f))
                        Text(java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(entry.timestamp)), color = Muted, fontSize = CameraTokens.Type.micro)
                    }
                    SelectionContainer { Text(entry.message, color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry) }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Column(verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
        Spacer(Modifier.height(CameraTokens.Space.md))
        Text(title.uppercase(), color = CameraTokens.Palette.secondary, fontSize = CameraTokens.Type.micro, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, letterSpacing = 1.8.sp)
        Divider(color = Hairline, thickness = 1.dp)
    }
}

@Composable
private fun SettingsInfoRow(label: String, value: String, detail: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xxs)) {
            Text(label, color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.Medium)
            Text(detail, color = Muted, fontSize = CameraTokens.Type.telemetry)
        }
        Text(value, color = Muted, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace)
    }
}


@Composable
private fun MonoChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(CameraTokens.Radius.panel)
    Row(
        modifier = Modifier
            .sizeIn(minWidth = CameraTokens.Control.minimumTouchTarget, minHeight = CameraTokens.Control.minimumTouchTarget)
            .clip(shape)
            .background(if (selected) CameraTokens.Palette.primary else CameraTokens.Palette.surface)
            .border(
                1.dp,
                if (selected) CameraTokens.Palette.primary else CameraTokens.Palette.hairline,
                shape
            )
            .clickable(role = Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .padding(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = if (selected) CameraTokens.Palette.darkAccentContent else CameraTokens.Palette.secondary,
            fontSize = CameraTokens.Type.section,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            fontFamily = FontFamily.Monospace,
            maxLines = 1
        )
    }
}

@Composable
private fun SettingToggle(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .background(CameraTokens.Palette.surface, RoundedCornerShape(CameraTokens.Radius.panel))
            .border(1.dp, Hairline, RoundedCornerShape(CameraTokens.Radius.panel))
            .padding(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.sm),
        horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xxs)) {
            Text(title, color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.Medium)
            Text(description, color = Muted, fontSize = CameraTokens.Type.telemetry)
        }
        OpticalToggle(checked = checked, onCheckedChange = onCheckedChange)
    }
}


@Composable
private fun ImageControlScreen(
    value: ImageAdjustments,
    onChange: (ImageAdjustments) -> Unit,
    onReset: () -> Unit,
    segmentationTarget: SegmentationTarget,
    onSegmentationTargetChange: (SegmentationTarget) -> Unit,
    mlKitStreaming: Boolean,
    onMlKitStreamingChange: (Boolean) -> Unit,
    onBack: () -> Unit
 ) {
    val haptics = LocalHapticFeedback.current
    val parameters = listOf("Exposure", "Contrast", "Saturation", "Temperature", "Tint", "Highlights", "Shadows", "Sharpness", "Grain", "Vignette")
    var selected by remember { mutableStateOf("Exposure") }
    val current = when (selected) {
        "Exposure" -> value.exposure
        "Contrast" -> value.contrast
        "Saturation" -> value.saturation
        "Temperature" -> value.temperature
        "Tint" -> value.tint
        "Highlights" -> value.highlights
        "Shadows" -> value.shadows
        "Sharpness" -> value.sharpness
        "Grain" -> value.grain
        else -> value.vignette
    }
    val bounds = when (selected) {
        "Exposure" -> -2f..2f
        "Contrast" -> .5f..1.5f
        "Saturation" -> 0f..2f
        else -> if (selected == "Sharpness" || selected == "Grain" || selected == "Vignette") 0f..1f else -1f..1f
    }
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = CameraTokens.Space.lg, vertical = CameraTokens.Space.md),
        verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("IMAGE CONTROL", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.hudPrimary, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OpticalTextButton(onClick = onReset, contentPadding = PaddingValues(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.zero)) { Text("RESET", color = Muted, fontSize = CameraTokens.Type.telemetry) }
                OpticalTextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.zero)) { Text("DONE", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry) }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
            parameters.forEach { parameter ->
                val active = selected == parameter
                Surface(
                    onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); selected = parameter },
                    modifier = Modifier.heightIn(min = CameraTokens.Control.minimumTouchTarget),
                    color = if (active) Accent else Chip,
                    contentColor = if (active) OnAccent else CameraTokens.Palette.secondary,
                    shape = RoundedCornerShape(CameraTokens.Radius.panel),
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (active) Accent else Hairline)
                ) {
                    Text(parameter.uppercase(), modifier = Modifier.padding(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.sm), fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace, maxLines = 1, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(selected.uppercase(), color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.Medium, letterSpacing = CameraTokens.Type.telemetryTracking)
            Text(String.format(Locale.US, "%.2f", current), color = Accent, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
        }
        OpticalSlider(
            label = selected.uppercase(),
            value = current.coerceIn(bounds.start, bounds.endInclusive),
            valueRange = bounds,
            onValueChange = { v ->
                onChange(when (selected) {
                    "Exposure" -> value.copy(exposure = v)
                    "Contrast" -> value.copy(contrast = v)
                    "Saturation" -> value.copy(saturation = v)
                    "Temperature" -> value.copy(temperature = v)
                    "Tint" -> value.copy(tint = v)
                    "Highlights" -> value.copy(highlights = v)
                    "Shadows" -> value.copy(shadows = v)
                    "Sharpness" -> value.copy(sharpness = v)
                    "Grain" -> value.copy(grain = v)
                    else -> value.copy(vignette = v)
                })
            }
        )
        Divider(color = Hairline)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xxs)) {
                Text("ML KIT · LIVE SEGMENTATION", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry, fontWeight = FontWeight.SemiBold)
                Text(if (mlKitStreaming) "STREAMING ENABLED" else "STREAMING PAUSED", color = Muted, fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace)
            }
            Switch(checked = mlKitStreaming, onCheckedChange = onMlKitStreamingChange)
        }
        Text("CAPTURE REGION", color = Muted, fontSize = CameraTokens.Type.micro, letterSpacing = CameraTokens.Type.telemetryTracking)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)) {
            listOf(SegmentationTarget.NONE, SegmentationTarget.PERSON, SegmentationTarget.BACKGROUND).forEach { target ->
                val active = segmentationTarget == target
                Surface(
                    onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSegmentationTargetChange(target) },
                    modifier = Modifier.weight(1f).heightIn(min = CameraTokens.Control.minimumTouchTarget),
                    color = if (active) Accent else Chip,
                    contentColor = if (active) OnAccent else Muted,
                    shape = RoundedCornerShape(CameraTokens.Radius.panel),
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (active) Accent else Hairline)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = CameraTokens.Space.xs, vertical = CameraTokens.Space.sm)) {
                        Text(when (target) { SegmentationTarget.NONE -> "OFF"; SegmentationTarget.PERSON -> "PERSON"; SegmentationTarget.BACKGROUND -> "BG" }, fontSize = CameraTokens.Type.micro, fontFamily = FontFamily.Monospace, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun AdjustmentSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    low: String,
    high: String,
    onChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label.uppercase(), color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry)
            Text(String.format(Locale.US, "%.2f", value), color = Muted, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace)
        }
        OpticalSlider(label = label, value = value, valueRange = min..max, onValueChange = onChange)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(low, color = Muted, fontSize = CameraTokens.Type.telemetry)
            Text(high, color = Muted, fontSize = CameraTokens.Type.telemetry)
        }
    }
}


@Composable
private fun ColorMixerScreen(value: com.delusions.camera.look.ColorMixerSettings, onChange: (com.delusions.camera.look.ColorMixerSettings) -> Unit, onBack: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    var selectedRange by remember { mutableStateOf(ColorRange.RED) }
    var selectedParameter by remember { mutableStateOf("SATURATION") }
    fun colorFor(range: ColorRange) = when (range) {
        ColorRange.RED -> Color(0xFFFF453A)
        ColorRange.ORANGE -> Color(0xFFFF9F0A)
        ColorRange.YELLOW -> Color(0xFFFFD60A)
        ColorRange.GREEN -> Color(0xFF30D158)
        ColorRange.CYAN -> Color(0xFF64D2FF)
        ColorRange.BLUE -> Color(0xFF0A84FF)
        ColorRange.PURPLE -> Color(0xFFBF5AF2)
        ColorRange.MAGENTA -> Color(0xFFFF375F)
    }
    val a = value.adjustment(selectedRange)
    val current = when (selectedParameter) {
        "HUE" -> a.hue
        "SATURATION" -> a.saturation
        else -> a.luminance
    }
    val range = if (selectedParameter == "HUE") -180f..180f else -1f..1f
    val suffix = if (selectedParameter == "HUE") "°" else ""
    val swatch = colorFor(selectedRange)
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = CameraTokens.Space.lg, vertical = CameraTokens.Space.md),
        verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("COLOR MIXER", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.hudPrimary, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OpticalTextButton(onClick = { onChange(value.update(selectedRange, com.delusions.camera.look.ColorRangeAdjustment())) }, contentPadding = PaddingValues(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.zero)) { Text("RESET", color = Muted, fontSize = CameraTokens.Type.telemetry) }
                OpticalTextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.zero)) { Text("DONE", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry) }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.md), verticalAlignment = Alignment.CenterVertically) {
            ColorRange.values().forEach { item ->
                val active = selectedRange == item
                val color = colorFor(item)
                Column(
                    modifier = Modifier.size(CameraTokens.Control.minimumTouchTarget).semantics { contentDescription = item.label; role = Role.Button }.clickable(role = Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); selectedRange = item }.padding(vertical = CameraTokens.Space.xxs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        Modifier.size(if (active) CameraTokens.Control.gridSwatch else CameraTokens.Control.colorSwatchInactive)
                            .background(color, RoundedCornerShape(CameraTokens.Radius.panel))
                            .then(if (active) Modifier.border(2.dp, CameraTokens.Palette.primary, RoundedCornerShape(CameraTokens.Radius.panel)) else Modifier)
                    )
                    Box(Modifier.width(if (active) CameraTokens.Control.colorRangeMarkActive else CameraTokens.Control.colorRangeMarkInactive).height(CameraTokens.Control.colorRangeMarkHeight).background(if (active) CameraTokens.Palette.primary else Color.Transparent, RoundedCornerShape(CameraTokens.Radius.indicator)))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(selectedRange.label.uppercase(), color = swatch, fontSize = CameraTokens.Type.telemetry, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.telemetryTracking)
            Spacer(Modifier.weight(1f))
            listOf("HUE", "SATURATION", "LUMINANCE").forEach { item ->
                val active = selectedParameter == item
                Text(
                    item,
                    modifier = Modifier.padding(start = CameraTokens.Space.xs).sizeIn(minWidth = CameraTokens.Control.minimumTouchTarget, minHeight = CameraTokens.Control.minimumTouchTarget).background(if (active) CameraTokens.Palette.primary else CameraTokens.Palette.surfaceRaised, RoundedCornerShape(CameraTokens.Radius.panel)).clickable(role = Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); selectedParameter = item }.padding(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.xs),
                    color = if (active) Bg else Muted,
                    fontSize = CameraTokens.Type.telemetry,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(selectedParameter, color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry)
            Text(String.format(Locale.US, if (suffix.isEmpty()) "%.2f" else "%.0f%s", current, suffix), color = Muted, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace)
        }
        OpticalSlider(
            label = "${selectedRange.label} ${selectedParameter}",
            value = current.coerceIn(range.start, range.endInclusive),
            valueRange = range,
            onValueChange = { v ->
                val updated = when (selectedParameter) {
                    "HUE" -> a.copy(hue = v)
                    "SATURATION" -> a.copy(saturation = v)
                    else -> a.copy(luminance = v)
                }
                onChange(value.update(selectedRange, updated))
            }
        )
    }
}

@Composable
private fun ProfilesScreen(
    profiles: List<UserProfile>,
    onExport: () -> Unit,
    onImport: () -> Unit,
    currentLook: Look,
    currentAdjustments: ImageAdjustments,
    onApply: (UserProfile) -> Unit,
    onSave: (String) -> Unit,
    onFavorite: (UserProfile) -> Unit,
    onRename: (UserProfile, String) -> Unit,
    onDuplicate: (UserProfile) -> Unit,
    onDelete: (UserProfile) -> Unit,
    onBack: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<UserProfile?>(null) }
    var renameValue by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = CameraTokens.Space.lg, vertical = CameraTokens.Space.md),
        verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xxs)) {
                Text("PROFILES", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.hudPrimary, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking)
                Text("${profiles.size} SAVED · CURRENT ${currentLook.label.uppercase()}", color = Muted, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace, letterSpacing = CameraTokens.Type.telemetryTracking)
            }
            OpticalTextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.zero)) { Text("DONE", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text("New profile name", fontSize = CameraTokens.Type.telemetry) },
                singleLine = true,
                modifier = Modifier.weight(1f).heightIn(min = CameraTokens.Control.minimumTouchTarget),
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = CameraTokens.Type.telemetry),
            )
            Button(onClick = { if (name.isNotBlank()) onSave(name.trim()); name = "" }, contentPadding = PaddingValues(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.sm)) { Text("SAVE", fontSize = CameraTokens.Type.telemetry) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)) {
            OutlinedButton(
                onClick = onExport,
                modifier = Modifier.weight(1f).heightIn(min = CameraTokens.Control.minimumTouchTarget),
                contentPadding = PaddingValues(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.xs)
            ) { Text("EXPORT BACKUP", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry) }
            OutlinedButton(
                onClick = onImport,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = CameraTokens.Space.sm, vertical = CameraTokens.Space.xs)
            ) { Text("IMPORT BACKUP", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry) }
        }
        if (profiles.isEmpty()) {
            Text("NO SAVED PROFILES YET", color = Muted, fontSize = CameraTokens.Type.telemetry, modifier = Modifier.padding(vertical = CameraTokens.Space.sm))
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.sm)) {
                profiles.forEach { profile ->
                    Column(
                        Modifier.width(CameraTokens.Control.profileCardWidth).background(CameraTokens.Palette.surfaceRaised, RoundedCornerShape(CameraTokens.Radius.preview))
                            .border(1.dp, Hairline, RoundedCornerShape(CameraTokens.Radius.preview)).padding(CameraTokens.Space.sm),
                        verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xxs)) {
                                Text(profile.name, color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry, maxLines = 1)
                                Text(profile.look.label.uppercase(), color = Muted, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace, maxLines = 1)
                            }
                            OpticalTextButton(onClick = { onFavorite(profile) }, contentPadding = PaddingValues(CameraTokens.Space.xxs)) { Text(if (profile.favorite) "★" else "☆", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry) }
                        }
                        Button(onClick = { onApply(profile) }, modifier = Modifier.fillMaxWidth().heightIn(min = CameraTokens.Control.minimumTouchTarget), contentPadding = PaddingValues(0.dp)) { Text("APPLY", fontSize = CameraTokens.Type.telemetry) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            OpticalTextButton(onClick = { renameTarget = profile; renameValue = profile.name }, contentPadding = PaddingValues(CameraTokens.Space.xxs)) { Text("RENAME", color = Muted, fontSize = CameraTokens.Type.telemetry) }
                            OpticalTextButton(onClick = { onDuplicate(profile) }, contentPadding = PaddingValues(CameraTokens.Space.xxs)) { Text("COPY", color = Muted, fontSize = CameraTokens.Type.telemetry) }
                            OpticalTextButton(onClick = { onDelete(profile) }, contentPadding = PaddingValues(CameraTokens.Space.xxs)) { Text("DELETE", color = Muted, fontSize = CameraTokens.Type.telemetry) }
                        }
                    }
                }
            }
        }
    }
    renameTarget?.let { target ->
        AlertDialog(onDismissRequest = { renameTarget = null }, title = { Text("RENAME PROFILE") },
            text = { OutlinedTextField(value = renameValue, onValueChange = { renameValue = it }, singleLine = true) },
            confirmButton = { OpticalTextButton(onClick = { if (renameValue.isNotBlank()) onRename(target, renameValue.trim()); renameTarget = null }) { Text("SAVE") } },
            dismissButton = { OpticalTextButton(onClick = { renameTarget = null }) { Text("CANCEL") } })
    }
}

@Composable
private fun LooksScreen(
    current: Look,
    onSelect: (Look) -> Unit,
    onBack: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var selectedCategory by remember { mutableStateOf(current.category) }
    val looks = remember(selectedCategory) {
        Look.catalogLooks.filter { it.category == selectedCategory }
    }
    LaunchedEffect(current) { selectedCategory = current.category }
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = CameraTokens.Space.lg, vertical = CameraTokens.Space.md),
        verticalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("LOOKS", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.section, fontWeight = FontWeight.SemiBold, letterSpacing = CameraTokens.Type.primaryTracking)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(current.label.uppercase(), color = Muted, fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace, maxLines = 1)
                OpticalTextButton(onClick = onBack, contentPadding = PaddingValues(start = CameraTokens.Space.sm, end = CameraTokens.Space.zero, top = CameraTokens.Space.zero, bottom = CameraTokens.Space.zero)) { Text("DONE", color = CameraTokens.Palette.primary, fontSize = CameraTokens.Type.telemetry) }
            }
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
        ) {
            items(LookCategory.values().toList(), key = { it.name }) { category ->
                val active = category == selectedCategory
                Surface(
                    onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); selectedCategory = category },
                    modifier = Modifier.heightIn(min = CameraTokens.Control.minimumTouchTarget),
                    color = if (active) Accent else Chip,
                    contentColor = if (active) OnAccent else CameraTokens.Palette.secondary,
                    shape = RoundedCornerShape(CameraTokens.Radius.panel),
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (active) Accent else Hairline)
                ) {
                    Text(category.label, modifier = Modifier.padding(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.sm), fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace, maxLines = 1, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CameraTokens.Space.xs)
        ) {
            items(looks, key = { it.name }) { look ->
                val active = look == current
                Surface(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selectedCategory = look.category
                        onSelect(look)
                    },
                    modifier = Modifier.heightIn(min = CameraTokens.Control.minimumTouchTarget),
                    color = if (active) Accent else Chip,
                    contentColor = if (active) OnAccent else CameraTokens.Palette.secondary,
                    shape = RoundedCornerShape(CameraTokens.Radius.preview),
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (active) Accent else Hairline)
                ) {
                    Text(look.label.uppercase(), modifier = Modifier.padding(horizontal = CameraTokens.Space.md, vertical = CameraTokens.Space.sm), fontSize = CameraTokens.Type.telemetry, fontFamily = FontFamily.Monospace, maxLines = 1, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}
