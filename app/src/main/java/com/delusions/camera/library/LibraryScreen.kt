package com.delusions.camera.library

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import com.delusions.camera.ui.theme.CameraTokens
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val LibraryBackground = CameraTokens.Palette.black
private val LibraryPanel = CameraTokens.Palette.surface
private val LibraryMuted = CameraTokens.Palette.secondary
private val LibraryLine = CameraTokens.Palette.hairline

enum class PhotoOrigin { DELUSIONS, OTHER_CAMERA }

data class ManualPhotoCollection(val id: String, val name: String, val photoUris: Set<String>)

data class LibraryPhoto(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val dateTakenMillis: Long,
    val dateAddedSeconds: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val relativePath: String,
    val origin: PhotoOrigin
) {
    val sortDateMillis: Long
        get() = dateTakenMillis.takeIf { it > 0L } ?: dateAddedSeconds * 1000L
}

/**
 * MediaStore-backed index. Original image files remain where they are; the library stores
 * only MediaStore URIs and lightweight metadata. A short in-memory cache avoids rescanning
 * the device every time the Library destination is recomposed.
 */
object PhotoLibraryRepository {
    @Volatile private var cachedPhotos: List<LibraryPhoto> = emptyList()
    @Volatile private var lastLoadedAt: Long = 0L
    private const val CACHE_TTL_MS = 20_000L

    suspend fun load(context: Context, forceRefresh: Boolean = false): List<LibraryPhoto> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (!forceRefresh && cachedPhotos.isNotEmpty() && now - lastLoadedAt < CACHE_TTL_MS) {
                return@withContext cachedPhotos
            }

            val resolver = context.applicationContext.contentResolver
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val projection = buildList {
                add(MediaStore.Images.Media._ID)
                add(MediaStore.Images.Media.DISPLAY_NAME)
                add(MediaStore.Images.Media.MIME_TYPE)
                add(MediaStore.Images.Media.DATE_TAKEN)
                add(MediaStore.Images.Media.DATE_ADDED)
                add(MediaStore.Images.Media.WIDTH)
                add(MediaStore.Images.Media.HEIGHT)
                add(MediaStore.Images.Media.SIZE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Images.Media.RELATIVE_PATH)
                } else {
                    add(MediaStore.Images.Media.DATA)
                }
            }.toTypedArray()

            val result = mutableListOf<LibraryPhoto>()
            // Filter by likely camera-media locations in MediaStore itself. A global 1,500-row
            // limit silently hid older DELUSIONS photos whenever screenshots/downloads filled
            // the newest rows before the Kotlin folder classifier could inspect them.
            val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.RELATIVE_PATH
            } else {
                MediaStore.Images.Media.DATA
            }
            val cameraPathPatterns = arrayOf(
                "%/DCIM/%", "DCIM/%", "%/Pictures/DELUSIONS/%", "Pictures/DELUSIONS/%",
                "%/Camera/%", "%/GCam/%", "%/OpenCamera/%", "%/MIUI/%", "%/Xiaomi/%",
                "%/Samsung/%", "%/OnePlus/%", "%/Oppo/%", "%/Vivo/%", "%/Huawei/%",
                "%/Honor/%", "%/Motorola/%", "%/Realme/%", "%/Pixel/%", "%/ProCam/%"
            )
            val selection = cameraPathPatterns.joinToString(" OR ") { "$pathColumn LIKE ?" }
            val sortOrder = "${MediaStore.Images.Media.DATE_TAKEN} DESC, ${MediaStore.Images.Media.DATE_ADDED} DESC"
            val cursor = resolver.query(collection, projection, selection, cameraPathPatterns, sortOrder)

            cursor?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Images.Media._ID)
                val nameCol = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val mimeCol = c.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
                val takenCol = c.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                val addedCol = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val widthCol = c.getColumnIndex(MediaStore.Images.Media.WIDTH)
                val heightCol = c.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                val sizeCol = c.getColumnIndex(MediaStore.Images.Media.SIZE)
                val pathCol = c.getColumnIndex(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Images.Media.RELATIVE_PATH
                    else MediaStore.Images.Media.DATA
                )

                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val rawPath = if (pathCol >= 0) c.getString(pathCol).orEmpty() else ""
                    val path = normalizePath(rawPath)
                    val origin = classifyCameraFolder(path) ?: continue
                    val uri = ContentUris.withAppendedId(collection, id)
                    result += LibraryPhoto(
                        id = id,
                        uri = uri,
                        displayName = c.getString(nameCol).orEmpty(),
                        mimeType = if (mimeCol >= 0) c.getString(mimeCol).orEmpty() else "image/*",
                        dateTakenMillis = if (takenCol >= 0) c.getLong(takenCol) else 0L,
                        dateAddedSeconds = if (addedCol >= 0) c.getLong(addedCol) else 0L,
                        width = if (widthCol >= 0) c.getInt(widthCol) else 0,
                        height = if (heightCol >= 0) c.getInt(heightCol) else 0,
                        sizeBytes = if (sizeCol >= 0) c.getLong(sizeCol) else 0L,
                        relativePath = path,
                        origin = origin
                    )
                }
            }

            val deduplicated = result.distinctBy { it.uri.toString() }
                .sortedByDescending { it.sortDateMillis }
            cachedPhotos = deduplicated
            lastLoadedAt = now
            deduplicated
        }

    fun invalidate() {
        lastLoadedAt = 0L
    }

    private fun normalizePath(path: String): String =
        path.replace('\\', '/').trim('/').lowercase(Locale.ROOT)

    private fun classifyCameraFolder(path: String): PhotoOrigin? {
        if (path.isBlank()) return null
        val segments = path.split('/')
        val excluded = listOf("screenshots", "screen shots", "thumbnails", "thumbnail", ".thumbnails")
        if (segments.any { it in excluded }) return null

        if (path == "pictures/delusions" || path.startsWith("pictures/delusions/")) {
            return PhotoOrigin.DELUSIONS
        }

        // DCIM is Android's standard camera-media root. Exclude explicitly non-camera
        // subfolders; include vendor camera subfolders and nested camera modes.
        if (path == "dcim" || path.startsWith("dcim/")) {
            if (segments.any { it.contains("screenshot") || it.contains("thumbnail") }) return null
            return PhotoOrigin.OTHER_CAMERA
        }

        val cameraTokens = listOf(
            "camera", "gcam", "google camera", "open camera", "pro camera",
            "miui", "xiaomi", "samsung", "oneplus", "oplus", "oppo",
            "vivo", "huawei", "honor", "motorola", "realme", "pixel",
            "nothing", "asus", "sony", "procam"
        )
        val searchable = segments.joinToString(" ")
        return if (cameraTokens.any { searchable.contains(it) }) PhotoOrigin.OTHER_CAMERA else null
    }
}

