package com.docuflow.pdf.ui.tools

import android.media.MediaScannerConnection
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.DocType
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.office.DocRenderer
import com.docuflow.pdf.office.DocxWriter
import com.docuflow.pdf.office.OfficeParser
import com.docuflow.pdf.pdf.*
import com.docuflow.pdf.office.PdfToWord
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.*
import com.docuflow.pdf.ui.home.aiTools
import com.docuflow.pdf.ui.home.convertTools
import com.docuflow.pdf.ui.home.editTools
import com.docuflow.pdf.ui.home.manageTools
import com.docuflow.pdf.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class ToolSpec(val inputTypes: Set<DocType>, val multiple: Boolean, val description: Pair<String, String>)

private val specs = mapOf(
    "img2pdf" to ToolSpec(setOf(DocType.IMAGE), true, "Pick images; each becomes a page." to "Resimleri seçin; her biri bir sayfa olur."),
    "pdf2img" to ToolSpec(setOf(DocType.PDF), false, "Export pages as JPG or PNG images." to "Sayfaları JPG veya PNG olarak dışa aktarın."),
    "word2pdf" to ToolSpec(setOf(DocType.WORD), false, "Convert a Word (.docx) document to PDF." to "Word (.docx) belgesini PDF'e dönüştürün."),
    "pdf2word" to ToolSpec(setOf(DocType.PDF), false, "Convert a PDF into an editable Word (.docx) file. Headings, formatting, images and page breaks are kept; scanned pages are read with OCR." to "PDF'i düzenlenebilir Word (.docx) dosyasına dönüştürün. Başlıklar, biçimlendirme, resimler ve sayfa sonları korunur; taranmış sayfalar OCR ile okunur."),
    "excel2pdf" to ToolSpec(setOf(DocType.EXCEL), false, "Convert spreadsheets (.xlsx, .csv) to PDF." to "Tabloları (.xlsx, .csv) PDF'e dönüştürün."),
    "ppt2pdf" to ToolSpec(setOf(DocType.PPT), false, "Convert presentations (.pptx) to PDF." to "Sunumları (.pptx) PDF'e dönüştürün."),
    "txt2pdf" to ToolSpec(setOf(DocType.TXT), false, "Convert a text file to PDF, or type text below." to "Metin dosyasını PDF'e dönüştürün veya aşağıya yazın."),
    "ocr" to ToolSpec(setOf(DocType.PDF, DocType.IMAGE), true, "Recognize text in scanned PDFs or photos. The result is a PDF you can search, select and copy. Works offline." to "Taranmış PDF'lerdeki veya fotoğraflardaki metni tanıyın. Sonuç; arama yapılabilen, seçilip kopyalanabilen bir PDF olur. İnternetsiz çalışır."),
    "merge" to ToolSpec(setOf(DocType.PDF), true, "Combine several PDFs into one, in the order selected." to "Birden fazla PDF'i seçim sırasına göre tek dosyada birleştirin."),
    "split" to ToolSpec(setOf(DocType.PDF), false, "Split a PDF into several files." to "Bir PDF'i birden fazla dosyaya bölün."),
    "compress" to ToolSpec(setOf(DocType.PDF), false, "Reduce the file size of a PDF." to "PDF dosya boyutunu küçültün."),
    "protect" to ToolSpec(setOf(DocType.PDF), false, "Protect a PDF with a password." to "PDF'i şifreyle koruyun."),
    "unlock" to ToolSpec(setOf(DocType.PDF), false, "Remove the password from a PDF (you need to know it)." to "PDF'in şifresini kaldırın (şifreyi bilmeniz gerekir)."),
    "insert" to ToolSpec(setOf(DocType.PDF), false, "Insert blank pages, images or another PDF." to "Boş sayfa, resim veya başka bir PDF ekleyin."),
    "create" to ToolSpec(emptySet(), false, "Create a new PDF with blank, lined, grid or dotted pages." to "Boş, çizgili, kareli veya noktalı sayfalarla yeni PDF oluşturun."),
    "edit" to ToolSpec(setOf(DocType.PDF), false, "" to ""),
    "sign" to ToolSpec(setOf(DocType.PDF), false, "" to ""),
    "dsign" to ToolSpec(setOf(DocType.PDF), false, "" to ""),
    "form" to ToolSpec(setOf(DocType.PDF), false, "" to ""),
    "organize" to ToolSpec(setOf(DocType.PDF), false, "" to ""),
    "ai" to ToolSpec(setOf(DocType.PDF, DocType.WORD, DocType.TXT, DocType.PPT, DocType.EXCEL), false, "" to ""),
    "ai_translate" to ToolSpec(setOf(DocType.PDF, DocType.WORD, DocType.TXT), false, "" to ""),
    "readaloud" to ToolSpec(setOf(DocType.PDF), false, "" to ""),
)

