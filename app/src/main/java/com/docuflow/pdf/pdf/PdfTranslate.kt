package com.docuflow.pdf.pdf

import android.graphics.Bitmap
import android.graphics.Color
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Translates a PDF in place: finds the paragraphs on each page with their position, size and colour,
 * covers each one with its own background colour and writes the translation into the same box.
 * Pictures, drawings and the page layout stay as they are. The original file is not changed.
 */
object PdfTranslate {
    /** A paragraph on a page, in points from the top-left corner of the page as shown. */
    class Block(val page: Int, var x0: Float, var top: Float, var x1: Float, var bottom: Float, val size: Float, val bold: Boolean, val pageWidth: Float) {
        val lines = ArrayList<String>()
        /** Baseline of the first line, from the top of the page. */
        var firstBase = bottom
        val text: String get() = lines.joinToString(" ").replace(Regex("(\\p{L})- (\\p{Ll})"), "$1$2").replace(Regex("\\s+"), " ").trim()
    }

    /** Languages whose letters the bundled font can write on the page. Others are shown as text instead. */
    val onPageLanguages = setOf("Turkish", "English", "German", "Spanish", "French", "Italian", "Portuguese", "Russian",
        "Dutch", "Polish", "Ukrainian")

    private class Word(val text: String, val x0: Float, val top: Float, val x1: Float, val bottom: Float, val size: Float, val bold: Boolean)

    private class Collector : PDFTextStripper() {
        val lines = ArrayList<List<Word>>()
        private var line = ArrayList<Word>()
        init { sortByPosition = true }
        override fun writeString(text: String, positions: List<TextPosition>) {
            if (positions.isEmpty() || text.isBlank()) return
            // A word can hold a wide gap (table columns written as one run): split it there.
            var start = 0
            for (i in 1..positions.size) {
                val gap = if (i < positions.size) positions[i].xDirAdj - (positions[i - 1].xDirAdj + positions[i - 1].widthDirAdj) else Float.MAX_VALUE
                if (i == positions.size || gap > positions[i - 1].fontSizeInPt * 1.5f) {
                    val part = positions.subList(start, i)
                    val s = part.joinToString("") { it.unicode ?: "" }
                    if (s.isNotBlank()) line += word(s, part)
                    start = i
                }
            }
        }
        private fun word(s: String, ps: List<TextPosition>): Word {
            val size = ps.map { it.fontSizeInPt }.sorted()[ps.size / 2].coerceAtLeast(1f)
            val top = ps.minOf { it.yDirAdj - max(it.heightDir, size * .7f) }
            val bottom = ps.maxOf { it.yDirAdj }
            val bold = ps.first().font?.name?.contains("bold", true) == true
            return Word(s, ps.minOf { it.xDirAdj }, top, ps.maxOf { it.xDirAdj + it.widthDirAdj }, bottom, size, bold)
        }
        override fun writeLineSeparator() { flush() }
        override fun writePageEnd() { flush() }
        fun flush() { if (line.isNotEmpty()) { lines += line; line = ArrayList() } }
    }

