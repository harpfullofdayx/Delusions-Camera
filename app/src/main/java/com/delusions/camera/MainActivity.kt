package com.delusions.camera

import com.delusions.camera.ui.theme.CameraTokens
import androidx.compose.foundation.text.BasicTextField
import com.delusions.camera.ui.components.QuickLookDial
import com.delusions.camera.ui.components.OpticalToggle
import com.delusions.camera.ui.components.OpticalSlider

import android.Manifest
import android.content.ContentValues
import android.graphics.Bitmap
import android.content.Context
import android.media.MediaActionSound
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Looper
import android.provider.MediaStore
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
import com.delusions.camera.library.LibraryScreen
import com.delusions.camera.library.LibraryBottomNavigation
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

private val Bg = DarkroomPalette.background
private val Panel = DarkroomPalette.surface
private val Red = DarkroomPalette.primaryText
private val Muted = DarkroomPalette.secondaryText
private val Hairline = DarkroomPalette.divider
private val Accent = DarkroomPalette.active
private val OnAccent = DarkroomPalette.onActive
private val Chip = DarkroomPalette.raisedSurface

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
    var currentDestination by remember { mutableStateOf("CAMERA") }
    var initialLibraryPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var latestPhotoRefresh by remember { mutableIntStateOf(0) }
    var showDebugConsole by remember { mutableStateOf(false) }
    var processingStage by remember { mutableStateOf<String?>(null) }
    var processingProgress by remember { mutableFloatStateOf(0f) }
    var captureInProgress by remember { mutableStateOf(false) }
    var showWaitDialog by remember { mutableStateOf(false) }
    var gridOpacity by remember { mutableFloatStateOf(prefs.getFloat("grid_opacity", 0.45f).coerceIn(0.1f, 1f)) }
    var gridColor by remember { mutableIntStateOf(prefs.getInt("grid_color", Color.White.toArgb())) }
    var showCrosshair by remember { mutableStateOf(prefs.getBoolean("show_crosshair", false)) }
    var showHorizon by remember { mutableStateOf(prefs.getBoolean("show_horizon", false)) }

    // System Back and Android edge-swipe Back return through the in-app screen stack.
    BackHandler(enabled = showLooks || showImageControls || showProfiles || showSettings || showColorMixer || showDebugConsole || currentDestination != "CAMERA") {
        when {
            showColorMixer -> showColorMixer = false
            showLooks -> showLooks = false
            showImageControls -> showImageControls = false
            showProfiles -> showProfiles = false
            showDebugConsole -> showDebugConsole = false
            showSettings -> showSettings = false
            currentDestination != "CAMERA" -> currentDestination = "CAMERA"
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
    var captureFeedback by remember { mutableStateOf(false) }
    val shutterSound = remember { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) } }
    DisposableEffect(shutterSound) { onDispose { shutterSound.release() } }
    val captureScope = rememberCoroutineScope()
    var countdown by remember { mutableIntStateOf(0) }
    val reportCaptureStatus: (String) -> Unit = { status ->
        cameraState.status = status
        if (status.startsWith("SAVED")) latestPhotoRefresh++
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

    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Panel, surfaceVariant = Color(0xFF202020),
        primary = Color(0xFFF2F2F2), onPrimary = Color(0xFF080808),
        secondary = Color(0xFFB8B8B8), onSecondary = Color(0xFF080808),
        tertiary = Color(0xFFD8D8D8), onTertiary = Color(0xFF080808),
        outline = Hairline, outlineVariant = Color(0xFF242424),
        onBackground = Color(0xFFF5F5F5), onSurface = Color(0xFFF5F5F5)
    )) {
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
                    showGrid = false; gridOpacity = 0.45f; gridColor = Color.White.toArgb(); showCrosshair = false; showHorizon = false
                    noExif = false; metadataDateTime = true; metadataCamera = true; metadataLocation = true; metadataAdditional = true
                    jpegQuality = 95; photoFormat = "JPEG"; timerSeconds = 0; shutterSoundEnabled = true
                    prefs.edit().remove("show_grid").remove("grid_opacity").remove("grid_color").remove("show_crosshair").remove("show_horizon").remove("no_exif").remove("metadata_datetime").remove("metadata_camera").remove("metadata_location").remove("metadata_additional").remove("jpeg_quality").remove("photo_format").remove("timer_seconds").remove("shutter_sound").apply()
                },
                onBack = { showSettings = false }
            )
        } else if (currentDestination == "LIBRARY") {
            LibraryScreen(
                onCameraClick = { currentDestination = "CAMERA" },
                onSettingsClick = { showSettings = true },
                initialPhotoUri = initialLibraryPhotoUri,
                onInitialPhotoOpened = { initialLibraryPhotoUri = null }
            )
        } else BoxWithConstraints(Modifier.fillMaxSize().background(Bg)) {
            // Responsive layout uses dp constraints rather than raw pixel resolution.
            val compactHeight = maxHeight < 620.dp
            val veryCompactHeight = maxHeight < 500.dp
            val wideScreen = maxWidth >= 600.dp
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val panelOpen = showColorMixer || showLooks || showImageControls || showProfiles
            Column(
            Modifier.widthIn(max = if (wideScreen) 900.dp else 1000.dp).fillMaxSize().align(Alignment.Center)
                .background(Bg).padding(horizontal = if (wideScreen) 22.dp else 10.dp, vertical = if (compactHeight) 3.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // REVAMP 2.0: compact brand rail keeps the viewfinder visually dominant.
            Row(
                Modifier.fillMaxWidth().height(if (veryCompactHeight) 32.dp else if (compactHeight) 36.dp else 42.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "DELUSIONS",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 2.2.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LatestPhotoButton(refreshKey = latestPhotoRefresh, onClick = { uri -> initialLibraryPhotoUri = uri; currentDestination = "LIBRARY" })
                    val lookActive = lookState.look != Look.NONE
                    Text(
                        if (!lookActive) "ORIGINAL" else lookState.look.name.replace('_', ' '),
                        color = if (lookActive) OnAccent else Color(0xFFC4C4C4),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.0.sp,
                        maxLines = 1,
                        modifier = Modifier
                            .background(if (lookActive) Accent else Chip, RoundedCornerShape(50))
                            .padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                    IconButton(onClick = { showSettings = true }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White, modifier = Modifier.size(19.dp))
                    }
                }
            }

            if (permission) {
                CameraPreview(
                    cameraState = cameraState,
                    selectedCameraId = selectedLens?.cameraId,
                    selectedPhysicalCameraId = selectedLens?.physicalCameraId,
                    selectedResolution = selectedResolution,
                    availableResolutionSizes = availableResolutionSizes,
                    showGrid = showGrid,
                    gridOpacity = gridOpacity,
                    gridColor = Color(android.graphics.Color.red(gridColor) / 255f, android.graphics.Color.green(gridColor) / 255f, android.graphics.Color.blue(gridColor) / 255f, android.graphics.Color.alpha(gridColor) / 255f),
                    showCrosshair = showCrosshair,
                    showHorizon = showHorizon,
                    processingStage = processingStage,
                    processingProgress = processingProgress,
                    jpegQuality = jpegQuality,
                    lookState = lookState,
                    monitorState = monitorState,
                    adjustments = adjustments,
                    captureFeedback = captureFeedback,
                    onCaptureReady = { capture = it },
                    onPreviewSizeChanged = { width, height -> previewReferenceWidth = width; previewReferenceHeight = height },
                    onResolutionApplied = { actualCaptureResolution = it },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            } else {
                Box(Modifier.weight(1f).fillMaxWidth().background(Panel, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("CAMERA PERMISSION REQUIRED", color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("GRANT ACCESS") }
                    }
                }
            }

            // Keep dock and shutter slots in layout while a panel is open. The sheet overlays them,
            // preserving the viewfinder's exact bounds and crop instead of letting it expand.
            // Primary creative tools: camera remains the home screen, tools open as focused sheets.
                // REVAMP 2.0: dedicated floating tool dock with a clear active state.
                Row(
                    Modifier.fillMaxWidth().widthIn(max = 620.dp).align(Alignment.CenterHorizontally)
                        .height(if (veryCompactHeight) 58.dp else 66.dp)
                        .background(Color(0xFF101010), RoundedCornerShape(4.dp))
                        .border(1.dp, Hairline, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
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
                        fontSize = 9.sp,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(modifier = Modifier.size(48.dp).background(Chip, CircleShape), onClick = {
                    val targetFacing = if (selectedLens?.facing == CameraCharacteristics.LENS_FACING_FRONT)
                        CameraCharacteristics.LENS_FACING_BACK else CameraCharacteristics.LENS_FACING_FRONT
                    val target = lensOptions.firstOrNull { it.facing == targetFacing && it.physicalCameraId == null }
                    if (target != null) {
                        selectedCameraId = target.cameraId
                        selectedPhysicalCameraId = null
                        prefs.edit().putString("camera_id", target.cameraId).remove("physical_camera_id").apply()
                    } else {
                        Toast.makeText(context, "Camera unavailable", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Icon(Icons.Default.FlipCameraAndroid, contentDescription = "Switch camera", tint = Color.White)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(if (veryCompactHeight) 60.dp else if (compactHeight) 68.dp else 80.dp).border(3.dp, Color.White, CircleShape).padding(7.dp)
                            .background(Red, CircleShape)
                    ) {
                        Surface(
                            onClick = captureClick@{
                                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !legacyStoragePermission) {
                                    legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                    return@captureClick
                                }
                                if (captureInProgress) {
                                    showWaitDialog = true
                                } else {
                                val imageCapture = capture
                                if (imageCapture == null) {
                                    Toast.makeText(context, "CameraX is starting or unavailable…", Toast.LENGTH_SHORT).show()
                                } else {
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
                                                previewWidth = previewReferenceWidth,
                                                previewHeight = previewReferenceHeight,
                                                outputFormat = Bitmap.CompressFormat.PNG,
                                                metadataOptions = metadataOptions,
                                                onStatus = reportCaptureStatus,
                                                onProgress = { stage, value -> if (captureInProgress) { processingStage = stage; processingProgress = value } }
                                            )
                                        } else if (photoFormat == "HEIF") {
                                            LookPhotoSaver.capture(
                                                context = context, imageCapture = readyCapture, look = look,
                                                noExif = noExif, jpegQuality = jpegQuality, adjustments = adjustments,
                                                previewWidth = previewReferenceWidth, previewHeight = previewReferenceHeight,
                                                outputFormat = Bitmap.CompressFormat.JPEG, outputHeif = true,
                                                metadataOptions = metadataOptions,
                                                onStatus = reportCaptureStatus,
                                                onProgress = { stage, value -> if (captureInProgress) { processingStage = stage; processingProgress = value } }
                                            )
                                        } else if (look == Look.NONE && adjustments.isDefault && !noExif && metadataOptions.isFull) {
                                            takePlainPhoto(context, readyCapture, cameraState, noExif, reportCaptureStatus) { stage, value -> processingStage = stage; processingProgress = value }
                                        } else {
                                            LookPhotoSaver.capture(
                                                context = context,
                                                imageCapture = readyCapture,
                                                look = look,
                                                noExif = noExif,
                                                jpegQuality = jpegQuality,
                                                adjustments = adjustments,
                                                previewWidth = previewReferenceWidth,
                                                previewHeight = previewReferenceHeight,
                                                outputFormat = Bitmap.CompressFormat.JPEG,
                                                metadataOptions = metadataOptions,
                                                onStatus = reportCaptureStatus,
                                                onProgress = { stage, value -> if (captureInProgress) { processingStage = stage; processingProgress = value; DebugLog.perf("PROCESSING", "$stage ${(value * 100).toInt()}%") } }
                                            )
                                        }
                                    }
                                }
                                }
                            },
                            color = Color.Transparent,
                            modifier = Modifier.fillMaxSize(),
                            shape = CircleShape
                        ) {}
                    }
                }
                val fcOn = monitorState.falseColor && PreviewEffects.isSupported
                Box(
                    Modifier.size(48.dp)
                        .background(if (fcOn) Accent else Chip, CircleShape)
                        .clickable(enabled = PreviewEffects.isSupported) { monitorState.falseColor = !monitorState.falseColor },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "FC",
                        color = if (!PreviewEffects.isSupported) Muted else if (fcOn) OnAccent else Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }
            }
                Text(if (countdown > 0) "●  $countdown" else cameraState.status, color = if (countdown > 0) Color.White else Muted, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                LibraryBottomNavigation(
                    selected = "CAMERA",
                    onCamera = {},
                    onLibrary = { currentDestination = "LIBRARY" },
                    onSettings = { showSettings = true }
                )
            }
            // Panel layer is a sibling overlay, not a Column child: it cannot participate in
            // measurement or steal height from the camera preview.
            if (panelOpen) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)).clickable {
                        showColorMixer = false
                        showLooks = false
                        showImageControls = false
                        showProfiles = false
                    }
                )
                Column(
                    Modifier.fillMaxWidth().widthIn(max = 760.dp)
                        .heightIn(max = this@BoxWithConstraints.maxHeight * 0.72f).align(Alignment.BottomCenter).padding(bottom = 10.dp)
                        .background(Color(0xF2101010), RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(top = 10.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(Modifier.width(34.dp).height(4.dp).align(Alignment.CenterHorizontally).background(Color(0xFF555555), RoundedCornerShape(4.dp)))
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
                        showImageControls -> ImageControlScreen(value = adjustments, onChange = { adjustments = it }, onReset = { adjustments = ImageAdjustments.DEFAULT }, onBack = { showImageControls = false })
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
                    TextButton(onClick = { showWaitDialog = false }) { Text("OK") }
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
    val shape = RoundedCornerShape(14.dp)
    val tint = if (selected) Accent else Color(0xFFC4C4C4)
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(shape)
            .background(if (selected) Accent.copy(alpha = 0.16f) else Color.Transparent, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(23.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Column(
        modifier
            .background(Color(0xFF121212), RoundedCornerShape(6.dp))
            .border(1.dp, Hairline, RoundedCornerShape(6.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(10.dp)
    ) {
        Text(value, color = Color.White, fontSize = 15.sp)
        Text(label, color = Muted, fontSize = 11.sp, letterSpacing = 1.sp)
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

@OptIn(ExperimentalCamera2Interop::class)
@Composable
private fun CameraPreview(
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
    processingStage: String?,
    processingProgress: Float,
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
    val processingStartedAt = remember { mutableLongStateOf(0L) }
    var processingElapsedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(processingStage) {
        if (processingStage == null) {
            processingStartedAt.longValue = 0L
            processingElapsedMs = 0L
        } else {
            if (processingStartedAt.longValue == 0L) processingStartedAt.longValue = System.currentTimeMillis()
            while (processingStage != null) {
                processingElapsedMs = System.currentTimeMillis() - processingStartedAt.longValue
                delay(250)
            }
        }
    }
    val ringPx = with(LocalDensity.current) { 64.dp.toPx() }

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
                        val point = view.meteringPointFactory.createPoint(offset.x, offset.y)
                        val action = FocusMeteringAction.Builder(
                            point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                        ).setAutoCancelDuration(4, TimeUnit.SECONDS).build()
                        if (cam.cameraInfo.isFocusMeteringSupported(action)) {
                            cam.cameraControl.startFocusAndMetering(action)
                            cameraState.focusTap = offset
                        }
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
            modifier = Modifier.fillMaxSize().clipToBounds().background(Color(0xFF171717), RoundedCornerShape(2.dp)),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    scaleType = PreviewView.ScaleType.FILL_CENTER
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
            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
                Surface(color = Bg.copy(alpha = 0.86f), shape = RoundedCornerShape(12.dp)) {
                    Text("✓  SAVED TO GALLERY", color = Color.White, fontSize = 12.sp, letterSpacing = 1.sp,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
                }
            }
        }

        // Optional thirds grid is a viewfinder overlay only; never saved into photos.
        var horizonRoll by remember { mutableFloatStateOf(0f) }
        var hasRotationSensor by remember { mutableStateOf(false) }
        DisposableEffect(showHorizon, processingStage == null) {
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
            if (showHorizon && processingStage == null && sensor != null) {
                manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            }
            onDispose { manager.unregisterListener(listener) }
        }
        if (processingStage == null && (showGrid || showCrosshair || (showHorizon && hasRotationSensor))) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                if (showGrid) {
                    val thirdW = size.width / 3f
                    val thirdH = size.height / 3f
                    val guide = gridColor.copy(alpha = gridOpacity)
                    for (i in 1..2) {
                        drawLine(guide, androidx.compose.ui.geometry.Offset(thirdW * i, 0f),
                            androidx.compose.ui.geometry.Offset(thirdW * i, size.height), strokeWidth = 1.dp.toPx())
                        drawLine(guide, androidx.compose.ui.geometry.Offset(0f, thirdH * i),
                            androidx.compose.ui.geometry.Offset(size.width, thirdH * i), strokeWidth = 1.dp.toPx())
                    }
                }
                val center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
                if (showCrosshair) {
                    val arm = 12.dp.toPx()
                    drawLine(Color.White.copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(center.x - arm, center.y), androidx.compose.ui.geometry.Offset(center.x + arm, center.y), 1.5.dp.toPx())
                    drawLine(Color.White.copy(alpha = 0.9f), androidx.compose.ui.geometry.Offset(center.x, center.y - arm), androidx.compose.ui.geometry.Offset(center.x, center.y + arm), 1.5.dp.toPx())
                    drawCircle(Color.White.copy(alpha = 0.9f), 2.dp.toPx(), center)
                }
                if (showHorizon && hasRotationSensor) {
                    val dx = cos(horizonRoll) * size.width * 0.42f
                    val dy = sin(horizonRoll) * size.width * 0.42f
                    drawLine(Color(0xFFB8E6FF), androidx.compose.ui.geometry.Offset(center.x - dx, center.y + dy),
                        androidx.compose.ui.geometry.Offset(center.x + dx, center.y - dy), 2.dp.toPx())
                }
            }
        }
        if (processingStage == null && showHorizon && !hasRotationSensor) {
            Text("HORIZON SENSOR UNAVAILABLE", color = Color.White, fontSize = 9.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(8.dp).background(Bg.copy(alpha = 0.8f), RoundedCornerShape(5.dp)).padding(5.dp))
        }
        if (processingStage != null) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Column(Modifier.fillMaxWidth(0.82f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("PROCESSING IMAGE", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp)
                    Text(processingStage.replace('_', ' '), color = Muted, fontSize = 10.sp, letterSpacing = 1.sp)
                    LinearProgressIndicator(progress = { processingProgress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = Color.White, trackColor = Color(0xFF444444))
                    Text("${(processingProgress * 100).toInt()}%", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                    val elapsedSeconds = processingElapsedMs / 1000
                    val remainingSeconds = if (processingProgress > 0.03f) ((processingElapsedMs * (1f - processingProgress) / processingProgress) / 1000f).toInt().coerceAtLeast(0) else null
                    Text("ELAPSED  ${elapsedSeconds / 60}:${(elapsedSeconds % 60).toString().padStart(2, '0')}", color = Muted, fontSize = 10.sp)
                    Text(if (remainingSeconds == null) "ESTIMATING REMAINING TIME…" else "EST. REMAINING  ${remainingSeconds / 60}:${(remainingSeconds % 60).toString().padStart(2, '0')}", color = Muted, fontSize = 10.sp)
                    Text("Please keep the app open while the photo is being prepared.", color = Muted, fontSize = 10.sp)
                }
            }
        }

        if (processingStage == null) {
        // Overlays below are Compose siblings of the preview, drawn on screen only.
        if (monitorState.falseColor) {
            Text(
                "FALSE COLOR  ·  MONITOR ONLY  ·  NOT SAVED",
                color = Red, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    .background(Bg.copy(alpha = 0.8f), RoundedCornerShape(6.dp)).padding(6.dp)
            )
        }

        cameraState.focusTap?.let { tap ->
            Box(
                Modifier
                    .offset { IntOffset((tap.x - ringPx / 2f).roundToInt(), (tap.y - ringPx / 2f).roundToInt()) }
                    .size(64.dp)
                    .border(2.dp, Color.White, CircleShape)
            )
        }

        if (cameraState.hasFlash) {
            IconButton(
                onClick = { cameraState.flash = cameraState.flash.next() },
                modifier = Modifier.align(Alignment.TopEnd)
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
                color = Color.White, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)
                    .background(Bg.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .clickable {
                        camera?.cameraControl?.setZoomRatio(1f.coerceIn(cameraState.minZoom, cameraState.maxZoom))
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
        }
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
            onDispose { zoomLiveData.removeObserver(observer) }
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
                TextButton(onClick = { previewError = null }) {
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
                imageCaptureBuilder.setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionFilter { supportedSizes, _ ->
                            supportedSizes.filter { it.width == size.width && it.height == size.height }
                        }
                        .build()
                )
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
                    // Keep camera usable, but report when CameraX cannot bind the exact requested size.
                    val fallbackPreview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                    val fallbackCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setJpegQuality(jpegQuality)
                        .build()
                    val fallbackViewPort = view.viewPort
                    val fallbackUseCases = UseCaseGroup.Builder().apply {
                        if (fallbackViewPort != null) setViewPort(fallbackViewPort)
                        addUseCase(fallbackPreview)
                        addUseCase(fallbackCapture)
                    }.build()
                    val fallbackCamera = provider.bindToLifecycle(lifecycleOwner, selector, fallbackUseCases)
                    boundProvider = provider
                    boundPreview = fallbackPreview
                    boundImageCapture = fallbackCapture
                    cameraState.status = "REQUESTED SIZE UNSUPPORTED · AUTO ACTIVE"
                    onCaptureReady(fallbackCapture)
                    onResolutionApplied(fallbackCapture.resolutionInfo?.resolution?.let { "${it.width}×${it.height}" } ?: "UNKNOWN")
                    camera = fallbackCamera
                    cameraState.hasFlash = fallbackCamera.cameraInfo.hasFlashUnit()
                    return@addListener
                }
                boundProvider = provider
                boundPreview = preview
                boundImageCapture = imageCapture
                camera = bound
                cameraState.hasFlash = bound.cameraInfo.hasFlashUnit()
                val actual = imageCapture.resolutionInfo?.resolution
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



@Composable
private fun LatestPhotoButton(refreshKey: Int, onClick: (Uri) -> Unit) {
    val context = LocalContext.current
    val latest by produceState<Pair<Uri, Bitmap>?>(initialValue = null, key1 = refreshKey) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                val projection = arrayOf(MediaStore.Images.Media._ID)
                val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    resolver.query(
                        collection,
                        projection,
                        "${MediaStore.Images.Media.RELATIVE_PATH} = ?",
                        arrayOf("Pictures/DELUSIONS/"),
                        "${MediaStore.Images.Media.DATE_ADDED} DESC"
                    )
                } else {
                    @Suppress("DEPRECATION")
                    resolver.query(
                        collection,
                        projection,
                        "${MediaStore.Images.Media.DATA} LIKE ?",
                        arrayOf("%/Pictures/DELUSIONS/%"),
                        "${MediaStore.Images.Media.DATE_ADDED} DESC"
                    )
                }
                val id = cursor?.use { if (it.moveToFirst()) it.getLong(0) else null }
                    ?: return@runCatching null
                val uri = android.content.ContentUris.withAppendedId(collection, id)
                val bitmap = if (Build.VERSION.SDK_INT >= 29) {
                    resolver.loadThumbnail(uri, Size(160, 160), null)
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Thumbnails.getThumbnail(resolver, id, MediaStore.Images.Thumbnails.MINI_KIND, null)
                }
                if (bitmap != null) uri to bitmap else null
            }.getOrNull()
        }
    }
    Box(
        Modifier.size(38.dp).clip(RoundedCornerShape(5.dp))
            .background(Chip).clickable(enabled = latest != null) { latest?.first?.let(onClick) },
        contentAlignment = Alignment.Center
    ) {
        if (latest != null) {
            Image(latest!!.second.asImageBitmap(), contentDescription = "Latest saved photograph",
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Default.PhotoCamera, contentDescription = "Latest photograph unavailable", tint = Muted, modifier = Modifier.size(18.dp))
        }
    }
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
    var confirmReset by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("SETTINGS", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Text("DELUSIONS  /  DEVICE CONFIGURATION", color = Muted, fontSize = 11.sp, letterSpacing = 0.8.sp)
            }
            TextButton(onClick = onBack) { Text("DONE", color = Color.White, fontSize = 11.sp) }
        }

        SettingsSectionTitle("CAPTURE & OUTPUT")
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("FILE FORMAT", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            var formatMenuExpanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { formatMenuExpanded = true }) {
                    Text(photoFormat, color = Color.White, fontSize = 11.sp)
                }
                DropdownMenu(expanded = formatMenuExpanded, onDismissRequest = { formatMenuExpanded = false }) {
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
            Text(when (photoFormat) { "PNG" -> "Lossless PNG"; "HEIF" -> "HEIF · encoded from processed image"; else -> "JPEG · adjustable quality and metadata" }, color = Muted, fontSize = 11.sp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("PHOTO RESOLUTION", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            var resolutionMenuExpanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { resolutionMenuExpanded = true }) {
                    Text(selectedResolution, color = Color.White, fontSize = 11.sp)
                }
                DropdownMenu(expanded = resolutionMenuExpanded, onDismissRequest = { resolutionMenuExpanded = false }) {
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
            Text("REQUESTED  $selectedResolution    ·    ACTUAL  $actualCaptureResolution", color = Muted, fontSize = 11.sp)
            Text("Options are discovered from this camera's advertised JPEG sizes. CameraX confirms the selected size when binding; unsupported combinations fall back to AUTO and report the actual size.", color = Muted, fontSize = 11.sp)
        }
        if (photoFormat != "PNG") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (photoFormat == "HEIF") "HEIF QUALITY" else "JPEG QUALITY", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Text("$jpegQuality%", color = Muted, fontSize = 11.sp)
                }
                OpticalSlider(label = "JPEG QUALITY", value = jpegQuality.toFloat(), valueRange = 50f..100f,
                    onValueChange = { onJpegQualityChange(it.toInt().coerceIn(50, 100)) })
            }
        }
        SettingToggle("SHUTTER SOUND", "Play a shutter click when taking a photo", shutterSoundEnabled, onShutterSoundChange)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("SELF TIMER", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(0, 3, 5, 10).forEach { seconds ->
                    FilterChip(selected = timerSeconds == seconds, onClick = { onTimerChange(seconds) },
                        label = { Text(if (seconds == 0) "OFF" else "${seconds}s", fontSize = 12.sp) })
                }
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
            Text("Individual metadata preferences are preserved and will return when removal is disabled.", color = Muted, fontSize = 11.sp)
        }
        Text("Color profile and normalized orientation remain technical image data.", color = Muted, fontSize = 11.sp)

        SettingsSectionTitle("VIEWFINDER")
        SettingToggle("RULE OF THIRDS", "Composition grid · never included in saved photos", showGrid, onGridChange)
        if (showGrid) {
            Text("GRID OPACITY · ${(gridOpacity * 100).toInt()}%", color = Color.White, fontSize = 11.sp)
            OpticalSlider(label = "GRID OPACITY", value = gridOpacity, valueRange = 0.1f..1f, onValueChange = onGridOpacityChange)
            Text("GRID COLOR", color = Color.White, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(Color.White, Color.Yellow, Color.Cyan, Color.Red).forEach { swatch ->
                    Box(Modifier.size(30.dp).background(swatch, CircleShape)
                        .border(if (gridColor == swatch.toArgb()) 3.dp else 1.dp, Color.White, CircleShape)
                        .clickable { onGridColorChange(swatch.toArgb()) })
                }
            }
        }
        SettingToggle("CENTER CROSSHAIR", "Center alignment guide", showCrosshair, onCrosshairChange)
        SettingToggle("HORIZON LEVEL", "Sensor-based roll indicator · availability depends on device sensors", showHorizon, onHorizonChange)

        SettingsSectionTitle("DIAGNOSTICS")
        OutlinedButton(onClick = onOpenDebug, modifier = Modifier.fillMaxWidth()) { Text("OPEN DEBUG CONSOLE") }
        OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.fillMaxWidth()) { Text("RESET ALL SETTINGS TO DEFAULTS") }
        if (confirmReset) {
            AlertDialog(
                onDismissRequest = { confirmReset = false },
                title = { Text("RESET SETTINGS?") },
                text = { Text("Capture, metadata and viewfinder preferences will return to their defaults. Camera selection and LOOK memory will be kept.") },
                confirmButton = { TextButton(onClick = { onResetDefaults(); confirmReset = false }) { Text("RESET") } },
                dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("CANCEL") } }
            )
        }
        Spacer(Modifier.height(8.dp))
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("DEBUG CONSOLE", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                Text("BUILD ${BuildConfig.VERSION_NAME} · ANDROID ${Build.VERSION.SDK_INT} · ${DebugLog.totalEntryCount()} EVENTS", color = Muted, fontSize = 9.sp)
            }
            TextButton(onClick = onBack) { Text("DONE", color = Color.White) }
        }
        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("SEARCH LOGS") })
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ALL", "INFO", "WARN", "ERROR", "PERF").forEach { item ->
                FilterChip(selected = level == item, onClick = { level = item }, label = { Text(item, fontSize = 10.sp) })
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("PIPELINE PROFILING", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                ProfilingMode.values().forEach { item ->
                    FilterChip(
                        selected = profilingMode == item,
                        onClick = { profilingMode = item; DebugLog.setProfilingMode(item) },
                        label = { Text(if (item == ProfilingMode.NORMAL) "NORMAL" else "DEEP PROFILING", fontSize = 10.sp) }
                    )
                }
            }
            Text(DebugLog.deviceSummary(), color = Muted, fontSize = 9.sp)
        }
        Text("DIAGNOSTIC CATEGORIES", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Text("Coordinates are zero-based. The pixel must be inside the captured image.", color = Muted, fontSize = 9.sp)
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedButton(onClick = {
                val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clip.setPrimaryClip(ClipData.newPlainText("DELUSIONS DEBUG LOG", DebugLog.exportText()))
                Toast.makeText(context, "All logs copied", Toast.LENGTH_SHORT).show()
            }, modifier = Modifier.weight(1f)) { Text("COPY ALL") }
            OutlinedButton(onClick = { exportLauncher.launch(DebugLog.exportFileName()) }, modifier = Modifier.weight(1f)) { Text("EXPORT TXT") }
            OutlinedButton(onClick = { DebugLog.clear(); entries = emptyList() }, modifier = Modifier.weight(1f)) { Text("CLEAR") }
        }
        Text("SHOWING ${visible.size} / ${DebugLog.totalEntryCount()} TOTAL · UI LIMIT 1500", color = Muted, fontSize = 9.sp)
        if (visible.isEmpty()) {
            Text("NO LOG ENTRIES", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 28.dp))
        } else {
            visible.asReversed().forEach { entry ->
                Column(Modifier.fillMaxWidth().background(Color(0xFF141414), RoundedCornerShape(7.dp)).padding(9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        val tint = when (entry.level) { DebugLevel.ERROR -> Color(0xFFFF7777); DebugLevel.WARN -> Color(0xFFFFD27A); DebugLevel.PERF -> Color(0xFF9CCBFF); else -> Color(0xFFBDBDBD) }
                        Text(entry.level.name, color = tint, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(entry.category, color = Muted, fontSize = 9.sp)
                        Spacer(Modifier.weight(1f))
                        Text(java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(entry.timestamp)), color = Muted, fontSize = 9.sp)
                    }
                    SelectionContainer { Text(entry.message, color = Color.White, fontSize = 11.sp) }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Spacer(Modifier.height(3.dp))
        Text(title, color = Color(0xFFBDBDBD), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Divider(color = Hairline)
    }
}

@Composable
private fun SettingsInfoRow(label: String, value: String, detail: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = Muted, fontSize = 11.sp)
        }
        Text(value, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun SettingToggle(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 13.sp)
            Text(description, color = Muted, fontSize = 12.sp)
        }
        OpticalToggle(checked = checked, onCheckedChange = onCheckedChange)
    }
}


