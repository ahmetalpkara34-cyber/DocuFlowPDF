package com.docuflow.pdf.ui.home

import com.docuflow.pdf.ui.Motion
import androidx.compose.animation.AnimatedContent
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavController
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.DocType
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.data.Prefs
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.*
import com.docuflow.pdf.util.FileUtils
import kotlinx.coroutines.launch
import java.io.File

private enum class Tab { FILES, RECENT, FAVORITES, TOOLS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(Tab.FILES) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }
    var sort by remember { mutableIntStateOf(Prefs.sortMode) }
    var hasAccess by remember { mutableStateOf(FileRepository.hasAllFilesAccess()) }
    var fabMenu by remember { mutableStateOf(false) }

    fun reload() = scope.launch {
        FilesState.loading = true
        val list = FileRepository.scan(ctx)
        FilesState.files.clear(); FilesState.files.addAll(list)
        FilesState.loading = false; FilesState.loadedOnce = true
    }

    // Re-check permission and rescan when returning to the app (e.g. from the settings screen).
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                val now = FileRepository.hasAllFilesAccess()
                if (now != hasAccess || !FilesState.loadedOnce) { hasAccess = now; reload() }
            }
        }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }

    val legacyPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { reload() }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) legacyPerm.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        u?.let { FileUtils.fileFromUri(ctx, it) }?.let { nav.openFile(it) }
    }

    Scaffold(
        topBar = {
            if (searching) TopAppBar(
                title = {
                    TextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text(t("Search files", "Dosyalarda ara")) },
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                },
                navigationIcon = { IconButton(onClick = { searching = false; query = "" }) { Icon(Icons.Default.Close, null) } }
            ) else TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Description, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("DocuFlow PDF", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    IconButton(onClick = { searching = true; if (tab == Tab.TOOLS) tab = Tab.FILES }) { Icon(Icons.Default.Search, null) }
                    Box {
                        IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, null) }
                        DropdownMenu(sortMenu, { sortMenu = false }) {
                            listOf(t("Date (newest)", "Tarih (yeni)"), t("Name (A-Z)", "Ad (A-Z)"), t("Size (largest)", "Boyut (büyük)"), t("Date (oldest)", "Tarih (eski)"))
                                .forEachIndexed { i, s ->
                                    DropdownMenuItem(text = { Text(s) }, onClick = { sort = i; Prefs.sortMode = i; sortMenu = false },
                                        trailingIcon = { if (sort == i) Icon(Icons.Default.Check, null) })
                                }
                        }
                    }
                    IconButton(onClick = { nav.navigate(Routes.SETTINGS) }) { Icon(Icons.Outlined.Settings, null) }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                listOf(
                    Triple(Tab.FILES, Icons.Outlined.Folder, t("Files", "Dosyalar")),
                    Triple(Tab.RECENT, Icons.Outlined.History, t("Recent", "Son")),
                    Triple(Tab.FAVORITES, Icons.Outlined.StarOutline, t("Favorites", "Favoriler")),
                    Triple(Tab.TOOLS, Icons.Outlined.Apps, t("Tools", "Araçlar")),
                ).forEach { (tb, icon, label) ->
                    NavigationBarItem(selected = tab == tb, onClick = { tab = tb }, icon = { Icon(icon, null) }, label = { Text(label) })
                }
            }
        },
        floatingActionButton = {
            if (tab != Tab.TOOLS) Box {
                FloatingActionButton(onClick = { fabMenu = true }, containerColor = MaterialTheme.colorScheme.primary) { Icon(Icons.Default.Add, null, tint = Color.White) }
                DropdownMenu(fabMenu, { fabMenu = false }) {
                    DropdownMenuItem(text = { Text(t("Open a file", "Dosya aç")) }, leadingIcon = { Icon(Icons.Default.FolderOpen, null) },
                        onClick = { fabMenu = false; openDoc.launch(arrayOf("application/pdf", "application/vnd.openxmlformats-officedocument.*", "text/plain", "*/*")) })
                    DropdownMenuItem(text = { Text(t("Scan to PDF", "Tarayıp PDF yap")) }, leadingIcon = { Icon(Icons.Default.DocumentScanner, null) },
                        onClick = { fabMenu = false; nav.navigate(Routes.SCAN) })
                    DropdownMenuItem(text = { Text(t("Image to PDF", "Resimden PDF")) }, leadingIcon = { Icon(Icons.Default.Image, null) },
                        onClick = { fabMenu = false; nav.navigate(Routes.tool("img2pdf")) })
                    DropdownMenuItem(text = { Text(t("Create new PDF", "Yeni PDF oluştur")) }, leadingIcon = { Icon(Icons.Default.NoteAdd, null) },
                        onClick = { fabMenu = false; nav.navigate(Routes.tool("create")) })
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AnimatedContent(tab, transitionSpec = Motion.fadeThrough(), label = "tab") { shown -> when (shown) {
                Tab.FILES -> FilesTab(nav, query, sort, hasAccess, ::reload) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                        runCatching { ctx.startActivity(i) }.onFailure { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    } else legacyPerm.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
                Tab.RECENT -> RecentTab(nav, query)
                Tab.FAVORITES -> FavoritesTab(nav, query)
                Tab.TOOLS -> ToolsTab(nav)
            } }
        }
    }
}

