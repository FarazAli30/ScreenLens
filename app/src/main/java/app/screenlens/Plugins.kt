package app.screenlens

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

object Plugins {
    private fun home(context: Context) = File(context.filesDir, "plugins")
    fun folder(context: Context, id: String) = File(home(context), id)

    fun list(context: Context): List<JSONObject> = home(context).listFiles().orEmpty().mapNotNull {
        runCatching { JSONObject(File(it, "plugin.json").readText()) }.getOrNull()
    }.sortedBy { it.getString("name") }

    fun objects(a: JSONArray) = List(a.length()) { a.getJSONObject(it) }

    fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Throws if the manifest is not something this app can render and call. */
    fun validate(text: String, wheelName: String): JSONObject {
        val m = JSONObject(text)
        require(m.getInt("api") == 1) { "Unsupported api version" }
        require(m.getString("id").matches(Regex("[a-z0-9_-]{1,40}"))) { "Bad id" }
        require(m.getString("name").isNotBlank() && m.getString("version").isNotBlank()) { "Missing name or version" }
        require(m.getString("wheel") == wheelName) { "JSON expects ${m.getString("wheel")}" }
        require(m.getString("module").matches(Regex("""[A-Za-z_]\w*(\.[A-Za-z_]\w*)*"""))) { "Bad module" }
        val ui = objects(m.getJSONArray("ui"))
        val inputs = ui.filter { it.getString("type") != "button" }.map { it.getString("id") }
        ui.forEach {
            val type = it.getString("type")
            require(type in listOf("button", "text", "dropdown", "switch", "slider", "file")) { "Unknown control $type" }
            it.getString("label")
            if (type == "dropdown") require(it.getJSONArray("options").length() > 0) { "Empty dropdown" }
            if (type == "button") {
                val action = it.getJSONObject("action")
                require(action.getString("call").matches(Regex("""[A-Za-z]\w*"""))) { "Bad function name" }
                require(action.getString("output") in listOf("text", "file", "toast")) { "Unknown output" }
                val args = action.getJSONArray("args")
                repeat(args.length()) { i -> require(args.getString(i) in inputs) { "Unknown argument ${args.getString(i)}" } }
            }
        }
        return m
    }

    fun install(context: Context, manifest: JSONObject, wheel: ByteArray) {
        val dir = folder(context, manifest.getString("id"))
        dir.deleteRecursively()
        check(dir.mkdirs()) { "Cannot create plugin folder" }
        runCatching {
            ZipInputStream(wheel.inputStream()).use { zip ->
                generateSequence { zip.nextEntry }.filterNot { it.isDirectory }.forEach { entry ->
                    val out = File(dir, entry.name)
                    require(out.canonicalPath.startsWith(dir.canonicalPath + "/")) { "Unsafe path in wheel" }
                    require(!entry.name.endsWith(".so")) { "Only pure Python wheels are supported" }
                    out.parentFile!!.mkdirs()
                    out.outputStream().use { zip.copyTo(it) }
                    out.setReadOnly()
                }
            }
            File(dir, "plugin.json").writeText(manifest.toString())
        }.onFailure { dir.deleteRecursively() }.getOrThrow()
    }
}