@Composable
private fun ImageControlScreen(
    value: ImageAdjustments,
    onChange: (ImageAdjustments) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit
) {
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
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("IMAGE CONTROL", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onReset, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) { Text("RESET", color = Muted, fontSize = 12.sp) }
                TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) { Text("DONE", color = Color.White, fontSize = 12.sp) }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            parameters.forEach { parameter ->
                val active = selected == parameter
                Surface(
                    onClick = { selected = parameter },
                    color = if (active) Accent else Chip,
                    contentColor = if (active) OnAccent else Color(0xFFBBBBBB),
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (active) Accent else Hairline)
                ) {
                    Text(parameter.uppercase(), modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp), fontSize = 12.sp, maxLines = 1, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(selected.uppercase(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp)
            Text(String.format(Locale.US, "%.2f", current), color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Medium)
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
            Text(label.uppercase(), color = Color.White, fontSize = 12.sp)
            Text(String.format(Locale.US, "%.2f", value), color = Muted, fontSize = 11.sp)
        }
        OpticalSlider(label = label, value = value, valueRange = min..max, onValueChange = onChange)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(low, color = Muted, fontSize = 11.sp)
            Text(high, color = Muted, fontSize = 11.sp)
        }
    }
}


@Composable
private fun ColorMixerScreen(value: com.delusions.camera.look.ColorMixerSettings, onChange: (com.delusions.camera.look.ColorMixerSettings) -> Unit, onBack: () -> Unit) {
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
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("COLOR MIXER", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onChange(value.update(selectedRange, com.delusions.camera.look.ColorRangeAdjustment())) }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) { Text("RESET", color = Muted, fontSize = 12.sp) }
                TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) { Text("DONE", color = Color.White, fontSize = 12.sp) }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ColorRange.values().forEach { item ->
                val active = selectedRange == item
                val color = colorFor(item)
                Column(
                    modifier = Modifier.width(34.dp).clickable { selectedRange = item }.padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        Modifier.size(if (active) 23.dp else 19.dp)
                            .background(color, CircleShape)
                            .then(if (active) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                    )
                    Box(Modifier.width(if (active) 18.dp else 5.dp).height(2.dp).background(if (active) Color.White else Color.Transparent, RoundedCornerShape(2.dp)))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(selectedRange.label.uppercase(), color = swatch, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.7.sp)
            Spacer(Modifier.weight(1f))
            listOf("HUE", "SATURATION", "LUMINANCE").forEach { item ->
                val active = selectedParameter == item
                Text(
                    item,
                    modifier = Modifier.padding(start = 5.dp).background(if (active) Color.White else Color(0xFF202020), RoundedCornerShape(12.dp)).clickable { selectedParameter = item }.padding(horizontal = 8.dp, vertical = 5.dp),
                    color = if (active) Bg else Muted,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(selectedParameter, color = Color.White, fontSize = 12.sp)
            Text(String.format(Locale.US, if (suffix.isEmpty()) "%.2f" else "%.0f%s", current, suffix), color = Muted, fontSize = 12.sp)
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
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("PROFILES", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                Text("${profiles.size} SAVED · CURRENT ${currentLook.label.uppercase()}", color = Muted, fontSize = 11.sp, letterSpacing = 0.5.sp)
            }
            TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) { Text("DONE", color = Color.White, fontSize = 12.sp) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text("New profile name", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f).height(48.dp),
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.sp),
            )
            Button(onClick = { if (name.isNotBlank()) onSave(name.trim()); name = "" }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) { Text("SAVE", fontSize = 11.sp) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onExport,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
            ) { Text("EXPORT BACKUP", color = Color.White, fontSize = 11.sp) }
            OutlinedButton(
                onClick = onImport,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
            ) { Text("IMPORT BACKUP", color = Color.White, fontSize = 11.sp) }
        }
        if (profiles.isEmpty()) {
            Text("NO SAVED PROFILES YET", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                profiles.forEach { profile ->
                    Column(
                        Modifier.width(148.dp).background(Color(0xFF191919), RoundedCornerShape(9.dp))
                            .border(1.dp, Hairline, RoundedCornerShape(9.dp)).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(profile.name, color = Color.White, fontSize = 12.sp, maxLines = 1)
                                Text(profile.look.label.uppercase(), color = Muted, fontSize = 11.sp, maxLines = 1)
                            }
                            TextButton(onClick = { onFavorite(profile) }, contentPadding = PaddingValues(2.dp)) { Text(if (profile.favorite) "★" else "☆", color = Color.White, fontSize = 14.sp) }
                        }
                        Button(onClick = { onApply(profile) }, modifier = Modifier.fillMaxWidth().height(30.dp), contentPadding = PaddingValues(0.dp)) { Text("APPLY", fontSize = 11.sp) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { renameTarget = profile; renameValue = profile.name }, contentPadding = PaddingValues(2.dp)) { Text("RENAME", color = Muted, fontSize = 11.sp) }
                            TextButton(onClick = { onDuplicate(profile) }, contentPadding = PaddingValues(2.dp)) { Text("COPY", color = Muted, fontSize = 11.sp) }
                            TextButton(onClick = { onDelete(profile) }, contentPadding = PaddingValues(2.dp)) { Text("DELETE", color = Muted, fontSize = 11.sp) }
                        }
                    }
                }
            }
        }
    }
    renameTarget?.let { target ->
        AlertDialog(onDismissRequest = { renameTarget = null }, title = { Text("RENAME PROFILE") },
            text = { OutlinedTextField(value = renameValue, onValueChange = { renameValue = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { if (renameValue.isNotBlank()) onRename(target, renameValue.trim()); renameTarget = null }) { Text("SAVE") } },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("CANCEL") } })
    }
}