private fun sorted(list: List<DocFile>, sort: Int): List<DocFile> = when (sort) {
    1 -> list.sortedBy { it.name.lowercase() }
    2 -> list.sortedByDescending { it.size }
    3 -> list.sortedBy { it.modified }
    else -> list.sortedByDescending { it.modified }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilesTab(nav: NavController, query: String, sort: Int, hasAccess: Boolean, reload: () -> Unit, askAccess: () -> Unit) {
    var filter by rememberSaveable { mutableStateOf<DocType?>(null) }
    val all = FilesState.files
    val counts = remember(all.size) { all.groupingBy { it.type }.eachCount() }
    val shown = remember(all.toList(), filter, query, sort) {
        sorted(all.filter { (filter == null || it.type == filter) && (query.isBlank() || it.name.contains(query, true)) }, sort)
    }
    var sheet by remember { mutableStateOf<DocFile?>(null) }

    Column(Modifier.fillMaxSize()) {
        if (!hasAccess) Card(
            Modifier.fillMaxWidth().padding(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.FolderSpecial, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(t("Allow file access", "Dosya erişimine izin ver"), fontWeight = FontWeight.SemiBold)
                    Text(t("Needed to find and show all documents on your device. Used for nothing else.",
                        "Cihazınızdaki tüm belgeleri bulup göstermek için gerekli. Başka hiçbir amaçla kullanılmaz."), fontSize = 13.sp)
                }
                Button(onClick = askAccess) { Text(t("Allow", "İzin ver")) }
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chips = listOf<Pair<DocType?, String>>(null to t("All", "Tümü"), DocType.PDF to "PDF", DocType.WORD to "Word",
                DocType.EXCEL to "Excel", DocType.PPT to "PPT", DocType.TXT to "TXT")
            items(chips) { (type, label) ->
                val n = if (type == null) all.size else counts[type] ?: 0
                FilterChip(selected = filter == type, onClick = { filter = type }, label = { Text("$label  $n") })
            }
        }
        PullToRefreshBox(isRefreshing = FilesState.loading, onRefresh = reload, modifier = Modifier.weight(1f)) {
            if (shown.isEmpty() && !FilesState.loading) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Box(Modifier.fillParentMaxSize()) {
                            EmptyState(Icons.Outlined.FindInPage, t("No documents found", "Belge bulunamadı"),
                                if (!hasAccess) t("Allow file access or open a file with +", "Dosya erişimine izin verin veya + ile dosya açın") else "")
                        }
                    }
                }
            } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                items(shown, key = { it.path }) { f -> FileRow(f, onClick = { nav.openFile(f.file) }, onMore = { sheet = f }) }
            }
        }
    }
    sheet?.let { FileActionsSheet(nav, it) { sheet = null } }
}

