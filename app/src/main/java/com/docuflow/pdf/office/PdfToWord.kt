package com.docuflow.pdf.office

import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PointF
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.color.*
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Converts a PDF into an editable Word document while keeping its structure:
 * headings, paragraphs, bold/italic/colour/size of text, alignment, indents, list items, images and page breaks.
 * Text positions are read from the PDF and regrouped into lines and paragraphs.
 */
object PdfToWord {
    private class Glyph(val text: String, val x: Float, val y: Float, val w: Float, val size: Float, val bold: Boolean, val italic: Boolean, val color: Int)
    private class Line(val glyphs: List<Glyph>) {
        val left = glyphs.first().x
        val right = glyphs.last().x + glyphs.last().w
        val y = glyphs.map { it.y }.average().toFloat()
        val size = glyphs.groupingBy { it.size.roundToInt() }.eachCount().maxByOrNull { it.value }!!.key.toFloat()
        val text: String get() = glyphs.joinToString("") { it.text }
    }
    private class Img(val bytes: ByteArray, val png: Boolean, val y: Float, val wPt: Float, val hPt: Float, val x: Float)
    private sealed class Item(val y: Float) {
        class Para(val lines: List<Line>, val align: String, val indentPt: Float, val heading: Int, val spaceBeforePt: Float) : Item(lines.first().y)
        class Picture(val img: Img) : Item(img.y)
    }

    /** Returns false when the PDF has no text layer at all (a scan); the caller can fall back to OCR. */
    fun convert(src: File, out: File, password: String? = null): Boolean {
        val doc = if (password.isNullOrEmpty()) PDDocument.load(src) else PDDocument.load(src, password)
        doc.use { d ->
            val pages = mutableListOf<List<Item>>()
            var anyText = false
            val firstBox = d.getPage(0).mediaBox
            var minLeft = Float.MAX_VALUE
            val pageGlyphs = (0 until d.numberOfPages).map { i -> collect(d, i).also { g -> if (g.isNotEmpty()) { anyText = true; minLeft = minOf(minLeft, g.minOf { it.x }) } } }
            if (!anyText) return false
            // Body text size = the size most characters use.
            val bodySize = pageGlyphs.flatten().groupingBy { it.size.roundToInt() }.eachCount().maxByOrNull { it.value }?.key?.toFloat() ?: 11f
            pageGlyphs.forEachIndexed { i, glyphs ->
                val page = d.getPage(i)
                val lines = lines(glyphs)
                val items = mutableListOf<Item>()
                items += paragraphs(lines, page.mediaBox.width, minLeft, bodySize)
                runCatching { images(page).forEach { items += Item.Picture(it) } }
                pages += items.sortedBy { it.y }
            }
            write(pages, out, firstBox.width, firstBox.height, minLeft.coerceIn(18f, 108f), bodySize)
            return true
        }
    }

    // ---------- reading ----------

    private fun collect(doc: PDDocument, index: Int): List<Glyph> {
        val glyphs = mutableListOf<Glyph>()
        val stripper = object : PDFTextStripper() {
            init {
                addOperator(SetNonStrokingColorSpace()); addOperator(SetNonStrokingColor()); addOperator(SetNonStrokingColorN())
                addOperator(SetNonStrokingDeviceRGBColor()); addOperator(SetNonStrokingDeviceGrayColor()); addOperator(SetNonStrokingDeviceCMYKColor())
            }
            override fun processTextPosition(t: TextPosition) {
                if (t.dir != 0f || t.unicode.isNullOrEmpty()) return
                val name = (t.font?.name ?: "").lowercase()
                val desc = runCatching { t.font?.fontDescriptor }.getOrNull()
                val bold = "bold" in name || "black" in name || "heavy" in name || "semibold" in name || (desc?.isForceBold == true) || ((desc?.fontWeight ?: 0f) >= 600f)
                val italic = "italic" in name || "oblique" in name || (desc?.isItalic == true)
                val color = runCatching { graphicsState.nonStrokingColor.toRGB() }.getOrDefault(0) and 0xFFFFFF
                val size = (if (t.fontSizeInPt > 0) t.fontSizeInPt else t.heightDir).coerceIn(4f, 200f)
                glyphs += Glyph(t.unicode, t.xDirAdj, t.yDirAdj, t.widthDirAdj, size, bold, italic, color)
            }
            override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {}
        }
        stripper.startPage = index + 1; stripper.endPage = index + 1
        stripper.getText(doc)
        return glyphs
    }

