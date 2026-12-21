package com.docuflow.pdf.ui.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.pdf.ImageUtils
import com.docuflow.pdf.pdf.PageSizeOpt
import com.docuflow.pdf.pdf.PdfOps
import com.docuflow.pdf.pdf.ScanFilter
import com.docuflow.pdf.pdf.DocDetect
import com.docuflow.pdf.pdf.Ocr
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.*
import com.docuflow.pdf.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private data class ScanPage(
    val file: File, val preview: Bitmap, val filter: ScanFilter = ScanFilter.ENHANCED, val rotation: Int = 0,
    val crop: FloatArray = DocDetect.FULL, val auto: FloatArray? = null, val key: Long = System.nanoTime()
)

private fun loadPreview(f: File): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.absolutePath, o)
    var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > 1400) s *= 2
    val b = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
    return ImageUtils.applyExifRotation(f, b)
}

/** Camera-based document scanner: capture pages, crop, rotate, apply scan filters and save as PDF. */
@Composable
fun ScanScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pages = remember { mutableStateListOf<ScanPage>() }
    var current by remember { mutableIntStateOf(0) }
    var pendingFile by remember { mutableStateOf<File?>(null) }
    var cropping by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var nameDialog by remember { mutableStateOf(false) }
    var ocr by remember { mutableStateOf(true) }

    fun add(f: File) = scope.launch {
        val p = withContext(Dispatchers.IO) { loadPreview(f) } ?: return@launch
        val q = withContext(Dispatchers.Default) { runCatching { DocDetect.detect(p) }.getOrNull() }
        pages.add(ScanPage(f, p, crop = q ?: DocDetect.FULL, auto = q)); current = pages.lastIndex
        if (q != null) FileUtils.toast(ctx, t("Page edges found. Tap Crop to adjust.", "Sayfa kenarları bulundu. Ayarlamak için Kırp'a dokunun."))
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingFile; pendingFile = null
        if (ok && f != null && f.length() > 0) add(f)
    }
    fun capture() {
        val f = File(ctx.cacheDir, "scan/scan_${System.currentTimeMillis()}.jpg").apply { parentFile?.mkdirs() }
        pendingFile = f
        runCatching { camera.launch(FileUtils.uriFor(ctx, f)) }.onFailure { FileUtils.toast(ctx, t("No camera app found", "Kamera uygulaması bulunamadı")) }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { us: List<Uri> ->
        us.forEach { u -> FileUtils.fileFromUri(ctx, u)?.let { add(it) } }
    }
    LaunchedEffect(Unit) { capture() }

    fun save(name: String) = scope.launch {
        busy = t("Creating PDF…", "PDF oluşturuluyor…")
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val processed = pages.mapIndexed { i, p ->
                    var b = BitmapFactory.decodeFile(p.file.absolutePath, BitmapFactory.Options().apply {
                        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(p.file.absolutePath, o)
                        var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > 2600) s *= 2; inSampleSize = s
                    })
                    b = ImageUtils.applyExifRotation(p.file, b)
                    b = ImageUtils.rotate(b, p.rotation)
                    b = DocDetect.warp(b, p.crop)
                    b = ImageUtils.filter(b, p.filter)
                    File(ctx.cacheDir, "scan/out_$i.jpg").also { f -> FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) } }
                }
                val out = FileRepository.newOutput(ctx, name, "pdf")
                PdfOps.imagesToPdf(processed, PageSizeOpt.A4, false, out)
                processed.forEach { it.delete() }
                if (ocr) runCatching {
                    val tmp = File(ctx.cacheDir, "scan/ocr.pdf")
                    Ocr.makeSearchable(out, tmp) { i, n -> busy = t("Recognizing text… page $i of $n", "Metin tanınıyor… sayfa $i / $n") }
                    tmp.copyTo(out, overwrite = true); tmp.delete()
                }
                out
            }
        }
        busy = null
        r.onSuccess { out ->
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(out.absolutePath), null, null)
            FilesState.files.add(0, DocFile(out)); nav.popBackStack(); nav.openFile(out)
        }.onFailure { FileUtils.toast(ctx, it.message ?: "Error") }
    }

    Scaffold(topBar = {
        SimpleTopBar(t("Scan to PDF", "Tarayıp PDF yap") + if (pages.isNotEmpty()) " (${pages.size})" else "", { nav.popBackStack() }) {
            if (pages.isNotEmpty()) Button(onClick = { nameDialog = true }, modifier = Modifier.padding(end = 8.dp)) { Text(t("Save PDF", "PDF kaydet")) }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (pages.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { EmptyState(Icons.Default.DocumentScanner, t("Scan documents, notes and receipts", "Belge, not ve fişleri tarayın"), t("Take a photo or import from gallery", "Fotoğraf çekin veya galeriden içe aktarın")) }
            } else {
                val p = pages[current.coerceIn(0, pages.lastIndex)]
                val shown = remember(p.key, p.filter, p.rotation) { ImageUtils.filter(ImageUtils.rotate(p.preview, p.rotation), p.filter) }
                Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF2A2A2E)).padding(12.dp), contentAlignment = Alignment.Center) {
                    if (cropping) CropView(shown, p.crop) { c -> pages[current] = p.copy(crop = c) }
                    else {
                        val cropped = remember(shown, p.crop.toList()) { DocDetect.warp(shown, p.crop) }
                        Image(cropped.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                }
                // filters
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScanFilter.entries.forEach { f ->
                        FilterChip(selected = p.filter == f, onClick = { pages[current] = p.copy(filter = f) }, label = {
                            Text(when (f) { ScanFilter.ORIGINAL -> t("Original", "Orijinal"); ScanFilter.ENHANCED -> t("Magic", "Sihirli")
                                ScanFilter.GRAYSCALE -> t("Gray", "Gri"); ScanFilter.BW -> t("B&W", "S/B") }, fontSize = 12.sp)
                        })
                    }
                }
                if (cropping) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    if (p.auto != null) TextButton(onClick = { pages[current] = p.copy(crop = p.auto) }) { Icon(Icons.Default.AutoFixHigh, null); Text(t("Auto edges", "Otomatik kenar")) }
                    TextButton(onClick = { pages[current] = p.copy(crop = DocDetect.FULL) }) { Icon(Icons.Default.Fullscreen, null); Text(t("Full image", "Tüm resim")) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { pages[current] = p.copy(rotation = (p.rotation + 90) % 360, crop = DocDetect.rotateCw(p.crop), auto = p.auto?.let { DocDetect.rotateCw(it) }) }) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, null); Text(t("Rotate", "Döndür"))
                    }
                    TextButton(onClick = { cropping = !cropping }) { Icon(Icons.Default.Crop, null); Text(if (cropping) t("Done", "Bitti") else t("Crop", "Kırp")) }
                    TextButton(onClick = { pages.removeAt(current); current = (current - 1).coerceAtLeast(0); cropping = false }) {
                        Icon(Icons.Default.Delete, null); Text(t("Delete", "Sil"))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.TextFields, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Text(t("Recognize text (OCR) so the PDF is searchable", "Metni tanı (OCR), PDF'te arama yapılabilsin"), Modifier.weight(1f), fontSize = 13.sp)
                    Switch(ocr, { ocr = it })
                }
                LazyRow(contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(pages, key = { _, it -> it.key }) { i, pg ->
                        Box(Modifier.size(56.dp, 74.dp).clip(RoundedCornerShape(6.dp))
                            .border(if (i == current) 3.dp else 0.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                            .clickable { current = i; cropping = false }) {
                            Image(pg.preview.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Text("${i + 1}", Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(.6f)).padding(horizontal = 4.dp), color = Color.White, fontSize = 10.sp)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { gallery.launch("image/*") }, Modifier.weight(1f)) { Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(6.dp)); Text(t("Gallery", "Galeri")) }
                Button(onClick = { capture() }, Modifier.weight(1f)) { Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(6.dp)); Text(t("Capture", "Çek")) }
            }
        }
    }
    if (nameDialog) TextInputDialog(t("Save as PDF", "PDF olarak kaydet"), "Scan_" + java.text.SimpleDateFormat("yyyyMMdd_HHmm").format(java.util.Date()),
        t("File name", "Dosya adı"), { nameDialog = false }) { nameDialog = false; save(it) }
    busy?.let { BusyDialog(it) }
}

