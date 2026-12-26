package app.screenlens

import android.graphics.BitmapFactory
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File

class MlKitEngine : OcrEngine {
    override fun recognize(image: File, widthPx: Int): List<Word> {
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = Tasks.await(client.process(InputImage.fromBitmap(BitmapFactory.decodeFile(image.path), 0)))
            return text.textBlocks
                .sortedWith(compareBy({ it.boundingBox?.top }, { it.boundingBox?.left }))
                .flatMap { it.lines }.flatMap { it.elements }
                .mapNotNull { e ->
                    e.boundingBox?.let {
                        Word(e.text, it.left.toFloat(), it.top.toFloat(), it.width().toFloat(), it.height().toFloat())
                    }
                }
        } finally {
            client.close()
        }
    }
}
