package nz.parkerbett.mediascroller

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(topBar = {
            TopAppBar(title = { Column {
                Text("Media Scroller")
                Text("${shown.size} items", style = MaterialTheme.typography.labelSmall)
            } }, actions = {
                IconButton(onClick = { refresh++ }) { Icon(Icons.Default.Refresh, "Refresh") }
                IconButton(onClick = { picker.launch(null) }) { Icon(Icons.Default.FolderOpen, "Add folder") }
            })
        }) { inset ->
            Column(Modifier.fillMaxSize().padding(inset).padding(horizontal = 14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(vertical = 10.dp)) {
                    Filter.entries.forEach { f ->
                        FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                    }
                }
                if (busy) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                } else if (folders.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Choose a folder", style = MaterialTheme.typography.headlineSmall)
                            Text("Browse images, videos, and audio from folders you select.")
                            Button(onClick = { picker.launch(null) }, modifier = Modifier.padding(top = 12.dp)) {
                                Text("Add folder")
                            }
                        }
                    }
                } else if (shown.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No matching media found.")
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
                        items(shown, key = { it.uri.toString() }) { item ->
                            Card(Modifier.fillMaxWidth().clickable {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(item.uri, item.mime)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    })
                                }
                            }) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val icon = when (item.kind) {
                                        Kind.IMAGE -> Icons.Default.Image
                                        Kind.VIDEO -> Icons.Default.Movie
                                        Kind.AUDIO -> Icons.Default.AudioFile
                                    }
                                    Icon(icon, null, Modifier.size(36.dp))
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(item.folder, style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                if (folders.isNotEmpty()) {
                    TextButton(onClick = {
                        folders.toList().forEach { uri ->
                            runCatching { context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                        }
                        folders.clear()
                        prefs.edit().remove("folders").apply()
                        media = emptyList()
                    }, modifier = Modifier.align(Alignment.End)) { Text("Clear folders") }
                }
            }
        }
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
            if (kind != null) out.add(Media(file.uri, file.name ?: "Unnamed", mime, kind, root))
        }
    }
}

private fun mimeFromName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "gif" -> "image/gif"; "webp" -> "image/webp"
    "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"
    "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "wav" -> "audio/wav"; "flac" -> "audio/flac"; "ogg" -> "audio/ogg"
    else -> "application/octet-stream"
}
