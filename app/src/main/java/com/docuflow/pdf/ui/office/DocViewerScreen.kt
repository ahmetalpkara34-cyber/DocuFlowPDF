package com.docuflow.pdf.ui.office

import android.annotation.SuppressLint
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.data.Prefs
import com.docuflow.pdf.data.ThemeMode
import com.docuflow.pdf.office.DocRenderer
import com.docuflow.pdf.office.OfficeDoc
import com.docuflow.pdf.office.Block
import com.docuflow.pdf.office.OfficeParser
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.*
import com.docuflow.pdf.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Viewer for Word, Excel, PowerPoint and text files (rendered as HTML). */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DocViewerScreen(nav: NavController, path: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File(path) }
    var doc by remember { mutableStateOf<OfficeDoc?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // Documents open in their own colours; night mode is the reader's choice (the sun/moon button).
    var dark by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var sheetIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(path) {
        runCatching { withContext(Dispatchers.IO) { OfficeParser.parse(file) } }
            .onSuccess { doc = it }
            .onFailure {
                error = if (it is UnsupportedOperationException && it.message?.contains("Password", true) == true)
                    t("This document is password-protected. Open it in the app that created it and remove the password.",
                      "Bu belge şifreli. Oluşturulduğu uygulamada açıp şifreyi kaldırın.")
                else t("The file looks damaged or uses an unsupported format.", "Dosya bozuk görünüyor veya desteklenmeyen bir biçimde.") +
                    (it.message?.let { m -> "\n($m)" } ?: "")
            }
    }

    fun toPdf() = scope.launch {
        val d = doc ?: return@launch
        busy = true
        val out = FileRepository.newOutput(ctx, file.nameWithoutExtension, "pdf")
        val r = withContext(Dispatchers.IO) { runCatching { DocRenderer.toPdf(d, out) } }
        busy = false
        r.onSuccess {
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(out.absolutePath), null, null)
            FilesState.files.add(0, DocFile(out)); nav.openFile(out)
        }.onFailure { FileUtils.toast(ctx, it.message ?: "Error") }
    }

    Scaffold(topBar = {
        SimpleTopBar(file.name, { nav.popBackStack() }) {
            if (doc != null) IconButton(onClick = { toPdf() }) { Icon(Icons.Default.PictureAsPdf, null) }
            IconButton(onClick = { dark = !dark }) { Icon(if (dark) Icons.Default.LightMode else Icons.Default.DarkMode, null) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(t("Convert to PDF", "PDF'e dönüştür")) }, leadingIcon = { Icon(Icons.Default.PictureAsPdf, null) },
                        enabled = doc != null, onClick = { menu = false; toPdf() })
                    DropdownMenuItem(text = { Text(t("AI assistant", "AI asistan")) }, leadingIcon = { Icon(Icons.Default.AutoAwesome, null) },
                        enabled = doc != null, onClick = { menu = false; nav.navigate(Routes.ai(path)) })
                    DropdownMenuItem(text = { Text(t("Share", "Paylaş")) }, leadingIcon = { Icon(Icons.Default.Share, null) },
                        onClick = { menu = false; FileUtils.share(ctx, listOf(file)) })
                    DropdownMenuItem(text = { Text(t("Open with other app", "Başka uygulamayla aç")) }, leadingIcon = { Icon(Icons.Default.Apps, null) },
                        onClick = { menu = false; FileUtils.openWithOtherApp(ctx, file) })
                }
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val d = doc
            when {
                error != null -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f)) { EmptyState(Icons.Default.ErrorOutline, t("Can't display this file", "Bu dosya gösterilemiyor"), error!!) }
                    Button(onClick = { FileUtils.openWithOtherApp(ctx, file) }, Modifier.padding(24.dp)) { Text(t("Open with other app", "Başka uygulamayla aç")) }
                }
                d == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> Column(Modifier.fillMaxSize()) {
                    // Workbooks: one sheet at a time, chosen with tabs (big workbooks stay fast).
                    val sheets = d.blocks.filterIsInstance<Block.Table>().filter { it.sheet != null }
                    if (sheets.size > 1) ScrollableTabRow(selectedTabIndex = sheetIndex.coerceIn(0, sheets.lastIndex), edgePadding = 8.dp) {
                        sheets.forEachIndexed { i, sh -> Tab(selected = i == sheetIndex, onClick = { sheetIndex = i }, text = { Text(sh.title ?: "${i + 1}", maxLines = 1) }) }
                    }
                    val shown = if (sheets.size > 1) d.copy(blocks = listOf(sheets[sheetIndex.coerceIn(0, sheets.lastIndex)])) else d
                    // Slides are drawn to images, so build the page off the main thread.
                    val html by produceState<String?>(null, shown, dark) { value = null; value = withContext(Dispatchers.Default) { DocRenderer.toHtml(shown, dark) } }
                    val page = html
                    if (page == null) Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
                    else AndroidView(factory = { c ->
                        WebView(c).apply {
                            settings.builtInZoomControls = true; settings.displayZoomControls = false
                            settings.useWideViewPort = true; settings.loadWithOverviewMode = true
                            settings.allowFileAccess = false; settings.javaScriptEnabled = false
                            settings.cacheMode = WebSettings.LOAD_NO_CACHE
                        }
                    }, update = { it.loadDataWithBaseURL(null, page, "text/html", "UTF-8", null) }, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
    if (busy) BusyDialog(t("Converting…", "Dönüştürülüyor…"))
}
