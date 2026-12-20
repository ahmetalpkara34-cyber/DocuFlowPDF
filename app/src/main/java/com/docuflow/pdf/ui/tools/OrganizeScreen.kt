package com.docuflow.pdf.ui.tools

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.pdf.PageRenderer
import com.docuflow.pdf.pdf.PdfOps
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.*
import com.docuflow.pdf.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class PageItem(val src: Int, val rotation: Int = 0, val key: Long = System.nanoTime())

/** Thumbnail grid to reorder, rotate, delete, duplicate and extract pages. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun OrganizeScreen(nav: NavController, path: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File(path) }
    var renderer by remember { mutableStateOf<PageRenderer?>(null) }
    val items = remember { mutableStateListOf<PageItem>() }
    val selected = remember { mutableStateListOf<Long>() }
    var busy by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    val thumbs = remember { mutableStateMapOf<Int, Bitmap>() }

    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { PageRenderer.open(file) } }
            .onSuccess { r -> renderer = r; items.addAll((0 until r.pageCount).map { PageItem(it) }) }
            .onFailure { failed = t("Cannot open (password protected? remove the password first)", "Açılamıyor (şifreli mi? önce şifreyi kaldırın)") }
    }
    DisposableEffect(Unit) { onDispose { renderer?.close() } }

    fun save() = scope.launch {
        busy = t("Saving…", "Kaydediliyor…")
        val out = FileRepository.newOutput(ctx, file.nameWithoutExtension + "_organized", "pdf")
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                // extractPages takes rotation per source index; duplicates with different rotation are rare, use the first.
                val rot = HashMap<Int, Int>(); items.forEach { if (it.src !in rot) rot[it.src] = it.rotation }
                PdfOps.extractPages(file, items.map { it.src }, out, rot)
            }
        }
        busy = null
        ok.onSuccess {
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(out.absolutePath), null, null)
            FilesState.files.add(0, DocFile(out))
            FileUtils.toast(ctx, t("Saved: ", "Kaydedildi: ") + out.name)
            nav.popBackStack(); nav.openFile(out)
        }.onFailure { FileUtils.toast(ctx, it.message ?: "Error") }
    }

    fun extractSelected() = scope.launch {
        busy = t("Saving…", "Kaydediliyor…")
        val out = FileRepository.newOutput(ctx, file.nameWithoutExtension + "_pages", "pdf")
        val sel = items.filter { it.key in selected }
        withContext(Dispatchers.IO) { runCatching { PdfOps.extractPages(file, sel.map { it.src }, out, sel.associate { it.src to it.rotation }) } }
        busy = null; FilesState.files.add(0, DocFile(out)); nav.openFile(out)
    }

    Scaffold(
        topBar = {
            SimpleTopBar(if (selected.isEmpty()) t("Organize pages", "Sayfaları düzenle") else "${selected.size} " + t("selected", "seçili"), { nav.popBackStack() }) {
                if (items.isNotEmpty()) TextButton(onClick = { if (selected.size == items.size) selected.clear() else { selected.clear(); selected.addAll(items.map { it.key }) } }) {
                    Text(if (selected.size == items.size) t("None", "Hiçbiri") else t("All", "Tümü"))
                }
                Button(onClick = { save() }, enabled = items.isNotEmpty(), modifier = Modifier.padding(end = 8.dp)) { Text(t("Save", "Kaydet")) }
            }
        },
        bottomBar = {
            if (selected.isNotEmpty()) BottomAppBar {
                fun sel() = items.indices.filter { items[it].key in selected }
                IconButton(onClick = { sel().forEach { i -> items[i] = items[i].copy(rotation = (items[i].rotation + 270) % 360) } }) { Icon(Icons.AutoMirrored.Filled.RotateLeft, null) }
                IconButton(onClick = { sel().forEach { i -> items[i] = items[i].copy(rotation = (items[i].rotation + 90) % 360) } }) { Icon(Icons.AutoMirrored.Filled.RotateRight, null) }
                IconButton(onClick = {
                    sel().firstOrNull()?.let { i -> if (i > 0) { val it0 = items.removeAt(i); items.add(i - 1, it0) } }
                }) { Icon(Icons.Default.ChevronLeft, null) }
                IconButton(onClick = {
                    sel().lastOrNull()?.let { i -> if (i < items.lastIndex) { val it0 = items.removeAt(i); items.add(i + 1, it0) } }
                }) { Icon(Icons.Default.ChevronRight, null) }
                IconButton(onClick = {
                    sel().reversed().forEach { i -> items.add(i + 1, items[i].copy(key = System.nanoTime())) }
                }) { Icon(Icons.Default.ContentCopy, null) }
                IconButton(onClick = { extractSelected() }) { Icon(Icons.Default.FileUpload, null) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = {
                    if (selected.size >= items.size) FileUtils.toast(ctx, t("A PDF needs at least one page", "PDF'te en az bir sayfa olmalı"))
                    else { items.removeAll { it.key in selected }; selected.clear() }
                }) { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) }
            }
        }
    ) { pad ->
        val r = renderer
        when {
            failed != null -> EmptyState(Icons.Default.ErrorOutline, failed!!)
            r == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
                itemsIndexed(items, key = { _, it -> it.key }) { idx, item ->
                    val isSel = item.key in selected
                    LaunchedEffect(item.src) {
                        if (thumbs[item.src] == null) withContext(Dispatchers.IO) { runCatching { r.render(item.src, 240) }.getOrNull() }?.let { thumbs[item.src] = it }
                    }
                    Column(Modifier.padding(6.dp).combinedClickable(
                        onClick = { if (isSel) selected.remove(item.key) else selected.add(item.key) },
                        onLongClick = { if (!isSel) selected.add(item.key) }
                    ), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(8.dp))
                            .border(if (isSel) 3.dp else 1.dp, if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            .background(Color.White), contentAlignment = Alignment.Center) {
                            thumbs[item.src]?.let { Image(it.asImageBitmap(), null, Modifier.padding(4.dp).rotate(item.rotation.toFloat())) }
                                ?: CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            if (isSel) Icon(Icons.Default.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(4.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Text("${idx + 1}", fontSize = 13.sp)
                    }
                }
            }
        }
    }
    busy?.let { BusyDialog(it) }
}
