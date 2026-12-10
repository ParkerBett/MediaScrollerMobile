package nz.parkerbett.mediascroller

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.ThumbUpOffAlt
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Kind { IMAGE, VIDEO, AUDIO }
private enum class Filter(val label: String) { ALL("All"), IMAGES("Images"), VIDEOS("Videos"), AUDIO("Audio") }
private data class Media(val uri: Uri, val name: String, val mime: String, val kind: Kind, val folder: String)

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
    var isVideoPlaying by remember { mutableStateOf(false) }
    var showFolderManager by remember { mutableStateOf(false) }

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
                    DocumentFile.fromTreeUri(context, uri)?.let { scan(it, it.name ?: "Folder", this, 0) }
                }
            }.sortedBy { it.name.lowercase() }
        }
        busy = false
    }

    val shown = media.filter {
        when (filter) {
            Filter.ALL -> true
            Filter.IMAGES -> it.kind == Kind.IMAGE
            Filter.VIDEOS -> it.kind == Kind.VIDEO
            Filter.AUDIO -> it.kind == Kind.AUDIO
        }
    }
    val pagerState = key(filter, shown.size) { rememberPagerState(pageCount = { shown.size }) }
    LaunchedEffect(pagerState.currentPage, filter) { isVideoPlaying = false }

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
                folders.isEmpty() -> EmptyLibrary { showFolderManager = true }
                shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No matching media found.", color = Color.White)
                }
                else -> VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    key = { page -> shown[page].uri.toString() }
                ) { page ->
                    val item = shown[page]
                    MediaPage(
                        item = item,
                        isCurrent = pagerState.currentPage == page,
                        onVideoPlayingChanged = { playing ->
                            if (pagerState.currentPage == page) isVideoPlaying = playing
                        }
                    )
                }
            }

            // Floating header stays out of the way while a video is playing.
            if (!isVideoPlaying) Column(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Color(0x99000000)).padding(top = 8.dp, bottom = 8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("MediaScroller", style = MaterialTheme.typography.titleLarge, color = Color.White)
                        Text("YOUR MEDIA", style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
                    }
                    Text(
                        if (shown.isEmpty()) "0 items" else "${(pagerState.currentPage + 1).coerceAtMost(shown.size)} / ${shown.size}",
                        style = MaterialTheme.typography.labelMedium, color = Color.White
                    )
                    IconButton(onClick = { refresh++ }) {
                        Icon(Icons.Default.Refresh, "Refresh", tint = Color.White)
                    }
                    IconButton(onClick = { showFolderManager = true }) {
                        Icon(Icons.Default.FolderOpen, "Manage folders", tint = Color.White)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Filter.entries.forEach { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(f.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color.White,
                                selectedLabelColor = Color.Black,
                                labelColor = Color.White,
                                containerColor = Color(0x55333333)
                            )
                        )
                    }
                }
            }

            if (folders.isNotEmpty()) {
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${folders.size} folders in your library", color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
                    TextButton(onClick = {
                        folders.toList().forEach { uri ->
                            runCatching {
                                context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                        }
                        folders.clear()
                        prefs.edit().remove("folders").apply()
                        media = emptyList()
                    }) { Text("Clear library", color = Color.White) }
                }
            }

            if (showFolderManager) {
                AlertDialog(
                    onDismissRequest = { showFolderManager = false },
                    title = { Text("Your folders") },
                    text = {
                        Column(
                            Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Add as many folders as you like. Android opens its folder picker separately for each one.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (folders.isEmpty()) Text("No folders selected yet.")
                            folders.toList().forEach { uri ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        DocumentFile.fromTreeUri(context, uri)?.name ?: "Selected folder",
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton(onClick = {
                                        runCatching {
                                            context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        folders.remove(uri)
                                        prefs.edit().putStringSet("folders", folders.map { it.toString() }.toSet()).apply()
                                    }) {
                                        Icon(Icons.Default.DeleteOutline, "Remove folder")
                                    }
                                }
                            }
                            OutlinedButton(onClick = { picker.launch(null) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.FolderOpen, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Add another folder")
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showFolderManager = false }) { Text("Done") } },
                    containerColor = MaterialTheme.colorScheme.surface
                )
            }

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
private fun MediaPage(
    item: Media,
    isCurrent: Boolean,
    onVideoPlayingChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (item.kind) {
            Kind.IMAGE -> if (isCurrent) ImageContent(item) else MediaPlaceholder(item)
            Kind.VIDEO -> {
                key(item.uri, isCurrent) {
                    if (isCurrent) {
                        var videoView by remember(item.uri) { mutableStateOf<VideoView?>(null) }
                        var playing by remember(item.uri) { mutableStateOf(true) }
                        Box(Modifier.fillMaxSize()) {
                            AndroidView(
                                factory = { viewContext ->
                                    VideoView(viewContext).apply {
                                        videoView = this
                                        setVideoURI(item.uri)
                                        setOnPreparedListener { player ->
                                            player.isLooping = true
                                            start()
                                            playing = true
                                            onVideoPlayingChanged(true)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxSize().clickable {
                                    videoView?.let { view ->
                                        if (view.isPlaying) {
                                            view.pause()
                                            playing = false
                                            onVideoPlayingChanged(false)
                                        } else {
                                            view.start()
                                            playing = true
                                            onVideoPlayingChanged(true)
                                        }
                                    }
                                },
                                onRelease = { it.stopPlayback(); videoView = null; onVideoPlayingChanged(false) }
                            )
                            if (!playing) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    "Play video",
                                    tint = Color.White,
                                    modifier = Modifier.align(Alignment.Center).size(72.dp)
                                )
                            }
                        }
                    } else {
                        MediaPlaceholder(item)
                    }
                }
            }
            Kind.AUDIO -> MediaPlaceholder(item)
        }

        val prefs = remember { context.getSharedPreferences("media_scroller", 0) }
        val itemKey = remember(item.uri) { item.uri.toString().hashCode().toString() }
        var liked by remember(item.uri) { mutableStateOf(prefs.getBoolean("liked_$itemKey", false)) }
        var favorite by remember(item.uri) { mutableStateOf(prefs.getBoolean("favorite_$itemKey", false)) }
        var note by remember(item.uri) { mutableStateOf(prefs.getString("note_$itemKey", "").orEmpty()) }
        var showNotes by remember(item.uri) { mutableStateOf(false) }

        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            FeedAction(if (liked) Icons.Default.ThumbUp else Icons.Default.ThumbUpOffAlt, if (liked) "Liked" else "Like") {
                liked = !liked
                prefs.edit().putBoolean("liked_$itemKey", liked).apply()
            }
            FeedAction(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (favorite) "Saved" else "Favorite") {
                favorite = !favorite
                prefs.edit().putBoolean("favorite_$itemKey", favorite).apply()
            }
            FeedAction(Icons.Default.Notes, "Notes") { showNotes = true }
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

        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth(0.82f)
                .padding(start = 18.dp, bottom = 76.dp, end = 8.dp)
        ) {
            Text(item.name, color = Color.White, style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(item.folder, color = Color.LightGray, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when (item.kind) {
                    Kind.IMAGE -> "PHOTO"
                    Kind.VIDEO -> "VIDEO"
                    Kind.AUDIO -> "AUDIO"
                },
                color = Color(0xFFFF8295), style = MaterialTheme.typography.labelSmall
            )
        }
    }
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

private fun scan(dir: DocumentFile, root: String, out: MutableList<Media>, depth: Int) {
    if (depth > 20 || !dir.isDirectory || !dir.canRead()) return
    dir.listFiles().forEach { file ->
        if (file.isDirectory) scan(file, root, out, depth + 1)
        else {
            val mime = file.type ?: mimeFromName(file.name.orEmpty())
            val kind = when {
                mime.startsWith("image/") -> Kind.IMAGE
                mime.startsWith("video/") -> Kind.VIDEO
                mime.startsWith("audio/") -> Kind.AUDIO
                else -> null
            }
            if (kind != null) out.add(
                Media(file.uri, file.name ?: "Unnamed", mime, kind, root)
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
