package com.docuflow.pdf.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationPopup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDComboBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDListBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDNonTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

enum class PageSizeOpt(val w: Float, val h: Float) { A4(595f, 842f), LETTER(612f, 792f), FIT(0f, 0f) }
enum class PageStyle { BLANK, LINED, GRID, DOTTED }
enum class CompressLevel { LOW, MEDIUM, HIGH }

data class FormFieldInfo(val name: String, val kind: String, val value: String, val options: List<String>)

/** Every PDF operation used by the tools: merge, split, compress, protect, convert, organize, forms and stamping. */
object PdfOps {

    private fun load(f: File, password: String? = null): PDDocument =
        if (password.isNullOrEmpty()) PDDocument.load(f, MemoryUsageSetting.setupTempFileOnly())
        else PDDocument.load(f, password, MemoryUsageSetting.setupTempFileOnly())

    fun isEncrypted(f: File): Boolean = try {
        PDDocument.load(f).use { it.isEncrypted }
    } catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) { true }

    fun pageCount(f: File, password: String? = null): Int = load(f, password).use { it.numberOfPages }

    // ---------- merge / split / organize ----------

    fun merge(files: List<File>, out: File) {
        val m = PDFMergerUtility()
        files.forEach { m.addSource(it) }
        m.destinationFileName = out.absolutePath
        m.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
    }

    /** Parses "1-3, 5, 8-" into 0-based page indices. */
    fun parseRanges(spec: String, count: Int): List<Int> {
        val res = mutableListOf<Int>()
        spec.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { part ->
            if ('-' in part) {
                val (a, b) = part.split('-', limit = 2).map { it.trim() }
                val s = (a.toIntOrNull() ?: 1).coerceIn(1, count)
                val e = (b.toIntOrNull() ?: count).coerceIn(1, count)
                if (s <= e) (s..e).forEach { res += it - 1 } else (s downTo e).forEach { res += it - 1 }
            } else part.toIntOrNull()?.let { if (it in 1..count) res += it - 1 }
        }
        return res
    }

    /** Builds a new PDF from [pages] (0-based, any order, duplicates allowed) with optional extra rotation. */
    fun extractPages(src: File, pages: List<Int>, out: File, rotations: Map<Int, Int> = emptyMap()) {
        load(src).use { doc ->
            PDDocument().use { dst ->
                pages.forEach { i ->
                    val imported = dst.importPage(doc.getPage(i))
                    val r = rotations[i] ?: 0
                    if (r != 0) imported.rotation = (imported.rotation + r + 360) % 360
                }
                dst.save(out)
            }
        }
    }

    /** Splits into one file per group of [every] pages. */
    fun splitEvery(src: File, every: Int, outDir: File, baseName: String): List<File> {
        val n = pageCount(src)
        val outs = mutableListOf<File>()
        var start = 0; var part = 1
        while (start < n) {
            val end = minOf(n, start + every)
            val f = File(outDir, "${baseName}_part$part.pdf")
            extractPages(src, (start until end).toList(), f)
            outs += f; start = end; part++
        }
        return outs
    }

    /** Splits by custom ranges, e.g. ["1-3", "4-6"]; each range becomes its own file. */
    fun splitRanges(src: File, ranges: List<String>, outDir: File, baseName: String): List<File> {
        val n = pageCount(src)
        return ranges.mapIndexedNotNull { i, r ->
            val pages = parseRanges(r, n)
            if (pages.isEmpty()) null else File(outDir, "${baseName}_${i + 1}.pdf").also { extractPages(src, pages, it) }
        }
    }

    fun insertBlankPage(src: File, afterIndex: Int, out: File) {
        load(src).use { doc ->
            val ref = doc.getPage(afterIndex.coerceIn(0, doc.numberOfPages - 1)).mediaBox
            val page = PDPage(PDRectangle(ref.width, ref.height))
            insertAt(doc, page, afterIndex + 1)
            doc.save(out)
        }
    }

    fun insertPdf(src: File, other: File, afterIndex: Int, out: File) {
        load(src).use { doc ->
            load(other).use { o ->
                var pos = afterIndex + 1
                for (p in o.pages) {
                    val imported = doc.importPage(p) // appended at end
                    doc.pages.remove(imported)
                    insertAt(doc, imported, pos++)
                }
                doc.save(out)
            }
        }
    }

    fun insertImages(src: File, images: List<File>, afterIndex: Int, out: File) {
        load(src).use { doc ->
            var pos = afterIndex + 1
            images.forEach { img ->
                val page = imagePage(doc, img, PageSizeOpt.A4) ?: return@forEach
                doc.pages.remove(page)
                insertAt(doc, page, pos++)
            }
            doc.save(out)
        }
    }

    private fun insertAt(doc: PDDocument, page: PDPage, index: Int) {
        if (index >= doc.numberOfPages) doc.addPage(page)
        else doc.pages.insertBefore(page, doc.getPage(index))
    }

    // ---------- security ----------

    fun protect(src: File, userPw: String, ownerPw: String, out: File) {
        load(src).use { doc ->
            val policy = StandardProtectionPolicy(ownerPw.ifEmpty { userPw }, userPw, AccessPermission())
            policy.encryptionKeyLength = 128
            doc.protect(policy)
            doc.save(out)
        }
    }

    /** Removes the password. Throws InvalidPasswordException when it is wrong. */
    fun unlock(src: File, password: String, out: File) {
        load(src, password).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            doc.save(out)
        }
    }

    // ---------- compression ----------

    fun compress(src: File, level: CompressLevel, out: File) {
        if (level == CompressLevel.HIGH) { rasterize(src, out, 100, 55); return }
        val quality = if (level == CompressLevel.LOW) 0.75f else 0.5f
        val maxSide = if (level == CompressLevel.LOW) 2200 else 1400
        load(src).use { doc ->
            val seen = HashSet<Any>()
            for (page in doc.pages) {
                val res = page.resources ?: continue
                for (name in res.xObjectNames.toList()) {
                    val xo = runCatching { res.getXObject(name) }.getOrNull()
                    if (xo !is PDImageXObject || !seen.add(xo.cosObject)) continue
                    runCatching {
                        var bmp = xo.image ?: return@runCatching
                        if (xo.isStencil || bmp.hasAlpha() && xo.cosObject.containsKey(COSName.SMASK)) return@runCatching
                        val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
                        if (scale < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
                        val jpg = JPEGFactory.createFromImage(doc, bmp, quality)
                        val before = xo.cosObject.length
                        if (jpg.cosObject.length < before) res.put(name, jpg)
                    }
                }
            }
            doc.save(out)
        }
        // If nothing could be gained, fall back to a light rasterization only when it is clearly smaller.
        if (out.length() >= src.length()) {
            val tmp = File(out.parentFile, out.nameWithoutExtension + ".tmp.pdf")
            rasterize(src, tmp, 120, 65)
            if (tmp.length() < out.length()) { out.delete(); tmp.renameTo(out) } else tmp.delete()
        }
    }

    /** Re-renders each page as a JPEG image (smallest result, text is no longer selectable). */
    fun rasterize(src: File, out: File, dpi: Int, quality: Int) {
        PageRenderer.open(src).use { r ->
            PDDocument().use { doc ->
                for (i in 0 until r.pageCount) {
                    val (w, h) = r.pageSize(i)
                    val bmp = r.render(i, (w / 72f * dpi).toInt())
                    val page = PDPage(PDRectangle(w, h)); doc.addPage(page)
                    val img = JPEGFactory.createFromImage(doc, bmp, quality / 100f)
                    PDPageContentStream(doc, page).use { it.drawImage(img, 0f, 0f, w, h) }
                    bmp.recycle()
                }
                doc.save(out)
            }
        }
    }

    // ---------- images ----------

    private fun decodeScaled(f: File, maxSide: Int = 2400): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return ImageUtils.applyExifRotation(f, bmp)
    }

    private fun imagePage(doc: PDDocument, img: File, size: PageSizeOpt, margin: Float = 0f): PDPage? {
        val bmp = decodeScaled(img) ?: return null
        val x = JPEGFactory.createFromImage(doc, bmp, 0.88f)
        val (pw, ph) = if (size == PageSizeOpt.FIT) bmp.width * 0.75f to bmp.height * 0.75f
        else if (bmp.width > bmp.height) size.h to size.w else size.w to size.h
        val page = PDPage(PDRectangle(pw, ph)); doc.addPage(page)
        val aw = pw - 2 * margin; val ah = ph - 2 * margin
        val s = minOf(aw / bmp.width, ah / bmp.height)
        val dw = bmp.width * s; val dh = bmp.height * s
        PDPageContentStream(doc, page).use { it.drawImage(x, (pw - dw) / 2, (ph - dh) / 2, dw, dh) }
        bmp.recycle()
        return page
    }

    fun imagesToPdf(images: List<File>, size: PageSizeOpt, margin: Boolean, out: File) {
        PDDocument().use { doc ->
            images.forEach { imagePage(doc, it, size, if (margin && size != PageSizeOpt.FIT) 24f else 0f) }
            doc.save(out)
        }
    }

    fun pdfToImages(src: File, pages: List<Int>?, dpi: Int, png: Boolean, outDir: File, base: String): List<File> {
        val outs = mutableListOf<File>()
        PageRenderer.open(src).use { r ->
            val list = pages ?: (0 until r.pageCount).toList()
            list.forEach { i ->
                val (w, _) = r.pageSize(i)
                val bmp = r.render(i, (w / 72f * dpi).toInt())
                val f = File(outDir, "${base}_page${i + 1}.${if (png) "png" else "jpg"}")
                FileOutputStream(f).use { bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it) }
                bmp.recycle(); outs += f
            }
        }
        return outs
    }

    // ---------- text ----------

    fun extractTextPages(src: File, password: String? = null): List<String> = load(src, password).use { doc ->
        val s = PDFTextStripper().apply { sortByPosition = true }
        (1..doc.numberOfPages).map { p -> s.startPage = p; s.endPage = p; s.getText(doc).trim() }
    }

    // ---------- create ----------

    /** Creates a new PDF with ruled/grid/dotted/blank pages. */
    fun createBlank(pages: Int, size: PageSizeOpt, style: PageStyle, landscape: Boolean, out: File) {
        val base = if (size == PageSizeOpt.FIT) PageSizeOpt.A4 else size
        val w = (if (landscape) base.h else base.w).toInt(); val h = (if (landscape) base.w else base.h).toInt()
        val pd = PdfDocument()
        val line = Paint().apply { color = Color.rgb(170, 200, 230); strokeWidth = 0.7f; isAntiAlias = true }
        val margin = Paint().apply { color = Color.rgb(240, 150, 150); strokeWidth = 0.8f }
        repeat(pages.coerceIn(1, 500)) { i ->
            val page = pd.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
            val c = page.canvas
            when (style) {
                PageStyle.LINED -> {
                    var y = 72f; while (y < h - 36) { c.drawLine(36f, y, w - 36f, y, line); y += 24f }
                    c.drawLine(72f, 36f, 72f, h - 36f, margin)
                }
                PageStyle.GRID -> {
                    var x = 18f; while (x < w) { c.drawLine(x, 0f, x, h.toFloat(), line); x += 18f }
                    var y = 18f; while (y < h) { c.drawLine(0f, y, w.toFloat(), y, line); y += 18f }
                }
                PageStyle.DOTTED -> {
                    val dot = Paint().apply { color = Color.rgb(150, 160, 175); isAntiAlias = true }
                    var x = 18f; while (x < w) { var y = 18f; while (y < h) { c.drawCircle(x, y, 0.9f, dot); y += 18f }; x += 18f }
                }
                PageStyle.BLANK -> {}
            }
            pd.finishPage(page)
        }
        FileOutputStream(out).use { pd.writeTo(it) }
        pd.close()
    }

    // ---------- forms ----------

    fun formFields(src: File): List<FormFieldInfo> = load(src).use { doc ->
        val form = doc.documentCatalog.acroForm ?: return emptyList()
        form.fieldTree.filter { it !is PDNonTerminalField }.mapNotNull { f -> info(f) }
    }

    private fun info(f: PDField): FormFieldInfo? = when (f) {
        is PDTextField -> FormFieldInfo(f.fullyQualifiedName, "text", f.value ?: "", emptyList())
        is PDCheckBox -> FormFieldInfo(f.fullyQualifiedName, "check", if (f.isChecked) "true" else "false", emptyList())
        is PDRadioButton -> FormFieldInfo(f.fullyQualifiedName, "radio", f.value ?: "", f.onValues.toList())
        is PDComboBox -> FormFieldInfo(f.fullyQualifiedName, "choice", f.value.firstOrNull() ?: "", f.optionsDisplayValues)
        is PDListBox -> FormFieldInfo(f.fullyQualifiedName, "choice", f.value.firstOrNull() ?: "", f.optionsDisplayValues)
        else -> null
    }

    fun fillForm(src: File, values: Map<String, String>, flatten: Boolean, out: File) {
        load(src).use { doc ->
            val form = doc.documentCatalog.acroForm ?: error("No form")
            form.needAppearances = true
            values.forEach { (name, v) ->
                val f = form.getField(name) ?: return@forEach
                runCatching {
                    when (f) {
                        is PDCheckBox -> if (v == "true") f.check() else f.unCheck()
                        is PDRadioButton -> if (v.isNotEmpty()) f.value = v
                        is PDComboBox -> f.setValue(v)
                        is PDListBox -> f.setValue(listOf(v))
                        else -> f.setValue(v)
                    }
                }
            }
            if (flatten) runCatching { form.refreshAppearances(); form.flatten() }
            doc.save(out)
        }
    }

    /**
     * Writes a display copy of a form PDF with every field's current value baked into the page, because the
     * platform renderer does not draw form widgets. The original file is not changed.
     */
    /**
     * Android's PdfRenderer draws page content only: no form fields, signature boxes, or highlights and notes
     * added in other apps. This writes a copy with every visible annotation drawn into its page, for display only.
     * Returns false, and writes nothing, when the PDF has nothing that needs it.
     */
    fun viewCopy(src: File, out: File): Boolean = load(src).use { doc ->
        if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
        val form = doc.documentCatalog.acroForm
        if (form != null && form.fields.isNotEmpty()) runCatching { form.refreshAppearances() }
        var drew = false
        for (page in doc.pages) {
            val annots = runCatching { page.annotations }.getOrNull() ?: emptyList()
            val keep = ArrayList<PDAnnotation>()
            val draw = ArrayList<Pair<PDAnnotation, PDAppearanceStream>>()
            for (a in annots) {
                val shown = a !is PDAnnotationLink && a !is PDAnnotationPopup && !a.isHidden && !a.isNoView && a.rectangle != null
                var ap = if (shown) runCatching { a.normalAppearanceStream }.getOrNull() else null
                // Some apps save highlights, ink and shapes without an appearance: let PdfBox build one.
                if (shown && ap == null && a is PDAnnotationMarkup) ap = runCatching { a.constructAppearances(doc); a.normalAppearanceStream }.getOrNull()
                if (ap?.bBox != null) draw += a to ap else keep += a
            }
            if (draw.isNotEmpty()) {
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    for ((a, ap) in draw) {
                        // PDF 32000-1 §12.5.5: map the appearance's transformed BBox onto the annotation's Rect.
                        val r = a.rectangle; val b = ap.bBox; val m = ap.matrix
                        val pts = listOf(m.transformPoint(b.lowerLeftX, b.lowerLeftY), m.transformPoint(b.upperRightX, b.lowerLeftY),
                            m.transformPoint(b.upperRightX, b.upperRightY), m.transformPoint(b.lowerLeftX, b.upperRightY))
                        val x0 = pts.minOf { it.x }; val x1 = pts.maxOf { it.x }; val y0 = pts.minOf { it.y }; val y1 = pts.maxOf { it.y }
                        if (x1 - x0 > 0.01f && y1 - y0 > 0.01f) {
                            val sx = r.width / (x1 - x0); val sy = r.height / (y1 - y0)
                            cs.saveGraphicsState()
                            cs.transform(Matrix(sx, 0f, 0f, sy, r.lowerLeftX - x0 * sx, r.lowerLeftY - y0 * sy))
                            cs.drawForm(ap)
                            cs.restoreGraphicsState()
                        }
                    }
                }
                page.annotations = keep
                drew = true
            }
        }
        if (drew) { doc.documentCatalog.acroForm = null; doc.save(out) }
        drew
    }

    // ---------- stamping overlays (editor, signatures) ----------

    /**
     * Draws a transparent overlay bitmap over each listed page. The bitmap is in the page's displayed
     * orientation and covers the whole crop box, so rotation is handled here.
     */
    fun stampOverlays(src: File, overlays: Map<Int, Bitmap>, out: File, password: String? = null) {
        load(src, password).use { doc ->
            if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
            overlays.forEach { (index, bmp) ->
                val page = doc.getPage(index)
                val box = page.cropBox
                val w = box.width; val h = box.height; val x = box.lowerLeftX; val y = box.lowerLeftY
                val img = LosslessFactory.createFromImage(doc, bmp)
                val m = when ((page.rotation % 360 + 360) % 360) {
                    90 -> Matrix(0f, h, -w, 0f, x + w, y)
                    180 -> Matrix(-w, 0f, 0f, -h, x + w, y + h)
                    270 -> Matrix(0f, -h, w, 0f, x, y + h)
                    else -> Matrix(w, 0f, 0f, h, x, y)
                }
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { it.drawImage(img, m) }
            }
            doc.save(out)
        }
    }

    fun bitmapToBytes(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

/** Reads the text inside a rectangle of a page (coordinates relative 0..1 to the displayed page). */
object RegionText {
    fun read(src: File, pageIndex: Int, l: Float, t: Float, r: Float, b: Float, password: String? = null): String =
        (if (password.isNullOrEmpty()) PDDocument.load(src) else PDDocument.load(src, password)).use { doc ->
            val page = doc.getPage(pageIndex)
            val box = page.cropBox
            val rotated = page.rotation % 180 != 0
            val w = if (rotated) box.height else box.width
            val h = if (rotated) box.width else box.height
            val s = com.tom_roush.pdfbox.text.PDFTextStripperByArea().apply { sortByPosition = true }
            s.addRegion("r", android.graphics.RectF(l * w, t * h, r * w, b * h))
            s.extractRegions(page)
            s.getTextForRegion("r").trim()
        }
}
