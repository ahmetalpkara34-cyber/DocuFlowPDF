package com.docuflow.pdf.office

import android.graphics.Color
import android.util.Base64

/**
 * Draws a spreadsheet like Excel does: real column widths and row heights, column letters and row numbers,
 * fills, borders, fonts, rotated text, merged cells, text that runs over empty neighbours, frozen panes,
 * and pictures and check boxes on top of the cells.
 */
object SheetHtml {
    private const val HEAD_W = 40   // row number column
    private const val HEAD_H = 20   // column letter row

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun css(c: Int) = "#%06X".format(c and 0xFFFFFF)

    fun css(dark: Boolean): String {
        val paper = if (dark) "#1e1e1e" else "#fff"; val fg = if (dark) "#e6e6e6" else "#000"
        val grid = if (dark) "#3a3a3a" else "#e1e1e1"; val head = if (dark) "#2a2a2a" else "#f3f3f3"; val headFg = if (dark) "#aaa" else "#666"
        return """
.sw{position:relative;margin:0;background:$paper;display:inline-block}
table.xl{border-collapse:collapse;table-layout:fixed;font-family:Calibri,Carlito,Arial,sans-serif;color:$fg;background:$paper;line-height:1.15}
.xl td{padding:0 3px;overflow:hidden;white-space:nowrap;border:1px solid transparent;background-clip:padding-box}
.xl.g td{border-color:$grid}
.xl td.w{white-space:pre-wrap;word-wrap:break-word}
.xl td.o{overflow:visible}.xl td.o>span{position:relative;z-index:1}
.xl th{background:$head;color:$headFg;font:11px sans-serif;font-weight:normal;border:1px solid $grid;padding:0;position:sticky;z-index:3}
.xl tr.ch th{top:0;height:${HEAD_H}px}.xl th.rh{left:0;text-align:center}.xl tr.ch th.cn{left:0;z-index:4}
.xl .fz{position:sticky;z-index:2}
.rot{display:inline-block;white-space:nowrap}
.ov{position:absolute;pointer-events:none}.ov img{position:absolute}
.ov .cb{position:absolute;font:13px sans-serif;color:$fg;white-space:nowrap;overflow:hidden;display:flex;align-items:center}
"""
    }

