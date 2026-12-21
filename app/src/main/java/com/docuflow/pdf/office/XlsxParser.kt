package com.docuflow.pdf.office

import com.docuflow.pdf.office.OfficeParser.attr
import com.docuflow.pdf.office.OfficeParser.parser
import com.docuflow.pdf.office.OfficeParser.rels
import com.docuflow.pdf.office.OfficeParser.relsPath
import com.docuflow.pdf.office.OfficeParser.resolve
import com.docuflow.pdf.t
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.max
import kotlin.math.min

/**
 * Excel (.xlsx) reader for viewing. Besides values and number formats it reads what makes a sheet look like it
 * does in Excel: theme colours and tints, fills, borders, fonts, alignment, rotated text, column widths and row
 * heights, hidden rows and columns, row and column styles, merged cells, pictures, check boxes, conditional
 * formatting, table styles and frozen panes.
 */
object XlsxParser {
    private const val EMU_PER_PX = 9525f
    private const val MAX_ROWS = 5000
    private const val MAX_COLS = 120
    private const val MAX_CELLS = 400_000

    // ------------------------------------------------------------------ colours

    /** The legacy 64-colour palette used by "indexed" colours. */
    private val palette = intArrayOf(
        0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0xFF00FF, 0x00FFFF,
        0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0xFF00FF, 0x00FFFF,
        0x800000, 0x008000, 0x000080, 0x808000, 0x800080, 0x008080, 0xC0C0C0, 0x808080,
        0x9999FF, 0x993366, 0xFFFFCC, 0xCCFFFF, 0x660066, 0xFF8080, 0x0066CC, 0xCCCCFF,
        0x000080, 0xFF00FF, 0xFFFF00, 0x00FFFF, 0x800080, 0x800000, 0x008080, 0x0000FF,
        0x00CCFF, 0xCCFFFF, 0xCCFFCC, 0xFFFF99, 0x99CCFF, 0xFF99CC, 0xCC99FF, 0xFFCC99,
        0x3366FF, 0x33CCCC, 0x99CC00, 0xFFCC00, 0xFF9900, 0xFF6600, 0x666699, 0x969696,
        0x003366, 0x339966, 0x003300, 0x333300, 0x993300, 0x993366, 0x333399, 0x333333
    ).map { (0xFF000000.toInt() or it) }.toIntArray()

    /** Office default theme, used when the file has none. Order: lt1, dk1, lt2, dk2, accent1..6, hlink, folHlink. */
    private val defaultTheme = intArrayOf(0xFFFFFF, 0x000000, 0xE7E6E6, 0x44546A, 0x4472C4, 0xED7D31, 0xA5A5A5, 0xFFC000,
        0x5B9BD5, 0x70AD47, 0x0563C1, 0x954F72).map { (0xFF000000.toInt() or it) }.toIntArray()

