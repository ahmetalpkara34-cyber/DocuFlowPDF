package com.docuflow.pdf.ui.editor

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.data.Prefs
import com.docuflow.pdf.pdf.PageRenderer
import com.docuflow.pdf.pdf.PasswordRequiredException
import com.docuflow.pdf.pdf.PdfOps
import com.docuflow.pdf.pdf.RegionText
import com.docuflow.pdf.pdf.PdfTextEdit
import com.docuflow.pdf.pdf.TextEdit
import com.docuflow.pdf.pdf.TextStyle
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.BusyDialog
import com.docuflow.pdf.ui.PasswordDialog
import com.docuflow.pdf.ui.Routes
import com.docuflow.pdf.ui.viewer.OpenDoc
import com.docuflow.pdf.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Tool(val icon: ImageVector, val en: String, val tr: String) {
    SELECT(Icons.Default.PanTool, "Move", "Taşı"),
    PEN(Icons.Default.Gesture, "Pen", "Kalem"),
    HIGHLIGHT(Icons.Default.BorderColor, "Highlight", "Vurgula"),
    UNDERLINE(Icons.Default.FormatUnderlined, "Underline", "Altını çiz"),
    STRIKE(Icons.Default.StrikethroughS, "Strike", "Üstünü çiz"),
    TEXT(Icons.Default.TextFields, "Add text", "Metin ekle"),
    EDIT_TEXT(Icons.Default.EditNote, "Edit text", "Metni düzenle"),
    WHITEOUT(Icons.Default.FormatColorReset, "Whiteout", "Beyazla kapat"),
    RECT(Icons.Default.CropSquare, "Box", "Kutu"),
    IMAGE(Icons.Default.AddPhotoAlternate, "Image", "Resim"),
    SIGN(Icons.Default.Draw, "Sign", "İmza"),
    ERASER(Icons.Default.AutoFixNormal, "Eraser", "Silgi"),
}

