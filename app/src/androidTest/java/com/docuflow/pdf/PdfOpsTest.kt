package com.docuflow.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docuflow.pdf.office.DocRenderer
import com.docuflow.pdf.office.DocxWriter
import com.docuflow.pdf.office.OfficeParser
import com.docuflow.pdf.pdf.*
import com.docuflow.pdf.ui.editor.Ann
import com.docuflow.pdf.ui.editor.renderOverlay
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/** End-to-end checks of every PDF/Office operation on a real Android runtime. Test files are pushed to /data/local/tmp/testdocs. */
@RunWith(AndroidJUnit4::class)
class PdfOpsTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File
    private lateinit var src: File

    private fun asset(name: String): File {
        val out = File(dir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> FileOutputStream(out).use { i.copyTo(it) } }
        return out
    }

    @Before fun setup() {
        dir = File(ctx.cacheDir, "t").apply { deleteRecursively(); mkdirs() }
        src = asset("Annual_Report.pdf")
    }

    @Test fun renderAndText() {
        PageRenderer.open(src).use { r ->
            assertEquals(5, r.pageCount)
            val b = r.render(0, 400); assertEquals(400, b.width)
        }
        val pages = PdfOps.extractTextPages(src)
        assertEquals(5, pages.size)
        assertTrue(pages[0], pages[0].contains("Chapter 1"))
        val region = RegionText.read(src, 0, 0f, 0f, 1f, 0.12f)
        assertTrue(region, region.contains("Annual"))
    }

    /** Annotations made in other apps (here a red square with no stored appearance) are drawn by the viewer. */
    @Test fun otherAppsAnnotationsAreShown() {
        val annotated = File(dir, "annotated.pdf")
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(src).use { doc ->
            val page = doc.getPage(0)
            val box = page.cropBox
            val sq = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle(
                com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle.SUB_TYPE_SQUARE)
            sq.rectangle = com.tom_roush.pdfbox.pdmodel.common.PDRectangle(box.width * .4f, box.height * .4f, box.width * .2f, box.height * .2f)
            val red = com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor(floatArrayOf(1f, 0f, 0f),
                com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE)
            sq.color = red; sq.interiorColor = red
            page.annotations.add(sq)
            doc.save(annotated)
        }
        val view = File(dir, "annotated_view.pdf")
        assertTrue(PdfOps.viewCopy(annotated, view))
        val bmp = PageRenderer.open(view).use { it.render(0, 400) }
        val px = bmp.getPixel(200, bmp.height / 2)
        assertTrue("square should be drawn", Color.red(px) > 200 && Color.green(px) < 80)
        // A plain PDF needs no copy.
        assertFalse(PdfOps.viewCopy(src, File(dir, "plain_view.pdf")))
    }

    @Test fun mergeSplitExtractOrganize() {
        val m = File(dir, "m.pdf"); PdfOps.merge(listOf(src, src), m); assertEquals(10, PdfOps.pageCount(m))
        val parts = PdfOps.splitEvery(m, 3, dir, "p"); assertEquals(4, parts.size); assertEquals(1, PdfOps.pageCount(parts.last()))
        val rs = PdfOps.splitRanges(src, listOf("1-2", "3-5"), dir, "r"); assertEquals(listOf(2, 3), rs.map { PdfOps.pageCount(it) })
        assertEquals(listOf(0, 2, 3, 4), PdfOps.parseRanges("1, 3-", 5))
        val e = File(dir, "e.pdf"); PdfOps.extractPages(src, listOf(4, 0, 0), e, mapOf(4 to 90)); assertEquals(3, PdfOps.pageCount(e))
        val ins = File(dir, "i.pdf"); PdfOps.insertBlankPage(src, 1, ins); assertEquals(6, PdfOps.pageCount(ins))
        val ip = File(dir, "ip.pdf"); PdfOps.insertPdf(src, e, -1, ip); assertEquals(8, PdfOps.pageCount(ip))
    }

    @Test fun protectUnlock() {
        val p = File(dir, "p.pdf"); PdfOps.protect(src, "abcd", "owner", p)
        assertTrue(PdfOps.isEncrypted(p))
        try { PageRenderer.open(p).close(); fail("should need password") } catch (_: PasswordRequiredException) {}
        val u = File(dir, "u.pdf"); PdfOps.unlock(p, "abcd", u)
        assertFalse(PdfOps.isEncrypted(u)); assertEquals(5, PdfOps.pageCount(u))
        val enc = asset("Protected_1234.pdf")
        val u2 = File(dir, "u2.pdf"); PdfOps.unlock(enc, "1234", u2); assertEquals(5, PdfOps.pageCount(u2))
    }

    @Test fun imagesCompressRaster() {
        val imgs = (1..3).map { i ->
            val b = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40 * i, 120, 200)) }
            Canvas(b).drawCircle(600f, 800f, 300f, android.graphics.Paint().apply { color = Color.WHITE })
            File(dir, "img$i.jpg").also { f -> FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        }
        val pdf = File(dir, "imgs.pdf"); PdfOps.imagesToPdf(imgs, PageSizeOpt.A4, true, pdf); assertEquals(3, PdfOps.pageCount(pdf))
        val c = File(dir, "c.pdf"); PdfOps.compress(pdf, CompressLevel.MEDIUM, c); assertTrue(c.length() > 0)
        val c2 = File(dir, "c2.pdf"); PdfOps.compress(pdf, CompressLevel.HIGH, c2); assertEquals(3, PdfOps.pageCount(c2))
        val out = PdfOps.pdfToImages(src, listOf(0, 1), 72, false, dir, "x"); assertEquals(2, out.size); assertTrue(out[0].length() > 1000)
        val blank = File(dir, "b.pdf"); PdfOps.createBlank(4, PageSizeOpt.A4, PageStyle.GRID, false, blank); assertEquals(4, PdfOps.pageCount(blank))
    }

    @Test fun formsAndStamp() {
        val form = asset("Application_Form.pdf")
        val fields = PdfOps.formFields(form)
        assertTrue(fields.map { it.name }.toString(), fields.any { it.name == "name" })
        val out = File(dir, "f.pdf"); PdfOps.fillForm(form, mapOf("name" to "Jane Doe", "agree" to "true", "plan" to "Pro"), false, out)
        val again = PdfOps.formFields(out).associate { it.name to it.value }
        assertEquals("Jane Doe", again["name"]); assertEquals("Pro", again["plan"])

        val anns = listOf(
            Ann.Stroke(listOf(Offset(.1f, .1f), Offset(.3f, .2f)), androidx.compose.ui.graphics.Color.Red, .005f, false),
            Ann.TextBox(Offset(.2f, .5f), "Hello world", androidx.compose.ui.graphics.Color.Blue, .04f),
            Ann.Box(.1f, .8f, .5f, .85f, androidx.compose.ui.graphics.Color.White)
        )
        val ov = renderOverlay(anns, 595f, 842f)
        val st = File(dir, "s.pdf"); PdfOps.stampOverlays(src, mapOf(0 to ov, 2 to ov), st)
        assertEquals(5, PdfOps.pageCount(st))
        // stamped pixels must appear in the render (blue text area)
        PageRenderer.open(st).use { r ->
            val b = r.render(0, 595)
            var colored = 0
            for (x in 0 until b.width step 3) for (y in (b.height * .5f).toInt() until (b.height * .56f).toInt() step 3) {
                val p = b.getPixel(x, y); if (Color.blue(p) > 150 && Color.red(p) < 100) colored++
            }
            assertTrue("stamp not visible ($colored)", colored > 10)
        }
    }

    @Test fun officeConversions() {
        for (n in listOf("Meeting_Notes.docx", "Budget.xlsx", "Product_Launch.pptx", "notes.txt")) {
            val f = asset(n)
            val doc = OfficeParser.parse(f)
            assertTrue(n, doc.blocks.isNotEmpty())
            assertTrue(DocRenderer.toHtml(doc, false).length > 200)
            val pdf = File(dir, "$n.pdf"); DocRenderer.toPdf(doc, pdf)
            assertTrue(n, PdfOps.pageCount(pdf) >= 1)
            if (n == "Meeting_Notes.docx") {
                assertEquals(2, PdfOps.pageCount(pdf))
                assertTrue(PdfOps.extractTextPages(pdf)[0].contains("Meeting"))
            }
            if (n == "Budget.xlsx") assertTrue(DocRenderer.toHtml(doc, false).contains("February"))
            if (n == "Product_Launch.pptx") assertTrue(DocRenderer.toHtml(doc, false).contains("Goals"))
        }
        val docx = File(dir, "out.docx"); DocxWriter.writePages(PdfOps.extractTextPages(src), docx)
        val back = OfficeParser.parse(docx)
        assertTrue(back.blocks.size > 5)
    }
}
