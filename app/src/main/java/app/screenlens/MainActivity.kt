package app.screenlens

import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private val engine: OcrEngine = LiteParseEngine()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Python.isStarted()) Python.start(AndroidPlatform(this))
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { Screen() } } }
    }

    @Composable
    private fun Screen() {
        var log by remember { mutableStateOf("Run all three checks.") }
        var busy by remember { mutableStateOf(false) }
        var shot by remember { mutableStateOf<Pair<android.graphics.Bitmap, List<Word>>?>(null) }

        fun job(block: () -> String) {
            busy = true
            thread {
                val out = runCatching(block).getOrElse { "FAIL: ${it.stackTraceToString()}" }
                runOnUiThread { log = out; busy = false }
            }
        }

        val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) job {
                val f = File(cacheDir, "shot.png")
                contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use(i::copyTo) }
                val bmp = BitmapFactory.decodeFile(f.path)
                var words = emptyList<Word>()
                val times = List(2) {
                    val t = SystemClock.elapsedRealtime()
                    words = engine.recognize(f, bmp.width)
                    SystemClock.elapsedRealtime() - t
                }
                runOnUiThread { shot = bmp to words }
                "Total for 3 settings: ${times[0]} ms, then ${times[1]} ms (see [..] at end)\n" +
                    words.joinToString(" ") { it.text }
            }
        }

        Column(
            Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PanelSetup()
            Button({ pick.launch("image/png") }, enabled = !busy) { Text("1. OCR a screenshot") }
            Button({ job(::ffmpegCheck) }, enabled = !busy) { Text("2. FFmpeg") }
            Button({ job(::pluginCheck) }, enabled = !busy) { Text("3. Plugin import") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            SelectionContainer { Text(log) }
            shot?.let { (bmp, words) ->
                Box(Modifier.fillMaxWidth().aspectRatio(bmp.width / bmp.height.toFloat())) {
                    Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    Canvas(Modifier.fillMaxSize()) {
                        val s = size.width / bmp.width
                        words.forEach {
                            drawRect(Color.Red, Offset(it.x * s, it.y * s), Size(it.w * s, it.h * s), style = Stroke(2f))
                        }
                    }
                }
            }
        }
    }

    private fun ffmpeg(vararg args: String): String {
        val p = ProcessBuilder(listOf("${applicationInfo.nativeLibraryDir}/libffmpeg.so", "-hide_banner", "-nostdin", "-y") + args)
            .redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        check(code == 0) { "ffmpeg exit $code\n${out.takeLast(2000)}" }
        return out
    }

    private fun ffmpegCheck(): String {
        val encoders = ffmpeg("-encoders")
        val wav = File(cacheDir, "in.wav").path
        val m4a = File(cacheDir, "out.m4a")
        ffmpeg("-f", "lavfi", "-i", "sine=duration=2", wav)
        ffmpeg("-i", wav, "-c:a", "aac", m4a.path)
        val video = runCatching {
            ffmpeg("-f", "lavfi", "-i", "testsrc=size=640x480:rate=30:duration=2",
                "-pix_fmt", "nv12", "-c:v", "h264_mediacodec", "-b:v", "1M", File(cacheDir, "out.mp4").path)
            "H.264 OK"
        }.getOrElse { "H.264 FAIL: ${it.message}" }
        return "Audio OK (${m4a.length()} bytes)\n$video\n\n$encoders"
    }

    private fun pluginCheck(): String {
        val whl = File(cacheDir, "upper.whl")
        assets.open("upper-1.0-py3-none-any.whl").use { i -> whl.outputStream().use(i::copyTo) }
        return Python.getInstance().getModule("spike")
            .callAttr("plugin", whl.path, File(filesDir, "plugins/upper").path).toString()
    }
}