    private fun readTheme(zip: ZipFile): IntArray {
        val path = zip.entries().asSequence().map { it.name }.firstOrNull { it.startsWith("xl/theme/") && it.endsWith(".xml") } ?: return defaultTheme
        val found = ArrayList<Int>() // file order: dk1, lt1, dk2, lt2, accent1..6, hlink, folHlink
        runCatching {
            zip.getInputStream(zip.getEntry(path)).use { s ->
                val p = parser(s); var inScheme = false
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    if (p.eventType == XmlPullParser.START_TAG) when (p.name) {
                        "a:clrScheme" -> inScheme = true
                        "a:srgbClr" -> if (inScheme) attr(p, "val")?.let { OfficeParser.hexColor(it) }?.let { found += it }
                        "a:sysClr" -> if (inScheme) (OfficeParser.hexColor(attr(p, "lastClr")) ?: if (attr(p, "val") == "window") -1 else 0xFF000000.toInt()).let { found += it }
                    } else if (p.eventType == XmlPullParser.END_TAG && p.name == "a:clrScheme") break
                }
            }
        }
        if (found.size < 10) return defaultTheme
        val f = found
        return IntArray(12) { i -> when (i) { 0 -> f[1]; 1 -> f[0]; 2 -> f[3]; 3 -> f[2]; else -> f.getOrElse(i) { defaultTheme[i] } } }
    }

    /** Excel's tint: lighter (tint > 0) or darker (tint < 0) in HSL lightness. */
    internal fun tint(argb: Int, tint: Double): Int {
        if (tint == 0.0) return argb
        val r = (argb shr 16 and 255) / 255.0; val g = (argb shr 8 and 255) / 255.0; val b = (argb and 255) / 255.0
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        var l = (mx + mn) / 2; var h = 0.0; var s = 0.0
        if (mx != mn) {
            val d = mx - mn
            s = if (l > .5) d / (2 - mx - mn) else d / (mx + mn)
            h = when (mx) { r -> (g - b) / d + (if (g < b) 6 else 0); g -> (b - r) / d + 2; else -> (r - g) / d + 4 } / 6
        }
        l = if (tint < 0) l * (1 + tint) else l * (1 - tint) + tint
        fun hue(p: Double, q: Double, t0: Double): Double {
            var t = t0; if (t < 0) t += 1.0; if (t > 1) t -= 1.0
            return when { t < 1.0 / 6 -> p + (q - p) * 6 * t; t < .5 -> q; t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6; else -> p }
        }
        val (rr, gg, bb) = if (s == 0.0) Triple(l, l, l) else {
            val q = if (l < .5) l * (1 + s) else l + s - l * s; val p = 2 * l - q
            Triple(hue(p, q, h + 1.0 / 3), hue(p, q, h), hue(p, q, h - 1.0 / 3))
        }
        fun c(v: Double) = (v * 255).toInt().coerceIn(0, 255)
        return (0xFF000000.toInt()) or (c(rr) shl 16) or (c(gg) shl 8) or c(bb)
    }

    private class Ctx(val theme: IntArray)

    /** Reads a colour element (rgb, theme + tint, indexed). null = automatic. */
    private fun color(p: XmlPullParser, ctx: Ctx): Int? {
        val base = attr(p, "rgb")?.let { v -> v.takeLast(6).toLongOrNull(16)?.let { (0xFF000000 or it).toInt() } }
            ?: attr(p, "theme")?.toIntOrNull()?.let { ctx.theme.getOrNull(it) }
            ?: attr(p, "indexed")?.toIntOrNull()?.let { palette.getOrNull(it) }
            ?: return null
        return tint(base, attr(p, "tint")?.toDoubleOrNull() ?: 0.0)
    }

    // ------------------------------------------------------------------ styles

    private data class Font(val bold: Boolean, val italic: Boolean, val underline: Boolean, val strike: Boolean, val color: Int?, val size: Float?)
    private data class Xf(val numFmt: Int, val font: Int, val fill: Int, val border: Int,
                          val h: Int = -1, val v: Int = 2, val wrap: Boolean = false, val rot: Int = 0, val indent: Int = 0)
    private class Dxf(var fill: Int? = null, var color: Int? = null, var bold: Boolean? = null, var italic: Boolean? = null)

    private class Styles(val xfs: List<Xf>, val fonts: List<Font>, val fills: List<Int?>, val borders: List<List<String?>?>,
                         val formats: Map<Int, String>, val dxfs: List<Dxf>) {
        private val cache = HashMap<Int, CellStyle>()
        val defaultSize: Float get() = fonts.firstOrNull()?.size ?: 11f
        fun format(xf: Int): String? = xfs.getOrNull(xf)?.numFmt?.let { formats[it] ?: NumFormat.builtInFormat(it) }
        fun style(xf: Int): CellStyle = cache.getOrPut(xf) {
            val x = xfs.getOrNull(xf) ?: return@getOrPut CellStyle()
            val f = fonts.getOrNull(x.font)
            CellStyle(bold = f?.bold == true, italic = f?.italic == true, color = f?.color?.takeIf { it != 0xFF000000.toInt() },
                fill = fills.getOrNull(x.fill), align = x.h, underline = f?.underline == true, strike = f?.strike == true,
                sizePt = f?.size?.takeIf { it != defaultSize }, vAlign = x.v, wrap = x.wrap, rotation = x.rot,
                borders = borders.getOrNull(x.border), indent = x.indent)
        }
    }

    private fun borderCss(style: String, color: Int?): String? {
        val c = color?.let { String.format("#%06X", it and 0xFFFFFF) } ?: "#000"
        return when (style) {
            "thin", "hair" -> "1px solid $c"
            "medium" -> "2px solid $c"
            "thick" -> "3px solid $c"
            "double" -> "3px double $c"
            "dotted" -> "1px dotted $c"
            "dashed", "dashDot", "dashDotDot" -> "1px dashed $c"
            "mediumDashed", "mediumDashDot", "mediumDashDotDot", "slantDashDot" -> "2px dashed $c"
            else -> null
        }
    }

    private fun readStyles(zip: ZipFile, ctx: Ctx): Styles {
        val xfs = mutableListOf<Xf>(); val fonts = mutableListOf<Font>(); val fills = mutableListOf<Int?>()
        val borders = mutableListOf<List<String?>?>(); val formats = HashMap<Int, String>(); val dxfs = mutableListOf<Dxf>()
        val e = zip.getEntry("xl/styles.xml") ?: return Styles(xfs, fonts, fills, borders, formats, dxfs)
        zip.getInputStream(e).use { s ->
            val p = parser(s)
            var section = ""
            // font
            var b = false; var i = false; var u = false; var st = false; var fc: Int? = null; var sz: Float? = null
            // fill
            var pattern: String? = null; var fg: Int? = null; var bg: Int? = null; var grad: Int? = null
            // border
            val sides = arrayOfNulls<String>(4); var side = -1; var sideStyle: String? = null; var sideColor: Int? = null
            var curXf: Xf? = null
            var dxf: Dxf? = null; var dxfPart = ""
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG) {
                    when (p.name) {
                        "numFmt" -> attr(p, "numFmtId")?.toIntOrNull()?.let { formats[it] = attr(p, "formatCode") ?: "" }
                        "fonts", "fills", "borders", "cellXfs", "cellStyleXfs", "dxfs", "cellStyles", "colors", "tableStyles" -> section = p.name
                        "dxf" -> if (section == "dxfs") dxf = Dxf()
                    }
                    if (section == "dxfs" && dxf != null) when (p.name) {
                        "font", "fill", "border" -> dxfPart = p.name
                        "b" -> if (dxfPart == "font") dxf.bold = attr(p, "val") != "0"
                        "i" -> if (dxfPart == "font") dxf.italic = attr(p, "val") != "0"
                        "color" -> if (dxfPart == "font") dxf.color = color(p, ctx)
                        "bgColor" -> if (dxfPart == "fill") color(p, ctx)?.let { dxf.fill = it }
                        "fgColor" -> if (dxfPart == "fill" && dxf.fill == null) dxf.fill = color(p, ctx)
                    }
                    if (section == "fonts") when (p.name) {
                        "font" -> { b = false; i = false; u = false; st = false; fc = null; sz = null }
                        "b" -> b = attr(p, "val") != "0" && attr(p, "val") != "false"
                        "i" -> i = attr(p, "val") != "0" && attr(p, "val") != "false"
                        "u" -> u = attr(p, "val") != "none"
                        "strike" -> st = attr(p, "val") != "0"
                        "sz" -> sz = attr(p, "val")?.toFloatOrNull()
                        "color" -> fc = color(p, ctx)
                    }
                    if (section == "fills") when (p.name) {
                        "fill" -> { pattern = null; fg = null; bg = null; grad = null }
                        "patternFill" -> pattern = attr(p, "patternType") ?: "none"
                        "fgColor" -> fg = color(p, ctx)
                        "bgColor" -> bg = color(p, ctx)
                        "color" -> if (grad == null) grad = color(p, ctx) // first gradient stop
                    }
                    if (section == "borders") when (p.name) {
                        "border" -> sides.fill(null)
                        "top", "right", "bottom", "left", "start", "end" -> {
                            side = when (p.name) { "top" -> 0; "right", "end" -> 1; "bottom" -> 2; else -> 3 }
                            sideStyle = attr(p, "style"); sideColor = null
                        }
                        "color" -> if (side >= 0) sideColor = color(p, ctx)
                    }
                    if (section == "cellXfs") when (p.name) {
                        "xf" -> curXf = Xf(attr(p, "numFmtId")?.toIntOrNull() ?: 0, attr(p, "fontId")?.toIntOrNull() ?: 0,
                            attr(p, "fillId")?.toIntOrNull() ?: 0, attr(p, "borderId")?.toIntOrNull() ?: 0)
                        "alignment" -> curXf = curXf?.copy(
                            h = when (attr(p, "horizontal")) { "center", "centerContinuous" -> 1; "right" -> 2; "left", "fill", "justify", "distributed" -> 0; else -> -1 },
                            v = when (attr(p, "vertical")) { "top" -> 0; "center", "justify", "distributed" -> 1; else -> 2 },
                            wrap = attr(p, "wrapText").let { it == "1" || it == "true" },
                            rot = attr(p, "textRotation")?.toIntOrNull() ?: 0,
                            indent = attr(p, "indent")?.toIntOrNull() ?: 0)
                    }
                } else if (p.eventType == XmlPullParser.END_TAG) {
                    when (p.name) {
                        "font" -> if (section == "fonts") fonts += Font(b, i, u, st, fc, sz) else if (section == "dxfs") dxfPart = ""
                        "fill" -> if (section == "fills") fills += when (pattern) {
                            null -> grad
                            "none" -> null
                            "solid" -> fg ?: bg
                            "gray125", "gray0625" -> null
                            else -> fg
                        }?.takeIf { it != -1 } else if (section == "dxfs") dxfPart = ""
                        "top", "right", "bottom", "left", "start", "end" -> if (section == "borders" && side >= 0) {
                            sideStyle?.let { sides[side] = borderCss(it, sideColor) }; side = -1
                        }
                        "border" -> if (section == "borders") borders += if (sides.all { it == null }) null else sides.toList() else if (section == "dxfs") dxfPart = ""
                        "xf" -> if (section == "cellXfs") { curXf?.let { xfs += it }; curXf = null }
                        "dxf" -> if (section == "dxfs") { dxf?.let { dxfs += it }; dxf = null }
                        "fonts", "fills", "borders", "cellXfs", "cellStyleXfs", "dxfs", "cellStyles", "colors", "tableStyles" -> section = ""
                    }
                }
            }
        }
        return Styles(xfs, fonts, fills, borders, formats, dxfs)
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
        while (i < ref.length && (ref[i].isLetter() || ref[i] == '$')) { if (ref[i] != '$') col = col * 26 + (ref[i].uppercaseChar() - 'A' + 1); i++ }
        return (col - 1).coerceAtLeast(0) to ((ref.substring(i).toIntOrNull() ?: 1) - 1)
    }

    fun colName(c: Int): String {
        var n = c + 1; val sb = StringBuilder()
        while (n > 0) { val r = (n - 1) % 26; sb.insert(0, 'A' + r); n = (n - 1) / 26 }
        return sb.toString()
    }

    // ------------------------------------------------------------------ sheet

    private class Cell(val text: String, val xf: Int, val num: Double?)
    private class ColInfo(val min: Int, val max: Int, val width: Float?, val hidden: Boolean, val style: Int?)
    private class Anchor(var col: Int = 0, var colOff: Long = 0, var row: Int = 0, var rowOff: Long = 0)
    private class Control(val rid: String, val shapeId: String?, val from: Anchor, val to: Anchor)
    private class CfRule(val ranges: List<IntArray>, val type: String, val op: String?, val dxf: Int?, val text: String?,
                         val formulas: List<String>, val colors: List<Int>, val priority: Int)

    @Synchronized fun parse(f: File): OfficeDoc = ZipFile(f).use { zip ->
        mediaCache.clear()
        val ctx = Ctx(readTheme(zip))
        val shared = sharedStrings(zip)
        val styles = readStyles(zip, ctx)
        val wbRels = rels(zip, "xl/_rels/workbook.xml.rels")
        val sheets = mutableListOf<Pair<String, String>>() // name -> path
        var hiddenSheets = 0
        var date1904 = false
        zip.getInputStream(zip.getEntry("xl/workbook.xml")).use { s ->
            val p = parser(s)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG) continue
                if (p.name == "workbookPr") date1904 = attr(p, "date1904").let { it == "1" || it == "true" }
                if (p.name == "sheet") {
                    if (attr(p, "state") == "hidden" || attr(p, "state") == "veryHidden") { hiddenSheets++; continue }
                    val target = wbRels[attr(p, "r:id")] ?: continue
                    sheets += (attr(p, "name") ?: "Sheet") to resolve("xl/workbook.xml", target)
                }
            }
        }
        val blocks = sheets.mapNotNull { (name, path) ->
            runCatching { readSheet(zip, path, name, shared, styles, ctx, date1904) }.getOrElse { e -> android.util.Log.w("XlsxParser", "sheet $name", e); Block.Table(emptyList(), name) }
        }
        val note = if (hiddenSheets > 0) t("$hiddenSheets hidden sheet(s) in this workbook are not shown.",
            "Bu çalışma kitabındaki $hiddenSheets gizli sayfa gösterilmiyor.") else null
        OfficeDoc(f.nameWithoutExtension, blocks, landscape = true, note = note)
    }

    private fun readSheet(zip: ZipFile, path: String, name: String, shared: List<String>, styles: Styles, ctx: Ctx, date1904: Boolean): Block.Table {
        val e = zip.getEntry(path) ?: return Block.Table(emptyList(), name)
        val cells = HashMap<Long, Cell>()
        val merges = mutableListOf<IntArray>()
        val cols = mutableListOf<ColInfo>()
        val rowHt = HashMap<Int, Float>(); val rowHidden = HashSet<Int>(); val rowStyle = HashMap<Int, Int>()
        val cfRules = mutableListOf<CfRule>()
        val controls = mutableListOf<Control>()
        val tableRids = mutableListOf<String>()
        var drawingRid: String? = null; var vmlRid: String? = null
        var defaultRowPt = 15f; var defaultColW = 8.43f
        var grid = true; var frozenCols = 0; var frozenRows = 0
        var maxRow = -1; var maxCol = -1

        zip.getInputStream(e).use { s ->
            val p = parser(s)
            var ref = ""; var type = ""; var xf = -1; var inV = false; var value = StringBuilder(); var inIs = false
            var curRow = -1
            // conditional formatting
            var cfRanges: List<IntArray> = emptyList()
            var cfType = ""; var cfOp: String? = null; var cfDxf: Int? = null; var cfText: String? = null; var cfPriority = 0
            val cfFormulas = mutableListOf<String>(); val cfColors = mutableListOf<Int>(); var inCf = false; var inFormula = false; val formula = StringBuilder()
            // controls
            var ctlRid: String? = null; var ctlShape: String? = null; var from: Anchor? = null; var to: Anchor? = null; var anchorPart: Anchor? = null
            var anchorField = ""; val anchorText = StringBuilder()
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.name) {
                        "sheetView" -> grid = attr(p, "showGridLines") != "0"
                        "pane" -> if (attr(p, "state") == "frozen" || attr(p, "state") == "frozenSplit") {
                            frozenCols = attr(p, "xSplit")?.toDoubleOrNull()?.toInt() ?: 0; frozenRows = attr(p, "ySplit")?.toDoubleOrNull()?.toInt() ?: 0
                        }
                        "sheetFormatPr" -> {
                            attr(p, "defaultRowHeight")?.toFloatOrNull()?.let { defaultRowPt = it }
                            (attr(p, "defaultColWidth")?.toFloatOrNull() ?: attr(p, "baseColWidth")?.toFloatOrNull()?.let { it + 0.71f })?.let { defaultColW = it }
                        }
                        "col" -> {
                            val mn = attr(p, "min")?.toIntOrNull(); val mx = attr(p, "max")?.toIntOrNull()
                            if (mn != null) cols += ColInfo(mn - 1, (mx ?: mn) - 1, attr(p, "width")?.toFloatOrNull(),
                                attr(p, "hidden") == "1" || attr(p, "hidden") == "true", attr(p, "style")?.toIntOrNull())
                        }
                        "row" -> {
                            curRow = (attr(p, "r")?.toIntOrNull() ?: (curRow + 2)) - 1
                            if (attr(p, "customHeight") == "1" || attr(p, "ht") != null) attr(p, "ht")?.toFloatOrNull()?.let { rowHt[curRow] = it }
                            if (attr(p, "hidden") == "1" || attr(p, "hidden") == "true") rowHidden += curRow
                            if (attr(p, "customFormat") == "1") attr(p, "s")?.toIntOrNull()?.let { rowStyle[curRow] = it }
                        }
                        "c" -> { ref = attr(p, "r") ?: ""; type = attr(p, "t") ?: ""; xf = attr(p, "s")?.toIntOrNull() ?: -1; value = StringBuilder() }
                        "is" -> inIs = true
                        "v" -> inV = true
                        "t" -> if (inIs) inV = true
                        "mergeCell" -> attr(p, "ref")?.split(':')?.takeIf { it.size == 2 }?.let { (a, b) ->
                            val (c1, r1) = cellRef(a); val (c2, r2) = cellRef(b); merges += intArrayOf(r1, c1, r2, c2) }
                        "conditionalFormatting" -> cfRanges = ranges(attr(p, "sqref"))
                        "cfRule" -> {
                            inCf = true; cfType = attr(p, "type") ?: ""; cfOp = attr(p, "operator"); cfDxf = attr(p, "dxfId")?.toIntOrNull()
                            cfText = attr(p, "text"); cfPriority = attr(p, "priority")?.toIntOrNull() ?: 0; cfFormulas.clear(); cfColors.clear()
                        }
                        "formula" -> if (inCf) { inFormula = true; formula.setLength(0) }
                        "color" -> if (inCf) color(p, ctx)?.let { cfColors += it }
                        "drawing" -> drawingRid = attr(p, "r:id")
                        "legacyDrawing" -> vmlRid = attr(p, "r:id")
                        "tablePart" -> attr(p, "r:id")?.let { tableRids += it }
                        "control" -> { ctlRid = attr(p, "r:id"); ctlShape = attr(p, "shapeId"); from = null; to = null }
                        "from" -> if (ctlRid != null) { from = Anchor(); anchorPart = from }
                        "to" -> if (ctlRid != null) { to = Anchor(); anchorPart = to }
                        "xdr:col", "xdr:colOff", "xdr:row", "xdr:rowOff" -> if (anchorPart != null) { anchorField = p.name; anchorText.setLength(0) }
                    }
                    XmlPullParser.TEXT -> {
                        if (inV) value.append(p.text)
                        if (inFormula) formula.append(p.text)
                        if (anchorField.isNotEmpty()) anchorText.append(p.text)
                    }
                    XmlPullParser.END_TAG -> when (p.name) {
                        "v", "t" -> inV = false
                        "is" -> inIs = false
                        "formula" -> if (inFormula) { inFormula = false; cfFormulas += formula.toString() }
                        "cfRule" -> {
                            inCf = false
                            cfRules += CfRule(cfRanges, cfType, cfOp, cfDxf, cfText, cfFormulas.toList(), cfColors.toList(), cfPriority)
                        }
                        "xdr:col", "xdr:colOff", "xdr:row", "xdr:rowOff" -> anchorPart?.let { a ->
                            val v = anchorText.toString().trim().toLongOrNull() ?: 0
                            when (anchorField) { "xdr:col" -> a.col = v.toInt(); "xdr:colOff" -> a.colOff = v; "xdr:row" -> a.row = v.toInt(); "xdr:rowOff" -> a.rowOff = v }
                            anchorField = ""
                        }
                        "from", "to" -> anchorPart = null
                        "control" -> {
                            val r = ctlRid; val a = from; val b = to
                            if (r != null && a != null && b != null) controls += Control(r, ctlShape, a, b)
                            ctlRid = null
                        }
                        "c" -> {
                            val raw = value.toString()
                            var num: Double? = null
                            val text = when (type) {
                                "s" -> raw.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                                "b" -> if (raw == "1") "TRUE" else "FALSE"
                                "str", "inlineStr", "e" -> raw
                                "d" -> raw.substringBefore('T')
                                else -> raw.toDoubleOrNull()?.let { d ->
                                    num = d
                                    val fmt = styles.format(maxOf(xf, 0))
                                    val dv = if (date1904 && fmt != null && NumFormat.isDateFormat(fmt)) d + 1462 else d
                                    NumFormat.format(dv, fmt)
                                } ?: raw
                            }
                            val (col, row) = cellRef(ref)
                            if (row < MAX_ROWS && col < MAX_COLS) {
                                cells[row.toLong() shl 20 or col.toLong()] = Cell(text, xf, num)
                                val styled = xf >= 0 && styles.style(xf).let { it.fill != null || it.borders != null }
                                if (text.isNotEmpty() || styled) { if (row > maxRow) maxRow = row; if (col > maxCol) maxCol = col }
                            }
                        }
                    }
                }
            }
        }

        val sheetRels = OfficeParser.relsTyped(zip, relsPath(path))
        // Pictures and check boxes can sit outside the cells that hold data: grow the grid to show them.
        val pictures = drawingRid?.let { rid -> sheetRels[rid]?.first?.let { readDrawing(zip, resolve(path, it)) } }.orEmpty()
        pictures.forEach { maxRow = max(maxRow, min(it.to.row, MAX_ROWS - 1)); maxCol = max(maxCol, min(it.to.col, MAX_COLS - 1)) }
        controls.forEach { maxRow = max(maxRow, min(it.from.row, MAX_ROWS - 1)); maxCol = max(maxCol, min(it.from.col, MAX_COLS - 1)) }
        merges.forEach { m -> if (m[0] < MAX_ROWS && m[1] < MAX_COLS) { maxRow = max(maxRow, min(m[2], MAX_ROWS - 1)); maxCol = max(maxCol, min(m[3], MAX_COLS - 1)) } }
        if (maxRow < 0) return Block.Table(emptyList(), name)
        if ((maxRow + 1L) * (maxCol + 1) > MAX_CELLS) maxRow = (MAX_CELLS / (maxCol + 1)) - 1

        fun colInfo(c: Int) = cols.lastOrNull { c in it.min..it.max }
        val visCols = (0..maxCol).filter { colInfo(it)?.hidden != true }
        val visRows = (0..maxRow).filter { it !in rowHidden }
        if (visCols.isEmpty() || visRows.isEmpty()) return Block.Table(emptyList(), name)
        val colIdx = HashMap<Int, Int>().apply { visCols.forEachIndexed { i, c -> put(c, i) } }
        val rowIdx = HashMap<Int, Int>().apply { visRows.forEachIndexed { i, r -> put(r, i) } }

        fun widthPx(c: Int): Int = colInfo(c)?.width.let { w -> if (w == null) (defaultColW * 7 + 5).toInt() else if (w <= 0f) 0 else (w * 7 + 5).toInt() }
        fun heightPx(r: Int): Int = ((rowHt[r] ?: defaultRowPt) * 4f / 3f).toInt().coerceAtLeast(1)
        val colPx = (0..maxCol).map { if (colInfo(it)?.hidden == true) 0 else widthPx(it) }
        val rowPx = (0..maxRow).map { if (it in rowHidden) 0 else heightPx(it) }
        val colX = IntArray(maxCol + 2).also { for (c in 0..maxCol) it[c + 1] = it[c] + colPx[c] }
        val rowY = IntArray(maxRow + 2).also { for (r in 0..maxRow) it[r + 1] = it[r] + rowPx[r] }
        fun x(a: Anchor) = (if (a.col <= maxCol) colX[a.col] else colX[maxCol + 1]) + (if (a.col <= maxCol) min((a.colOff / EMU_PER_PX).toInt(), colPx[a.col]) else 0)
        fun y(a: Anchor) = (if (a.row <= maxRow) rowY[a.row] else rowY[maxRow + 1]) + (if (a.row <= maxRow) min((a.rowOff / EMU_PER_PX).toInt(), rowPx[a.row]) else 0)

        // Text and style of every visible cell. Empty cells take the row style, else the column style.
        val numbers = HashMap<Long, Double>()
        val rows = visRows.map { r -> visCols.map { c -> cells[r.toLong() shl 20 or c.toLong()]?.text ?: "" }.toMutableList() }.toMutableList()
        val sts = visRows.map { r ->
            visCols.map { c ->
                val cell = cells[r.toLong() shl 20 or c.toLong()]
                cell?.num?.let { numbers[r.toLong() shl 20 or c.toLong()] = it }
                val xf = cell?.xf?.takeIf { it >= 0 } ?: rowStyle[r] ?: colInfo(c)?.style ?: 0
                var st = styles.style(xf)
                if (st.align < 0 && cell?.num != null) st = st.copy(align = 2)
                else if (st.align < 0 && (cell?.text == "TRUE" || cell?.text == "FALSE")) st = st.copy(align = 1)
                st
            }.toMutableList()
        }.toMutableList()

        // Table styles (Excel "Format as Table"): header row and banded rows where the cells have no fill of their own.
        for (rid in tableRids) runCatching {
            val tp = sheetRels[rid]?.first?.let { resolve(path, it) } ?: return@runCatching
            applyTableStyle(zip, tp, ctx) { r, c, fill, bold, white ->
                val ri = rowIdx[r] ?: return@applyTableStyle; val ci = colIdx[c] ?: return@applyTableStyle
                val cur = sts[ri][ci]
                if (cur.fill == null) sts[ri][ci] = cur.copy(fill = fill, bold = cur.bold || bold, color = if (white) 0xFFFFFFFF.toInt() else cur.color)
                else if (bold) sts[ri][ci] = cur.copy(bold = true)
            }
        }

        // Conditional formatting (value rules and colour scales; formulas that need calculating are skipped).
        for (rule in cfRules.sortedByDescending { it.priority }) runCatching {
            applyRule(rule, styles, numbers, { r, c -> cells[r.toLong() shl 20 or c.toLong()]?.text ?: "" }) { r, c, fill, fcolor, bold ->
                val ri = rowIdx[r] ?: return@applyRule; val ci = colIdx[c] ?: return@applyRule
                val cur = sts[ri][ci]
                sts[ri][ci] = cur.copy(fill = fill ?: cur.fill, color = fcolor ?: cur.color, bold = bold ?: cur.bold)
            }
        }

        // Merged cells, counted in visible rows and columns.
        for (m in merges) {
            val (r1, c1, r2, c2) = m.toList()
            if (r1 > maxRow || c1 > maxCol) continue
            val vr = visRows.filter { it in r1..min(r2, maxRow) }; val vc = visCols.filter { it in c1..min(c2, maxCol) }
            if (vr.isEmpty() || vc.isEmpty()) continue
            val top = rowIdx[vr.first()]!!; val left = colIdx[vc.first()]!!
            // The merged area shows the top-left cell's content, whichever visible cell it lands on.
            if (rows[top][left].isEmpty()) cells[r1.toLong() shl 20 or c1.toLong()]?.let { rows[top][left] = it.text; sts[top][left] = styles.style(maxOf(it.xf, 0)) }
            for (r in vr) for (c in vc) { val ri = rowIdx[r]!!; val ci = colIdx[c]!!; if (ri != top || ci != left) sts[ri][ci] = sts[ri][ci].copy(hidden = true) }
            sts[top][left] = sts[top][left].copy(colSpan = vc.size, rowSpan = vr.size)
        }

        // Check boxes (form controls): shown where they are drawn, with their label and state.
        val labels = vmlRid?.let { rid -> sheetRels[rid]?.first?.let { readVmlLabels(zip, resolve(path, it)) } }.orEmpty()
        val overlays = ArrayList<SheetOverlay>()
        for (c in controls) runCatching {
            val target = sheetRels[c.rid]?.first ?: return@runCatching
            val (kind, checked) = readControl(zip, resolve(path, target)) ?: return@runCatching
            val label = c.shapeId?.let { labels["_x0000_s$it"] } ?: ""
            val mark = when (kind) {
                "CheckBox" -> if (checked) "☑" else "☐"
                "Radio" -> if (checked) "◉" else "○"
                else -> ""
            }
            val x0 = x(c.from); val y0 = y(c.from)
            overlays += SheetOverlay(x0, y0, max(x(c.to) - x0, 16), max(y(c.to) - y0, 16), null, "$mark ${label.trim()}".trim())
        }
        for (pic in pictures) {
            val x0 = x(pic.from) ; val y0 = y(pic.from)
            val w = if (pic.extW > 0) pic.extW else x(pic.to) - x0
            val h = if (pic.extH > 0) pic.extH else y(pic.to) - y0
            if (w > 2 && h > 2) overlays += SheetOverlay(x0 + pic.dx, y0 + pic.dy, w, h, pic.bytes, null)
        }

        val visFrozenCols = visCols.count { it < frozenCols }; val visFrozenRows = visRows.count { it < frozenRows }
        val total = visCols.sumOf { colPx[it] }.toFloat().coerceAtLeast(1f)
        val layout = SheetLayout(
            colPx = visCols.map { colPx[it] }, rowPx = visRows.map { rowPx[it] },
            colNames = visCols.map { colName(it) }, rowNums = visRows.map { it + 1 },
            overlays = overlays, frozenRows = visFrozenRows, frozenCols = visFrozenCols, gridLines = grid,
            defaultSizePt = styles.defaultSize
        )
        return Block.Table(rows, name, sts, visCols.map { colPx[it] / total }, sheet = layout)
    }

    private fun ranges(sqref: String?): List<IntArray> = sqref.orEmpty().split(' ').filter { it.isNotBlank() }.map { r ->
        val parts = r.split(':')
        val (c1, r1) = cellRef(parts[0]); val (c2, r2) = cellRef(parts.getOrElse(1) { parts[0] })
        intArrayOf(r1, c1, min(r2, MAX_ROWS - 1), min(c2, MAX_COLS - 1))
    }

    private fun literal(f: String): Any? {
        val s = f.trim()
        if (s.length >= 2 && s.startsWith("\"") && s.endsWith("\"")) return s.substring(1, s.length - 1).replace("\"\"", "\"")
        return s.toDoubleOrNull()
    }

    private fun applyRule(rule: CfRule, styles: Styles, numbers: Map<Long, Double>, text: (Int, Int) -> String,
                          set: (Int, Int, Int?, Int?, Boolean?) -> Unit) {
        val dxf = rule.dxf?.let { styles.dxfs.getOrNull(it) }
        val cellsIn = sequence { for (rg in rule.ranges) for (r in rg[0]..rg[2]) for (c in rg[1]..rg[3]) yield(r to c) }
        if (rule.type == "colorScale" && rule.colors.size >= 2) {
            val vals = cellsIn.mapNotNull { (r, c) -> numbers[r.toLong() shl 20 or c.toLong()]?.let { Triple(r, c, it) } }.toList()
            if (vals.isEmpty()) return
            val lo = vals.minOf { it.third }; val hi = vals.maxOf { it.third }
            for ((r, c, v) in vals) {
                val k = if (hi == lo) .5 else (v - lo) / (hi - lo)
                val color = if (rule.colors.size >= 3) {
                    if (k < .5) mix(rule.colors[0], rule.colors[1], k * 2) else mix(rule.colors[1], rule.colors[2], (k - .5) * 2)
                } else mix(rule.colors[0], rule.colors[1], k)
                set(r, c, color, null, null)
            }
            return
        }
        if (dxf == null) return
        for ((r, c) in cellsIn) {
            val key = r.toLong() shl 20 or c.toLong()
            val num = numbers[key]; val txt = text(r, c)
            val match = when (rule.type) {
                "cellIs" -> {
                    val a = rule.formulas.getOrNull(0)?.let(::literal); val b = rule.formulas.getOrNull(1)?.let(::literal)
                    fun cmp(x: Any?): Int? = when {
                        x is Double && num != null -> num.compareTo(x)
                        x is String -> txt.compareTo(x, ignoreCase = true)
                        else -> null
                    }
                    val ca = cmp(a)
                    if (ca == null) false else when (rule.op) {
                        "equal" -> ca == 0; "notEqual" -> ca != 0
                        "greaterThan" -> ca > 0; "lessThan" -> ca < 0
                        "greaterThanOrEqual" -> ca >= 0; "lessThanOrEqual" -> ca <= 0
                        "between" -> { val cb = cmp(b); cb != null && ca >= 0 && cb <= 0 }
                        "notBetween" -> { val cb = cmp(b); cb != null && (ca < 0 || cb > 0) }
                        else -> false
                    }
                }
                "containsText" -> rule.text != null && txt.contains(rule.text, true)
                "notContainsText" -> rule.text != null && !txt.contains(rule.text, true)
                "beginsWith" -> rule.text != null && txt.startsWith(rule.text, true)
                "endsWith" -> rule.text != null && txt.endsWith(rule.text, true)
                "containsBlanks" -> txt.isBlank()
                "notContainsBlanks" -> txt.isNotBlank()
                else -> false // formulas ("expression"), top 10, duplicates… need calculation
            }
            if (match) set(r, c, dxf.fill, dxf.color, dxf.bold)
        }
    }

    private fun mix(a: Int, b: Int, k0: Double): Int {
        val k = k0.coerceIn(0.0, 1.0)
        fun ch(s: Int) = (((a shr s) and 255) * (1 - k) + ((b shr s) and 255) * k).toInt()
        return (0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun applyTableStyle(zip: ZipFile, path: String, ctx: Ctx, set: (Int, Int, Int, Boolean, Boolean) -> Unit) {
        var ref: String? = null; var headerRows = 1; var styleName = "TableStyleMedium2"; var stripes = true
        zip.getInputStream(zip.getEntry(path) ?: return).use { s ->
            val p = parser(s)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType != XmlPullParser.START_TAG) continue
                when (p.name) {
                    "table" -> { ref = attr(p, "ref"); headerRows = attr(p, "headerRowCount")?.toIntOrNull() ?: 1 }
                    "tableStyleInfo" -> { styleName = attr(p, "name") ?: return; stripes = attr(p, "showRowStripes") != "0" }
                }
            }
        }
        val rg = ranges(ref).firstOrNull() ?: return
        val m = Regex("TableStyle(Light|Medium|Dark)(\\d+)").find(styleName) ?: return
        val kind = m.groupValues[1]; val n = m.groupValues[2].toInt()
        val k = (n - 1) % 7
        val accent = if (k == 0) 0xFF808080.toInt() else ctx.theme[3 + k]
        for (r in rg[0]..rg[2]) for (c in rg[1]..rg[3]) {
            val i = r - rg[0]
            when {
                i < headerRows -> when (kind) {
                    "Light" -> set(r, c, tint(accent, .8), true, false)
                    else -> set(r, c, if (kind == "Dark") tint(accent, -.25) else accent, true, true)
                }
                stripes && (i - headerRows) % 2 == 0 -> set(r, c, tint(accent, if (kind == "Dark") .4 else .8), false, false)
            }
        }
    }

    private fun readControl(zip: ZipFile, path: String): Pair<String, Boolean>? {
        zip.getInputStream(zip.getEntry(path) ?: return null).use { s ->
            val p = parser(s)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG && p.name == "formControlPr")
                    return (attr(p, "objectType") ?: "") to (attr(p, "checked").let { it == "Checked" || it == "Mixed" })
            }
        }
        return null
    }

    /** Labels of form controls, from the legacy VML drawing: shape id -> text. */
    private fun readVmlLabels(zip: ZipFile, path: String): Map<String, String> {
        val entry = zip.getEntry(path) ?: return emptyMap()
        val xml = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
        val out = HashMap<String, String>()
        Regex("<v:shape\\s[^>]*?id=\"([^\"]+)\"[\\s\\S]*?</v:shape>").findAll(xml).forEach { m ->
            val box = Regex("<v:textbox[\\s\\S]*?</v:textbox>").find(m.value)?.value ?: return@forEach
            val text = box.replace(Regex("<br\\s*/?>"), " ").replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replace("&#160;", " ").replace(Regex("\\s+"), " ").trim()
            if (text.isNotEmpty()) out[m.groupValues[1]] = text
        }
        return out
    }

    private class Picture(val from: Anchor, val to: Anchor, val extW: Int, val extH: Int, val dx: Int, val dy: Int, val bytes: ByteArray)

    /** Pictures of a drawing part, anchored to cells. Group members are placed inside their group's box. */
    private fun readDrawing(zip: ZipFile, path: String): List<Picture> {
        val entry = zip.getEntry(path) ?: return emptyList()
        val rels = rels(zip, relsPath(path))
        val out = ArrayList<Picture>()
        zip.getInputStream(entry).use { s ->
            val p = parser(s)
            var from: Anchor? = null; var to: Anchor? = null; var part: Anchor? = null; var field = ""; val text = StringBuilder()
            var extW = 0; var extH = 0
            var depthGroup = 0; var inPic = false
            // group transform: off/ext of the group and its child coordinate space
            var gOff = longArrayOf(0, 0); var gExt = longArrayOf(0, 0); var gChOff = longArrayOf(0, 0); var gChExt = longArrayOf(0, 0); var inGrpXfrm = false
            var picOff: LongArray? = null; var picExt: LongArray? = null; var inPicXfrm = false; var blip: String? = null
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (tag(p)) {
                        "xdr:twoCellAnchor", "xdr:oneCellAnchor", "xdr:absoluteAnchor" -> { from = Anchor(); to = Anchor(); extW = 0; extH = 0; depthGroup = 0 }
                        "xdr:from" -> part = from
                        "xdr:to" -> part = to
                        "xdr:col", "xdr:colOff", "xdr:row", "xdr:rowOff" -> if (part != null) { field = tag(p); text.setLength(0) }
                        "xdr:ext" -> { extW = ((attr(p, "cx")?.toLongOrNull() ?: 0) / EMU_PER_PX).toInt(); extH = ((attr(p, "cy")?.toLongOrNull() ?: 0) / EMU_PER_PX).toInt() }
                        "xdr:grpSp" -> depthGroup++
                        "xdr:grpSpPr" -> if (depthGroup == 1) inGrpXfrm = true
                        "xdr:pic" -> { inPic = true; picOff = null; picExt = null; blip = null }
                        "xdr:spPr" -> if (inPic) inPicXfrm = true
                        "a:blip" -> if (inPic) blip = attr(p, "r:embed")
                        "a:off" -> { val v = longArrayOf(attr(p, "x")?.toLongOrNull() ?: 0, attr(p, "y")?.toLongOrNull() ?: 0); if (inGrpXfrm) gOff = v else if (inPicXfrm) picOff = v }
                        "a:ext" -> { val v = longArrayOf(attr(p, "cx")?.toLongOrNull() ?: 0, attr(p, "cy")?.toLongOrNull() ?: 0); if (inGrpXfrm) gExt = v else if (inPicXfrm) picExt = v }
                        "a:chOff" -> if (inGrpXfrm) gChOff = longArrayOf(attr(p, "x")?.toLongOrNull() ?: 0, attr(p, "y")?.toLongOrNull() ?: 0)
                        "a:chExt" -> if (inGrpXfrm) gChExt = longArrayOf(attr(p, "cx")?.toLongOrNull() ?: 0, attr(p, "cy")?.toLongOrNull() ?: 0)
                    }
                    XmlPullParser.TEXT -> if (field.isNotEmpty()) text.append(p.text)
                    XmlPullParser.END_TAG -> when (tag(p)) {
                        "xdr:col", "xdr:colOff", "xdr:row", "xdr:rowOff" -> part?.let { a ->
                            val v = text.toString().trim().toLongOrNull() ?: 0
                            when (field) { "xdr:col" -> a.col = v.toInt(); "xdr:colOff" -> a.colOff = v; "xdr:row" -> a.row = v.toInt(); "xdr:rowOff" -> a.rowOff = v }
                            field = ""
                        }
                        "xdr:from", "xdr:to" -> part = null
                        "xdr:grpSpPr" -> inGrpXfrm = false
                        "xdr:spPr" -> inPicXfrm = false
                        "xdr:grpSp" -> depthGroup--
                        "xdr:pic" -> {
                            inPic = false
                            val a = from; val b = to; val target = blip?.let { rels[it] }
                            if (a != null && b != null && target != null) {
                                val media = resolve(path, target)
                                val ext = media.substringAfterLast('.').lowercase()
                                val bytes = if (ext in setOf("png", "jpg", "jpeg", "gif", "bmp", "webp", "svg"))
                                    mediaCache.getOrPut(media) { zip.getEntry(media)?.takeIf { it.size in 1..20_000_000 }?.let { me -> shrink(zip.getInputStream(me).use { it.readBytes() }, ext) } }
                                else null
                                if (bytes != null) {
                                    val po = picOff; val pe = picExt
                                    if (depthGroup > 0 && po != null && pe != null && gChExt[0] > 0 && gChExt[1] > 0 && gExt[0] > 0) {
                                        // Inside a group: place the picture within the group's box (in pixels from the anchor).
                                        val sx = gExt[0].toDouble() / gChExt[0]; val sy = gExt[1].toDouble() / gChExt[1]
                                        val dx = ((po[0] - gChOff[0]) * sx / EMU_PER_PX).toInt(); val dy = ((po[1] - gChOff[1]) * sy / EMU_PER_PX).toInt()
                                        out += Picture(a, b, (pe[0] * sx / EMU_PER_PX).toInt(), (pe[1] * sy / EMU_PER_PX).toInt(), dx, dy, bytes)
                                    } else out += Picture(a, b, if (extW > 0) extW else 0, if (extH > 0) extH else 0, 0, 0, bytes)
                                }
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    /** Drawing tag with the usual "xdr:" prefix, also for files that use a default namespace instead. */
    /** Pictures used more than once (a logo on every sheet) are read and shrunk once. Cleared per workbook. */
    private val mediaCache = HashMap<String, ByteArray?>()

    /** Big photos are scaled down to at most 1600 px and saved as JPEG, so a sheet stays light to show. */
    private fun shrink(bytes: ByteArray, ext: String): ByteArray {
        if (ext == "svg" || bytes.size < 400_000) return bytes
        return runCatching {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 1600) sample *= 2
            val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) ?: return bytes
            val out = java.io.ByteArrayOutputStream()
            val hasAlpha = ext == "png" && bmp.hasAlpha()
            bmp.compress(if (hasAlpha) android.graphics.Bitmap.CompressFormat.PNG else android.graphics.Bitmap.CompressFormat.JPEG, 85, out); bmp.recycle()
            out.toByteArray().takeIf { it.size < bytes.size } ?: bytes
        }.getOrDefault(bytes)
    }

    private fun tag(p: XmlPullParser): String = p.name.let { if (':' in it) it else "xdr:$it" }
}
