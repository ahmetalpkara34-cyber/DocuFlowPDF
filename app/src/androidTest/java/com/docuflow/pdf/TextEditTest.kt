package com.docuflow.pdf

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docuflow.pdf.pdf.PageRenderer
import com.docuflow.pdf.pdf.PdfOps
import com.docuflow.pdf.pdf.PdfTextEdit
import com.docuflow.pdf.pdf.PdfTextLayout
import com.docuflow.pdf.pdf.TextBlock
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Real text editing: the old characters are taken out of the page and the new text is written as real text in
 * the same font, size, colour and place. Nothing is covered with white.
 */
@RunWith(AndroidJUnit4::class)
class TextEditTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File

    @Before fun setup() { PDFBoxResourceLoader.init(ctx); dir = File(ctx.cacheDir, "te").apply { deleteRecursively(); mkdirs() } }

    private fun asset(name: String): File {
        val out = File(dir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> FileOutputStream(out).use { i.copyTo(it) } }
        return out
    }

    private fun blocks(f: File, page: Int): List<TextBlock> = PDDocument.load(f).use { PdfTextLayout.page(it, page) }

    private fun block(f: File, page: Int, part: String) = blocks(f, page).firstOrNull { part in it.editText }
        ?: fail("'$part' not found on page $page") as Nothing

    /** Edits the paragraph holding [part] with [change] and returns the new file. */
    private fun edit(src: File, page: Int, part: String, name: String, change: (String) -> String): File {
        val b = block(src, page, part)
        val out = File(dir, name)
        val res = PdfTextEdit.edit(src, out, page, b.index, b.editText, change(b.editText))
        assertTrue("nothing changed", res.changed)
        File(ctx.getExternalFilesDir(null), "test-out").apply { mkdirs() }.let { out.copyTo(File(it, name), true) }
        return out
    }

    private fun glyphs(f: File, page: Int): List<TextPosition> = PDDocument.load(f).use { doc ->
        val out = mutableListOf<TextPosition>()
        object : PDFTextStripper() {
            override fun processTextPosition(text: TextPosition) { out += text }
        }.apply { startPage = page + 1; endPage = page + 1; sortByPosition = true }.getText(doc)
        out
    }

    private fun text(f: File, page: Int) = PdfOps.extractTextPages(f)[page].replace(Regex("\\s+"), " ")

    @Test fun changeWordsInALine() {
        val src = asset("Annual_Report.pdf")
        val before = glyphs(src, 0)
        val out = edit(src, 0, "Revenue rose 10%", "edit_line.pdf") { it.replace("Revenue rose 10%", "Revenue fell 3%") }
        val t = text(out, 0)
        assertTrue(t, t.contains("Revenue fell 3%")); assertFalse(t, t.contains("rose 10%"))
        assertTrue(t.contains("Revenue rose 11%") && t.contains("Line 25: The company delivered strong growth"))
        assertTrue(text(out, 1).contains("Chapter 2: Annual Report"))
        // The line starts where it did, and the lines below did not move.
        val after = glyphs(out, 0)
        fun x(gs: List<TextPosition>, s: String) = gs.joinToString("") { it.unicode }.let { all -> gs[all.indexOf(s)] }
        assertEquals(x(before, "Line 1:").xDirAdj, x(after, "Line 1:").xDirAdj, 0.3f)
        assertEquals(x(before, "Line 2:").yDirAdj, x(after, "Line 2:").yDirAdj, 0.1f)
        assertEquals(x(before, "rose 11%").xDirAdj, x(after, "rose 11%").xDirAdj, 0.1f)
    }

    @Test fun headingKeepsItsLook() {
        val src = asset("Annual_Report.pdf")
        val old = block(src, 0, "Chapter 1: Annual Report")
        val out = edit(src, 0, "Chapter 1: Annual Report", "edit_title.pdf") { "Chapter 1: Yearly Summary" }
        val t = text(out, 0)
        assertTrue(t, t.contains("Chapter 1: Yearly Summary")); assertFalse(t, t.contains("Annual Report"))
        val nb = block(out, 0, "Yearly Summary")
        assertEquals(old.size, nb.size, 0.2f); assertEquals(old.bold, nb.bold)
        assertEquals(old.lines[0].base, nb.lines[0].base, 0.2f); assertEquals(old.x0, nb.x0, 0.3f)
    }

    @Test fun lettersMissingFromTheFontUseALookAlike() {
        val src = asset("Meeting_Notes.pdf")
        val page = (0 until PdfOps.pageCount(src)).first { PdfOps.extractTextPages(src)[it].contains("Second page content") }
        val out = edit(src, page, "Second page content.", "edit_fallback.pdf") { "Zweite Seite: Größe ÄÖÜ" }
        val t = text(out, page)
        assertTrue(t, t.contains("Zweite Seite: Größe ÄÖÜ")); assertFalse(t, t.contains("Second page content"))
    }

    @Test fun originalFontIsReused() {
        val src = asset("text_chrome.pdf")
        val font = block(src, 0, "binnen vierzehn Tagen").style.fontName
        val out = edit(src, 0, "binnen vierzehn Tagen", "edit_reuse.pdf") { it.replace("binnen vierzehn Tagen", "binnen zehn Tagen") }
        val t = text(out, 0)
        assertTrue(t, t.contains("Recht, binnen zehn Tagen ohne Angabe")); assertFalse(t, t.contains("Recht, binnen vierzehn Tagen"))
        val nb = block(out, 0, "binnen zehn Tagen")
        assertEquals(font, nb.style.fontName)
        assertEquals(Texts.P1.replace("binnen vierzehn Tagen", "binnen zehn Tagen"), nb.text)
        // The other paragraphs are untouched.
        assertNotNull(blocks(out, 0).firstOrNull { it.text == Texts.P2 })
    }

    @Test fun noWhiteCoverOnAColouredBand() {
        val src = asset("text_chrome.pdf")
        val r = block(src, 0, Texts.TITLE).rect
        val out = edit(src, 0, Texts.TITLE, "edit_band.pdf") { "Rückgabebelehrung" }
        assertNotNull(block(out, 0, "Rückgabebelehrung"))
        val bmp = PageRenderer.open(out).use { it.render(0, 1190) }
        // Wherever the old title was, the band is still yellow (or blue letters): never white.
        var white = 0; var blue = 0
        for (x in (r.left * bmp.width).toInt() until (r.right * bmp.width).toInt()) for (y in (r.top * bmp.height).toInt() until (r.bottom * bmp.height).toInt()) {
            val p = bmp.getPixel(x, y)
            if (Color.red(p) > 245 && Color.green(p) > 245 && Color.blue(p) > 245) white++
            if (Color.blue(p) > 140 && Color.red(p) < 90) blue++
        }
        assertEquals("white pixels in the band", 0, white)
        assertTrue("blue title letters: $blue", blue > 50)
        assertFalse(text(out, 0).contains(Texts.TITLE))
    }

    @Test fun textInsideAFormXObject() {
        val src = asset("text_tricky.pdf")
        val out = edit(src, 0, "Text in einem Formularobjekt", "edit_form.pdf") { "Text im Formular geändert" }
        val t = text(out, 0)
        assertTrue(t, t.contains("Text im Formular geändert")); assertFalse(t, t.contains("einem Formularobjekt"))
        val nb = block(out, 0, "Formular geändert")
        assertTrue(nb.bold); assertEquals(12f, nb.size, 0.2f)
        assertTrue("colour ${Integer.toHexString(nb.color)}", Color.red(nb.color) > 130 && Color.green(nb.color) < 60)
    }

    @Test fun justifiedParagraphStaysJustified() {
        val src = asset("text_tricky.pdf")
        val old = block(src, 0, "Zur Wahrung der Widerrufsfrist")
        val out = edit(src, 0, "Zur Wahrung der Widerrufsfrist", "edit_justify.pdf") { it.replace("Mitteilung", "schriftliche Mitteilung") }
        val nb = block(out, 0, "schriftliche Mitteilung")
        assertEquals((Texts.P3 + " " + Texts.P5).replace("Mitteilung", "schriftliche Mitteilung"), nb.text)
        assertEquals(old.x1, nb.x1, 0.5f)
        // Full lines still reach the right margin.
        nb.lines.dropLast(1).forEach { assertEquals(old.x1, it.x1, 1.5f) }
        assertEquals(old.lines[0].base, nb.lines[0].base, 0.1f)
    }

    @Test fun turnedPage() {
        val src = asset("text_tricky.pdf")
        val out = edit(src, 1, "neunzig Grad", "edit_turned.pdf") { it.replace("neunzig Grad", "90 Grad") }
        val t = text(out, 1)
        assertTrue(t, t.contains("Diese Seite ist um 90 Grad gedreht.")); assertTrue(t.contains("Der Text muss trotzdem gefunden werden."))
    }

    @Test fun unchangedTextChangesNothing() {
        val src = asset("Annual_Report.pdf")
        val b = block(src, 0, "Chapter 1")
        assertFalse(PdfTextEdit.edit(src, File(dir, "same.pdf"), 0, b.index, b.editText, b.editText).changed)
    }
}
