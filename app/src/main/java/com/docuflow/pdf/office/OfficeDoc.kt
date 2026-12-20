package com.docuflow.pdf.office

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/** A small, format-neutral document model used for viewing and for conversion to PDF. */
data class Run(val text: String, val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false,
               val strike: Boolean = false, val sizePt: Float? = null, val color: Int? = null)

sealed class Block {
    data class Para(val runs: List<Run>, val heading: Int = 0, val align: Int = 0 /*0 left 1 center 2 right 3 justify*/, val bullet: Boolean = false) : Block()
    data class Image(val bytes: ByteArray) : Block()
    data class Table(val rows: List<List<String>>, val title: String? = null) : Block()
    data class Slide(val number: Int, val blocks: List<Block>) : Block()
    object PageBreak : Block()
}

data class OfficeDoc(val title: String, val blocks: List<Block>, val landscape: Boolean = false)

object OfficeParser {

    fun parse(f: File): OfficeDoc = when (f.extension.lowercase()) {
        "docx" -> parseDocx(f)
        "xlsx" -> parseXlsx(f)
        "pptx" -> parsePptx(f)
        "csv" -> OfficeDoc(f.nameWithoutExtension, listOf(Block.Table(f.readLines().map { parseCsvLine(it) })))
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

    private fun parser(input: InputStream): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false); setInput(input, "UTF-8")
    }

    /** Reads a .rels file into id -> target. */
    private fun rels(zip: ZipFile, path: String): Map<String, String> {
        val e = zip.getEntry(path) ?: return emptyMap()
        val map = HashMap<String, String>()
        zip.getInputStream(e).use { s ->
            val p = parser(s)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG && p.name == "Relationship")
                    map[p.getAttributeValue(null, "Id")] = p.getAttributeValue(null, "Target")
            }
        }
        return map
    }

    private fun resolve(base: String, target: String): String {
        if (target.startsWith("/")) return target.removePrefix("/")
        val parts = base.split('/').dropLast(1).toMutableList()
        target.split('/').forEach { if (it == "..") parts.removeLastOrNull() else if (it != ".") parts += it }
        return parts.joinToString("/")
    }

    private fun attr(p: XmlPullParser, name: String): String? = p.getAttributeValue(null, name)

    // ---------------- DOCX ----------------
    private fun parseDocx(f: File): OfficeDoc = ZipFile(f).use { zip ->
        val rel = rels(zip, "word/_rels/document.xml.rels")
        val blocks = mutableListOf<Block>()
        zip.getInputStream(zip.getEntry("word/document.xml")).use { s ->
            val p = parser(s)
            var runs = mutableListOf<Run>()
            var heading = 0; var align = 0; var bullet = false
            var b = false; var i = false; var u = false; var st = false; var sz: Float? = null; var color: Int? = null
            var inRun = false; var inText = false
            var table: MutableList<MutableList<String>>? = null
            var row: MutableList<String>? = null
            var cell: StringBuilder? = null
            var depthTbl = 0
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.name) {
                        "w:tbl" -> { depthTbl++; if (depthTbl == 1) table = mutableListOf() }
                        "w:tr" -> if (depthTbl == 1) row = mutableListOf()
                        "w:tc" -> if (depthTbl == 1) cell = StringBuilder()
                        "w:p" -> { runs = mutableListOf(); heading = 0; align = 0; bullet = false }
                        "w:pStyle" -> {
                            val v = attr(p, "w:val") ?: ""
                            heading = when {
                                v.equals("Title", true) -> 1
                                v.startsWith("Heading", true) -> v.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 6) ?: 1
                                v.startsWith("Balk", true) -> v.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 6) ?: 1
                                else -> heading
                            }
                            if (v.contains("List", true)) bullet = true
                        }
                        "w:numPr" -> bullet = true
                        "w:jc" -> align = when (attr(p, "w:val")) { "center" -> 1; "right", "end" -> 2; "both" -> 3; else -> 0 }
                        "w:r" -> { inRun = true; b = false; i = false; u = false; st = false; sz = null; color = null }
                        "w:b" -> if (inRun) b = attr(p, "w:val") != "0" && attr(p, "w:val") != "false"
                        "w:i" -> if (inRun) i = attr(p, "w:val") != "0" && attr(p, "w:val") != "false"
                        "w:u" -> if (inRun) u = attr(p, "w:val") != "none"
                        "w:strike" -> if (inRun) st = attr(p, "w:val") != "0"
                        "w:sz" -> if (inRun) sz = attr(p, "w:val")?.toFloatOrNull()?.div(2f)
                        "w:color" -> if (inRun) color = attr(p, "w:val")?.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
                        "w:t" -> inText = true
                        "w:tab" -> if (inRun) runs += Run("\t")
                        "w:br" -> if (attr(p, "w:type") == "page") {
                            if (runs.isNotEmpty()) { blocks += Block.Para(runs); runs = mutableListOf() }
                            if (table == null) blocks += Block.PageBreak
                        } else if (inRun) runs += Run("\n")
                        "a:blip" -> attr(p, "r:embed")?.let { id ->
                            rel[id]?.let { t -> zip.getEntry(resolve("word/document.xml", t))?.let { e ->
                                if (table == null) blocks += Block.Image(zip.getInputStream(e).use { it.readBytes() })
                            } }
                        }
                    }
                    XmlPullParser.TEXT -> if (inText) {
                        val txt = p.text
                        if (cell != null) cell.append(txt)
                        else runs += Run(txt, b, i, u, st, sz, color)
                    }
                    XmlPullParser.END_TAG -> when (p.name) {
                        "w:t" -> inText = false
                        "w:r" -> inRun = false
                        "w:p" -> if (cell != null) { if (cell.isNotEmpty()) cell.append('\n') }
                                 else blocks += Block.Para(runs.toList(), heading, align, bullet)
                        "w:tc" -> if (depthTbl == 1) { row?.add(cell.toString().trim()); cell = null }
                        "w:tr" -> if (depthTbl == 1) { row?.let { table?.add(it) }; row = null }
                        "w:tbl" -> { if (depthTbl == 1) { table?.let { blocks += Block.Table(it) }; table = null }; depthTbl-- }
                    }
                }
            }
        }
        OfficeDoc(f.nameWithoutExtension, blocks)
    }

    // ---------------- XLSX ----------------
    private fun parseXlsx(f: File): OfficeDoc = ZipFile(f).use { zip ->
        val shared = mutableListOf<String>()
        zip.getEntry("xl/sharedStrings.xml")?.let { e ->
            zip.getInputStream(e).use { s ->
                val p = parser(s); var sb: StringBuilder? = null; var inT = false
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    when (p.eventType) {
                        XmlPullParser.START_TAG -> when (p.name) { "si" -> sb = StringBuilder(); "t" -> inT = true }
                        XmlPullParser.TEXT -> if (inT) sb?.append(p.text)
                        XmlPullParser.END_TAG -> when (p.name) { "t" -> inT = false; "si" -> shared += sb.toString() }
                    }
                }
            }
        }
        val wbRels = rels(zip, "xl/_rels/workbook.xml.rels")
        val sheets = mutableListOf<Pair<String, String>>() // name -> path
        zip.getInputStream(zip.getEntry("xl/workbook.xml")).use { s ->
            val p = parser(s)
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG && p.name == "sheet") {
                    val target = wbRels[attr(p, "r:id")] ?: continue
                    sheets += (attr(p, "name") ?: "Sheet") to resolve("xl/workbook.xml", target)
                }
            }
        }
        val blocks = sheets.mapNotNull { (name, path) ->
            val e = zip.getEntry(path) ?: return@mapNotNull null
            val grid = sortedMapOf<Int, MutableMap<Int, String>>()
            zip.getInputStream(e).use { s ->
                val p = parser(s); var ref = ""; var type = ""; var inV = false; var value = StringBuilder()
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    when (p.eventType) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "c" -> { ref = attr(p, "r") ?: ""; type = attr(p, "t") ?: ""; value = StringBuilder() }
                            "v", "t" -> inV = true
                        }
                        XmlPullParser.TEXT -> if (inV) value.append(p.text)
                        XmlPullParser.END_TAG -> when (p.name) {
                            "v", "t" -> inV = false
                            "c" -> {
                                val raw = value.toString()
                                val text = when (type) {
                                    "s" -> raw.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                                    "b" -> if (raw == "1") "TRUE" else "FALSE"
                                    else -> raw.toDoubleOrNull()?.let { d -> if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else raw } ?: raw
                                }
                                val (col, rowN) = cellRef(ref)
                                if (text.isNotEmpty()) grid.getOrPut(rowN) { sortedMapOf() }[col] = text
                            }
                        }
                    }
                }
            }
            val maxCol = grid.values.flatMap { it.keys }.maxOrNull() ?: -1
            val rows = grid.values.map { r -> (0..maxCol).map { r[it] ?: "" } }
            Block.Table(rows, name)
        }
        OfficeDoc(f.nameWithoutExtension, blocks, landscape = true)
    }

    private fun cellRef(ref: String): Pair<Int, Int> {
        var col = 0; var i = 0
        while (i < ref.length && ref[i].isLetter()) { col = col * 26 + (ref[i].uppercaseChar() - 'A' + 1); i++ }
        return (col - 1).coerceAtLeast(0) to (ref.substring(i).toIntOrNull() ?: 0)
    }

    // ---------------- PPTX ----------------
    private fun parsePptx(f: File): OfficeDoc = ZipFile(f).use { zip ->
        val slidePaths = zip.entries().toList().map { it.name }
            .filter { it.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
            .sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val slides = slidePaths.mapIndexed { idx, path ->
            val rel = rels(zip, path.replace("slides/", "slides/_rels/") + ".rels")
            val blocks = mutableListOf<Block>()
            zip.getInputStream(zip.getEntry(path)).use { s ->
                val p = parser(s); var runs = mutableListOf<Run>(); var inT = false
                var b = false; var i = false; var sz: Float? = null; var isTitle = false; var bullet = false
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    when (p.eventType) {
                        XmlPullParser.START_TAG -> when (p.name) {
                            "p:sp" -> isTitle = false
                            "p:ph" -> { val t = attr(p, "type"); isTitle = t == "title" || t == "ctrTitle" }
                            "a:p" -> { runs = mutableListOf(); bullet = false }
                            "a:buChar" -> bullet = true
                            "a:rPr" -> { b = attr(p, "b") == "1"; i = attr(p, "i") == "1"; sz = attr(p, "sz")?.toFloatOrNull()?.div(100f) }
                            "a:t" -> inT = true
                            "a:blip" -> attr(p, "r:embed")?.let { id -> rel[id]?.let { t -> zip.getEntry(resolve(path, t))?.let { e ->
                                blocks += Block.Image(zip.getInputStream(e).use { it.readBytes() }) } } }
                        }
                        XmlPullParser.TEXT -> if (inT) runs += Run(p.text, b || isTitle, i, sizePt = sz)
                        XmlPullParser.END_TAG -> when (p.name) {
                            "a:t" -> inT = false
                            "a:p" -> if (runs.any { it.text.isNotBlank() }) blocks += Block.Para(runs.toList(), if (isTitle) 2 else 0, 0, bullet)
                        }
                    }
                }
            }
            Block.Slide(idx + 1, blocks)
        }
        OfficeDoc(f.nameWithoutExtension, slides, landscape = true)
    }
}
