package com.docuflow.pdf.pdf

import android.graphics.RectF
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.DrawObject
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.color.*
import com.tom_roush.pdfbox.contentstream.operator.state.*
import com.tom_roush.pdfbox.contentstream.operator.text.*
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.util.Matrix
import com.tom_roush.pdfbox.util.Vector
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds the text of a PDF page the way a reader sees it: characters, words, lines and paragraphs, each with
 * its position, size, font, colour and alignment. Translation and real text editing are built on it.
 *
 * Every character is measured with its full transformation (text matrix and page matrix), so text that
 * programs scale in unusual ways still gets its true size. Text inside form XObjects and on turned pages is
 * found too, and characters are remembered by where they are drawn in the content stream so they can be
 * taken out again exactly.
 */
object PdfTextLayout {
    /** Height of the letters above and below the baseline, as a share of the font size. */
    internal const val ASC = 0.78f
    internal const val DESC = 0.24f

    /** The paragraphs of one page, in the order they were written. */
    fun page(doc: PDDocument, pageIndex: Int): List<TextBlock> {
        val page = doc.getPage(pageIndex)
        return layout(pageIndex, page, collect(page))
    }

    /** The paragraphs of every page. */
    fun document(doc: PDDocument): List<TextBlock> = (0 until doc.numberOfPages).flatMap { page(doc, it) }

    internal fun collect(page: PDPage): List<Glyph> = Collector(page).run()

    internal fun layout(pageIndex: Int, page: PDPage, all: List<Glyph>): List<TextBlock> {
        val geom = PageGeom(page)
        val usable = all.filter { g ->
            g.upright && g.size in 0.5f..3000f && g.ox.isFinite() && g.oy.isFinite() && g.ex.isFinite() && geom.contains(g)
        }
        // Text can run in several directions (a sideways label next to normal text): handle each direction alone.
        val groups = ArrayList<Pair<Frame, MutableList<Glyph>>>()
        for (g in usable) {
            val grp = groups.firstOrNull { angleDiff(it.first.angle, g.angle) <= 3f }
            if (grp != null) grp.second += g else groups += Frame(g.angle) to mutableListOf(g)
        }
        val blocks = ArrayList<TextBlock>()
        for ((frame, list) in groups) blocks += blocksOf(pageIndex, geom, frame, list, all.size)
        blocks.sortBy { it.firstSeq }
        blocks.forEachIndexed { i, b -> b.index = i }
        // How far each paragraph could reach to the right tells forced line breaks from wrapped ones.
        for (b in blocks) b.availRight = Space.of(b, blocks).right
        return blocks
    }

    private fun angleDiff(a: Float, b: Float): Float { val d = abs(a - b) % 360f; return min(d, 360f - d) }

    // ---------------------------------------------------------------- lines, runs and paragraphs

    private fun blocksOf(pageIndex: Int, geom: PageGeom, frame: Frame, glyphs: List<Glyph>, total: Int): List<TextBlock> {
        for (g in glyphs) {
            val a = frame.x(g.ox, g.oy); val b = frame.x(g.ex, g.ey)
            g.fx0 = min(a, b); g.fx1 = max(a, b); g.fy = frame.y(g.ox, g.oy); g.dup = false
        }
        // 1. Lines: characters whose baselines are close together.
        val raw = ArrayList<MutableList<Glyph>>()
        var lineFy = 0f; var lineSize = 0f
        for (g in glyphs.sortedBy { it.fy }) {
            val cur = raw.lastOrNull()
            if (cur != null && g.fy - lineFy <= 0.35f * max(lineSize, g.size)) { cur += g; lineSize = max(lineSize, g.size) }
            else { raw += mutableListOf(g); lineFy = g.fy; lineSize = g.size }
        }
        val lines = attachSmallLines(raw)
        // 2. Runs: a line split where there is a wide gap (table cells, columns).
        val lineOf = IntArray(total) { -1 }
        lines.forEachIndexed { li, l -> l.forEach { if (it.seq < total) lineOf[it.seq] = li } }
        val runs = ArrayList<TextLine>()
        lines.forEachIndexed { li, l -> runs += splitRuns(l, li, lineOf) }
        if (runs.isEmpty()) return emptyList()
        // 3. Paragraphs: runs stacked at a steady line distance, with the same size and weight.
        val sorted = runs.sortedWith(compareBy<TextLine>({ it.base }, { it.x0 }))
        val pitches = dominantPitches(sorted)
        val edges = rightEdges(sorted)
        val open = ArrayList<Builder>()
        outer@ for (r in sorted) {
            var best: Builder? = null; var bestDy = Float.MAX_VALUE
            for (b in open) {
                val last = b.lines.last()
                if (r.base - last.base > 3.5f * max(b.size, r.size)) continue
                if (abs(r.base - last.base) < 0.3f * b.size) {
                    // A justified line broken in two by its own wide gaps: join it back.
                    if (b.lines.size >= 2 && r.x0 > last.x1 && r.x1 <= b.x1 + 0.5f * b.size && r.x0 - last.x1 < 6f * b.size &&
                        abs(r.size - b.size) <= 0.12f * b.size && r.bold == b.bold) {
                        b.lines[b.lines.lastIndex] = last.join(r); continue@outer
                    }
                    continue
                }
                if (!b.accepts(r, pitches, edges)) continue
                val dy = r.base - last.base
                if (dy < bestDy) { best = b; bestDy = dy }
            }
            if (best != null) best.add(r) else open += Builder(r)
        }
        val pageX = geom.frameRange(frame, true); val pageY = geom.frameRange(frame, false)
        val minX0 = sorted.minOf { it.x0 }
        return open.map { it.build(pageIndex, frame, geom, edges, pageX, pageY, minX0) }
    }

