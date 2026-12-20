package com.docuflow.pdf.ui.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.docuflow.pdf.ai.AiAction
import com.docuflow.pdf.ai.AiClient
import com.docuflow.pdf.ai.AiException
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.DocType
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.data.Prefs
import com.docuflow.pdf.office.Block
import com.docuflow.pdf.office.DocRenderer
import com.docuflow.pdf.office.OfficeParser
import com.docuflow.pdf.pdf.PdfOps
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.*
import com.docuflow.pdf.ui.viewer.OpenDoc
import com.docuflow.pdf.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private data class AiResult(val action: AiAction, val text: String, val note: String?)

private val languages = listOf("Türkçe" to "Turkish", "English" to "English", "Deutsch" to "German", "Español" to "Spanish", "Français" to "French",
    "Italiano" to "Italian", "Português" to "Portuguese", "Русский" to "Russian", "العربية" to "Arabic", "中文" to "Chinese (Simplified)",
    "日本語" to "Japanese", "한국어" to "Korean", "हिन्दी" to "Hindi", "Nederlands" to "Dutch", "Polski" to "Polish", "Українська" to "Ukrainian")

/** Extracts plain text from any supported document. */
fun documentText(f: File, password: String?): String = when (DocType.of(f.name)) {
    DocType.PDF -> PdfOps.extractTextPages(f, password).mapIndexed { i, s -> "[Page ${i + 1}]\n$s" }.joinToString("\n\n")
    else -> OfficeParser.parse(f).blocks.joinToString("\n") { blockText(it) }
}

