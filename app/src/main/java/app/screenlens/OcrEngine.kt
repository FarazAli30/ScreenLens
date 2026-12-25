package app.screenlens

import com.chaquo.python.Python
import org.json.JSONArray
import java.io.File

/** Box in source-image pixels. */
data class Word(val text: String, val x: Float, val y: Float, val w: Float, val h: Float)

interface OcrEngine {
    /** Blocking; call off the main thread. */
    fun recognize(image: File, widthPx: Int): List<Word>
}

class LiteParseEngine : OcrEngine {
    override fun recognize(image: File, widthPx: Int): List<Word> {
        val json = JSONArray(Python.getInstance().getModule("spike")
            .callAttr("ocr", image.path, widthPx).toString())
        return List(json.length()) { i ->
            val o = json.getJSONObject(i)
            Word(o.getString("t"), o.getDouble("x").toFloat(), o.getDouble("y").toFloat(),
                o.getDouble("w").toFloat(), o.getDouble("h").toFloat())
        }
    }
}