    /** Superscripts, subscripts and footnote marks sit a little off the baseline: they belong to the line beside them. */
    private fun attachSmallLines(raw: List<MutableList<Glyph>>): List<MutableList<Glyph>> {
        val lines = raw.toMutableList()
        var i = 0
        while (i < lines.size) {
            val l = lines[i]
            val ink = l.filter { !it.isSpace }
            if (ink.size in 1..4 && lines.size > 1) {
                val s = median(ink.map { it.size }); val fy = median(ink.map { it.fy })
                val x0 = ink.minOf { it.fx0 }; val x1 = ink.maxOf { it.fx1 }
                val target = listOf(i - 1, i + 1).filter { it in lines.indices }.map { lines[it] }.firstOrNull { n ->
                    val nInk = n.filter { !it.isSpace }
                    if (nInk.isEmpty()) return@firstOrNull false
                    val ns = median(nInk.map { it.size }); val nfy = median(nInk.map { it.fy })
                    s <= 0.85f * ns && abs(fy - nfy) <= 0.6f * ns && x0 >= nInk.minOf { it.fx0 } - ns && x1 <= nInk.maxOf { it.fx1 } + 1.5f * ns
                }
                if (target != null) { target += l; lines.removeAt(i); continue }
            }
            i++
        }
        return lines
    }

    private fun splitRuns(line: List<Glyph>, li: Int, lineOf: IntArray): List<TextLine> {
        val gl = line.sortedWith(compareBy<Glyph>({ it.fx0 }, { it.seq }))
        // Programs that fake bold draw each character twice: keep one.
        val kept = ArrayList<Glyph>(gl.size)
        for (g in gl) {
            var twin = false
            for (k in kept.size - 1 downTo max(0, kept.size - 4)) {
                val o = kept[k]
                if (o.unicode == g.unicode && abs(o.fx0 - g.fx0) < 0.15f * g.size && abs(o.fy - g.fy) < 0.15f * g.size) { twin = true; break }
            }
            if (twin) g.dup = true else kept += g
        }
        val inkIdx = kept.indices.filter { !kept[it].isSpace }
        if (inkIdx.isEmpty()) return emptyList()
        val ink = inkIdx.map { kept[it] }
        val size = median(ink.map { it.size })
        val gaps = FloatArray(ink.size)
        for (i in 1 until ink.size) gaps[i] = ink[i].fx0 - ink[i - 1].fx1
        val letter = (1 until ink.size).map { gaps[it] }.filter { it < 0.45f * size }.let { if (it.isEmpty()) 0f else median(it).coerceAtLeast(0f) }
        val sw = spaceWidth(ink, size)
        val spaceGap = letter + (0.45f * sw).coerceIn(0.13f * size, 0.3f * size)
        val wordGap = BooleanArray(ink.size) { i ->
            i > 0 && (gaps[i] > spaceGap || (inkIdx[i - 1] + 1 until inkIdx[i]).any { kept[it].isSpace })
        }
        // Justified lines stretch every space alike; in a table row the gaps between cells are the odd ones out.
        val wordGaps = (1 until ink.size).filter { wordGap[it] }.map { gaps[it] }.sorted()
        val splitGap = max(1.4f * size, if (wordGaps.size >= 3) 3f * wordGaps[wordGaps.size / 4] else 0f)
        val cut = BooleanArray(ink.size) { i ->
            i > 0 && (gaps[i] > splitGap || (gaps[i] > 0.6f * size && !contiguous(ink[i - 1], ink[i], li, lineOf)))
        }
        // Every glyph of the line (spaces and doubles too) belongs to the run of the character before it.
        val runGlyphs = ArrayList<MutableList<Glyph>>()
        val runInk = ArrayList<MutableList<Int>>()
        var nextInk = 0
        for (g in gl) {
            if (nextInk < ink.size && g === ink[nextInk]) {
                if (nextInk == 0 || cut[nextInk]) { runGlyphs += mutableListOf<Glyph>(); runInk += mutableListOf<Int>() }
                runInk.last() += nextInk
                nextInk++
            }
            if (runGlyphs.isEmpty()) { runGlyphs += mutableListOf<Glyph>(); runInk += mutableListOf<Int>() }
            runGlyphs.last() += g
        }
        val out = ArrayList<TextLine>()
        for (r in runGlyphs.indices) {
            val idx = runInk[r]; if (idx.isEmpty()) { out.lastOrNull()?.let { /* stray spaces */ }; continue }
            val words = ArrayList<Word>()
            var cur = ArrayList<Glyph>()
            for (i in idx) {
                if (cur.isNotEmpty() && wordGap[i]) { words += Word.of(cur); cur = ArrayList() }
                cur += ink[i]
            }
            if (cur.isNotEmpty()) words += Word.of(cur)
            val rs = median(idx.map { ink[it].size })
            val baseGlyphs = idx.map { ink[it] }.filter { it.size >= 0.9f * rs }.ifEmpty { idx.map { ink[it] } }
            val base = median(baseGlyphs.map { it.fy })
            words.forEach { it.rise = it.fy - base }
            out += TextLine(runGlyphs[r], words, idx.minOf { ink[it].fx0 }, idx.maxOf { ink[it].fx1 }, base, rs)
        }
        return out
    }

