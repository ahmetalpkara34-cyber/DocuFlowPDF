package com.docuflow.pdf.office

import com.docuflow.pdf.office.OfficeParser.attr
import com.docuflow.pdf.office.OfficeParser.parser
import com.docuflow.pdf.office.OfficeParser.relsPath
import com.docuflow.pdf.office.OfficeParser.relsTyped
import com.docuflow.pdf.office.OfficeParser.resolve
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.zip.ZipFile

/**
 * PowerPoint (.pptx) reader that keeps the slide layout: every text box, picture, table and filled shape is placed
 * at its real position. Placeholder positions, text sizes and colours are inherited from the slide layout and master.
 */
object PptxParser {

    private data class Rect(val x: Long, val y: Long, val w: Long, val h: Long)

    /** Defaults a placeholder inherits from the layout or master. */
    private data class PhInfo(val rect: Rect?, val anchor: Int?, val sizePt: Float?, val color: Int?, val align: Int?)

    private class Master(val ph: Map<String, PhInfo>, val shapes: List<Shape>, val titleSize: Float, val bodySizes: List<Float>, val otherSize: Float,
                         val titleColor: Int?, val bodyColor: Int?, val background: Int?, val theme: Map<String, Int>)

    private class Layout(val ph: Map<String, PhInfo>, val shapes: List<Shape>, val showMaster: Boolean, val background: Int?, val master: Master)

    private class Ctx(val zip: ZipFile, val slideW: Long, val slideH: Long) {
        val masters = HashMap<String, Master>()
        val layouts = HashMap<String, Layout>()
        val themes = HashMap<String, Map<String, Int>>()
    }

    fun parse(f: File): OfficeDoc = ZipFile(f).use { zip ->
        var sw = 12192000L; var sh = 6858000L
        val presRels = relsTyped(zip, "ppt/_rels/presentation.xml.rels")
        val order = mutableListOf<String>()
        zip.getEntry("ppt/presentation.xml")?.let { e ->
            zip.getInputStream(e).use { s ->
                val p = parser(s)
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    if (p.eventType != XmlPullParser.START_TAG) continue
                    when (p.name) {
                        "p:sldSz" -> { sw = attr(p, "cx")?.toLongOrNull() ?: sw; sh = attr(p, "cy")?.toLongOrNull() ?: sh }
                        "p:sldId" -> presRels[attr(p, "r:id")]?.let { order += resolve("ppt/presentation.xml", it.first) }
                    }
                }
            }
        }
        val slidePaths = order.ifEmpty {
            zip.entries().toList().map { it.name }.filter { it.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
                .sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        }
        val ctx = Ctx(zip, sw, sh)
        val slides = slidePaths.filter { zip.getEntry(it) != null }.mapIndexed { idx, path -> readSlide(ctx, path, idx + 1) }
        OfficeDoc(f.nameWithoutExtension, slides, landscape = sw >= sh, pageWPt = sw / 12700f, pageHPt = sh / 12700f)
    }

    // ---------------------------------------------------------------- theme, master, layout
    private fun theme(ctx: Ctx, path: String?): Map<String, Int> {
        if (path == null) return emptyMap()
        return ctx.themes.getOrPut(path) {
            val map = HashMap<String, Int>()
            ctx.zip.getEntry(path)?.let { e ->
                ctx.zip.getInputStream(e).use { s ->
                    val p = parser(s); var key: String? = null; var inScheme = false
                    while (p.next() != XmlPullParser.END_DOCUMENT) {
                        if (p.eventType == XmlPullParser.START_TAG) {
                            if (p.name == "a:clrScheme") inScheme = true
                            else if (inScheme && key == null && p.name.startsWith("a:")) key = p.name.removePrefix("a:")
                            else if (inScheme && key != null) {
                                val v = when (p.name) { "a:srgbClr" -> attr(p, "val"); "a:sysClr" -> attr(p, "lastClr"); else -> null }
                                OfficeParser.hexColor(v)?.let { map[key!!] = it }
                            }
                        } else if (p.eventType == XmlPullParser.END_TAG) {
                            if (p.name == "a:clrScheme") inScheme = false else if (inScheme && p.name == "a:$key") key = null
                        }
                    }
                }
            }
            map
        }
    }

    private fun relTarget(ctx: Ctx, part: String, typeSuffix: String): String? =
        relsTyped(ctx.zip, relsPath(part)).values.firstOrNull { it.second.endsWith(typeSuffix) }?.let { resolve(part, it.first) }

