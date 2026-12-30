package com.omnifile.engine

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit

class OcrWord(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)
class OcrLine(val text: String, val words: List<OcrWord>, val block: Int) { val top get() = words.minOf { it.top }; val bottom get() = words.maxOf { it.bottom }; val left get() = words.minOf { it.left } }

/** On-device text recognition. The models ship inside the app, so nothing is uploaded. */
object Ocr {
    /** Language codes and what they cover. The Devanagari model also reads Latin text. */
    val languages = listOf("en" to "English and other Latin languages", "hi" to "Hindi, Marathi, Nepali and Sanskrit")
    fun read(b: Bitmap, langs: Set<String>): List<OcrLine> {
        val client = TextRecognition.getClient(if ("hi" in langs) DevanagariTextRecognizerOptions.Builder().build() else TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val t = Tasks.await(client.process(InputImage.fromBitmap(b, 0)), 60, TimeUnit.SECONDS)
            return t.textBlocks.flatMapIndexed { bi, bl -> bl.lines.map { l -> OcrLine(l.text, l.elements.mapNotNull { e -> e.boundingBox?.let { r -> OcrWord(e.text, r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()) } }, bi) } }.filter { it.words.isNotEmpty() }
        } catch (e: java.util.concurrent.ExecutionException) { fail("Text recognition failed: ${e.cause?.message?.take(120)}", e) } finally { client.close() }
    }
    fun paragraphs(lines: List<OcrLine>): List<String> = lines.groupBy { it.block }.values.map { g -> g.joinToString("\n") { it.text } }
}