    /** True when nothing from another line was drawn between the two characters. */
    private fun contiguous(a: Glyph, b: Glyph, li: Int, lineOf: IntArray): Boolean {
        val lo = min(a.seq, b.seq); val hi = max(a.seq, b.seq)
        if (hi - lo > 400) return false
        for (s in lo + 1 until hi) { val l = if (s < lineOf.size) lineOf[s] else -1; if (l != -1 && l != li) return false }
        return true
    }

    private fun spaceWidth(ink: List<Glyph>, size: Float): Float {
        val font = ink.groupingBy { it.font }.eachCount().maxByOrNull { it.value }!!.key
        val w = runCatching { font.spaceWidth }.getOrDefault(0f)
        val hs = median(ink.map { it.hScale })
        return if (w > 0f && w < 2000f) w / 1000f * size * hs else 0.25f * size
    }

    /** The usual distance between lines for each text size on the page (double spacing included). */
    private fun dominantPitches(runs: List<TextLine>): Map<Int, Float> {
        val byKey = HashMap<Int, MutableMap<Int, Int>>()
        for ((i, r) in runs.withIndex()) {
            var best = Float.MAX_VALUE
            for (j in i + 1 until runs.size) {
                val o = runs[j]; val dy = o.base - r.base
                if (dy > 4f * r.size) break
                if (dy < 0.6f * r.size || abs(o.size - r.size) > 0.12f * r.size) continue
                if (o.x0 > r.x1 || o.x1 < r.x0) continue
                best = min(best, dy)
            }
            if (best != Float.MAX_VALUE) {
                val m = byKey.getOrPut(Math.round(r.size * 2)) { HashMap() }
                val k = Math.round(best * 2); m[k] = (m[k] ?: 0) + 1
            }
        }
        return byKey.mapValues { (_, m) -> m.maxByOrNull { it.value }!!.key / 2f }
    }

    /** Right edges shared by many lines: the right margin of justified text. */
    private fun rightEdges(runs: List<TextLine>): List<Float> {
        val m = HashMap<Int, Int>()
        for (r in runs) if (r.words.size >= 3) { val k = Math.round(r.x1); m[k] = (m[k] ?: 0) + 1 }
        return m.filter { (k, n) -> n + (m[k - 1] ?: 0) + (m[k + 1] ?: 0) >= 4 }.keys.map { it.toFloat() }
    }

    private val listItem = Regex("^([•·‣◦▪▫■□●○◆◇►▶➢✓✔*\\uF0B7\\uF0A7\\uF076\\uF0D8]|[-–—](?=\\s))\\s*|^\\(?\\d{1,3}[.)]\\s|^\\(?[a-zA-Z]\\)\\s")

    internal fun startsListItem(s: String) = listItem.containsMatchIn(s)