    private fun master(ctx: Ctx, path: String): Master = ctx.masters.getOrPut(path) {
        val th = theme(ctx, relTarget(ctx, path, "/theme"))
        val parsed = parseShapesPart(ctx, path, th, null, null)
        var titleSize = 44f; val body = mutableListOf(28f, 24f, 20f, 18f, 18f); var other = 18f
        var titleColor: Int? = null; var bodyColor: Int? = null
        ctx.zip.getEntry(path)?.let { e ->
            ctx.zip.getInputStream(e).use { s ->
                val p = parser(s); var section = ""; var lvl = 0
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    if (p.eventType != XmlPullParser.START_TAG) continue
                    when (p.name) {
                        "p:titleStyle", "p:bodyStyle", "p:otherStyle" -> section = p.name
                        else -> if (section.isNotEmpty()) {
                            if (p.name.matches(Regex("a:lvl\\dpPr"))) lvl = p.name[5] - '1'
                            if (p.name == "a:defRPr") attr(p, "sz")?.toFloatOrNull()?.div(100f)?.let { sz ->
                                when (section) {
                                    "p:titleStyle" -> if (lvl == 0) titleSize = sz
                                    "p:bodyStyle" -> if (lvl < body.size) body[lvl] = sz
                                    "p:otherStyle" -> if (lvl == 0) other = sz
                                }
                            }
                            if (p.name == "a:schemeClr" || p.name == "a:srgbClr") {
                                val c = colorOf(p, th)
                                if (section == "p:titleStyle" && lvl == 0 && titleColor == null) titleColor = c
                                if (section == "p:bodyStyle" && lvl == 0 && bodyColor == null) bodyColor = c
                            }
                        }
                    }
                }
            }
        }
        Master(parsed.ph, parsed.shapes, titleSize, body, other, titleColor, bodyColor, parsed.background, th)
    }

    private fun layout(ctx: Ctx, path: String): Layout = ctx.layouts.getOrPut(path) {
        val m = relTarget(ctx, path, "/slideMaster")?.let { master(ctx, it) }
            ?: Master(emptyMap(), emptyList(), 44f, listOf(28f, 24f, 20f, 18f, 18f), 18f, null, null, null, emptyMap())
        val parsed = parseShapesPart(ctx, path, m.theme, null, null)
        Layout(parsed.ph, parsed.shapes, parsed.showMaster, parsed.background, m)
    }

    private fun colorOf(p: XmlPullParser, theme: Map<String, Int>): Int? = when (p.name) {
        "a:srgbClr" -> OfficeParser.hexColor(attr(p, "val"))
        "a:sysClr" -> OfficeParser.hexColor(attr(p, "lastClr"))
        "a:schemeClr" -> when (val v = attr(p, "val")) {
            "tx1" -> theme["dk1"]; "bg1" -> theme["lt1"]; "tx2" -> theme["dk2"]; "bg2" -> theme["lt2"]; else -> theme[v]
        } ?: if (attr(p, "val") in setOf("bg1", "lt1")) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        else -> null
    }

    // ---------------------------------------------------------------- shape tree
    private class Parsed(val shapes: List<Shape>, val ph: Map<String, PhInfo>, val background: Int?, val text: List<Block>, val showMaster: Boolean)

    private data class GroupXf(val offX: Long, val offY: Long, val sx: Double, val sy: Double, val chX: Long, val chY: Long)

    private fun readSlide(ctx: Ctx, path: String, number: Int): Block.Slide {
        val lay = relTarget(ctx, path, "/slideLayout")?.let { layout(ctx, it) }
        val parsed = parseShapesPart(ctx, path, lay?.master?.theme ?: emptyMap(), lay, path)
        val bg = parsed.background ?: lay?.background ?: lay?.master?.background
        // Decorative shapes from the master and layout sit behind the slide's own content.
        val behind = mutableListOf<Shape>()
        if (lay != null && parsed.showMaster) { if (lay.showMaster) behind += lay.master.shapes; behind += lay.shapes }
        return Block.Slide(number, parsed.text, behind + parsed.shapes, ctx.slideW / 12700f, ctx.slideH / 12700f, bg)
    }

    /**
     * Parses a slide, layout or master part. For layouts and masters ([slidePart] == null) it records placeholder
     * geometry; for slides it builds the positioned shapes.
     */
    private fun parseShapesPart(ctx: Ctx, part: String, theme: Map<String, Int>, lay: Layout?, slidePart: String?): Parsed {
        val zip = ctx.zip
        val rel = relsTyped(zip, relsPath(part)).mapValues { it.value.first }
        val shapes = mutableListOf<Shape>(); val ph = HashMap<String, PhInfo>(); val text = mutableListOf<Block>()
        var background: Int? = null; var showMaster = true
        val e = zip.getEntry(part) ?: return Parsed(shapes, ph, null, text, true)
        zip.getInputStream(e).use { s ->
            val p = parser(s)
            val groups = ArrayDeque<GroupXf>()
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.END_TAG && p.name == "p:grpSp") { groups.removeLastOrNull(); continue }
                if (p.eventType != XmlPullParser.START_TAG) continue
                when (p.name) {
                    "p:sld", "p:sldLayout" -> showMaster = attr(p, "showMasterSp") != "0"
                    "p:bg" -> background = readBackground(p, theme)
                    "p:grpSp" -> groups.addLast(readGroupXf(p))
                    "p:sp", "p:cxnSp" -> {
                        val sp = readSp(p, theme) ?: continue
                        if (slidePart == null && sp.isPh) { sp.phKey?.let { k -> ph[k] = sp.toPhInfo(); sp.phType?.let { t -> ph.putIfAbsent("type:$t", sp.toPhInfo()) } }; continue }
                        if (sp.phType in setOf("dt", "ftr", "sldNum")) continue
                        val types = listOfNotNull(sp.phType ?: "body", when (sp.phType) { "ctrTitle" -> "title"; "subTitle" -> "body"; else -> null })
                        // Each property comes from the nearest level that defines it: layout placeholder, then master.
                        val chain = if (!sp.isPh) emptyList() else listOfNotNull(
                            sp.phKey?.let { lay?.ph?.get(it) }, sp.phKey?.let { lay?.master?.ph?.get(it) }) +
                            types.flatMap { t -> listOfNotNull(lay?.ph?.get("type:$t"), lay?.master?.ph?.get("type:$t")) } +
                            listOfNotNull(lay?.ph?.get("type:body"), lay?.master?.ph?.get("type:body"))
                        val inherited = if (chain.isEmpty()) null else PhInfo(chain.firstNotNullOfOrNull { it.rect }, chain.firstNotNullOfOrNull { it.anchor },
                            chain.firstNotNullOfOrNull { it.sizePt }, chain.firstNotNullOfOrNull { it.color }, chain.firstNotNullOfOrNull { it.align })
                        val rect = map(sp.rect ?: inherited?.rect ?: continue, groups)
                        val m = lay?.master
                        val isTitle = sp.phType == "title" || sp.phType == "ctrTitle"
                        val defSize = inherited?.sizePt ?: when {
                            isTitle -> m?.titleSize ?: 44f
                            sp.isPh -> m?.bodySizes?.firstOrNull() ?: 28f
                            else -> m?.otherSize ?: 18f
                        }
                        val defColor = inherited?.color ?: if (isTitle) m?.titleColor else if (sp.isPh) m?.bodyColor else theme["dk1"]
                        val bulletDefault = sp.isPh && !isTitle && sp.phType != "subTitle"
                        val paras = sp.paras.map { pa ->
                            val lvlSize = if (sp.isPh && !isTitle && inherited?.sizePt == null) m?.bodySizes?.getOrNull(pa.lvl) ?: defSize else defSize
                            Block.Para(pa.runs.map { r -> r.copy(sizePt = r.sizePt ?: lvlSize, color = r.color ?: defColor) },
                                heading = 0, align = pa.align ?: inherited?.align ?: if (sp.phType == "ctrTitle" || sp.phType == "subTitle") 1 else 0,
                                bullet = pa.bullet ?: bulletDefault, label = if (pa.bullet ?: bulletDefault) (pa.buChar ?: "•") else null, indent = pa.lvl)
                        }.dropLastWhile { it.text.isBlank() }
                        if (paras.isEmpty() && sp.fill == null && sp.line == null) continue
                        shapes += Shape(rect.x.toFloat() / ctx.slideW, rect.y.toFloat() / ctx.slideH, rect.w.toFloat() / ctx.slideW, rect.h.toFloat() / ctx.slideH,
                            paras, fill = sp.fill, line = sp.line, anchor = sp.anchor ?: inherited?.anchor ?: if (isTitle) 1 else 0,
                            fontScale = sp.fontScale, ellipse = sp.ellipse)
                        paras.filter { it.text.isNotBlank() }.forEach { pa -> text += pa.copy(heading = if (isTitle) 2 else 0) }
                    }
                    "p:pic" -> {
                        val (r, embed) = readPic(p)
                        if (r == null || embed == null) continue
                        val bytes = rel[embed]?.let { zip.getEntry(resolve(part, it)) }?.let { en -> zip.getInputStream(en).use { it.readBytes() } } ?: continue
                        val m = map(r, groups)
                        shapes += Shape(m.x.toFloat() / ctx.slideW, m.y.toFloat() / ctx.slideH, m.w.toFloat() / ctx.slideW, m.h.toFloat() / ctx.slideH, image = bytes)
                        text += Block.Image(bytes)
                    }
                    "p:graphicFrame" -> {
                        val (r, tbl) = readGraphicFrame(p, theme)
                        if (r == null || tbl == null) continue
                        val m = map(r, groups)
                        shapes += Shape(m.x.toFloat() / ctx.slideW, m.y.toFloat() / ctx.slideH, m.w.toFloat() / ctx.slideW, m.h.toFloat() / ctx.slideH, table = tbl)
                        text += tbl
                    }
                }
            }
        }
        return Parsed(shapes, ph, background, text, showMaster)
    }

    private fun map(r: Rect, groups: ArrayDeque<GroupXf>): Rect {
        var x = r.x.toDouble(); var y = r.y.toDouble(); var w = r.w.toDouble(); var h = r.h.toDouble()
        for (g in groups.reversed()) {
            x = g.offX + (x - g.chX) * g.sx; y = g.offY + (y - g.chY) * g.sy; w *= g.sx; h *= g.sy
        }
        return Rect(x.toLong(), y.toLong(), w.toLong(), h.toLong())
    }

    private fun readBackground(p: XmlPullParser, theme: Map<String, Int>): Int? {
        var color: Int? = null; var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.START_TAG) { if (p.name == "p:bg") depth++; if (color == null) colorOf(p, theme)?.let { color = it } }
            if (ev == XmlPullParser.END_TAG && p.name == "p:bg") depth--
        }
        return color
    }

    private fun readGroupXf(p: XmlPullParser): GroupXf {
        // Reads until the end of <p:grpSpPr>.
        var off = 0L to 0L; var ext = 1L to 1L; var chOff = 0L to 0L; var chExt = 1L to 1L
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.END_TAG && p.name == "p:grpSpPr") break
            if (ev != XmlPullParser.START_TAG) continue
            val x = attr(p, "x")?.toLongOrNull() ?: 0; val y = attr(p, "y")?.toLongOrNull() ?: 0
            val cx = attr(p, "cx")?.toLongOrNull() ?: 1; val cy = attr(p, "cy")?.toLongOrNull() ?: 1
            when (p.name) { "a:off" -> off = x to y; "a:ext" -> ext = cx to cy; "a:chOff" -> chOff = x to y; "a:chExt" -> chExt = cx to cy }
        }
        return GroupXf(off.first, off.second, ext.first.toDouble() / chExt.first.coerceAtLeast(1), ext.second.toDouble() / chExt.second.coerceAtLeast(1),
            chOff.first, chOff.second)
    }

    private class RawPara(val runs: List<Run>, val align: Int?, val lvl: Int, val bullet: Boolean?, val buChar: String?)

    private class RawSp(
        val rect: Rect?, val isPh: Boolean, val phType: String?, val phIdx: String?, val paras: List<RawPara>,
        val fill: Int?, val line: Int?, val anchor: Int?, val fontScale: Float, val lstSize: Float?, val lstColor: Int?, val lstAlign: Int?,
        val ellipse: Boolean
    ) {
        val phKey: String? get() = if (!isPh) null else if (phIdx != null) "idx:$phIdx" else "type:${phType ?: "body"}"
        fun toPhInfo() = PhInfo(rect, anchor, lstSize ?: paras.firstNotNullOfOrNull { p -> p.runs.firstNotNullOfOrNull { it.sizePt } }, lstColor, lstAlign)
    }

    private fun readSp(p: XmlPullParser, theme: Map<String, Int>): RawSp? {
        val endTag = p.name
        var rect: Rect? = null; var isPh = false; var phType: String? = null; var phIdx: String? = null
        var fill: Int? = null; var line: Int? = null; var anchor: Int? = null; var fontScale = 1f; var ellipse = false
        var section = "" // spPr, ln, txBody, rPr, pPr, lstStyle, style
        val paras = mutableListOf<RawPara>()
        var runs = mutableListOf<Run>(); var pAlign: Int? = null; var lvl = 0; var bullet: Boolean? = null; var buChar: String? = null
        var r = Run(""); var inT = false; var inRPr = false; var noFill = false; var inLn = false; var inSpPr = false; var inLst = false
        var lstSize: Float? = null; var lstColor: Int? = null; var lstAlign: Int? = null; var inStyle = false; var styleFill: Int? = null
        var x = 0L; var y = 0L; var hasOff = false
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.END_TAG) {
                when (p.name) {
                    endTag -> break
                    "p:spPr" -> inSpPr = false
                    "a:ln" -> inLn = false
                    "a:lstStyle" -> inLst = false
                    "p:style" -> inStyle = false
                    "a:rPr", "a:endParaRPr" -> inRPr = false
                    "a:t" -> inT = false
                    "a:r", "a:fld" -> { runs += r; r = Run("") }
                    "a:p" -> { paras += RawPara(runs.toList(), pAlign, lvl, bullet, buChar); runs = mutableListOf() }
                }
                continue
            }
            if (ev == XmlPullParser.TEXT) { if (inT) r = r.copy(text = r.text + p.text); continue }
            if (ev != XmlPullParser.START_TAG) continue
            when (p.name) {
                "p:ph" -> { isPh = true; phType = attr(p, "type"); phIdx = attr(p, "idx") }
                "p:spPr" -> inSpPr = true
                "a:off" -> if (inSpPr) { x = attr(p, "x")?.toLongOrNull() ?: 0; y = attr(p, "y")?.toLongOrNull() ?: 0; hasOff = true }
                "a:ext" -> if (inSpPr && hasOff) rect = Rect(x, y, attr(p, "cx")?.toLongOrNull() ?: 0, attr(p, "cy")?.toLongOrNull() ?: 0)
                "a:prstGeom" -> if (inSpPr) ellipse = attr(p, "prst") == "ellipse"
                "a:ln" -> inLn = true
                "a:noFill" -> if (inSpPr && !inLn) noFill = true
                "p:style" -> inStyle = true
                "a:lstStyle" -> inLst = true
                "a:bodyPr" -> anchor = when (attr(p, "anchor")) { "ctr" -> 1; "b" -> 2; "t" -> 0; else -> null }
                "a:normAutofit" -> fontScale = attr(p, "fontScale")?.toFloatOrNull()?.div(100000f) ?: 1f
                "a:p" -> { pAlign = null; lvl = 0; bullet = null; buChar = null; runs = mutableListOf() }
                "a:pPr" -> { lvl = attr(p, "lvl")?.toIntOrNull() ?: 0; pAlign = alignOf(attr(p, "algn")) ?: pAlign }
                "a:buNone" -> if (!inLst) bullet = false
                "a:buChar" -> if (!inLst) { bullet = true; buChar = attr(p, "char")?.let { if (it.isEmpty() || it[0].code in 0xF000..0xF0FF) "•" else it } }
                "a:buAutoNum" -> if (!inLst) { bullet = true; buChar = "•" }
                "a:r", "a:fld" -> r = Run("")
                "a:br" -> runs += Run("\n", sizePt = r.sizePt)
                "a:rPr", "a:endParaRPr" -> { inRPr = p.name == "a:rPr"
                    val sz = attr(p, "sz")?.toFloatOrNull()?.div(100f)
                    if (inRPr) r = r.copy(bold = attr(p, "b") == "1", italic = attr(p, "i") == "1", underline = attr(p, "u")?.let { it != "none" } ?: false,
                        strike = attr(p, "strike")?.let { it != "noStrike" } ?: false, sizePt = sz)
                }
                "a:defRPr" -> if (inLst && lstSize == null) lstSize = attr(p, "sz")?.toFloatOrNull()?.div(100f)
                "a:lvl1pPr" -> if (inLst) lstAlign = alignOf(attr(p, "algn"))
                "a:latin" -> if (inRPr) r = r.copy(font = OfficeParser.fontKind(attr(p, "typeface")))
                "a:t" -> inT = true
                "a:srgbClr", "a:schemeClr", "a:sysClr" -> {
                    val c = colorOf(p, theme)
                    when {
                        inRPr -> r = r.copy(color = c)
                        inLst -> if (lstColor == null) lstColor = c
                        inLn -> if (line == null) line = c
                        inSpPr -> if (fill == null && !noFill) fill = c
                        inStyle -> if (styleFill == null) styleFill = c
                    }
                }
            }
        }
        if (!isPh && fill == null && !noFill && styleFill != null) fill = styleFill // shapes drawn with the theme style
        return RawSp(rect, isPh, phType, phIdx, paras, fill, line, anchor, fontScale, lstSize, lstColor, lstAlign, ellipse)
    }

    private fun alignOf(v: String?) = when (v) { "ctr" -> 1; "r" -> 2; "just", "dist" -> 3; "l" -> 0; else -> null }

    private fun readPic(p: XmlPullParser): Pair<Rect?, String?> {
        var rect: Rect? = null; var embed: String? = null; var x = 0L; var y = 0L
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT || (ev == XmlPullParser.END_TAG && p.name == "p:pic")) break
            if (ev != XmlPullParser.START_TAG) continue
            when (p.name) {
                "a:blip" -> embed = attr(p, "r:embed")
                "a:off" -> { x = attr(p, "x")?.toLongOrNull() ?: 0; y = attr(p, "y")?.toLongOrNull() ?: 0 }
                "a:ext" -> rect = Rect(x, y, attr(p, "cx")?.toLongOrNull() ?: 0, attr(p, "cy")?.toLongOrNull() ?: 0)
            }
        }
        return rect to embed
    }

    private fun readGraphicFrame(p: XmlPullParser, theme: Map<String, Int>): Pair<Rect?, Block.Table?> {
        var rect: Rect? = null; var x = 0L; var y = 0L
        val rows = mutableListOf<MutableList<String>>(); val styles = mutableListOf<MutableList<CellStyle>>(); val grid = mutableListOf<Float>()
        var cell: StringBuilder? = null; var cellFill: Int? = null; var bold = false; var span = 1; var hMerge = false; var vMerge = false
        var inTcPr = false; var firstRow = false
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT || (ev == XmlPullParser.END_TAG && p.name == "p:graphicFrame")) break
            if (ev == XmlPullParser.TEXT) { cell?.append(p.text); continue }
            if (ev == XmlPullParser.END_TAG) {
                when (p.name) {
                    "a:tcPr" -> inTcPr = false
                    "a:p" -> cell?.append('\n')
                    "a:tc" -> { rows.last() += cell.toString().trim(); styles.last() += CellStyle(bold = bold || (firstRow && rows.size == 1),
                        fill = cellFill, colSpan = span, hidden = hMerge || vMerge); cell = null }
                }
                continue
            }
            if (ev != XmlPullParser.START_TAG) continue
            when (p.name) {
                "p:xfrm" -> {}
                "a:off" -> { x = attr(p, "x")?.toLongOrNull() ?: 0; y = attr(p, "y")?.toLongOrNull() ?: 0 }
                "a:ext" -> if (rect == null) rect = Rect(x, y, attr(p, "cx")?.toLongOrNull() ?: 0, attr(p, "cy")?.toLongOrNull() ?: 0)
                "a:tblPr" -> firstRow = attr(p, "firstRow") == "1"
                "a:gridCol" -> attr(p, "w")?.toFloatOrNull()?.let { grid += it }
                "a:tr" -> { rows += mutableListOf<String>(); styles += mutableListOf<CellStyle>() }
                "a:tc" -> { cell = StringBuilder(); cellFill = null; bold = false; span = attr(p, "gridSpan")?.toIntOrNull() ?: 1
                    hMerge = attr(p, "hMerge") == "1"; vMerge = attr(p, "vMerge") == "1" }
                "a:rPr" -> if (attr(p, "b") == "1") bold = true
                "a:tcPr" -> inTcPr = true
                "a:srgbClr", "a:schemeClr" -> if (inTcPr && cellFill == null) cellFill = colorOf(p, theme)
            }
        }
        if (rows.isEmpty()) return rect to null
        val widths = grid.takeIf { it.isNotEmpty() }?.let { g -> val s = g.sum(); g.map { it / s } }
        return rect to Block.Table(rows, null, styles, widths, firstRow)
    }
}
