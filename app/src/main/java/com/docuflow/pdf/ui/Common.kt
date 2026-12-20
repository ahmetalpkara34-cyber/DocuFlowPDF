package com.docuflow.pdf.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.DocType
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.theme.typeColor
import com.docuflow.pdf.ui.theme.typeLabel
import com.docuflow.pdf.util.FileUtils
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimpleTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
        actions = actions
    )
}

@Composable
fun TypeBadge(type: DocType, size: Int = 44) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(typeColor(type).copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) {
        Text(typeLabel(type), color = typeColor(type), fontWeight = FontWeight.Bold, fontSize = (size / 3.6).sp)
    }
}

@Composable
fun BusyDialog(message: String) {
    Dialog(onDismissRequest = {}) {
        Card(shape = RoundedCornerShape(16.dp)) {
            Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(28.dp))
                Spacer(Modifier.width(16.dp)); Text(message)
            }
        }
    }
}

@Composable
private fun Dialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) =
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismissRequest, content = content)

@Composable
fun PasswordDialog(title: String, wrong: Boolean, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Lock, null) },
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(pw, { pw = it }, label = { Text(t("Password", "Şifre")) }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), isError = wrong)
                if (wrong) Text(t("Wrong password", "Yanlış şifre"), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onOk(pw) }, enabled = pw.isNotEmpty()) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "İptal")) } }
    )
}

@Composable
fun TextInputDialog(title: String, initial: String, label: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(v, { v = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onOk(v.trim()) }, enabled = v.isNotBlank()) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "İptal")) } }
    )
}

/** Shows the outcome of a tool with Open / Share actions. */
@Composable
fun ResultCard(files: List<File>, onOpen: (File) -> Unit) {
    val ctx = LocalContext.current
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f))) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF1E8E4E))
                Spacer(Modifier.width(8.dp))
                Text(t("Done! Saved to Documents/DocuFlow", "Tamamlandı! Belgeler/DocuFlow klasörüne kaydedildi"), fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            files.take(30).forEach { f ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(f) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TypeBadge(DocType.of(f.name), 34)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(FileUtils.humanSize(f.length()), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { FileUtils.share(ctx, listOf(f)) }) { Icon(Icons.Default.Share, null) }
                }
            }
            if (files.size > 30) Text("+${files.size - 30}")
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = { onOpen(files.first()) }) { Text(t("Open", "Aç")) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { FileUtils.share(ctx, files) }) { Text(t("Share all", "Tümünü paylaş")) }
            }
        }
    }
}

/** Picker that lists device documents of the given types, plus a "Browse" button for the system picker. */
@Composable
fun FilePickerDialog(
    title: String,
    types: Set<DocType>,
    multiple: Boolean,
    onDismiss: () -> Unit,
    onPicked: (List<File>) -> Unit
) {
    val ctx = LocalContext.current
    val all = FilesState.files
    val list = remember(all.size, types) { all.filter { it.type in types }.sortedByDescending { it.modified } }
    val selected = remember { mutableStateListOf<String>() }
    var query by remember { mutableStateOf("") }
    val mimes = types.flatMap { mimeTypesFor(it) }.toTypedArray().ifEmpty { arrayOf("*/*") }
    val single = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        u?.let { FileUtils.fileFromUri(ctx, it) }?.let { onPicked(listOf(it)) }
    }
    val multi = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { us: List<Uri> ->
        val fs = us.mapNotNull { FileUtils.fileFromUri(ctx, it) }; if (fs.isNotEmpty()) onPicked(fs)
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.85f), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text(t("Search", "Ara")) })
                Spacer(Modifier.height(8.dp))
                val shown = list.filter { query.isBlank() || it.name.contains(query, true) }
                if (shown.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(t("No files found. Use Browse.", "Dosya bulunamadı. Gözat'ı kullanın."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else LazyColumn(Modifier.weight(1f)) {
                    items(shown, key = { it.path }) { f ->
                        val idx = selected.indexOf(f.path)
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                            if (multiple) { if (idx >= 0) selected.remove(f.path) else selected.add(f.path) }
                            else onPicked(listOf(f.file))
                        }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            TypeBadge(f.type, 36); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(FileUtils.humanSize(f.size), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (multiple) {
                                if (idx >= 0) Box(Modifier.size(26.dp).clip(RoundedCornerShape(13.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                                    Text("${idx + 1}", color = Color.White, fontSize = 13.sp)
                                } else Icon(Icons.Default.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (multiple) multi.launch(mimes) else single.launch(mimes) }) {
                        Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(6.dp)); Text(t("Browse", "Gözat"))
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(t("Cancel", "İptal")) }
                    if (multiple) Button(onClick = { onPicked(selected.map { File(it) }) }, enabled = selected.isNotEmpty()) {
                        Text(t("Select", "Seç") + " (${selected.size})")
                    }
                }
            }
        }
    }
}

fun mimeTypesFor(t: DocType): List<String> = when (t) {
    DocType.PDF -> listOf("application/pdf")
    DocType.WORD -> listOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/msword")
    DocType.EXCEL -> listOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel", "text/csv", "text/comma-separated-values")
    DocType.PPT -> listOf("application/vnd.openxmlformats-officedocument.presentationml.presentation", "application/vnd.ms-powerpoint")
    DocType.TXT -> listOf("text/plain")
    DocType.IMAGE -> listOf("image/*")
    DocType.OTHER -> listOf("*/*")
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp))
}

@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String = "") {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle.isNotEmpty()) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Process-wide list of scanned documents. */
object FilesState {
    val files = mutableStateListOf<DocFile>()
    var loading by mutableStateOf(false)
    var loadedOnce by mutableStateOf(false)
}
