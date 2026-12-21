package com.docuflow.pdf.pdf

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.DrawObject
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.color.*
import com.tom_roush.pdfbox.contentstream.operator.state.*
import com.tom_roush.pdfbox.contentstream.operator.text.*
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import com.tom_roush.pdfbox.util.Vector
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/** The look of existing text, so a replacement can match it. */
data class TextStyle(val sizePt: Float, val color: Int, val bold: Boolean, val italic: Boolean, val fontName: String)

/** One text replacement: a box on [page] in displayed 0..1 coordinates (left, top, right, bottom). */
data class TextEdit(val page: Int, val rect: FloatArray, val text: String)

/**
 * Real text editing: the characters inside a box are removed from the page's content stream (other text on the
 * same line keeps its position) and the new text is written as real, selectable text in the same size, colour
 * and direction. The original font is reused when it contains every character needed; otherwise a similar
 * built-in font is used.
 */
object PdfTextEdit {
    private class G(
        val op: Int, val index: Int, val font: PDFont, val code: Int, val unicode: String?, val disp: Float,
        val trm: Matrix, val tfs: Float, val tc: Float, val tw: Float, val color: Int,
        val dx: Float, val dy: Float // glyph centre in displayed 0..1 page coordinates
    )

    /** Collects every glyph drawn directly by the page (text inside form XObjects is left alone). */
    private class Collector(private val page: PDPage) : PDFStreamEngine() {
        val glyphs = mutableListOf<G>()
        private var opIndex = -1; private var depth = 0; private var glyphInOp = 0
        private val box = page.cropBox
        private val rot = ((page.rotation % 360) + 360) % 360
        private val dispW = if (rot == 90 || rot == 270) box.height else box.width
        private val dispH = if (rot == 90 || rot == 270) box.width else box.height

        init {
            listOf(BeginText(), EndText(), SetFontAndSize(), ShowText(), ShowTextAdjusted(), ShowTextLine(), ShowTextLineAndSpace(),
                MoveText(), MoveTextSetLeading(), NextLine(), SetTextLeading(), SetMatrix(), SetCharSpacing(), SetWordSpacing(),
                SetTextHorizontalScaling(), SetTextRise(), SetTextRenderingMode(), Concatenate(), Save(), Restore(), SetGraphicsStateParameters(),
                DrawObject(), SetNonStrokingColorSpace(), SetNonStrokingColor(), SetNonStrokingColorN(), SetNonStrokingDeviceRGBColor(),
                SetNonStrokingDeviceGrayColor(), SetNonStrokingDeviceCMYKColor()).forEach { addOperator(it) }
        }

        private var nest = 0

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            // Some operators run others internally (T* runs Td, ' runs T*); count only the ones written in the page.
            if (nest == 0 && depth == 0) { opIndex++; glyphInOp = 0 }
            nest++
            try {
                if (operator.name == "Do") { depth++; try { super.processOperator(operator, operands) } finally { depth-- } }
                else super.processOperator(operator, operands)
            } finally { nest-- }
        }

        override fun showGlyph(trm: Matrix, font: PDFont, code: Int, unicode: String?, displacement: Vector) {
            if (depth != 0) return
            val ts = graphicsState.textState
            val adv = displacement.x
            val c = trm.transformPoint(adv / 2, 0.3f)
            val (x, y) = toDisplayed(c.x, c.y)
            val color = runCatching { graphicsState.nonStrokingColor.toRGB() }.getOrDefault(0) and 0xFFFFFF
            glyphs += G(opIndex, glyphInOp++, font, code, unicode, adv, trm.clone(), ts.fontSize, ts.characterSpacing, ts.wordSpacing, color, x / dispW, y / dispH)
        }

        fun toDisplayed(u: Float, v: Float): Pair<Float, Float> = when (rot) {
            90 -> (v - box.lowerLeftY) to (u - box.lowerLeftX)
            180 -> (box.upperRightX - u) to (v - box.lowerLeftY)
            270 -> (box.upperRightY - v) to (box.upperRightX - u)
            else -> (u - box.lowerLeftX) to (box.upperRightY - v)
        }

