package app.screenlens

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

/** Any background work (conversion now, downloads later). */
interface Job {
    val title: String
    /** Blocking. progress is 0..100. Returns the success message. */
    fun run(context: Context, progress: (Int) -> Unit): String
    fun cancel()
}

object JobQueue {
    val pending = ConcurrentLinkedQueue<Job>()
    var finished by mutableIntStateOf(0)

    fun add(context: Context, job: Job) {
        pending.add(job)
        context.startForegroundService(Intent(context, JobService::class.java))
    }
}

class ConvertJob(private val source: File, private val preset: Preset) : Job {
    override val title = "${source.name} → ${preset.ext.uppercase()}"
    @Volatile private var process: Process? = null
    @Volatile var cancelled = false
        private set

    override fun run(context: Context, progress: (Int) -> Unit): String {
        val time = Regex("""(Duration: |time=)(\d+):(\d+):(\d+)""")
        var total = 0
        val out = Converter.convert(context, source, preset, {
            process = it
            if (cancelled) it.destroy()
        }) { line ->
            time.find(line)?.destructured?.let { (kind, h, m, s) ->
                val seconds = h.toInt() * 3600 + m.toInt() * 60 + s.toInt()
                if (kind != "time=") total = seconds
                else if (total > 0) progress((seconds * 100 / total).coerceAtMost(100))
                Unit
            }
        }
        return "Saved: ${out.path}"
    }

    override fun cancel() {
        cancelled = true
        process?.destroy()
    }
}