    /** The paragraphs of every page (pages turned sideways are left out). */
    fun blocks(doc: PDDocument): List<Block> {
        val out = ArrayList<Block>()
        for (pi in 0 until doc.numberOfPages) {
            val page = doc.getPage(pi)
            if (page.rotation % 360 != 0) continue
            val c = Collector().apply { startPage = pi + 1; endPage = pi + 1 }
            c.getText(doc); c.flush()
            // Split each line into runs where the words are far apart (columns), then join runs into paragraphs.
            val open = ArrayList<Block>()
            for (words in c.lines) {
                var run = ArrayList<Word>()
                val runs = ArrayList<List<Word>>()
                for (w in words.sortedBy { it.x0 }) {
                    val prev = run.lastOrNull()
                    if (prev != null && w.x0 - prev.x1 > max(prev.size, w.size) * 1.8f) { runs += run; run = ArrayList() }
                    run += w
                }
                if (run.isNotEmpty()) runs += run
                for (r in runs) {
                    val x0 = r.minOf { it.x0 }; val x1 = r.maxOf { it.x1 }; val top = r.minOf { it.top }; val bottom = r.maxOf { it.bottom }
                    val size = r.maxOf { it.size }; val bold = r.count { it.bold } * 2 > r.size
                    val text = r.joinToString(" ") { it.text.trim() }
                    val b = open.lastOrNull { b ->
                        abs(b.size - size) <= b.size * .2f && b.bold == bold &&
                            top - b.bottom in -size * .5f..size * .9f && x0 < b.x1 && x1 > b.x0
                    }
                    if (b != null) {
                        b.lines += text; b.x0 = min(b.x0, x0); b.x1 = max(b.x1, x1); b.bottom = max(b.bottom, bottom); b.top = min(b.top, top)
                    } else Block(pi, x0, top, x1, bottom, size, bold, page.cropBox.width).also { it.lines += text; open += it; out += it }
                }
            }
        }
        return out.filter { it.text.any(Char::isLetter) }
    }

    class Result(val pages: Int, val blocks: Int, val skippedPages: Int)

