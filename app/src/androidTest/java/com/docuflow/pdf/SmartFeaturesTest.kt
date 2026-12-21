package com.docuflow.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docuflow.pdf.ai.AiAction
import com.docuflow.pdf.ai.OfflineAi
import com.docuflow.pdf.office.Block
import com.docuflow.pdf.office.OfficeParser
import com.docuflow.pdf.office.PdfToWord
import com.docuflow.pdf.pdf.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/** PDF to Word, OCR, page-edge detection and the on-device AI. */
@RunWith(AndroidJUnit4::class)
class SmartFeaturesTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File

    private fun asset(name: String): File {
        val out = File(dir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> FileOutputStream(out).use { i.copyTo(it) } }
        return out
    }

    @Before fun setup() { dir = File(ctx.cacheDir, "smart").apply { deleteRecursively(); mkdirs() } }

    @Test fun pdfToWordKeepsStructure() {
        val out = File(dir, "notes.docx")
        assertTrue(PdfToWord.convert(asset("Meeting_Notes.pdf"), out))
        File(ctx.getExternalFilesDir(null), "test-out").apply { mkdirs() }.let { out.copyTo(File(it, "Meeting_Notes_from_pdf.docx"), true) }
        val doc = OfficeParser.parse(out)
        val paras = doc.blocks.filterIsInstance<Block.Para>()
        val dump = paras.joinToString("\n") { "h${it.heading} a${it.align} | ${it.text}" }
        assertTrue(dump, paras.any { it.heading > 0 && it.text.contains("Meeting Notes") })
        assertTrue(dump, paras.any { it.heading > 0 && it.text.trim() == "Agenda" })
        assertTrue(dump, paras.flatMap { it.runs }.any { it.bold && it.text.contains("bold") })
        assertTrue(dump, paras.flatMap { it.runs }.any { it.italic && it.text.contains("italic") })
        assertTrue(dump, paras.flatMap { it.runs }.any { it.color != null && it.color != 0xFF000000.toInt() && it.text.contains("red") })
        assertTrue(dump, paras.any { it.align == 1 && it.text.contains("Centered closing line") })
        assertTrue(dump, paras.any { it.text.contains("Zürich") })
        assertTrue(dump, paras.any { it.text.contains("Second page content") })
        // The wrapped first paragraph is joined back into one paragraph.
        assertTrue(dump, paras.any { it.text.contains("large words. Unicode: café") })
        assertTrue("image kept", doc.blocks.any { it is Block.Image })
    }

    @Test fun ocrMakesScanSearchable() {
        // Simulate a scan: render a page to a photo and wrap it in an image-only PDF.
        val src = asset("Annual_Report.pdf")
        val jpg = File(dir, "page.jpg")
        PageRenderer.open(src).use { r -> val b = r.render(0, 1600); FileOutputStream(jpg).use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
        val scan = File(dir, "scan.pdf"); PdfOps.imagesToPdf(listOf(jpg), PageSizeOpt.A4, false, scan)
        assertTrue(PdfOps.extractTextPages(scan)[0].isBlank())
        val out = File(dir, "scan_ocr.pdf")
        assertEquals(1, Ocr.makeSearchable(scan, out))
        val text = PdfOps.extractTextPages(out)[0]
        assertTrue(text, text.contains("Annual Report"))
        assertTrue(text, text.contains("Revenue rose"))
        // The page still looks the same: text is invisible.
        assertEquals(1, PdfOps.pageCount(out))
        // OCR text for the AI / PDF to Word fallback.
        Ocr.pdfText(scan)[0].let { assertTrue(it, it.contains("Annual Report")) }
    }

    @Test fun detectsPageEdges() {
        val w = 800; val h = 1000
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(Color.rgb(70, 60, 50))
        val corners = floatArrayOf(150f, 120f, 640f, 170f, 700f, 880f, 110f, 830f)
        val path = Path().apply { moveTo(corners[0], corners[1]); lineTo(corners[2], corners[3]); lineTo(corners[4], corners[5]); lineTo(corners[6], corners[7]); close() }
        c.drawPath(path, Paint().apply { color = Color.rgb(245, 245, 240); isAntiAlias = true })
        c.drawText("Some text on the page", 250f, 400f, Paint().apply { color = Color.BLACK; textSize = 30f })
        val q = DocDetect.detect(bmp)
        assertNotNull(q)
        for (i in 0 until 4) {
            assertEquals("x$i", corners[i * 2] / w, q!![i * 2], 0.03f)
            assertEquals("y$i", corners[i * 2 + 1] / h, q[i * 2 + 1], 0.03f)
        }
        val flat = DocDetect.warp(bmp, q!!)
        // The straightened page is almost all paper.
        val px = IntArray(flat.width * flat.height); flat.getPixels(px, 0, flat.width, 0, 0, flat.width, flat.height)
        assertTrue(px.count { Color.red(it) > 200 } > px.size * 0.9)
        // A plain photo with no page gives no outline.
        val plain = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
        assertNull(DocDetect.detect(plain))
        // Rotation keeps the same corners.
        val r4 = (1..4).fold(q) { acc, _ -> DocDetect.rotateCw(acc) }
        for (i in q.indices) assertTrue(abs(r4[i] - q[i]) < 1e-5)
    }

    @Test fun offlineAi() {
        val text = """[Page 1]
Quarterly Report

The company delivered strong growth this quarter. Revenue rose by 19 percent compared with last year.
Our new product line in Europe sold better than expected. Customers praised the battery life.
The weather was mild. Office plants were watered regularly.
Costs increased slightly because of new hires in the support team.

[Page 2]
Next year we plan to expand into three new countries. Hiring will continue in sales and support.
Contact: finance@example.com, phone +90 532 123 45 67, IBAN TR33 0006 1005 1978 6457 8413 26.
"""
        val sum = OfflineAi.run(AiAction.SUMMARIZE, text, "English", "")
        assertTrue(sum, sum.contains("Revenue rose") || sum.contains("strong growth"))
        val kp = OfflineAi.run(AiAction.KEY_POINTS, text, "English", "")
        assertTrue(kp, kp.lines().all { it.startsWith("• ") } && kp.lines().size >= 3)
        val ans = OfflineAi.run(AiAction.ASK, text, "English", "Which countries will we expand into?")
        assertTrue(ans, ans.contains("Page 2") && ans.contains("expand"))
        val sens = OfflineAi.run(AiAction.SENSITIVE, text, "English", "")
        assertTrue(sens, sens.contains("IBAN") && sens.contains("@") .not() && sens.contains("fi*"))
        val mm = OfflineAi.run(AiAction.MIND_MAP, text, "English", "")
        assertTrue(mm, mm.lines().first() == "Quarterly Report" && mm.lines().any { it.startsWith("- ") })
        try { OfflineAi.run(AiAction.GRAMMAR, text, "English", ""); fail() } catch (_: Exception) {}
    }
}
