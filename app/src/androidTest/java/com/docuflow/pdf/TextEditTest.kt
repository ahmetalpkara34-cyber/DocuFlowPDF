package com.docuflow.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docuflow.pdf.pdf.PdfOps
import com.docuflow.pdf.pdf.PdfTextEdit
import com.docuflow.pdf.pdf.TextEdit
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/** Real text editing: the old characters are removed from the page and new text is written in their place. */
@RunWith(AndroidJUnit4::class)
class TextEditTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File

    private fun asset(name: String): File {
        val out = File(dir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> FileOutputStream(out).use { i.copyTo(it) } }
        return out
    }

    @Before fun setup() { dir = File(ctx.cacheDir, "te").apply { deleteRecursively(); mkdirs() } }

    /** Glyph positions on a page, in displayed 0..1 coordinates. */
    private fun glyphs(f: File, page: Int): List<TextPosition> = PDDocument.load(f).use { doc ->
        val out = mutableListOf<TextPosition>()
        object : PDFTextStripper() {
            override fun processTextPosition(text: TextPosition) { out += text }
        }.apply { startPage = page + 1; endPage = page + 1; sortByPosition = true }.getText(doc)
        out
    }

    /** The box around the first occurrence of [s] on [page]. */
    private fun boxOf(f: File, page: Int, s: String): FloatArray {
        val g = glyphs(f, page)
        val text = g.joinToString("") { it.unicode }
        val i = text.indexOf(s); assertTrue("'$s' not on page", i >= 0)
        val part = g.subList(i, i + s.length)
        val w = part[0].pageWidth; val h = part[0].pageHeight
        return floatArrayOf(part.minOf { it.xDirAdj } / w - 0.002f, (part.minOf { it.yDirAdj - it.heightDir }) / h - 0.003f,
            part.maxOf { it.xDirAdj + it.widthDirAdj } / w + 0.002f, part.maxOf { it.yDirAdj } / h + 0.004f)
    }

    @Test fun replaceWholeLine() {
        val src = asset("Annual_Report.pdf")
        val rect = boxOf(src, 0, "Chapter 1: Annual Report")
        val style = PdfTextEdit.inspect(src, 0, rect)!!
        assertEquals(22f, style.sizePt, 0.5f)
        val out = File(dir, "edit1.pdf")
        assertTrue(PdfTextEdit.apply(src, out, listOf(TextEdit(0, rect, "Chapter 1: Yearly Summary"))).isEmpty())
        val p0 = PdfOps.extractTextPages(out)[0]
        assertTrue(p0, p0.contains("Yearly Summary"))
        assertFalse(p0, p0.contains("Annual Report"))
        assertTrue(p0.contains("Line 1: The company delivered strong growth"))
        assertTrue(PdfOps.extractTextPages(out)[1].contains("Chapter 2: Annual Report"))
        // The new title sits where the old one was, at the same size.
        val t = glyphs(out, 0).first { it.unicode == "Y" }
        assertEquals(rect[3], t.yDirAdj / t.pageHeight, 0.02f)
        assertEquals(22f, t.fontSizeInPt.takeIf { it > 0 } ?: t.heightDir, 1.5f)
    }

    @Test fun replacePartOfLineKeepsNeighbours() {
        val src = asset("Annual_Report.pdf")
        val before = glyphs(src, 0)
        val revenueX = before.joinToString("") { it.unicode }.let { s -> before[s.indexOf("Revenue rose 10%")].xDirAdj }
        val rect = boxOf(src, 0, "rose 10%")
        val out = File(dir, "edit2.pdf")
        assertTrue(PdfTextEdit.apply(src, out, listOf(TextEdit(0, rect, "fell 3%"))).isEmpty())
        val text = PdfOps.extractTextPages(out)[0]
        assertTrue(text, text.contains("Revenue fell 3%"))
        assertFalse(text, text.contains("rose 10%"))
        assertTrue(text, text.contains("Revenue rose 11%"))
        // Text before the edit did not move.
        val after = glyphs(out, 0)
        val s = after.joinToString("") { it.unicode }
        assertEquals(revenueX, after[s.indexOf("Revenue")].xDirAdj, 0.5f)
    }

    @Test fun embeddedSubsetFontFallsBack() {
        val src = asset("Meeting_Notes.pdf")
        val n = PdfOps.pageCount(src)
        val page = (0 until n).first { PdfOps.extractTextPages(src)[it].contains("Second page content") }
        val rect = boxOf(src, page, "Second page content.")
        val out = File(dir, "edit3.pdf")
        assertTrue(PdfTextEdit.apply(src, out, listOf(TextEdit(page, rect, "Zweite Seite: Größe ÄÖÜ"))).isEmpty())
        val text = PdfOps.extractTextPages(out)[page]
        assertTrue(text, text.contains("Zweite Seite: Größe ÄÖÜ"))
        assertFalse(text, text.contains("Second page content"))
        File(ctx.getExternalFilesDir(null), "test-out").apply { mkdirs() }.let { out.copyTo(File(it, "text_edit.pdf"), true) }
    }

    @Test fun scanHasNothingToEdit() {
        val src = asset("Annual_Report.pdf")
        val out = File(dir, "edit4.pdf")
        // An empty area of the page holds no text: reported back so the editor can cover it instead.
        val failed = PdfTextEdit.apply(src, out, listOf(TextEdit(0, floatArrayOf(0.1f, 0.9f, 0.3f, 0.95f), "x")))
        assertEquals(1, failed.size)
    }
}
