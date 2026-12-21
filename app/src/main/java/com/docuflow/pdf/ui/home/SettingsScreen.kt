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
import com.docuflow.pdf.ai.AiProvider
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
    var geminiKey by remember { mutableStateOf(Prefs.geminiKey) }
    var provider by remember { mutableStateOf(Prefs.aiProvider) }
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
                Chips(AiProvider.entries, provider, { provider = it; Prefs.aiProvider = it; Prefs.revision.value++ }) {
                    when (it) { AiProvider.OFFLINE -> t("On my phone", "Telefonumda"); AiProvider.GEMINI -> t("Gemini (free)", "Gemini (ücretsiz)"); AiProvider.CLAUDE -> "Claude" }
                }
                val note = when (provider) {
                    AiProvider.OFFLINE -> t("Basic AI that runs on your phone: no key and no account, and your documents never leave the device. Rewrite, refine, expand and grammar check need Gemini or Claude.",
                        "Telefonunuzda çalışan temel AI: anahtar ve hesap gerekmez, belgeleriniz cihazdan çıkmaz. Yeniden yazma, iyileştirme, genişletme ve dilbilgisi kontrolü için Gemini veya Claude gerekir.")
                    AiProvider.GEMINI -> t("Smarter AI for free with Google Gemini. Create a free API key at aistudio.google.com and paste it here; it is stored only on this device. When you use an AI action, the document text is sent to Google. With a free key, Google may use that text to improve its products and its reviewers may read it, so don't use it for confidential documents.",
                        "Google Gemini ile ücretsiz, daha akıllı AI. aistudio.google.com adresinde ücretsiz bir API anahtarı oluşturup buraya yapıştırın; anahtar yalnızca bu cihazda saklanır. Bir AI işlemi kullandığınızda belgenin metni Google'a gönderilir. Ücretsiz anahtarda Google bu metni ürünlerini geliştirmek için kullanabilir ve çalışanları okuyabilir; gizli belgeler için kullanmayın.")
                    AiProvider.CLAUDE -> t("The best results, with Anthropic's Claude (paid). Create an API key at console.anthropic.com and paste it here; it is stored only on this device. When you use an AI action, the document text is sent to Anthropic.",
                        "Anthropic'in Claude modeliyle en iyi sonuçlar (ücretli). console.anthropic.com adresinde bir API anahtarı oluşturup buraya yapıştırın; anahtar yalnızca bu cihazda saklanır. Bir AI işlemi kullandığınızda belgenin metni Anthropic'e gönderilir.")
                }
                Text(note, Modifier.padding(top = 8.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (provider != AiProvider.OFFLINE) {
                    val gemini = provider == AiProvider.GEMINI
                    OutlinedTextField(if (gemini) geminiKey else key, { if (gemini) geminiKey = it else key = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                        label = { Text(if (gemini) t("Gemini API key", "Gemini API anahtarı") else t("Claude API key", "Claude API anahtarı")) },
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = { IconButton(onClick = { showKey = !showKey }) { Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } })
                    Row {
                        Button(onClick = {
                            if (gemini) Prefs.geminiKey = geminiKey else Prefs.apiKey = key
                            Prefs.revision.value++; FileUtils.toast(ctx, t("Saved", "Kaydedildi"))
                        }) { Text(t("Save key", "Anahtarı kaydet")) }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(if (gemini) "https://aistudio.google.com/apikey" else "https://console.anthropic.com/")))
                        }) { Text(t("Get a key", "Anahtar al")) }
                    }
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
            ListItem(headlineContent = { Text("DocuFlow PDF 1.2.0") }, supportingContent = {
                Text(t("PDF reader, editor, converter and scanner. Files are processed on your device; the storage permission is used only to find your documents.",
                    "PDF okuyucu, editör, dönüştürücü ve tarayıcı. Dosyalar cihazınızda işlenir; depolama izni yalnızca belgelerinizi bulmak için kullanılır."))
            }, leadingContent = { Icon(Icons.Default.Info, null) })
        }
    }
}
