package com.docuflow.pdf.pdf

import android.graphics.Bitmap
import android.graphics.Color
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.*
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.*
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Real text editing. The characters of the changed lines are taken out of the page's content stream (other
 * text keeps its exact place) and the new text is written as real, selectable text in the same font, size,
 * colour, line spacing and alignment. Lines that did not change are not touched. When the original font
 * lacks a character, the closest bundled font (sans, serif or mono, in the same weight and slant) is used.
 */
object PdfTextEdit {
    class Result(
        val changed: Boolean,
        /** The paragraph was text recognised on a scanned picture: the new text had to be written over the picture. */
        val scan: Boolean = false,
        /** Characters no available font could write. */
        val dropped: String = "",
    )

    class TextMovedException : Exception("The text on this page changed. Please tap it again.")

    /**
     * Replaces the text of paragraph [blockIndex] of page [pageIndex] (whose text was [oldText]) with [newText]
     * and writes the document to [out]. [render] draws the shown page at a pixel width; it is only needed for scans.
     */
    fun edit(src: File, out: File, pageIndex: Int, blockIndex: Int, oldText: String, newText: String,
             password: String? = null, render: ((Int, Int) -> Bitmap?)? = null): Result {
        open(src, password).use { doc ->
            val page = doc.getPage(pageIndex)
            val blocks = PdfTextLayout.page(doc, pageIndex)
            val b = blocks.getOrNull(blockIndex)?.takeIf { it.editText == oldText } ?: blocks.firstOrNull { it.editText == oldText }
                ?: throw TextMovedException()
            val fonts = Fonts(doc)
            val plan = TextPlans.edit(b, newText, fonts, Space.of(b, blocks)) ?: return Result(false)
            val gone = plan.removeLines.flatMap { b.lines[it].glyphs }
            val failed = TextOps.removeGlyphs(doc, page, gone)
            val cover = b.invisible || failed.isNotEmpty()
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                val painter = Painter(cs, fonts, b.frame)
                var ink: Int? = null
                if (cover) {
                    val bmp = render?.let { r -> runCatching { r(pageIndex, (PageGeom(page).width * 2).toInt().coerceIn(200, 2400)) }.getOrNull() }
                    val (bg, fg) = Colours.sample(bmp, b)
                    if (b.invisible) ink = fg
                    painter.cover(plan.coverRect(b), bg)
                    bmp?.recycle()
                }
                plan.lines.forEach { painter.line(it, ink) }
            }
            if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
            doc.save(out)
            return Result(true, b.invisible, fonts.dropped.toString())
        }
    }

    private fun open(src: File, password: String?) = if (password.isNullOrEmpty()) PDDocument.load(src) else PDDocument.load(src, password)
}

/** Taking characters out of content streams. */
internal object TextOps {
    private val textOps = setOf("Tj", "TJ", "'", "\"")