    private class Builder(first: TextLine) {
        val lines = arrayListOf(first)
        val size get() = median(lines.map { it.size })
        val bold get() = lines.count { it.bold } * 2 > lines.size
        val x0 get() = lines.minOf { it.x0 }
        val x1 get() = lines.maxOf { it.x1 }
        fun add(r: TextLine) { lines += r }
        private fun pitch() = median(lines.zipWithNext { a, b -> b.base - a.base })

        fun accepts(r: TextLine, pitches: Map<Int, Float>, edges: List<Float>): Boolean {
            val last = lines.last(); val s = size
            if (abs(r.size - s) > 0.12f * s + 0.2f || r.bold != bold) return false
            val dy = r.base - last.base
            val (lo, hi) = if (lines.size >= 2) { val p = pitch(); 0.82f * p to 1.18f * p + 0.05f * s }
                else 0.85f * s to max(1.7f * s, (pitches[Math.round(s * 2)] ?: 0f) * 1.12f)
            if (dy < lo || dy > hi) return false
            val tol = 0.5f * s
            if (r.x0 > x1 + tol || r.x1 < x0 - tol) return false
            val aligned = abs(r.x0 - last.x0) <= 1.5f * s || abs(r.x0 - x0) <= 1.5f * s ||
                abs((r.x0 + r.x1) / 2 - (last.x0 + last.x1) / 2) <= s || abs(r.x1 - x1) <= tol || (r.x0 >= x0 - tol && r.x1 <= x1 + tol)
            if (!aligned) return false
            if (startsListItem(r.text)) return false
            // The previous line closed a justified paragraph.
            if (lines.size >= 2 && justified(edges) && last.x1 < x1 - 1.5f * s) return false
            // A first-line indent starts a new paragraph.
            if (lines.size >= 2) {
                val body = lines.drop(1)
                val left = body.minOf { it.x0 }
                if (body.all { abs(it.x0 - left) <= tol } && r.x0 - last.x0 in s..6f * s &&
                    abs((r.x0 + r.x1) / 2 - (x0 + x1) / 2) > s) return false
            }
            return true
        }

        fun justified(edges: List<Float>): Boolean {
            if (lines.size < 2) return false
            val right = x1; val s = size
            val full = lines.dropLast(1)
            // Justified lines end exactly at the margin; lines that merely look alike (a list of sentences) do not.
            if (!full.all { abs(it.x1 - right) <= max(1.2f, 0.06f * s) }) return false
            return full.size >= 2 || edges.any { abs(it - right) <= 1.2f }
        }

        fun build(page: Int, frame: Frame, geom: PageGeom, edges: List<Float>, pageX: Pair<Float, Float>, pageY: Pair<Float, Float>, minX0: Float): TextBlock {
            val s = size; val n = lines.size
            val bx0 = x0; val bx1 = x1
            val align = when {
                n == 1 -> {
                    val c = (lines[0].x0 + lines[0].x1) / 2; val mid = (pageX.first + pageX.second) / 2
                    if (abs(c - mid) < 1.5f * s && lines[0].x0 - minX0 > 3f * s) Align.CENTER else Align.LEFT
                }
                else -> {
                    val bodyLeft = lines.drop(1).minOf { it.x0 }
                    val leftOk = lines.drop(1).all { abs(it.x0 - bodyLeft) <= 0.6f * s }
                    val rightAll = lines.all { abs(it.x1 - bx1) <= 0.6f * s }
                    val centers = lines.map { (it.x0 + it.x1) / 2 }; val cm = centers.average().toFloat()
                    when {
                        leftOk && justified(edges) -> Align.JUSTIFY
                        leftOk -> Align.LEFT
                        centers.all { abs(it - cm) <= 0.6f * s } -> Align.CENTER
                        rightAll -> Align.RIGHT
                        else -> Align.LEFT
                    }
                }
            }
            return TextBlock(page, frame, geom, lines.toList(), align, pageX, pageY, s, bx0, bx1)
        }
    }

    internal fun median(v: List<Float>): Float {
        if (v.isEmpty()) return 0f
        val s = v.sorted(); val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
    }
}

enum class Align { LEFT, CENTER, RIGHT, JUSTIFY }

enum class FontFamily { SANS, SERIF, MONO }

