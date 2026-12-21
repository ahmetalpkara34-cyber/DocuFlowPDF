package com.docuflow.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docuflow.pdf.pdf.Align
import com.docuflow.pdf.pdf.PdfTextLayout
import com.docuflow.pdf.pdf.TextBlock
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Finding paragraphs in PDFs made by different programs (see scripts/make_text_test_pdfs.py): whole paragraphs,
 * headings apart, columns and table cells apart, true sizes and colours, text in form XObjects and on turned pages.
 */
@RunWith(AndroidJUnit4::class)
class TextLayoutTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File

    @Before fun setup() { PDFBoxResourceLoader.init(ctx); dir = File(ctx.cacheDir, "tl").apply { deleteRecursively(); mkdirs() } }

    private fun asset(name: String): File {
        val out = File(dir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> FileOutputStream(out).use { i.copyTo(it) } }
        return out
    }

    private fun blocks(name: String, page: Int): List<TextBlock> = PDDocument.load(asset(name)).use { PdfTextLayout.page(it, page) }.also { dump(name, page, it) }

    /** Writes what was found next to the test output, to look at when a test fails. */
    private fun dump(name: String, page: Int, bs: List<TextBlock>) {
        val d = File(ctx.getExternalFilesDir(null), "test-out").apply { mkdirs() }
        File(d, "layout_${name}_$page.txt").writeText(bs.joinToString("\n\n") { b ->
            "#${b.index} ${b.align} size=${"%.2f".format(b.size)} bold=${b.bold} italic=${b.italic} color=${Integer.toHexString(b.color)} " +
                "font=${b.style.fontName} lines=${b.lines.size} pitch=${"%.2f".format(b.pitch)} rect=${b.rect}\n${b.editText}"
        })
    }

    private fun List<TextBlock>.with(text: String) = firstOrNull { it.text == text } ?: fail("no block '$text' in:\n" + joinToString("\n") { "• " + it.text }) as Nothing
    private fun List<TextBlock>.endingWith(text: String) = firstOrNull { it.text.endsWith(text) } ?: fail("no block ending '$text' in:\n" + joinToString("\n") { "• " + it.text }) as Nothing

    private fun near(c: Int, rgb: Int) = Math.abs((c shr 16 and 255) - (rgb shr 16 and 255)) + Math.abs((c shr 8 and 255) - (rgb shr 8 and 255)) + Math.abs((c and 255) - (rgb and 255)) < 30

    @Test fun chromePage() {
        val bs = blocks("text_chrome.pdf", 0)
        val title = bs.with(Texts.TITLE)
        assertTrue(title.bold); assertEquals(15f, title.size, 0.3f); assertTrue("title colour ${Integer.toHexString(title.color)}", near(title.color, 0x1a3fb3))
        bs.with("Widerrufsrecht").let { assertTrue(it.bold); assertEquals(11f, it.size, 0.3f) }
        for (p in listOf(Texts.P1, Texts.P2, Texts.P3, Texts.P4, Texts.C1, Texts.C2)) assertEquals(10f, bs.with(p).size, 0.3f)
        assertEquals(Align.JUSTIFY, bs.with(Texts.P4).align)
        assertTrue(near(bs.with(Texts.P5).color, 0x1f3b8c))
        // List items (their bullets are drawn as shapes here) are separate lines.
        Texts.LIST.forEach { bs.flatMap { b -> b.segments() }.endingWith(it) }
        // The two columns are two paragraphs side by side.
        assertTrue(bs.with(Texts.C2).rect.left > bs.with(Texts.C1).rect.right)
        // Table cells are apart.
        listOf("Artikel", "Menge", "Preis", "Duftset Classic", "29,95 €", "Pflegecreme", "12,50 €").forEach { bs.flatMap { b -> b.segments() }.with(it) }
    }

    @Test fun writerPage() {
        val bs = blocks("text_writer.pdf", 0)
        bs.with(Texts.TITLE).let { assertTrue(it.bold); assertEquals(15f, it.size, 0.3f) }
        for (p in listOf(Texts.P1, Texts.P2, Texts.P3, Texts.P4, Texts.P5, Texts.C1, Texts.C2)) bs.with(p)
        assertEquals(Align.JUSTIFY, bs.with(Texts.P2).align)
        Texts.LIST.forEach { bs.endingWith(it) }
        val cells = bs.flatMap { it.segments() }.map { it.text }
        listOf("Artikel", "Duftset Classic", "Pflegecreme", "29,95 €").forEach { assertTrue("cell $it in $cells", it in cells) }
        val p2 = blocks("text_writer.pdf", 1)
        p2.with(Texts.H4); p2.with(Texts.P6); assertTrue(p2.with(Texts.END).bold)
    }

    @Test fun trickyPage() {
        val bs = blocks("text_tricky.pdf", 0)
        // Font size 1 scaled by the page matrix: the true size is 10.
        val scaled = bs.with("Dieser Absatz wurde mit skalierter Schrift geschrieben, wie es manche Programme tun: die Schriftgröße steht nicht im Textbefehl, sondern in der Transformationsmatrix der Seite.")
        assertEquals(10f, scaled.size, 0.2f); assertEquals(3, scaled.lines.size)
        bs.with("Wörter ohne Leerzeichen werden einzeln gesetzt")
        bs.with("Einzeln gesetzte Buchstaben")
        val form = bs.with("Text in einem Formularobjekt")
        assertTrue(form.bold); assertEquals(12f, form.size, 0.2f); assertTrue("form colour ${Integer.toHexString(form.color)}", near(form.color, 0x991a1a))
        assertEquals(Align.JUSTIFY, bs.with(Texts.P3 + " " + Texts.P5).align)
        val labels = bs.flatMap { it.segments() }.map { it.text }
        listOf("Rechnungsnummer", "2024-0815", "Kundennummer", "K-4711").forEach { assertTrue("$it in $labels", it in labels) }
        // A page turned sideways: the text is found and its box stands upright on the shown page.
        val turned = blocks("text_tricky.pdf", 1)
        val t = turned.with("Diese Seite ist um neunzig Grad gedreht. Der Text muss trotzdem gefunden werden.")
        assertEquals("Diese Seite ist um neunzig Grad gedreht.\nDer Text muss trotzdem gefunden werden.", t.editText)
        assertTrue("turned box ${t.rect}", t.rect.height() > t.rect.width() * 2)
    }
}

