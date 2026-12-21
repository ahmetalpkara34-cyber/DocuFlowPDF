package com.docuflow.pdf.office

import android.graphics.Bitmap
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
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.SubscriptSpan
import android.text.style.SuperscriptSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/** Turns an [OfficeDoc] into HTML (for viewing) or into a real PDF file (for conversion). */
object DocRenderer {

    private fun headingSize(h: Int) = when (h) { 1 -> 20f; 2 -> 16f; 3 -> 14f; in 4..6 -> 12f; else -> 11f }

    // ------------------------------------------------------------------ HTML
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun css(c: Int) = "#%06X".format(c and 0xFFFFFF)

    fun toHtml(doc: OfficeDoc, dark: Boolean): String {
        val sb = StringBuilder()
        val bg = if (dark) "#121212" else "#f2f2f5"; val paper = if (dark) "#1e1e1e" else "#fff"; val fg = if (dark) "#e6e6e6" else "#222"
        // Spreadsheets open zoomed out, like Excel on a phone: a wide sheet fits up to about 800 px, then scrolls.
        val sheetW = doc.blocks.filterIsInstance<Block.Table>().mapNotNull { it.sheet }.maxOfOrNull { 40 + it.colPx.sum() + 30 }
        val viewport = if (sheetW != null) "width=${sheetW.coerceIn(360, 800)}" else "width=device-width, initial-scale=1"
        sb.append("""<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="$viewport">
<style>body{margin:0;background:$bg;color:$fg;font-family:sans-serif;line-height:1.45}
.page{background:$paper;margin:12px;padding:20px;border-radius:6px;box-shadow:0 1px 4px rgba(0,0,0,.15);overflow-x:auto}
img{max-width:100%;height:auto}table{border-collapse:collapse;font-size:13px;margin:.4em 0}td{border:1px solid #9995;padding:3px 7px;vertical-align:top}
.sheet td{white-space:nowrap}.hdr td{font-weight:bold;background:#8881}h1,h2,h3,h4{margin:.4em 0}
.slideimg{display:block;width:calc(100% - 24px);margin:12px;border-radius:4px;box-shadow:0 1px 4px rgba(0,0,0,.25)}
.sn{font-size:12px;opacity:.6;margin:12px 14px -6px}.note{font-size:12px;opacity:.75;margin:10px 14px}
.tabs{position:sticky;top:0;background:$bg;padding:8px 12px;display:flex;gap:8px;overflow-x:auto}
.tabs a{padding:4px 12px;border-radius:14px;background:#e5383b22;color:inherit;text-decoration:none;white-space:nowrap}
.dark-adapt{${if (dark) "filter:none" else ""}}
.xlpage{margin:8px;overflow:visible}${SheetHtml.css(dark)}</style></head><body>""")
        doc.note?.let { sb.append("<div class='note'>ⓘ ${esc(it)}</div>") }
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
                sb.append("</div><div class='sn'>${b.number}</div>")
                val bmp = renderSlideBitmap(b, 1280)
                val out = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.JPEG, 88, out); bmp.recycle()
                sb.append("<img class='slideimg' alt='Slide ${b.number}' src='data:image/jpeg;base64,${Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)}'>")
                // Slide text stays available (hidden) for copy and screen readers.
                sb.append("<div class='page' style='display:none'>")
                b.blocks.forEach { htmlBlock(sb, it, dark) }
            }
            is Block.Table -> if (b.sheet != null) {
                sb.append("</div><div class='xlpage' id='s${tIndex++}'>")
                if (tables.size > 1) sb.append("<h3>${esc(b.title ?: "")}</h3>")
                SheetHtml.html(sb, b, dark)
                sb.append("</div><div class='page'>")
            } else {
                if (b.title != null) sb.append("</div><div class='page sheet' id='s${tIndex++}'><h3>${esc(b.title)}</h3>")
                htmlBlock(sb, b, dark)
            }
            else -> htmlBlock(sb, b, dark)
        }
        sb.append("</div></body></html>")
        // Drop empty page boxes in place (no extra copies of a big page).
        for (empty in arrayOf("<div class='page'></div>", "<div class='page' style='display:none'></div>")) {
            var i = sb.indexOf(empty); while (i >= 0) { sb.delete(i, i + empty.length); i = sb.indexOf(empty, i) }
        }
        return sb.toString()
    }

    private fun htmlRuns(sb: StringBuilder, runs: List<Run>, dark: Boolean) {
        runs.forEach { r ->
            var t = esc(r.text).replace("\n", "<br>").replace("\t", "&emsp;")
            if (r.bold) t = "<b>$t</b>"; if (r.italic) t = "<i>$t</i>"; if (r.underline) t = "<u>$t</u>"; if (r.strike) t = "<s>$t</s>"
            if (r.script == 1) t = "<sup>$t</sup>"; if (r.script == -1) t = "<sub>$t</sub>"
            val style = buildString {
                r.sizePt?.let { append("font-size:${it.coerceIn(6f, 48f)}pt;") }
                r.color?.let { c -> if (c != Color.BLACK && !(dark && Color.luminance(c) < .2f)) append("color:${css(c)};") }
                r.highlight?.let { append("background:${css(it)};color:#000;") }
                when (r.font) { FontKind.SERIF -> append("font-family:serif;"); FontKind.MONO -> append("font-family:monospace;"); else -> {} }
            }
            sb.append(if (style.isNotEmpty()) "<span style='$style'>$t</span>" else t)
        }
    }

    private fun htmlBlock(sb: StringBuilder, b: Block, dark: Boolean) {
        when (b) {
            is Block.Para -> {
                val tag = if (b.heading in 1..6) "h${b.heading}" else "p"
                val align = arrayOf("left", "center", "right", "justify")[b.align.coerceIn(0, 3)]
                val indent = b.indent * 1.6f + if (b.label != null) 1.4f else 0f
                sb.append("<$tag style='text-align:$align;margin:.25em 0 ${b.spaceAfterPt?.let { "${(it / 2).coerceAtMost(12f)}pt" } ?: ".25em"};" +
                    "padding-left:${indent}em;text-indent:${if (b.label != null) "-1.4em" else "0"}'>")
                b.label?.let { sb.append("<span style='display:inline-block;min-width:1.4em;text-indent:0'>${esc(it)}</span>") }
                htmlRuns(sb, b.runs, dark)
                if (b.runs.isEmpty() || b.text.isEmpty()) sb.append("&nbsp;")
                sb.append("</$tag>")
            }
            is Block.Image -> {
                val w = b.widthPt?.let { "width:${(it * 1.333f).toInt()}px;" } ?: ""
                sb.append("<img style='$w' src='data:image;base64,${Base64.encodeToString(b.bytes, Base64.NO_WRAP)}'>")
            }
            is Block.Table -> {
                val headerBold = b.headerRow || b.styles == null
                sb.append("<table>")
                b.colWidths?.let { ws -> sb.append("<colgroup>"); ws.forEach { sb.append("<col style='width:${"%.1f".format(it * 100)}%'>") }; sb.append("</colgroup>") }
                b.rows.forEachIndexed { ri, r ->
                    sb.append(if (ri == 0 && headerBold) "<tr class='hdr'>" else "<tr>")
                    r.forEachIndexed { ci, text ->
                        val st = b.styles?.getOrNull(ri)?.getOrNull(ci)
                        if (st?.hidden == true) return@forEachIndexed
                        val attrs = StringBuilder()
                        if ((st?.colSpan ?: 1) > 1) attrs.append(" colspan='${st!!.colSpan}'")
                        if ((st?.rowSpan ?: 1) > 1) attrs.append(" rowspan='${st!!.rowSpan}'")
                        val style = buildString {
                            st?.fill?.let { append("background:${css(it)};color:#000;") }
                            st?.color?.let { c -> if (!(dark && st.fill == null && Color.luminance(c) < .2f)) append("color:${css(c)};") }
                            if (st?.bold == true) append("font-weight:bold;"); if (st?.italic == true) append("font-style:italic;")
                            when (st?.align) { 1 -> append("text-align:center;"); 2 -> append("text-align:right;"); else -> {} }
                        }
                        if (style.isNotEmpty()) attrs.append(" style='$style'")
                        sb.append("<td$attrs>${esc(text).replace("\n", "<br>")}</td>")
                    }
                    sb.append("</tr>")
                }
                sb.append("</table>")
            }
            else -> {}
        }
    }

    // ------------------------------------------------------------------ shared text layout
    private fun spanned(b: Block.Para, base: Float, scale: Float = 1f, defaultColor: Int = Color.BLACK): CharSequence {
        val sb = SpannableStringBuilder()
        val f = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        b.runs.forEach { r ->
            val start = sb.length
            sb.append(r.text)
            val end = sb.length
            if (start == end) return@forEach
            val bold = r.bold || (b.heading > 0 && r.sizePt == null)
            if (bold && r.italic) sb.setSpan(StyleSpan(Typeface.BOLD_ITALIC), start, end, f)
            else if (bold) sb.setSpan(StyleSpan(Typeface.BOLD), start, end, f)
            else if (r.italic) sb.setSpan(StyleSpan(Typeface.ITALIC), start, end, f)
            if (r.underline) sb.setSpan(UnderlineSpan(), start, end, f)
            if (r.strike) sb.setSpan(StrikethroughSpan(), start, end, f)
            sb.setSpan(AbsoluteSizeSpan(((r.sizePt ?: base) * scale).toInt().coerceAtLeast(1)), start, end, f)
            sb.setSpan(ForegroundColorSpan(r.color ?: defaultColor), start, end, f)
            r.highlight?.let { sb.setSpan(BackgroundColorSpan(it), start, end, f) }
            when (r.font) { FontKind.SERIF -> sb.setSpan(TypefaceSpan("serif"), start, end, f); FontKind.MONO -> sb.setSpan(TypefaceSpan("monospace"), start, end, f); else -> {} }
            if (r.script != 0) { sb.setSpan(if (r.script > 0) SuperscriptSpan() else SubscriptSpan(), start, end, f); sb.setSpan(RelativeSizeSpan(.7f), start, end, f) }
        }
        if (sb.isEmpty()) { sb.append(" "); sb.setSpan(AbsoluteSizeSpan((base * scale).toInt().coerceAtLeast(1)), 0, 1, f) }
        val indentPx = (b.indent * 18f * scale).toInt()
        b.label?.let { label ->
            val size = ((b.runs.firstOrNull { it.text.isNotBlank() }?.sizePt ?: base) * scale)
            val lp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size }
            val labelW = (lp.measureText("$label ") + size * .4f).toInt().coerceAtLeast((size * 1.2f).toInt())
            val prefix = SpannableStringBuilder("$label\t")
            prefix.setSpan(AbsoluteSizeSpan(size.toInt().coerceAtLeast(1)), 0, prefix.length, f)
            b.runs.firstOrNull { it.text.isNotBlank() }?.color?.let { prefix.setSpan(ForegroundColorSpan(it), 0, prefix.length, f) } ?: prefix.setSpan(ForegroundColorSpan(defaultColor), 0, prefix.length, f)
            sb.insert(0, prefix)
            sb.setSpan(LeadingMarginSpan.Standard(indentPx, indentPx + labelW), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            // A tab after the label jumps to the hanging indent.
            sb.setSpan(object : android.text.style.TabStopSpan { override fun getTabStop() = indentPx + labelW }, 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        } ?: if (indentPx > 0) sb.setSpan(LeadingMarginSpan.Standard(indentPx), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE) else Unit
        return sb
    }

    private fun alignment(a: Int) = when (a) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }

    private fun layout(text: CharSequence, paint: TextPaint, width: Int, align: Layout.Alignment, spacing: Float = 1.15f): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1)).setAlignment(align).setLineSpacing(0f, spacing).setIncludePad(false)
            .apply { if (android.os.Build.VERSION.SDK_INT >= 26) setJustificationMode(0) }.build()

    private fun paraLayout(b: Block.Para, width: Int, scale: Float = 1f, defaultColor: Int = Color.BLACK, spacing: Float = 1.15f): StaticLayout {
        val base = headingSize(b.heading)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = base * scale; color = defaultColor }
        val l = layout(spanned(b, base, scale, defaultColor), paint, width, alignment(b.align), spacing)
        if (b.align == 3 && android.os.Build.VERSION.SDK_INT >= 26) {
            val text = spanned(b, base, scale, defaultColor)
            return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1)).setLineSpacing(0f, spacing).setIncludePad(false)
                .setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD).build()
        }
        return l
    }

    // ------------------------------------------------------------------ PDF document writer
    private class Writer(val pageW: Int, val pageH: Int, val margin: Float) {
        val contentW get() = (pageW - 2 * margin).toInt()
        val pd = PdfDocument()
        var page: PdfDocument.Page? = null
        var y = margin
        var count = 0
        val canvas: Canvas get() = page!!.canvas

        fun newPage(w: Int = pageW, h: Int = pageH) {
            page?.let { pd.finishPage(it) }
            count++
            page = pd.startPage(PdfDocument.PageInfo.Builder(w, h, count).create())
            y = margin
        }

        fun ensure(h: Float) { if (page == null || (y + h > pageH - margin && y > margin + 1)) newPage() }

        fun finish(out: File) {
            if (page == null) newPage()
            pd.finishPage(page!!)
            FileOutputStream(out).use { pd.writeTo(it) }
            pd.close()
        }
    }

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
            w.canvas.clipRect(-x, top.toFloat(), l.width.toFloat(), l.getLineBottom(last).toFloat())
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
                if (b.heading > 0) w.y += 6f
                drawFlowing(w, paraLayout(b, width), x)
                w.y += b.spaceAfterPt?.coerceIn(0f, 24f) ?: if (b.heading > 0) 6f else 3f
            }
            is Block.Image -> {
                val bmp = decodeSampled(b.bytes, 1600) ?: return
                var dw = b.widthPt ?: (bmp.width * 0.75f)
                var dh = b.heightPt ?: (dw * bmp.height / bmp.width)
                if (dw > width) { dh *= width / dw; dw = width.toFloat() }
                val maxH = w.pageH - 2 * w.margin
                if (dh > maxH) { dw *= maxH / dh; dh = maxH }
                w.ensure(dh)
                w.canvas.drawBitmap(bmp, null, RectF(x, w.y, x + dw, w.y + dh), Paint(Paint.FILTER_BITMAP_FLAG))
                w.y += dh + 6f
                bmp.recycle()
            }
            is Block.Table -> drawTableFlowing(w, b, x, width)
            is Block.Slide -> {
                w.newPage(b.widthPt.toInt(), b.heightPt.toInt())
                drawSlide(w.canvas, b, 1f)
            }
        }
    }

    private fun decodeSampled(bytes: ByteArray, max: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1; while (o.outWidth / (s * 2) >= max || o.outHeight / (s * 2) >= max) s *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    // ------------------------------------------------------------------ tables
    private class TableGeo(val colX: FloatArray, val fontSize: Float)

    private fun tableGeometry(t: Block.Table, width: Float): TableGeo {
        val cols = t.rows.maxOf { it.size }.coerceAtLeast(1)
        val weights = t.colWidths?.takeIf { it.size >= cols }?.take(cols)
            ?: (0 until cols).map { c -> t.rows.maxOf { (it.getOrNull(c)?.lines()?.maxOfOrNull { l -> l.length } ?: 0).coerceIn(3, 40) }.toFloat() }
        val sum = weights.sum().takeIf { it > 0 } ?: 1f
        val xs = FloatArray(cols + 1); for (c in 0 until cols) xs[c + 1] = xs[c] + weights[c] / sum * width
        val font = when { cols > 14 -> 5.5f; cols > 10 -> 6.5f; cols > 7 -> 7.5f; else -> 9f }
        return TableGeo(xs, font)
    }

    private fun cellLayout(t: Block.Table, ri: Int, ci: Int, geo: TableGeo, scale: Float = 1f): StaticLayout? {
        val st = t.styles?.getOrNull(ri)?.getOrNull(ci)
        if (st?.hidden == true) return null
        val span = (st?.colSpan ?: 1).coerceAtLeast(1)
        val w = geo.colX[minOf(ci + span, geo.colX.size - 1)] - geo.colX[ci]
        val bold = st?.bold == true || (ri == 0 && (t.headerRow || t.styles == null))
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = geo.fontSize * scale; color = st?.color ?: Color.BLACK
            typeface = Typeface.create(Typeface.DEFAULT, when { bold && st?.italic == true -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; st?.italic == true -> Typeface.ITALIC; else -> Typeface.NORMAL })
        }
        return layout(t.rows[ri].getOrNull(ci) ?: "", paint, (w - 5 * scale).toInt(), alignment(st?.align ?: 0), 1.05f)
    }

    private fun rowHeights(t: Block.Table, geo: TableGeo, scale: Float = 1f): FloatArray {
        val h = FloatArray(t.rows.size) { geo.fontSize * scale * 1.5f }
        t.rows.forEachIndexed { ri, r -> r.indices.forEach { ci ->
            val st = t.styles?.getOrNull(ri)?.getOrNull(ci)
            if ((st?.rowSpan ?: 1) > 1) return@forEach
            cellLayout(t, ri, ci, geo, scale)?.let { h[ri] = maxOf(h[ri], it.height + 5f * scale) }
        } }
        // Rows spanned by a merged cell grow if the merged text needs more room.
        t.rows.forEachIndexed { ri, r -> r.indices.forEach { ci ->
            val span = t.styles?.getOrNull(ri)?.getOrNull(ci)?.takeIf { !it.hidden }?.rowSpan ?: 1
            if (span > 1) {
                val need = (cellLayout(t, ri, ci, geo, scale)?.height ?: 0) + 5f * scale
                val last = minOf(ri + span, h.size) - 1
                val have = (ri..last).sumOf { h[it].toDouble() }.toFloat()
                if (need > have) h[last] += need - have
            }
        } }
        return h
    }

    private fun drawCell(c: Canvas, t: Block.Table, ri: Int, ci: Int, geo: TableGeo, x0: Float, y: Float, hRows: FloatArray, scale: Float, border: Paint) {
        val st = t.styles?.getOrNull(ri)?.getOrNull(ci)
        if (st?.hidden == true) return
        val span = (st?.colSpan ?: 1).coerceAtLeast(1); val rspan = (st?.rowSpan ?: 1).coerceAtLeast(1)
        val x = x0 + geo.colX[ci]; val x2 = x0 + geo.colX[minOf(ci + span, geo.colX.size - 1)]
        val h = (ri until minOf(ri + rspan, hRows.size)).sumOf { hRows[it].toDouble() }.toFloat()
        val fill = st?.fill ?: if (ri == 0 && (t.headerRow || t.styles == null)) 0xFFEDEDF2.toInt() else null
        fill?.let { c.drawRect(x, y, x2, y + h, Paint().apply { color = it }) }
        c.drawRect(x, y, x2, y + h, border)
        val l = cellLayout(t, ri, ci, geo, scale) ?: return
        c.save(); c.clipRect(x, y, x2, y + h); c.translate(x + 2.5f * scale, y + 2.5f * scale); l.draw(c); c.restore()
    }

    private fun drawTableFlowing(w: Writer, t: Block.Table, x: Float, width: Int) {
        if (t.rows.isEmpty()) return
        val geo = tableGeometry(t, width.toFloat())
        val hRows = rowHeights(t, geo)
        val border = Paint().apply { style = Paint.Style.STROKE; color = Color.GRAY; strokeWidth = 0.5f }
        t.title?.let {
            w.ensure(24f)
            w.canvas.drawText(it, x, w.y + 14f, TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f; typeface = Typeface.DEFAULT_BOLD }); w.y += 22f
        }
        t.rows.forEachIndexed { ri, row ->
            val h = hRows[ri].coerceAtMost(w.pageH - 2 * w.margin)
            w.ensure(h)
            row.indices.forEach { ci -> drawCell(w.canvas, t, ri, ci, geo, x, w.y, hRows, 1f, border) }
            w.y += h
        }
        w.y += 10f
    }

    // ------------------------------------------------------------------ slides
    /** Draws a slide onto [c]; [scale] maps slide points to canvas units. */
    fun drawSlide(c: Canvas, s: Block.Slide, scale: Float) {
        val sw = s.widthPt * scale; val sh = s.heightPt * scale
        c.drawRect(0f, 0f, sw, sh, Paint().apply { color = s.background ?: Color.WHITE })
        if (s.shapes.isEmpty()) { // nothing positioned: flow the text
            var y = 30f * scale
            s.blocks.filterIsInstance<Block.Para>().forEach { p ->
                val l = paraLayout(p, (sw - 60 * scale).toInt(), scale)
                c.save(); c.translate(30 * scale, y); l.draw(c); c.restore(); y += l.height + 6 * scale
            }
            return
        }
        val bgDark = s.background?.let { Color.luminance(it) < .4f } ?: false
        for (shp in s.shapes) {
            val r = RectF(shp.x * sw, shp.y * sh, (shp.x + shp.w) * sw, (shp.y + shp.h) * sh)
            shp.fill?.let { col -> val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col }; if (shp.ellipse) c.drawOval(r, p) else c.drawRect(r, p) }
            shp.line?.let { col -> val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col; style = Paint.Style.STROKE; strokeWidth = scale.coerceAtLeast(.75f) }
                if (shp.ellipse) c.drawOval(r, p) else c.drawRect(r, p) }
            shp.image?.let { bytes -> decodeSampled(bytes, (r.width() * 1.5f).toInt().coerceIn(64, 2400))?.let { bmp ->
                c.drawBitmap(bmp, null, r, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)); bmp.recycle() } }
            shp.table?.let { t ->
                if (t.rows.isEmpty()) return@let
                val geo = tableGeometry(t, r.width() / scale).let { g -> TableGeo(g.colX, 12f) }
                val hRows = rowHeights(t, geo)
                val total = hRows.sum()
                val fit = minOf(1f, r.height() / scale / total.coerceAtLeast(1f)).coerceAtLeast(.5f)
                val geoS = TableGeo(FloatArray(geo.colX.size) { geo.colX[it] * scale }, 12f * fit)
                val hs = rowHeights(t, geoS, scale)
                val border = Paint().apply { style = Paint.Style.STROKE; color = Color.GRAY; strokeWidth = .75f * scale }
                var y = r.top
                t.rows.forEachIndexed { ri, row -> row.indices.forEach { ci -> drawCell(c, t, ri, ci, geoS, r.left, y, hs, scale, border) }; y += hs[ri] }
            }
            if (shp.paras.isNotEmpty()) {
                val insetX = 7.2f * scale; val insetY = 3.6f * scale
                val defColor = if (shp.fill?.let { Color.luminance(it) < .4f } ?: bgDark) Color.WHITE else Color.BLACK
                val width = (r.width() - 2 * insetX).toInt().coerceAtLeast(10)
                var fs = shp.fontScale
                var layouts = shp.paras.map { paraLayout(it, width, scale * fs, defColor, 1.0f) }
                // Shrink text that would overflow its box, like PowerPoint's autofit.
                var guard = 0
                while (layouts.sumOf { it.height } > r.height() - 2 * insetY && fs > .5f && guard++ < 6) {
                    fs *= .88f; layouts = shp.paras.map { paraLayout(it, width, scale * fs, defColor, 1.0f) }
                }
                val gap = 4f * scale * fs
                val total = layouts.sumOf { it.height } + gap * (layouts.size - 1)
                var y = when (shp.anchor) { 1 -> r.top + (r.height() - total) / 2; 2 -> r.bottom - insetY - total; else -> r.top + insetY }
                layouts.forEach { l -> c.save(); c.translate(r.left + insetX, y); l.draw(c); c.restore(); y += l.height + gap }
            }
        }
    }

    fun renderSlideBitmap(s: Block.Slide, widthPx: Int): Bitmap {
        val scale = widthPx / s.widthPt
        val bmp = Bitmap.createBitmap(widthPx, (s.heightPt * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        drawSlide(Canvas(bmp), s, scale)
        return bmp
    }

    // ------------------------------------------------------------------ entry point
    fun toPdf(doc: OfficeDoc, out: File) {
        val portraitW = doc.pageWPt?.takeIf { doc.blocks.none { it is Block.Slide } } ?: 595f
        val portraitH = doc.pageHPt?.takeIf { doc.blocks.none { it is Block.Slide } } ?: 842f
        val (pw, ph) = if (doc.landscape && portraitW < portraitH) portraitH to portraitW else portraitW to portraitH
        val w = Writer(pw.toInt(), ph.toInt(), doc.marginPt ?: 48f)
        var first = true
        doc.blocks.forEach {
            when {
                it is Block.Slide -> { w.newPage(it.widthPt.toInt(), it.heightPt.toInt()); drawSlide(w.canvas, it, 1f) }
                else -> {
                    if (w.page == null || (it is Block.Table && it.title != null && !first)) w.newPage()
                    drawBlock(w, it, w.margin, w.contentW)
                }
            }
            first = false
        }
        w.finish(out)
    }
}