        fun run(): Collector { processPage(page); return this }
    }

    private fun inside(g: G, r: FloatArray) = g.dx >= r[0] && g.dx <= r[2] && g.dy >= r[1] && g.dy <= r[3]

    private fun sizeOf(g: G) = hypot(g.trm.shearX, g.trm.scaleY).takeIf { it > 0.1f } ?: g.tfs

    private fun styleOf(glyphs: List<G>): TextStyle? {
        val vis = glyphs.filter { !it.unicode.isNullOrBlank() }.ifEmpty { return null }
        val g = vis.groupingBy { it.font.name to Math.round(sizeOf(it)) }.eachCount().maxByOrNull { it.value }!!.key
        val sample = vis.first { it.font.name == g.first }
        val name = (sample.font.name ?: "").substringAfter('+')
        val desc = runCatching { sample.font.fontDescriptor }.getOrNull()
        val lower = name.lowercase()
        val bold = "bold" in lower || "black" in lower || "heavy" in lower || (desc?.isForceBold == true) || ((desc?.fontWeight ?: 0f) >= 600f)
        val italic = "italic" in lower || "oblique" in lower || (desc?.isItalic == true)
        val color = vis.groupingBy { it.color }.eachCount().maxByOrNull { it.value }!!.key
        return TextStyle(sizeOf(sample), color, bold, italic, name)
    }

    private fun open(src: File, password: String?) = if (password.isNullOrEmpty()) PDDocument.load(src) else PDDocument.load(src, password)

    /** Style of the text inside [rect], or null when the box holds no editable text (e.g. a scan). */
    fun inspect(src: File, page: Int, rect: FloatArray, password: String? = null): TextStyle? = open(src, password).use { doc ->
        styleOf(Collector(doc.getPage(page)).run().glyphs.filter { inside(it, rect) })
    }

    /**
     * Applies [edits] and writes the result to [out]. Returns the edits that could not be done as real text edits
     * (no editable text in the box); the caller can fall back to covering those.
     */
    fun apply(src: File, out: File, edits: List<TextEdit>, password: String? = null): List<TextEdit> {
        val failed = mutableListOf<TextEdit>()
        open(src, password).use { doc ->
            var fallback: PDFont? = null
            fun fallbackFont(): PDFont = fallback ?: PDFBoxResourceLoader.getStream("com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf")
                .use { PDType0Font.load(doc, it, true) }.also { fallback = it }
            edits.groupBy { it.page }.forEach { (pi, list) ->
                val page = doc.getPage(pi)
                for (e in list) {
                    val all = Collector(page).run().glyphs
                    val hit = all.filter { inside(it, e.rect) }
                    if (hit.none { !it.unicode.isNullOrBlank() }) { failed += e; continue }
                    val style = styleOf(hit)!!
                    if (!removeGlyphs(doc, page, hit)) { failed += e; continue }
                    // Where to write: the first glyph of the top line, in the text's own direction.
                    val top = hit.filter { !it.unicode.isNullOrBlank() }
                    val firstLineY = top.minOf { it.dy }
                    val lineGlyphs = top.filter { abs(it.dy - firstLineY) < 0.006f }
                    val first = lineGlyphs.minByOrNull { it.dx }!!
                    val m = first.trm
                    val len = hypot(m.scaleX, m.shearY).takeIf { it > 0 } ?: 1f
                    val ux = m.scaleX / len; val uy = m.shearY / len // writing direction
                    val vx = -uy; val vy = ux // "up"
                    val baselines = top.map { it.dy }.distinctBy { Math.round(it * 400) }.sorted()
                    val spacingPt = if (baselines.size >= 2) {
                        val h = page.cropBox.let { if (page.rotation % 180 != 0) it.width else it.height }
                        ((baselines[1] - baselines[0]) * h).takeIf { it > style.sizePt * 0.8f } ?: (style.sizePt * 1.2f)
                    } else style.sizePt * 1.2f
                    // Reuse the original font if it has every character (subset fonts only hold the characters they used).
                    val used = all.filter { it.font === first.font }.mapNotNull { it.unicode }.joinToString("").toSet()
                    val flat = e.text.replace("\n", "")
                    val encodable = runCatching { first.font.encode(flat) }.isSuccess
                    val canReuse = encodable && (!isSubsetName(first.font.name) || flat.all { it == ' ' || it in used })
                    val font = if (canReuse) first.font else fallbackFont()
                    val fake = font !== first.font
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                        val rgb = style.color
                        cs.setNonStrokingColor(PDColor(floatArrayOf((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f), PDDeviceRGB.INSTANCE))
                        if (fake && style.bold) {
                            cs.setStrokingColor(PDColor(floatArrayOf((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f), PDDeviceRGB.INSTANCE))
                            cs.setLineWidth(style.sizePt * 0.035f)
                        }
                        cs.beginText()
                        if (fake && style.bold) cs.setRenderingMode(RenderingMode.FILL_STROKE)
                        cs.setFont(font, style.sizePt)
                        val shear = if (fake && style.italic) 0.2f else 0f
                        e.text.split('\n').forEachIndexed { i, line ->
                            val ox = m.translateX - vx * spacingPt * i; val oy = m.translateY - vy * spacingPt * i
                            // Rows: writing direction, then "up" leaned forward for simulated italics.
                            cs.setTextMatrix(Matrix(ux, uy, vx + ux * shear, vy + uy * shear, ox, oy))
                            val safe = line.filter { ch -> runCatching { font.encode(ch.toString()) }.isSuccess }
                            if (safe.isNotEmpty()) cs.showText(safe)
                        }
                        cs.endText()
                    }
                }
            }
            if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
            doc.save(out)
        }
        return failed
    }

    private fun isSubsetName(n: String?) = n != null && Regex("^[A-Z]{6}\\+").containsMatchIn(n)

    /** Removes the characters whose centre lies in any of [rects] (displayed 0..1 coordinates). False if the page could not be rewritten. */
    internal fun removeText(doc: PDDocument, page: PDPage, rects: List<FloatArray>): Boolean {
        val hit = Collector(page).run().glyphs.filter { g -> rects.any { inside(g, it) } }
        return hit.isEmpty() || removeGlyphs(doc, page, hit)
    }

    /** Rewrites the page content without the given glyphs; neighbouring glyphs keep their positions. */
    private fun removeGlyphs(doc: PDDocument, page: PDPage, remove: List<G>): Boolean {
        val byOp = remove.groupBy { it.op }.mapValues { (_, v) -> v.associateBy { it.index } }
        val parser = PDFStreamParser(page)
        val tokens = mutableListOf<Any>()
        while (true) { tokens.add(parser.parseNextToken() ?: break) }
        val out = mutableListOf<Any>()
        var opIndex = -1
        val operands = mutableListOf<Any>()
        for (tk in tokens) {
            if (tk !is Operator) { operands.add(tk); continue }
            opIndex++
            val gone = byOp[opIndex]
            if (gone == null || tk.name !in setOf("Tj", "TJ", "'", "\"")) { out.addAll(operands); out.add(tk); operands.clear(); continue }
            val sample = gone.values.first()
            val font = sample.font
            val tjArray = operands.lastOrNull() as? COSArray
            if (tk.name == "TJ" && tjArray == null) { out.addAll(operands); out.add(tk); operands.clear(); continue }
            val strings: List<Any> = if (tk.name == "TJ") tjArray!!.toList() else listOfNotNull(operands.lastOrNull() as? COSString)
            val arr = COSArray()
            var k = 0; var ok = true
            for (el in strings) {
                if (el !is COSString) { arr.add(el as COSBase); continue }
                val bytes = el.bytes; val input = ByteArrayInputStream(bytes)
                var segStart = 0; var pos = 0
                while (input.available() > 0) {
                    val before = pos
                    val code = try { font.readCode(input) } catch (_: Exception) { ok = false; break }
                    pos = bytes.size - input.available()
                    val g = gone[k]
                    if (g != null) {
                        if (before > segStart) arr.add(COSString(bytes.copyOfRange(segStart, before)))
                        val space = (pos - before == 1 && code == 32)
                        val adjust = -(g.disp * 1000f + (g.tc + if (space) g.tw else 0f) / (if (g.tfs != 0f) g.tfs else 1f) * 1000f)
                        arr.add(COSFloat(adjust))
                        segStart = pos
                    }
                    k++
                }
                if (!ok) break
                if (segStart < bytes.size) arr.add(COSString(bytes.copyOfRange(segStart, bytes.size)))
            }
            if (!ok) return false
            when (tk.name) {
                "'" -> out.add(Operator.getOperator("T*"))
                "\"" -> { out.add(operands[0]); out.add(Operator.getOperator("Tw")); out.add(operands[1]); out.add(Operator.getOperator("Tc")); out.add(Operator.getOperator("T*")) }
            }
            out.add(arr); out.add(Operator.getOperator("TJ"))
            operands.clear()
        }
        out.addAll(operands)
        val stream = PDStream(doc)
        stream.createOutputStream(COSName.FLATE_DECODE).use { os -> ContentStreamWriter(os).writeTokens(out) }
        page.setContents(stream)
        return true
    }
}