    fun html(sb: StringBuilder, t: Block.Table, dark: Boolean) {
        val L = t.sheet ?: return
        val styles = t.styles
        val paper = if (dark) "#1e1e1e" else "#ffffff"
        val total = HEAD_W + L.colPx.sum()
        // Positions of frozen rows and columns (sticky offsets).
        val stickyTop = IntArray(L.rowPx.size); var acc = HEAD_H
        for (r in 0 until minOf(L.frozenRows, L.rowPx.size)) { stickyTop[r] = acc; acc += L.rowPx[r] }
        val stickyLeft = IntArray(L.colPx.size); acc = HEAD_W
        for (c in 0 until minOf(L.frozenCols, L.colPx.size)) { stickyLeft[c] = acc; acc += L.colPx[c] }

        sb.append("<div class='sw'><table class='xl${if (L.gridLines) " g" else ""}' style='width:${total}px;font-size:${L.defaultSizePt}pt'>")
        sb.append("<colgroup><col style='width:${HEAD_W}px'>")
        L.colPx.forEach { sb.append("<col style='width:${it}px'>") }
        sb.append("</colgroup><tr class='ch'><th class='cn'></th>")
        L.colNames.forEach { sb.append("<th>").append(it).append("</th>") }
        sb.append("</tr>")
        t.rows.forEachIndexed { ri, row ->
            sb.append("<tr style='height:${L.rowPx.getOrElse(ri) { 20 }}px'>")
            sb.append("<th class='rh'").append(if (ri < L.frozenRows) " style='top:${stickyTop[ri]}px;z-index:4'" else "").append(">")
                .append(L.rowNums.getOrElse(ri) { ri + 1 }).append("</th>")
            row.forEachIndexed { ci, text ->
                val st = styles?.getOrNull(ri)?.getOrNull(ci) ?: CellStyle()
                if (st.hidden) return@forEachIndexed
                val cls = StringBuilder()
                val style = StringBuilder()
                st.fill?.let { style.append("background:${css(it)};") }
                // Dark paper: keep coloured cells as they are, lighten only black text on plain cells.
                val color = st.color ?: if (st.fill != null) Color.BLACK else null
                if (color != null && !(dark && st.fill == null && Color.luminance(color) < .25f)) style.append("color:${css(color)};")
                if (st.bold) style.append("font-weight:bold;"); if (st.italic) style.append("font-style:italic;")
                if (st.underline || st.strike) style.append("text-decoration:${if (st.underline) "underline " else ""}${if (st.strike) "line-through" else ""};")
                st.sizePt?.let { style.append("font-size:${it}pt;") }
                when (st.align) { 1 -> style.append("text-align:center;"); 2 -> style.append("text-align:right;"); else -> {} }
                style.append("vertical-align:${arrayOf("top", "middle", "bottom")[st.vAlign.coerceIn(0, 2)]};")
                if (st.indent > 0) style.append("padding-left:${3 + st.indent * 9}px;")
                st.borders?.let { b ->
                    b.getOrNull(0)?.let { style.append("border-top:$it;") }; b.getOrNull(1)?.let { style.append("border-right:$it;") }
                    b.getOrNull(2)?.let { style.append("border-bottom:$it;") }; b.getOrNull(3)?.let { style.append("border-left:$it;") }
                }
                val frozenR = ri < L.frozenRows; val frozenC = ci < L.frozenCols
                if (frozenR || frozenC) {
                    cls.append(" fz")
                    if (frozenR) style.append("top:${stickyTop[ri]}px;"); if (frozenC) style.append("left:${stickyLeft[ci]}px;")
                    if (st.fill == null) style.append("background:$paper;")
                }
                val rotated = st.rotation != 0
                if (st.wrap && !rotated) cls.append(" w")
                // Text runs over the next cells when they are empty, as in Excel.
                val spills = text.isNotEmpty() && !st.wrap && !rotated && st.align != 2 && st.colSpan == 1 &&
                    row.getOrNull(ci + 1)?.isEmpty() == true && styles?.getOrNull(ri)?.getOrNull(ci + 1)?.hidden != true
                if (spills) cls.append(" o")
                sb.append("<td")
                if (st.colSpan > 1) sb.append(" colspan='${st.colSpan}'")
                if (st.rowSpan > 1) sb.append(" rowspan='${st.rowSpan}'")
                if (cls.isNotEmpty()) sb.append(" class='").append(cls.trim()).append("'")
                if (style.isNotEmpty()) sb.append(" style='").append(style).append("'")
                sb.append(">")
                val body = esc(text).replace("\n", "<br>")
                when {
                    text.isEmpty() -> {}
                    rotated -> {
                        val r = st.rotation
                        val tr = when {
                            r == 255 -> "writing-mode:vertical-rl;text-orientation:upright"
                            r == 90 -> "writing-mode:vertical-rl;transform:rotate(180deg)"
                            r == 180 -> "writing-mode:vertical-rl"
                            r in 1..89 -> "transform:rotate(-${r}deg)"
                            r in 91..179 -> "transform:rotate(${r - 90}deg)"
                            else -> ""
                        }
                        sb.append("<span class='rot' style='$tr'>").append(body).append("</span>")
                    }
                    spills -> sb.append("<span>").append(body).append("</span>")
                    else -> sb.append(body)
                }
                sb.append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</table>")
        if (L.overlays.isNotEmpty()) {
            // The same picture used several times is embedded once, as a CSS class.
            val ids = java.util.IdentityHashMap<ByteArray, Int>()
            L.overlays.mapNotNull { it.image }.forEach { if (it !in ids) ids[it] = ids.size }
            if (ids.isNotEmpty()) {
                sb.append("<style>")
                ids.forEach { (img, i) -> sb.append(".im$i{background:url(data:image;base64,").append(Base64.encodeToString(img, Base64.NO_WRAP)).append(") center/100% 100% no-repeat}") }
                sb.append("</style>")
            }
            sb.append("<div class='ov' style='left:${HEAD_W + 1}px;top:${HEAD_H + 1}px'>")
            for (o in L.overlays) {
                val pos = "left:${o.x}px;top:${o.y}px;width:${o.w}px;height:${o.h}px"
                if (o.image != null) sb.append("<div role='img' class='pic im${ids[o.image]}' style='position:absolute;$pos'></div>")
                else if (!o.label.isNullOrEmpty()) sb.append("<div class='cb' style='$pos'>${esc(o.label)}</div>")
            }
            sb.append("</div>")
        }
        sb.append("</div>")
    }
}
