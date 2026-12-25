package app.screenlens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import kotlin.concurrent.thread

private fun joined(words: List<Word>) = buildString {
    words.forEachIndexed { i, w ->
        if (i > 0) {
            val p = words[i - 1]
            val newLine = kotlin.math.abs((w.y + w.h / 2) - (p.y + p.h / 2)) > p.h * 0.6f
            append(if (newLine) '\n' else ' ')
        }
        append(w.text)
    }
}

@Composable
fun LensScreen(bitmap: Bitmap, close: () -> Unit) {
    val context = LocalContext.current
    var words by remember { mutableStateOf<List<Word>>(emptyList()) }
    var status by remember { mutableStateOf("Reading text…") }
    var selection by remember { mutableStateOf<IntRange?>(null) }
    var area by remember { mutableStateOf<Rect?>(null) }

    LaunchedEffect(bitmap) {
        val app = context.applicationContext
        thread {
            val start = System.currentTimeMillis()
            val result = runCatching {
                if (!Python.isStarted()) Python.start(AndroidPlatform(app))
                val file = File(app.cacheDir, "screen.png")
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                LiteParseEngine().recognize(file, bitmap.width).also { file.delete() }
            }
            app.mainExecutor.execute {
                result.onSuccess {
                    words = it
                    val seconds = (System.currentTimeMillis() - start) / 1000f
                    status = if (it.isEmpty()) "No text found" else "Drag or circle text (%.1f s)".format(seconds)
                }.onFailure { status = "OCR failed: ${it.message}" }
            }
        }
    }

    fun text() = selection?.let { joined(words.slice(it)) }.orEmpty()

    fun send(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onSuccess { close() }
            .onFailure { Toast.makeText(context, "No app can handle this", Toast.LENGTH_SHORT).show() }
    }

    Box(Modifier.fillMaxSize()) {
        var size by remember { mutableStateOf(IntSize(1, 1)) }
        fun scale() = size.width / bitmap.width.toFloat()
        fun rect(w: Word) = Rect(w.x * scale(), w.y * scale(), (w.x + w.w) * scale(), (w.y + w.h) * scale())
        fun nearest(p: Offset) = words.indices.minByOrNull { (rect(words[it]).center - p).getDistanceSquared() }

        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(words) {
                    detectTapGestures { p ->
                        val hit = words.indexOfFirst { rect(it).inflate(12f).contains(p) }
                        selection = if (hit >= 0) hit..hit else null
                    }
                }
                .pointerInput(words) {
                    var handle = 0 // 0 = new area, 1 = start handle, 2 = end handle
                    var from = Offset.Zero
                    detectDragGestures(
                        onDragStart = { p ->
                            val s = selection
                            val reach = 32.dp.toPx()
                            handle = when {
                                s != null && (rect(words[s.last]).bottomRight - p).getDistance() < reach -> 2
                                s != null && (rect(words[s.first]).bottomLeft - p).getDistance() < reach -> 1
                                else -> 0
                            }
                            from = p
                            if (handle == 0) area = Rect(p, p)
                        },
                        onDragEnd = {
                            area?.let { a ->
                                val inside = words.indices.filter { a.overlaps(rect(words[it])) }
                                selection = if (inside.isEmpty()) null else inside.first()..inside.last()
                            }
                            area = null
                        },
                        onDrag = { change, _ ->
                            val p = change.position
                            val s = selection
                            if (handle == 0) {
                                val a = area ?: Rect(from, from)
                                area = Rect(minOf(a.left, p.x), minOf(a.top, p.y), maxOf(a.right, p.x), maxOf(a.bottom, p.y))
                            } else if (s != null) {
                                nearest(p)?.let {
                                    selection = if (handle == 1) minOf(it, s.last)..s.last else s.first..maxOf(it, s.first)
                                }
                            }
                        },
                    )
                }
        ) {
            size = IntSize(this.size.width.toInt(), this.size.height.toInt())
            drawImage(bitmap.asImageBitmap(), dstSize = IntSize(size.width, (bitmap.height * scale()).toInt()))
            drawRect(Color(0x55000000))
            words.forEachIndexed { i, w ->
                val r = rect(w)
                val on = selection?.contains(i) == true
                drawRect(if (on) Color(0x884285F4) else Color(0x33FFFFFF), r.topLeft, r.size)
            }
            selection?.let {
                drawCircle(Color(0xFF4285F4), 10.dp.toPx(), rect(words[it.first]).bottomLeft)
                drawCircle(Color(0xFF4285F4), 10.dp.toPx(), rect(words[it.last]).bottomRight)
            }
            area?.let { drawRect(Color.White, it.topLeft, Size(it.width, it.height), style = Stroke(3.dp.toPx())) }
        }

        Surface(Modifier.align(Alignment.TopCenter).padding(top = 48.dp), shape = MaterialTheme.shapes.large) {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(status)
                TextButton(close) { Text("Close") }
            }
        }
        if (words.isNotEmpty()) {
            Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp), shape = MaterialTheme.shapes.extraLarge) {
                Row(Modifier.padding(horizontal = 4.dp)) {
                    val has = selection != null
                    TextButton({
                        context.getSystemService(Context.CLIPBOARD_SERVICE).let { it as ClipboardManager }
                            .setPrimaryClip(ClipData.newPlainText("ScreenLens", text()))
                        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                        selection = null
                    }, enabled = has) { Text("Copy") }
                    TextButton({ selection = words.indices }) { Text("Select all") }
                    TextButton({
                        send(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, text()), null))
                    }, enabled = has) { Text("Share") }
                    TextButton({
                        send(Intent(Intent.ACTION_TRANSLATE).putExtra(Intent.EXTRA_TEXT, text()))
                    }, enabled = has) { Text("Translate") }
                }
            }
        }
    }
}