private val palette = listOf(Color(0xFF111111), Color(0xFFE5383B), Color(0xFF1A73E8), Color(0xFF1E8E4E), Color(0xFFFFC107), Color(0xFF9C27B0), Color(0xFFFF6D00), Color.White)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfEditorScreen(nav: NavController, path: String, mode: String, startPage: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File(path) }
    var password by remember { mutableStateOf(if (OpenDoc.path == path) OpenDoc.password else null) }
    var renderer by remember { mutableStateOf<PageRenderer?>(null) }
    var askPassword by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(startPage) }
    val pages = remember { mutableStateMapOf<Int, List<Ann>>() }
    val undo = remember { mutableStateListOf<Map<Int, List<Ann>>>() }
    val redo = remember { mutableStateListOf<Map<Int, List<Ann>>>() }
    var tool by remember { mutableStateOf(if (mode == "sign") Tool.SIGN else Tool.PEN) }
    var color by remember { mutableStateOf(Color(0xFFE5383B)) }
    var width by remember { mutableFloatStateOf(0.006f) }
    var textSize by remember { mutableFloatStateOf(0.03f) }
    var selected by remember { mutableIntStateOf(-1) }
    var textDialog by remember { mutableStateOf<Pair<Offset, String>?>(null) } // position, initial
    var editRegion by remember { mutableStateOf<FloatArray?>(null) }
    var signDialog by remember { mutableStateOf(mode == "sign") }
    var busy by remember { mutableStateOf<String?>(null) }
    var saveDialog by remember { mutableStateOf(false) }
    var exitDialog by remember { mutableStateOf(false) }

    fun openRenderer(pw: String?) = scope.launch {
        try {
            val target = withContext(Dispatchers.IO) {
                if (pw.isNullOrEmpty()) file else FileUtils.tempFile(ctx, "edit_${file.name}").also { PdfOps.unlock(file, pw, it) }
            }
            renderer = withContext(Dispatchers.IO) { PageRenderer.open(target) }
            password = pw; askPassword = false
        } catch (e: PasswordRequiredException) { askPassword = true }
        catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) { wrong = true; askPassword = true }
        catch (e: Exception) { FileUtils.toast(ctx, e.message ?: "Error"); nav.popBackStack() }
    }
    LaunchedEffect(Unit) { openRenderer(password) }
    DisposableEffect(Unit) { onDispose { renderer?.close() } }

    val r = renderer
    val count = r?.pageCount ?: 0
    val anns = pages[page] ?: emptyList()
    val dirty = pages.values.any { it.isNotEmpty() }

    fun commit(newList: List<Ann>) {
        undo.add(pages.toMap()); redo.clear()
        if (undo.size > 60) undo.removeAt(0)
        pages[page] = newList
    }

    fun addImage(b: Bitmap, sizeRel: Float = 0.4f, aspect: Float) {
        val wRel = sizeRel
        val hRel = wRel * b.height / b.width * aspect
        commit(anns + Ann.ImageBox(0.5f - wRel / 2, 0.5f - hRel / 2, 0.5f + wRel / 2, 0.5f + hRel / 2, b))
        selected = anns.size; tool = Tool.SELECT
    }

    var pageAspect by remember { mutableFloatStateOf(1.414f) } // width / height ratio helper: h units per w unit
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u: Uri? ->
        u ?: return@rememberLauncherForActivityResult
        scope.launch {
            val b = withContext(Dispatchers.IO) {
                runCatching {
                    val f = FileUtils.fileFromUri(ctx, u)!!
                    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
                    var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > 1800) s *= 2
                    com.docuflow.pdf.pdf.ImageUtils.applyExifRotation(f, android.graphics.BitmapFactory.decodeFile(f.absolutePath, android.graphics.BitmapFactory.Options().apply { inSampleSize = s }))
                }.getOrNull()
            }
            if (b != null) addImage(b, 0.5f, pageAspect)
        }
    }

    fun save(overwrite: Boolean) = scope.launch {
        busy = t("Saving…", "Kaydediliyor…")
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val rr = renderer!!
                // Real text edits first, then everything else is stamped on top.
                val edits = pages.flatMap { (i, list) -> list.filterIsInstance<Ann.TextEdit>().map { e -> e to TextEdit(i, floatArrayOf(e.l, e.t, e.r, e.b), e.text) } }
                var src = file; var srcPw = password
                val failed = if (edits.isEmpty()) emptyList() else {
                    val tmp = FileUtils.tempFile(ctx, "textedit_${file.name}")
                    PdfTextEdit.apply(file, tmp, edits.map { it.second }, password).also { src = tmp; srcPw = null }
                }
                val overlays = pages.filterValues { it.isNotEmpty() }.mapValues { (i, list) ->
                    val (w, h) = rr.pageSize(i)
                    renderOverlay(list.flatMap { a ->
                        if (a !is Ann.TextEdit) listOf(a)
                        else if (failed.any { f -> f.page == i && f.rect.contentEquals(floatArrayOf(a.l, a.t, a.r, a.b)) }) listOf(a) // couldn't edit: cover instead
                        else emptyList()
                    }, w, h)
                }
                val out = if (overwrite) FileUtils.tempFile(ctx, "save_${file.name}") else FileRepository.newOutput(ctx, file.nameWithoutExtension + "_edited", "pdf")
                PdfOps.stampOverlays(src, overlays, out, srcPw)
                if (src != file) src.delete()
                if (overwrite) { out.copyTo(file, overwrite = true); out.delete(); file } else out
            }
        }
        busy = null
        result.onSuccess { f ->
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), null, null)
            FileUtils.toast(ctx, t("Saved: ", "Kaydedildi: ") + f.name)
            pages.clear(); undo.clear(); redo.clear()
            Prefs.addRecent(f.absolutePath)
            nav.popBackStack()
            if (overwrite && OpenDoc.path == f.absolutePath) { nav.popBackStack() }
            nav.navigate(Routes.viewer(f.absolutePath, page))
        }.onFailure { FileUtils.toast(ctx, t("Save failed: ", "Kaydedilemedi: ") + it.message) }
    }

    BackHandler(dirty) { exitDialog = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (count > 0) t("Page ", "Sayfa ") + "${page + 1}/$count" else "", fontSize = 17.sp) },
                navigationIcon = { IconButton(onClick = { if (dirty) exitDialog = true else nav.popBackStack() }) { Icon(Icons.Default.Close, null) } },
                actions = {
                    IconButton(enabled = undo.isNotEmpty(), onClick = {
                        redo.add(pages.toMap()); val prev = undo.removeAt(undo.lastIndex); pages.clear(); pages.putAll(prev); selected = -1
                    }) { Icon(Icons.AutoMirrored.Filled.Undo, null) }
                    IconButton(enabled = redo.isNotEmpty(), onClick = {
                        undo.add(pages.toMap()); val nx = redo.removeAt(redo.lastIndex); pages.clear(); pages.putAll(nx); selected = -1
                    }) { Icon(Icons.AutoMirrored.Filled.Redo, null) }
                    Button(onClick = { saveDialog = true }, enabled = dirty, modifier = Modifier.padding(end = 8.dp)) { Text(t("Save", "Kaydet")) }
                }
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Column(Modifier.navigationBarsPadding()) {
                    // options row
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (tool in listOf(Tool.PEN, Tool.HIGHLIGHT, Tool.UNDERLINE, Tool.STRIKE, Tool.TEXT, Tool.RECT)) {
                            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                                palette.forEach { c ->
                                    Box(Modifier.padding(3.dp).size(28.dp).clip(CircleShape).background(c)
                                        .border(if (c == color) 3.dp else 1.dp, if (c == color) MaterialTheme.colorScheme.primary else Color.LightGray, CircleShape)
                                        .clickable { color = c })
                                }
                            }
                            if (tool == Tool.TEXT) {
                                IconButton(onClick = { textSize = (textSize - 0.005f).coerceAtLeast(0.012f) }) { Icon(Icons.Default.TextDecrease, null) }
                                IconButton(onClick = { textSize = (textSize + 0.005f).coerceAtMost(0.12f) }) { Icon(Icons.Default.TextIncrease, null) }
                            } else if (tool != Tool.RECT) {
                                Slider(width, { width = it }, valueRange = 0.002f..0.03f, modifier = Modifier.width(110.dp))
                            }
                        } else if (tool == Tool.SELECT && selected in anns.indices) {
                            Text(t("Drag to move, corner to resize", "Taşımak için sürükleyin, boyut için köşeyi"), Modifier.weight(1f), fontSize = 12.sp)
                            TextButton(onClick = { commit(anns.filterIndexed { i, _ -> i != selected }); selected = -1 }) {
                                Icon(Icons.Default.Delete, null); Text(t("Delete", "Sil"))
                            }
                        } else {
                            Text(hint(tool), Modifier.weight(1f).padding(8.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    // tools row
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp)) {
                        Tool.entries.forEach { tl ->
                            val sel = tl == tool
                            Column(
                                Modifier.padding(2.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                    .clickable {
                                        tool = tl; if (tl != Tool.SELECT) selected = -1
                                        when (tl) {
                                            Tool.IMAGE -> imagePicker.launch("image/*")
                                            Tool.SIGN -> signDialog = true
                                            Tool.HIGHLIGHT -> { color = Color(0xFFFFEB3B); width = 0.02f }
                                            Tool.PEN -> width = 0.005f
                                            Tool.UNDERLINE -> { width = 0.003f }
                                            Tool.STRIKE -> { width = 0.003f; color = Color(0xFFE5383B) }
                                            else -> {}
                                        }
                                    }.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(tl.icon, null, tint = if (sel) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                                Text(t(tl.en, tl.tr), fontSize = 10.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(Color(0xFFE0E0E6))) {
            if (r == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
            else EditablePage(
                r = r, index = page, anns = anns, tool = tool, color = color, width = width, textSize = textSize, selected = selected,
                onSelect = { selected = it },
                onAspect = { pageAspect = it },
                onCommit = { commit(it) },
                onReplaceNoHistory = { pages[page] = it },
                onBeginMove = { undo.add(pages.toMap()); redo.clear() },
                onTextAt = { textDialog = it to "" },
                onEditRegion = { editRegion = it }
            )
            if (count > 1) {
                SmallFloatingActionButton(onClick = { if (page > 0) { page--; selected = -1 } }, Modifier.align(Alignment.CenterStart).padding(6.dp)) {
                    Icon(Icons.Default.ChevronLeft, null)
                }
                SmallFloatingActionButton(onClick = { if (page < count - 1) { page++; selected = -1 } }, Modifier.align(Alignment.CenterEnd).padding(6.dp)) {
                    Icon(Icons.Default.ChevronRight, null)
                }
            }
        }
    }

    textDialog?.let { (pos, init) ->
        TextEntryDialog(init, { textDialog = null }) { txt ->
            textDialog = null
            if (txt.isNotBlank()) { commit(anns + Ann.TextBox(pos, txt, color, textSize)); }
        }
    }

    editRegion?.let { rc ->
        var existing by remember(rc) { mutableStateOf<String?>(null) }
        var style by remember(rc) { mutableStateOf<TextStyle?>(null) }
        LaunchedEffect(rc) {
            withContext(Dispatchers.IO) {
                style = runCatching { PdfTextEdit.inspect(file, page, rc, password) }.getOrNull()
                existing = runCatching { RegionText.read(file, page, rc[0], rc[1], rc[2], rc[3], password) }.getOrDefault("")
            }
        }
        if (existing == null) BusyDialog(t("Reading text…", "Metin okunuyor…"))
        else TextEntryDialog(existing!!, { editRegion = null }, title = t("Edit text", "Metni düzenle")) { txt ->
            editRegion = null
            val lines = txt.split('\n').size.coerceAtLeast(1)
            val heightRel = (rc[3] - rc[1]) / lines
            val size = (heightRel / pageAspect * 0.78f).coerceIn(0.01f, 0.12f)
            val st = style
            val pageW = renderer?.pageSize(page)?.first
            if (st != null && pageW != null) {
                // Real edit in the original's size, colour and weight.
                commit(anns + Ann.TextEdit(rc[0], rc[1], rc[2], rc[3], txt, Color(0xFF000000.toInt() or st.color), (st.sizePt / pageW).coerceIn(0.005f, 0.2f), st.bold, st.italic))
            } else {
                // No text layer here (e.g. a scan): cover it and write on top.
                commit(anns + Ann.Box(rc[0], rc[1], rc[2], rc[3], Color.White) + Ann.TextBox(Offset(rc[0], rc[1]), txt, Color(0xFF111111), size))
            }
        }
    }

    if (signDialog) SignatureDialog({ signDialog = false }) { b -> signDialog = false; addImage(b, 0.35f, pageAspect) }

    if (saveDialog) AlertDialog(
        onDismissRequest = { saveDialog = false },
        title = { Text(t("Save changes", "Değişiklikleri kaydet")) },
        text = { Text(t("Save as a new file or overwrite the original?", "Yeni dosya olarak mı kaydedilsin, yoksa orijinalin üzerine mi yazılsın?")) },
        confirmButton = { TextButton(onClick = { saveDialog = false; save(false) }) { Text(t("New file", "Yeni dosya")) } },
        dismissButton = { TextButton(onClick = { saveDialog = false; save(true) }) { Text(t("Overwrite", "Üzerine yaz")) } }
    )

    if (exitDialog) AlertDialog(
        onDismissRequest = { exitDialog = false },
        title = { Text(t("Discard changes?", "Değişiklikler silinsin mi?")) },
        confirmButton = { TextButton(onClick = { exitDialog = false; nav.popBackStack() }) { Text(t("Discard", "Sil")) } },
        dismissButton = { TextButton(onClick = { exitDialog = false; saveDialog = true }) { Text(t("Save", "Kaydet")) } }
    )

    if (askPassword) PasswordDialog(t("This PDF is password protected", "Bu PDF şifre korumalı"), wrong, { nav.popBackStack() }) { wrong = false; openRenderer(it) }
    busy?.let { BusyDialog(it) }
}

private fun hint(tool: Tool) = when (tool) {
    Tool.SELECT -> t("Tap an item to select it", "Seçmek için bir öğeye dokunun")
    Tool.EDIT_TEXT -> t("Drag a box over the text you want to change", "Değiştirmek istediğiniz metnin üzerine bir kutu çizin")
    Tool.WHITEOUT -> t("Drag to cover content with white", "İçeriği beyazla kapatmak için sürükleyin")
    Tool.ERASER -> t("Tap or drag over items to erase", "Silmek için öğelere dokunun veya sürükleyin")
    Tool.IMAGE -> t("Pick an image to insert", "Eklenecek resmi seçin")
    Tool.SIGN -> t("Choose or draw a signature", "İmza seçin veya çizin")
    else -> ""
}

@Composable
private fun TextEntryDialog(initial: String, onDismiss: () -> Unit, title: String = t("Add text", "Metin ekle"), onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth().heightIn(min = 100.dp), placeholder = { Text(t("Type here", "Buraya yazın")) }) },
        confirmButton = { TextButton(onClick = { onOk(v) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "İptal")) } }
    )
}

@Composable
private fun EditablePage(
    r: PageRenderer, index: Int, anns: List<Ann>, tool: Tool, color: Color, width: Float, textSize: Float, selected: Int,
    onSelect: (Int) -> Unit, onAspect: (Float) -> Unit, onCommit: (List<Ann>) -> Unit, onReplaceNoHistory: (List<Ann>) -> Unit,
    onBeginMove: () -> Unit, onTextAt: (Offset) -> Unit, onEditRegion: (FloatArray) -> Unit
) {
    val (pw, ph) = remember(index) { r.pageSize(index) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val aspect = pw / ph // h units per w unit = w/h
    LaunchedEffect(index) { onAspect(aspect) }
    val bmp by produceState<Bitmap?>(null, index, box.width) {
        if (box.width > 0) value = withContext(Dispatchers.IO) { runCatching { r.render(index, (box.width * 1.6f).toInt()) }.getOrNull() }
    }
    // live gesture state
    var live by remember { mutableStateOf<Ann?>(null) }
    // Exact finger-down point: drag callbacks only start after the touch slop is crossed.
    var downAt by remember { mutableStateOf(Offset.Zero) }
    val currentAnns by rememberUpdatedState(anns)
    val currentSelected by rememberUpdatedState(selected)

    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 44.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        val maxW = constraints.maxWidth.toFloat(); val maxH = constraints.maxHeight.toFloat()
        val w = minOf(maxW, maxH * aspect); val h = w / aspect
        Box(Modifier.size(with(density) { w.toDp() }, with(density) { h.toDp() }).shadow(3.dp).background(Color.White).onSizeChanged { box = it }) {
            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture { downAt = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position }
                    }
                    .pointerInput(tool, color, width, textSize) {
                        val W = size.width.toFloat(); val H = size.height.toFloat()
                        fun rel(o: Offset) = Offset((o.x / W).coerceIn(0f, 1f), (o.y / H).coerceIn(0f, 1f))
                        fun hit(p: Offset): Int = currentAnns.indices.reversed().firstOrNull { i ->
                            val b = currentAnns[i].bounds(aspect); val pad = 0.02f
                            p.x in (b.left - pad)..(b.right + pad) && p.y in (b.top - pad)..(b.bottom + pad)
                        } ?: -1
                        detectTapGestures { pos ->
                            val p = rel(pos)
                            when (tool) {
                                Tool.TEXT -> onTextAt(p)
                                Tool.SELECT -> onSelect(hit(p))
                                Tool.ERASER -> { val i = hit(p); if (i >= 0) onCommit(currentAnns.filterIndexed { j, _ -> j != i }) }
                                Tool.PEN, Tool.HIGHLIGHT -> onCommit(currentAnns + Ann.Stroke(listOf(p), color, width, tool == Tool.HIGHLIGHT))
                                else -> {}
                            }
                        }
                    }
                    .pointerInput(tool, color, width, aspect) {
                        val W = size.width.toFloat(); val H = size.height.toFloat()
                        fun rel(o: Offset) = Offset((o.x / W).coerceIn(0f, 1f), (o.y / H).coerceIn(0f, 1f))
                        var start = Offset.Zero
                        var moving = -1; var resizing = false; var erased = false
                        detectDragGestures(
                            onDragStart = { o ->
                                start = rel(downAt); erased = false
                                when (tool) {
                                    Tool.PEN, Tool.HIGHLIGHT -> live = Ann.Stroke(listOf(start, rel(o)), color, width, tool == Tool.HIGHLIGHT)
                                    Tool.UNDERLINE, Tool.STRIKE -> live = Ann.Line(start, start, color, width)
                                    Tool.WHITEOUT, Tool.EDIT_TEXT -> live = Ann.Box(start.x, start.y, start.x, start.y, Color.White)
                                    Tool.RECT -> live = Ann.Box(start.x, start.y, start.x, start.y, color, stroke = true, width = 0.004f)
                                    Tool.SELECT -> {
                                        val sel = currentSelected
                                        val b = currentAnns.getOrNull(sel)?.bounds(aspect)
                                        resizing = b != null && (sel.let { currentAnns[it] is Ann.ImageBox || currentAnns[it] is Ann.TextBox }) &&
                                            kotlin.math.abs(start.x - b.right) < 0.06f && kotlin.math.abs(start.y - b.bottom) < 0.06f
                                        moving = if (resizing) sel else currentAnns.indices.reversed().firstOrNull { i ->
                                            val bb = currentAnns[i].bounds(aspect)
                                            start.x in (bb.left - .02f)..(bb.right + .02f) && start.y in (bb.top - .02f)..(bb.bottom + .02f)
                                        } ?: -1
                                        if (moving >= 0) { onBeginMove(); onSelect(moving) }
                                    }
                                    else -> {}
                                }
                            },
                            onDrag = { ch, delta ->
                                val p = rel(ch.position)
                                when (val l = live) {
                                    is Ann.Stroke -> live = l.copy(points = l.points + p)
                                    is Ann.Line -> live = l.copy(b = if (tool == Tool.UNDERLINE || tool == Tool.STRIKE) Offset(p.x, l.a.y) else p)
                                    is Ann.Box -> live = l.copy(l = minOf(start.x, p.x), t = minOf(start.y, p.y), r = maxOf(start.x, p.x), b = maxOf(start.y, p.y))
                                    else -> {}
                                }
                                if (tool == Tool.SELECT && moving in currentAnns.indices) {
                                    val dx = delta.x / W; val dy = delta.y / H
                                    val a = currentAnns[moving]
                                    val updated = if (resizing) when (a) {
                                        is Ann.ImageBox -> {
                                            val nr = (a.r + dx).coerceAtLeast(a.l + 0.03f)
                                            val ratio = (a.b - a.t) / (a.r - a.l)
                                            a.copy(r = nr, b = a.t + (nr - a.l) * ratio)
                                        }
                                        is Ann.TextBox -> a.copy(size = (a.size * (1 + dx * 4)).coerceIn(0.01f, 0.15f))
                                        else -> a
                                    } else a.movedBy(dx, dy)
                                    onReplaceNoHistory(currentAnns.toMutableList().also { it[moving] = updated })
                                }
                                if (tool == Tool.ERASER) {
                                    val i = currentAnns.indices.reversed().firstOrNull { j ->
                                        val b = currentAnns[j].bounds(aspect); p.x in (b.left - .01f)..(b.right + .01f) && p.y in (b.top - .01f)..(b.bottom + .01f)
                                    } ?: -1
                                    if (i >= 0) { if (!erased) { onBeginMove(); erased = true }; onReplaceNoHistory(currentAnns.filterIndexed { j, _ -> j != i }) }
                                }
                                ch.consume()
                            },
                            onDragEnd = {
                                val l = live; live = null
                                when {
                                    l == null -> {}
                                    tool == Tool.EDIT_TEXT && l is Ann.Box -> if (l.r - l.l > 0.01f && l.b - l.t > 0.005f) onEditRegion(floatArrayOf(l.l, l.t, l.r, l.b))
                                    l is Ann.Box && (l.r - l.l < 0.005f || l.b - l.t < 0.003f) -> {}
                                    else -> onCommit(currentAnns + l)
                                }
                                moving = -1; resizing = false
                            }
                        )
                    }
            ) {
                drawIntoCanvas { c -> drawAnnotations(c.nativeCanvas, anns + listOfNotNull(live), size.width, size.height) }
                live?.let { if (tool == Tool.EDIT_TEXT && it is Ann.Box) drawRect(Color(0xFF1A73E8), Offset(it.l * size.width, it.t * size.height),
                    Size((it.r - it.l) * size.width, (it.b - it.t) * size.height), style = Stroke(2.dp.toPx())) }
                anns.getOrNull(selected)?.let { a ->
                    val b = a.bounds(aspect)
                    val tl = Offset(b.left * size.width - 6, b.top * size.height - 6)
                    val sz = Size((b.right - b.left) * size.width + 12, (b.bottom - b.top) * size.height + 12)
                    drawRect(Color(0xFF1A73E8), tl, sz, style = Stroke(1.5.dp.toPx()))
                    if (a is Ann.ImageBox || a is Ann.TextBox) drawCircle(Color(0xFF1A73E8), 9.dp.toPx(), Offset(tl.x + sz.width, tl.y + sz.height))
                }
            }
        }
    }
}