/** One character drawn on a page. */
class Glyph internal constructor(
    /** The content stream that drew it: "" for the page itself, "12" for the form XObject drawn by the page's operator 12. */
    internal val owner: String,
    internal val op: Int, internal val index: Int, internal val seq: Int,
    val font: PDFont, internal val code: Int, val unicode: String?, internal val advance: Float,
    internal val fontSize: Float, internal val charSpacing: Float, internal val wordSpacing: Float,
    internal val trm: Matrix, val color: Int, internal val strokeColor: Int, internal val mode: Int, internal val strokeWidth: Float
) {
    internal val ox = trm.translateX
    internal val oy = trm.translateY
    /** Height of the font (its em) at right angles to the baseline, in points. */
    val size: Float
    internal val angle: Float
    internal val upright: Boolean
    /** Width scale of the characters compared with their height (horizontal scaling). */
    internal val hScale: Float
    internal val ex: Float
    internal val ey: Float

    init {
        val a = trm.scaleX; val b = trm.shearY; val c = trm.shearX; val d = trm.scaleY
        val len = hypot(a, b)
        val det = a * d - b * c
        size = if (len > 1e-6f) abs(det) / len else 0f
        upright = det > 0 && len > 1e-6f
        angle = Math.toDegrees(atan2(b.toDouble(), a.toDouble())).toFloat()
        hScale = if (size > 0) len / size else 1f
        ex = ox + a * advance; ey = oy + b * advance
    }

    val isSpace: Boolean get() = unicode == null || unicode.all { it.isWhitespace() || it.code < 32 || it == '\u00A0' }
    internal val invisible: Boolean get() = mode == 3 || mode == 7
    internal var fx0 = 0f
    internal var fx1 = 0f
    internal var fy = 0f
    internal var dup = false
}

/** A direction of writing: x runs along the baseline, y runs down the page (like reading). */
internal class Frame(val angle: Float) {
    private val r = Math.toRadians(angle.toDouble())
    val dx = cos(r).toFloat(); val dy = sin(r).toFloat()
    val ux = -dy; val uy = dx
    fun x(u: Float, v: Float) = u * dx + v * dy
    fun y(u: Float, v: Float) = -(u * ux + v * uy)
    fun userX(fx: Float, fy: Float) = fx * dx - fy * ux
    fun userY(fx: Float, fy: Float) = fx * dy - fy * uy
}

/** The page as shown (crop box and turn applied). */
internal class PageGeom(page: PDPage) {
    val box = page.cropBox
    val rot = ((page.rotation % 360) + 360) % 360
    val width = if (rot == 90 || rot == 270) box.height else box.width
    val height = if (rot == 90 || rot == 270) box.width else box.height

    /** User space to the shown page, in points from its top-left corner. */
    fun toDisplay(u: Float, v: Float): Pair<Float, Float> = when (rot) {
        90 -> (v - box.lowerLeftY) to (u - box.lowerLeftX)
        180 -> (box.upperRightX - u) to (v - box.lowerLeftY)
        270 -> (box.upperRightY - v) to (box.upperRightX - u)
        else -> (u - box.lowerLeftX) to (box.upperRightY - v)
    }

    fun contains(g: Glyph): Boolean {
        val m = g.size
        return g.ox >= box.lowerLeftX - m && g.ox <= box.upperRightX + m && g.oy >= box.lowerLeftY - m && g.oy <= box.upperRightY + m
    }

    /** The page's extent along a frame's x (or y) axis. */
    fun frameRange(f: Frame, alongX: Boolean): Pair<Float, Float> {
        val xs = floatArrayOf(box.lowerLeftX, box.upperRightX); val ys = floatArrayOf(box.lowerLeftY, box.upperRightY)
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (u in xs) for (v in ys) { val c = if (alongX) f.x(u, v) else f.y(u, v); lo = min(lo, c); hi = max(hi, c) }
        return lo to hi
    }
}

/** What a group of characters looks like: font, size, colour and drawing mode. */
class Style internal constructor(
    val font: PDFont, val size: Float, val color: Int, internal val strokeColor: Int, internal val mode: Int,
    internal val strokeWidth: Float, internal val hScale: Float, internal val charSpacing: Float
) {
    private val info = FontInfo.of(font)
    internal val fakeBold = (mode == 2 || mode == 6) && strokeWidth > 0.01f * size
    val bold = info.bold || fakeBold
    val italic = info.italic
    val family = info.family
    val fontName = info.name

    internal fun withSize(s: Float) = Style(font, s, color, strokeColor, mode, strokeWidth * s / size.coerceAtLeast(0.01f), hScale, charSpacing * s / size.coerceAtLeast(0.01f))

    companion object {
        internal fun of(glyphs: List<Glyph>): Style {
            val ink = glyphs.filter { !it.isSpace && !it.dup }.ifEmpty { glyphs }
            val font = ink.groupingBy { it.font }.eachCount().maxByOrNull { it.value }!!.key
            val same = ink.filter { it.font == font }
            val size = PdfTextLayout.median(same.map { it.size })
            val color = ink.groupingBy { it.color }.eachCount().maxByOrNull { it.value }!!.key
            val g = same.first()
            val tc = if (g.fontSize != 0f) g.charSpacing * g.size / g.fontSize else 0f
            return Style(font, size, color, g.strokeColor, g.mode, g.strokeWidth, PdfTextLayout.median(same.map { it.hScale }), tc)
        }
    }
}

