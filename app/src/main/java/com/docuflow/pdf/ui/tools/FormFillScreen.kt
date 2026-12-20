package com.docuflow.pdf.ui.tools

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.pdf.FormFieldInfo
import com.docuflow.pdf.pdf.PdfOps
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.*
import com.docuflow.pdf.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Lists the AcroForm fields of a PDF and lets the user fill them in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormFillScreen(nav: NavController, path: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File(path) }
    var fields by remember { mutableStateOf<List<FormFieldInfo>?>(null) }
    val values = remember { mutableStateMapOf<String, String>() }
    var flatten by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val f = withContext(Dispatchers.IO) { runCatching { PdfOps.formFields(file) }.getOrDefault(emptyList()) }
        f.forEach { values[it.name] = it.value }; fields = f
    }

    Scaffold(topBar = {
        SimpleTopBar(t("Fill form", "Form doldur"), { nav.popBackStack() }) {
            if (!fields.isNullOrEmpty()) Button(onClick = {
                scope.launch {
                    busy = true
                    val out = FileRepository.newOutput(ctx, file.nameWithoutExtension + "_filled", "pdf")
                    val r = withContext(Dispatchers.IO) { runCatching { PdfOps.fillForm(file, values.toMap(), flatten, out) } }
                    busy = false
                    r.onSuccess { FilesState.files.add(0, DocFile(out)); nav.popBackStack(); nav.openFile(out) }
                        .onFailure { FileUtils.toast(ctx, it.message ?: "Error") }
                }
            }, modifier = Modifier.padding(end = 8.dp)) { Text(t("Save", "Kaydet")) }
        }
    }) { pad ->
        val fs = fields
        when {
            fs == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            fs.isEmpty() -> Column(Modifier.padding(pad)) {
                EmptyState(Icons.Default.EditNote, t("No form fields", "Form alanı yok"),
                    t("This PDF has no fillable fields. Use “Edit → Add text” to write on it.", "Bu PDF'te doldurulabilir alan yok. Üzerine yazmak için “Düzenle → Metin ekle”yi kullanın."))
            }.also {
                LaunchedEffect(Unit) { }
            }
            else -> LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
                item { SwitchRow(t("Flatten (make fields non-editable)", "Düzleştir (alanları kilitle)"), flatten) { flatten = it } }
                items(fs, key = { it.name }) { f ->
                    val label = f.name.substringAfterLast('.')
                    when (f.kind) {
                        "check" -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(values[f.name] == "true", { values[f.name] = it.toString() }); Text(label)
                        }
                        "radio", "choice" -> {
                            var open by remember { mutableStateOf(false) }
                            ExposedDropdownMenuBox(open, { open = it }, Modifier.padding(vertical = 4.dp)) {
                                OutlinedTextField(values[f.name] ?: "", {}, readOnly = true, label = { Text(label) },
                                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
                                ExposedDropdownMenu(open, { open = false }) {
                                    f.options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { values[f.name] = o; open = false }) }
                                }
                            }
                        }
                        else -> OutlinedTextField(values[f.name] ?: "", { values[f.name] = it }, label = { Text(label) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                    }
                }
            }
        }
    }
    if (busy) BusyDialog(t("Saving…", "Kaydediliyor…"))
}