    /**
     * Rewrites the page (and the form XObjects it draws) without [remove]; every other character keeps its place.
     * Returns the characters that could not be taken out.
     */
    fun removeGlyphs(doc: PDDocument, page: PDPage, remove: Collection<Glyph>): Set<Glyph> {
        if (remove.isEmpty()) return emptySet()
        val failed = HashSet<Glyph>()
        val pageTokens = tokens { PDFStreamParser(page) } ?: return remove.toSet()
        val byOwner = remove.groupBy { it.owner }
        val renames = HashMap<Int, COSName>()
        for ((owner, list) in byOwner) {
            if (owner.isEmpty()) continue
            // Only forms drawn by the page itself are rewritten: the page gets its own copy, others using the form keep theirs.
            val doOp = owner.toIntOrNull()
            val name = doOp?.let { operandsOf(pageTokens, it)?.lastOrNull() as? COSName }
            val form = name?.let { runCatching { page.resources?.getXObject(it) as? PDFormXObject }.getOrNull() }
            val formTokens = form?.let { f -> tokens { PDFStreamParser(f) } }
            if (form == null || formTokens == null) { failed += list; continue }
            val formFailed = HashSet<Glyph>()
            val rewritten = rewrite(formTokens, index(list), emptyMap(), formFailed)
            if (formFailed.size == list.size) { failed += list; continue }
            failed += formFailed
            val copy = doc.document.createCOSStream()
            for ((k, v) in form.cosObject.entrySet()) if (k != COSName.LENGTH && k != COSName.FILTER && k != COSName.DECODE_PARMS) copy.setItem(k, v)
            copy.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(rewritten) }
            renames[doOp] = page.resources.add(PDFormXObject(copy), "Fm")
        }
        val own = byOwner[""] ?: emptyList()
        if (own.isEmpty() && renames.isEmpty()) return failed
        val out = rewrite(pageTokens, index(own), renames, failed)
        val stream = PDStream(doc)
        stream.createOutputStream(COSName.FLATE_DECODE).use { os -> ContentStreamWriter(os).writeTokens(out) }
        page.setContents(stream)
        return failed
    }

    private fun index(list: List<Glyph>) = list.groupBy { it.op }.mapValues { (_, v) -> v.associateBy { it.index } }

    private fun tokens(parser: () -> PDFStreamParser): List<Any>? = runCatching {
        val p = parser(); val out = ArrayList<Any>()
        while (true) out.add(p.parseNextToken() ?: break)
        out
    }.getOrNull()

    private fun operandsOf(tokens: List<Any>, op: Int): List<Any>? {
        var i = -1; val operands = ArrayList<Any>()
        for (t in tokens) {
            if (t !is Operator) { operands += t; continue }
            i++
            if (i == op) return operands
            operands.clear()
        }
        return null
    }

    private fun rewrite(tokens: List<Any>, gone: Map<Int, Map<Int, Glyph>>, renames: Map<Int, COSName>, failed: MutableSet<Glyph>): List<Any> {
        val out = ArrayList<Any>(tokens.size)
        var opIndex = -1
        val operands = ArrayList<Any>()
        for (tk in tokens) {
            if (tk !is Operator) { operands += tk; continue }
            opIndex++
            renames[opIndex]?.let { n -> if (tk.name == "Do" && operands.isNotEmpty()) operands[operands.lastIndex] = n }
            val g = gone[opIndex]
            val replaced = if (g == null) null else if (tk.name in textOps) replace(tk, operands, g) else null
            if (g != null && replaced == null) failed += g.values
            if (replaced != null) out.addAll(replaced) else { out.addAll(operands); out.add(tk) }
            operands.clear()
        }
        out.addAll(operands)
        return out
    }

    /** The text operator with the given characters replaced by moves of the same width. Null if it could not be read. */
    private fun replace(tk: Operator, operands: List<Any>, gone: Map<Int, Glyph>): List<Any>? {
        val font = gone.values.first().font
        val strings: List<Any> = if (tk.name == "TJ") (operands.lastOrNull() as? COSArray)?.toList() ?: return null
            else listOf(operands.lastOrNull() as? COSString ?: return null)
        val arr = COSArray()
        var k = 0; var hits = 0
        for (el in strings) {
            if (el !is COSString) { arr.add(el as COSBase); continue }
            val bytes = el.bytes; val input = ByteArrayInputStream(bytes)
            var segStart = 0
            while (input.available() > 0) {
                val before = bytes.size - input.available()
                val code = try { font.readCode(input) } catch (_: Exception) { return null }
                val pos = bytes.size - input.available()
                val g = gone[k]
                if (g != null) {
                    if (before > segStart) arr.add(COSString(bytes.copyOfRange(segStart, before)))
                    val space = pos - before == 1 && code == 32
                    val tfs = if (g.fontSize != 0f) g.fontSize else 1f
                    arr.add(COSFloat(-(g.advance * 1000f + (g.charSpacing + if (space) g.wordSpacing else 0f) / tfs * 1000f)))
                    segStart = pos; hits++
                }
                k++
            }
            if (segStart < bytes.size) arr.add(COSString(bytes.copyOfRange(segStart, bytes.size)))
        }
        if (hits != gone.size) return null
        val res = ArrayList<Any>()
        when (tk.name) {
            "'" -> res.add(Operator.getOperator("T*"))
            "\"" -> { res.add(operands[0]); res.add(Operator.getOperator("Tw")); res.add(operands[1]); res.add(Operator.getOperator("Tc")); res.add(Operator.getOperator("T*")) }
        }
        res.add(arr); res.add(Operator.getOperator("TJ"))
        return res
    }
}

/** Fonts for new text: the original font when it can write every character, otherwise a bundled look-alike. */
internal class Fonts(private val doc: PDDocument) {
    private val bundled = HashMap<String, PDFont>()
    private val can = HashMap<PDFont, HashMap<Int, Boolean>>()
    private val reverse = HashMap<PDFont, Map<String, ByteArray>>()
    val dropped = StringBuilder()