private enum class LibraryTab(val label: String) {
    ALL("ALL"), DELUSIONS("DELUSIONS"), FAVORITES("FAVORITES"), COLLECTIONS("COLLECTIONS")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    onCameraClick: () -> Unit,
    onSettingsClick: () -> Unit,
    initialPhotoUri: Uri? = null,
    onInitialPhotoOpened: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("delusions_library", Context.MODE_PRIVATE) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var photos by remember { mutableStateOf(emptyList<LibraryPhoto>()) }
    var loading by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(LibraryTab.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var selectedPhoto by remember { mutableStateOf<LibraryPhoto?>(null) }
    var collectionFilter by remember { mutableStateOf<String?>(null) }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()) }
    var manualCollections by remember { mutableStateOf(loadManualCollections(prefs)) }
    var showCreateCollection by remember { mutableStateOf(false) }
    var newCollectionName by remember { mutableStateOf("") }

    fun hasImagePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= 34) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        } else if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    var permissionGranted by remember { mutableStateOf(hasImagePermission()) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionGranted = hasImagePermission()
        if (permissionGranted) refreshKey++
    }

    LaunchedEffect(permissionGranted, refreshKey) {
        if (permissionGranted) {
            loading = true
            photos = PhotoLibraryRepository.load(context, forceRefresh = refreshKey > 0)
            loading = false
        }
    }

    LaunchedEffect(initialPhotoUri, permissionGranted, photos) {
        val target = initialPhotoUri
        if (target != null && permissionGranted) {
            photos.firstOrNull { it.uri == target }?.let { selectedPhoto = it; onInitialPhotoOpened() }
        }
    }

    val visiblePhotos = remember(photos, activeTab, favorites, searchQuery, collectionFilter) {
        photos.filter { photo ->
            val tabMatch = when (activeTab) {
                LibraryTab.ALL -> true
                LibraryTab.DELUSIONS -> photo.origin == PhotoOrigin.DELUSIONS
                LibraryTab.FAVORITES -> photo.uri.toString() in favorites
                LibraryTab.COLLECTIONS -> collectionFilter == null || matchesCollection(photo, collectionFilter!!, manualCollections)
            }
            tabMatch && (searchQuery.isBlank() ||
                photo.displayName.contains(searchQuery, ignoreCase = true) ||
                photo.relativePath.contains(searchQuery, ignoreCase = true))
        }
    }

    BackHandler(enabled = selectedPhoto != null) { selectedPhoto = null }

    if (selectedPhoto != null) {
        PhotoViewer(
            photo = selectedPhoto!!,
            isFavorite = selectedPhoto!!.uri.toString() in favorites,
            onBack = { selectedPhoto = null },
            onToggleFavorite = {
                val key = selectedPhoto!!.uri.toString()
                favorites = if (key in favorites) favorites - key else favorites + key
                prefs.edit().putStringSet("favorites", favorites).apply()
            },
            collections = manualCollections,
            onAddToCollection = { collectionId ->
                val photoKey = selectedPhoto!!.uri.toString()
                manualCollections = manualCollections.map { collection ->
                    if (collection.id == collectionId) collection.copy(photoUris = collection.photoUris + photoKey) else collection
                }
                saveManualCollections(prefs, manualCollections)
            },
            onDeleted = {
                val deletedKey = selectedPhoto?.uri?.toString()
                if (deletedKey != null) {
                    manualCollections = manualCollections.map { it.copy(photoUris = it.photoUris - deletedKey) }
                    saveManualCollections(prefs, manualCollections)
                    favorites = favorites - deletedKey
                    prefs.edit().putStringSet("favorites", favorites).apply()
                }
                selectedPhoto = null
                PhotoLibraryRepository.invalidate()
                refreshKey++
            }
        )
        return
    }

    Column(Modifier.fillMaxSize().background(LibraryBackground)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("LIBRARY", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.2.sp)
                Text("${photos.size} PHOTOGRAPHS  /  MEDIA ARCHIVE", color = LibraryMuted, fontSize = 9.sp, letterSpacing = 1.1.sp)
            }
            TextButtonCompact("REFRESH") {
                PhotoLibraryRepository.invalidate()
                refreshKey++
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(17.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LibraryTab.values().forEach { tab ->
                Column(
                    Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable {
                        activeTab = tab
                        if (tab != LibraryTab.COLLECTIONS) collectionFilter = null
                    },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        tab.label,
                        color = if (activeTab == tab) Color.White else LibraryMuted,
                        fontSize = 10.sp,
                        fontWeight = if (activeTab == tab) FontWeight.Bold else FontWeight.Normal,
                        letterSpacing = 0.6.sp
                    )
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.width(22.dp).height(2.dp).background(if (activeTab == tab) Color.White else Color.Transparent))
                }
            }
        }

        if (showSearch) {
            androidx.compose.material3.OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                singleLine = true,
                label = { Text("SEARCH PHOTOGRAPHS") },
                trailingIcon = { TextButtonCompact("CLOSE") { showSearch = false; searchQuery = "" } }
            )
        } else {
            TextButtonCompact("SEARCH") { showSearch = true }
        }

        when {
            !permissionGranted -> Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                PermissionPrompt(
                    onRequest = {
                        val requested = when {
                            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                                Manifest.permission.READ_MEDIA_IMAGES,
                                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                            )
                            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
                            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                        }
                        permissionLauncher.launch(requested)
                    }
                )
            }
            loading && photos.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("INDEXING CAMERA FOLDERS…", color = LibraryMuted, fontSize = 11.sp, letterSpacing = 1.sp)
            }
            activeTab == LibraryTab.COLLECTIONS && collectionFilter != null -> {
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    TextButtonCompact("← COLLECTIONS") { collectionFilter = null }
                    PhotoGrid(visiblePhotos, favorites, modifier = Modifier.weight(1f).fillMaxWidth()) { selectedPhoto = it }
                }
            }
            activeTab == LibraryTab.COLLECTIONS -> CollectionsList(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                photos = photos,
                manualCollections = manualCollections,
                onCreate = { showCreateCollection = true },
                onOpen = { key -> collectionFilter = key }
            )
            visiblePhotos.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    if (activeTab == LibraryTab.DELUSIONS) "NO DELUSIONS PHOTOGRAPHS" else "NO PHOTOGRAPHS FOUND",
                    color = LibraryMuted, fontSize = 11.sp, letterSpacing = 1.sp
                )
            }
            else -> PhotoGrid(visiblePhotos, favorites, modifier = Modifier.weight(1f).fillMaxWidth()) { selectedPhoto = it }
        }


        if (showCreateCollection) {
            AlertDialog(
                onDismissRequest = { showCreateCollection = false },
                title = { Text("NEW COLLECTION") },
                text = {
                    androidx.compose.material3.OutlinedTextField(
                        value = newCollectionName,
                        onValueChange = { newCollectionName = it.take(32) },
                        singleLine = true,
                        label = { Text("COLLECTION NAME") }
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val clean = newCollectionName.trim()
                        if (clean.isNotEmpty() && manualCollections.none { it.name.equals(clean, true) }) {
                            manualCollections = manualCollections + ManualPhotoCollection(
                                id = java.util.UUID.randomUUID().toString(),
                                name = clean,
                                photoUris = emptySet()
                            )
                            saveManualCollections(prefs, manualCollections)
                            newCollectionName = ""
                            showCreateCollection = false
                        }
                    }) { Text("CREATE") }
                },
                dismissButton = { TextButton(onClick = { showCreateCollection = false }) { Text("CANCEL") } }
            )
        }

        LibraryBottomNavigation(
            selected = "LIBRARY",
            onCamera = onCameraClick,
            onLibrary = {},
            onSettings = onSettingsClick
        )
    }
}