internal class FontInfo(val name: String, val bold: Boolean, val italic: Boolean, val family: FontFamily) {
    companion object {
        private val cache = java.util.WeakHashMap<PDFont, FontInfo>()
        private val sans = listOf("sans", "arial", "helvetica", "calibri", "verdana", "tahoma", "segoe", "roboto", "lato", "futura",
            "frutiger", "myriad", "gill", "univers", "franklin", "trebuchet", "ubuntu", "inter", "montserrat", "poppins", "raleway",
            "gothic", "avenir", "candara", "corbel", "lucida grande", "dejavusans", "notosans", "opensans")
        private val serif = listOf("times", "roman", "serif", "georgia", "garamond", "cambria", "antiqua", "palatino", "minion",
            "baskerville", "caslon", "bodoni", "didot", "schoolbook", "constantia", "charter", "merriweather", "lora", "crimson", "book")
        private val mono = listOf("courier", "mono", "consolas", "menlo", "console", "inconsolata", "code", "andale", "typewriter")

        @Synchronized
        fun of(font: PDFont): FontInfo = cache.getOrPut(font) {
            val name = (runCatching { font.name }.getOrNull() ?: "").substringAfter('+')
            val lower = name.lowercase().replace(" ", "")
            val desc = runCatching { font.fontDescriptor }.getOrNull()
            val bold = Regex("bold|black|heavy|semibold|demi|extrab|ultrab|[-,]bd($|[-,])").containsMatchIn(lower) ||
                desc?.isForceBold == true || (desc?.fontWeight ?: 0f) >= 600f
            val italic = "italic" in lower || "oblique" in lower || Regex("(-|bold|semibold|demi)it$|[-,]it[-,]").containsMatchIn(lower) ||
                desc?.isItalic == true || abs(desc?.italicAngle ?: 0f) > 3f
            val family = when {
                mono.any { it in lower } || desc?.isFixedPitch == true -> FontFamily.MONO
                sans.any { it in lower } -> FontFamily.SANS
                serif.any { it in lower } || desc?.isSerif == true -> FontFamily.SERIF
                else -> FontFamily.SANS
            }
            FontInfo(name, bold, italic, family)
        }
    }
}

/** A word: characters with no space between them. */
class Word internal constructor(val text: String, internal val glyphs: List<Glyph>, val style: Style, internal val x0: Float, internal val x1: Float, internal val fy: Float) {
    /** How far the word sits off its line's baseline (superscripts are negative). */
    internal var rise = 0f

    companion object {
        internal fun of(glyphs: List<Glyph>): Word {
            val text = glyphs.joinToString("") { it.unicode ?: "" }.let(::plainLigatures)
            return Word(text, glyphs, Style.of(glyphs), glyphs.minOf { it.fx0 }, glyphs.maxOf { it.fx1 }, PdfTextLayout.median(glyphs.map { it.fy }))
        }
    }
}

/** One line of a paragraph (or a cell of a table row). [glyphs] holds every character drawn there, spaces included. */
class TextLine internal constructor(
    internal val glyphs: List<Glyph>, val words: List<Word>, val x0: Float, val x1: Float, val base: Float, val size: Float
) {
    val text: String get() = words.joinToString(" ") { it.text }
    internal val bold: Boolean get() = words.sumOf { if (it.style.bold) it.text.length else 0 } * 2 > words.sumOf { it.text.length }
    internal fun join(o: TextLine) = TextLine(glyphs + o.glyphs, words + o.words, min(x0, o.x0), max(x1, o.x1), base, size)
}

/** A token of a paragraph's text: a word, or a forced line break ("\n"). */
internal class Tok(val text: String, val startLine: Int, val endLine: Int, val style: Style?, val rise: Float) {
    val isBreak get() = text == "\n"
}

