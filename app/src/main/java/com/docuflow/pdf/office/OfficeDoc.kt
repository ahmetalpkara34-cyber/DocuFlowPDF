package com.docuflow.pdf.office

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/** A small, format-neutral document model used for viewing and for conversion to PDF. */
data class Run(
    val text: String, val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false,
    val strike: Boolean = false, val sizePt: Float? = null, val color: Int? = null,
    val highlight: Int? = null, val font: FontKind = FontKind.SANS, val script: Int = 0 /* 1 super, -1 sub */
)

enum class FontKind { SANS, SERIF, MONO }

/** Per-cell formatting. Hidden cells are covered by a merged neighbour. */
data class CellStyle(
    val bold: Boolean = false, val italic: Boolean = false, val color: Int? = null, val fill: Int? = null,
    val align: Int = -1 /* -1 auto, 0 left, 1 center, 2 right */, val colSpan: Int = 1, val rowSpan: Int = 1,
    val hidden: Boolean = false,
    val underline: Boolean = false, val strike: Boolean = false, val sizePt: Float? = null,
    val vAlign: Int = 2 /* 0 top, 1 middle, 2 bottom */, val wrap: Boolean = false,
    /** Excel text rotation: 1-90 counter-clockwise, 91-180 clockwise (value - 90), 255 stacked letters. */
    val rotation: Int = 0,
    /** CSS borders: top, right, bottom, left (null = none). */
    val borders: List<String?>? = null, val indent: Int = 0
)

/** A picture or form control drawn over a sheet, in pixels from the top-left of the visible grid. */
class SheetOverlay(val x: Int, val y: Int, val w: Int, val h: Int, val image: ByteArray?, val label: String?)

/** How a spreadsheet looks: real column widths and row heights (px), headers, frozen panes, pictures. */
class SheetLayout(
    val colPx: List<Int>, val rowPx: List<Int>, val colNames: List<String>, val rowNums: List<Int>,
    val overlays: List<SheetOverlay>, val frozenRows: Int, val frozenCols: Int, val gridLines: Boolean,
    val defaultSizePt: Float
)

/** A positioned element of a slide. Coordinates are fractions (0..1) of the slide size. */
data class Shape(
    val x: Float, val y: Float, val w: Float, val h: Float,
    val paras: List<Block.Para> = emptyList(), val image: ByteArray? = null, val table: Block.Table? = null,
    val fill: Int? = null, val line: Int? = null, val anchor: Int = 0 /* 0 top, 1 middle, 2 bottom */,
    val fontScale: Float = 1f, val ellipse: Boolean = false
)

sealed class Block {
    data class Para(
        val runs: List<Run>, val heading: Int = 0, val align: Int = 0 /*0 left 1 center 2 right 3 justify*/,
        val bullet: Boolean = false, val label: String? = null, val indent: Int = 0, val spaceAfterPt: Float? = null
    ) : Block() {
        val text: String get() = runs.joinToString("") { it.text }
    }
    data class Image(val bytes: ByteArray, val widthPt: Float? = null, val heightPt: Float? = null) : Block()
    data class Table(
        val rows: List<List<String>>, val title: String? = null,
        val styles: List<List<CellStyle>>? = null, val colWidths: List<Float>? = null, val headerRow: Boolean = false,
        /** Set for spreadsheets: draw like Excel instead of as a document table. */
        val sheet: SheetLayout? = null
    ) : Block()
    data class Slide(
        val number: Int, val blocks: List<Block>, val shapes: List<Shape> = emptyList(),
        val widthPt: Float = 960f, val heightPt: Float = 540f, val background: Int? = null
    ) : Block()
    object PageBreak : Block()
}

data class OfficeDoc(
    val title: String, val blocks: List<Block>, val landscape: Boolean = false,
    val pageWPt: Float? = null, val pageHPt: Float? = null, val marginPt: Float? = null,
    val note: String? = null
)