@Composable
private fun PermissionPrompt(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("PHOTO ACCESS REQUIRED", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            "DELUSIONS needs photo access to index camera folders on this device. Only camera-folder images are shown in ALL.",
            color = LibraryMuted, fontSize = 11.sp, lineHeight = 17.sp
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onRequest) { Text("GRANT PHOTO ACCESS") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoGrid(photos: List<LibraryPhoto>, favorites: Set<String>, modifier: Modifier = Modifier, onOpen: (LibraryPhoto) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier,
        contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        items(photos, key = { it.uri.toString() }) { photo ->
            PhotoGridItem(photo, onClick = { onOpen(photo) }, isFavorite = photo.uri.toString() in favorites)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoGridItem(photo: LibraryPhoto, onClick: () -> Unit, isFavorite: Boolean) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = photo.uri) {
        value = withContext(Dispatchers.IO) { loadPhotoThumbnail(context, photo) }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(0.78f).background(LibraryPanel)
            .clickable(onClick = onClick)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = photo.displayName,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("—", color = LibraryMuted, fontSize = 18.sp)
            }
        }
        if (isFavorite) {
            Icon(
                Icons.Default.Favorite,
                contentDescription = "Favorite",
                tint = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(13.dp)
            )
        }
    }
}

@Composable
private fun CollectionsList(modifier: Modifier = Modifier, photos: List<LibraryPhoto>, manualCollections: List<ManualPhotoCollection>, onCreate: () -> Unit, onOpen: (String) -> Unit) {
    val dateGroups = photos.groupBy { photo ->
        SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date(photo.sortDateMillis))
    }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("CUSTOM COLLECTIONS", color = LibraryMuted, fontSize = 9.sp, letterSpacing = 1.2.sp)
                TextButtonCompact("+ CREATE") { onCreate() }
            }
        }
        items(manualCollections, key = { it.id }) { collection ->
            CollectionRow(collection.name.uppercase(Locale.getDefault()), "${collection.photoUris.size} PHOTOS · CUSTOM") {
                onOpen("manual:${collection.id}")
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            Text("AUTOMATIC COLLECTIONS", color = LibraryMuted, fontSize = 9.sp, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(8.dp))
        }
        item {
            CollectionRow("DELUSIONS CAMERA", "${photos.count { it.origin == PhotoOrigin.DELUSIONS }} PHOTOS") {
                onOpen("source:delusions")
            }
        }
        item {
            CollectionRow("OTHER CAMERAS", "${photos.count { it.origin == PhotoOrigin.OTHER_CAMERA }} PHOTOS") {
                onOpen("source:other")
            }
        }
        items(dateGroups.entries.toList(), key = { it.key }) { entry ->
            CollectionRow(entry.key.uppercase(Locale.getDefault()), "${entry.value.size} PHOTOS") {
                onOpen("date:${entry.key}")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CollectionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onClick).padding(vertical = 13.dp)) {
        Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.7.sp)
        Text(subtitle, color = LibraryMuted, fontSize = 9.sp, letterSpacing = 0.6.sp)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(LibraryLine))
}