/** Free-form crop: drag any of the four corners onto the page's corners; the page is straightened when saved. */
@Composable
private fun CropView(bmp: Bitmap, crop: FloatArray, onChange: (FloatArray) -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val ar = bmp.width.toFloat() / bmp.height
        val maxW = constraints.maxWidth.toFloat(); val maxH = constraints.maxHeight.toFloat()
        val w = minOf(maxW, maxH * ar); val h = w / ar
        val c by rememberUpdatedState(crop)
        Box(Modifier.size(with(density) { w.toDp() }, with(density) { h.toDp() })) {
            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                var corner = -1
                detectDragGestures(
                    onDragStart = { o ->
                        val rel = Offset(o.x / size.width, o.y / size.height)
                        corner = (0 until 4).minByOrNull { (Offset(c[it * 2], c[it * 2 + 1]) - rel).getDistance() } ?: -1
                    },
                    onDrag = { ch, _ ->
                        if (corner >= 0) {
                            val n = c.copyOf()
                            n[corner * 2] = (ch.position.x / size.width).coerceIn(0f, 1f)
                            n[corner * 2 + 1] = (ch.position.y / size.height).coerceIn(0f, 1f)
                            if (DocDetect.convex(n)) onChange(n)
                        }
                        ch.consume()
                    }
                )
            }) {
                val pts = (0 until 4).map { Offset(c[it * 2] * size.width, c[it * 2 + 1] * size.height) }
                val outline = androidx.compose.ui.graphics.Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                val shade = androidx.compose.ui.graphics.Path().apply {
                    fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                    addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)); addPath(outline)
                }
                drawPath(shade, Color.Black.copy(alpha = .5f))
                drawPath(outline, Color(0xFF4FC3F7), style = Stroke(2.dp.toPx()))
                pts.forEach { drawCircle(Color(0xFF4FC3F7), 11.dp.toPx(), it); drawCircle(Color.White, 4.dp.toPx(), it) }
            }
        }
    }
}