    private fun lines(glyphs: List<Glyph>): List<Line> {
        val sorted = glyphs.sortedWith(compareBy({ it.y }, { it.x }))
        val rows = mutableListOf<MutableList<Glyph>>()
        for (g in sorted) {
            val row = rows.lastOrNull()
            if (row != null && abs(row.last().y - g.y) < maxOf(2f, g.size * 0.45f)) row += g else rows += mutableListOf(g)
        }
        val out = mutableListOf<Line>()
        for (row in rows) {
            row.sortBy { it.x }
            // Split a row where there's a wide horizontal gap (columns or table cells); add spaces for word gaps.
            var cur = mutableListOf<Glyph>()
            for (g in row) {
                val prev = cur.lastOrNull()
                if (prev != null) {
                    val gap = g.x - (prev.x + prev.w)
                    if (gap > g.size * 3f) { out += Line(cur); cur = mutableListOf() }
                    else if (gap > g.size * 0.2f && prev.text != " " && g.text != " ") cur += Glyph(" ", prev.x + prev.w, prev.y, gap, prev.size, prev.bold, prev.italic, prev.color)
                }
                if (!(g.text == " " && cur.lastOrNull()?.text == " ")) cur += g
            }
            if (cur.isNotEmpty()) out += Line(cur)
        }
        return out.filter { it.text.isNotBlank() }
    }

    private val bullet = Regex("^\\s*([•·▪■◦●○\\-–*]|\\d{1,3}[.)]|[a-zA-Z][.)])\\s")

    private fun paragraphs(lines: List<Line>, pageW: Float, minLeft: Float, body: Float): List<Item.Para> {
        if (lines.isEmpty()) return emptyList()
        val gaps = lines.zipWithNext { a, b -> b.y - a.y }.filter { it > 0 }
        val typical = gaps.sorted().let { if (it.isEmpty()) body * 1.2f else it[it.size / 2] }
        val textRight = lines.maxOf { it.right }
        val out = mutableListOf<Item.Para>()
        var cur = mutableListOf<Line>()
        var prevY = -1f
        fun centered(l: Line): Boolean {
            val mid = (l.left + l.right) / 2
            return abs(mid - pageW / 2) < pageW * 0.04f && l.left - minLeft > pageW * 0.08f
        }
        fun flush(before: Float) {
            if (cur.isEmpty()) return
            val f = cur.first()
            val size = cur.map { it.size }.average().toFloat()
            val allBold = cur.all { l -> l.glyphs.count { it.bold } > l.glyphs.size * 0.7 }
            val shortText = cur.sumOf { it.text.length } < 120
            val heading = when {
                !shortText -> 0
                size >= body * 1.6f -> 1
                size >= body * 1.3f -> 2
                size >= body * 1.1f && allBold -> 3
                allBold && cur.size == 1 && !f.text.trimEnd().endsWith(".") && f.text.length < 70 && bullet.find(f.text) == null -> 3
                else -> 0
            }
            val align = when {
                cur.all { centered(it) } -> "center"
                cur.size == 1 && f.left - minLeft > pageW * 0.4f && abs(f.right - textRight) < 6f -> "right"
                else -> "left"
            }
            out += Item.Para(cur, align, if (align == "left") (f.left - minLeft).coerceAtLeast(0f) else 0f, heading, before)
            cur = mutableListOf()
        }
        var gapBefore = 0f
        for (l in lines) {
            val prev = cur.lastOrNull()
            val newPara = prev == null || run {
                val gap = l.y - prevY
                gap > typical * 1.45f || gap < 0 ||
                    abs(l.size - prev.size) > 1.5f ||
                    bullet.find(l.text) != null ||
                    abs(l.left - cur.first().left) > l.size * 2.5f && abs(l.left - (cur.getOrNull(1)?.left ?: cur.first().left)) > l.size ||
                    prev.right < textRight - pageW * 0.18f && prev.text.trimEnd().lastOrNull() in listOf('.', ':', '!', '?') ||
                    centered(l) != centered(prev)
            }
            if (newPara) {
                if (prev != null) gapBefore = ((l.y - prevY) - typical).coerceAtLeast(0f)
                flush(gapBefore)
            }
            cur += l; prevY = l.y
        }
        flush(gapBefore)
        return out
    }