/** Plain text of a block, for search, AI and text export. */
fun Block.plainText(): String = when (this) {
    is Block.Para -> (label?.let { "$it " } ?: "") + text
    is Block.Table -> (title?.let { "[$it]\n" } ?: "") + rows.joinToString("\n") { it.joinToString(" | ") }
    is Block.Slide -> "[Slide $number]\n" + blocks.joinToString("\n") { it.plainText() }
    else -> ""
}

object OfficeParser {

    fun parse(f: File): OfficeDoc = when (f.extension.lowercase()) {
        "docx" -> parseDocx(f)
        "xlsx" -> XlsxParser.parse(f)
        "pptx" -> PptxParser.parse(f)
        "doc" -> LegacyOffice.parseDoc(f)
        "xls" -> LegacyOffice.parseXls(f)
        "ppt" -> LegacyOffice.parsePpt(f)
        "csv" -> OfficeDoc(f.nameWithoutExtension, listOf(Block.Table(f.readLines().map { parseCsvLine(it) }, headerRow = true)))
        "txt", "md", "log", "json", "xml" -> parseText(f.nameWithoutExtension, f.readText())
        else -> throw UnsupportedOperationException("Unsupported format: .${f.extension}")
    }

    fun parseText(title: String, text: String): OfficeDoc =
        OfficeDoc(title, text.replace("\r\n", "\n").split("\n").map { Block.Para(listOf(Run(it))) })

    private fun parseCsvLine(line: String): List<String> {
        val out = mutableListOf<String>(); val sb = StringBuilder(); var q = false; var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && q && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> q = !q
                (c == ',' || c == ';') && !q -> { out += sb.toString(); sb.clear() }
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString(); return out
    }

