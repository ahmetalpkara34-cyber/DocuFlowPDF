package com.docuflow.pdf.ui.viewer

import android.app.Activity
import android.graphics.Bitmap
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavController
import com.docuflow.pdf.data.Orientation
import com.docuflow.pdf.data.Prefs
import com.docuflow.pdf.data.ScrollMode
import com.docuflow.pdf.pdf.PageRenderer
import com.docuflow.pdf.pdf.PasswordRequiredException
import com.docuflow.pdf.pdf.PdfOps
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.EmptyState
import com.docuflow.pdf.ui.PasswordDialog
import com.docuflow.pdf.ui.Routes
import com.docuflow.pdf.ui.TextInputDialog
import com.docuflow.pdf.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Session data for the open document, shared with the editor and AI screens. */
object OpenDoc {
    var path: String = ""
    var password: String? = null
    /** File actually rendered (a decrypted copy for password-protected PDFs). */
    var renderFile: File? = null
}

/**
 * Night mode for page content: inverts brightness but keeps the hue (white paper turns black, black text turns
 * white, red stays red). It is an inversion followed by a 180° hue rotation around the grey axis.
 */
private val invert = ColorMatrix(floatArrayOf(
    1f / 3, -2f / 3, -2f / 3, 0f, 255f,
    -2f / 3, 1f / 3, -2f / 3, 0f, 255f,
    -2f / 3, -2f / 3, 1f / 3, 0f, 255f,
    0f, 0f, 0f, 1f, 0f))