private fun matchesCollection(photo: LibraryPhoto, key: String, manual: List<ManualPhotoCollection>): Boolean = when {
    key == "source:delusions" -> photo.origin == PhotoOrigin.DELUSIONS
    key == "source:other" -> photo.origin == PhotoOrigin.OTHER_CAMERA
    key.startsWith("date:") -> SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date(photo.sortDateMillis)) == key.removePrefix("date:")
    key.startsWith("manual:") -> manual.firstOrNull { it.id == key.removePrefix("manual:") }?.photoUris?.contains(photo.uri.toString()) == true
    else -> false
}

private fun loadManualCollections(prefs: android.content.SharedPreferences): List<ManualPhotoCollection> = runCatching {
    val array = JSONArray(prefs.getString("manual_collections", "[]") ?: "[]")
    buildList {
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val uris = item.optJSONArray("photos") ?: JSONArray()
            val savedUris = buildSet {
                for (j in 0 until uris.length()) add(uris.getString(j))
            }
            add(ManualPhotoCollection(item.getString("id"), item.getString("name"), savedUris))
        }
    }
}.getOrDefault(emptyList())

private fun saveManualCollections(prefs: android.content.SharedPreferences, collections: List<ManualPhotoCollection>) {
    val array = JSONArray()
    collections.forEach { collection ->
        val photos = JSONArray()
        collection.photoUris.forEach { photos.put(it) }
        array.put(JSONObject().put("id", collection.id).put("name", collection.name).put("photos", photos))
    }
    prefs.edit().putString("manual_collections", array.toString()).apply()
}

