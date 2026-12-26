package app.screenlens

import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

class PluginsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Screen() }
            }
        }
    }

    private fun toast(text: String?) = Toast.makeText(this, text ?: "Failed", Toast.LENGTH_LONG).show()

    private fun name(uri: Uri) = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"

    private fun read(uri: Uri) = contentResolver.openInputStream(uri)!!.use { it.readBytes() }

    @Composable
    private fun Screen() {
        var plugins by remember { mutableStateOf(Plugins.list(this)) }
        var open by remember { mutableStateOf(plugins.find { it.getString("id") == intent.getStringExtra("id") }) }
        var pending by remember { mutableStateOf<Pair<JSONObject, ByteArray>?>(null) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) runCatching {
                val files = uris.associateBy(::name)
                val json = files.entries.single { it.key.endsWith(".json") }.value
                val wheel = files.entries.single { it.key.endsWith(".whl") }
                pending = Plugins.validate(String(read(json)), wheel.key) to read(wheel.value)
            }.onFailure { toast("Pick one .whl and its .json together. ${it.message}") }
        }
        BackHandler(open != null) { open = null }

        Column(Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val plugin = open
            if (plugin == null) {
                Text("Plugins", style = MaterialTheme.typography.headlineSmall)
                Button({ picker.launch(arrayOf("*/*")) }) { Text("Import .whl + .json") }
                plugins.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ open = p }, Modifier.weight(1f)) { Text("${p.getString("name")} ${p.getString("version")}") }
                        TextButton({
                            Plugins.folder(this@PluginsActivity, p.getString("id")).deleteRecursively()
                            plugins = Plugins.list(this@PluginsActivity)
                        }) { Text("Remove") }
                    }
                }
            } else key(plugin.getString("id")) { PluginForm(plugin) }
        }

        pending?.let { (manifest, wheel) ->
            AlertDialog(
                onDismissRequest = { pending = null },
                title = { Text("Install ${manifest.getString("name")}?") },
                text = {
                    Text("A plugin runs with all of ScreenLens’s permissions, including your files. " +
                        "Install only code you trust.\n\nSHA-256:\n${Plugins.sha256(wheel)}")
                },
                confirmButton = {
                    TextButton({
                        runCatching { Plugins.install(this, manifest, wheel) }.onFailure { toast(it.message) }
                        plugins = Plugins.list(this)
                        pending = null
                    }) { Text("Install") }
                },
                dismissButton = { TextButton({ pending = null }) { Text("Cancel") } },
            )
        }
    }

    @Composable
    private fun PluginForm(plugin: JSONObject) {
        val controls = remember { Plugins.objects(plugin.getJSONArray("ui")) }
        val values = remember {
            mutableStateMapOf<String, Any>().apply {
                controls.filter { it.getString("type") != "button" }.forEach {
                    this[it.getString("id")] = when (it.getString("type")) {
                        "switch" -> it.optBoolean("default")
                        "slider" -> it.optDouble("default", it.optDouble("min", 0.0)).toFloat()
                        "dropdown" -> it.getJSONArray("options").getString(0)
                        else -> ""
                    }
                }
            }
        }
        var output by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var target by remember { mutableStateOf("") }
        val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) runCatching {
                val copy = File(cacheDir, name(uri).replace('/', '_'))
                contentResolver.openInputStream(uri)!!.use { i -> copy.outputStream().use(i::copyTo) }
                values[target] = copy.path
            }.onFailure { toast(it.message) }
        }

        fun run(action: JSONObject) {
            val ids = action.getJSONArray("args")
            val args = JSONArray(List(ids.length()) { values[ids.getString(it)] })
            val kind = action.getString("output")
            busy = true
            thread {
                val result = runCatching {
                    if (!Python.isStarted()) Python.start(AndroidPlatform(applicationContext))
                    val value = Python.getInstance().getModule("plugin_host").callAttr(
                        "call", Plugins.folder(this, plugin.getString("id")).path,
                        plugin.getString("module"), action.getString("call"), args.toString()).toString()
                    if (kind != "file") value else {
                        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ScreenLens")
                        dir.mkdirs()
                        val saved = unique(dir, File(value).name)
                        File(value).copyTo(saved)
                        "Saved: ${saved.path}"
                    }
                }
                runOnUiThread {
                    busy = false
                    result.onSuccess { if (kind == "toast") toast(it) else output = it }
                        .onFailure { output = "Failed: ${it.message}" }
                }
            }
        }

        Text(plugin.getString("name"), style = MaterialTheme.typography.headlineSmall)
        controls.forEach { c ->
            val label = c.getString("label")
            val id = c.optString("id")
            when (c.getString("type")) {
                "text" -> OutlinedTextField(values[id] as String, { values[id] = it }, Modifier.fillMaxWidth(), label = { Text(label) })
                "switch" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f))
                    Switch(values[id] as Boolean, { values[id] = it })
                }
                "slider" -> Column {
                    Text("$label: ${"%.1f".format(values[id] as Float)}")
                    Slider(values[id] as Float, { values[id] = it },
                        valueRange = c.optDouble("min", 0.0).toFloat()..c.optDouble("max", 100.0).toFloat())
                }
                "dropdown" -> Box {
                    var expanded by remember { mutableStateOf(false) }
                    OutlinedButton({ expanded = true }) { Text("$label: ${values[id]}") }
                    DropdownMenu(expanded, { expanded = false }) {
                        val options = c.getJSONArray("options")
                        repeat(options.length()) { i ->
                            DropdownMenuItem({ Text(options.getString(i)) }, { values[id] = options.getString(i); expanded = false })
                        }
                    }
                }
                "file" -> OutlinedButton({ target = id; filePicker.launch(arrayOf("*/*")) }) {
                    Text("$label: ${File(values[id] as String).name}")
                }
                "button" -> Button({ run(c.getJSONObject("action")) }, enabled = !busy) { Text(label) }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        SelectionContainer { Text(output) }
    }
}
