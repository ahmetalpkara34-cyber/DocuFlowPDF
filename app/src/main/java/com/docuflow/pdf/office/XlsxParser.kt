package com.docuflow.pdf.office

import com.docuflow.pdf.office.OfficeParser.attr
import com.docuflow.pdf.office.OfficeParser.parser
import com.docuflow.pdf.office.OfficeParser.rels
import com.docuflow.pdf.office.OfficeParser.resolve
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipFile

/** Excel (.xlsx) reader: values with their number formats, fonts, fills, alignment, merged cells and column widths. */
object XlsxParser {

    private data class Font(val bold: Boolean, val italic: Boolean, val color: Int?)
    private data class Xf(val numFmt: Int, val font: Int, val fill: Int, val align: Int)

    private class Styles(val xfs: List<Xf>, val fonts: List<Font>, val fills: List<Int?>, val formats: Map<Int, String>) {
        fun format(xf: Int): String? = xfs.getOrNull(xf)?.numFmt?.let { formats[it] ?: NumFormat.builtInFormat(it) }
        fun style(xf: Int): CellStyle {
            val x = xfs.getOrNull(xf) ?: return CellStyle()
            val f = fonts.getOrNull(x.font)
            return CellStyle(bold = f?.bold == true, italic = f?.italic == true, color = f?.color, fill = fills.getOrNull(x.fill), align = x.align)
        }
    }

