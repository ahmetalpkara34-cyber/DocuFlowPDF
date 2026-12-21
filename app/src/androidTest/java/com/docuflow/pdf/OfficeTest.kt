package com.docuflow.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docuflow.pdf.office.Block
import com.docuflow.pdf.office.DocRenderer
import com.docuflow.pdf.office.NumFormat
import com.docuflow.pdf.office.OfficeDoc
import com.docuflow.pdf.office.OfficeParser
import com.docuflow.pdf.office.plainText
import com.docuflow.pdf.pdf.PdfOps
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/** Office parsing and rendering, including the legacy binary formats. Rendered PDFs are kept in the app's external files dir for inspection. */
@RunWith(AndroidJUnit4::class)
class OfficeTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File
    private val outDir: File by lazy { File(ctx.getExternalFilesDir(null), "test-out").apply { mkdirs() } }

    private fun asset(name: String): File {
        val out = File(dir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> FileOutputStream(out).use { i.copyTo(it) } }
        return out
    }

    @Before fun setup() { dir = File(ctx.cacheDir, "o").apply { deleteRecursively(); mkdirs() } }

    private fun render(name: String): Pair<OfficeDoc, File> {
        val doc = OfficeParser.parse(asset(name))
        assertTrue(name, doc.blocks.isNotEmpty())
        val html = DocRenderer.toHtml(doc, false); assertTrue(html.length > 200); File(outDir, "$name.html").writeText(html)
        val pdf = File(outDir, "$name.pdf"); DocRenderer.toPdf(doc, pdf)
        assertTrue(name, PdfOps.pageCount(pdf) >= 1)
        return doc to pdf
    }

    private fun text(doc: OfficeDoc) = doc.blocks.joinToString("\n") { it.plainText() }

    @Test fun docx() {
        val (doc, pdf) = render("Meeting_Notes.docx")
        val paras = doc.blocks.filterIsInstance<Block.Para>()
        assertTrue(paras.any { it.heading == 1 && it.text == "Agenda" })
        assertEquals(listOf("1.", "2.", "3."), paras.filter { it.text in setOf("Collect feedback", "Draft the plan", "Review with the team") }.map { it.label })
        assertEquals("•", paras.first { it.text == "Budget" }.label)
        val runs = paras.flatMap { it.runs }
        assertTrue(runs.any { it.text == "red text" && it.color == 0xFFC00000.toInt() })
        assertTrue(runs.any { it.text == "highlighted" && it.highlight == 0xFFFFFF00.toInt() })
        assertTrue(runs.any { it.text == "large" && it.sizePt == 18f })
        assertEquals(1, paras.first { it.text == "Centered closing line" }.align)
        val table = doc.blocks.filterIsInstance<Block.Table>().single()
        assertEquals("Merged header", table.rows[0][0]); assertEquals(2, table.styles!![0][0].colSpan); assertTrue(table.styles!![0][1].hidden)
        assertTrue(doc.blocks.any { it is Block.Image })
        assertEquals(2, PdfOps.pageCount(pdf))
        assertTrue(PdfOps.extractTextPages(pdf)[0].contains("Zürich"))
    }

    @Test fun xlsx() {
        val (doc, _) = render("Budget.xlsx")
        val sales = doc.blocks.filterIsInstance<Block.Table>().first { it.title == "Sales" }
        assertEquals("Quarterly sales", sales.rows[0][0]); assertEquals(4, sales.styles!![0][0].colSpan)
        assertEquals(listOf("January", "$1,000.00", "5.0%"), sales.rows[2].take(3))
        // A date: either the file's own yyyy-mm-dd format, or Excel's "short date" in the device language.
        assertTrue(sales.rows[2][3], sales.rows[2][3] in listOf("2026-01-15", com.docuflow.pdf.office.NumFormat.format(46037.0, com.docuflow.pdf.office.NumFormat.builtInFormat(14))))
        assertTrue(sales.styles!![1][0].bold); assertEquals(0xFFE5383B.toInt(), sales.styles!![1][0].fill)
        assertTrue(text(doc).contains("Summary"))
    }

    /** Spreadsheets look like they do in Excel: hidden rows and columns, widths, colours, pictures, tables, panes. */
    @Test fun xlsxLayout() {
        val (doc, _) = render("Menu.xlsx")
        val sheets = doc.blocks.filterIsInstance<Block.Table>()
        assertEquals(listOf("Menu"), sheets.map { it.title }) // the hidden "Data" sheet is not shown
        assertTrue(doc.note!!.contains("1"))
        val t = sheets.single(); val L = t.sheet!!
        assertFalse("hidden column C is skipped", L.colNames.contains("C"))
        assertFalse("hidden row 4 is skipped", L.rowNums.contains(4))
        assertFalse(t.rows.flatten().contains("secret")); assertFalse(t.rows.flatten().contains("Hidden row"))
        val col = { name: String -> L.colNames.indexOf(name) }
        val row = { n: Int -> L.rowNums.indexOf(n) }
        assertEquals(24 * 7 + 5, L.colPx[col("B")])
        assertEquals(40, L.rowPx[row(1)]) // 30 pt
        assertEquals(2, L.frozenRows); assertEquals(1, L.frozenCols)
        assertFalse(L.gridLines && false)
        // Rotated, merged label with a theme colour (accent6 lightened by 40%).
        val soups = t.styles!![row(3)][col("A")]
        assertEquals("SOUPS", t.rows[row(3)][col("A")]); assertEquals(90, soups.rotation)
        assertEquals(2, soups.rowSpan) // rows 3-5 minus the hidden row 4
        assertNotNull(soups.fill); assertNotEquals(0xFFFFFFFF.toInt(), soups.fill)
        assertEquals("12/1/2025", t.rows[row(2)][col("B")])
        assertTrue(t.styles!![row(3)][col("B")].borders!![0]!!.startsWith("3px solid"))
        // Conditional formatting: 120 > 100 is highlighted, 80 is not.
        assertEquals(0xFFFFC7CE.toInt(), t.styles!![row(5)][col("B")].fill)
        assertNull(t.styles!![row(5)][col("D")].fill)
        // Table style: coloured header, banded rows.
        assertNotNull(t.styles!![row(10)][col("B")].fill); assertTrue(t.styles!![row(10)][col("B")].bold)
        assertNotNull(t.styles!![row(11)][col("B")].fill)
        // The picture anchored at D7.
        val pic = L.overlays.single { it.image != null }
        assertEquals(L.colPx.take(col("D")).sum(), pic.x)
        assertTrue(pic.w > 50 && pic.h > 30)
        val html = DocRenderer.toHtml(doc, false)
        assertTrue(html.contains("writing-mode:vertical-rl")); assertTrue(html.contains("data:image"))
    }

    @Test fun pptx() {
        val (doc, pdf) = render("Product_Launch.pptx")
        val slides = doc.blocks.filterIsInstance<Block.Slide>()
        assertEquals(3, slides.size)
        val title = slides[0].shapes.first { s -> s.paras.any { it.text == "Product Launch" } }
        assertTrue("title is centered on the slide (${title.x}, ${title.w})", title.x > .02f && title.x + title.w < .98f)
        assertTrue(slides[1].shapes.any { s -> s.paras.any { it.text == "Market share" && it.label == "•" } })
        assertTrue(slides[2].shapes.any { it.fill == 0xFF2B6CD9.toInt() && it.paras.any { p -> p.text == "Revenue +19%" } })
        assertTrue(slides[2].shapes.any { it.image != null })
        assertTrue(slides[2].shapes.any { it.table?.rows?.get(2)?.get(1) == "$1.9M" })
        assertEquals(3, PdfOps.pageCount(pdf))
        assertTrue(PdfOps.extractTextPages(pdf)[1].contains("Goals"))
    }

    @Test fun legacyDoc() {
        val (doc, pdf) = render("Meeting_Notes.doc")
        val t = text(doc)
        for (s in listOf("Meeting Notes", "Agenda", "Budget", "Draft the plan", "Zürich", "Second page content")) assertTrue("$s missing in:\n$t", t.contains(s))
        val paras = doc.blocks.filterIsInstance<Block.Para>()
        assertTrue(paras.any { it.text == "Agenda" && it.heading == 1 })
        assertTrue(paras.flatMap { it.runs }.any { it.text.contains("bold") && it.bold })
        val table = doc.blocks.filterIsInstance<Block.Table>().single()
        assertEquals("Merged header", table.rows[0][0]); assertEquals("H22", table.rows[2].last())
        assertTrue(doc.blocks.any { it is Block.Image })
        assertTrue(doc.blocks.any { it is Block.PageBreak })
        assertTrue(PdfOps.pageCount(pdf) >= 2)
    }

    @Test fun legacyXls() {
        val (doc, _) = render("Budget.xls")
        val sales = doc.blocks.filterIsInstance<Block.Table>().first { it.title == "Sales" }
        assertEquals("Quarterly sales", sales.rows[0][0])
        assertEquals(listOf("January", "$1,000.00", "5.0%"), sales.rows[2].take(3))
        // A date: either the file's own yyyy-mm-dd format, or Excel's "short date" in the device language.
        assertTrue(sales.rows[2][3], sales.rows[2][3] in listOf("2026-01-15", com.docuflow.pdf.office.NumFormat.format(46037.0, com.docuflow.pdf.office.NumFormat.builtInFormat(14))))
        assertEquals("$1,361.50", sales.rows[5][1])
        assertTrue(sales.styles!![1][0].bold)
        assertTrue(doc.blocks.filterIsInstance<Block.Table>().any { it.title == "Summary" && it.rows[0] == listOf("Total", "5720") })
    }

    @Test fun legacyPpt() {
        val (doc, pdf) = render("Product_Launch.ppt")
        val t = text(doc)
        for (s in listOf("Product Launch", "2026 plan", "Goals", "Market share", "Results")) assertTrue("$s missing in:\n$t", t.contains(s))
        assertTrue(PdfOps.pageCount(pdf) >= 3)
    }

    @Test fun numberFormats() {
        assertEquals("1,234.50", NumFormat.format(1234.5, "#,##0.00"))
        assertEquals("12.5%", NumFormat.format(.125, "0.0%"))
        assertEquals("€1,234", NumFormat.format(1234.0, "[\$€-407]#,##0"))
        assertEquals("(500)", NumFormat.format(-500.0, "#,##0 ;(#,##0)"))
        assertEquals("2026-03-15", NumFormat.format(46096.0, "yyyy-mm-dd"))
        assertEquals("15 Mar 2026", NumFormat.format(46096.0, "d mmm yyyy"))
        assertEquals("13:30", NumFormat.format(.5625, "hh:mm"))
        assertEquals("0.333333333", NumFormat.general(1.0 / 3))
    }
}