private fun blockText(b: Block): String = when (b) {
    is Block.Para -> b.runs.joinToString("") { it.text }
    is Block.Table -> (b.title?.let { "[$it]\n" } ?: "") + b.rows.joinToString("\n") { it.joinToString(" | ") }
    is Block.Slide -> "[Slide ${b.number}]\n" + b.blocks.joinToString("\n") { blockText(it) }
    else -> ""
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiScreen(nav: NavController, path: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf(if (path.isNotEmpty()) File(path) else null) }
    var text by remember { mutableStateOf<String?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf<AiAction?>(null) }
    val results = remember { mutableStateListOf<AiResult>() }
    var error by remember { mutableStateOf<String?>(null) }
    var lang by remember { mutableStateOf(if (Locale.getDefault().language == "tr") "English" else "Turkish") }
    var langMenu by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("") }
    var picker by remember { mutableStateOf(path.isEmpty()) }
    val hasKey = remember(Prefs.revision.value) { Prefs.apiKey.isNotBlank() }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) { onDispose { tts?.shutdown() } }

    LaunchedEffect(file) {
        val f = file ?: return@LaunchedEffect
        text = null; loadError = null
        val pw = if (OpenDoc.path == f.absolutePath) OpenDoc.password else null
        runCatching { withContext(Dispatchers.IO) { documentText(f, pw) } }
            .onSuccess { text = it; if (it.isBlank()) loadError = t("No readable text in this document (it may be a scan).", "Bu belgede okunabilir metin yok (taranmış olabilir).") }
            .onFailure { loadError = it.message ?: "Error" }
    }

    fun run(a: AiAction) {
        val tx = text ?: return
        error = null; running = a
        scope.launch {
            try {
                val r = AiClient.run(a, tx, lang, question)
                results.add(0, AiResult(a, r.text, if (r.truncated) t("Note: the document is very long; only the first part was analysed.", "Not: belge çok uzun; yalnızca ilk kısmı incelendi.") else null))
                if (a == AiAction.ASK) question = ""
            } catch (e: AiException) { error = e.message } finally { running = null }
        }
    }

    Scaffold(topBar = { SimpleTopBar(t("AI Assistant", "AI Asistan"), { nav.popBackStack() }) }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!hasKey) item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(t("Connect the AI", "AI'yı bağlayın"), fontWeight = FontWeight.SemiBold)
                        Text(t("AI features use Claude. Add your API key from console.anthropic.com in Settings.",
                            "AI özellikleri Claude kullanır. console.anthropic.com adresinden aldığınız API anahtarını Ayarlar'a ekleyin."), fontSize = 13.sp)
                        TextButton(onClick = { nav.navigate(Routes.SETTINGS) }) { Text(t("Open Settings", "Ayarları aç")) }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val f = file
                        if (f != null) TypeBadge(DocType.of(f.name), 38) else Icon(Icons.Default.Description, null)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f?.name ?: t("No document selected", "Belge seçilmedi"), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text(when {
                                f == null -> ""
                                loadError != null -> loadError!!
                                text == null -> t("Reading document…", "Belge okunuyor…")
                                else -> "${text!!.length} " + t("characters", "karakter")
                            }, fontSize = 12.sp, color = if (loadError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { picker = true }) { Text(t("Change", "Değiştir")) }
                    }
                }
            }
            item {
                val enabled = text?.isNotBlank() == true && running == null && hasKey
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiAction.entries.filter { it != AiAction.ASK }.forEach { a ->
                        AssistChip(onClick = { run(a) }, enabled = enabled, label = { Text(a.label) },
                            leadingIcon = { if (running == a) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(icon(a), null, Modifier.size(18.dp)) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Translate to:", "Çeviri dili:"), fontSize = 13.sp)
                    Box {
                        TextButton(onClick = { langMenu = true }) { Text(languages.firstOrNull { it.second == lang }?.first ?: lang); Icon(Icons.Default.ArrowDropDown, null) }
                        DropdownMenu(langMenu, { langMenu = false }) {
                            languages.forEach { (label, en) -> DropdownMenuItem(text = { Text(label) }, onClick = { lang = en; langMenu = false }) }
                        }
                    }
                }
                OutlinedTextField(question, { question = it }, Modifier.fillMaxWidth(), placeholder = { Text(t("Ask anything about this document", "Bu belge hakkında bir şey sorun")) },
                    trailingIcon = {
                        IconButton(onClick = { run(AiAction.ASK) }, enabled = enabled && question.isNotBlank()) {
                            if (running == AiAction.ASK) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.AutoMirrored.Filled.Send, null)
                        }
                    })
            }
            error?.let { e -> item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) { Text(e, Modifier.padding(14.dp)) }
            } }
            items(results) { r ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF7C4DFF).copy(alpha = .14f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                Text(r.action.label, color = Color(0xFF7C4DFF), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = {
                                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("AI", r.text))
                                FileUtils.toast(ctx, t("Copied", "Kopyalandı"))
                            }) { Icon(Icons.Default.ContentCopy, null) }
                            IconButton(onClick = {
                                val t0 = tts
                                if (t0 != null && t0.isSpeaking) t0.stop()
                                else tts = TextToSpeech(ctx) { st -> if (st == TextToSpeech.SUCCESS) tts?.speak(r.text.take(3900), TextToSpeech.QUEUE_FLUSH, null, "ai") }
                                    .also { if (t0 != null) { t0.shutdown() } }
                            }) { Icon(Icons.Default.VolumeUp, null) }
                            IconButton(onClick = {
                                scope.launch {
                                    val out = FileRepository.newOutput(ctx, (file?.nameWithoutExtension ?: "AI") + "_" + r.action.name.lowercase(), "pdf")
                                    withContext(Dispatchers.IO) { DocRenderer.toPdf(OfficeParser.parseText(r.action.label, r.text), out) }
                                    FilesState.files.add(0, DocFile(out))
                                    FileUtils.toast(ctx, t("Saved: ", "Kaydedildi: ") + out.name)
                                    FileUtils.share(ctx, listOf(out))
                                }
                            }) { Icon(Icons.Default.Share, null) }
                        }
                        r.note?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        SelectionContainer { Text(r.text, lineHeight = 21.sp) }
                    }
                }
            }
        }
    }
    if (picker) FilePickerDialog(t("Choose a document", "Belge seçin"), setOf(DocType.PDF, DocType.WORD, DocType.EXCEL, DocType.PPT, DocType.TXT), false,
        { picker = false; if (file == null) nav.popBackStack() }) { picker = false; file = it.first(); results.clear() }
}

private fun icon(a: AiAction) = when (a) {
    AiAction.SUMMARIZE -> Icons.Default.Summarize
    AiAction.KEY_POINTS -> Icons.Default.FormatListBulleted
    AiAction.MIND_MAP -> Icons.Default.AccountTree
    AiAction.TRANSLATE -> Icons.Default.Translate
    AiAction.OUTLINE -> Icons.Default.Toc
    AiAction.REWRITE -> Icons.Default.Autorenew
    AiAction.REFINE -> Icons.Default.AutoFixHigh
    AiAction.EXPAND -> Icons.Default.UnfoldMore
    AiAction.SHORTEN -> Icons.Default.UnfoldLess
    AiAction.GRAMMAR -> Icons.Default.Spellcheck
    AiAction.SENSITIVE -> Icons.Default.Shield
    AiAction.ASK -> Icons.Default.QuestionAnswer
}
