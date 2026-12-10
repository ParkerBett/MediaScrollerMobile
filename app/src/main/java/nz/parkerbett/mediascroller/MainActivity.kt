package nz.parkerbett.mediascroller

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class Kind { IMAGE, VIDEO, AUDIO }
private enum class Filter(val label: String) { ALL("All"), IMAGES("Images"), VIDEOS("Videos"), AUDIO("Audio") }
private enum class LibrarySection { FEED, FAVORITES, NOTES, FOLDERS }
private data class Media(val uri: Uri, val name: String, val mime: String, val kind: Kind, val folder: String, val folderUri: Uri)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MediaApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("media_scroller", 0) }
    val folders = remember {
        mutableStateListOf<Uri>().apply {
            prefs.getStringSet("folders", emptySet()).orEmpty().forEach { add(Uri.parse(it)) }
        }
    }
    var media by remember { mutableStateOf<List<Media>>(emptyList()) }
    var filter by remember { mutableStateOf(Filter.ALL) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var section by remember { mutableStateOf(LibrarySection.FEED) }
    var metadataRevision by remember { mutableIntStateOf(0) }
    var selectedFavorite by remember { mutableStateOf<Media?>(null) }
    var selectedFolder by remember { mutableStateOf<Uri?>(null) }
    var selectedFolderMedia by remember { mutableStateOf<Media?>(null) }
    var selectedNote by remember { mutableStateOf<Media?>(null) }
    var selectedNoteText by remember { mutableStateOf("") }
    var shuffleSeed by remember { mutableIntStateOf(-1) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (uri !in folders) folders.add(uri)
                prefs.edit().putStringSet("folders", folders.map { it.toString() }.toSet()).apply()
            }
        }
    }

    LaunchedEffect(folders.toList(), refresh) {
        busy = true
        media = withContext(Dispatchers.IO) {
            buildList {
                folders.forEach { uri ->
                    DocumentFile.fromTreeUri(context, uri)?.let { scan(it, it.name ?: "Folder", uri, this, 0) }
                }
            }.sortedBy { it.name.lowercase() }
        }
        busy = false
    }

    val shown = remember(media, section, metadataRevision, shuffleSeed) {
        when (section) {
            LibrarySection.FEED -> if (shuffleSeed >= 0) media.shuffled(kotlin.random.Random(shuffleSeed)) else media
            LibrarySection.FAVORITES -> media.filter { it.kind == Kind.VIDEO && prefs.getBoolean("favorite_${it.uri.toString().hashCode()}", false) }
            LibrarySection.NOTES -> media.filter { !prefs.getString("note_${it.uri.toString().hashCode()}", "").isNullOrBlank() }
            LibrarySection.FOLDERS -> emptyList()
        }
    }
    val pagerState = rememberPagerState(pageCount = { shown.size })

    LaunchedEffect(section, shuffleSeed) {
        selectedFavorite = null
        selectedFolder = null
        selectedFolderMedia = null
        selectedNote = null
        if (shown.isNotEmpty()) pagerState.scrollToPage(0)
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Color.Black,
        surface = Color(0xFF171717),
        primary = Color(0xFFFF3B5C)
    )) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            when {
                busy -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
                folders.isEmpty() && section != LibrarySection.FOLDERS -> EmptyLibrary { section = LibrarySection.FOLDERS }
                section == LibrarySection.FAVORITES && selectedFavorite == null -> {
                    if (shown.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No favorite videos yet.", color = Color.White)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize().padding(bottom = 88.dp, top = 12.dp),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(shown, key = { it.uri.toString() }) { item ->
                                MediaSelectionTile(item = item, onClick = { selectedFavorite = item })
                            }
                        }
                    }
                }
                section == LibrarySection.NOTES -> {
                    if (shown.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No saved notes yet.", color = Color.White)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize().padding(bottom = 88.dp, top = 12.dp),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(shown, key = { it.uri.toString() }) { item ->
                                MediaSelectionTile(item = item, onClick = {
                                    selectedNote = item
                                    selectedNoteText = prefs.getString("note_${item.uri.toString().hashCode()}", "").orEmpty()
                                })
                            }
                        }
                    }
                }
                section == LibrarySection.FOLDERS && selectedFolder != null && selectedFolderMedia != null -> {
                    Box(Modifier.fillMaxSize().padding(bottom = 144.dp)) {
                        MediaPage(
                            item = selectedFolderMedia!!,
                            isCurrent = true,
                            onMetadataChanged = { metadataRevision++ }
                        )
                        TextButton(
                            onClick = { selectedFolderMedia = null },
                            modifier = Modifier.align(Alignment.TopStart).padding(top = 8.dp, start = 8.dp)
                        ) { Text("Back to folder", color = Color.White) }
                    }
                }
                section == LibrarySection.FOLDERS && selectedFolder != null -> {
                    val folderItems = media.filter {
                        it.folderUri == selectedFolder && (it.kind == Kind.IMAGE || it.kind == Kind.VIDEO)
                    }
                    Column(Modifier.fillMaxSize().padding(bottom = 88.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { selectedFolder = null }) { Text("Back") }
                            Text(
                                DocumentFile.fromTreeUri(context, selectedFolder!!)?.name ?: "Folder",
                                color = Color.White,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (folderItems.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("No photos or videos in this folder.", color = Color.LightGray)
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(folderItems, key = { it.uri.toString() }) { item ->
                                    MediaSelectionTile(item = item, onClick = { selectedFolderMedia = item })
                                }
                            }
                        }
                    }
                }
                section == LibrarySection.FOLDERS -> {
                    Column(
                        Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 100.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("Folders", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                        Text("Manage folders and browse their photos and videos.", color = Color.LightGray)
                        if (folders.isEmpty()) Text("No folders selected yet.", color = Color.LightGray)
                        folders.toList().forEach { uri ->
                            Row(
                                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                                    .background(Color(0xFF202020))
                                    .clickable { selectedFolder = uri }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.FolderOpen, null, tint = Color.White)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        DocumentFile.fromTreeUri(context, uri)?.name ?: "Selected folder",
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text("Browse photos and videos", color = Color.LightGray,
                                        style = MaterialTheme.typography.labelSmall)
                                }
                                IconButton(onClick = {
                                    runCatching {
                                        context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    folders.remove(uri)
                                    prefs.edit().putStringSet("folders", folders.map { it.toString() }.toSet()).apply()
                                }) { Icon(Icons.Default.DeleteOutline, "Remove folder", tint = Color.White) }
                            }
                        }
                        Button(onClick = { picker.launch(null) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.FolderOpen, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Add another folder")
                        }
                    }
                }
                section == LibrarySection.FAVORITES && selectedFavorite != null -> {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().padding(bottom = 144.dp)) {
                            MediaPage(item = selectedFavorite!!, isCurrent = true,
                                onMetadataChanged = { metadataRevision++ })
                        }
                        TextButton(
                            onClick = { selectedFavorite = null },
                            modifier = Modifier.align(Alignment.TopStart).padding(top = 12.dp, start = 8.dp)
                        ) { Text("Back to favorites", color = Color.White) }
                    }
                }
                shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No matching media found.", color = Color.White)
                }
                else -> VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize().padding(bottom = 144.dp),
                    key = { page -> shown[page].uri.toString() }
                ) { page ->
                    val item = shown[page]
                    MediaPage(item = item, isCurrent = pagerState.currentPage == page,
                        onMetadataChanged = { metadataRevision++ },
                        onShuffle = { shuffleSeed = kotlin.random.Random.nextInt() })
                }
            }

            if (folders.isNotEmpty()) {
                NavigationBar(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    containerColor = Color(0xFF171717),
                    contentColor = Color.White
                ) {
                    NavigationBarItem(
                        selected = section == LibrarySection.FEED,
                        onClick = { section = LibrarySection.FEED; selectedFolder = null; selectedFolderMedia = null },
                        icon = { Icon(Icons.Default.Home, contentDescription = "Feed") },
                        label = { Text("Feed") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFFFF8295),
                            selectedTextColor = Color(0xFFFF8295),
                            indicatorColor = Color(0xFF44212A),
                            unselectedIconColor = Color.LightGray,
                            unselectedTextColor = Color.LightGray
                        )
                    )
                    NavigationBarItem(
                        selected = section == LibrarySection.FAVORITES,
                        onClick = { section = LibrarySection.FAVORITES; selectedFolder = null; selectedFolderMedia = null },
                        icon = { Icon(Icons.Default.Favorite, contentDescription = "Favorites") },
                        label = { Text("Favorites") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFFFF8295), selectedTextColor = Color(0xFFFF8295),
                            indicatorColor = Color(0xFF44212A), unselectedIconColor = Color.LightGray,
                            unselectedTextColor = Color.LightGray
                        )
                    )
                    NavigationBarItem(
                        selected = section == LibrarySection.NOTES,
                        onClick = { section = LibrarySection.NOTES; selectedFolder = null; selectedFolderMedia = null },
                        icon = { Icon(Icons.Default.Notes, contentDescription = "Notes") },
                        label = { Text("Notes") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFFFF8295), selectedTextColor = Color(0xFFFF8295),
                            indicatorColor = Color(0xFF44212A), unselectedIconColor = Color.LightGray,
                            unselectedTextColor = Color.LightGray
                        )
                    )
                    NavigationBarItem(
                        selected = section == LibrarySection.FOLDERS,
                        onClick = { section = LibrarySection.FOLDERS; selectedFolder = null; selectedFolderMedia = null },
                        icon = { Icon(Icons.Default.FolderOpen, contentDescription = "Folders") },
                        label = { Text("Folders") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFFFF8295), selectedTextColor = Color(0xFFFF8295),
                            indicatorColor = Color(0xFF44212A), unselectedIconColor = Color.LightGray,
                            unselectedTextColor = Color.LightGray
                        )
                    )
                }
            }

            if (selectedNote != null) {
                AlertDialog(
                    onDismissRequest = { selectedNote = null },
                    title = {
                        Text(selectedNote!!.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    text = {
                        OutlinedTextField(
                            value = selectedNoteText,
                            onValueChange = { selectedNoteText = it },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 4,
                            maxLines = 10
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val key = "note_${selectedNote!!.uri.toString().hashCode()}"
                            prefs.edit().putString(key, selectedNoteText).apply()
                            metadataRevision++
                            selectedNote = null
                        }) { Text("Save") }
                    },
                    dismissButton = {
                        TextButton(onClick = { selectedNote = null }) { Text("Close") }
                    },
                    containerColor = MaterialTheme.colorScheme.surface
                )
            }
        }
    }
}

