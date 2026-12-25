package app.screenlens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import kotlin.concurrent.thread

private val root: File = Environment.getExternalStorageDirectory()

private fun blocked(f: File) = listOf("Android/data", "Android/obb").any {
    val p = File(root, it).path
    f.path.equals(p, true) || f.path.startsWith("$p/", true)
}

/** Adds " (1)", " (2)"… so nothing is overwritten. */
private fun unique(dir: File, name: String): File {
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

class FilesActivity : ComponentActivity() {
    private var granted by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { if (granted) Browser() else Grant() } } }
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

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Browser() {
        var dir by remember { mutableStateOf(root) }
        var query by remember { mutableStateOf("") }
        var sort by remember { mutableStateOf("Name") }
        var picked by remember { mutableStateOf(setOf<File>()) }
        var clip by remember { mutableStateOf(listOf<File>()) }
        var moving by remember { mutableStateOf(false) }
        var version by remember { mutableIntStateOf(0) }
        var busy by remember { mutableStateOf(false) }
        var files by remember { mutableStateOf(listOf<File>()) }
        var dialog by remember { mutableStateOf("") } // "new", "rename", "delete"
        var input by remember { mutableStateOf("") }

        LaunchedEffect(dir, query, sort, version) {
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val all = if (query.isBlank()) dir.listFiles()?.toList().orEmpty()
                else dir.walkTopDown().onEnter { !blocked(it) }
                    .filter { it != dir && it.name.contains(query, true) }.take(300).toList()
                val order: Comparator<File> = when (sort) {
                    "Date" -> compareByDescending { it.lastModified() }
                    "Size" -> compareByDescending { it.length() }
                    else -> compareBy { it.name.lowercase() }
                }
                all.filterNot(::blocked).sortedWith(compareByDescending<File> { it.isDirectory }.then(order))
            }
            files = found
        }

        fun go(to: File) { dir = to; picked = emptySet(); query = "" }
        fun run(block: () -> Unit) {
            busy = true
            thread {
                val result = runCatching(block)
                runOnUiThread {
                    result.onFailure { Toast.makeText(this, it.message, Toast.LENGTH_LONG).show() }
                    busy = false; picked = emptySet(); version++
                }
            }
        }
        BackHandler(dir != root || picked.isNotEmpty()) {
            if (picked.isNotEmpty()) picked = emptySet() else go(dir.parentFile ?: root)
        }

        Column(Modifier.safeDrawingPadding().padding(horizontal = 12.dp)) {
            Text(dir.path.removePrefix(root.path).ifEmpty { "Internal storage" }, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search this folder") }, singleLine = true)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                @Composable fun action(label: String, on: Boolean = true, click: () -> Unit) =
                    TextButton(click, enabled = on && !busy) { Text(label) }
                if (picked.isEmpty()) {
                    action("New folder") { input = ""; dialog = "new" }
                    action("Sort: $sort") { sort = when (sort) { "Name" -> "Date"; "Date" -> "Size"; else -> "Name" } }
                    if (clip.isNotEmpty()) {
                        action("Paste ${clip.size}") {
                            val items = clip
                            val move = moving
                            val to = dir
                            clip = emptyList()
                            run { items.forEach { transfer(it, to, move) } }
                        }
                        action("Cancel paste") { clip = emptyList() }
                    }
                } else {
                    action("Copy") { clip = picked.toList(); moving = false; picked = emptySet() }
                    action("Move") { clip = picked.toList(); moving = true; picked = emptySet() }
                    action("Rename", picked.size == 1) { input = picked.first().name; dialog = "rename" }
                    action("Share", picked.size == 1 && picked.first().isFile) { send(picked.first(), Intent.ACTION_SEND) }
                    action("Delete") { dialog = "delete" }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn {
                items(files, key = { it.path }) { file ->
                    ListItem(
                        headlineContent = { Text(file.name) },
                        supportingContent = { Text(if (file.isDirectory) "Folder" else "${file.length() / 1024} KB") },
                        leadingContent = {
                            Icon(painterResource(if (file.isDirectory) R.drawable.ic_files else R.drawable.ic_copy), null)
                        },
                        trailingContent = { if (file in picked) Checkbox(true, null) },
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

        if (dialog.isNotEmpty()) AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text(mapOf("new" to "New folder", "rename" to "Rename", "delete" to "Delete ${picked.size} item(s)?")[dialog]!!) },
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
                    run {
                        if (kind == "delete") chosen.forEach { check(it.deleteRecursively()) { "Could not delete ${it.name}" } }
                        else {
                            check(name.isNotEmpty() && '/' !in name && name != "." && name != "..") { "Invalid name" }
                            if (kind == "new") check(File(here, name).mkdir()) { "Already exists or cannot create" }
                            else chosen.first().let {
                                val to = File(it.parentFile, name)
                                check(!to.exists() && it.renameTo(to)) { "Name is taken or rename failed" }
                            }
                        }
                    }
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } },
        )
    }
}
