package com.docuflow.pdf.office

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Reader for the OLE2 Compound File Binary format that wraps legacy Office files (.doc, .xls, .ppt).
 * Only the root-level streams are exposed, which is all the legacy parsers need.
 */
class CompoundFile(file: File) {
    private val data: ByteArray
    private val sectorSize: Int
    private val miniSectorSize: Int
    private val miniCutoff: Int
    private val fat: IntArray
    private val miniFat: IntArray
    private val miniStream: ByteArray
    private val entries = mutableListOf<Entry>()
    val streams: Map<String, Entry>

    class Entry(val name: String, val type: Int, val left: Int, val right: Int, val child: Int, val start: Int, val size: Long)

    init {
        data = RandomAccessFile(file, "r").use { f ->
            if (f.length() > 200L * 1024 * 1024) throw IOException("File too large")
            ByteArray(f.length().toInt()).also { f.readFully(it) }
        }
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        if (data.size < 512 || b.getLong(0) != 0xE11AB1A1E011CFD0uL.toLong()) throw IOException("Not an OLE2 compound file")
        sectorSize = 1 shl b.getShort(0x1E).toInt()
        miniSectorSize = 1 shl b.getShort(0x20).toInt()
        val numFat = b.getInt(0x2C)
        val firstDir = b.getInt(0x30)
        miniCutoff = b.getInt(0x38)
        val firstMiniFat = b.getInt(0x3C)
        var difat = b.getInt(0x44)
        val numDifat = b.getInt(0x48)
        // Locate FAT sectors via the header DIFAT and any DIFAT chain.
        val fatSectors = mutableListOf<Int>()
        for (i in 0 until 109) { val s = b.getInt(0x4C + i * 4); if (s >= 0) fatSectors += s }
        var guard = 0
        while (difat >= 0 && guard++ < numDifat + 1) {
            val off = offset(difat)
            for (i in 0 until sectorSize / 4 - 1) { val s = b.getInt(off + i * 4); if (s >= 0) fatSectors += s }
            difat = b.getInt(off + sectorSize - 4)
        }
        val per = sectorSize / 4
        fat = IntArray(fatSectors.take(numFat.coerceAtLeast(fatSectors.size)).size * per)
        fatSectors.forEachIndexed { i, s -> val off = offset(s); for (k in 0 until per) if (off + k * 4 + 4 <= data.size) fat[i * per + k] = b.getInt(off + k * 4) }
        // Directory
        val dir = readChain(firstDir)
        val db = ByteBuffer.wrap(dir).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until dir.size / 128) {
            val o = i * 128
            val nameLen = db.getShort(o + 64).toInt().coerceIn(0, 64)
            val name = String(dir, o, (nameLen - 2).coerceAtLeast(0), Charsets.UTF_16LE)
            entries += Entry(name, dir[o + 66].toInt(), db.getInt(o + 68), db.getInt(o + 72), db.getInt(o + 76), db.getInt(o + 116), db.getInt(o + 120).toLong() and 0xFFFFFFFFL)
        }
        val root = entries.firstOrNull { it.type == 5 } ?: throw IOException("No root entry")
        miniStream = if (root.start >= 0) readChain(root.start, root.size) else ByteArray(0)
        miniFat = if (firstMiniFat >= 0) readChain(firstMiniFat).let { m -> val mb = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN); IntArray(m.size / 4) { mb.getInt(it * 4) } } else IntArray(0)
        // Root-level children (a red-black tree of siblings).
        val top = HashMap<String, Entry>()
        val stack = ArrayDeque<Int>(); if (root.child >= 0) stack += root.child
        var seen = 0
        while (stack.isNotEmpty() && seen++ < entries.size) {
            val idx = stack.removeLast(); val e = entries.getOrNull(idx) ?: continue
            top[e.name] = e
            if (e.left >= 0) stack += e.left; if (e.right >= 0) stack += e.right
        }
        streams = top
    }

    private fun offset(sector: Int) = (sector + 1) * sectorSize

    private fun readChain(start: Int, size: Long = -1): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var s = start; var guard = 0
        while (s >= 0 && guard++ < fat.size + 1) {
            val off = offset(s)
            if (off >= data.size) break
            out.write(data, off, minOf(sectorSize, data.size - off))
            s = fat.getOrElse(s) { -2 }
        }
        val all = out.toByteArray()
        return if (size in 0 until all.size) all.copyOf(size.toInt()) else all
    }

    fun read(name: String): ByteArray? {
        val e = streams[name] ?: return null
        if (e.size >= miniCutoff) return readChain(e.start, e.size)
        val out = java.io.ByteArrayOutputStream()
        var s = e.start; var guard = 0
        while (s >= 0 && guard++ < miniFat.size + 1) {
            val off = s * miniSectorSize
            if (off >= miniStream.size) break
            out.write(miniStream, off, minOf(miniSectorSize, miniStream.size - off))
            s = miniFat.getOrElse(s) { -2 }
        }
        return out.toByteArray().let { if (it.size > e.size) it.copyOf(e.size.toInt()) else it }
    }
}