    fun fallback(st: Style): PDFont {
        val fam = when (st.family) { FontFamily.SERIF -> "Serif"; FontFamily.MONO -> "Mono"; else -> "Sans" }
        val v = when { st.bold && st.italic -> "BoldItalic"; st.bold -> "Bold"; st.italic -> "Italic"; else -> "Regular" }
        val key = "Liberation$fam-$v"
        return bundled.getOrPut(key) { PDFBoxResourceLoader.getStream("fonts/$key.ttf").use { PDType0Font.load(doc, it, true) } }
    }

    /** The font to write [word] in. */
    fun fontFor(word: String, st: Style): PDFont = if (canWrite(st.font, word)) st.font else fallback(st)

    fun canWrite(font: PDFont, s: String): Boolean {
        var i = 0
        while (i < s.length) { val cp = s.codePointAt(i); if (!drawable(font, cp)) return false; i += Character.charCount(cp) }
        return true
    }

    /** [s] without the characters neither the original nor the bundled font can write. */
    fun clean(s: String, st: Style): String {
        val sb = StringBuilder(); var i = 0
        while (i < s.length) {
            val raw = s.codePointAt(i)
            val cp = if (raw == '\t'.code || raw == 0xA0 || raw == '\r'.code) ' '.code else raw
            if (cp == ' '.code || cp == '\n'.code || drawable(st.font, cp) || drawable(fallback(st), cp)) sb.appendCodePoint(cp)
            else dropped.appendCodePoint(cp)
            i += Character.charCount(raw)
        }
        return sb.toString()
    }

    /** The bytes that draw the one character [s] in [font], or null when the font cannot. */
    fun codeOf(font: PDFont, s: String): ByteArray? {
        val direct = runCatching { font.encode(s) }.getOrNull()
        if (direct != null && direct.isNotEmpty() && (font.willBeSubset() || decodesTo(font, direct, s))) return direct
        if (font.willBeSubset()) return null
        // Subset fonts often have no usable encoding: go by what each code means (the font's ToUnicode map).
        return reverseMap(font)[s]
    }

    private fun decodesTo(font: PDFont, bytes: ByteArray, s: String): Boolean = runCatching {
        val input = ByteArrayInputStream(bytes); val code = font.readCode(input)
        input.available() == 0 && font.toUnicode(code) == s
    }.getOrDefault(false)

    private fun reverseMap(font: PDFont): Map<String, ByteArray> = reverse.getOrPut(font) {
        val m = HashMap<String, ByteArray>()
        runCatching {
            when (font) {
                is PDSimpleFont -> for (c in 0..255) font.toUnicode(c)?.takeIf { it.isNotEmpty() }?.let { u -> m.putIfAbsent(u, byteArrayOf(c.toByte())) }
                is PDType0Font -> if (font.cMap?.name?.startsWith("Identity") == true)
                    for (c in 0..0xFFFF) font.toUnicode(c)?.takeIf { it.isNotEmpty() }?.let { u -> m.putIfAbsent(u, byteArrayOf((c shr 8).toByte(), c.toByte())) }
                else -> {}
            }
        }
        m
    }

    /** All the bytes for [text] in [font] (every character must be drawable). */
    fun bytes(font: PDFont, text: String): ByteArray {
        val out = java.io.ByteArrayOutputStream(); var i = 0
        while (i < text.length) { val cp = text.codePointAt(i); codeOf(font, String(Character.toChars(cp)))?.let { out.write(it) }; i += Character.charCount(cp) }
        return out.toByteArray()
    }

    fun width(word: String, font: PDFont, st: Style): Float = runCatching {
        val n = word.codePointCount(0, word.length)
        val units = if (font.willBeSubset()) font.getStringWidth(word) else {
            val b = bytes(font, word); val input = ByteArrayInputStream(b); var w = 0f
            while (input.available() > 0) w += font.getWidth(font.readCode(input))
            w
        }
        units / 1000f * st.size * st.hScale + st.charSpacing * st.hScale * n
    }.getOrDefault(word.length * 0.5f * st.size)

    fun spaceWidth(font: PDFont, st: Style): Float = if (drawable(font, ' '.code)) width(" ", font, st) else 0.28f * st.size