/** Generic screen for every tool: pick input → options → run → result. */
@Composable
fun ToolScreen(nav: NavController, id: String, initialPath: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val spec = specs[id] ?: return
    val def = (convertTools + editTools + manageTools + aiTools).firstOrNull { it.id == id }
    val title = def?.let { t(it.en, it.tr) } ?: id
    val inputs = remember { mutableStateListOf<File>().apply { if (initialPath.isNotEmpty()) add(File(initialPath)) } }
    var picker by remember { mutableStateOf(initialPath.isEmpty() && spec.inputTypes.isNotEmpty()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<File>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var pageCount by remember { mutableIntStateOf(0) }

    // Tools that just route to a dedicated screen once a file is chosen.
    val redirect: ((File) -> String)? = when (id) {
        "edit" -> { f -> Routes.editor(f.absolutePath) }
        "sign" -> { f -> Routes.editor(f.absolutePath, "sign") }
        "dsign" -> { f -> Routes.dsign(f.absolutePath) }
        "form" -> { f -> Routes.form(f.absolutePath) }
        "organize" -> { f -> Routes.organize(f.absolutePath) }
        "ai", "ai_translate" -> { f -> Routes.ai(f.absolutePath) + if (id == "ai_translate") "" else "" }
        "readaloud" -> { f -> Routes.viewer(f.absolutePath) }
        else -> null
    }
    LaunchedEffect(inputs.size) {
        if (redirect != null && inputs.isNotEmpty()) {
            val f = inputs.first(); nav.popBackStack(); nav.navigate(redirect(f))
            if (id == "readaloud") FileUtils.toast(ctx, t("Tap “Listen” at the bottom", "Alttaki “Dinle”ye dokunun"))
        }
        val first = inputs.firstOrNull()
        pageCount = if (first != null && first.extension.equals("pdf", true)) withContext(Dispatchers.IO) { runCatching { PdfOps.pageCount(first) }.getOrDefault(0) } else 0
    }

    // ---------------- option state ----------------
    var pageSize by remember { mutableStateOf(PageSizeOpt.A4) }
    var margin by remember { mutableStateOf(true) }
    var dpi by remember { mutableIntStateOf(150) }
    var png by remember { mutableStateOf(false) }
    var splitMode by remember { mutableIntStateOf(0) } // 0 every N, 1 ranges, 2 extract
    var splitEvery by remember { mutableStateOf("1") }
    var ranges by remember { mutableStateOf("1-2, 3-4") }
    var level by remember { mutableStateOf(CompressLevel.MEDIUM) }
    var pw1 by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var insertMode by remember { mutableIntStateOf(0) } // 0 blank 1 images 2 pdf
    var insertAfter by remember { mutableStateOf("") }
    var insertFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var insertPicker by remember { mutableStateOf<Set<DocType>?>(null) }
    var newPages by remember { mutableStateOf("5") }
    var style by remember { mutableStateOf(PageStyle.LINED) }
    var landscape by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var outName by remember { mutableStateOf("") }

    fun baseName() = outName.ifBlank { inputs.firstOrNull()?.nameWithoutExtension ?: "document" }

    fun run() = scope.launch {
        error = null; results = emptyList()
        busy = t("Working…", "İşleniyor…")
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val f = inputs.firstOrNull()
                val out: List<File> = when (id) {
                    "img2pdf" -> listOf(FileRepository.newOutput(ctx, outName.ifBlank { "Images_${FileRepository.stamp()}" }, "pdf").also { PdfOps.imagesToPdf(inputs, pageSize, margin, it) })
                    "pdf2img" -> {
                        val dir = File(FileRepository.outputDir(ctx), "${f!!.nameWithoutExtension}_images").apply { mkdirs() }
                        val pages = if (ranges.isBlank() || ranges == "1-2, 3-4") null else PdfOps.parseRanges(ranges, pageCount)
                        PdfOps.pdfToImages(f, pages, dpi, png, dir, f.nameWithoutExtension)
                    }
                    "word2pdf", "excel2pdf", "ppt2pdf" -> listOf(FileRepository.newOutput(ctx, baseName(), "pdf").also { DocRenderer.toPdf(OfficeParser.parse(f!!), it) })
                    "txt2pdf" -> {
                        val doc = if (f != null) OfficeParser.parse(f) else OfficeParser.parseText("Text", typed)
                        listOf(FileRepository.newOutput(ctx, outName.ifBlank { f?.nameWithoutExtension ?: "Text_${FileRepository.stamp()}" }, "pdf").also { DocRenderer.toPdf(doc, it) })
                    }
                    "pdf2word" -> {
                        val o = FileRepository.newOutput(ctx, baseName(), "docx")
                        if (!PdfToWord.convert(f!!, o)) {
                            // Scanned PDF: recognise the text first.
                            val pages = Ocr.pdfText(f) { i, n -> busy = t("Recognizing text… page $i of $n", "Metin tanınıyor… sayfa $i / $n") }
                            if (pages.all { it.isBlank() }) { o.delete(); error(t("No readable text was found in this PDF.", "Bu PDF'te okunabilir metin bulunamadı.")) }
                            DocxWriter.writePages(pages, o)
                        }
                        listOf(o)
                    }
                    "ocr" -> {
                        val pdf = if (DocType.of(f!!.name) == DocType.PDF) f else File(ctx.cacheDir, "ocr_in.pdf").also { PdfOps.imagesToPdf(inputs.filter { DocType.of(it.name) == DocType.IMAGE }, PageSizeOpt.FIT, false, it) }
                        val o = FileRepository.newOutput(ctx, baseName() + "_ocr", "pdf")
                        val n = Ocr.makeSearchable(pdf, o) { i, total -> busy = t("Recognizing text… page $i of $total", "Metin tanınıyor… sayfa $i / $total") }
                        if (pdf != f) pdf.delete()
                        if (n == 0) { o.delete(); error(t("No new text found: the PDF already has selectable text, or the pages have no readable text.", "Yeni metin bulunamadı: PDF'te zaten seçilebilir metin var ya da sayfalarda okunabilir yazı yok.")) }
                        listOf(o)
                    }
                    "merge" -> listOf(FileRepository.newOutput(ctx, outName.ifBlank { "Merged_${FileRepository.stamp()}" }, "pdf").also { PdfOps.merge(inputs, it) })
                    "split" -> {
                        val dir = File(FileRepository.outputDir(ctx), "${f!!.nameWithoutExtension}_split").apply { mkdirs() }
                        when (splitMode) {
                            0 -> PdfOps.splitEvery(f, splitEvery.toIntOrNull()?.coerceAtLeast(1) ?: 1, dir, f.nameWithoutExtension)
                            1 -> PdfOps.splitRanges(f, ranges.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }, dir, f.nameWithoutExtension)
                            else -> {
                                val pages = PdfOps.parseRanges(ranges, pageCount)
                                require(pages.isNotEmpty()) { t("No valid pages", "Geçerli sayfa yok") }
                                listOf(FileRepository.newOutput(ctx, f.nameWithoutExtension + "_extract", "pdf").also { PdfOps.extractPages(f, pages, it) })
                            }
                        }
                    }
                    "compress" -> listOf(FileRepository.newOutput(ctx, baseName() + "_compressed", "pdf").also { PdfOps.compress(f!!, level, it) })
                    "protect" -> {
                        require(pw1.length >= 4) { t("Password must be at least 4 characters", "Şifre en az 4 karakter olmalı") }
                        require(pw1 == pw2) { t("Passwords do not match", "Şifreler eşleşmiyor") }
                        listOf(FileRepository.newOutput(ctx, baseName() + "_protected", "pdf").also { PdfOps.protect(f!!, pw1, pw1 + "_owner", it) })
                    }
                    "unlock" -> listOf(FileRepository.newOutput(ctx, baseName() + "_unlocked", "pdf").also {
                        try { PdfOps.unlock(f!!, pw1, it) } catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) { it.delete(); error(t("Wrong password", "Yanlış şifre")) }
                    })
                    "insert" -> {
                        val after = (insertAfter.toIntOrNull() ?: pageCount).coerceIn(0, pageCount) - 1
                        val o = FileRepository.newOutput(ctx, baseName() + "_edited", "pdf")
                        when (insertMode) {
                            0 -> PdfOps.insertBlankPage(f!!, after.coerceAtLeast(0).let { if (insertAfter == "0") -1 else it }, o)
                            1 -> { require(insertFiles.isNotEmpty()) { t("Pick images", "Resim seçin") }; PdfOps.insertImages(f!!, insertFiles, after, o) }
                            else -> { require(insertFiles.isNotEmpty()) { t("Pick a PDF", "PDF seçin") }; PdfOps.insertPdf(f!!, insertFiles.first(), after, o) }
                        }
                        listOf(o)
                    }
                    "create" -> listOf(FileRepository.newOutput(ctx, outName.ifBlank { "New_${FileRepository.stamp()}" }, "pdf").also {
                        PdfOps.createBlank(newPages.toIntOrNull() ?: 1, pageSize, style, landscape, it)
                    })
                    else -> emptyList()
                }
                out
            }
        }
        busy = null
        r.onSuccess { list ->
            results = list
            MediaScannerConnection.scanFile(ctx, list.map { it.absolutePath }.toTypedArray(), null, null)
            list.forEach { o -> if (FilesState.files.none { it.path == o.absolutePath }) FilesState.files.add(0, DocFile(o)) }
        }.onFailure { error = (it.message ?: it.javaClass.simpleName) }
    }

    val needsInput = spec.inputTypes.isNotEmpty() && id != "txt2pdf"
    val ready = when (id) {
        "create" -> true
        "txt2pdf" -> inputs.isNotEmpty() || typed.isNotBlank()
        "merge" -> inputs.size >= 2
        else -> inputs.isNotEmpty()
    }

    Scaffold(topBar = { SimpleTopBar(title, { nav.popBackStack() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            if (spec.description.first.isNotEmpty()) Text(t(spec.description.first, spec.description.second), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))

            // ------------- inputs -------------
            if (spec.inputTypes.isNotEmpty()) {
                if (id == "img2pdf") ImageStrip(inputs) else inputs.forEachIndexed { i, f ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (spec.multiple) Text("${i + 1}.", Modifier.width(26.dp), fontWeight = FontWeight.Bold)
                            TypeBadge(DocType.of(f.name), 36); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(FileUtils.humanSize(f.length()) + if (pageCount > 0 && i == 0 && !spec.multiple) " · $pageCount " + t("pages", "sayfa") else "",
                                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (spec.multiple) {
                                IconButton(enabled = i > 0, onClick = { inputs.add(i - 1, inputs.removeAt(i)) }) { Icon(Icons.Default.ArrowUpward, null) }
                                IconButton(enabled = i < inputs.lastIndex, onClick = { inputs.add(i + 1, inputs.removeAt(i)) }) { Icon(Icons.Default.ArrowDownward, null) }
                            }
                            IconButton(onClick = { inputs.removeAt(i); results = emptyList() }) { Icon(Icons.Default.Close, null) }
                        }
                    }
                }
                if (spec.multiple || inputs.isEmpty()) OutlinedButton(onClick = { picker = true }, Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp))
                    Text(if (inputs.isEmpty()) t("Select file", "Dosya seç") else t("Add more", "Daha fazla ekle"))
                }
            }

            // ------------- options -------------
            Spacer(Modifier.height(8.dp))
            when (id) {
                "img2pdf", "create" -> {
                    Label(t("Page size", "Sayfa boyutu"))
                    Chips(PageSizeOpt.entries.filter { id == "img2pdf" || it != PageSizeOpt.FIT }, pageSize, { pageSize = it }) {
                        when (it) { PageSizeOpt.A4 -> "A4"; PageSizeOpt.LETTER -> "Letter"; PageSizeOpt.FIT -> t("Fit image", "Resme sığdır") }
                    }
                    if (id == "img2pdf") SwitchRow(t("Margins", "Kenar boşluğu"), margin) { margin = it }
                    if (id == "create") {
                        Label(t("Page style", "Sayfa stili"))
                        Chips(PageStyle.entries, style, { style = it }) {
                            when (it) { PageStyle.BLANK -> t("Blank", "Boş"); PageStyle.LINED -> t("Lined", "Çizgili"); PageStyle.GRID -> t("Grid", "Kareli"); PageStyle.DOTTED -> t("Dotted", "Noktalı") }
                        }
                        SwitchRow(t("Landscape", "Yatay"), landscape) { landscape = it }
                        OutlinedTextField(newPages, { newPages = it.filter(Char::isDigit).take(3) }, label = { Text(t("Number of pages", "Sayfa sayısı")) }, singleLine = true)
                    }
                    OutputName(outName) { outName = it }
                }
                "pdf2img" -> {
                    Label(t("Quality", "Kalite"))
                    Chips(listOf(72, 150, 300), dpi, { dpi = it }) { when (it) { 72 -> t("Low", "Düşük"); 150 -> t("Medium", "Orta"); else -> t("High", "Yüksek") } + " ($it dpi)" }
                    Label(t("Format", "Biçim")); Chips(listOf(false, true), png, { png = it }) { if (it) "PNG" else "JPG" }
                    OutlinedTextField(if (ranges == "1-2, 3-4") "" else ranges, { ranges = it }, label = { Text(t("Pages (empty = all), e.g. 1-3,5", "Sayfalar (boş = tümü), ör. 1-3,5")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                "txt2pdf" -> if (inputs.isEmpty()) {
                    OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth().heightIn(min = 180.dp), label = { Text(t("Or type text here", "Veya buraya metin yazın")) })
                    OutputName(outName) { outName = it }
                }
                "merge" -> {
                    if (inputs.size < 2) Text(t("Select at least 2 PDF files.", "En az 2 PDF dosyası seçin."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutputName(outName) { outName = it }
                }
                "split" -> {
                    Label(t("Split method", "Bölme yöntemi"))
                    Chips(listOf(0, 1, 2), splitMode, { splitMode = it }) {
                        when (it) { 0 -> t("Every N pages", "Her N sayfada"); 1 -> t("Custom ranges", "Özel aralıklar"); else -> t("Extract pages", "Sayfa çıkar") }
                    }
                    when (splitMode) {
                        0 -> OutlinedTextField(splitEvery, { splitEvery = it.filter(Char::isDigit).take(4) }, label = { Text(t("Pages per file", "Dosya başına sayfa")) }, singleLine = true)
                        1 -> OutlinedTextField(ranges, { ranges = it }, label = { Text(t("Ranges, each becomes a file: 1-3, 4-8", "Aralıklar, her biri bir dosya: 1-3, 4-8")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        else -> OutlinedTextField(ranges, { ranges = it }, label = { Text(t("Pages to extract: 1,3,5-7", "Çıkarılacak sayfalar: 1,3,5-7")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }
                "compress" -> {
                    Label(t("Compression level", "Sıkıştırma seviyesi"))
                    CompressLevel.entries.forEach { lv ->
                        Row(Modifier.fillMaxWidth().clickable { level = lv }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(level == lv, { level = lv })
                            Column {
                                Text(when (lv) { CompressLevel.LOW -> t("Low", "Düşük"); CompressLevel.MEDIUM -> t("Recommended", "Önerilen"); CompressLevel.HIGH -> t("Extreme", "Maksimum") }, fontWeight = FontWeight.Medium)
                                Text(when (lv) {
                                    CompressLevel.LOW -> t("Best quality, light compression", "En iyi kalite, hafif sıkıştırma")
                                    CompressLevel.MEDIUM -> t("Good quality, smaller file", "İyi kalite, daha küçük dosya")
                                    CompressLevel.HIGH -> t("Smallest file; pages become images", "En küçük dosya; sayfalar resme dönüşür")
                                }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                "protect" -> {
                    PwField(pw1, t("Password", "Şifre")) { pw1 = it }
                    PwField(pw2, t("Confirm password", "Şifreyi onayla")) { pw2 = it }
                }
                "unlock" -> PwField(pw1, t("Current password", "Mevcut şifre")) { pw1 = it }
                "insert" -> {
                    Label(t("Insert", "Ekle"))
                    Chips(listOf(0, 1, 2), insertMode, { insertMode = it; insertFiles = emptyList() }) {
                        when (it) { 0 -> t("Blank page", "Boş sayfa"); 1 -> t("Images", "Resimler"); else -> "PDF" }
                    }
                    OutlinedTextField(insertAfter, { insertAfter = it.filter(Char::isDigit) }, singleLine = true,
                        label = { Text(t("After page (0 = beginning, empty = end)", "Şu sayfadan sonra (0 = başa, boş = sona)")) }, modifier = Modifier.fillMaxWidth())
                    if (insertMode > 0) {
                        OutlinedButton(onClick = { insertPicker = if (insertMode == 1) setOf(DocType.IMAGE) else setOf(DocType.PDF) }, Modifier.padding(top = 8.dp)) {
                            Text(if (insertFiles.isEmpty()) t("Choose…", "Seç…") else insertFiles.joinToString { it.name }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            if (results.isEmpty() && (spec.inputTypes.isEmpty() || inputs.isNotEmpty() || id == "txt2pdf")) Button(onClick = { run() }, enabled = ready, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Text(title, fontSize = 16.sp)
            }
            error?.let {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            if (results.isNotEmpty()) {
                if (id == "compress" && inputs.isNotEmpty()) {
                    val before = inputs.first().length(); val after = results.first().length()
                    val pct = if (before > 0) (100 - after * 100 / before) else 0
                    Text("${FileUtils.humanSize(before)} → ${FileUtils.humanSize(after)}  (${if (pct > 0) "-$pct%" else t("no gain", "kazanç yok")})",
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                }
                ResultCard(results) { nav.openFile(it) }
                TextButton(onClick = { results = emptyList(); inputs.clear(); picker = needsInput }) { Text(t("Start over", "Yeniden başla")) }
            }
        }
    }

    if (picker) FilePickerDialog(title, spec.inputTypes, spec.multiple, { picker = false }) { fs ->
        picker = false; results = emptyList()
        if (spec.multiple) fs.forEach { if (it !in inputs) inputs.add(it) } else { inputs.clear(); inputs.addAll(fs.take(1)) }
    }
    insertPicker?.let { types ->
        FilePickerDialog(t("Choose", "Seçin"), types, types.contains(DocType.IMAGE), { insertPicker = null }) { insertFiles = it; insertPicker = null }
    }
    busy?.let { BusyDialog(it) }
}

@Composable
private fun ImageStrip(images: MutableList<File>) {
    if (images.isEmpty()) return
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(images, key = { _, f -> f.absolutePath }) { i, f ->
            val bmp = remember(f) {
                val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }
                android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(96.dp, 128.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    Text("${i + 1}", Modifier.align(Alignment.TopStart).padding(4.dp).clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primary).padding(horizontal = 6.dp), color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp)
                }
                Row {
                    IconButton(enabled = i > 0, onClick = { images.add(i - 1, images.removeAt(i)) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.ChevronLeft, null) }
                    IconButton(onClick = { images.removeAt(i) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, null, Modifier.size(18.dp)) }
                    IconButton(enabled = i < images.lastIndex, onClick = { images.add(i + 1, images.removeAt(i)) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.ChevronRight, null) }
                }
            }
        }
    }
}

@Composable fun Label(s: String) = Text(s, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Chips(items: List<T>, selected: T, onSelect: (T) -> Unit, label: (T) -> String) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { FilterChip(selected = it == selected, onClick = { onSelect(it) }, label = { Text(label(it)) }) }
    }
}

@Composable
fun SwitchRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f)); Switch(value, onChange)
    }
}

@Composable
fun PwField(v: String, label: String, onChange: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(v, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        visualTransformation = if (show) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
        trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } })
}

@Composable
private fun OutputName(v: String, onChange: (String) -> Unit) {
    OutlinedTextField(v, onChange, label = { Text(t("Output file name (optional)", "Çıktı dosya adı (isteğe bağlı)")) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
}