/** Pictures are shown in their real colours at night, only a little dimmer. */
private val dim = ColorMatrix(floatArrayOf(.82f, 0f, 0f, 0f, 0f, 0f, .82f, 0f, 0f, 0f, 0f, 0f, .82f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PdfViewerScreen(nav: NavController, path: String, startPage: Int) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val file = remember(path) { File(path) }

    var renderer by remember { mutableStateOf<PageRenderer?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var needPassword by remember { mutableStateOf(false) }
    var wrongPassword by remember { mutableStateOf(false) }

    var scrollMode by remember { mutableStateOf(Prefs.scrollMode) }
    var orientation by remember { mutableStateOf(Prefs.orientation) }
    var night by remember { mutableStateOf(Prefs.nightReading) }
    var fullscreen by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    var reflow by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var gotoDialog by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showOutline by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var texts by remember { mutableStateOf<List<String>?>(null) }
    var ttsOn by remember { mutableStateOf(false) }
    var hasForm by remember { mutableStateOf(false) }
    // AI panel beside the page, and a translation written over the PDF that can be switched with the original.
    var aiOpen by remember { mutableStateOf(false) }
    val aiState = remember(path) { AiPanelState() }
    var translated by remember { mutableStateOf<Pair<File, String>?>(null) }
    var transRenderer by remember { mutableStateOf<PageRenderer?>(null) }
    var showTranslated by remember { mutableStateOf(false) }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600

    fun open(pw: String?) = scope.launch {
        try {
            val target = withContext(Dispatchers.IO) {
                if (pw == null) file else FileUtils.tempFile(ctx, "unlocked_${file.name}").also { PdfOps.unlock(file, pw, it) }
            }
            renderer = withContext(Dispatchers.IO) { PageRenderer.open(target) }
            OpenDoc.path = path; OpenDoc.password = pw; OpenDoc.renderFile = target
            needPassword = false
            hasForm = withContext(Dispatchers.IO) { runCatching { PdfOps.formFields(target).isNotEmpty() }.getOrDefault(false) }
            // The platform renderer draws page content only: show a copy with form fields, signature boxes
            // and annotations from other apps drawn in.
            withContext(Dispatchers.IO) {
                runCatching {
                    val view = FileUtils.tempFile(ctx, "view_${file.name}")
                    if (PdfOps.viewCopy(target, view)) PageRenderer.open(view) else null
                }.getOrNull()
            }?.let { old -> renderer?.close(); renderer = old }
        } catch (e: PasswordRequiredException) {
            needPassword = true
        } catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) {
            wrongPassword = true; needPassword = true
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        }
    }

    // Re-entering the screen (e.g. back from the editor) reuses the password entered earlier in this session.
    LaunchedEffect(path) { if (!file.exists()) error = t("File not found", "Dosya bulunamadı") else open(if (OpenDoc.path == path) OpenDoc.password else null) }
    DisposableEffect(Unit) {
        view.keepScreenOn = Prefs.keepScreenOn
        onDispose { renderer?.close(); transRenderer?.close(); view.keepScreenOn = false; setFullscreen(view, false) }
    }
    LaunchedEffect(fullscreen) { setFullscreen(view, fullscreen); chrome = !fullscreen }

    fun loadTexts(after: (List<String>) -> Unit) {
        texts?.let { after(it); return }
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { PdfOps.extractTextPages(OpenDoc.renderFile ?: file) }.getOrDefault(emptyList()) }
            texts = r; after(r)
        }
    }

    val r = renderer
    val pageCount = r?.pageCount ?: 0
    val initial = (if (startPage >= 0) startPage else Prefs.lastPage(path)).coerceIn(0, maxOf(0, pageCount - 1))
    val listState = rememberLazyListState()
    val pagerState = rememberPagerState { pageCount }
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(r) {
        if (r != null && !restored && initial > 0) {
            if (scrollMode == ScrollMode.CONTINUOUS) listState.scrollToItem(initial) else pagerState.scrollToPage(initial)
        }
        if (r != null) restored = true
    }
    val current by remember(scrollMode) {
        derivedStateOf { if (scrollMode == ScrollMode.CONTINUOUS) listState.firstVisibleItemIndex else pagerState.currentPage }
    }
    LaunchedEffect(current, restored) { if (restored) Prefs.setLastPage(path, current) }

    fun goTo(p: Int) = scope.launch {
        val i = p.coerceIn(0, maxOf(0, pageCount - 1))
        if (reflow) reflow = false
        if (scrollMode == ScrollMode.CONTINUOUS) listState.scrollToItem(i) else pagerState.scrollToPage(i)
    }

    val bookmarks = remember(Prefs.revision.value) { Prefs.bookmarks(path) }
    val bg = if (night) Color(0xFF111111) else Color(0xFFE9E9EE)

    Box(Modifier.fillMaxSize().background(bg)) {
        Box(Modifier.fillMaxSize().padding(end = if (wide && aiOpen) 380.dp else 0.dp)) {
            when {
                error != null -> EmptyState(Icons.Default.ErrorOutline, t("Cannot open this PDF", "Bu PDF açılamıyor"), error!!)
                r == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                reflow -> ReflowView(texts, night) { chrome = !chrome }
                else -> PagesView(transRenderer?.takeIf { showTranslated } ?: r, scrollMode, orientation, night, listState, pagerState) {
                    if (!fullscreen) chrome = !chrome else fullscreen = false
                }
            }
        }

        // ---------------- top bar ----------------
        AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Surface(shadowElevation = 3.dp) {
                TopAppBar(
                    modifier = Modifier.statusBarsPadding(),
                    windowInsets = WindowInsets(0),
                    title = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 17.sp) },
                    navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
                    actions = {
                        IconButton(onClick = { searchOpen = true; loadTexts {} }) { Icon(Icons.Default.Search, null) }
                        if (pageCount > 0) IconButton(onClick = {
                            val added = Prefs.toggleBookmark(path, current)
                            FileUtils.toast(ctx, if (added) t("Bookmark added", "Yer imi eklendi") else t("Bookmark removed", "Yer imi kaldırıldı"))
                        }) { Icon(if (current in bookmarks) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, null) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                            DropdownMenu(menu, { menu = false }) {
                                @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, checked: Boolean? = null, onClick: () -> Unit) =
                                    DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) },
                                        trailingIcon = { if (checked == true) Icon(Icons.Default.Check, null) },
                                        onClick = { menu = false; onClick() })
                                item(Icons.Default.Pin, t("Go to page", "Sayfaya git")) { gotoDialog = true }
                                item(Icons.Default.Bookmarks, t("Bookmarks", "Yer imleri")) { showBookmarks = true }
                                item(Icons.Default.Toc, t("Table of contents", "İçindekiler")) { showOutline = true }
                                HorizontalDivider()
                                item(Icons.AutoMirrored.Filled.MenuBook, t("Reflow (text) mode", "Metin akış modu"), reflow) { reflow = !reflow; if (reflow) loadTexts {} }
                                item(Icons.Default.DarkMode, t("Night mode", "Gece modu"), night) { night = !night; Prefs.nightReading = night }
                                item(Icons.Default.ViewDay, t("Continuous scroll", "Sürekli kaydırma"), scrollMode == ScrollMode.CONTINUOUS) {
                                    scrollMode = ScrollMode.CONTINUOUS; Prefs.scrollMode = scrollMode; goTo(current)
                                }
                                item(Icons.Default.ViewCarousel, t("Page by page", "Sayfa sayfa"), scrollMode == ScrollMode.PAGE) {
                                    scrollMode = ScrollMode.PAGE; Prefs.scrollMode = scrollMode; goTo(current)
                                }
                                item(Icons.Default.SwapVert, t("Vertical", "Dikey"), orientation == Orientation.VERTICAL) {
                                    orientation = Orientation.VERTICAL; Prefs.orientation = orientation; goTo(current)
                                }
                                item(Icons.Default.SwapHoriz, t("Horizontal", "Yatay"), orientation == Orientation.HORIZONTAL) {
                                    orientation = Orientation.HORIZONTAL; Prefs.orientation = orientation; goTo(current)
                                }
                                item(Icons.Default.Fullscreen, t("Full screen", "Tam ekran")) { fullscreen = true }
                                HorizontalDivider()
                                item(Icons.Default.RecordVoiceOver, t("Read aloud", "Sesli oku")) { loadTexts { ttsOn = true } }
                                item(Icons.Default.Edit, t("Edit & annotate", "Düzenle & not al")) { nav.navigate(Routes.editor(path, "annotate", current)) }
                                item(Icons.Default.Draw, t("Sign", "İmzala")) { nav.navigate(Routes.editor(path, "sign", current)) }
                                item(Icons.Default.EditNote, t("Fill form", "Form doldur")) { nav.navigate(Routes.form(path)) }
                                item(Icons.Default.VerifiedUser, t("Digital signature", "Dijital imza")) { nav.navigate(Routes.dsign(path)) }
                                item(Icons.Default.AutoAwesome, t("AI assistant", "AI asistan")) { aiOpen = true }
                                item(Icons.Default.Share, t("Share", "Paylaş")) { FileUtils.share(ctx, listOf(file)) }
                                item(Icons.Default.Print, t("Print", "Yazdır")) { FileUtils.print(ctx, OpenDoc.renderFile ?: file) }
                            }
                        }
                    }
                )
            }
        }

        // ---------------- bottom bar ----------------
        AnimatedVisibility(chrome && pageCount > 0 && !ttsOn, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Surface(shadowElevation = 6.dp) {
                Column(Modifier.navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp)) {
                    if (pageCount > 1 && !reflow) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${current + 1} / $pageCount", Modifier.clickable { gotoDialog = true }.padding(horizontal = 8.dp), fontWeight = FontWeight.SemiBold)
                        var drag by remember { mutableStateOf<Float?>(null) }
                        Slider(value = drag ?: current.toFloat(), onValueChange = { drag = it },
                            onValueChangeFinished = { drag?.let { goTo(it.toInt()) }; drag = null },
                            valueRange = 0f..(pageCount - 1).toFloat(), modifier = Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        BottomTool(Icons.Default.Edit, t("Edit", "Düzenle")) { nav.navigate(Routes.editor(path, "annotate", current)) }
                        BottomTool(Icons.Default.Draw, t("Sign", "İmza")) { nav.navigate(Routes.editor(path, "sign", current)) }
                        BottomTool(Icons.AutoMirrored.Filled.MenuBook, t("Reflow", "Akış")) { reflow = !reflow; if (reflow) loadTexts {} }
                        BottomTool(Icons.Default.RecordVoiceOver, t("Listen", "Dinle")) { loadTexts { ttsOn = true } }
                        BottomTool(Icons.Default.AutoAwesome, "AI") { aiOpen = !aiOpen }
                    }
                }
            }
        }

        if (hasForm && chrome) Card(
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 70.dp, start = 12.dp, end = 12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.EditNote, null); Spacer(Modifier.width(8.dp))
                Text(t("This PDF has fillable form fields", "Bu PDF'te doldurulabilir form alanları var"), Modifier.weight(1f), fontSize = 13.sp)
                TextButton(onClick = { nav.navigate(Routes.form(path)) }) { Text(t("Fill", "Doldur")) }
                IconButton(onClick = { hasForm = false }) { Icon(Icons.Default.Close, null, Modifier.size(18.dp)) }
            }
        }

        if (!chrome && pageCount > 0) Text(
            "${current + 1} / $pageCount",
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)
                .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 10.dp, vertical = 4.dp),
            color = Color.White, fontSize = 12.sp
        )

        // Original / translation switch, once the PDF has been translated.
        translated?.let { (tf, label) ->
            if (chrome && !(aiOpen && !wide)) Surface(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = if (hasForm) 130.dp else 70.dp),
                shape = RoundedCornerShape(24.dp), shadowElevation = 4.dp
            ) {
                Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(!showTranslated, { showTranslated = false }, { Text(t("Original", "Orijinal")) })
                    Spacer(Modifier.width(6.dp))
                    FilterChip(showTranslated, { showTranslated = true }, { Text(label) }, leadingIcon = { Icon(Icons.Default.Translate, null, Modifier.size(16.dp)) })
                    IconButton(onClick = { FileUtils.share(ctx, listOf(tf)) }) { Icon(Icons.Default.Share, t("Share", "Paylaş"), Modifier.size(20.dp)) }
                }
            }
        }

        // The AI panel: beside the pages on tablets, sliding over them from the right on phones.
        AnimatedVisibility(aiOpen, enter = androidx.compose.animation.slideInHorizontally { it }, exit = androidx.compose.animation.slideOutHorizontally { it },
            modifier = Modifier.align(Alignment.CenterEnd)) {
            AiPanel(aiState, file, pageCount, if (wide) Modifier.width(380.dp).fillMaxHeight() else Modifier.fillMaxWidth(.88f).fillMaxHeight(),
                onGoTo = { p -> goTo(p); if (!wide) aiOpen = false },
                onTranslated = { out, label ->
                    scope.launch {
                        val nr = withContext(Dispatchers.IO) { runCatching { PageRenderer.open(out) }.getOrNull() }
                        if (nr != null) { transRenderer?.close(); transRenderer = nr; translated = out to label; showTranslated = true; if (!wide) aiOpen = false }
                    }
                },
                onClose = { aiOpen = false })
        }

        if (ttsOn) texts?.let { tx ->
            ReadAloudBar(tx, current, Modifier.align(Alignment.BottomCenter), onPage = { goTo(it) }) { ttsOn = false }
        }
    }

    // ---------------- dialogs ----------------
    if (needPassword) PasswordDialog(t("This PDF is password protected", "Bu PDF şifre korumalı"), wrongPassword,
        onDismiss = { nav.popBackStack() }) { wrongPassword = false; open(it) }

    if (gotoDialog) TextInputDialog(t("Go to page", "Sayfaya git"), "${current + 1}", "1 - $pageCount", { gotoDialog = false }) {
        gotoDialog = false; it.toIntOrNull()?.let { p -> goTo(p - 1) }
    }

    if (showBookmarks) ModalBottomSheet(onDismissRequest = { showBookmarks = false }) {
        Text(t("Bookmarks", "Yer imleri"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
        if (bookmarks.isEmpty()) Text(t("No bookmarks. Tap the bookmark icon on a page.", "Yer imi yok. Bir sayfada yer imi simgesine dokunun."),
            Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.padding(bottom = 24.dp)) {
            items(bookmarks) { p ->
                ListItem(headlineContent = { Text(t("Page ", "Sayfa ") + (p + 1)) },
                    leadingContent = { Icon(Icons.Default.Bookmark, null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = { IconButton(onClick = { Prefs.toggleBookmark(path, p) }) { Icon(Icons.Default.Close, null) } },
                    modifier = Modifier.clickable { showBookmarks = false; goTo(p) })
            }
        }
    }

    if (showOutline) OutlineSheet(OpenDoc.renderFile ?: file, { showOutline = false }) { showOutline = false; goTo(it) }

    if (searchOpen) SearchSheet(texts, { searchOpen = false }) { searchOpen = false; goTo(it) }
}

@Composable
private fun BottomTool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(22.dp)); Text(label, fontSize = 11.sp)
    }
}