    // Indexed palette (first 8 entries) for legacy colour references.
    private val indexed = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF0000.toInt(), 0xFF00FF00.toInt(),
        0xFF0000FF.toInt(), 0xFFFFFF00.toInt(), 0xFFFF00FF.toInt(), 0xFF00FFFF.toInt())

    private fun color(p: XmlPullParser): Int? {
        attr(p, "rgb")?.let { v -> return v.takeLast(6).toLongOrNull(16)?.let { (0xFF000000 or it).toInt() } }
        attr(p, "indexed")?.toIntOrNull()?.let { i -> return indexed.getOrNull(if (i >= 8) i - 8 else i) }
        return null
    }

    private fun readStyles(zip: ZipFile): Styles {
        val xfs = mutableListOf<Xf>(); val fonts = mutableListOf<Font>(); val fills = mutableListOf<Int?>(); val formats = HashMap<Int, String>()
        val e = zip.getEntry("xl/styles.xml") ?: return Styles(xfs, fonts, fills, formats)
        zip.getInputStream(e).use { s ->
            val p = parser(s)
            var section = ""; var b = false; var i = false; var fc: Int? = null; var fillColor: Int? = null; var patternNone = false
            var curXf: Xf? = null
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG) when (p.name) {
                    "numFmt" -> attr(p, "numFmtId")?.toIntOrNull()?.let { formats[it] = attr(p, "formatCode") ?: "" }
                    "fonts", "fills", "cellXfs", "cellStyleXfs" -> section = p.name
                    "font" -> if (section == "fonts") { b = false; i = false; fc = null }
                    "b" -> if (section == "fonts") b = attr(p, "val") != "0"
                    "i" -> if (section == "fonts") i = attr(p, "val") != "0"
                    "color" -> if (section == "fonts") fc = color(p)
                    "fill" -> if (section == "fills") { fillColor = null; patternNone = false }
                    "patternFill" -> if (section == "fills") patternNone = attr(p, "patternType").let { it == null || it == "none" || it == "gray125" }
                    "fgColor" -> if (section == "fills" && !patternNone) fillColor = color(p)
                    "xf" -> if (section == "cellXfs") curXf = Xf(attr(p, "numFmtId")?.toIntOrNull() ?: 0, attr(p, "fontId")?.toIntOrNull() ?: 0,
                        attr(p, "fillId")?.toIntOrNull() ?: 0, -1)
                    "alignment" -> if (section == "cellXfs") curXf = curXf?.copy(align = when (attr(p, "horizontal")) {
                        "center", "centerContinuous" -> 1; "right" -> 2; "left" -> 0; else -> -1 })
                } else if (p.eventType == XmlPullParser.END_TAG) when (p.name) {
                    "font" -> if (section == "fonts") fonts += Font(b, i, fc?.takeIf { it != 0xFF000000.toInt() })
                    "fill" -> if (section == "fills") fills += fillColor?.takeIf { it != 0xFFFFFFFF.toInt() }
                    "xf" -> if (section == "cellXfs") { curXf?.let { xfs += it }; curXf = null }
                    "fonts", "fills", "cellXfs", "cellStyleXfs" -> section = ""
                }
            }
        }
        return Styles(xfs, fonts, fills, formats)
    }

    private fun sharedStrings(zip: ZipFile): List<String> {
        val shared = mutableListOf<String>()
        val e = zip.getEntry("xl/sharedStrings.xml") ?: return shared
        zip.getInputStream(e).use { s ->
            val p = parser(s); var sb: StringBuilder? = null; var inT = false; var inRph = false
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.name) { "si" -> sb = StringBuilder(); "t" -> inT = true; "rPh" -> inRph = true }
                    XmlPullParser.TEXT -> if (inT && !inRph) sb?.append(p.text)
                    XmlPullParser.END_TAG -> when (p.name) { "t" -> inT = false; "rPh" -> inRph = false; "si" -> shared += sb.toString() }
                }
            }
        }
        return shared
    }

    fun cellRef(ref: String): Pair<Int, Int> {
        var col = 0; var i = 0
        while (i < ref.length && ref[i].isLetter()) { col = col * 26 + (ref[i].uppercaseChar() - 'A' + 1); i++ }
        return (col - 1).coerceAtLeast(0) to ((ref.substring(i).toIntOrNull() ?: 1) - 1)
    }

    fun parse(f: File): OfficeDoc = ZipFile(f).use { zip ->
        val shared = sharedStrings(zip)
        val styles = readStyles(zip)
        val wbRels = rels(zip, "xl/_rels/workbook.xml.rels")
        val sheets = mutableListOf<Pair<String, String>>() // name -> path
        var date1904 = false
        zip.getInputStream(zip.getEntry("xl/workbook.xml")).use { s ->
            val p = parser(s)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG) continue
                if (p.name == "workbookPr") date1904 = attr(p, "date1904").let { it == "1" || it == "true" }
                if (p.name == "sheet" && attr(p, "state") != "hidden" && attr(p, "state") != "veryHidden") {
                    val target = wbRels[attr(p, "r:id")] ?: continue
                    sheets += (attr(p, "name") ?: "Sheet") to resolve("xl/workbook.xml", target)
                }
            }
        }
        val blocks = sheets.mapNotNull { (name, path) ->
            val e = zip.getEntry(path) ?: return@mapNotNull null
            val cells = HashMap<Long, Pair<String, CellStyle>>()
            val merges = mutableListOf<IntArray>()
            val colW = HashMap<Int, Float>()
            var maxRow = -1; var maxCol = -1
            zip.getInputStream(e).use { s ->
                val p = parser(s); var ref = ""; var type = ""; var xf = 0; var inV = false; var value = StringBuilder(); var inIs = false
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    when (p.eventType) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "col" -> {
                                val min = attr(p, "min")?.toIntOrNull() ?: continue; val max = attr(p, "max")?.toIntOrNull() ?: min
                                val w = attr(p, "width")?.toFloatOrNull() ?: continue
                                if (attr(p, "hidden") != "1") for (c in min..minOf(max, min + 200)) colW[c - 1] = w
                            }
                            "c" -> { ref = attr(p, "r") ?: ""; type = attr(p, "t") ?: ""; xf = attr(p, "s")?.toIntOrNull() ?: 0; value = StringBuilder() }
                            "is" -> inIs = true
                            "v" -> inV = true
                            "t" -> if (inIs) inV = true
                            "mergeCell" -> attr(p, "ref")?.split(':')?.takeIf { it.size == 2 }?.let { (a, b) ->
                                val (c1, r1) = cellRef(a); val (c2, r2) = cellRef(b); merges += intArrayOf(r1, c1, r2, c2) }
                        }
                        XmlPullParser.TEXT -> if (inV) value.append(p.text)
                        XmlPullParser.END_TAG -> when (p.name) {
                            "v", "t" -> inV = false
                            "is" -> inIs = false
                            "c" -> {
                                val raw = value.toString()
                                val text = when (type) {
                                    "s" -> raw.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                                    "b" -> if (raw == "1") "TRUE" else "FALSE"
                                    "str", "inlineStr", "e" -> raw
                                    else -> raw.toDoubleOrNull()?.let { d ->
                                        val fmt = styles.format(xf)
                                        val dv = if (date1904 && fmt != null && NumFormat.isDateFormat(fmt)) d + 1462 else d
                                        NumFormat.format(dv, fmt)
                                    } ?: raw
                                }
                                val (col, row) = cellRef(ref)
                                val st = styles.style(xf).let { if (it.align < 0 && type == "" && raw.toDoubleOrNull() != null) it.copy(align = 2) else it }
                                if (text.isNotEmpty() || st.fill != null) {
                                    cells[row.toLong() shl 20 or col.toLong()] = text to st
                                    if (row > maxRow) maxRow = row; if (col > maxCol) maxCol = col
                                }
                            }
                        }
                    }
                }
            }
            merges.forEach { m -> maxRow = maxOf(maxRow, m[2]); maxCol = maxOf(maxCol, m[3]) }
            if (maxRow < 0) return@mapNotNull Block.Table(emptyList(), name)
            // Trim to a sane size for viewing.
            maxRow = minOf(maxRow, 4999); maxCol = minOf(maxCol, 99)
            val rows = MutableList(maxRow + 1) { r -> MutableList(maxCol + 1) { c -> cells[r.toLong() shl 20 or c.toLong()]?.first ?: "" } }
            val sts = MutableList(maxRow + 1) { r -> MutableList(maxCol + 1) { c -> cells[r.toLong() shl 20 or c.toLong()]?.second ?: CellStyle() } }
            for (m in merges) {
                val (r1, c1, r2, c2) = m.toList()
                if (r1 > maxRow || c1 > maxCol) continue
                for (r in r1..minOf(r2, maxRow)) for (c in c1..minOf(c2, maxCol)) if (r != r1 || c != c1) sts[r][c] = sts[r][c].copy(hidden = true)
                sts[r1][c1] = sts[r1][c1].copy(colSpan = minOf(c2, maxCol) - c1 + 1, rowSpan = minOf(r2, maxRow) - r1 + 1)
            }
            val widths = (0..maxCol).map { c -> colW[c] ?: 8.43f }.let { w -> val s = w.sum(); w.map { it / s } }
            Block.Table(rows, name, sts, widths)
        }
        OfficeDoc(f.nameWithoutExtension, blocks, landscape = true)
    }
}