@Composable
private fun LooksScreen(
    current: Look,
    onSelect: (Look) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val favoritesPrefs = remember(context) {
        context.getSharedPreferences("delusions_look_catalog", Context.MODE_PRIVATE)
    }
    var selectedCategory by remember { mutableStateOf<LookCategory?>(null) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var favorites by remember {
        mutableStateOf(favoritesPrefs.getStringSet("favorite_looks", emptySet())?.toSet() ?: emptySet())
    }
    val looks = remember(selectedCategory, favoritesOnly, favorites, query) {
        Look.catalogLooks.filter { look ->
            (selectedCategory == null || look.category == selectedCategory) &&
                (!favoritesOnly || look.name in favorites) &&
                (query.isBlank() || look.label.contains(query, ignoreCase = true) ||
                    look.name.contains(query, ignoreCase = true))
        }
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "LOOK MATRIX",
                    color = CameraTokens.Palette.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.2.sp
                )
                Text(
                    "${looks.size} AVAILABLE · ACTIVE ${current.label.uppercase()}",
                    color = CameraTokens.Palette.secondary,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Text(
                "DONE",
                color = CameraTokens.Palette.primary,
                fontSize = 10.sp,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .clickable(onClick = onBack)
                    .wrapContentHeight(Alignment.CenterVertically),
                fontFamily = FontFamily.Monospace
            )
        }

        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp)
                .background(CameraTokens.Palette.surface, RoundedCornerShape(6.dp))
                .border(1.dp, CameraTokens.Palette.hairline, RoundedCornerShape(6.dp)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("⌕", color = CameraTokens.Palette.secondary, fontSize = 18.sp, modifier = Modifier.padding(start = 10.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 10.dp),
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = CameraTokens.Palette.primary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                ),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text("SEARCH LOOKS", color = CameraTokens.Palette.secondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                    inner()
                }
            )
            if (query.isNotEmpty()) {
                Text(
                    "×",
                    color = CameraTokens.Palette.secondary,
                    fontSize = 18.sp,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable { query = "" }
                        .wrapContentHeight(Alignment.CenterVertically)
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val filters = listOf("ALL", "FAV ★") + LookCategory.values().map { it.label.uppercase() }
            filters.forEachIndexed { index, label ->
                val isFavoriteFilter = index == 1
                val category = if (index >= 2) LookCategory.values()[index - 2] else null
                val active = if (isFavoriteFilter) favoritesOnly
                    else !favoritesOnly && selectedCategory == category
                Column(
                    Modifier.sizeIn(minWidth = 48.dp, minHeight = 40.dp).clickable {
                        if (isFavoriteFilter) {
                            favoritesOnly = !favoritesOnly
                            selectedCategory = null
                        } else {
                            favoritesOnly = false
                            selectedCategory = category
                        }
                    }.padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        label,
                        color = if (active) CameraTokens.Palette.primary else CameraTokens.Palette.secondary,
                        fontSize = 9.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.5.sp,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        Modifier.width(if (active) 18.dp else 4.dp).height(2.dp)
                            .background(if (active) CameraTokens.Palette.accent else Color.Transparent)
                    )
                }
            }
        }

        QuickLookDial(
            looks = Look.catalogLooks,
            selected = current,
            onSelect = onSelect
        )

        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 232.dp),
            contentPadding = PaddingValues(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(looks, key = { it.name }) { look ->
                val active = look == current
                val favorite = look.name in favorites
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .background(
                            if (active) CameraTokens.Palette.surfaceRaised else CameraTokens.Palette.surface,
                            RoundedCornerShape(6.dp)
                        )
                        .border(
                            1.dp,
                            if (active) CameraTokens.Palette.accent else CameraTokens.Palette.hairline,
                            RoundedCornerShape(6.dp)
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        Modifier.weight(1f).heightIn(min = 56.dp)
                            .clickable { onSelect(look) }
                            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            look.label.uppercase(),
                            color = if (active) CameraTokens.Palette.primary else CameraTokens.Palette.primary.copy(alpha = 0.82f),
                            fontSize = 9.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                        Text(
                            look.category.label.uppercase(),
                            color = CameraTokens.Palette.secondary,
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                    }
                    Text(
                        if (favorite) "★" else "☆",
                        color = if (favorite) CameraTokens.Palette.accent else CameraTokens.Palette.secondary,
                        fontSize = 13.sp,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clickable {
                                favorites = if (favorite) favorites - look.name else favorites + look.name
                                favoritesPrefs.edit().putStringSet("favorite_looks", favorites).apply()
                            }.wrapContentHeight(Alignment.CenterVertically)
                    )
                }
            }
        }
        if (looks.isEmpty()) {
            Text(
                if (favoritesOnly) "NO FAVORITE LOOKS YET" else "NO MATCHING LOOKS",
                color = CameraTokens.Palette.secondary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
    }
}