    fun drawable(font: PDFont, cp: Int): Boolean = can.getOrPut(font) { HashMap() }.getOrPut(cp) {
        runCatching {
            if (font is PDType3Font) return@runCatching false
            val bytes = codeOf(font, String(Character.toChars(cp))) ?: return@runCatching false
            if (font.willBeSubset()) return@runCatching true // a bundled font: encode() already found the glyph
            val code = font.readCode(ByteArrayInputStream(bytes))
            cp == ' '.code || !font.isEmbedded || hasInk(font, code)
        }.getOrDefault(false)
    }

    /** Embedded subsets only hold the characters the document used: an absent one has no outline. */
    private fun hasInk(font: PDFont, code: Int): Boolean = runCatching {
        val path = when (font) {
            is PDVectorFont -> font.getPath(code)
            is PDType1Font -> font.getPath(font.encoding.getName(code))
            is PDType1CFont -> font.getPath(font.encoding.getName(code))
            else -> return@runCatching true
        }
        !path.isEmpty
    }.getOrDefault(false)
}

/** A word to write, in its look; [rise] lifts superscripts. */
internal class PWord(val text: String, val style: Style, val rise: Float) {
    val isBreak get() = text == "\n"
}

/** A line to write: its words start at [x] on baseline [base]; [justifyTo] stretches it to that right edge. */
internal class PLine(val words: List<PWord>, val x: Float, val base: Float, val justifyTo: Float?)

/** Free room around a paragraph on its page (in its writing frame). */
internal class Space(val left: Float, val right: Float, val bottom: Float) {
    companion object {
        fun of(b: TextBlock, all: List<TextBlock>): Space {
            val s = b.size
            val same = all.filter { it.frame === b.frame }
            val margin = max(0f, (same.minOfOrNull { it.x0 } ?: b.x0) - b.pageX.first)
            var left = b.pageX.first + margin; var right = b.pageX.second - margin
            val pageBottom = b.pageY.second - 0.06f * (b.pageY.second - b.pageY.first)
            var bottom = max(pageBottom, b.bottom)
            for (o in same) {
                if (o === b) continue
                val vOverlap = o.top < b.bottom && o.bottom > b.top
                if (vOverlap && o.x0 >= b.x1 - 0.5f * s) right = min(right, o.x0 - 0.8f * s)
                if (vOverlap && o.x1 <= b.x0 + 0.5f * s) left = max(left, o.x1 + 0.8f * s)
            }
            right = max(right, b.x1); left = min(left, b.x0)
            for (o in same) {
                if (o === b) continue
                if (o.x0 < right && o.x1 > left && o.top >= b.bottom - 0.3f * s) bottom = min(bottom, o.top - 0.2f * s)
            }
            return Space(left, right, max(bottom, b.bottom))
        }
    }
}

/** A plan for new text: which lines go and the lines that replace them. */
internal class TextPlan(val removeLines: List<Int>, val lines: List<PLine>) {
    /** The area to paint over when old text cannot be taken out (text recognised on a scan). */
    fun coverRect(b: TextBlock): FloatArray {
        val gone = removeLines.map { b.lines[it] }
        val s = b.size
        val top = min(gone.minOfOrNull { it.base - PdfTextLayout.ASC * it.size } ?: b.top, lines.minOfOrNull { it.base - PdfTextLayout.ASC * s } ?: b.top)
        val bottom = max(gone.maxOfOrNull { it.base + PdfTextLayout.DESC * it.size } ?: b.bottom, lines.maxOfOrNull { it.base + PdfTextLayout.DESC * s } ?: b.bottom)
        val x0 = gone.minOfOrNull { it.x0 } ?: b.x0; val x1 = gone.maxOfOrNull { it.x1 } ?: b.x1
        return floatArrayOf(min(x0, b.x0) - 0.15f * s, top - 0.1f * s, max(x1, b.x1) + 0.15f * s, bottom + 0.1f * s)
    }
}

internal object TextPlans {
    private class WLine(val words: List<PWord>, val endsPara: Boolean)

