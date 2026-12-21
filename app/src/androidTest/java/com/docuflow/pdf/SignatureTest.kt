package com.docuflow.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docuflow.pdf.pdf.DigitalSign
import com.docuflow.pdf.pdf.PdfOps
import com.docuflow.pdf.pdf.WrongPinException
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/** Digital signatures and form display on a real Android runtime. */
@RunWith(AndroidJUnit4::class)
class SignatureTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File

    private fun asset(name: String): File {
        val out = File(dir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { i -> FileOutputStream(out).use { i.copyTo(it) } }
        return out
    }

    @Before fun setup() { dir = File(ctx.cacheDir, "sig").apply { deleteRecursively(); mkdirs() } }

    @Test fun signAndVerify() {
        val src = asset("Annual_Report.pdf")
        val cert = DigitalSign.create(ctx, "Test Signer", "signer@example.com", "DocuFlow QA", "1234".toCharArray())
        try {
            assertTrue(DigitalSign.list(ctx).any { it.file == cert.file })
            assertTrue(DigitalSign.verify(src).isEmpty())

            val out = File(dir, "signed.pdf")
            try { DigitalSign.sign(src, out, cert, "0000".toCharArray(), null, null); fail("wrong PIN accepted") } catch (_: WrongPinException) {}

            val stamp = android.graphics.Bitmap.createBitmap(420, 140, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
            DigitalSign.sign(src, out, cert, "1234".toCharArray(), "Approved", "Istanbul",
                DigitalSign.VisibleBox(0, android.graphics.RectF(.6f, .85f, .95f, .95f), stamp))
            val checks = DigitalSign.verify(out)
            assertEquals(1, checks.size)
            val c = checks[0]
            assertNull(c.error, c.error)
            assertTrue("signature should be intact", c.intact)
            assertTrue(c.coversWholeFile)
            assertTrue(c.selfSigned)
            assertEquals("Test Signer", c.signer)
            assertEquals("Approved", c.reason)
            assertEquals("Istanbul", c.location)
            // The signed file still opens, and the visible box is drawn in the bottom right corner.
            assertEquals(PdfOps.pageCount(src), PdfOps.pageCount(out))
            val view = File(dir, "signed_view.pdf")
            assertTrue(PdfOps.viewCopy(out, view))
            val page = com.docuflow.pdf.pdf.PageRenderer.open(view).use { it.render(0, 400) }
            val px = page.getPixel((400 * .8f).toInt(), (page.height * .9f).toInt())
            assertTrue("signature box should be visible", android.graphics.Color.blue(px) > 150 && android.graphics.Color.red(px) < 100)

            // Second signature on top of the first: both stay valid.
            val out2 = File(dir, "signed2.pdf")
            DigitalSign.sign(out, out2, cert, "1234".toCharArray(), "Reviewed", null,
                DigitalSign.VisibleBox(0, android.graphics.RectF(.05f, .85f, .4f, .95f), stamp))
            val two = DigitalSign.verify(out2)
            assertEquals(2, two.size)
            assertTrue(two.all { it.intact })
            assertFalse(two[0].coversWholeFile)
            assertTrue(two[1].coversWholeFile)

            // Tamper with a byte inside the signed range: the signature must break.
            val bad = File(dir, "tampered.pdf"); out.copyTo(bad)
            RandomAccessFile(bad, "rw").use { f -> f.seek(200); val b = f.read(); f.seek(200); f.write(b xor 0x01) }
            val t = try { DigitalSign.verify(bad) } catch (_: Exception) { emptyList() }
            assertTrue("tampered file must not verify", t.isEmpty() || t.none { it.intact })

            // Export to .p12 and import back.
            val imported = DigitalSign.import(ctx, cert.file, "1234".toCharArray())
            assertEquals("Test Signer", imported.name)
            DigitalSign.delete(imported)
        } finally { DigitalSign.delete(cert) }
    }

    @Test fun formFieldsVisible() {
        val form = asset("Application_Form.pdf")
        val out = File(dir, "form_view.pdf")
        assertTrue(PdfOps.viewCopy(form, out))
        assertEquals(PdfOps.pageCount(form), PdfOps.pageCount(out))
    }
}
