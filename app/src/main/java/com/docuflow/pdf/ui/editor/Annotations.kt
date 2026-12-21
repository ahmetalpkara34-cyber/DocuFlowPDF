package com.docuflow.pdf.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/** Everything is stored in page-relative coordinates (0..1) so it maps to any render size. */
sealed class Ann {
    data class Stroke(val points: List<Offset>, val color: Color, val width: Float, val highlighter: Boolean) : Ann()
    data class Line(val a: Offset, val b: Offset, val color: Color, val width: Float) : Ann()
    data class Box(val l: Float, val t: Float, val r: Float, val b: Float, val fill: Color, val stroke: Boolean = false, val width: Float = 0.004f) : Ann()
    data class TextBox(val pos: Offset, val text: String, val color: Color, val size: Float, val bold: Boolean = false) : Ann()
    data class ImageBox(val l: Float, val t: Float, val r: Float, val b: Float, val bitmap: Bitmap) : Ann()
    /** Replaces the PDF's own text inside the box when saved; on screen it is previewed as a cover with the new text. */
    data class TextEdit(val l: Float, val t: Float, val r: Float, val b: Float, val text: String, val color: Color, val size: Float,
                        val bold: Boolean = false, val italic: Boolean = false) : Ann()
}

fun Ann.bounds(aspect: Float): RectF = when (this) {
    is Ann.Stroke -> RectF(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    is Ann.Line -> RectF(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    is Ann.Box -> RectF(l, t, r, b)
    is Ann.ImageBox -> RectF(l, t, r, b)
    is Ann.TextEdit -> RectF(l, t, r, b)
    is Ann.TextBox -> {
        val lines = text.split('\n')
        val wRel = (lines.maxOf { it.length } * size * 0.55f)
        val hRel = lines.size * size * 1.25f * aspect // size is relative to width; convert to height units
        RectF(pos.x, pos.y, pos.x + wRel, pos.y + hRel)
    }
}

fun Ann.movedBy(dx: Float, dy: Float): Ann = when (this) {
    is Ann.TextEdit -> this // tied to the text it replaces
    is Ann.TextBox -> copy(pos = Offset(pos.x + dx, pos.y + dy))
    is Ann.ImageBox -> copy(l = l + dx, t = t + dy, r = r + dx, b = b + dy)
    is Ann.Box -> copy(l = l + dx, t = t + dy, r = r + dx, b = b + dy)
    is Ann.Line -> copy(a = Offset(a.x + dx, a.y + dy), b = Offset(b.x + dx, b.y + dy))
    is Ann.Stroke -> copy(points = points.map { Offset(it.x + dx, it.y + dy) })
}

/** Draws annotations onto an Android canvas of size [w]x[h]. Used for saving (and matches the on-screen look). */
fun drawAnnotations(c: Canvas, anns: List<Ann>, w: Float, h: Float) {
    for (a in anns) when (a) {
        is Ann.Stroke -> {
            if (a.points.isEmpty()) continue
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = a.width * w; color = a.color.toArgb()
                strokeCap = if (a.highlighter) Paint.Cap.SQUARE else Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                if (a.highlighter) alpha = 90
            }
            val path = Path().apply {
                moveTo(a.points[0].x * w, a.points[0].y * h)
                if (a.points.size == 1) lineTo(a.points[0].x * w + 0.1f, a.points[0].y * h)
                for (i in 1 until a.points.size) {
                    val p0 = a.points[i - 1]; val p1 = a.points[i]
                    quadTo(p0.x * w, p0.y * h, (p0.x + p1.x) / 2 * w, (p0.y + p1.y) / 2 * h)
                }
                lineTo(a.points.last().x * w, a.points.last().y * h)
            }
            c.drawPath(path, p)
        }
        is Ann.Line -> c.drawLine(a.a.x * w, a.a.y * h, a.b.x * w, a.b.y * h, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = a.width * w; color = a.color.toArgb(); strokeCap = Paint.Cap.ROUND
        })
        is Ann.Box -> c.drawRect(a.l * w, a.t * h, a.r * w, a.b * h, Paint(if (a.stroke) Paint.ANTI_ALIAS_FLAG else 0).apply {
            color = a.fill.toArgb()
            if (a.stroke) { style = Paint.Style.STROKE; strokeWidth = a.width * w } else style = Paint.Style.FILL
        })
        is Ann.TextBox -> {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = a.color.toArgb(); textSize = a.size * w
                isFakeBoldText = a.bold
            }
            val width = (a.text.split('\n').maxOf { tp.measureText(it) } + 2).toInt().coerceAtLeast(1)
            val layout = StaticLayout.Builder.obtain(a.text, 0, a.text.length, tp, width).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false).build()
            c.save(); c.translate(a.pos.x * w, a.pos.y * h); layout.draw(c); c.restore()
        }
        is Ann.TextEdit -> {
            c.drawRect(a.l * w, a.t * h, a.r * w, a.b * h, Paint().apply { color = android.graphics.Color.WHITE })
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = a.color.toArgb(); textSize = a.size * w; isFakeBoldText = a.bold; textSkewX = if (a.italic) -0.2f else 0f
            }
            val width = (a.text.split('\n').maxOf { tp.measureText(it) } + 2).toInt().coerceAtLeast(1)
            val layout = StaticLayout.Builder.obtain(a.text, 0, a.text.length, tp, width).setIncludePad(false).build()
            c.save(); c.translate(a.l * w, a.t * h); layout.draw(c); c.restore()
        }
        is Ann.ImageBox -> c.drawBitmap(a.bitmap, null, RectF(a.l * w, a.t * h, a.r * w, a.b * h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
}

/** Renders a transparent overlay bitmap for one page. */
fun renderOverlay(anns: List<Ann>, pageWpt: Float, pageHpt: Float): Bitmap {
    val scale = (2000f / maxOf(pageWpt, pageHpt)).coerceIn(1.5f, 4f)
    val w = (pageWpt * scale).toInt(); val h = (pageHpt * scale).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    drawAnnotations(Canvas(bmp), anns, w.toFloat(), h.toFloat())
    return bmp
}
