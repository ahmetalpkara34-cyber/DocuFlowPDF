package com.docuflow.pdf.office

import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.Base64
import java.io.File
import java.io.FileOutputStream

/** Turns an [OfficeDoc] into HTML (for viewing) or into a real PDF file (for conversion). */
object DocRenderer {

    // ------------------------------------------------------------------ HTML
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun toHtml(doc: OfficeDoc, dark: Boolean): String {
        val sb = StringBuilder()
        val bg = if (dark) "#121212" else "#f2f2f5"; val paper = if (dark) "#1e1e1e" else "#fff"; val fg = if (dark) "#e6e6e6" else "#222"
        sb.append("""<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<style>body{margin:0;background:$bg;color:$fg;font-family:sans-serif;line-height:1.5}
.page{background:$paper;margin:12px;padding:20px;border-radius:6px;box-shadow:0 1px 4px rgba(0,0,0,.15);overflow-x:auto}
img{max-width:100%;height:auto}table{border-collapse:collapse;font-size:13px}td{border:1px solid #9995;padding:4px 8px;white-space:nowrap}
tr:first-child td{font-weight:bold;background:#8881}h1,h2,h3{margin:.4em 0}.slide{aspect-ratio:16/9;overflow:auto}
.sn{font-size:12px;opacity:.6}.tabs{position:sticky;top:0;background:$bg;padding:8px 12px;display:flex;gap:8px;overflow-x:auto}
.tabs a{padding:4px 12px;border-radius:14px;background:#e5383b22;color:inherit;text-decoration:none;white-space:nowrap}</style></head><body>""")
        val tables = doc.blocks.filterIsInstance<Block.Table>().filter { it.title != null }
        if (tables.size > 1) {
            sb.append("<div class='tabs'>")
            tables.forEachIndexed { i, t -> sb.append("<a href='#s$i'>${esc(t.title!!)}</a>") }
            sb.append("</div>")
        }
        var tIndex = 0
        sb.append("<div class='page'>")
        for (b in doc.blocks) when (b) {
            is Block.PageBreak -> sb.append("</div><div class='page'>")
            is Block.Slide -> {
                sb.append("</div><div class='page slide'><div class='sn'>${b.number}</div>")
                b.blocks.forEach { htmlBlock(sb, it) }
            }
            is Block.Table -> {
                if (b.title != null) { sb.append("</div><div class='page' id='s${tIndex++}'><h3>${esc(b.title)}</h3>") }
                htmlBlock(sb, b)
            }
            else -> htmlBlock(sb, b)
        }
        sb.append("</div></body></html>")
        return sb.toString().replace("<div class='page'></div>", "")
    }

    private fun htmlBlock(sb: StringBuilder, b: Block) {
        when (b) {
            is Block.Para -> {
                val tag = if (b.heading in 1..6) "h${b.heading}" else "p"
                val align = arrayOf("left", "center", "right", "justify")[b.align]
                sb.append("<$tag style='text-align:$align;margin:.3em 0'>")
                if (b.bullet) sb.append("• ")
                b.runs.forEach { r ->
                    var t = esc(r.text).replace("\n", "<br>").replace("\t", "&emsp;")
                    if (r.bold) t = "<b>$t</b>"; if (r.italic) t = "<i>$t</i>"; if (r.underline) t = "<u>$t</u>"; if (r.strike) t = "<s>$t</s>"
                    val style = buildString {
                        r.sizePt?.let { append("font-size:${it}pt;") }
                        r.color?.let { if (it != Color.BLACK) append("color:#%06X;".format(it and 0xFFFFFF)) }
                    }
                    sb.append(if (style.isNotEmpty()) "<span style='$style'>$t</span>" else t)
                }
                if (b.runs.isEmpty()) sb.append("&nbsp;")
                sb.append("</$tag>")
            }
            is Block.Image -> sb.append("<img src='data:image;base64,${Base64.encodeToString(b.bytes, Base64.NO_WRAP)}'>")
            is Block.Table -> {
                sb.append("<table>")
                b.rows.forEach { r -> sb.append("<tr>"); r.forEach { sb.append("<td>${esc(it).replace("\n", "<br>")}</td>") }; sb.append("</tr>") }
                sb.append("</table>")
            }
            else -> {}
        }
    }

