package com.docuflow.pdf.ui.home

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.data.Prefs
import com.docuflow.pdf.data.ScrollMode
import com.docuflow.pdf.data.ThemeMode
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.SectionTitle
import com.docuflow.pdf.ui.SimpleTopBar
import com.docuflow.pdf.ui.tools.Chips
import com.docuflow.pdf.ui.tools.SwitchRow
import com.docuflow.pdf.util.FileUtils

@Composable
fun SettingsScreen(nav: NavController) {
    val ctx = LocalContext.current
    var key by remember { mutableStateOf(Prefs.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var scroll by remember { mutableStateOf(Prefs.scrollMode) }
    var screenOn by remember { mutableStateOf(Prefs.keepScreenOn) }
    var night by remember { mutableStateOf(Prefs.nightReading) }

    Scaffold(topBar = { SimpleTopBar(t("Settings", "Ayarlar"), { nav.popBackStack() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SectionTitle(t("Appearance", "Görünüm"))
            Column(Modifier.padding(horizontal = 16.dp)) {
                Chips(ThemeMode.entries, Prefs.themeMode.value, { Prefs.setTheme(it) }) {
                    when (it) { ThemeMode.SYSTEM -> t("System", "Sistem"); ThemeMode.LIGHT -> t("Light", "Açık"); ThemeMode.DARK -> t("Dark", "Koyu") }
                }
            }
            SectionTitle(t("Reading", "Okuma"))
            Column(Modifier.padding(horizontal = 16.dp)) {
                Chips(ScrollMode.entries, scroll, { scroll = it; Prefs.scrollMode = it }) {
                    if (it == ScrollMode.CONTINUOUS) t("Continuous scroll", "Sürekli kaydırma") else t("Page by page", "Sayfa sayfa")
                }
                SwitchRow(t("Night mode for PDFs", "PDF'lerde gece modu"), night) { night = it; Prefs.nightReading = it }
                SwitchRow(t("Keep screen on while reading", "Okurken ekranı açık tut"), screenOn) { screenOn = it; Prefs.keepScreenOn = it }
            }
            SectionTitle(t("AI assistant", "AI asistan"))
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(t("AI features (summary, translation, rewrite…) use Anthropic's Claude. Create an API key at console.anthropic.com and paste it here. The key is stored only on this device; the document text you choose is sent to Anthropic when you use an AI action.",
                    "AI özellikleri (özet, çeviri, yeniden yazma…) Anthropic'in Claude modelini kullanır. console.anthropic.com adresinde bir API anahtarı oluşturup buraya yapıştırın. Anahtar yalnızca bu cihazda saklanır; bir AI işlemi kullandığınızda seçtiğiniz belgenin metni Anthropic'e gönderilir."),
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text("API key") },
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = { IconButton(onClick = { showKey = !showKey }) { Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } })
                Row {
                    Button(onClick = { Prefs.apiKey = key; Prefs.revision.value++; FileUtils.toast(ctx, t("Saved", "Kaydedildi")) }) { Text(t("Save key", "Anahtarı kaydet")) }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://console.anthropic.com/"))) }) { Text(t("Get a key", "Anahtar al")) }
                }
            }
            SectionTitle(t("Storage", "Depolama"))
            ListItem(headlineContent = { Text(t("Output folder", "Çıktı klasörü")) },
                supportingContent = { Text(FileRepository.outputDir(ctx).absolutePath) }, leadingContent = { Icon(Icons.Default.Folder, null) })
            ListItem(headlineContent = { Text(t("Clear recent files", "Son dosyaları temizle")) }, leadingContent = { Icon(Icons.Default.History, null) },
                modifier = Modifier.clickable { Prefs.clearRecents(); FileUtils.toast(ctx, t("Cleared", "Temizlendi")) })
            ListItem(headlineContent = { Text(t("Clear cache", "Önbelleği temizle")) }, leadingContent = { Icon(Icons.Default.CleaningServices, null) },
                modifier = Modifier.clickable { ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }; FileUtils.toast(ctx, t("Cleared", "Temizlendi")) })
            SectionTitle(t("About", "Hakkında"))
            ListItem(headlineContent = { Text("DocuFlow PDF 1.0.0") }, supportingContent = {
                Text(t("PDF reader, editor, converter and scanner. Files are processed on your device; the storage permission is used only to find your documents.",
                    "PDF okuyucu, editör, dönüştürücü ve tarayıcı. Dosyalar cihazınızda işlenir; depolama izni yalnızca belgelerinizi bulmak için kullanılır."))
            }, leadingContent = { Icon(Icons.Default.Info, null) })
        }
    }
}