private fun setFullscreen(view: android.view.View, on: Boolean) {
    val window = (view.context as? Activity)?.window ?: return
    val c = WindowCompat.getInsetsController(window, view)
    if (on) { c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; c.hide(WindowInsetsCompat.Type.systemBars()) }
    else c.show(WindowInsetsCompat.Type.systemBars())
}

// ======================================================================= pages

private class BitmapCache : LruCache<String, Bitmap>(64 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PagesView(
    r: PageRenderer, mode: ScrollMode, orientation: Orientation, night: Boolean,
    listState: LazyListState, pagerState: PagerState, onTap: () -> Unit
) {
    val cache = remember(r) { BitmapCache() }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // Render resolution follows the zoom level (in steps) so text stays sharp.
    val quality by remember { derivedStateOf { when { scale > 2.5f -> 3f; scale > 1.4f -> 2f; else -> 1f } } }
    val scope = rememberCoroutineScope()
    val vertical = orientation == Orientation.VERTICAL

    fun clamp(o: Offset, s: Float) = Offset(
        o.x.coerceIn(-(s - 1) * size.width / 2, (s - 1) * size.width / 2),
        o.y.coerceIn(-(s - 1) * size.height / 2, (s - 1) * size.height / 2)
    )

    val gestures = Modifier
        .onSizeChanged { size = it }
        .pointerInput(mode, orientation) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressed = event.changes.count { it.pressed }
                    if (pressed >= 2) {
                        val z = event.calculateZoom(); val p = event.calculatePan()
                        val ns = (scale * z).coerceIn(1f, 5f)
                        offset = clamp(offset + p, ns); scale = ns
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } else if (pressed == 1 && scale > 1.01f) {
                        val p = event.calculatePan()
                        val want = offset + p
                        val c = clamp(want, scale)
                        // Movement beyond the zoomed page edges scrolls the document.
                        val rest = if (vertical) (want.y - c.y) else (want.x - c.x)
                        offset = c
                        if (rest != 0f && mode == ScrollMode.CONTINUOUS) listState.dispatchRawDelta(-rest / scale)
                        if (mode == ScrollMode.CONTINUOUS || p != Offset.Zero && (if (vertical) c.y == want.y else c.x == want.x))
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (event.changes.any { it.pressed })
                if (scale < 1.02f) { scale = 1f; offset = Offset.Zero }
            }
        }
        .pointerInput(Unit) {
            detectTapGestures(
                onTap = { onTap() },
                onDoubleTap = { pos ->
                    if (scale > 1.1f) { scale = 1f; offset = Offset.Zero }
                    else { scale = 2.2f; offset = clamp(Offset((size.width / 2f - pos.x) * 1.2f, (size.height / 2f - pos.y) * 1.2f), 2.2f) }
                }
            )
        }
        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }

    val widthPx = size.width.coerceAtLeast(1)
    val heightPx = size.height.coerceAtLeast(1)
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().then(gestures)) {
        if (size.width > 0) when {
            mode == ScrollMode.CONTINUOUS && vertical -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 72.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(r.pageCount) { i -> PageImage(r, cache, i, widthPx, quality, night, Modifier.fillMaxWidth()) }
            }
            mode == ScrollMode.CONTINUOUS -> LazyRow(state = listState, modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                items(r.pageCount) { i ->
                    val (pw, ph) = r.pageSize(i)
                    val w = minOf(widthPx.toFloat(), heightPx * pw / ph)
                    PageImage(r, cache, i, w.toInt(), quality, night, Modifier.width(with(density) { w.toDp() }))
                }
            }
            vertical -> VerticalPager(pagerState, Modifier.fillMaxSize(), userScrollEnabled = scale <= 1.01f) { i ->
                FitPage(r, cache, i, widthPx, heightPx, quality, night)
            }
            else -> HorizontalPager(pagerState, Modifier.fillMaxSize(), userScrollEnabled = scale <= 1.01f) { i ->
                FitPage(r, cache, i, widthPx, heightPx, quality, night)
            }
        }
    }
    LaunchedEffect(mode, orientation) { scale = 1f; offset = Offset.Zero }
    @Suppress("UNUSED_EXPRESSION") scope
}