/** A paragraph (or a single line such as a heading or a table cell). */
class TextBlock internal constructor(
    val page: Int, internal val frame: Frame, private val geom: PageGeom, val lines: List<TextLine>, val align: Align,
    internal val pageX: Pair<Float, Float>, internal val pageY: Pair<Float, Float>,
    /** Font size in points (the paragraph's usual size). */
    val size: Float, val x0: Float, val x1: Float
) {
    var index = 0; internal set
    /** For a part of a paragraph (see [segments]): which part. */
    var segment = 0; internal set
    /** How far right the paragraph's lines could reach before other text or the page margin. */
    internal var availRight = x1
    val top: Float = lines.first().base - PdfTextLayout.ASC * lines.first().size
    val bottom: Float = lines.last().base + PdfTextLayout.DESC * lines.last().size
    /** Distance between baselines. */
    val pitch: Float = if (lines.size >= 2) PdfTextLayout.median(lines.zipWithNext { a, b -> b.base - a.base }) else 1.2f * size
    val style: Style = Style.of(lines.flatMap { l -> l.words.flatMap { it.glyphs } })
    val bold get() = style.bold
    val italic get() = style.italic
    val color get() = style.color
    internal val glyphs: List<Glyph> = lines.flatMap { it.glyphs }
    internal val firstSeq = glyphs.minOf { it.seq }
    /** Text drawn invisibly over a picture, as text recognition (OCR) does on scans. */
    val invisible: Boolean = glyphs.count { it.invisible } * 2 > glyphs.size

    /** Lines that end where the writer pressed Enter: the next word would have fitted on the line. */
    internal val hardBreak: BooleanArray by lazy {
        val n = lines.size
        val space = 0.28f * size
        fun fits(i: Int, width: Float): Boolean {
            val next = lines[i + 1].words.first()
            return (lines[i].x1 - lines[i].x0) + space + (next.x1 - next.x0) < width - 0.3f * size
        }
        if (n < 2 || align == Align.JUSTIFY) BooleanArray(n) else {
            // Short lines of a few words with lots of room beside them (labels, addresses, table cells) are separate lines too.
            val room = availRight - x0
            val labels = align == Align.LEFT && lines.all { it.words.size <= 4 } && lines.maxOf { it.x1 - it.x0 } < 0.6f * room &&
                (0 until n - 1).all { fits(it, availRight - lines[it].x0) }
            // A sentence that ends with room to spare on its line: the next one was started on a new line on purpose.
            fun sentenceEnd(i: Int) = lines[i].text.trimEnd('"', '\'', '”', '’', ')', ']').lastOrNull()?.let { it in ".!?:;…" } == true &&
                lines[i + 1].text.firstOrNull()?.let { it.isUpperCase() || it.isDigit() || !it.isLetter() } == true && fits(i, availRight - lines[i].x0)
            BooleanArray(n) { i -> i < n - 1 && (labels || fits(i, x1 - x0) || (align == Align.LEFT && sentenceEnd(i))) }
        }
    }

    internal val tokens: List<Tok> by lazy { buildTokens() }

    /** The paragraph's text with lines joined (and words split at line ends put back together). */
    val text: String by lazy { tokens.joinToString(" ") { if (it.isBreak) "" else it.text }.replace(Regex("\\s+"), " ").trim() }

    /** The paragraph split at forced line breaks: each part is translated on its own (a label, an address line). */
    fun segments(): List<TextBlock> {
        if (hardBreak.none { it }) return listOf(this)
        val out = ArrayList<TextBlock>()
        var start = 0
        for (i in lines.indices) if (hardBreak[i] || i == lines.lastIndex) {
            val part = lines.subList(start, i + 1)
            out += TextBlock(page, frame, geom, part, if (align == Align.JUSTIFY) Align.LEFT else align, pageX, pageY,
                PdfTextLayout.median(part.map { it.size }), part.minOf { it.x0 }, part.maxOf { it.x1 }).also {
                it.index = index; it.segment = out.size; it.availRight = availRight
            }
            start = i + 1
        }
        return out
    }

    /** The text to show for editing: forced line breaks are kept. */
    val editText: String by lazy { buildString {
        for ((i, t) in tokens.withIndex()) {
            if (t.isBreak) { append('\n'); continue }
            if (i > 0 && !tokens[i - 1].isBreak) append(' ')
            append(t.text)
        }
    } }

    /** Where the paragraph is on the shown page, as fractions (0..1) of its width and height. */
    val rect: RectF = run {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (fx in floatArrayOf(x0, x1)) for (fy in floatArrayOf(top, bottom)) {
            val (dx, dy) = geom.toDisplay(frame.userX(fx, fy), frame.userY(fx, fy))
            l = min(l, dx); r = max(r, dx); t = min(t, dy); b = max(b, dy)
        }
        RectF(l / geom.width, t / geom.height, r / geom.width, b / geom.height)
    }

    private fun buildTokens(): List<Tok> {
        val out = ArrayList<Tok>()
        var carry: Tok? = null // first half of a word split over two lines
        for ((li, line) in lines.withIndex()) {
            for ((wi, w) in line.words.withIndex()) {
                var tok = Tok(w.text, li, li, w.style, w.rise)
                if (wi == 0 && carry != null) { tok = Tok(carry.text + w.text, carry.startLine, li, carry.style, carry.rise); carry = null }
                val lastWord = wi == line.words.lastIndex
                val hyphen = lastWord && li < lines.lastIndex && !hardBreak[li] && tok.text.length > 1 &&
                    (tok.text.endsWith('\u00AD') || tok.text.endsWith('-')) && lines[li + 1].words.firstOrNull()?.text?.firstOrNull()?.isLetter() == true
                if (hyphen) {
                    val nextFirst = lines[li + 1].words.first().text.first()
                    // A soft hyphen or a word broken in the middle loses its hyphen; "Muster-" + "Formular" keeps it.
                    val keep = tok.text.endsWith('-') && !nextFirst.isLowerCase()
                    carry = Tok(if (keep) tok.text else tok.text.dropLast(1), tok.startLine, li, tok.style, tok.rise)
                } else out += tok
            }
            carry?.let { if (li == lines.lastIndex) { out += it; carry = null } }
            if (hardBreak[li]) out += Tok("\n", li, li, null, 0f)
        }
        return out
    }
}