    // ---------------------------------------------------------------- shared OOXML helpers
    internal fun parser(input: InputStream): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false); setInput(input, "UTF-8")
    }

    /** Reads a .rels file into id -> target. */
    internal fun rels(zip: ZipFile, path: String): Map<String, String> = relsTyped(zip, path).mapValues { it.value.first }

    /** Reads a .rels file into id -> (target, type). */
    internal fun relsTyped(zip: ZipFile, path: String): Map<String, Pair<String, String>> {
        val e = zip.getEntry(path) ?: return emptyMap()
        val map = HashMap<String, Pair<String, String>>()
        zip.getInputStream(e).use { s ->
            val p = parser(s)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG && p.name == "Relationship")
                    map[p.getAttributeValue(null, "Id")] = (p.getAttributeValue(null, "Target") ?: "") to (p.getAttributeValue(null, "Type") ?: "")
            }
        }
        return map
    }

    internal fun relsPath(part: String): String = part.substringBeforeLast('/') + "/_rels/" + part.substringAfterLast('/') + ".rels"

    internal fun resolve(base: String, target: String): String {
        if (target.startsWith("/")) return target.removePrefix("/")
        val parts = base.split('/').dropLast(1).toMutableList()
        target.split('/').forEach { if (it == "..") parts.removeLastOrNull() else if (it != ".") parts += it }
        return parts.joinToString("/")
    }

    internal fun attr(p: XmlPullParser, name: String): String? = p.getAttributeValue(null, name)

    internal fun hexColor(v: String?): Int? = v?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }

    internal fun isOn(p: XmlPullParser): Boolean = attr(p, "w:val").let { it == null || (it != "0" && it != "false" && it != "none") }

    internal fun fontKind(name: String?): FontKind {
        val n = name?.lowercase() ?: return FontKind.SANS
        return when {
            listOf("courier", "consol", "mono", "menlo", "lucida console").any { n.contains(it) } -> FontKind.MONO
            listOf("times", "georgia", "garamond", "cambria", "serif", "book", "palatino").any { n.contains(it) } && !n.contains("sans") -> FontKind.SERIF
            else -> FontKind.SANS
        }
    }

    private val highlightColors = mapOf(
        "yellow" to 0xFFFFFF00.toInt(), "green" to 0xFF00FF00.toInt(), "cyan" to 0xFF00FFFF.toInt(), "magenta" to 0xFFFF00FF.toInt(),
        "blue" to 0xFF0000FF.toInt(), "red" to 0xFFFF0000.toInt(), "darkBlue" to 0xFF000080.toInt(), "darkCyan" to 0xFF008080.toInt(),
        "darkGreen" to 0xFF008000.toInt(), "darkMagenta" to 0xFF800080.toInt(), "darkRed" to 0xFF800000.toInt(),
        "darkYellow" to 0xFF808000.toInt(), "darkGray" to 0xFF808080.toInt(), "lightGray" to 0xFFC0C0C0.toInt(), "black" to 0xFF000000.toInt()
    )

    // ---------------------------------------------------------------- DOCX
    /** Run properties; null fields mean "inherit". */
    private data class RProps(
        val b: Boolean? = null, val i: Boolean? = null, val u: Boolean? = null, val strike: Boolean? = null,
        val sz: Float? = null, val color: Int? = null, val highlight: Int? = null, val font: FontKind? = null, val script: Int? = null
    ) {
        infix fun over(base: RProps) = RProps(b ?: base.b, i ?: base.i, u ?: base.u, strike ?: base.strike, sz ?: base.sz,
            color ?: base.color, highlight ?: base.highlight, font ?: base.font, script ?: base.script)
    }

    private data class DStyle(val basedOn: String?, val heading: Int, val align: Int?, val r: RProps, val numId: String?, val name: String)

    private data class NumLevel(val fmt: String, val text: String, val start: Int)

    private fun readRProps(p: XmlPullParser, end: String): RProps {
        var r = RProps()
        while (!(p.next() == XmlPullParser.END_TAG && p.name == end)) {
            if (p.eventType == XmlPullParser.END_DOCUMENT) break
            if (p.eventType != XmlPullParser.START_TAG) continue
            r = when (p.name) {
                "w:b" -> r.copy(b = isOn(p))
                "w:i" -> r.copy(i = isOn(p))
                "w:u" -> r.copy(u = isOn(p))
                "w:strike", "w:dstrike" -> r.copy(strike = isOn(p))
                "w:sz" -> r.copy(sz = attr(p, "w:val")?.toFloatOrNull()?.div(2f))
                "w:color" -> r.copy(color = hexColor(attr(p, "w:val")))
                "w:highlight" -> r.copy(highlight = highlightColors[attr(p, "w:val")])
                "w:shd" -> if (r.highlight == null) r.copy(highlight = hexColor(attr(p, "w:fill"))) else r
                "w:rFonts" -> r.copy(font = fontKind(attr(p, "w:ascii") ?: attr(p, "w:hAnsi")))
                "w:vertAlign" -> r.copy(script = when (attr(p, "w:val")) { "superscript" -> 1; "subscript" -> -1; else -> 0 })
                else -> r
            }
        }
        return r
    }

    private fun headingOf(name: String): Int = when {
        name.equals("Title", true) -> 1
        name.startsWith("heading", true) || name.startsWith("Balk", true) ->
            name.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 6) ?: 1
        else -> 0
    }

    private fun readStyles(zip: ZipFile): Pair<Map<String, DStyle>, RProps> {
        val styles = HashMap<String, DStyle>()
        var defaults = RProps()
        val e = zip.getEntry("word/styles.xml") ?: return styles to defaults
        zip.getInputStream(e).use { s ->
            val p = parser(s)
            var id: String? = null; var name = ""; var basedOn: String? = null; var align: Int? = null; var r = RProps(); var numId: String? = null
            var outline: Int? = null; var inDefaults = false; var isPara = false
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG) when (p.name) {
                    "w:docDefaults" -> inDefaults = true
                    "w:style" -> { id = attr(p, "w:styleId"); isPara = attr(p, "w:type") == "paragraph" || attr(p, "w:type") == "character"
                        name = ""; basedOn = null; align = null; r = RProps(); numId = null; outline = null }
                    "w:name" -> name = attr(p, "w:val") ?: ""
                    "w:basedOn" -> basedOn = attr(p, "w:val")
                    "w:jc" -> align = jc(attr(p, "w:val"))
                    "w:numId" -> numId = attr(p, "w:val")
                    "w:outlineLvl" -> outline = attr(p, "w:val")?.toIntOrNull()?.plus(1)
                    "w:rPr" -> { val rp = readRProps(p, "w:rPr"); if (inDefaults) defaults = rp else r = rp }
                } else if (p.eventType == XmlPullParser.END_TAG) when (p.name) {
                    "w:docDefaults" -> inDefaults = false
                    "w:style" -> { val sid = id; if (sid != null && isPara) styles[sid] = DStyle(basedOn, headingOf(name).takeIf { it > 0 } ?: (outline?.coerceIn(1, 6) ?: 0), align, r, numId, name) }
                }
            }
        }
        return styles to defaults
    }

    private fun jc(v: String?) = when (v) { "center" -> 1; "right", "end" -> 2; "both", "distribute" -> 3; else -> 0 }

    private fun readNumbering(zip: ZipFile): Map<String, Map<Int, NumLevel>> {
        val e = zip.getEntry("word/numbering.xml") ?: return emptyMap()
        val abstract = HashMap<String, MutableMap<Int, NumLevel>>()
        val nums = HashMap<String, String>()
        zip.getInputStream(e).use { s ->
            val p = parser(s)
            var absId: String? = null; var lvl = 0; var fmt = "bullet"; var text = "•"; var start = 1; var numId: String? = null
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG) when (p.name) {
                    "w:abstractNum" -> absId = attr(p, "w:abstractNumId")
                    "w:lvl" -> { lvl = attr(p, "w:ilvl")?.toIntOrNull() ?: 0; fmt = "bullet"; text = "•"; start = 1 }
                    "w:numFmt" -> fmt = attr(p, "w:val") ?: "bullet"
                    "w:lvlText" -> text = attr(p, "w:val") ?: ""
                    "w:start" -> start = attr(p, "w:val")?.toIntOrNull() ?: 1
                    "w:num" -> numId = attr(p, "w:numId")
                    "w:abstractNumId" -> numId?.let { n -> attr(p, "w:val")?.let { nums[n] = it } }
                } else if (p.eventType == XmlPullParser.END_TAG && p.name == "w:lvl") {
                    absId?.let { abstract.getOrPut(it) { HashMap() }[lvl] = NumLevel(fmt, text, start) }
                }
            }
        }
        return nums.mapValues { (_, a) -> abstract[a] ?: emptyMap() }
    }

    internal fun formatNumber(n: Int, fmt: String): String = when (fmt) {
        "lowerLetter" -> letters(n).lowercase()
        "upperLetter" -> letters(n)
        "lowerRoman" -> roman(n).lowercase()
        "upperRoman" -> roman(n)
        else -> n.toString()
    }

    private fun letters(n: Int): String { var x = n; val sb = StringBuilder(); while (x > 0) { x--; sb.insert(0, 'A' + x % 26); x /= 26 }; return sb.toString() }

    private fun roman(n: Int): String {
        val v = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val s = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        var x = n; val sb = StringBuilder(); for (i in v.indices) while (x >= v[i]) { sb.append(s[i]); x -= v[i] }; return sb.toString()
    }

    private class DocxState(val zip: ZipFile, val rel: Map<String, String>, val styles: Map<String, DStyle>, val defaults: RProps,
                            val numbering: Map<String, Map<Int, NumLevel>>) {
        val counters = HashMap<String, IntArray>()

        fun styleChain(id: String?): List<DStyle> {
            val out = mutableListOf<DStyle>(); var cur = id; var guard = 0
            while (cur != null && guard++ < 20) { val st = styles[cur] ?: break; out += st; cur = st.basedOn }
            return out
        }

        fun label(numId: String, ilvl: Int): String? {
            val lv = numbering[numId]?.get(ilvl) ?: return null
            if (lv.fmt == "bullet") return if (lv.text.isBlank() || lv.text[0].code in 0xF000..0xF0FF) "•" else lv.text
            if (lv.fmt == "none") return null
            val c = counters.getOrPut(numId) { IntArray(9) { -1 } }
            c[ilvl] = if (c[ilvl] < 0) lv.start else c[ilvl] + 1
            for (k in ilvl + 1 until 9) c[k] = -1
            var t = lv.text
            for (k in 0..ilvl) {
                val lk = numbering[numId]?.get(k) ?: continue
                val v = if (c[k] < 0) lk.start else c[k]
                t = t.replace("%${k + 1}", formatNumber(v, lk.fmt))
            }
            return t
        }
    }

    private fun parseDocx(f: File): OfficeDoc = ZipFile(f).use { zip ->
        val rel = rels(zip, "word/_rels/document.xml.rels")
        val (styles, defaults) = readStyles(zip)
        val st = DocxState(zip, rel, styles, defaults, readNumbering(zip))
        val blocks = mutableListOf<Block>()
        var pageW: Float? = null; var pageH: Float? = null; var margin: Float? = null
        zip.getInputStream(zip.getEntry("word/document.xml")).use { s ->
            val p = parser(s)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG) continue
                when (p.name) {
                    "w:p" -> readParagraph(p, st, blocks)
                    "w:tbl" -> blocks += readTable(p, st)
                    "w:pgSz" -> { pageW = attr(p, "w:w")?.toFloatOrNull()?.div(20f); pageH = attr(p, "w:h")?.toFloatOrNull()?.div(20f) }
                    "w:pgMar" -> margin = attr(p, "w:left")?.toFloatOrNull()?.div(20f)
                }
            }
        }
        OfficeDoc(f.nameWithoutExtension, blocks, landscape = (pageW ?: 0f) > (pageH ?: 1f),
            pageWPt = pageW, pageHPt = pageH, marginPt = margin?.coerceIn(18f, 108f))
    }

    /** Reads a <w:p> (parser positioned on its start tag). Adds the paragraph, plus any images and page breaks, to [out]. */
    private fun readParagraph(p: XmlPullParser, st: DocxState, out: MutableList<Block>, inCell: Boolean = false) {
        var styleId: String? = null; var align: Int? = null; var numId: String? = null; var ilvl = 0; var indentTw = 0
        var pr = RProps(); var spaceAfter: Float? = null
        val runs = mutableListOf<Pair<String, RProps>>()
        val trailing = mutableListOf<Block>()
        var rp = RProps(); var inRun = false; var inText = false; var inPPr = false
        var fieldInstr = 0 // >0 while inside field instruction text
        var imgW: Float? = null; var imgH: Float? = null
        fun flushBreak() {
            if (!inCell) { out += finishPara(styleId, align, numId, ilvl, indentTw, spaceAfter, runs, pr, st); runs.clear(); out += Block.PageBreak }
        }
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.END_TAG) {
                when (p.name) {
                    "w:p" -> break
                    "w:pPr" -> inPPr = false
                    "w:t" -> inText = false
                    "w:r" -> inRun = false
                }
                continue
            }
            if (ev == XmlPullParser.TEXT) {
                if (inText && fieldInstr == 0) runs += p.text to rp
                continue
            }
            if (ev != XmlPullParser.START_TAG) continue
            when (p.name) {
                "w:pPr" -> inPPr = true
                "w:pStyle" -> styleId = attr(p, "w:val")
                "w:jc" -> if (inPPr) align = jc(attr(p, "w:val"))
                "w:numId" -> numId = attr(p, "w:val")
                "w:ilvl" -> ilvl = attr(p, "w:val")?.toIntOrNull() ?: 0
                "w:ind" -> if (inPPr) indentTw = (attr(p, "w:left") ?: attr(p, "w:start"))?.toIntOrNull() ?: 0
                "w:spacing" -> if (inPPr) spaceAfter = attr(p, "w:after")?.toFloatOrNull()?.div(20f)
                "w:rPr" -> if (inPPr) pr = readRProps(p, "w:rPr") else if (inRun) rp = readRProps(p, "w:rPr")
                "w:r" -> { inRun = true; rp = RProps() }
                "w:t" -> inText = true
                "w:instrText" -> {}
                "w:fldChar" -> when (attr(p, "w:fldCharType")) { "begin" -> fieldInstr++; "separate" -> fieldInstr = (fieldInstr - 1).coerceAtLeast(0) }
                "w:tab" -> if (inRun) runs += "\t" to rp
                "w:br", "w:cr" -> if (attr(p, "w:type") == "page") flushBreak() else if (inRun) runs += "\n" to rp
                "w:lastRenderedPageBreak" -> {}
                "w:sym" -> runs += (attr(p, "w:char")?.toIntOrNull(16)?.let { if (it in 0xF000..0xF0FF) "•" else String(Character.toChars(it)) } ?: "") to rp
                "w:noBreakHyphen" -> runs += "-" to rp
                "wp:extent" -> { imgW = attr(p, "cx")?.toFloatOrNull()?.div(12700f); imgH = attr(p, "cy")?.toFloatOrNull()?.div(12700f) }
                "a:blip" -> attr(p, "r:embed")?.let { id ->
                    st.rel[id]?.let { t -> st.zip.getEntry(resolve("word/document.xml", t))?.let { e ->
                        if (!inCell) trailing += Block.Image(st.zip.getInputStream(e).use { it.readBytes() }, imgW, imgH)
                    } }
                }
                "w:tbl" -> trailing += readTable(p, st) // tables nested in text boxes
            }
        }
        val para = finishPara(styleId, align, numId, ilvl, indentTw, spaceAfter, runs, pr, st)
        if (trailing.any { it is Block.Image } && para.text.isBlank()) out += trailing
        else { out += para; out += trailing }
    }

    private fun finishPara(styleId: String?, align: Int?, numIdIn: String?, ilvl: Int, indentTw: Int, spaceAfter: Float?,
                           runs: List<Pair<String, RProps>>, pr: RProps, st: DocxState): Block.Para {
        val chain = st.styleChain(styleId)
        val heading = chain.firstOrNull { it.heading > 0 }?.heading ?: 0
        var styleR = RProps(); chain.reversed().forEach { styleR = it.r over styleR }
        val base = styleR over st.defaults
        val numId = numIdIn ?: chain.firstNotNullOfOrNull { it.numId }
        val label = numId?.takeIf { it != "0" }?.let { st.label(it, ilvl) }
        val merged = runs.map { (t, r) -> val e = r over base
            Run(t, e.b == true, e.i == true, e.u == true, e.strike == true, e.sz, e.color, e.highlight, e.font ?: FontKind.SANS, e.script ?: 0) }
            .fold(mutableListOf<Run>()) { acc, r -> // join adjacent runs with the same style
                val last = acc.lastOrNull()
                if (last != null && last.copy(text = "") == r.copy(text = "")) acc[acc.size - 1] = last.copy(text = last.text + r.text) else acc += r
                acc
            }
        val indent = (indentTw / 360).coerceIn(0, 8).let { if (label != null) maxOf(it - 1, ilvl) else it }
        return Block.Para(merged, heading, align ?: chain.firstNotNullOfOrNull { it.align } ?: 0, label != null, label, indent, spaceAfter)
    }

    private fun readTable(p: XmlPullParser, st: DocxState): Block.Table {
        val rows = mutableListOf<MutableList<String>>()
        val styles = mutableListOf<MutableList<CellStyle>>()
        val grid = mutableListOf<Float>()
        val vMergeOpen = HashMap<Int, Pair<Int, Int>>() // grid column -> (row, col index in that row)
        var depth = 1
        var row: MutableList<String>? = null; var rowSt: MutableList<CellStyle>? = null; var gridCol = 0
        var headerRow = false
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.START_TAG) when (p.name) {
                "w:tbl" -> depth++
                "w:gridCol" -> if (depth == 1) attr(p, "w:w")?.toFloatOrNull()?.let { grid += it }
                "w:tr" -> if (depth == 1) { row = mutableListOf(); rowSt = mutableListOf(); gridCol = 0 }
                "w:tblHeader" -> if (depth == 1 && rows.isEmpty()) headerRow = true
                "w:tc" -> if (depth == 1) {
                    // Read the cell: its properties and paragraphs.
                    var span = 1; var fill: Int? = null; var vMerge: String? = null; var cellAlign = -1
                    val text = StringBuilder(); var bold = true; var anyText = false; var color: Int? = null
                    var d = 1
                    while (d > 0) {
                        val e2 = p.next()
                        if (e2 == XmlPullParser.END_DOCUMENT) break
                        if (e2 == XmlPullParser.START_TAG) when (p.name) {
                            "w:tc" -> d++
                            "w:gridSpan" -> span = attr(p, "w:val")?.toIntOrNull() ?: 1
                            "w:shd" -> fill = hexColor(attr(p, "w:fill"))
                            "w:vMerge" -> vMerge = attr(p, "w:val") ?: "continue"
                            "w:p" -> if (d == 1) {
                                val tmp = mutableListOf<Block>(); readParagraph(p, st, tmp, inCell = true)
                                tmp.filterIsInstance<Block.Para>().forEach { para ->
                                    if (text.isNotEmpty()) text.append('\n')
                                    text.append((para.label?.let { "$it " } ?: "") + para.text)
                                    if (para.text.isNotBlank()) { anyText = true; if (!para.runs.filter { it.text.isNotBlank() }.all { it.bold }) bold = false
                                        if (color == null) color = para.runs.firstOrNull { it.text.isNotBlank() }?.color }
                                    if (cellAlign < 0 && para.align in 1..2) cellAlign = para.align
                                }
                            }
                        } else if (e2 == XmlPullParser.END_TAG && p.name == "w:tc") d--
                    }
                    val r = row!!; val rs = rowSt!!
                    if (vMerge == "continue" && vMergeOpen.containsKey(gridCol)) {
                        val (ri, ci) = vMergeOpen[gridCol]!!
                        styles[ri][ci] = styles[ri][ci].let { it.copy(rowSpan = it.rowSpan + 1) }
                        r += ""; rs += CellStyle(hidden = true, colSpan = span)
                    } else {
                        if (vMerge == "restart") vMergeOpen[gridCol] = rows.size to r.size else vMergeOpen.remove(gridCol)
                        r += text.toString().trim(); rs += CellStyle(bold = anyText && bold, color = color, fill = fill?.takeIf { it != -1 }, align = cellAlign, colSpan = span)
                    }
                    // Placeholders keep every row aligned to the grid.
                    repeat(span - 1) { r += ""; rs += CellStyle(hidden = true) }
                    gridCol += span
                }
            } else if (ev == XmlPullParser.END_TAG) when (p.name) {
                "w:tbl" -> depth--
                "w:tr" -> if (depth == 1) { row?.let { rows += it; styles += rowSt!! }; row = null }
            }
        }
        val widths = grid.takeIf { it.isNotEmpty() }?.let { g -> val s = g.sum(); g.map { it / s } }
        return Block.Table(rows, null, styles, widths, headerRow)
    }
}
