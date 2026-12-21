package com.docuflow.pdf.pdf

import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import java.io.File

/**
 * Where the pictures (photos, scans, logos) are on each page, so night mode can keep them in their real colours
 * while text and white paper are darkened. Rectangles are relative (0..1) to the page as displayed.
 */
object PageImages {
    private var openFile: File? = null
    private var doc: PDDocument? = null
    private val cache = HashMap<String, List<RectF>>()

    @Synchronized
    fun rects(file: File, index: Int): List<RectF> {
        val key = "${file.absolutePath}#${file.lastModified()}#$index"
        cache[key]?.let { return it }
        if (openFile != file) {
            runCatching { doc?.close() }
            doc = PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()); openFile = file
        }
        val result = runCatching { find(doc!!, index) }.getOrDefault(emptyList())
        if (cache.size > 500) cache.clear()
        cache[key] = result
        return result
    }

    @Synchronized
    fun close() { runCatching { doc?.close() }; doc = null; openFile = null; cache.clear() }

    private fun find(doc: PDDocument, index: Int): List<RectF> {
        val page = doc.getPage(index)
        val crop = page.cropBox
        val x0 = crop.lowerLeftX; val y0 = crop.lowerLeftY; val w = crop.width; val h = crop.height
        val rot = (page.rotation % 360 + 360) % 360
        val found = ArrayList<RectF>()
        val engine = object : PDFGraphicsStreamEngine(page) {
            override fun drawImage(pdImage: PDImage) {
                if (found.size >= 60 || pdImage.isStencil) return
                val m = graphicsState.currentTransformationMatrix
                val pts = listOf(m.transformPoint(0f, 0f), m.transformPoint(1f, 0f), m.transformPoint(0f, 1f), m.transformPoint(1f, 1f))
                // User space -> displayed page, 0..1 with y down (inverse of the page rotation).
                fun disp(p: PointF): PointF {
                    val a = (p.x - x0) / w; val b = (p.y - y0) / h
                    return when (rot) {
                        90 -> PointF(b, a)
                        180 -> PointF(1 - a, b)
                        270 -> PointF(1 - b, 1 - a)
                        else -> PointF(a, 1 - b)
                    }
                }
                val d = pts.map(::disp)
                val r = RectF(d.minOf { it.x }, d.minOf { it.y }, d.maxOf { it.x }, d.maxOf { it.y })
                if (!r.intersect(0f, 0f, 1f, 1f)) return
                if (r.width() * w < 12 || r.height() * h < 12) return // dots, lines, tiny icons
                found += r
            }
            override fun appendRectangle(p0: PointF, p1: PointF, p2: PointF, p3: PointF) {}
            override fun clip(windingRule: Path.FillType) {}
            override fun moveTo(x: Float, y: Float) {}
            override fun lineTo(x: Float, y: Float) {}
            override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {}
            override fun getCurrentPoint(): PointF = PointF(0f, 0f)
            override fun closePath() {}
            override fun endPath() {}
            override fun strokePath() {}
            override fun fillPath(windingRule: Path.FillType) {}
            override fun fillAndStrokePath(windingRule: Path.FillType) {}
            override fun shadingFill(shadingName: COSName) {}
        }
        engine.processPage(page)
        return found
    }
}