/** Parsers for legacy binary Office documents. They extract text, tables and basic formatting. */
object LegacyOffice {

    private val cp1252: Charset = Charset.forName("windows-1252")

    private fun le(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

    // ================================================================ Word 97-2003 (.doc)
    private class Piece(val cpStart: Int, val cpEnd: Int, val fc: Int, val compressed: Boolean)

    /** Formatting runs (FC range -> grpprl) read from formatted disk pages (FKPs). */
    private class FkpRuns(val starts: IntArray, val ends: IntArray, val grpprls: Array<ByteArray>) {
        fun at(fc: Int): ByteArray? {
            var lo = 0; var hi = starts.size - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                when {
                    fc < starts[mid] -> hi = mid - 1
                    fc >= ends[mid] -> lo = mid + 1
                    else -> return grpprls[mid]
                }
            }
            return null
        }
    }

    private fun readFkps(wd: ByteArray, table: ByteArray, fcPlc: Int, lcbPlc: Int, papx: Boolean): FkpRuns {
        val starts = mutableListOf<Int>(); val ends = mutableListOf<Int>(); val gs = mutableListOf<ByteArray>()
        if (lcbPlc <= 4 || fcPlc < 0 || fcPlc + lcbPlc > table.size) return FkpRuns(IntArray(0), IntArray(0), emptyArray())
        val t = le(table); val n = (lcbPlc - 4) / 8
        for (i in 0 until n) {
            val pn = t.getInt(fcPlc + (n + 1) * 4 + i * 4) and 0x3FFFFF
            val base = pn * 512
            if (base + 512 > wd.size) continue
            val w = le(wd)
            val crun = wd[base + 511].toInt() and 0xFF
            for (k in 0 until crun) {
                val fcS = w.getInt(base + k * 4); val fcE = w.getInt(base + (k + 1) * 4)
                val bx = if (papx) wd[base + (crun + 1) * 4 + k * 13].toInt() and 0xFF else wd[base + (crun + 1) * 4 + k].toInt() and 0xFF
                var g = ByteArray(0)
                if (bx != 0) {
                    val o = base + bx * 2
                    if (papx) {
                        var cb = wd[o].toInt() and 0xFF; var start = o + 1
                        if (cb == 0) { cb = wd[o + 1].toInt() and 0xFF; start = o + 2; cb *= 2 } else cb = cb * 2 - 1
                        if (start + cb <= wd.size) g = wd.copyOfRange(start, start + cb)
                    } else {
                        val cb = wd[o].toInt() and 0xFF
                        if (o + 1 + cb <= wd.size) g = wd.copyOfRange(o + 1, o + 1 + cb)
                    }
                }
                starts += fcS; ends += fcE; gs += g
            }
        }
        val idx = starts.indices.sortedBy { starts[it] }
        return FkpRuns(IntArray(idx.size) { starts[idx[it]] }, IntArray(idx.size) { ends[idx[it]] }, Array(idx.size) { gs[idx[it]] })
    }

    /** Iterates the SPRMs of a grpprl as (sprm, operand offset, operand length). */
    private inline fun sprms(g: ByteArray, from: Int, f: (Int, Int, Int) -> Unit) {
        var p = from
        while (p + 2 <= g.size) {
            val sprm = (g[p].toInt() and 0xFF) or ((g[p + 1].toInt() and 0xFF) shl 8)
            p += 2
            val len = when (sprm shr 13) {
                0, 1 -> 1; 2, 4, 5 -> 2; 3 -> 4; 7 -> 3
                else -> if (sprm == 0xD608 || sprm == 0xC615) { if (p + 2 > g.size) return
                    ((g[p].toInt() and 0xFF) or ((g[p + 1].toInt() and 0xFF) shl 8)) + 1 } // length includes its own size bytes
                    else { if (p >= g.size) return; (g[p].toInt() and 0xFF) + 1 }
            }
            if (p + len > g.size) return
            f(sprm, p, len)
            p += len
        }
    }

    private val icoColors = intArrayOf(0, 0xFF000000.toInt(), 0xFF0000FF.toInt(), 0xFF00FFFF.toInt(), 0xFF00FF00.toInt(), 0xFFFF00FF.toInt(),
        0xFFFF0000.toInt(), 0xFFFFFF00.toInt(), 0xFFFFFFFF.toInt(), 0xFF000080.toInt(), 0xFF008080.toInt(), 0xFF008000.toInt(),
        0xFF800080.toInt(), 0xFF800000.toInt(), 0xFF808000.toInt(), 0xFF808080.toInt(), 0xFFC0C0C0.toInt())

    private data class ParaProps(val inTable: Boolean, val ttp: Boolean, val istd: Int, val align: Int, val list: Boolean, val indent: Int, val breakBefore: Boolean = false)