    private fun wrap(toks: List<PWord>, fonts: Fonts, width: (Int) -> Float, finalEnds: Boolean): List<WLine> {
        val lines = ArrayList<WLine>()
        var cur = ArrayList<PWord>(); var w = 0f
        fun flush(end: Boolean) { lines += WLine(cur, end); cur = ArrayList(); w = 0f }
        for (t in toks) {
            if (t.isBreak) { flush(true); continue }
            val f = fonts.fontFor(t.text, t.style)
            val tw = fonts.width(t.text, f, t.style)
            val sw = cur.lastOrNull()?.let { p -> fonts.spaceWidth(fonts.fontFor(p.text, p.style), p.style) } ?: 0f
            if (cur.isNotEmpty() && w + sw + tw > width(lines.size) + 0.01f) flush(false)
            w += (if (cur.isEmpty()) 0f else sw) + tw
            cur += t
        }
        if (cur.isNotEmpty()) flush(finalEnds)
        else if (lines.isNotEmpty() && finalEnds && !lines.last().endsPara) lines[lines.lastIndex] = WLine(lines.last().words, true)
        return lines
    }

    private fun lineWidth(words: List<PWord>, fonts: Fonts): Float {
        var w = 0f
        words.forEachIndexed { i, t ->
            val f = fonts.fontFor(t.text, t.style)
            w += fonts.width(t.text, f, t.style)
            if (i < words.lastIndex) w += fonts.spaceWidth(f, t.style)
        }
        return w
    }

    private fun tokenize(s: String): List<String> {
        val out = ArrayList<String>()
        val parts = s.replace("\r\n", "\n").split('\n')
        parts.forEachIndexed { i, p ->
            out += p.split(Regex("[ \\t\\u00A0]+")).filter { it.isNotEmpty() }
            if (i < parts.lastIndex) out += "\n"
        }
        while (out.lastOrNull() == "\n") out.removeAt(out.lastIndex)
        return out
    }

    /** Where line [i] of the paragraph goes (lines past the end follow at the usual line distance). */
    private class Slots(val b: TextBlock, val space: Space) {
        val n = b.lines.size
        val bodyLeft = if (n >= 2) b.lines.drop(1).minOf { it.x0 } else b.lines[0].x0
        val center = b.lines.map { (it.x0 + it.x1) / 2 }.average().toFloat()
        fun base(i: Int) = if (i < n) b.lines[i].base else b.lines[n - 1].base + (i - n + 1) * b.pitch
        fun left(i: Int): Float = when (b.align) {
            Align.LEFT, Align.JUSTIFY -> if (i < n) b.lines[i].x0 else bodyLeft
            Align.CENTER -> if (n == 1) center - min(center - space.left, space.right - center) else b.x0
            Align.RIGHT -> if (n == 1) space.left else b.x0
        }
        fun right(i: Int): Float = when (b.align) {
            Align.LEFT, Align.JUSTIFY -> if (n == 1) space.right else b.x1
            Align.CENTER -> if (n == 1) center + min(center - space.left, space.right - center) else b.x1
            Align.RIGHT -> if (i < n) b.lines[i].x1 else b.x1
        }
        fun width(i: Int) = max(right(i) - left(i), 2f * b.size)
        fun place(i: Int, wl: WLine, fonts: Fonts, base: Float = base(i)): PLine {
            val w = lineWidth(wl.words, fonts)
            return when (b.align) {
                Align.LEFT -> PLine(wl.words, left(i), base, null)
                Align.JUSTIFY -> PLine(wl.words, left(i), base, if (!wl.endsPara && wl.words.size > 1) right(i) else null)
                Align.CENTER -> PLine(wl.words, (if (i < n && n > 1) (b.lines[i].x0 + b.lines[i].x1) / 2 else center) - w / 2, base, null)
                Align.RIGHT -> PLine(wl.words, right(i) - w, base, null)
            }
        }
    }