    /**
     * Writes [translations] (one per block, in the order of [blocks]) over the original text of [src] into [out].
     * [render] draws a page at a given pixel width, used to read each paragraph's background and text colour.
     */
    fun write(src: File, out: File, password: String?, blocks: List<Block>, translations: List<String>, render: (Int, Int) -> Bitmap?): Result {
        val doc = if (password.isNullOrEmpty()) PDDocument.load(src) else PDDocument.load(src, password).also { it.isAllSecurityToBeRemoved = true }
        doc.use {
            val font: PDFont = PDFBoxResourceLoader.getStream("com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf")
                .use { s -> PDType0Font.load(doc, s, true) }
            var skipped = 0
            blocks.indices.groupBy { blocks[it].page }.forEach { (pi, idx) ->
                val page = doc.getPage(pi)
                val box = page.cropBox
                val bmp = runCatching { render(pi, (box.width * 2).toInt().coerceAtLeast(1)) }.getOrNull()
                // Take the original words out of the page, so search, copy and read-aloud find only the translation.
                val rects = idx.filter { translations.getOrNull(it).let { tr -> !tr.isNullOrBlank() && tr.trim() != blocks[it].text } }.map { i ->
                    val b = blocks[i]; val pad = b.size * .15f
                    floatArrayOf((b.x0 - pad) / box.width, (b.top - pad) / box.height, (b.x1 + pad) / box.width, (b.bottom + pad) / box.height)
                }
                runCatching { PdfTextEdit.removeText(doc, page, rects) }
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    for (i in idx) {
                        val b = blocks[i]
                        val text = clean(translations.getOrNull(i)?.trim().orEmpty(), font)
                        if (text.isEmpty() || text == b.text) continue
                        val (bg, fg) = colours(bmp, b)
                        cs.saveGraphicsState()
                        val pad = b.size * .12f
                        val left = b.x0 - pad; val right = b.x1 + pad
                        val top = b.top - pad; val bottom = b.bottom + b.size * .28f
                        cs.setNonStrokingColor(Color.red(bg) / 255f, Color.green(bg) / 255f, Color.blue(bg) / 255f)
                        cs.addRect(box.lowerLeftX + left, box.upperRightY - bottom, right - left, bottom - top); cs.fill()
                        // Fit the translation into the paragraph's box: wrap to its width, shrink until it fits.
                        val width = max(b.x1 - b.x0, b.size * 4)
                        val height = b.bottom - b.top + b.size * .3f
                        var size = b.size
                        var lines = wrap(text, font, size, width)
                        val firstDrop = b.firstBase - b.top // top of the box to the first baseline
                        fun fits() = firstDrop * size / b.size + (lines.size - 1) * size * 1.15f + size * .25f <= height * 1.08f
                        while (size > 4f && !fits()) { size *= .93f; lines = wrap(text, font, size, width) }
                        cs.setNonStrokingColor(Color.red(fg) / 255f, Color.green(fg) / 255f, Color.blue(fg) / 255f)
                        if (b.bold) { cs.setStrokingColor(Color.red(fg) / 255f, Color.green(fg) / 255f, Color.blue(fg) / 255f); cs.setLineWidth(size * .035f) }
                        cs.beginText()
                        cs.setFont(font, size)
                        cs.setRenderingMode(if (b.bold) RenderingMode.FILL_STROKE else RenderingMode.FILL)
                        var y = b.top + firstDrop * size / b.size
                        lines.forEachIndexed { li, l ->
                            if (li == 0) cs.newLineAtOffset(box.lowerLeftX + b.x0, box.upperRightY - y) else cs.newLineAtOffset(0f, -size * 1.15f)
                            cs.showText(l); y += size * 1.15f
                        }
                        cs.endText()
                        cs.restoreGraphicsState()
                    }
                }
                bmp?.recycle()
            }
            skipped = (0 until doc.numberOfPages).count { doc.getPage(it).rotation % 360 != 0 }
            doc.save(out)
            return Result(blocks.map { b -> b.page }.distinct().size, blocks.size, skipped)
        }
    }

    /** Letters the font cannot write are left out rather than breaking the page. */
    private fun clean(s: String, font: PDFont): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i); val ch = String(Character.toChars(cp))
            val c = when (ch) { "\t", "\n", "\r" -> " "; "\u00a0" -> " "; else -> ch }
            if (runCatching { font.encode(c) }.isSuccess) sb.append(c)
            i += Character.charCount(cp)
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun wrap(text: String, font: PDFont, size: Float, width: Float): List<String> {
        val lines = ArrayList<String>(); var cur = StringBuilder()
        fun w(s: String) = font.getStringWidth(s) / 1000f * size
        for (word in text.split(' ')) {
            val trial = if (cur.isEmpty()) word else "$cur $word"
            if (cur.isNotEmpty() && w(trial) > width) { lines += cur.toString(); cur = StringBuilder(word) } else { cur = StringBuilder(trial) }
        }
        if (cur.isNotEmpty()) lines += cur.toString()
        return lines
    }

    /** The paragraph's background (its most common colour) and text colour (the ink furthest from the background). */
    private fun colours(bmp: Bitmap?, b: Block): Pair<Int, Int> {
        if (bmp == null) return Color.WHITE to Color.BLACK
        val k = bmp.width / max(1f, b.pageWidth)
        val x0 = (b.x0 * k).toInt().coerceIn(0, bmp.width - 1); val x1 = (b.x1 * k).toInt().coerceIn(x0 + 1, bmp.width)
        val y0 = (b.top * k).toInt().coerceIn(0, bmp.height - 1); val y1 = ((b.bottom + b.size * .2f) * k).toInt().coerceIn(y0 + 1, bmp.height)
        val step = max(1, ((x1 - x0) * (y1 - y0) / 20000))
        val px = ArrayList<Int>()
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) { if (n++ % step == 0) px += bmp.getPixel(x, y) }
        if (px.isEmpty()) return Color.WHITE to Color.BLACK
        val bg = px.groupingBy { it }.eachCount().maxBy { it.value }.key
        fun dist(c: Int) = abs(Color.red(c) - Color.red(bg)) + abs(Color.green(c) - Color.green(bg)) + abs(Color.blue(c) - Color.blue(bg))
        val far = px.maxOf { dist(it) }
        if (far < 90) return bg to (if (lum(bg) < .5f) Color.WHITE else Color.BLACK)
        // Anti-aliased edges blend ink and paper: keep only the pixels closest to the pure ink colour.
        val ink = px.filter { dist(it) >= far * .85f }
        val fg = Color.rgb(ink.sumOf { Color.red(it) } / ink.size, ink.sumOf { Color.green(it) } / ink.size, ink.sumOf { Color.blue(it) } / ink.size)
        return bg to fg
    }

    private fun lum(c: Int) = (Color.red(c) * .299f + Color.green(c) * .587f + Color.blue(c) * .114f) / 255f
}