    private fun paraProps(g: ByteArray?): ParaProps {
        if (g == null || g.size < 2) return ParaProps(false, false, 0, 0, false, 0)
        val istd = (g[0].toInt() and 0xFF) or ((g[1].toInt() and 0xFF) shl 8)
        var inTable = false; var ttp = false; var align = 0; var list = false; var indent = 0; var breakBefore = false
        sprms(g, 2) { s, o, _ ->
            when (s) {
                0x2416 -> inTable = g[o].toInt() != 0
                0x2417 -> ttp = g[o].toInt() != 0
                0x6649 -> if (le(g).getInt(o) > 1) inTable = true // sprmPItap: nesting depth
                0x244C -> ttp = g[o].toInt() != 0 || ttp // sprmPFInnerTtp
                0x2403, 0x2461 -> align = (g[o].toInt() and 0xFF).let { if (it in 0..3) it else 0 }
                0x460B -> list = ((g[o].toInt() and 0xFF) or ((g[o + 1].toInt() and 0xFF) shl 8)) != 0
                0x840F, 0x845E -> indent = (le(g).getShort(o).toInt() / 360).coerceIn(0, 8)
                0x2407 -> breakBefore = g[o].toInt() != 0 // sprmPFPageBreakBefore
            }
        }
        return ParaProps(inTable, ttp, istd, align, list, indent, breakBefore)
    }

    private data class CharProps(val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false, val strike: Boolean = false,
                                 val size: Float? = null, val color: Int? = null, val pic: Int = -1, val hidden: Boolean = false, val special: Boolean = false)

    private fun charProps(g: ByteArray?): CharProps {
        if (g == null) return CharProps()
        var c = CharProps()
        sprms(g, 0) { s, o, _ ->
            val v = g[o].toInt() and 0xFF
            c = when (s) {
                0x0835 -> c.copy(bold = v == 1 || v == 0x81)
                0x0836 -> c.copy(italic = v == 1 || v == 0x81)
                0x0837 -> c.copy(strike = v == 1 || v == 0x81)
                0x083C -> c.copy(hidden = v == 1 || v == 0x81)
                0x2A3E -> c.copy(underline = v != 0)
                0x4A43 -> c.copy(size = (le(g).getShort(o).toInt() and 0xFFFF) / 2f)
                0x2A42 -> c.copy(color = icoColors.getOrNull(v)?.takeIf { it != 0 && it != 0xFF000000.toInt() })
                0x6870 -> c.copy(color = if (g[o + 3].toInt() and 0xFF == 0xFF) null else
                    (0xFF000000.toInt() or ((g[o].toInt() and 0xFF) shl 16) or ((g[o + 1].toInt() and 0xFF) shl 8) or (g[o + 2].toInt() and 0xFF)).takeIf { it != 0xFF000000.toInt() })
                0x6A03 -> c.copy(pic = le(g).getInt(o))
                0x0855 -> c.copy(special = v != 0)
                else -> c
            }
        }
        return c
    }

    /** Pulls a JPEG or PNG out of a picture's PICFAndOfficeArtData block in the Data stream. */
    private fun docPicture(dataStream: ByteArray?, offset: Int): ByteArray? {
        if (dataStream == null || offset < 0 || offset + 6 > dataStream.size) return null
        val lcb = le(dataStream).getInt(offset)
        val end = if (lcb in 7..(dataStream.size - offset)) offset + lcb else return null
        var i = offset
        while (i < end - 8) {
            val b0 = dataStream[i].toInt() and 0xFF
            if (b0 == 0x89 && dataStream[i + 1] == 'P'.code.toByte() && dataStream[i + 2] == 'N'.code.toByte() && dataStream[i + 3] == 'G'.code.toByte())
                return dataStream.copyOfRange(i, end)
            if (b0 == 0xFF && (dataStream[i + 1].toInt() and 0xFF) == 0xD8 && (dataStream[i + 2].toInt() and 0xFF) == 0xFF)
                return dataStream.copyOfRange(i, end)
            i++
        }
        return null
    }