@Composable
private fun FitPage(r: PageRenderer, cache: BitmapCache, i: Int, wPx: Int, hPx: Int, quality: Float, night: Boolean) {
    val density = LocalDensity.current
    val (pw, ph) = r.pageSize(i)
    val w = minOf(wPx.toFloat(), hPx * pw / ph)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        PageImage(r, cache, i, w.toInt(), quality, night, Modifier.width(with(density) { w.toDp() }))
    }
}

@Composable
private fun PageImage(r: PageRenderer, cache: BitmapCache, index: Int, widthPx: Int, quality: Float, night: Boolean, modifier: Modifier) {
    val (pw, ph) = remember(index) { r.pageSize(index) }
    val target = (widthPx * quality).toInt().coerceAtMost(3000)
    val key = "$index@$target"
    val bmp by produceState(cache.get(key) ?: cache.get("$index@$widthPx"), key) {
        cache.get(key)?.let { value = it; return@produceState }
        val b = withContext(Dispatchers.IO) { runCatching { r.render(index, target) }.getOrNull() }
        if (b != null) { cache.put(key, b); value = b }
    }
    // At night, find the pictures on the page so they keep their real colours (not a photo negative).
    val pictures by produceState<List<android.graphics.RectF>?>(null, night, index) {
        if (!night) { value = null; return@produceState }
        val f = OpenDoc.renderFile ?: return@produceState
        value = withContext(Dispatchers.IO) { runCatching { com.docuflow.pdf.pdf.PageImages.rects(f, index) }.getOrNull() } ?: emptyList()
    }
    Box(modifier.aspectRatio(pw / ph).shadow(2.dp).background(if (night) Color.Black else Color.White)) {
        bmp?.let {
            if (!night) Image(it.asImageBitmap(), null, Modifier.fillMaxSize())
            else {
                val img = remember(it) { it.asImageBitmap() }
                val rects = pictures.orEmpty()
                // A scanned page or a photo is one big picture: just dim it instead of inverting.
                val scan = rects.any { r -> r.width() * r.height() > .6f }
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val dst = IntSize(size.width.toInt(), size.height.toInt())
                    if (scan) drawImage(img, dstSize = dst, colorFilter = ColorFilter.colorMatrix(dim))
                    else {
                        drawImage(img, dstSize = dst, colorFilter = ColorFilter.colorMatrix(invert))
                        rects.forEach { r ->
                            // Round outwards so no inverted hairline is left around a picture.
                            fun lo(v: Float, n: Int) = kotlin.math.floor(v * n).toInt().coerceIn(0, n)
                            fun hi(v: Float, n: Int) = kotlin.math.ceil(v * n).toInt().coerceIn(0, n)
                            val sx = lo(r.left, img.width); val sy = lo(r.top, img.height)
                            val sw = hi(r.right, img.width) - sx; val sh = hi(r.bottom, img.height) - sy
                            val dx = lo(r.left, dst.width); val dy = lo(r.top, dst.height)
                            if (sw > 0 && sh > 0) drawImage(img, srcOffset = IntOffset(sx, sy), srcSize = IntSize(sw, sh),
                                dstOffset = IntOffset(dx, dy),
                                dstSize = IntSize(hi(r.right, dst.width) - dx, hi(r.bottom, dst.height) - dy),
                                colorFilter = ColorFilter.colorMatrix(dim))
                        }
                    }
                }
            }
        } ?: CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), strokeWidth = 2.dp)
    }
}