    /** Plans an edit; null when the text did not change. */
    fun edit(b: TextBlock, newText: String, fonts: Fonts, space: Space): TextPlan? {
        val old = b.tokens
        val new = tokenize(fonts.clean(newText, b.style))
        var p = 0
        while (p < old.size && p < new.size && old[p].text == new[p]) p++
        var s = 0
        while (s < old.size - p && s < new.size - p && old[old.size - 1 - s].text == new[new.size - 1 - s]) s++
        if (p == old.size && p == new.size) return null
        val delta = new.size - old.size
        val lastChanged = old.size - s - 1
        // The look of each new word: unchanged words keep theirs, new words take the one of the word they replace.
        fun styleAt(i: Int): Tok? = when {
            i < p -> old[i]
            i >= new.size - s -> old[i - delta]
            p + (i - p) <= lastChanged -> old[p + (i - p)]
            lastChanged >= p -> old[lastChanged]
            else -> old.getOrNull(p - 1) ?: old.getOrNull(p)
        }
        val words = new.mapIndexed { i, t ->
            if (t == "\n") PWord("\n", b.style, 0f) else {
                val src = styleAt(i)?.takeIf { !it.isBreak }
                PWord(t, src?.style ?: b.style, src?.rise ?: 0f)
            }
        }
        // The lines the change touches, widened so no word is cut in two.
        var a: Int; var z: Int
        if (p <= lastChanged) { a = old[p].startLine; z = old[lastChanged].endLine }
        else { val at = if (p > 0) old[p - 1].endLine else old.firstOrNull()?.startLine ?: 0; a = at; z = at }
        while (true) { val e = old.filter { it.endLine >= a && it.startLine < a }.minOfOrNull { it.startLine }; if (e == null || e >= a) break; a = e }
        while (true) { val e = old.filter { it.startLine <= z && it.endLine > z }.maxOfOrNull { it.endLine }; if (e == null || e <= z) break; z = e }
        val ta = old.indexOfFirst { it.startLine >= a }.let { if (it < 0) old.size else it }
        val tb = old.indexOfLast { it.endLine <= z }
        val slots = Slots(b, space)
        val n = b.lines.size
        val regionEnd = (tb + 1 + delta).coerceIn(ta, words.size)
        val region = words.subList(ta.coerceAtMost(words.size), regionEnd)
        val local = wrap(region, fonts, { k -> slots.width(a + k) }, finalEnds = z == n - 1)
        val count = z - a + 1
        val keepRest = local.size == count || (z == n - 1 && local.size <= count)
        val (to, wl) = if (keepRest) z to local
            else (n - 1) to wrap(words.subList(ta.coerceAtMost(words.size), words.size), fonts, { k -> slots.width(a + k) }, finalEnds = true)
        return TextPlan((a..to).toList(), wl.mapIndexed { k, l -> slots.place(a + k, l, fonts) }.filter { it.words.isNotEmpty() })
    }

    /** Fits a translation into the paragraph's place: same box (with any free room around it), smaller only if needed. */
    fun translation(b: TextBlock, text: String, fonts: Fonts, space: Space): TextPlan {
        val st0 = b.style
        val words = fonts.clean(text, st0).split(Regex("\\s+")).filter { it.isNotEmpty() }
        val n = b.lines.size
        val slots = Slots(b, space)
        val firstLeft = if (b.align == Align.LEFT || b.align == Align.JUSTIFY) b.lines[0].x0 else slots.left(0)
        fun left(k: Int) = if (n == 1) slots.left(0) else if (k == 0) firstLeft else when (b.align) { Align.LEFT, Align.JUSTIFY -> slots.bodyLeft; else -> b.x0 }
        fun right(k: Int) = if (n == 1) slots.right(0) else b.x1
        val avail = space.bottom - b.top
        val minSize = max(4f, 0.55f * st0.size)
        var size = st0.size
        var lines: List<WLine>
        var pitch: Float; var drop: Float
        while (true) {
            val st = st0.withSize(size)
            val toks = words.map { PWord(it, st, 0f) }
            lines = wrap(toks, fonts, { k -> max(right(k) - left(k), 2f * size) }, true)
            val k = size / st0.size
            pitch = (if (n >= 2) b.pitch else 1.18f * st0.size) * k
            drop = (b.lines[0].base - b.top) * k
            val h = drop + (lines.size - 1) * pitch + PdfTextLayout.DESC * size
            if (h <= avail + 0.01f || size <= minSize) break
            size = max(minSize, size * 0.95f)
        }
        val placed = lines.mapIndexed { k, wl ->
            val base = b.top + drop + k * pitch
            val w = lineWidth(wl.words, fonts)
            when (b.align) {
                Align.CENTER -> PLine(wl.words, (left(k) + right(k)) / 2 - w / 2, base, null)
                Align.RIGHT -> PLine(wl.words, right(k) - w, base, null)
                Align.JUSTIFY -> PLine(wl.words, left(k), base, if (!wl.endsPara && wl.words.size > 1 && n >= 2) right(k) else null)
                Align.LEFT -> PLine(wl.words, left(k), base, null)
            }
        }
        return TextPlan(b.lines.indices.toList(), placed)
    }
}

