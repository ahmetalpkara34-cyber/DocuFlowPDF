package com.docuflow.pdf.pdf

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import java.io.File

/** A recognised word and its box in bitmap pixels. */
data class OcrWord(val text: String, val box: Rect)
data class OcrPage(val text: String, val words: List<OcrWord>)

/**
 * On-device text recognition (Latin script, so English, Turkish and most European languages).
 * Runs fully offline; nothing leaves the phone. Call from a background thread.
 */
object Ocr {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    fun recognize(bmp: Bitmap): OcrPage {
        val r = Tasks.await(recognizer.process(InputImage.fromBitmap(bmp, 0)))
        val words = r.textBlocks.flatMap { b -> b.lines.flatMap { l -> l.elements.mapNotNull { e -> e.boundingBox?.let { OcrWord(e.text, it) } } } }
        return OcrPage(r.text, words)
    }

    /** Renders and recognises a PDF page wide enough for small print. */
    private fun renderForOcr(r: PageRenderer, i: Int): Bitmap {
        val (w, h) = r.pageSize(i)
        // About 250 dpi, capped so huge pages don't run out of memory.
        val px = (w / 72f * 250f).toInt().coerceAtMost(3000).let { if (h / w * it > 4200) (4200 * w / h).toInt() else it }
        return r.render(i, px)
    }

    /** Text of every page; pages that already have a text layer are read directly. */
    fun pdfText(src: File, maxPages: Int = 30, progress: (Int, Int) -> Unit = { _, _ -> }): List<String> {
        val existing = runCatching { PdfOps.extractTextPages(src) }.getOrNull()
        PageRenderer.open(src).use { r ->
            val n = minOf(r.pageCount, maxPages)
            return (0 until n).map { i ->
                progress(i + 1, n)
                existing?.getOrNull(i)?.takeIf { it.trim().length > 20 } ?: run {
                    val bmp = renderForOcr(r, i)
                    try { recognize(bmp).text } finally { bmp.recycle() }
                }
            }
        }
    }

    /**
     * Adds an invisible text layer over scanned pages, so the PDF can be searched, selected and copied.
     * Pages that already contain text are left as they are. Returns the number of pages recognised.
     */
    fun makeSearchable(src: File, out: File, progress: (Int, Int) -> Unit = { _, _ -> }): Int {
        var done = 0
        PageRenderer.open(src).use { r ->
            PDDocument.load(src).use { doc ->
                if (doc.isEncrypted) error("Remove the PDF password first")
                val font = PDFBoxResourceLoader.getStream("com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf").use { PDType0Font.load(doc, it, true) }
                val stripper = PDFTextStripper()
                for (i in 0 until doc.numberOfPages) {
                    progress(i + 1, doc.numberOfPages)
                    stripper.startPage = i + 1; stripper.endPage = i + 1
                    if (stripper.getText(doc).trim().length > 20) continue
                    val page = doc.getPage(i)
                    val bmp = renderForOcr(r, i)
                    val res = try { recognize(bmp) } finally { bmp.recycle() }
                    if (res.words.isEmpty()) continue
                    val box = page.cropBox
                    val rot = ((page.rotation % 360) + 360) % 360
                    val dispW = if (rot == 90 || rot == 270) box.height else box.width
                    val s = dispW / bmp.width // points per pixel
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                        cs.beginText()
                        cs.setRenderingMode(RenderingMode.NEITHER)
                        for (wd in res.words) {
                            val text = wd.text.filter { c -> runCatching { font.hasGlyph(c.code) }.getOrDefault(false) }
                            if (text.isBlank()) continue
                            val hPt = wd.box.height() * s; val wPt = wd.box.width() * s
                            val size = (hPt * 0.85f).coerceIn(1f, 200f)
                            val natural = font.getStringWidth(text) / 1000f * size
                            // Baseline sits a little above the bottom of the box (room for descenders).
                            val x = wd.box.left * s; val y = (wd.box.bottom - wd.box.height() * 0.2f) * s
                            cs.setFont(font, size)
                            cs.setHorizontalScaling(if (natural > 0) (wPt / natural * 100f).coerceIn(10f, 1000f) else 100f)
                            cs.setTextMatrix(placement(rot, box.lowerLeftX, box.lowerLeftY, box.upperRightX, box.upperRightY, x, y))
                            cs.showText(text)
                        }
                        cs.endText()
                    }
                    done++
                }
                doc.save(out)
            }
        }
        return done
    }

    /** Maps a point in displayed page space (origin top-left, points) to a text matrix in PDF user space. */
    private fun placement(rot: Int, llx: Float, lly: Float, urx: Float, ury: Float, x: Float, y: Float): Matrix = when (rot) {
        90 -> Matrix(0f, 1f, -1f, 0f, llx + y, lly + x)
        180 -> Matrix(-1f, 0f, 0f, -1f, urx - x, lly + y)
        270 -> Matrix(0f, -1f, 1f, 0f, urx - y, ury - x)
        else -> Matrix(1f, 0f, 0f, 1f, llx + x, ury - y)
    }
}