@Composable
fun FileRow(f: DocFile, subtitle: String? = null, onClick: () -> Unit, onMore: () -> Unit) {
    val fav = remember(Prefs.revision.value, f.path) { Prefs.isFavorite(f.path) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        TypeBadge(f.type)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(subtitle ?: "${FileUtils.humanSize(f.size)} · ${FileUtils.humanDate(f.modified)}",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        IconButton(onClick = { Prefs.toggleFavorite(f.path) }) {
            Icon(if (fav) Icons.Default.Star else Icons.Default.StarBorder, null,
                tint = if (fav) Color(0xFFF5B301) else MaterialTheme.colorScheme.outline)
        }
        IconButton(onClick = onMore) { Icon(Icons.Default.MoreVert, null) }
    }
}

@Composable
private fun RecentTab(nav: NavController, query: String) {
    val rev = Prefs.revision.value
    val list = remember(rev, query) {
        Prefs.recents().map { it to File(it.path) }.filter { it.second.exists() && (query.isBlank() || it.second.name.contains(query, true)) }
    }
    var sheet by remember { mutableStateOf<DocFile?>(null) }
    if (list.isEmpty()) EmptyState(Icons.Outlined.History, t("No recent files", "Son açılan dosya yok"), t("Files you open appear here", "Açtığınız dosyalar burada görünür"))
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("Recently opened", "Son açılanlar"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                TextButton(onClick = { Prefs.clearRecents() }) { Text(t("Clear", "Temizle")) }
            }
        }
        items(list, key = { it.first.path }) { (e, f) ->
            val d = DocFile(f)
            FileRow(d, subtitle = t("Opened ", "Açıldı ") + FileUtils.humanDate(e.time), onClick = { nav.openFile(f) }, onMore = { sheet = d })
        }
    }
    sheet?.let { FileActionsSheet(nav, it) { sheet = null } }
}

@Composable
private fun FavoritesTab(nav: NavController, query: String) {
    val rev = Prefs.revision.value
    val favs = remember(rev, query) { Prefs.favorites().map { File(it) }.filter { it.exists() && (query.isBlank() || it.name.contains(query, true)) }.sortedBy { it.name } }
    val bms = remember(rev, query) { Prefs.allBookmarkedFiles().map { File(it) }.filter { it.exists() && (query.isBlank() || it.name.contains(query, true)) } }
    var sheet by remember { mutableStateOf<DocFile?>(null) }
    if (favs.isEmpty() && bms.isEmpty()) EmptyState(Icons.Outlined.StarOutline, t("No favorites yet", "Henüz favori yok"),
        t("Tap the star on a file or bookmark pages while reading", "Bir dosyadaki yıldıza dokunun veya okurken sayfalara yer imi ekleyin"))
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        if (favs.isNotEmpty()) {
            item { SectionTitle(t("Favorite files", "Favori dosyalar")) }
            items(favs, key = { "f" + it.path }) { f -> val d = DocFile(f); FileRow(d, onClick = { nav.openFile(f) }, onMore = { sheet = d }) }
        }
        if (bms.isNotEmpty()) {
            item { SectionTitle(t("Bookmarks", "Yer imleri")) }
            bms.forEach { f ->
                val pages = Prefs.bookmarks(f.absolutePath)
                item(key = "b" + f.absolutePath) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TypeBadge(DocType.PDF, 36); Spacer(Modifier.width(12.dp))
                            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        }
                        LazyRow(Modifier.padding(start = 48.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(pages) { p ->
                                AssistChip(onClick = { nav.openFile(f, p) }, label = { Text(t("Page ", "Sayfa ") + (p + 1)) },
                                    leadingIcon = { Icon(Icons.Default.Bookmark, null, Modifier.size(16.dp)) })
                            }
                        }
                    }
                }
            }
        }
    }
    sheet?.let { FileActionsSheet(nav, it) { sheet = null } }
}

data class ToolDef(val id: String, val icon: ImageVector, val en: String, val tr: String, val color: Color)