@Composable
private fun MediaSelectionTile(item: Media, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(Color(0xFF202020)).clickable(onClick = onClick)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(9f / 16f).background(Color(0xFF101010))) {
            MediaThumbnail(item)
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 9.dp)
            ) {
                Text(item.name, color = Color.White, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun MediaThumbnail(item: Media) {
    val context = LocalContext.current
    var bitmap by remember(item.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.uri) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, item.uri)
                    retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {
                    retriever.release()
                }
            }.getOrNull()
        }
    }
    if (bitmap != null) {
        androidx.compose.foundation.Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = item.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                when (item.kind) {
                    Kind.IMAGE -> Icons.Default.Image
                    Kind.VIDEO -> Icons.Default.Movie
                    Kind.AUDIO -> Icons.Default.AudioFile
                },
                contentDescription = null, tint = Color.White, modifier = Modifier.size(42.dp)
            )
        }
    }
}

@Composable
private fun EmptyLibrary(onAddFolder: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Color.Black).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.FolderOpen, null, tint = Color.White, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(18.dp))
        Text("Your media feed starts here", color = Color.White,
            style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("Choose folders on your device and swipe through your images, videos and audio.",
            color = Color.LightGray)
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAddFolder) { Text("Choose folders") }
    }
}

@Composable
private fun MediaPage(item: Media, isCurrent: Boolean, onMetadataChanged: () -> Unit, onShuffle: (() -> Unit)? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("media_scroller", 0) }
    val itemKey = remember(item.uri) { item.uri.toString().hashCode().toString() }
    var favorite by remember(item.uri) { mutableStateOf(prefs.getBoolean("favorite_$itemKey", false)) }
    var note by remember(item.uri) { mutableStateOf(prefs.getString("note_$itemKey", "").orEmpty()) }
    var showNotes by remember(item.uri) { mutableStateOf(false) }

    var player by remember(item.uri) { mutableStateOf<ExoPlayer?>(null) }
    var playing by remember(item.uri) { mutableStateOf(false) }
    var durationMs by remember(item.uri) { mutableLongStateOf(0L) }
    var positionMs by remember(item.uri) { mutableLongStateOf(0L) }
    var seekPosition by remember(item.uri) { mutableFloatStateOf(0f) }
    var seeking by remember(item.uri) { mutableStateOf(false) }
    var playbackSpeed by remember(item.uri) { mutableFloatStateOf(1f) }
    var speedMenuExpanded by remember(item.uri) { mutableStateOf(false) }

    LaunchedEffect(player, isCurrent, seeking) {
        while (isCurrent && player != null) {
            val activePlayer = player
            if (activePlayer != null && !seeking) {
                positionMs = activePlayer.currentPosition.coerceAtLeast(0L)
                durationMs = activePlayer.duration.coerceAtLeast(0L)
                seekPosition = positionMs.toFloat()
            }
            delay(250)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                when (item.kind) {
                    Kind.IMAGE -> if (isCurrent) ImageContent(item) else MediaPlaceholder(item)
                    Kind.VIDEO -> {
                        if (isCurrent) {
                            AndroidView(
                                factory = { viewContext ->
                                    val exoPlayer = ExoPlayer.Builder(viewContext).build().apply {
                                        setSeekParameters(SeekParameters.EXACT)
                                        setMediaItem(PlayerMediaItem.fromUri(item.uri))
                                        repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
                                        addListener(object : androidx.media3.common.Player.Listener {
                                            override fun onPlaybackStateChanged(playbackState: Int) {
                                                durationMs = duration.coerceAtLeast(0L)
                                                playing = isPlaying
                                            }
                                            override fun onIsPlayingChanged(isPlayingNow: Boolean) {
                                                playing = isPlayingNow
                                            }
                                        })
                                        prepare()
                                        playWhenReady = true
                                    }
                                    exoPlayer.setPlaybackSpeed(playbackSpeed)
                                    player = exoPlayer
                                    PlayerView(viewContext).apply {
                                        useController = false
                                        this.player = exoPlayer
                                    }
                                },
                                modifier = Modifier.fillMaxSize().clickable {
                                    player?.let { activePlayer ->
                                        if (activePlayer.isPlaying) {
                                            activePlayer.pause()
                                            playing = false
                                        } else {
                                            activePlayer.play()
                                            playing = true
                                        }
                                    }
                                },
                                onRelease = {
                                    val releasedPlayer = it.player
                                    releasedPlayer?.release()
                                    it.player = null
                                    if (player === releasedPlayer) player = null
                                }
                            )
                            if (!playing) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    "Play video",
                                    tint = Color.White,
                                    modifier = Modifier.align(Alignment.Center).size(72.dp)
                                )
                            }
                        } else {
                            MediaPlaceholder(item)
                        }
                    }
                    Kind.AUDIO -> MediaPlaceholder(item)
                }
            }

            Column(
                Modifier.fillMaxWidth().background(Color(0xFF171717))
                    .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(item.folder, color = Color.LightGray,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when (item.kind) {
                                Kind.IMAGE -> "PHOTO"
                                Kind.VIDEO -> "VIDEO"
                                Kind.AUDIO -> "AUDIO"
                            },
                            color = Color(0xFFFF8295),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (onShuffle != null) {
                        FeedAction(Icons.Default.Shuffle, "Shuffle", onShuffle)
                        Spacer(Modifier.width(6.dp))
                    }
                    if (item.kind == Kind.VIDEO) {
                        Box {
                            TextButton(
                                onClick = { speedMenuExpanded = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("${playbackSpeed}x", color = Color.White,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                            DropdownMenu(
                                expanded = speedMenuExpanded,
                                onDismissRequest = { speedMenuExpanded = false }
                            ) {
                                (1..30).map { it / 10f }.forEach { speed ->
                                    DropdownMenuItem(
                                        text = { Text("${"%.1f".format(speed)}x") },
                                        onClick = {
                                            playbackSpeed = speed
                                            player?.setPlaybackSpeed(speed)
                                            speedMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    FeedAction(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        if (favorite) "Favorited" else "Favorite") {
                        favorite = !favorite
                        prefs.edit().putBoolean("favorite_$itemKey", favorite).apply()
                        onMetadataChanged()
                    }
                    Spacer(Modifier.width(6.dp))
                    FeedAction(Icons.Default.Notes, "Notes") { showNotes = true }
                }

                if (item.kind == Kind.VIDEO && isCurrent) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(positionMs), color = Color.LightGray,
                            style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = if (durationMs > 0) seekPosition.coerceIn(0f, durationMs.toFloat()) else 0f,
                            onValueChange = {
                                seeking = true
                                seekPosition = it
                            },
                            onValueChangeFinished = {
                                player?.seekTo(seekPosition.toLong())
                                positionMs = seekPosition.toLong()
                                seeking = false
                            },
                            valueRange = 0f..(durationMs.coerceAtLeast(1L).toFloat()),
                            enabled = durationMs > 0,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFFFF8295),
                                activeTrackColor = Color(0xFFFF8295)
                            )
                        )
                        Text(formatTime(durationMs), color = Color.LightGray,
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        if (showNotes) {
            AlertDialog(
                onDismissRequest = { showNotes = false },
                title = { Text("Notes") },
                text = {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 8,
                        placeholder = { Text("Write a note about this media...") }
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        prefs.edit().putString("note_$itemKey", note).apply()
                        onMetadataChanged()
                        showNotes = false
                    }) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        note = prefs.getString("note_$itemKey", "").orEmpty()
                        showNotes = false
                    }) { Text("Cancel") }
                }
            )
        }
    }
}

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

@Composable
private fun ImageContent(item: Media) {
    val context = LocalContext.current
    var bitmap by remember(item.uri) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(item.uri) { mutableStateOf(false) }

    LaunchedEffect(item.uri) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(item.uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                val targetWidth = 1440
                val targetHeight = 1920
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= targetWidth ||
                    bounds.outHeight / (sample * 2) >= targetHeight) {
                    sample *= 2
                }
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(item.uri)?.use {
                    BitmapFactory.decodeStream(it, null, options)
                }
            }.getOrNull()
        }
        failed = bitmap == null
    }

    when {
        bitmap != null -> androidx.compose.foundation.Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = item.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit
        )
        failed -> MediaPlaceholder(item)
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
    }
}