    fun parseDoc(f: File): OfficeDoc {
        val cf = CompoundFile(f)
        val wd = cf.read("WordDocument") ?: throw IOException("Not a Word document")
        val w = le(wd)
        val flags = w.getShort(0x0A).toInt()
        if (flags and 0x0100 != 0) throw UnsupportedOperationException("Password-protected Word documents are not supported")
        val table = cf.read(if (flags and 0x0200 != 0) "1Table" else "0Table") ?: throw IOException("Missing table stream")
        val dataStream = cf.read("Data")
        val csw = w.getShort(32).toInt() and 0xFFFF
        val lwPos = 34 + csw * 2
        val cslw = w.getShort(lwPos).toInt() and 0xFFFF
        val ccpText = w.getInt(lwPos + 2 + 3 * 4)
        val fcPos = lwPos + 2 + cslw * 4 + 2
        fun fcLcb(i: Int) = w.getInt(fcPos + i * 8) to w.getInt(fcPos + i * 8 + 4)
        val (fcClx, lcbClx) = fcLcb(33)
        val pieces = mutableListOf<Piece>()
        if (lcbClx > 0 && fcClx >= 0 && fcClx + lcbClx <= table.size) {
            val t = le(table)
            var pos = fcClx
            while (pos < fcClx + lcbClx && table[pos].toInt() == 1) pos += 3 + (t.getShort(pos + 1).toInt() and 0xFFFF) // skip Prc
            if (pos < table.size && table[pos].toInt() == 2) {
                val lcb = t.getInt(pos + 1); val base = pos + 5; val n = (lcb - 4) / 12
                for (i in 0 until n) {
                    val fcRaw = t.getInt(base + (n + 1) * 4 + i * 8 + 2)
                    pieces += Piece(t.getInt(base + i * 4), t.getInt(base + (i + 1) * 4), fcRaw and 0x3FFFFFFF, fcRaw and 0x40000000 != 0)
                }
            }
        }
        if (pieces.isEmpty()) {
            val fcMin = w.getInt(0x18); val fcMac = w.getInt(0x1C)
            if (fcMin in 0 until fcMac && fcMac <= wd.size) pieces += Piece(0, fcMac - fcMin, fcMin * 2, true)
        }
        val (fcChp, lcbChp) = fcLcb(12); val (fcPap, lcbPap) = fcLcb(13)
        val chpx = readFkps(wd, table, fcChp, lcbChp, papx = false)
        val papx = readFkps(wd, table, fcPap, lcbPap, papx = true)

        // Walk characters in CP order, building paragraphs with their runs.
        val blocks = mutableListOf<Block>()
        var runs = mutableListOf<Run>(); val cur = StringBuilder(); var curProps: CharProps? = null
        var tableRows: MutableList<MutableList<String>>? = null; var tableStyles: MutableList<MutableList<CellStyle>>? = null
        var row = mutableListOf<String>(); var rowSt = mutableListOf<CellStyle>(); val cell = StringBuilder(); var cellBold = true
        val fields = ArrayDeque<Boolean>() // true while in a field instruction
        val images = mutableListOf<Block>()
        fun flushRun() { if (cur.isNotEmpty()) { val p = curProps ?: CharProps()
            runs += Run(cur.toString(), p.bold, p.italic, p.underline, p.strike, p.size, p.color); cur.clear() } }
        fun endTable() {
            if (tableRows != null && tableRows!!.isNotEmpty()) blocks += Block.Table(tableRows!!.map { it.toList() }, null, tableStyles!!.map { it.toList() })
            tableRows = null; tableStyles = null
        }
        fun endParagraph(fc: Int, mark: Char) {
            flushRun()
            val pp = paraProps(papx.at(fc))
            val text = runs.joinToString("") { it.text }
            if (pp.inTable || mark == '\u0007') {
                if (tableRows == null) { tableRows = mutableListOf(); tableStyles = mutableListOf() }
                if (pp.ttp) { // end of row
                    if (row.isNotEmpty()) { tableRows!!.add(row); tableStyles!!.add(rowSt) }
                    row = mutableListOf(); rowSt = mutableListOf()
                } else {
                    if (cell.isNotEmpty() && text.isNotEmpty()) cell.append('\n')
                    cell.append(text)
                    if (text.isNotBlank() && !runs.filter { it.text.isNotBlank() }.all { it.bold }) cellBold = false
                    if (mark == '\u0007') { row += cell.toString().trim(); rowSt += CellStyle(bold = cell.isNotBlank() && cellBold); cell.clear(); cellBold = true }
                }
            } else {
                endTable()
                if (pp.breakBefore && blocks.isNotEmpty() && blocks.last() !is Block.PageBreak) blocks += Block.PageBreak
                val heading = if (pp.istd in 1..9) pp.istd else 0
                val bulletText = text.trimStart()
                val looksBullet = bulletText.isNotEmpty() && bulletText[0] in "•·\uF0B7\uF0A7"
                val list = pp.list || looksBullet
                val cleanRuns = if (looksBullet) runs.mapIndexed { i, r -> if (i == 0) r.copy(text = r.text.trimStart().drop(1).trimStart()) else r } else runs.toList()
                blocks += Block.Para(cleanRuns, heading, pp.align, list, if (list) "•" else null, pp.indent)
                blocks += images; images.clear()
            }
            runs = mutableListOf()
        }
        var picPending = -1
        for (pc in pieces) {
            if (pc.cpStart >= ccpText) break
            val end = minOf(pc.cpEnd, ccpText)
            for (cp in pc.cpStart until end) {
                val fc = if (pc.compressed) pc.fc / 2 + (cp - pc.cpStart) else pc.fc + (cp - pc.cpStart) * 2
                if (pc.compressed && fc >= wd.size || !pc.compressed && fc + 1 >= wd.size) break
                val ch = if (pc.compressed) String(wd, fc, 1, cp1252)[0] else ((wd[fc].toInt() and 0xFF) or ((wd[fc + 1].toInt() and 0xFF) shl 8)).toChar()
                when (ch.code) {
                    0x13 -> { fields.addLast(true); continue }
                    0x14 -> { if (fields.isNotEmpty()) { fields.removeLast(); fields.addLast(false) }; continue }
                    0x15 -> { fields.removeLastOrNull(); continue }
                }
                if (fields.any { it }) continue
                val props = charProps(chpx.at(fc))
                if (props.hidden && ch != '\r' && ch != '\u0007') continue
                when (ch) {
                    '\r', '\u0007' -> endParagraph(fc, ch)
                    '\u000C' -> { endParagraph(fc, '\r'); endTable(); blocks += Block.PageBreak }
                    '\u0001', '\u0008' -> if (props.pic >= 0 && props.pic != picPending) {
                        picPending = props.pic
                        docPicture(dataStream, props.pic)?.let { images += Block.Image(it) }
                    }
                    else -> {
                        val c = when (ch.code) { 0x0B -> '\n'; 0x1E -> '-'; 0x1F, 0x02, 0x05 -> null; 0xA0 -> ' '; 0x09 -> '\t'; else -> if (ch.code < 0x20) null else ch }
                        if (c != null) {
                            val norm = props.copy(pic = -1, hidden = false, special = false)
                            if (norm != curProps) { flushRun(); curProps = norm }
                            cur.append(c)
                        }
                    }
                }
            }
        }
        if (cur.isNotEmpty() || runs.isNotEmpty()) { flushRun(); blocks += Block.Para(runs.toList()) }
        endTable()
        blocks += images
        // Collapse long runs of empty paragraphs.
        val out = mutableListOf<Block>(); var empties = 0
        for (b in blocks) { if (b is Block.Para && b.text.isBlank()) { if (++empties > 1) continue } else empties = 0; out += b }
        while (out.lastOrNull() is Block.PageBreak || (out.lastOrNull() as? Block.Para)?.text?.isBlank() == true) out.removeAt(out.size - 1)
        return OfficeDoc(f.nameWithoutExtension, out)
    }

