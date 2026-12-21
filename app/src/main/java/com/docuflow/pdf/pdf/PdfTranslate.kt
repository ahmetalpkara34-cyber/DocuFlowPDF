package com.docuflow.pdf.pdf

import android.graphics.Bitmap
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import java.io.File

/**
 * Translates a PDF in place: each paragraph's original words are taken out of the page and the translation is
 * written into the same place, in the same font (or the closest bundled one), size, colour and alignment.
 * Pictures, drawings and the layout stay as they are. The original file is not changed.
 */
object PdfTranslate {
    /** Languages whose letters the bundled fonts can write on the page. Others are shown as text instead. */
    val onPageLanguages = setOf("Turkish", "English", "German", "Spanish", "French", "Italian", "Portuguese", "Russian",
        "Dutch", "Polish", "Ukrainian")

    /** The paragraphs of every page that hold words; lines broken on purpose (labels, addresses) are kept apart. */
    fun blocks(doc: PDDocument): List<TextBlock> = PdfTextLayout.document(doc).flatMap { it.segments() }.filter { b -> b.text.any(Char::isLetter) }

    class Result(val pages: Int, val blocks: Int)

    /**
     * Writes [translations] (one per block, in the order of [blocks]) in place of the original text of [src] into [out].
     * [render] draws a page at a pixel width; it is used for text recognised on scans, which has to be painted over.
     */
    fun write(src: File, out: File, password: String?, blocks: List<TextBlock>, translations: List<String>, render: (Int, Int) -> Bitmap?): Result {
        val doc = if (password.isNullOrEmpty()) PDDocument.load(src) else PDDocument.load(src, password)
        doc.use {
            if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
            val fonts = Fonts(doc)
            var done = 0
            blocks.indices.groupBy { blocks[it].page }.forEach { (pi, idx) ->
                val page = doc.getPage(pi)
                // The same layout again on this copy of the document, so characters can be taken out of it.
                val whole = PdfTextLayout.page(doc, pi)
                val fresh = whole.flatMap { it.segments() }
                val todo = idx.mapNotNull { i ->
                    val tr = translations.getOrNull(i)?.trim().orEmpty()
                    val want = blocks[i]
                    val b = fresh.firstOrNull { it.index == want.index && it.segment == want.segment && it.text == want.text } ?: fresh.firstOrNull { it.text == want.text }
                    if (b == null || tr.isEmpty() || tr == b.text) null else b to tr
                }
                if (todo.isEmpty()) return@forEach
                val plans = todo.map { (b, tr) -> Triple(b, tr, TextPlans.translation(b, tr, fonts, Space.of(b, fresh))) }
                val failed = TextOps.removeGlyphs(doc, page, todo.flatMap { it.first.glyphs })
                val needPicture = todo.any { (b, _) -> b.invisible || b.glyphs.any { it in failed } }
                val bmp = if (needPicture) runCatching { render(pi, (PageGeom(page).width * 2).toInt().coerceIn(200, 2400)) }.getOrNull() else null
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    for ((b, _, plan) in plans) {
                        val painter = Painter(cs, fonts, b.frame)
                        var ink: Int? = null
                        if (b.invisible || b.glyphs.any { it in failed }) {
                            val (bg, fg) = Colours.sample(bmp, b)
                            painter.cover(plan.coverRect(b), bg)
                            if (b.invisible) ink = fg
                        }
                        plan.lines.forEach { painter.line(it, ink) }
                        done++
                    }
                }
                bmp?.recycle()
            }
            doc.save(out)
            return Result(blocks.map { it.page }.distinct().size, done)
        }
    }
}