    // ------------------------------------------------------------------ PDF
    private class Writer(val landscape: Boolean) {
        val pageW = if (landscape) 842 else 595
        val pageH = if (landscape) 595 else 842
        val margin = 48f
        val contentW get() = (pageW - 2 * margin).toInt()
        val pd = PdfDocument()
        var page: PdfDocument.Page? = null
        var y = margin
        var count = 0

        val canvas: Canvas get() = page!!.canvas

        fun newPage() {
            page?.let { pd.finishPage(it) }
            count++
            page = pd.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, count).create())
            y = margin
        }

        fun ensure(h: Float) { if (page == null || (y + h > pageH - margin && y > margin)) newPage() }

        fun finish(out: File) {
            if (page == null) newPage()
            pd.finishPage(page!!)
            FileOutputStream(out).use { pd.writeTo(it) }
            pd.close()
        }
    }

    private fun spanned(b: Block.Para, base: Float): CharSequence {
        val sb = SpannableStringBuilder()
        if (b.bullet) sb.append("•  ")
        b.runs.forEach { r ->
            val start = sb.length
            sb.append(r.text)
            val end = sb.length
            if (start == end) return@forEach
            val f = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            if (r.bold && r.italic) sb.setSpan(StyleSpan(Typeface.BOLD_ITALIC), start, end, f)
            else if (r.bold) sb.setSpan(StyleSpan(Typeface.BOLD), start, end, f)
            else if (r.italic) sb.setSpan(StyleSpan(Typeface.ITALIC), start, end, f)
            if (r.underline) sb.setSpan(UnderlineSpan(), start, end, f)
            if (r.strike) sb.setSpan(StrikethroughSpan(), start, end, f)
            r.sizePt?.let { if (b.heading == 0) sb.setSpan(AbsoluteSizeSpan(it.toInt()), start, end, f) }
            r.color?.let { sb.setSpan(ForegroundColorSpan(it), start, end, f) }
        }
        return sb
    }

    private fun layout(text: CharSequence, paint: TextPaint, width: Int, align: Layout.Alignment): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(align).setLineSpacing(0f, 1.15f).build()

    /** Draws a layout line by line so long paragraphs flow across pages. */
    private fun drawFlowing(w: Writer, l: StaticLayout, x: Float) {
        var line = 0
        while (line < l.lineCount) {
            w.ensure((l.getLineBottom(line) - l.getLineTop(line)).toFloat())
            val top = l.getLineTop(line)
            var last = line
            while (last + 1 < l.lineCount && w.y + (l.getLineBottom(last + 1) - top) <= w.pageH - w.margin) last++
            val h = (l.getLineBottom(last) - top).toFloat()
            w.canvas.save()
            w.canvas.translate(x, w.y - top)
            w.canvas.clipRect(0f, top.toFloat(), l.width.toFloat(), l.getLineBottom(last).toFloat())
            l.draw(w.canvas)
            w.canvas.restore()
            w.y += h
            line = last + 1
            if (line < l.lineCount) w.newPage()
        }
    }

    private fun drawBlock(w: Writer, b: Block, x: Float, width: Int) {
        when (b) {
            is Block.PageBreak -> w.newPage()
            is Block.Para -> {
                val size = when (b.heading) { 1 -> 22f; 2 -> 18f; 3 -> 15f; in 4..6 -> 13f; else -> 11f }
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = size; color = Color.BLACK
                    typeface = if (b.heading > 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                }
                val text = spanned(b, size).let { if (it.isEmpty()) " " else it }
                val al = when (b.align) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
                if (b.heading > 0) w.y += 6f
                drawFlowing(w, layout(text, paint, width, al), x)
                w.y += if (b.heading > 0) 6f else 3f
            }
            is Block.Image -> {
                val bmp = BitmapFactory.decodeByteArray(b.bytes, 0, b.bytes.size) ?: return
                var dw = minOf(width.toFloat(), bmp.width * 0.75f)
                var dh = dw * bmp.height / bmp.width
                val maxH = w.pageH - 2 * w.margin
                if (dh > maxH) { dh = maxH; dw = dh * bmp.width / bmp.height }
                w.ensure(dh)
                w.canvas.drawBitmap(bmp, null, RectF(x, w.y, x + dw, w.y + dh), Paint(Paint.FILTER_BITMAP_FLAG))
                w.y += dh + 6f
                bmp.recycle()
            }
            is Block.Table -> drawTable(w, b, x, width)
            is Block.Slide -> {
                w.newPage()
                val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.GRAY }
                w.canvas.drawText("${b.number}", w.pageW - w.margin, w.pageH - 20f, p)
                b.blocks.forEach { drawBlock(w, it, x, width) }
            }
        }
    }

    private fun drawTable(w: Writer, t: Block.Table, x: Float, width: Int) {
        if (t.rows.isEmpty()) return
        val cols = t.rows.maxOf { it.size }.coerceAtLeast(1)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = if (cols > 8) 7f else 9f; color = Color.BLACK }
        val bold = TextPaint(paint).apply { typeface = Typeface.DEFAULT_BOLD }
        val border = Paint().apply { style = Paint.Style.STROKE; color = Color.GRAY; strokeWidth = 0.5f }
        // Column widths proportional to content length (bounded).
        val weights = (0 until cols).map { c -> t.rows.maxOf { (it.getOrNull(c)?.length ?: 0).coerceIn(3, 40) }.toFloat() }
        val sum = weights.sum()
        val widths = weights.map { (it / sum * width).coerceAtLeast(20f) }
        t.title?.let {
            w.ensure(24f)
            w.canvas.drawText(it, x, w.y + 14f, TextPaint(bold).apply { textSize = 13f }); w.y += 22f
        }
        t.rows.forEachIndexed { ri, row ->
            val layouts = (0 until cols).map { c ->
                layout(row.getOrNull(c) ?: "", if (ri == 0) bold else paint, (widths[c] - 6).toInt().coerceAtLeast(10), Layout.Alignment.ALIGN_NORMAL)
            }
            val h = (layouts.maxOf { it.height } + 6).toFloat().coerceAtMost((w.pageH - 2 * w.margin) / 2)
            w.ensure(h)
            var cx = x
            layouts.forEachIndexed { c, l ->
                w.canvas.drawRect(cx, w.y, cx + widths[c], w.y + h, border)
                w.canvas.save(); w.canvas.clipRect(cx, w.y, cx + widths[c], w.y + h)
                w.canvas.translate(cx + 3, w.y + 3); l.draw(w.canvas); w.canvas.restore()
                cx += widths[c]
            }
            w.y += h
        }
        w.y += 10f
    }

    fun toPdf(doc: OfficeDoc, out: File) {
        val w = Writer(doc.landscape)
        w.newPage()
        var first = true
        doc.blocks.forEach {
            if (it is Block.Slide && first) { // avoid an empty first page before the first slide
                first = false
                val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.GRAY }
                w.canvas.drawText("${it.number}", w.pageW - w.margin, w.pageH - 20f, p)
                it.blocks.forEach { b -> drawBlock(w, b, w.margin, w.contentW) }
            } else {
                if (it is Block.Table && it.title != null && !first) w.newPage()
                first = false
                drawBlock(w, it, w.margin, w.contentW)
            }
        }
        w.finish(out)
    }
}
