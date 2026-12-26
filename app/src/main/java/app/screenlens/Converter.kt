package app.screenlens

import android.content.Context
import android.os.Environment
import java.io.File

data class Preset(val ext: String, val args: List<String>, val needs: List<String>)

object Converter {
    val images = setOf("jpg", "jpeg", "png", "bmp", "webp", "gif")
    val videos = setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "ts")
    val audios = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus")

    fun isMedia(f: File) = f.extension.lowercase().let { it in images || it in videos || it in audios }

    private val video = listOf("-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2", "-pix_fmt", "nv12",
        "-c:v", "h264_mediacodec", "-b:v", "4M", "-c:a", "aac")
    private val videoPresets = listOf(
        Preset("mp4", video, listOf("h264_mediacodec", "aac")),
        Preset("mkv", video, listOf("h264_mediacodec", "aac")),
        Preset("gif", listOf("-vf", "fps=10,scale=480:-2", "-an"), listOf("gif")),
    )
    private val audioPresets = listOf(
        Preset("m4a", listOf("-vn", "-c:a", "aac"), listOf("aac")),
        Preset("flac", listOf("-vn", "-c:a", "flac"), listOf("flac")),
        Preset("wav", listOf("-vn", "-c:a", "pcm_s16le"), listOf("pcm_s16le")),
    )
    private val imagePresets = listOf(
        Preset("jpg", listOf("-frames:v", "1"), listOf("mjpeg")),
        Preset("png", listOf("-frames:v", "1"), listOf("png")),
        Preset("bmp", listOf("-frames:v", "1"), listOf("bmp")),
    )

    private fun run(
        context: Context, args: List<String>,
        started: (Process) -> Unit = {}, line: (String) -> Unit = {},
    ): String {
        val exe = "${context.applicationInfo.nativeLibraryDir}/libffmpeg.so"
        val process = ProcessBuilder(listOf(exe, "-hide_banner", "-nostdin") + args).redirectErrorStream(true).start()
        started(process)
        val log = StringBuilder()
        process.inputStream.bufferedReader().forEachLine {
            line(it)
            log.appendLine(it)
            if (log.length > 20000) log.delete(0, 10000)
        }
        val code = process.waitFor()
        if (code != 0) {
            runCatching {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ScreenLens")
                dir.mkdirs()
                File(dir, "last-error.log").writeText("${args.joinToString(" ")}\nexit $code\n$log")
            }
            val reason = log.lines().filter { Regex("(?i)error|invalid|fail|denied|no such|does not").containsMatchIn(it) }
                .take(2).joinToString(" | ")
            error("exit $code. ${reason.take(160)} (see Download/ScreenLens/last-error.log)")
        }
        return log.toString()
    }

    /** Formats for this file that the device's ffmpeg can encode. Blocking. */
    fun presets(context: Context, source: File): List<Preset> {
        val have = run(context, listOf("-encoders")).lines().mapNotNull { it.trim().split(Regex("\\s+")).getOrNull(1) }.toSet()
        val type = source.extension.lowercase()
        val all = when (type) {
            in videos -> videoPresets + audioPresets
            in audios -> audioPresets
            else -> imagePresets
        }
        return all.filter { p -> p.ext != type && have.containsAll(p.needs) }
    }

    fun convert(
        context: Context, source: File, preset: Preset,
        started: (Process) -> Unit, line: (String) -> Unit,
    ): File {
        val beside = source.parentFile?.takeIf { it.canWrite() }
        val dir = beside ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ScreenLens")
        check(dir.isDirectory || dir.mkdirs()) { "Cannot create the output folder" }
        val out = unique(dir, "${source.nameWithoutExtension}.${preset.ext}")
        return runCatching { run(context, listOf("-n", "-max_error_rate", "1", "-i", source.path) + preset.args + out.path, started, line); out }
            .onFailure { out.delete() }.getOrThrow()
    }
}
