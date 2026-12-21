package com.docuflow.pdf.ui.viewer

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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docuflow.pdf.ai.AiAction
import com.docuflow.pdf.ai.AiClient
import com.docuflow.pdf.ai.AiException
import com.docuflow.pdf.ai.AiProvider
import com.docuflow.pdf.ai.OfflineAi
import com.docuflow.pdf.ai.SegmentTranslator
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.data.Prefs
import com.docuflow.pdf.office.DocRenderer
import com.docuflow.pdf.office.OfficeParser
import com.docuflow.pdf.pdf.PageRenderer
import com.docuflow.pdf.pdf.PdfTranslate
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.FilesState
import com.docuflow.pdf.ui.ai.aiIcon
import com.docuflow.pdf.ui.ai.aiLanguages
import com.docuflow.pdf.ui.ai.documentText
import com.docuflow.pdf.util.FileUtils
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** One answer in the panel. Results stay while the document is open. */
class PanelResult(val action: AiAction, val text: String, val note: String?)

/** What the panel keeps between openings (it is closed and opened often while reading). */
class AiPanelState {
    val results = mutableStateListOf<PanelResult>()
    var text by mutableStateOf<String?>(null)
    var lang by mutableStateOf(if (Locale.getDefault().language == "tr") "English" else "Turkish")
}

private val panelActions = listOf(AiAction.SUMMARIZE, AiAction.KEY_POINTS, AiAction.OUTLINE, AiAction.MIND_MAP, AiAction.SENSITIVE)

/** "(p. 3)", "(s. 3)", "[Page 3]", "page 3", "sayfa 3": a page the answer refers to. */
private val pageRef = Regex("(?i)(?:\\(|\\[)?\\b(?:p\\.|pp\\.|s\\.|page|pages|sayfa|sf\\.)\\s?(\\d{1,4})(?:\\s?[-–]\\s?\\d{1,4})?\\b(?:\\)|])?")