val convertTools = listOf(
    ToolDef("img2pdf", Icons.Default.Image, "Image to PDF", "Resimden PDF", Color(0xFF8E44AD)),
    ToolDef("scan", Icons.Default.DocumentScanner, "Scan to PDF", "Tarayıp PDF", Color(0xFF16A085)),
    ToolDef("pdf2img", Icons.Default.PhotoLibrary, "PDF to Image", "PDF'den resme", Color(0xFFD35400)),
    ToolDef("word2pdf", Icons.Default.Description, "Word to PDF", "Word'den PDF", Color(0xFF2B6CD9)),
    ToolDef("pdf2word", Icons.Default.TextSnippet, "PDF to Word", "PDF'den Word'e", Color(0xFF2B6CD9)),
    ToolDef("excel2pdf", Icons.Default.TableChart, "Excel to PDF", "Excel'den PDF", Color(0xFF1E8E4E)),
    ToolDef("ppt2pdf", Icons.Default.Slideshow, "PPT to PDF", "PPT'den PDF", Color(0xFFE26A1B)),
    ToolDef("txt2pdf", Icons.Default.Notes, "Text to PDF", "Metinden PDF", Color(0xFF6B7280)),
    ToolDef("ocr", Icons.Default.TextFields, "OCR: scan to text", "OCR: metin tanıma", Color(0xFF00695C)),
)
val editTools = listOf(
    ToolDef("edit", Icons.Default.Edit, "Edit & annotate", "Düzenle & not al", Color(0xFFE5383B)),
    ToolDef("sign", Icons.Default.Draw, "Sign PDF", "PDF imzala", Color(0xFF3A6EA5)),
    ToolDef("dsign", Icons.Default.VerifiedUser, "Digital signature", "Dijital imza", Color(0xFF1B5E20)),
    ToolDef("form", Icons.Default.EditNote, "Fill form", "Form doldur", Color(0xFF00897B)),
    ToolDef("organize", Icons.Default.ViewModule, "Organize pages", "Sayfaları düzenle", Color(0xFF6D4C41)),
    ToolDef("insert", Icons.Default.PostAdd, "Insert pages", "Sayfa ekle", Color(0xFF5E35B1)),
    ToolDef("create", Icons.Default.NoteAdd, "Create PDF", "PDF oluştur", Color(0xFFC2185B)),
    ToolDef("compress", Icons.Default.Compress, "Compress PDF", "PDF sıkıştır", Color(0xFFF39C12)),
)
val manageTools = listOf(
    ToolDef("merge", Icons.Default.MergeType, "Merge PDF", "PDF birleştir", Color(0xFF1565C0)),
    ToolDef("split", Icons.Default.CallSplit, "Split PDF", "PDF böl", Color(0xFF00838F)),
    ToolDef("protect", Icons.Default.Lock, "Protect PDF", "PDF şifrele", Color(0xFF455A64)),
    ToolDef("unlock", Icons.Default.LockOpen, "Remove password", "Şifreyi kaldır", Color(0xFF607D8B)),
)
val aiTools = listOf(
    ToolDef("ai", Icons.Default.AutoAwesome, "AI Assistant", "AI Asistan", Color(0xFF7C4DFF)),
    ToolDef("ai_translate", Icons.Default.Translate, "Translate PDF", "PDF çevir", Color(0xFF7C4DFF)),
    ToolDef("readaloud", Icons.Default.RecordVoiceOver, "Read aloud", "Sesli oku", Color(0xFF7C4DFF)),
)

@Composable
private fun ToolsTab(nav: NavController) {
    LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp)) {
        fun section(title: String, tools: List<ToolDef>) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp))
            }
            items(tools, key = { it.id }) { tool ->
                Column(
                    Modifier.padding(4.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
                        .clickable { nav.navigate(if (tool.id == "scan") Routes.SCAN else Routes.tool(tool.id)) }.padding(vertical = 14.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(tool.color.copy(alpha = .13f)), contentAlignment = Alignment.Center) {
                        Icon(tool.icon, null, tint = tool.color)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(t(tool.en, tool.tr), fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 15.sp)
                }
            }
        }
        section(t("Convert", "Dönüştür"), convertTools)
        section(t("Edit", "Düzenle"), editTools)
        section(t("Manage", "Yönet"), manageTools)
        section(t("AI tools", "AI araçları"), aiTools)
    }
}