// ======================================================================= reflow

@Composable
private fun ReflowView(texts: List<String>?, night: Boolean, onTap: () -> Unit) {
    var font by remember { mutableFloatStateOf(17f) }
    val fg = if (night) Color(0xFFDDDDDD) else Color(0xFF222222)
    val bg = if (night) Color(0xFF111111) else Color(0xFFFBF8F1)
    if (texts == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    Box(Modifier.fillMaxSize().background(bg)) {
        if (texts.all { it.isBlank() }) EmptyState(Icons.Default.TextFields, t("No text layer", "Metin katmanı yok"),
            t("This PDF contains only images (e.g. a scan).", "Bu PDF yalnızca görüntü içeriyor (ör. tarama)."))
        else SelectionContainer {
            LazyColumn(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onDoubleTap = { onTap() }) },
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 80.dp, bottom = 140.dp)) {
                items(texts.size) { i ->
                    Text(t("Page ", "Sayfa ") + (i + 1), color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                    Text(texts[i].replace(Regex("(?<![.!?:])\\n(?=\\S)"), " "), color = fg, fontSize = font.sp, lineHeight = (font * 1.5f).sp)
                }
            }
        }
        Row(Modifier.align(Alignment.TopEnd).padding(top = 76.dp, end = 8.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = .9f))) {
            IconButton(onClick = { font = (font - 2).coerceAtLeast(11f) }) { Icon(Icons.Default.TextDecrease, null) }
            IconButton(onClick = { font = (font + 2).coerceAtMost(34f) }) { Icon(Icons.Default.TextIncrease, null) }
        }
    }
}