    // ================================================================ Excel 97-2003 (.xls)
    private class XlsSheet(val name: String, val offset: Int, val visible: Boolean)

    /** Concatenates a record and its CONTINUE records, remembering where each part starts (strings restart there). */
    private class Rec(val type: Int, val data: ByteArray, val breaks: List<Int>)

    private fun records(wb: ByteArray, from: Int): Sequence<Pair<Int, Rec>> = sequence {
        var pos = from
        while (pos + 4 <= wb.size) {
            val type = (wb[pos].toInt() and 0xFF) or ((wb[pos + 1].toInt() and 0xFF) shl 8)
            val len = (wb[pos + 2].toInt() and 0xFF) or ((wb[pos + 3].toInt() and 0xFF) shl 8)
            val start = pos
            if (pos + 4 + len > wb.size) break
            val out = java.io.ByteArrayOutputStream(); out.write(wb, pos + 4, len)
            val breaks = mutableListOf<Int>()
            pos += 4 + len
            // Merge CONTINUE (0x003C) records for SST and string-bearing records.
            while (pos + 4 <= wb.size && type in setOf(0x00FC, 0x0207, 0x0204, 0x041E)) {
                val t2 = (wb[pos].toInt() and 0xFF) or ((wb[pos + 1].toInt() and 0xFF) shl 8)
                if (t2 != 0x003C) break
                val l2 = (wb[pos + 2].toInt() and 0xFF) or ((wb[pos + 3].toInt() and 0xFF) shl 8)
                if (pos + 4 + l2 > wb.size) break
                breaks += out.size(); out.write(wb, pos + 4, l2); pos += 4 + l2
            }
            yield(start to Rec(type, out.toByteArray(), breaks))
            if (type == 0x000A && from != 0) break // EOF of a sheet substream
        }
    }

    /** Reads an XLUnicodeRichExtendedString / XLUnicodeString starting at [pos]; handles CONTINUE boundaries. */
    private class StrReader(val d: ByteArray, val breaks: List<Int>) {
        var pos = 0
        fun u8() = d[pos++].toInt() and 0xFF
        fun u16(): Int { val v = (d[pos].toInt() and 0xFF) or ((d[pos + 1].toInt() and 0xFF) shl 8); pos += 2; return v }
        fun i32(): Int { val v = le(d).getInt(pos); pos += 4; return v }
        fun str(cchLen16: Boolean = true, rich: Boolean = true): String {
            val cch = if (cchLen16) u16() else u8()
            var flags = u8()
            var runs = 0; var ext = 0
            if (rich && flags and 0x08 != 0) runs = u16()
            if (rich && flags and 0x04 != 0) ext = i32()
            val sb = StringBuilder()
            var remaining = cch
            while (remaining > 0 && pos < d.size) {
                val nextBreak = breaks.firstOrNull { it > pos } ?: d.size
                val high = flags and 0x01 != 0
                val avail = (nextBreak - pos) / (if (high) 2 else 1)
                val n = minOf(remaining, avail)
                if (n <= 0) { flags = u8(); continue }
                sb.append(if (high) String(d, pos, n * 2, Charsets.UTF_16LE) else String(d, pos, n, Charsets.ISO_8859_1))
                pos += n * (if (high) 2 else 1); remaining -= n
                if (remaining > 0 && pos == nextBreak && pos < d.size) flags = u8() // continue record repeats the flags byte
            }
            pos += runs * 4 + ext
            return sb.toString()
        }
    }