/** The text of the test PDFs (scripts/make_text_test_pdfs.py). */
object Texts {
    const val TITLE = "Widerrufsbelehrung"
    const val P1 = "Sie haben das Recht, binnen vierzehn Tagen ohne Angabe von Gründen diesen Vertrag zu widerrufen. " +
        "Die Widerrufsfrist beträgt vierzehn Tage ab dem Tag, an dem Sie oder ein von Ihnen benannter Dritter, " +
        "der nicht der Beförderer ist, die letzte Ware in Besitz genommen haben bzw. hat."
    const val P2 = "Um Ihr Widerrufsrecht auszuüben, müssen Sie uns (Muster GmbH, Beispielstraße 12, 10115 Berlin, " +
        "Telefon: 030 1234567, E-Mail: service@muster-shop.example) mittels einer eindeutigen Erklärung " +
        "(z.B. ein mit der Post versandter Brief, Telefax oder E-Mail) über Ihren Entschluss, diesen Vertrag zu " +
        "widerrufen, informieren. Sie können dafür das beigefügte Muster-Widerrufsformular verwenden, das jedoch " +
        "nicht vorgeschrieben ist."
    const val P3 = "Zur Wahrung der Widerrufsfrist reicht es aus, dass Sie die Mitteilung über die Ausübung des " +
        "Widerrufsrechts vor Ablauf der Widerrufsfrist absenden."
    const val P4 = "Wenn Sie diesen Vertrag widerrufen, haben wir Ihnen alle Zahlungen, die wir von Ihnen erhalten haben, " +
        "einschließlich der Lieferkosten (mit Ausnahme der zusätzlichen Kosten, die sich daraus ergeben, dass Sie " +
        "eine andere Art der Lieferung als die von uns angebotene, günstigste Standardlieferung gewählt haben), " +
        "unverzüglich und spätestens binnen vierzehn Tagen ab dem Tag zurückzuzahlen, an dem die Mitteilung über " +
        "Ihren Widerruf dieses Vertrags bei uns eingegangen ist. Für diese Rückzahlung verwenden wir dasselbe " +
        "Zahlungsmittel, das Sie bei der ursprünglichen Transaktion eingesetzt haben, es sei denn, mit Ihnen wurde " +
        "ausdrücklich etwas anderes vereinbart; in keinem Fall werden Ihnen wegen dieser Rückzahlung Entgelte berechnet."
    const val P5 = "Wir können die Rückzahlung verweigern, bis wir die Waren wieder zurückerhalten haben oder bis Sie den " +
        "Nachweis erbracht haben, dass Sie die Waren zurückgesandt haben, je nachdem, welches der frühere Zeitpunkt ist."
    val LIST = listOf("Die Kosten der Rücksendung tragen wir.", "Bitte verwenden Sie nach Möglichkeit die Originalverpackung.",
        "Beschädigte Ware melden Sie bitte innerhalb von drei Tagen.")
    const val C1 = "Das Widerrufsrecht besteht nicht bei Verträgen zur Lieferung versiegelter Waren, die aus Gründen des " +
        "Gesundheitsschutzes oder der Hygiene nicht zur Rückgabe geeignet sind, wenn ihre Versiegelung nach der " +
        "Lieferung entfernt wurde."
    const val C2 = "Es besteht ferner nicht bei Verträgen zur Lieferung von Waren, die nach Kundenspezifikation angefertigt " +
        "werden oder eindeutig auf die persönlichen Bedürfnisse des Verbrauchers zugeschnitten sind."
    const val H4 = "Muster-Widerrufsformular"
    const val P6 = "Wenn Sie den Vertrag widerrufen wollen, dann füllen Sie bitte dieses Formular aus und senden Sie es " +
        "zurück. Das Formular ist nicht vorgeschrieben; eine eindeutige Erklärung genügt."
    const val END = "-Ende der Widerrufsbelehrung-"
}
