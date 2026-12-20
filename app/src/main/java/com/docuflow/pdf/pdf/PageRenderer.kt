package com.docuflow.pdf.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.rendering.PDFRenderer
import java.io.Closeable
import java.io.File

class PasswordRequiredException : Exception("password")

/** Renders PDF pages to bitmaps. Uses the platform renderer and falls back to PdfBox. */
interface PageRenderer : Closeable {
    val pageCount: Int
    /** Page size in points (already rotated as displayed). */
    fun pageSize(index: Int): Pair<Float, Float>
    fun render(index: Int, widthPx: Int): Bitmap

    companion object {
        /** Opens [file]; throws [PasswordRequiredException] for encrypted files. */
        fun open(file: File): PageRenderer = try {
            AndroidRenderer(file)
        } catch (e: SecurityException) {
            throw PasswordRequiredException()
        } catch (e: Exception) {
            // Damaged or unusual PDFs: try PdfBox, which is more tolerant.
            try { BoxRenderer(PDDocument.load(file)) }
            catch (e2: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) { throw PasswordRequiredException() }
        }
    }
}

private class AndroidRenderer(file: File) : PageRenderer {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)
    private val sizes = HashMap<Int, Pair<Float, Float>>()
    override val pageCount: Int get() = renderer.pageCount

    init { // read all page sizes up front (fast) so the UI never waits on a render lock
        for (i in 0 until renderer.pageCount) runCatching { renderer.openPage(i).use { sizes[i] = it.width.toFloat() to it.height.toFloat() } }
    }

    @Synchronized
    override fun pageSize(index: Int): Pair<Float, Float> = sizes.getOrPut(index) {
        renderer.openPage(index).use { it.width.toFloat() to it.height.toFloat() }
    }

    @Synchronized
    override fun render(index: Int, widthPx: Int): Bitmap {
        renderer.openPage(index).use { page ->
            val w = widthPx.coerceIn(50, 4096)
            val h = (w * page.height.toFloat() / page.width).toInt().coerceIn(50, 6000)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        }
    }

    override fun close() { runCatching { renderer.close() }; runCatching { pfd.close() } }
}

private class BoxRenderer(private val doc: PDDocument) : PageRenderer {
    private val r = PDFRenderer(doc)
    override val pageCount: Int get() = doc.numberOfPages

    override fun pageSize(index: Int): Pair<Float, Float> {
        val p = doc.getPage(index); val b = p.cropBox
        return if (p.rotation % 180 != 0) b.height to b.width else b.width to b.height
    }

    @Synchronized
    override fun render(index: Int, widthPx: Int): Bitmap {
        val (w, _) = pageSize(index)
        return r.renderImage(index, (widthPx / w).coerceIn(0.2f, 6f))
    }

    override fun close() = doc.close()
}