    private fun rk(v: Int): Double {
        val d = if (v and 0x02 != 0) (v shr 2).toDouble() else java.lang.Double.longBitsToDouble((v.toLong() and 0xFFFFFFFCL) shl 32)
        return if (v and 0x01 != 0) d / 100 else d
    }

    fun parseXls(f: File): OfficeDoc {
        val cf = CompoundFile(f)
        val wb = cf.read("Workbook") ?: cf.read("Book") ?: throw IOException("Not an Excel workbook")
        val sheets = mutableListOf<XlsSheet>()
        val sst = mutableListOf<String>()
        val formats = HashMap<Int, String>()
        val xfFmt = mutableListOf<Int>(); val xfFont = mutableListOf<Int>(); val xfAlign = mutableListOf<Int>()
        val fontBold = mutableListOf<Boolean>()
        var date1904 = false
        for ((_, r) in records(wb, 0)) {
            val d = r.data; val b = le(d)
            when (r.type) {
                0x002F -> throw UnsupportedOperationException("Password-protected Excel files are not supported")
                0x0022 -> if (d.size >= 2) date1904 = b.getShort(0).toInt() == 1
                0x0085 -> if (d.size >= 8) {
                    val sr = StrReader(d, r.breaks).apply { pos = 6 }
                    sheets += XlsSheet(sr.str(cchLen16 = false, rich = false), b.getInt(0), d[4].toInt() == 0 && d[5].toInt() == 0)
                }
                0x00FC -> {
                    val sr = StrReader(d, r.breaks).apply { pos = 8 }
                    val unique = b.getInt(4)
                    repeat(unique) { if (sr.pos < d.size) sst += runCatching { sr.str() }.getOrDefault("") }
                }
                0x041E -> if (d.size >= 5) formats[b.getShort(0).toInt() and 0xFFFF] = StrReader(d, r.breaks).apply { pos = 2 }.str(rich = false)
                0x0031 -> if (d.size >= 8) fontBold += (b.getShort(6).toInt() and 0xFFFF) >= 700
                0x00E0 -> if (d.size >= 8) {
                    xfFont += b.getShort(0).toInt() and 0xFFFF; xfFmt += b.getShort(2).toInt() and 0xFFFF
                    xfAlign += when (d[6].toInt() and 0x07) { 2 -> 1; 3 -> 2; 1 -> 0; else -> -1 }
                }
            }
        }
        fun fmtOf(xf: Int): String? = xfFmt.getOrNull(xf)?.let { formats[it] ?: NumFormat.builtInFormat(it) }
        fun bold(xf: Int): Boolean = xfFont.getOrNull(xf)?.let { fi -> fontBold.getOrNull(if (fi >= 4) fi - 1 else fi) } == true
        fun num(v: Double, xf: Int): String {
            val fmt = fmtOf(xf)
            val dv = if (date1904 && fmt != null && NumFormat.isDateFormat(fmt)) v + 1462 else v
            return NumFormat.format(dv, fmt)
        }
        val blocks = sheets.filter { it.visible }.map { sh ->
            val cells = HashMap<Long, Pair<String, CellStyle>>()
            val merges = mutableListOf<IntArray>()
            var maxR = -1; var maxC = -1
            var pendingFormula: Long? = null; var pendingXf = 0
            fun put(r: Int, c: Int, text: String, xf: Int, numeric: Boolean) {
                if (r > 65535 || c > 255) return
                val al = xfAlign.getOrElse(xf) { -1 }.let { if (it < 0 && numeric) 2 else it }
                cells[r.toLong() shl 20 or c.toLong()] = text to CellStyle(bold = bold(xf), align = al)
                if (text.isNotEmpty()) { maxR = maxOf(maxR, r); maxC = maxOf(maxC, c) }
            }
            for ((_, rec) in records(wb, sh.offset)) {
                val d = rec.data; val b = le(d)
                if (d.size < 6 && rec.type != 0x000A) continue
                when (rec.type) {
                    0x00FD -> put(b.getShort(0).toInt() and 0xFFFF, b.getShort(2).toInt() and 0xFFFF, sst.getOrElse(b.getInt(6)) { "" }, b.getShort(4).toInt() and 0xFFFF, false)
                    0x0203 -> put(b.getShort(0).toInt() and 0xFFFF, b.getShort(2).toInt() and 0xFFFF, num(b.getDouble(6), b.getShort(4).toInt() and 0xFFFF), b.getShort(4).toInt() and 0xFFFF, true)
                    0x027E -> put(b.getShort(0).toInt() and 0xFFFF, b.getShort(2).toInt() and 0xFFFF, num(rk(b.getInt(6)), b.getShort(4).toInt() and 0xFFFF), b.getShort(4).toInt() and 0xFFFF, true)
                    0x00BD -> {
                        val r = b.getShort(0).toInt() and 0xFFFF; val first = b.getShort(2).toInt() and 0xFFFF
                        val n = (d.size - 6) / 6
                        for (i in 0 until n) { val xf = b.getShort(4 + i * 6).toInt() and 0xFFFF; put(r, first + i, num(rk(b.getInt(6 + i * 6)), xf), xf, true) }
                    }
                    0x0204, 0x00D6 -> { val sr = StrReader(d, rec.breaks).apply { pos = 6 }
                        put(b.getShort(0).toInt() and 0xFFFF, b.getShort(2).toInt() and 0xFFFF, runCatching { sr.str(rich = false) }.getOrDefault(""), b.getShort(4).toInt() and 0xFFFF, false) }
                    0x0205 -> { val v = d[6].toInt(); val err = d[7].toInt() != 0
                        put(b.getShort(0).toInt() and 0xFFFF, b.getShort(2).toInt() and 0xFFFF, if (err) "#ERR" else if (v != 0) "TRUE" else "FALSE", b.getShort(4).toInt() and 0xFFFF, false) }
                    0x0006 -> if (d.size >= 14) {
                        val r = b.getShort(0).toInt() and 0xFFFF; val c = b.getShort(2).toInt() and 0xFFFF; val xf = b.getShort(4).toInt() and 0xFFFF
                        if ((b.getShort(12).toInt() and 0xFFFF) == 0xFFFF) when (d[6].toInt()) {
                            0 -> { pendingFormula = r.toLong() shl 20 or c.toLong(); pendingXf = xf }
                            1 -> put(r, c, if (d[8].toInt() != 0) "TRUE" else "FALSE", xf, false)
                            2 -> put(r, c, "#ERR", xf, false)
                        } else put(r, c, num(b.getDouble(6), xf), xf, true)
                    }
                    0x0207 -> pendingFormula?.let { key ->
                        val s = runCatching { StrReader(d, rec.breaks).str(rich = false) }.getOrDefault("")
                        put((key shr 20).toInt(), (key and 0xFFFFF).toInt(), s, pendingXf, false); pendingFormula = null
                    }
                    0x00E5 -> { val n = b.getShort(0).toInt() and 0xFFFF
                        for (i in 0 until n) { val o = 2 + i * 8; if (o + 8 > d.size) break
                            merges += intArrayOf(b.getShort(o).toInt() and 0xFFFF, b.getShort(o + 4).toInt() and 0xFFFF, b.getShort(o + 2).toInt() and 0xFFFF, b.getShort(o + 6).toInt() and 0xFFFF) } }
                }
            }
            if (maxR < 0) return@map Block.Table(emptyList(), sh.name)
            maxR = minOf(maxR, 4999); maxC = minOf(maxC, 99)
            val rows = List(maxR + 1) { r -> List(maxC + 1) { c -> cells[r.toLong() shl 20 or c.toLong()]?.first ?: "" } }
            val sts = MutableList(maxR + 1) { r -> MutableList(maxC + 1) { c -> cells[r.toLong() shl 20 or c.toLong()]?.second ?: CellStyle() } }
            for (m in merges) {
                val (r1, c1, r2, c2) = m.toList()
                if (r1 > maxR || c1 > maxC) continue
                for (r in r1..minOf(r2, maxR)) for (c in c1..minOf(c2, maxC)) if (r != r1 || c != c1) sts[r][c] = sts[r][c].copy(hidden = true)
                sts[r1][c1] = sts[r1][c1].copy(colSpan = minOf(c2, maxC) - c1 + 1, rowSpan = minOf(r2, maxR) - r1 + 1)
            }
            Block.Table(rows, sh.name, sts)
        }
        return OfficeDoc(f.nameWithoutExtension, blocks, landscape = true)
    }

