package app.screenlens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.text.DateFormat
import java.util.Date
import android.text.format.Formatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.verticalScroll
import kotlin.concurrent.thread

private val root: File = Environment.getExternalStorageDirectory()

private fun blocked(f: File) = listOf("Android/data", "Android/obb").any {
    val p = File(root, it).path
    f.path.equals(p, true) || f.path.startsWith("$p/", true)
}

/** Adds " (1)", " (2)"… so nothing is overwritten. */
internal fun unique(dir: File, name: String): File {
    var f = File(dir, name)
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    var n = 1
    while (f.exists()) f = File(dir, "${name.take(dot)} (${n++})${name.drop(dot)}")
    return f
}

private fun transfer(source: File, dir: File, move: Boolean) {
    check(!dir.canonicalPath.startsWith(source.canonicalPath + "/") && dir != source) { "Cannot put a folder inside itself" }
    if (move && source.parentFile == dir) return
    val target = unique(dir, source.name)
    if (move && source.renameTo(target)) return
    check(source.copyRecursively(target)) { "Copy failed" }
    if (move) check(source.deleteRecursively()) { "Copied, but could not remove the original" }
}

open class FilesActivity : ComponentActivity() {
    private var granted by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) { Surface(Modifier.fillMaxSize()) { if (granted) Browser() else Grant() } } }
    }

    override fun onResume() {
        super.onResume()
        granted = Environment.isExternalStorageManager()
    }

    @Composable
    private fun Grant() = Column(Modifier.safeDrawingPadding().padding(16.dp)) {
        Text("The file manager needs All files access.")
        Button({
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        }) { Text("Grant access") }
    }

    private fun send(file: File, action: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(this, "app.screenlens.files", file)
            val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
            val intent = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (action == Intent.ACTION_VIEW) intent.setDataAndType(uri, type)
            else intent.setType(type).putExtra(Intent.EXTRA_STREAM, uri)
            startActivity(Intent.createChooser(intent, null))
        }.onFailure { Toast.makeText(this, it.message, Toast.LENGTH_LONG).show() }
    }

    @OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
    @Composable
    private fun Browser() {
        var dir by remember { mutableStateOf(root) }
        var query by remember { mutableStateOf<String?>(null) }
        var sort by remember { mutableStateOf("Name") }
        var hidden by remember { mutableStateOf(false) }
        var picked by remember { mutableStateOf(setOf<File>()) }
        var clip by remember { mutableStateOf(listOf<File>()) }
        var moving by remember { mutableStateOf(false) }
        var version by remember { mutableIntStateOf(0) }
        var busy by remember { mutableStateOf(false) }
        var files by remember { mutableStateOf(listOf<File>()) }
        var dialog by remember { mutableStateOf("") } // new, rename, delete, convert, setup
        var input by remember { mutableStateOf("") }
        var menu by remember { mutableStateOf(false) }
        var formats by remember { mutableStateOf(listOf<Preset>()) }

        LaunchedEffect(dir, query, sort, hidden, version, JobQueue.finished) {
            files = withContext(Dispatchers.IO) {
                val q = query
                val all = if (q.isNullOrBlank()) dir.listFiles()?.toList().orEmpty()
                else dir.walkTopDown().onEnter { !blocked(it) }
                    .filter { it != dir && it.name.contains(q, true) }.take(300).toList()
                val order: Comparator<File> = when (sort) {
                    "Date" -> compareByDescending { it.lastModified() }
                    "Size" -> compareByDescending { it.length() }
                    else -> compareBy { it.name.lowercase() }
                }
                all.filter { !blocked(it) && (hidden || !it.name.startsWith(".")) }
                    .sortedWith(compareByDescending<File> { it.isDirectory }.then(order))
            }
        }

        fun go(to: File) { dir = to; picked = emptySet(); query = null }
        fun work(block: () -> String?) {
            busy = true
            thread {
                val result = runCatching(block)
                runOnUiThread {
                    val message = result.getOrElse { it.message }
                    if (message != null) Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
                    busy = false; picked = emptySet(); version++
                }
            }
        }
        BackHandler(dir != root || picked.isNotEmpty() || query != null) {
            when {
                picked.isNotEmpty() -> picked = emptySet()
                query != null -> query = null
                else -> go(dir.parentFile ?: root)
            }
        }

        @Composable fun icon(id: Int, label: String, click: () -> Unit) =
            IconButton(click) { Icon(painterResource(id), label) }

        Scaffold(
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            val q = query
                            if (q != null) TextField(q, { query = it }, placeholder = { Text("Search") }, singleLine = true)
                            else Text(if (picked.isNotEmpty()) "${picked.size} selected"
                                else if (dir == root) "Internal storage" else dir.name, maxLines = 1)
                        },
                        navigationIcon = {
                            if (picked.isNotEmpty()) icon(R.drawable.ic_close, "Clear") { picked = emptySet() }
                            else if (dir != root) icon(R.drawable.ic_back, "Back") { go(dir.parentFile ?: root) }
                        },
                        actions = {
                            icon(R.drawable.ic_search, "Search") { query = if (query == null) "" else null }
                            icon(R.drawable.ic_more, "Menu") { menu = true }
                            DropdownMenu(menu, { menu = false }) {
                                fun pick(block: () -> Unit) { menu = false; block() }
                                @Composable fun item(label: String, block: () -> Unit) =
                                    DropdownMenuItem({ Text(label) }, { pick(block) })
                                item("New folder") { input = ""; dialog = "new" }
                                item("Select all") { picked = files.toSet() }
                                item("Sort: $sort") { sort = when (sort) { "Name" -> "Date"; "Date" -> "Size"; else -> "Name" } }
                                item(if (hidden) "Hide hidden files" else "Show hidden files") { hidden = !hidden }
                                item("Plugins") { startActivity(Intent(this@FilesActivity, PluginsActivity::class.java)) }
                                item("Setup and floating button") { dialog = "setup" }
                            }
                        },
                    )
                    if (dir == root && query == null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Download", "DCIM", "Pictures", "Movies", "Music", "Documents").forEach { name ->
                            AssistChip({ go(File(root, name)) }, { Text(name) })
                        }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            bottomBar = {
                if (picked.isNotEmpty() || clip.isNotEmpty()) BottomAppBar {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        @Composable fun action(label: String, on: Boolean = true, click: () -> Unit) =
                            TextButton(click, enabled = on && !busy) { Text(label) }
                        if (picked.isEmpty()) {
                            action("Paste ${clip.size} here") {
                                val items = clip
                                val move = moving
                                val to = dir
                                clip = emptyList()
                                work { items.forEach { transfer(it, to, move) }; "Done" }
                            }
                            action("Cancel") { clip = emptyList() }
                        } else {
                            val one = picked.singleOrNull()?.takeIf { it.isFile }
                            action("Copy") { clip = picked.toList(); moving = false; picked = emptySet() }
                            action("Move") { clip = picked.toList(); moving = true; picked = emptySet() }
                            action("Delete") { dialog = "delete" }
                            action("Rename", picked.size == 1) { input = picked.first().name; dialog = "rename" }
                            action("Share", one != null) { send(one!!, Intent.ACTION_SEND) }
                            action("Convert", one != null && Converter.isMedia(one)) {
                                val source = one!!
                                busy = true
                                thread {
                                    val found = runCatching { Converter.presets(applicationContext, source) }.getOrDefault(emptyList())
                                    runOnUiThread { formats = found; busy = false; dialog = "convert" }
                                }
                            }
                        }
                    }
                }
            },
        ) { pad ->
            if (files.isEmpty()) Box(Modifier.padding(pad).fillMaxSize(), Alignment.Center) { Text("Nothing here") }
            else LazyColumn(Modifier.padding(pad)) {
                items(files, key = { it.path }) { file ->
                    val date = DateFormat.getDateInstance().format(Date(file.lastModified()))
                    ListItem(
                        headlineContent = { Text(file.name, maxLines = 2) },
                        supportingContent = {
                            Text(if (file.isDirectory) date else "${Formatter.formatShortFileSize(this@FilesActivity, file.length())} · $date")
                        },
                        leadingContent = {
                            Icon(painterResource(when {
                                file.isDirectory -> R.drawable.ic_files
                                file.extension.lowercase() in Converter.images -> R.drawable.ic_image
                                file.extension.lowercase() in Converter.videos -> R.drawable.ic_video
                                file.extension.lowercase() in Converter.audios -> R.drawable.ic_audio
                                else -> R.drawable.ic_copy
                            }), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                        },
                        trailingContent = { if (picked.isNotEmpty()) Checkbox(file in picked, null) },
                        modifier = Modifier.combinedClickable(
                            onClick = {
                                if (picked.isNotEmpty()) picked = if (file in picked) picked - file else picked + file
                                else if (file.isDirectory) go(file) else send(file, Intent.ACTION_VIEW)
                            },
                            onLongClick = { picked = picked + file },
                        ),
                    )
                }
            }
        }

        if (dialog == "setup") SetupDialog { dialog = "" }
        else if (dialog == "convert") AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Convert to") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (formats.isEmpty()) Text("No supported format on this device")
                    formats.forEach { preset ->
                        TextButton({
                            val source = picked.first()
                            dialog = ""
                            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
                            JobQueue.add(applicationContext, ConvertJob(source, preset))
                            picked = emptySet()
                        }) { Text(preset.ext.uppercase()) }
                    }
                }
            },
            confirmButton = { TextButton({ dialog = "" }) { Text("Cancel") } },
        )
        else if (dialog.isNotEmpty()) AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text(mapOf("new" to "New folder", "rename" to "Rename", "delete" to "Delete ${picked.size} item(s)?")[dialog] ?: "") },
            text = {
                if (dialog == "delete") Text("This cannot be undone.")
                else OutlinedTextField(input, { input = it }, singleLine = true)
            },
            confirmButton = {
                TextButton({
                    val kind = dialog
                    val chosen = picked
                    val name = input.trim()
                    val here = dir
                    dialog = ""
                    work {
                        if (kind == "delete") chosen.forEach { check(it.deleteRecursively()) { "Could not delete ${it.name}" } }
                        else {
                            check(name.isNotEmpty() && '/' !in name && name != "." && name != "..") { "Invalid name" }
                            if (kind == "new") check(File(here, name).mkdir()) { "Already exists or cannot create" }
                            else chosen.first().let {
                                val to = File(it.parentFile, name)
                                check(!to.exists() && it.renameTo(to)) { "Name is taken or rename failed" }
                            }
                        }
                        null
                    }
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } },
        )
    }
}