@Composable
private fun PhotoViewer(
    photo: LibraryPhoto,
    isFavorite: Boolean,
    collections: List<ManualPhotoCollection>,
    onAddToCollection: (String) -> Unit,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDeleted: () -> Unit
) {
    val context = LocalContext.current
    var showDetails by remember { mutableStateOf(false) }
    var showCollectionPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deletePending by remember { mutableStateOf(false) }

    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            PhotoLibraryRepository.invalidate()
            onDeleted()
        } else {
            deletePending = false
        }
    }

    fun deleteOriginal() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(photo.uri))
                deletePending = true
                deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
            } else {
                val deleted = context.contentResolver.delete(photo.uri, null, null) > 0
                if (deleted) {
                    PhotoLibraryRepository.invalidate()
                    onDeleted()
                } else {
                    Toast.makeText(context, "Could not delete photograph", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (security: SecurityException) {
            if (Build.VERSION.SDK_INT == 29 && security is RecoverableSecurityException) {
                val request = IntentSenderRequest.Builder(security.userAction.actionIntent.intentSender).build()
                deletePending = true
                deleteLauncher.launch(request)
            } else {
                Toast.makeText(context, "Android requires additional permission to delete this file", Toast.LENGTH_LONG).show()
            }
        } catch (error: Exception) {
            Toast.makeText(context, "Delete failed: ${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = photo.uri) {
        value = withContext(Dispatchers.IO) { loadPhotoPreview(context, photo) }
    }

    Column(Modifier.fillMaxSize().background(LibraryBackground)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White) }
            Text("PHOTOGRAPH", color = Color.White, fontSize = 11.sp, letterSpacing = 1.4.sp)
            Row {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFavorite) Color.White else LibraryMuted
                    )
                }
                IconButton(onClick = { showDetails = true }) {
                    Icon(Icons.Default.Info, contentDescription = "Details", tint = Color.White)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(bitmap = bitmap!!.asImageBitmap(), contentDescription = photo.displayName,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else {
                Text("LOADING PHOTOGRAPH…", color = LibraryMuted, fontSize = 10.sp)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ViewerAction("COLLECTION", Icons.Default.FavoriteBorder) { showCollectionPicker = true }
            ViewerAction("SHARE", Icons.Default.Share) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = photo.mimeType.ifBlank { "image/*" }
                    putExtra(Intent.EXTRA_STREAM, photo.uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share photograph"))
            }
            ViewerAction("DELETE", Icons.Default.DeleteOutline) { confirmDelete = true }
        }
    }


    if (showCollectionPicker) {
        AlertDialog(
            onDismissRequest = { showCollectionPicker = false },
            title = { Text("ADD TO COLLECTION") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (collections.isEmpty()) {
                        Text("Create a collection in the Collections section first.")
                    } else {
                        collections.forEach { collection ->
                            TextButton(onClick = {
                                onAddToCollection(collection.id)
                                showCollectionPicker = false
                                Toast.makeText(context, "Added to " + collection.name, Toast.LENGTH_SHORT).show()
                            }) { Text(collection.name) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCollectionPicker = false }) { Text("CLOSE") } }
        )
    }

    if (showDetails) {
        AlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text("PHOTO DETAILS") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    DetailLine("FILE", photo.displayName)
                    DetailLine("SOURCE", if (photo.origin == PhotoOrigin.DELUSIONS) "DELUSIONS" else "OTHER CAMERA")
                    DetailLine("DATE", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(photo.sortDateMillis)))
                    DetailLine("DIMENSIONS", if (photo.width > 0) "${photo.width} × ${photo.height}" else "UNKNOWN")
                    DetailLine("FORMAT", photo.mimeType)
                    DetailLine("SIZE", formatBytes(photo.sizeBytes))
                    DetailLine("FOLDER", photo.relativePath)
                }
            },
            confirmButton = { TextButton(onClick = { showDetails = false }) { Text("CLOSE") } }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("DELETE ORIGINAL PHOTO?") },
            text = { Text("This will delete the original file from your device and remove it from every collection. This action cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; deleteOriginal() }) { Text("DELETE") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("CANCEL") } }
        )
    }
}