    // ================================================================ PowerPoint 97-2003 (.ppt)
    private class PptRec(val type: Int, val instance: Int, val start: Int, val len: Int, val container: Boolean)

    private fun pptRecords(d: ByteArray, from: Int, to: Int): List<PptRec> {
        val out = mutableListOf<PptRec>(); var pos = from; val b = le(d)
        while (pos + 8 <= to) {
            val verInst = b.getShort(pos).toInt() and 0xFFFF
            val type = b.getShort(pos + 2).toInt() and 0xFFFF
            val len = b.getInt(pos + 4)
            if (len < 0 || pos + 8 + len > to) break
            out += PptRec(type, verInst shr 4, pos + 8, len, verInst and 0x0F == 0x0F)
            pos += 8 + len
        }
        return out
    }

    private fun pptText(d: ByteArray, r: PptRec): String? = when (r.type) {
        0x0FA0 -> String(d, r.start, r.len, Charsets.UTF_16LE)
        0x0FA8 -> String(d, r.start, r.len, cp1252)
        else -> null
    }

    fun parsePpt(f: File): OfficeDoc {
        val cf = CompoundFile(f)
        val d = cf.read("PowerPoint Document") ?: throw IOException("Not a PowerPoint file")
        if (cf.streams.containsKey("EncryptedSummary")) throw UnsupportedOperationException("Password-protected PowerPoint files are not supported")
        data class TextBox(val type: Int, val text: String)
        val fromList = mutableListOf<MutableList<TextBox>>()
        val fromSlides = mutableListOf<MutableList<TextBox>>()
        // Walk the record tree. Slide text normally lives in SlideListWithText; newer writers keep it in the slide drawing.
        fun walk(from: Int, to: Int, inSlideList: Boolean, inSlide: Boolean, depth: Int) {
            if (depth > 12) return
            var curType = 1
            for (r in pptRecords(d, from, to)) {
                when {
                    r.type == 0x0FF0 -> walk(r.start, r.start + r.len, r.instance == 0, false, depth + 1)
                    r.type == 0x03EE -> { fromSlides += mutableListOf<TextBox>(); walk(r.start, r.start + r.len, false, true, depth + 1) }
                    r.type in setOf(0x03F8, 0x03F0, 0x0FC9) -> {} // masters, notes, handout
                    r.container -> walk(r.start, r.start + r.len, inSlideList, inSlide, depth + 1)
                    r.type == 0x03F3 && inSlideList -> fromList += mutableListOf<TextBox>()
                    r.type == 0x0F9F -> curType = le(d).getInt(r.start)
                    else -> pptText(d, r)?.let { t ->
                        if (inSlideList) fromList.lastOrNull()?.add(TextBox(curType, t))
                        else if (inSlide) fromSlides.lastOrNull()?.add(TextBox(curType, t))
                    }
                }
            }
        }
        walk(0, d.size, false, false, 0)
        val source = if (fromList.sumOf { it.size } >= fromSlides.sumOf { it.size }) fromList else fromSlides
        val pictures = cf.read("Pictures")?.let { extractPictures(it) } ?: emptyList()
        val slides = source.mapIndexed { i, boxes ->
            val blocks = mutableListOf<Block>()
            boxes.forEach { tb ->
                val isTitle = tb.type == 0 || tb.type == 6
                tb.text.split('\r', '\u000B').filter { it.isNotBlank() }.forEach { line ->
                    blocks += Block.Para(listOf(Run(line.trim(), bold = isTitle, sizePt = if (isTitle) 32f else 20f)), heading = if (isTitle) 2 else 0,
                        bullet = !isTitle && tb.type in setOf(1, 7), label = if (!isTitle && tb.type in setOf(1, 7)) "•" else null)
                }
            }
            Block.Slide(i + 1, blocks, layoutSlide(blocks))
        }.toMutableList()
        if (pictures.isNotEmpty()) {
            // Picture placement is not mapped; show the presentation's images on a closing page.
            val imgs = pictures.map { Block.Image(it) }
            slides += Block.Slide(slides.size + 1, imgs, gridShapes(pictures))
        }
        return OfficeDoc(f.nameWithoutExtension, slides, landscape = true, pageWPt = 720f, pageHPt = 540f,
            note = "Legacy .ppt: slide text is shown with a simple layout; images are collected at the end.")
    }