// ======================================================================= search

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchSheet(texts: List<String>?, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var q by remember { mutableStateOf("") }
    val results = remember(q, texts) {
        if (q.length < 2 || texts == null) emptyList()
        else texts.flatMapIndexed { page, s ->
            Regex(Regex.escape(q), RegexOption.IGNORE_CASE).findAll(s).take(20).map { m ->
                val a = (m.range.first - 40).coerceAtLeast(0); val b = (m.range.last + 40).coerceAtMost(s.length - 1)
                Triple(page, s.substring(a, b + 1).replace('\n', ' '), m.range.first - a)
            }.toList()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).fillMaxHeight(0.8f)) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
                placeholder = { Text(t("Search in document", "Belgede ara")) })
            when {
                texts == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                q.length >= 2 -> Text(t("${results.size} results", "${results.size} sonuç"), Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn {
                items(results) { (page, snippet, at) ->
                    Column(Modifier.fillMaxWidth().clickable { onGo(page) }.padding(vertical = 10.dp)) {
                        Text(t("Page ", "Sayfa ") + (page + 1), color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                        Text(androidx.compose.ui.text.buildAnnotatedString {
                            append(snippet.substring(0, at.coerceIn(0, snippet.length)))
                            pushStyle(androidx.compose.ui.text.SpanStyle(background = Color(0x66FFD54F), fontWeight = FontWeight.Bold))
                            append(snippet.substring(at.coerceIn(0, snippet.length), (at + q.length).coerceAtMost(snippet.length)))
                            pop()
                            append(snippet.substring((at + q.length).coerceAtMost(snippet.length)))
                        }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

// ======================================================================= outline

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OutlineSheet(file: File, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    val items by produceState<List<Triple<String, Int, Int>>?>(null, file) {
        value = withContext(Dispatchers.IO) { runCatching { Outline.read(file) }.getOrDefault(emptyList()) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(t("Table of contents", "İçindekiler"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
        when {
            items == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
            items!!.isEmpty() -> Text(t("This document has no table of contents.", "Bu belgenin içindekiler tablosu yok."), Modifier.padding(20.dp))
            else -> LazyColumn(Modifier.padding(bottom = 24.dp)) {
                items(items!!) { (title, page, level) ->
                    Row(Modifier.fillMaxWidth().clickable { if (page >= 0) onGo(page) }.padding(start = (20 + level * 16).dp, end = 20.dp, top = 12.dp, bottom = 12.dp)) {
                        Text(title, Modifier.weight(1f), fontWeight = if (level == 0) FontWeight.SemiBold else FontWeight.Normal)
                        if (page >= 0) Text("${page + 1}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ======================================================================= read aloud

@Composable
private fun ReadAloudBar(texts: List<String>, startPage: Int, modifier: Modifier, onPage: (Int) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var page by remember { mutableIntStateOf(startPage) }
    var playing by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var rate by remember { mutableFloatStateOf(1f) }
    val tts = remember {
        var ref: TextToSpeech? = null
        ref = TextToSpeech(ctx) { status -> if (status == TextToSpeech.SUCCESS) { ref?.language = Locale.getDefault(); ready = true } }
        ref
    }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }

    fun speak(p: Int) {
        val text = texts.getOrNull(p) ?: return
        page = p; onPage(p)
        tts.setSpeechRate(rate)
        // TTS engines limit input length, so split the page into chunks.
        val chunks = text.replace('\n', ' ').chunked(TextToSpeech.getMaxSpeechInputLength() - 100).ifEmpty { listOf(" ") }
        chunks.forEachIndexed { i, c ->
            tts.speak(c, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (i == chunks.lastIndex) "page_$p" else "c_${p}_$i")
        }
        playing = true
    }

    DisposableEffect(tts) {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            @Deprecated("Deprecated in Java") override fun onError(id: String?) {}
            override fun onDone(id: String?) {
                if (id?.startsWith("page_") == true) mainHandler.post {
                    val next = page + 1
                    if (playing && next < texts.size) speak(next) else playing = false
                }
            }
        })
        onDispose { tts.stop(); tts.shutdown() }
    }
    LaunchedEffect(ready) { if (ready) speak(startPage) }

    Surface(modifier.fillMaxWidth(), shadowElevation = 8.dp, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
        Column(Modifier.navigationBarsPadding().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.RecordVoiceOver, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(if (!ready) t("Preparing voice…", "Ses hazırlanıyor…") else t("Reading page ", "Okunan sayfa ") + (page + 1), Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, null) }
            }
            if (texts.getOrNull(page).isNullOrBlank()) Text(t("This page has no readable text.", "Bu sayfada okunabilir metin yok."), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (page > 0) speak(page - 1) }) { Icon(Icons.Default.SkipPrevious, null) }
                FilledIconButton(onClick = { if (playing) { playing = false; tts.stop() } else speak(page) }, Modifier.size(52.dp)) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null)
                }
                IconButton(onClick = { if (page + 1 < texts.size) speak(page + 1) }) { Icon(Icons.Default.SkipNext, null) }
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = {
                    rate = when (rate) { 1f -> 1.25f; 1.25f -> 1.5f; 1.5f -> 2f; 2f -> 0.75f; else -> 1f }
                    if (playing) speak(page)
                }) { Text("${rate}x") }
            }
        }
    }
}