@Composable
private fun MediaPlaceholder(item: Media) {
    val icon = when (item.kind) {
        Kind.IMAGE -> Icons.Default.Image
        Kind.VIDEO -> Icons.Default.Movie
        Kind.AUDIO -> Icons.Default.AudioFile
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF101010)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(92.dp))
        Spacer(Modifier.height(14.dp))
        Text(item.name, color = Color.White, style = MaterialTheme.typography.titleMedium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (item.kind == Kind.AUDIO) {
            Text("Audio file", color = Color.LightGray)
        }
    }
}

@Composable
private fun FeedAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0x77000000))
        ) { Icon(icon, label, tint = Color.White) }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

private fun scan(dir: DocumentFile, root: String, rootUri: Uri, out: MutableList<Media>, depth: Int) {
    if (depth > 20 || !dir.isDirectory || !dir.canRead()) return
    dir.listFiles().forEach { file ->
        if (file.isDirectory) scan(file, root, rootUri, out, depth + 1)
        else {
            val mime = file.type ?: mimeFromName(file.name.orEmpty())
            val kind = when {
                mime.startsWith("image/") -> Kind.IMAGE
                mime.startsWith("video/") -> Kind.VIDEO
                mime.startsWith("audio/") -> Kind.AUDIO
                else -> null
            }
            if (kind != null) out.add(
                Media(file.uri, file.name ?: "Unnamed", mime, kind, root, rootUri)
            )
        }
    }
}

private fun mimeFromName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "mp4", "m4v" -> "video/mp4"
    "mkv" -> "video/x-matroska"
    "webm" -> "video/webm"
    "mp3" -> "audio/mpeg"
    "m4a" -> "audio/mp4"
    "wav" -> "audio/wav"
    "flac" -> "audio/flac"
    "ogg" -> "audio/ogg"
    else -> "application/octet-stream"
}