    /** A simple title + body layout for slides that only have text. */
    private fun layoutSlide(blocks: List<Block>): List<Shape> {
        val title = blocks.filterIsInstance<Block.Para>().filter { it.heading > 0 }
        val body = blocks.filterIsInstance<Block.Para>().filter { it.heading == 0 }
        val out = mutableListOf<Shape>()
        if (title.isNotEmpty()) out += Shape(.06f, .05f, .88f, .18f, title.map { it.copy(heading = 0, align = if (body.isEmpty()) 1 else 0) }, anchor = 1)
        if (body.isNotEmpty()) out += Shape(.06f, if (title.isEmpty()) .08f else .26f, .88f, if (title.isEmpty()) .84f else .68f, body)
        return out
    }

    private fun gridShapes(images: List<ByteArray>): List<Shape> {
        val n = images.size.coerceAtMost(12); val cols = Math.ceil(Math.sqrt(n.toDouble())).toInt().coerceAtLeast(1)
        val rows = (n + cols - 1) / cols
        return images.take(12).mapIndexed { i, b ->
            val cw = .9f / cols; val ch = .9f / rows
            Shape(.05f + (i % cols) * cw, .05f + (i / cols) * ch, cw * .95f, ch * .95f, image = b)
        }
    }

    /** Extracts JPEG and PNG blips from the "Pictures" stream. */
    private fun extractPictures(d: ByteArray): List<ByteArray> {
        val out = mutableListOf<ByteArray>()
        for (r in pptRecords(d, 0, d.size)) {
            val isJpeg = r.type == 0xF01D || r.type == 0xF02A; val isPng = r.type == 0xF01E
            if (!isJpeg && !isPng) continue
            // Header: one or two 16-byte UIDs then a tag byte.
            val twoUids = when (r.instance) { 0x46B, 0x6E3, 0x6E1 -> true; else -> false }
            val skip = 16 + (if (twoUids) 16 else 0) + 1
            if (r.len > skip) out += d.copyOfRange(r.start + skip, r.start + r.len)
            if (out.size >= 40) break
        }
        return out
    }
}