@Composable
private fun ViewerAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick) { Icon(icon, contentDescription = label, tint = Color.White) }
        Text(label, color = LibraryMuted, fontSize = 9.sp, letterSpacing = 0.8.sp)
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = LibraryMuted, fontSize = 10.sp)
        Spacer(Modifier.width(12.dp))
        Text(value, color = Color.White, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TextButtonCompact(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Color.White,
        fontSize = 9.sp,
        letterSpacing = 0.9.sp,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(RoundedCornerShape(2.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 7.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryBottomNavigation(
    selected: String,
    onCamera: () -> Unit,
    onLibrary: () -> Unit,
    onSettings: () -> Unit
) {
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(LibraryLine))
        Row(
            Modifier.fillMaxWidth().height(54.dp).background(Color(0xFF0D0D0D)),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("CAMERA", "LIBRARY", "SETTINGS").forEach { destination ->
                val action = when (destination) {
                    "CAMERA" -> onCamera
                    "SETTINGS" -> onSettings
                    else -> onLibrary
                }
                Column(
                    Modifier.weight(1f).fillMaxSize().combinedClickable(onClick = action, onLongClick = action),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(destination, color = if (selected == destination) Color.White else LibraryMuted,
                        fontSize = 10.sp, fontWeight = if (selected == destination) FontWeight.Bold else FontWeight.Normal,
                        letterSpacing = 1.sp)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(22.dp).height(2.dp).background(if (selected == destination) Color.White else Color.Transparent))
                }
            }
        }
    }
}

private suspend fun loadPhotoThumbnail(context: Context, photo: LibraryPhoto): Bitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                context.contentResolver.loadThumbnail(photo.uri, Size(420, 540), null)
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Thumbnails.getThumbnail(
                    context.contentResolver, photo.id, MediaStore.Images.Thumbnails.MINI_KIND, null
                )
            }
        }.getOrNull()
    }

private suspend fun loadPhotoPreview(context: Context, photo: LibraryPhoto): Bitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                context.contentResolver.loadThumbnail(photo.uri, Size(1800, 1800), null)
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Thumbnails.getThumbnail(
                    context.contentResolver, photo.id, MediaStore.Images.Thumbnails.FULL_SCREEN_KIND, null
                )
            }
        }.getOrNull()
    }

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "UNKNOWN"
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}