/** Writes planned lines into a page. */
internal class Painter(private val cs: PDPageContentStream, private val fonts: Fonts, private val frame: Frame) {
    fun cover(r: FloatArray, rgb: Int) {
        cs.saveGraphicsState()
        cs.setNonStrokingColor(Color.red(rgb) / 255f, Color.green(rgb) / 255f, Color.blue(rgb) / 255f)
        val pts = listOf(r[0] to r[1], r[2] to r[1], r[2] to r[3], r[0] to r[3])
        pts.forEachIndexed { i, (x, y) ->
            val u = frame.userX(x, y); val v = frame.userY(x, y)
            if (i == 0) cs.moveTo(u, v) else cs.lineTo(u, v)
        }
        cs.closePath(); cs.fill()
        cs.restoreGraphicsState()
    }

    fun line(l: PLine, ink: Int?) {
        val items = l.words.map { w -> val f = fonts.fontFor(w.text, w.style); Triple(w, f, fonts.width(w.text, f, w.style)) }
        if (items.isEmpty()) return
        val spaces = items.map { (w, f, _) -> fonts.spaceWidth(f, w.style) }
        val natural = items.sumOf { it.third.toDouble() }.toFloat() + spaces.dropLast(1).sum()
        val size = items.first().first.style.size
        val extra = if (l.justifyTo != null && items.size > 1) ((l.justifyTo - l.x - natural) / (items.size - 1)).coerceIn(0f, 3f * size) else 0f
        var x = l.x
        for ((i, it) in items.withIndex()) {
            val (w, f, wd) = it
            val text = if (i < items.lastIndex && fonts.drawable(f, ' '.code)) w.text + " " else w.text
            show(text, f, w.style, x, l.base + w.rise, ink)
            x += wd + spaces[i] + extra
        }
    }

    private fun show(text: String, font: PDFont, st: Style, fx: Float, fy: Float, ink: Int?) {
        val rgb = ink ?: st.color
        val own = font == st.font
        var mode = st.mode and 3
        if (ink != null || mode == 3 || (!own && st.fakeBold)) mode = 0
        cs.saveGraphicsState()
        cs.setNonStrokingColor(Color.red(rgb) / 255f, Color.green(rgb) / 255f, Color.blue(rgb) / 255f)
        if (mode == 1 || mode == 2) {
            val sc = if (ink != null) rgb else st.strokeColor
            cs.setStrokingColor(Color.red(sc) / 255f, Color.green(sc) / 255f, Color.blue(sc) / 255f)
            cs.setLineWidth(max(st.strokeWidth, 0.01f))
        }
        cs.beginText()
        cs.setFont(font, st.size)
        cs.setRenderingMode(RenderingMode.fromInt(mode))
        if (abs(st.hScale - 1f) > 0.01f) cs.setHorizontalScaling(st.hScale * 100f)
        if (abs(st.charSpacing) > 0.001f) cs.setCharacterSpacing(st.charSpacing)
        cs.setTextMatrix(Matrix(frame.dx, frame.dy, frame.ux, frame.uy, frame.userX(fx, fy), frame.userY(fx, fy)))
        if (font.willBeSubset()) cs.showText(text)
        else {
            // The document's own font: write its codes directly (its encoding often cannot be looked up by letter).
            val hex = fonts.bytes(font, text).joinToString("") { "%02X".format(it.toInt() and 255) }
            cs.appendRawCommands("<$hex> Tj\n")
        }
        cs.endText()
        cs.restoreGraphicsState()
    }
}

/** Colours of a paragraph read from a picture of the page. */
internal object Colours {
    /** The paragraph's background (its most common colour) and text colour (the ink furthest from the background). */
    fun sample(bmp: Bitmap?, b: TextBlock): Pair<Int, Int> {
        if (bmp == null) return Color.WHITE to Color.BLACK
        val r = b.rect
        val x0 = (r.left * bmp.width).toInt().coerceIn(0, bmp.width - 1); val x1 = (r.right * bmp.width).toInt().coerceIn(x0 + 1, bmp.width)
        val y0 = (r.top * bmp.height).toInt().coerceIn(0, bmp.height - 1); val y1 = (r.bottom * bmp.height).toInt().coerceIn(y0 + 1, bmp.height)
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
        return bg to Color.rgb(ink.sumOf { Color.red(it) } / ink.size, ink.sumOf { Color.green(it) } / ink.size, ink.sumOf { Color.blue(it) } / ink.size)
    }

    private fun lum(c: Int) = (Color.red(c) * .299f + Color.green(c) * .587f + Color.blue(c) * .114f) / 255f
}
