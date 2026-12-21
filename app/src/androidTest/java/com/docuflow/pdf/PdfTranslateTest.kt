package com.docuflow.pdf

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docuflow.pdf.pdf.PageRenderer
import com.docuflow.pdf.pdf.PdfTranslate
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Translating a PDF in place: paragraphs are found with their box and colours, and the translation replaces them. */
@RunWith(AndroidJUnit4::class)
class PdfTranslateTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File

    @Before fun setup() { PDFBoxResourceLoader.init(ctx); dir = File(ctx.cacheDir, "tr").apply { deleteRecursively(); mkdirs() } }

    /** A heading in blue on a yellow band, a two-line paragraph and a row with two columns. */
    private fun sample(): File {
        val f = File(dir, "sample.pdf")
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4); doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.setNonStrokingColor(1f, .93f, .55f); cs.addRect(40f, 760f, 515f, 40f); cs.fill()
                cs.beginText(); cs.setNonStrokingColor(.1f, .2f, .8f); cs.setFont(PDType1Font.HELVETICA_BOLD, 22f)
                cs.newLineAtOffset(50f, 772f); cs.showText("Annual Report"); cs.endText()
                cs.beginText(); cs.setNonStrokingColor(0f, 0f, 0f); cs.setFont(PDType1Font.HELVETICA, 12f); cs.setLeading(15f)
                cs.newLineAtOffset(50f, 720f); cs.showText("Our sales grew strongly this year and we opened")
                cs.newLine(); cs.showText("three new shops in the city centre."); cs.endText()
                cs.beginText(); cs.setFont(PDType1Font.HELVETICA, 12f); cs.newLineAtOffset(50f, 600f); cs.showText("Left column"); cs.endText()
                cs.beginText(); cs.setFont(PDType1Font.HELVETICA, 12f); cs.newLineAtOffset(330f, 600f); cs.showText("Right column"); cs.endText()
            }
            doc.save(f)
        }
        return f
    }

    @Test fun findsParagraphs() {
        val blocks = PDDocument.load(sample()).use { PdfTranslate.blocks(it) }
        assertEquals(listOf("Annual Report", "Our sales grew strongly this year and we opened three new shops in the city centre.", "Left column", "Right column"),
            blocks.map { it.text })
        assertTrue(blocks[0].bold); assertFalse(blocks[1].bold)
        assertEquals(22f, blocks[0].size, 1f)
        assertTrue("columns are separate boxes", blocks[3].x0 > blocks[2].x1)
    }

    private fun asset(name: String): File {
        val out = File(dir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> java.io.FileOutputStream(out).use { i.copyTo(it) } }
        return out
    }

    /** A real web page: every paragraph is replaced in place, in the page's own look, without white boxes. */
    @Test fun translatesAWebPageInPlace() {
        val src = asset("text_chrome.pdf"); val out = File(dir, "chrome_en.pdf")
        val en = mapOf(Texts.TITLE to "Cancellation policy", "Widerrufsrecht" to "Right of withdrawal",
            Texts.P1 to "You have the right to withdraw from this contract within fourteen days without giving any reason. " +
                "The withdrawal period is fourteen days from the day on which you or a third party named by you, who is not the carrier, took possession of the last goods.",
            Texts.P3 to "To meet the withdrawal deadline, it is sufficient for you to send your notice before the withdrawal period has expired.",
            "Folgen des Widerrufs" to "Effects of withdrawal",
            Texts.C1 to "The right of withdrawal does not apply to sealed goods that are not suitable for return for health or hygiene reasons once their seal has been removed.",
            "Artikel" to "Item", "Menge" to "Quantity", "Preis" to "Price", "Pflegecreme" to "Care cream")
        val blocks = PDDocument.load(src).use { PdfTranslate.blocks(it) }.filter { it.page == 0 }
        val tr = blocks.map { en[it.text] ?: it.text.uppercase() }
        PageRenderer.open(src).use { r -> PdfTranslate.write(src, out, null, blocks, tr) { pi, w -> r.render(pi, w) } }
        File(ctx.getExternalFilesDir(null), "test-out").apply { mkdirs() }.let { out.copyTo(File(it, "translate_chrome.pdf"), true) }
        val text = PDDocument.load(out).use { PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(it) }.replace(Regex("\\s+"), " ")
        listOf("Cancellation policy", "Right of withdrawal", "took possession of the last goods.", "Quantity", "Care cream").forEach { assertTrue("missing $it", text.contains(it)) }
        assertFalse(text, text.contains("binnen vierzehn Tagen ohne Angabe") || text.contains("Widerrufsbelehrung"))
        // The heading keeps its yellow band: no white box where the German title was.
        val title = blocks.first { it.text == Texts.TITLE }.rect
        val bmp = PageRenderer.open(out).use { it.render(0, 1190) }
        var white = 0
        for (x in (title.left * bmp.width).toInt() until (title.right * bmp.width).toInt()) for (y in (title.top * bmp.height).toInt() until (title.bottom * bmp.height).toInt()) {
            val p = bmp.getPixel(x, y); if (Color.red(p) > 245 && Color.green(p) > 245 && Color.blue(p) > 245) white++
        }
        assertEquals(0, white)
    }

    @Test fun writesTranslationInPlace() {
        val src = sample(); val out = File(dir, "out.pdf")
        val blocks = PDDocument.load(src).use { PdfTranslate.blocks(it) }
        val tr = listOf("Yıllık Rapor", "Satışlarımız bu yıl güçlü biçimde arttı ve şehir merkezinde üç yeni mağaza açtık.", "Sol sütun", "Sağ sütun")
        PageRenderer.open(src).use { r -> PdfTranslate.write(src, out, null, blocks, tr) { pi, w -> r.render(pi, w) } }
        val text = PDDocument.load(out).use { PDFTextStripper().getText(it) }
        tr.forEach { assertTrue("missing: $it in $text", text.replace(Regex("\\s+"), " ").contains(it.split(' ').first())) }
        assertFalse("original words were removed", text.contains("Annual") || text.contains("shops") || text.contains("Left column"))
        assertTrue(text.contains("Yıllık") && text.contains("Sağ"))
        // The heading keeps its yellow band and is written in blue.
        val bmp = PageRenderer.open(out).use { it.render(0, 595) }
        val band = bmp.getPixel(300, 52)
        assertTrue("yellow kept: ${Integer.toHexString(band)}", Color.red(band) > 200 && Color.blue(band) < 190)
        var blue = 0
        for (x in 50..250) for (y in 45..65) { val p = bmp.getPixel(x, y); if (Color.blue(p) > 120 && Color.red(p) < 90) blue++ }
        assertTrue("blue heading text: $blue", blue > 30)
    }
}