/**
 * The AI assistant beside the open PDF: summary, key points, outline, mind map and questions appear here
 * while the document stays on screen, and page references in the answers jump to the page.
 * "Translate" writes the translation over the PDF itself and shows it in the reader.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiPanel(
    state: AiPanelState, file: File, pageCount: Int, modifier: Modifier,
    onGoTo: (Int) -> Unit, onTranslated: (File, String) -> Unit, onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf<AiAction?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var question by remember { mutableStateOf("") }
    var langMenu by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val cloud = remember(Prefs.revision.value) { Prefs.cloudAi }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) { onDispose { tts?.shutdown() } }
    val src = OpenDoc.renderFile ?: file
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    // A new answer: scroll down to it (it is the first result, below the controls).
    var seen by remember { mutableIntStateOf(state.results.size) }
    LaunchedEffect(state.results.size) {
        if (state.results.size > seen) list.animateScrollToItem(if (error != null) 6 else 5)
        seen = state.results.size
    }

    LaunchedEffect(src) {
        if (state.text == null) state.text = runCatching { withContext(Dispatchers.IO) { documentText(src, null) } }.getOrDefault("")
    }

    fun run(a: AiAction) {
        val tx = state.text ?: return
        error = null; running = a
        scope.launch {
            try {
                if (cloud != null) {
                    try {
                        val r = AiClient.run(a, tx, state.lang, question, citePages = true)
                        state.results.add(0, PanelResult(a, r.text, if (r.truncated) t("Only the first part of this long document was used.", "Bu uzun belgenin yalnızca ilk kısmı kullanıldı.") else null))
                    } catch (e: AiException) {
                        if (!e.transient || a !in OfflineAi.supported) throw e
                        val r = withContext(Dispatchers.Default) { OfflineAi.run(a, tx, state.lang, question) }
                        state.results.add(0, PanelResult(a, r, "${e.message} " + t("Basic on-device result.", "Cihaz üzerindeki temel sonuç.")))
                    }
                } else {
                    val r = withContext(Dispatchers.Default) { withPageNumbers(OfflineAi.run(a, tx, state.lang, question), tx) }
                    state.results.add(0, PanelResult(a, r, t("Basic on-device result. Add a free Gemini key in Settings for better answers.", "Cihaz üzerinde temel sonuç. Daha iyi yanıtlar için Ayarlar'a ücretsiz Gemini anahtarı ekleyin.")))
                }
                if (a == AiAction.ASK) question = ""
            } catch (e: Exception) { error = e.message ?: e.javaClass.simpleName } finally { running = null }
        }
    }

    fun translate() {
        error = null; running = AiAction.TRANSLATE; progress = 0 to 0
        val lang = state.lang
        scope.launch {
            try {
                val blocks = withContext(Dispatchers.IO) { PDDocument.load(src).use { PdfTranslate.blocks(it) } }
                if (blocks.isEmpty()) throw AiException(t("No text was found on the pages. For a scanned PDF, run text recognition (OCR) first.",
                    "Sayfalarda metin bulunamadı. Taranmış bir PDF için önce metin tanıma (OCR) yapın."))
                progress = 0 to blocks.size
                val res = withContext(Dispatchers.IO) { SegmentTranslator.translate(blocks.map { it.text }, lang) { d, n -> progress = d to n } }
                if (lang in PdfTranslate.onPageLanguages) {
                    val label = aiLanguages.firstOrNull { it.second == lang }?.first ?: lang
                    val out = FileRepository.newOutput(ctx, "${file.nameWithoutExtension}_$label", "pdf")
                    withContext(Dispatchers.IO) {
                        PageRenderer.open(src).use { r -> PdfTranslate.write(src, out, null, blocks, res.texts) { pi, w -> r.render(pi, w) } }
                    }
                    FilesState.files.add(0, DocFile(out))
                    res.note?.let { FileUtils.toast(ctx, it) }
                    onTranslated(out, label)
                } else {
                    // The bundled font can't write this alphabet on the page: give the translation as text.
                    val text = blocks.indices.groupBy { blocks[it].page }.entries.joinToString("\n\n") { (p, idx) ->
                        "[" + t("Page", "Sayfa") + " ${p + 1}]\n" + idx.joinToString("\n") { res.texts[it] }
                    }
                    state.results.add(0, PanelResult(AiAction.TRANSLATE, text, t("This alphabet can't be written on the PDF page yet, so the translation is shown here.",
                        "Bu alfabe henüz PDF sayfasına yazılamıyor; çeviri burada gösteriliyor.")))
                }
            } catch (e: Exception) { error = e.message ?: e.javaClass.simpleName } finally { running = null; progress = null }
        }
    }

    Surface(modifier, tonalElevation = 2.dp, shadowElevation = 12.dp) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, null, tint = Color(0xFF7C4DFF))
                Spacer(Modifier.width(8.dp))
                Text(t("AI assistant", "AI asistan"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, t("Close", "Kapat")) }
            }
            LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(when {
                        state.text == null -> t("Reading the document…", "Belge okunuyor…")
                        state.text.isNullOrBlank() -> t("No readable text in this document.", "Bu belgede okunabilir metin yok.")
                        cloud == AiProvider.GEMINI -> t("Google Gemini (free key). Avoid confidential documents.", "Google Gemini (ücretsiz anahtar). Gizli belgelerde kullanmayın.")
                        cloud == AiProvider.CLAUDE -> "Claude"
                        else -> t("On-device AI (basic). Add a free Gemini key in Settings for better results.", "Cihaz üzerinde AI (temel). Daha iyi sonuç için Ayarlar'a ücretsiz Gemini anahtarı ekleyin.")
                    }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item {
                    val ready = !state.text.isNullOrBlank() && running == null
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        panelActions.forEach { a ->
                            AssistChip(onClick = { run(a) }, enabled = ready && (cloud != null || a in OfflineAi.supported), label = { Text(a.label, fontSize = 13.sp) },
                                leadingIcon = { if (running == a) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(aiIcon(a), null, Modifier.size(18.dp)) })
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Translate, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                                Text(t("Translate the PDF", "PDF'i çevir"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Box {
                                    TextButton(onClick = { langMenu = true }, enabled = running == null) {
                                        Text(aiLanguages.firstOrNull { it.second == state.lang }?.first ?: state.lang); Icon(Icons.Default.ArrowDropDown, null)
                                    }
                                    DropdownMenu(langMenu, { langMenu = false }) {
                                        aiLanguages.forEach { (label, en) -> DropdownMenuItem(text = { Text(label) }, onClick = { state.lang = en; langMenu = false }) }
                                    }
                                }
                            }
                            Text(t("The translation is written on the pages, keeping pictures and layout. It is saved as a new PDF; the original is not changed.",
                                "Çeviri, resimler ve düzen korunarak sayfaların üzerine yazılır. Yeni bir PDF olarak kaydedilir; orijinal değişmez."), fontSize = 12.sp)
                            Spacer(Modifier.height(8.dp))
                            val p = progress
                            if (running == AiAction.TRANSLATE && p != null) {
                                if (p.second > 0) LinearProgressIndicator(progress = { p.first / p.second.toFloat() }, Modifier.fillMaxWidth())
                                else LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text(if (p.second > 0) "${p.first} / ${p.second} " + t("paragraphs", "paragraf") else t("Finding the text on the pages…", "Sayfalardaki metin bulunuyor…"),
                                    fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                if (cloud == null) Text(t("On the phone, the first use of a language downloads its model (about 30 MB) once.",
                                    "Telefonda bir dil ilk kez kullanılırken modeli (yaklaşık 30 MB) bir kez indirilir."), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else Button(onClick = { translate() }, enabled = running == null && pageCount > 0, modifier = Modifier.fillMaxWidth()) {
                                Text(t("Translate on the PDF", "PDF üzerinde çevir"))
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(question, { question = it }, Modifier.fillMaxWidth(), placeholder = { Text(t("Ask about this document", "Bu belge hakkında sorun")) },
                        trailingIcon = {
                            IconButton(onClick = { run(AiAction.ASK) }, enabled = !state.text.isNullOrBlank() && running == null && question.isNotBlank()) {
                                if (running == AiAction.ASK) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.AutoMirrored.Filled.Send, null)
                            }
                        })
                }
                error?.let { e -> item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) { Text(e, Modifier.padding(12.dp), fontSize = 13.sp) }
                } }
                items(state.results) { r ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF7C4DFF).copy(alpha = .14f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                    Text(r.action.label, color = Color(0xFF7C4DFF), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = {
                                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("AI", r.text))
                                    FileUtils.toast(ctx, t("Copied", "Kopyalandı"))
                                }, Modifier.size(36.dp)) { Icon(Icons.Default.ContentCopy, t("Copy", "Kopyala"), Modifier.size(18.dp)) }
                                IconButton(onClick = {
                                    val old = tts
                                    if (old != null && old.isSpeaking) old.stop()
                                    else { old?.shutdown(); tts = TextToSpeech(ctx) { st -> if (st == TextToSpeech.SUCCESS) tts?.speak(r.text.replace(pageRef, "").take(3900), TextToSpeech.QUEUE_FLUSH, null, "ai") } }
                                }, Modifier.size(36.dp)) { Icon(Icons.Default.VolumeUp, t("Read aloud", "Sesli oku"), Modifier.size(18.dp)) }
                                IconButton(onClick = {
                                    scope.launch {
                                        val out = FileRepository.newOutput(ctx, file.nameWithoutExtension + "_" + r.action.name.lowercase(), "pdf")
                                        withContext(Dispatchers.IO) { DocRenderer.toPdf(OfficeParser.parseText(r.action.label, r.text), out) }
                                        FilesState.files.add(0, DocFile(out))
                                        FileUtils.share(ctx, listOf(out))
                                    }
                                }, Modifier.size(36.dp)) { Icon(Icons.Default.Share, t("Share", "Paylaş"), Modifier.size(18.dp)) }
                            }
                            r.note?.let { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            SelectionContainer { Text(withPageLinks(r.text, pageCount, onGoTo), lineHeight = 20.sp, fontSize = 14.sp) }
                        }
                    }
                }
            }
        }
    }
}

/** On-device answers quote sentences from the document: add the page each one comes from, like the online answers do. */
private fun withPageNumbers(answer: String, doc: String): String {
    val pages = Regex("\\[Page (\\d+)]\\n").split(doc).drop(1).map { it.replace(Regex("\\s+"), " ") }
    if (pages.size < 2) return answer
    return answer.lines().joinToString("\n") { line ->
        val core = line.trimStart('-', '•', '*', ' ').trim()
        val probe = core.replace(Regex("\\s+"), " ").take(40)
        val page = if (probe.length >= 15) pages.indexOfFirst { it.contains(probe) } else -1
        if (page >= 0 && !pageRef.containsMatchIn(line)) "$line (p. ${page + 1})" else line
    }
}

/** Page references become links that jump to that page in the reader. */
private fun withPageLinks(text: String, pageCount: Int, onGoTo: (Int) -> Unit): AnnotatedString = buildAnnotatedString {
    var last = 0
    for (m in pageRef.findAll(text)) {
        val page = m.groupValues[1].toIntOrNull() ?: continue
        if (page !in 1..pageCount) continue
        append(text, last, m.range.first)
        withLink(LinkAnnotation.Clickable("p$page", TextLinkStyles(SpanStyle(color = Color(0xFF7C4DFF), fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline))) { onGoTo(page - 1) }) {
            append(m.value)
        }
        last = m.range.last + 1
    }
    append(text, last, text.length)
}