    private fun images(page: PDPage): List<Img> {
        val found = mutableListOf<Img>()
        val h = page.mediaBox.height
        val engine = object : PDFGraphicsStreamEngine(page) {
            override fun drawImage(pdImage: PDImage) {
                if (found.size >= 30) return
                val m = graphicsState.currentTransformationMatrix
                val w = m.scalingFactorX; val ht = m.scalingFactorY
                if (w < 24 || ht < 24) return // skip dots, lines and tiny icons
                val bmp = runCatching { pdImage.image }.getOrNull() ?: return
                val scaled = if (maxOf(bmp.width, bmp.height) > 1600) {
                    val s = 1600f / maxOf(bmp.width, bmp.height)
                    Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true)
                } else bmp
                val jpeg = pdImage.suffix == "jpg" && !scaled.hasAlpha()
                val bytes = ByteArrayOutputStream().also { scaled.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 88, it) }.toByteArray()
                found += Img(bytes, !jpeg, h - (m.translateY + ht), w, ht, m.translateX)
            }
            override fun appendRectangle(p0: PointF, p1: PointF, p2: PointF, p3: PointF) {}
            override fun clip(windingRule: Path.FillType) {}
            override fun moveTo(x: Float, y: Float) {}
            override fun lineTo(x: Float, y: Float) {}
            override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {}
            override fun getCurrentPoint(): PointF = PointF(0f, 0f)
            override fun closePath() {}
            override fun endPath() {}
            override fun strokePath() {}
            override fun fillPath(windingRule: Path.FillType) {}
            override fun fillAndStrokePath(windingRule: Path.FillType) {}
            override fun shadingFill(shadingName: COSName) {}
        }
        engine.processPage(page)
        return found
    }

    // ---------- writing ----------

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .filter { it == '\t' || it >= ' ' }

    private fun write(pages: List<List<Item>>, out: File, pageW: Float, pageH: Float, margin: Float, body: Float) {
        val media = mutableListOf<Pair<String, ByteArray>>()
        val sb = StringBuilder()
        val tw = { pt: Float -> (pt * 20).roundToInt() }
        val contentW = pageW - 2 * margin
        pages.forEachIndexed { pi, items ->
            items.forEachIndexed { ii, item ->
                val pageBreak = pi > 0 && ii == 0
                when (item) {
                    is Item.Picture -> {
                        val img = item.img
                        val n = media.size + 1
                        media += ("image$n." + if (img.png) "png" else "jpeg") to img.bytes
                        val s = minOf(1f, contentW / img.wPt)
                        val cx = (img.wPt * s * 12700).toLong(); val cy = (img.hPt * s * 12700).toLong()
                        val jc = if (abs((img.x + img.wPt / 2) - pageW / 2) < pageW * 0.05f) "<w:jc w:val=\"center\"/>" else ""
                        sb.append("<w:p><w:pPr>${if (pageBreak) "<w:pageBreakBefore/>" else ""}$jc</w:pPr><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:docPr id=\"$n\" name=\"Picture $n\"/>")
                        sb.append("<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:nvPicPr><pic:cNvPr id=\"$n\" name=\"image$n\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"rIdImg$n\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>")
                    }
                    is Item.Para -> {
                        sb.append("<w:p><w:pPr>")
                        if (item.heading > 0) sb.append("<w:pStyle w:val=\"Heading${item.heading}\"/>")
                        if (pageBreak) sb.append("<w:pageBreakBefore/>")
                        sb.append("<w:spacing w:before=\"${tw(item.spaceBeforePt.coerceAtMost(36f))}\" w:after=\"${if (item.heading > 0) 80 else 120}\"/>")
                        if (item.indentPt > 4f) sb.append("<w:ind w:left=\"${tw(item.indentPt)}\"/>")
                        if (item.align != "left") sb.append("<w:jc w:val=\"${item.align}\"/>")
                        sb.append("</w:pPr>")
                        // Join the paragraph's lines; a hyphen at a line end joins the word.
                        val glyphs = mutableListOf<Glyph>()
                        item.lines.forEachIndexed { li, l ->
                            if (li > 0) {
                                val last = glyphs.lastOrNull()
                                if (last != null && last.text == "-" && glyphs.getOrNull(glyphs.size - 2)?.text?.firstOrNull()?.isLetter() == true) glyphs.removeAt(glyphs.lastIndex)
                                else if (last != null && last.text != " ") glyphs += Glyph(" ", 0f, 0f, 0f, last.size, last.bold, last.italic, last.color)
                            }
                            glyphs += l.glyphs
                        }
                        runs(glyphs).forEach { (g, text) ->
                            sb.append("<w:r><w:rPr>")
                            if (g.bold) sb.append("<w:b/>")
                            if (g.italic) sb.append("<w:i/>")
                            if (g.color != 0) sb.append("<w:color w:val=\"%06X\"/>".format(g.color))
                            sb.append("<w:sz w:val=\"${(g.size * 2).roundToInt().coerceIn(8, 400)}\"/>")
                            sb.append("</w:rPr><w:t xml:space=\"preserve\">${esc(text)}</w:t></w:r>")
                        }
                        sb.append("</w:p>")
                    }
                }
            }
        }
        val bodySz = (body * 2).roundToInt().coerceIn(16, 32)
        ZipOutputStream(FileOutputStream(out)).use { z ->
            fun put(name: String, data: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() }
            fun put(name: String, s: String) = put(name, s.toByteArray())
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="png" ContentType="image/png"/><Default Extension="jpeg" ContentType="image/jpeg"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/></Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            val rels = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
            media.forEachIndexed { i, (name, _) -> rels.append("<Relationship Id=\"rIdImg${i + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/$name\"/>") }
            rels.append("</Relationships>")
            put("word/_rels/document.xml.rels", rels.toString())
            media.forEach { (name, bytes) -> put("word/media/$name", bytes) }
            fun heading(n: Int, sz: Int) = """<w:style w:type="paragraph" w:styleId="Heading$n"><w:name w:val="heading $n"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/><w:pPr><w:keepNext/><w:outlineLvl w:val="${n - 1}"/></w:pPr><w:rPr><w:b/><w:sz w:val="$sz"/></w:rPr></w:style>"""
            put("word/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Calibri"/><w:sz w:val="$bodySz"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="120" w:line="264" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/></w:style>${heading(1, 36)}${heading(2, 30)}${heading(3, 26)}</w:styles>""")
            put("word/document.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"><w:body>$sb<w:sectPr><w:pgSz w:w="${tw(pageW)}" w:h="${tw(pageH)}"${if (pageW > pageH) " w:orient=\"landscape\"" else ""}/><w:pgMar w:top="${tw(margin)}" w:right="${tw(margin)}" w:bottom="${tw(margin)}" w:left="${tw(margin)}" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>""")
        }
    }

    /** Groups neighbouring glyphs with the same formatting into runs. */
    private fun runs(glyphs: List<Glyph>): List<Pair<Glyph, String>> {
        val out = mutableListOf<Pair<Glyph, String>>()
        var start: Glyph? = null; val buf = StringBuilder()
        fun same(a: Glyph, b: Glyph) = a.bold == b.bold && a.italic == b.italic && a.color == b.color && abs(a.size - b.size) < 0.6f
        for (g in glyphs) {
            val s = start
            if (s != null && (same(s, g) || g.text == " ")) buf.append(g.text)
            else { if (s != null) out += s to buf.toString(); start = g; buf.setLength(0); buf.append(g.text) }
        }
        start?.let { out += it to buf.toString() }
        return out
    }
}