internal fun plainLigatures(s: String): String {
    if (s.none { it in '\uFB00'..'\uFB06' }) return s
    return s.replace("\uFB00", "ff").replace("\uFB01", "fi").replace("\uFB02", "fl").replace("\uFB03", "ffi")
        .replace("\uFB04", "ffl").replace("\uFB05", "st").replace("\uFB06", "st")
}

/** Reads every character of a page with its position, look and place in the content stream. */
private class Collector(private val page: PDPage) : PDFStreamEngine() {
    val glyphs = ArrayList<Glyph>()
    private class Ctx(val key: String) { var op = -1; var nest = 0; var glyph = 0 }
    private val stack = arrayListOf(Ctx(""))
    private var seq = 0

    init {
        listOf(BeginText(), EndText(), SetFontAndSize(), ShowText(), ShowTextAdjusted(), ShowTextLine(), ShowTextLineAndSpace(),
            MoveText(), MoveTextSetLeading(), NextLine(), SetTextLeading(), SetMatrix(), SetCharSpacing(), SetWordSpacing(),
            SetTextHorizontalScaling(), SetTextRise(), SetTextRenderingMode(), Concatenate(), Save(), Restore(),
            SetGraphicsStateParameters(), SetLineWidth(), DrawObject(),
            SetNonStrokingColorSpace(), SetNonStrokingColor(), SetNonStrokingColorN(), SetNonStrokingDeviceRGBColor(),
            SetNonStrokingDeviceGrayColor(), SetNonStrokingDeviceCMYKColor(),
            SetStrokingColorSpace(), SetStrokingColor(), SetStrokingColorN(), SetStrokingDeviceRGBColor(),
            SetStrokingDeviceGrayColor(), SetStrokingDeviceCMYKColor()).forEach { addOperator(it) }
    }

    override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
        // Operators can run others internally (' runs T* and Tj): count only those written in the stream.
        val c = stack.last()
        if (c.nest == 0) { c.op++; c.glyph = 0 }
        c.nest++
        try {
            val form = if (operator.name == "Do") (operands.firstOrNull() as? COSName)?.let { n ->
                runCatching { resources?.getXObject(n) as? PDFormXObject }.getOrNull()
            } else null
            if (form != null) {
                stack += Ctx(if (c.key.isEmpty()) c.op.toString() else "${c.key}/${c.op}")
                try { super.processOperator(operator, operands) } finally { stack.removeAt(stack.lastIndex) }
            } else super.processOperator(operator, operands)
        } finally { c.nest-- }
    }

    override fun showGlyph(trm: Matrix, font: PDFont, code: Int, unicode: String?, displacement: Vector) {
        val c = stack.last()
        val index = c.glyph++
        if (font.isVertical) return
        val gs = graphicsState; val ts = gs.textState
        val fill = runCatching { gs.nonStrokingColor.toRGB() }.getOrDefault(0) and 0xFFFFFF
        val stroke = runCatching { gs.strokingColor.toRGB() }.getOrDefault(0) and 0xFFFFFF
        val ctm = gs.currentTransformationMatrix
        val ctmScale = sqrt(abs(ctm.scaleX * ctm.scaleY - ctm.shearX * ctm.shearY))
        glyphs += Glyph(c.key, c.op, index, seq++, font, code, unicode, displacement.x, ts.fontSize, ts.characterSpacing,
            ts.wordSpacing, trm.clone(), fill, stroke, ts.renderingMode.intValue(), gs.lineWidth * ctmScale)
    }

    fun run(): List<Glyph> { runCatching { processPage(page) }; return glyphs }
}
