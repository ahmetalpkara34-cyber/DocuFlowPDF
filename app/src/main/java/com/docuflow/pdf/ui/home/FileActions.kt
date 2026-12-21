package com.docuflow.pdf.ui.home

import android.media.MediaScannerConnection
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.DocType
import com.docuflow.pdf.data.Prefs
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.FilesState
import com.docuflow.pdf.ui.Routes
import com.docuflow.pdf.ui.TextInputDialog
import com.docuflow.pdf.ui.TypeBadge
import com.docuflow.pdf.ui.openFile
import com.docuflow.pdf.util.FileUtils
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileActionsSheet(nav: NavController, doc: DocFile, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val isPdf = doc.type == DocType.PDF
    val fav = remember(Prefs.revision.value) { Prefs.isFavorite(doc.path) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TypeBadge(doc.type)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(doc.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text("${FileUtils.humanSize(doc.size)} · ${FileUtils.humanDate(doc.modified)}", style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        fun go(block: () -> Unit) { onDismiss(); block() }
        Column(Modifier.padding(bottom = 24.dp)) {
            if (isPdf) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    QuickAction(Icons.Default.Edit, t("Edit", "Düzenle")) { go { nav.navigate(Routes.editor(doc.path)) } }
                    QuickAction(Icons.Default.Draw, t("Sign", "İmzala")) { go { nav.navigate(Routes.editor(doc.path, "sign")) } }
                    QuickAction(Icons.Default.AutoAwesome, "AI") { go { nav.navigate(Routes.ai(doc.path)) } }
                    QuickAction(Icons.Default.Compress, t("Compress", "Sıkıştır")) { go { nav.navigate(Routes.tool("compress", doc.path)) } }
                    QuickAction(Icons.Default.Description, t("To Word", "Word'e")) { go { nav.navigate(Routes.tool("pdf2word", doc.path)) } }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }
            ActionRow(Icons.AutoMirrored.Filled.OpenInNew, t("Open", "Aç")) { go { nav.openFile(doc.file) } }
            ActionRow(Icons.Default.Share, t("Share", "Paylaş")) { go { FileUtils.share(ctx, listOf(doc.file)) } }
            ActionRow(if (fav) Icons.Default.Star else Icons.Default.StarBorder, if (fav) t("Remove from favorites", "Favorilerden çıkar") else t("Add to favorites", "Favorilere ekle")) {
                go { Prefs.toggleFavorite(doc.path) }
            }
            ActionRow(Icons.Default.DriveFileRenameOutline, t("Rename", "Yeniden adlandır")) { rename = true }
            if (isPdf) {
                ActionRow(Icons.Default.Print, t("Print", "Yazdır")) { go { FileUtils.print(ctx, doc.file) } }
                ActionRow(Icons.Default.VerifiedUser, t("Digital signature", "Dijital imza")) { go { nav.navigate(Routes.dsign(doc.path)) } }
                ActionRow(Icons.Default.Lock, t("Set password", "Şifre koy")) { go { nav.navigate(Routes.tool("protect", doc.path)) } }
                ActionRow(Icons.Default.ViewModule, t("Organize pages", "Sayfaları düzenle")) { go { nav.navigate(Routes.organize(doc.path)) } }
            }
            ActionRow(Icons.Default.Apps, t("Open with other app", "Başka uygulamayla aç")) { go { FileUtils.openWithOtherApp(ctx, doc.file) } }
            ActionRow(Icons.Default.Info, t("Details", "Ayrıntılar")) { details = true }
            ActionRow(Icons.Default.Delete, t("Delete", "Sil"), MaterialTheme.colorScheme.error) { delete = true }
        }
    }

    if (rename) TextInputDialog(t("Rename", "Yeniden adlandır"), doc.file.nameWithoutExtension, t("File name", "Dosya adı"), { rename = false }) { name ->
        val target = File(doc.file.parentFile, "$name.${doc.file.extension}")
        if (target.exists()) FileUtils.toast(ctx, t("A file with this name exists", "Bu adda bir dosya var"))
        else if (doc.file.renameTo(target)) {
            Prefs.movePath(doc.path, target.absolutePath)
            val i = FilesState.files.indexOfFirst { it.path == doc.path }
            if (i >= 0) FilesState.files[i] = DocFile(target)
            MediaScannerConnection.scanFile(ctx, arrayOf(doc.path, target.absolutePath), null, null)
            FileUtils.toast(ctx, t("Renamed", "Yeniden adlandırıldı"))
        } else FileUtils.toast(ctx, t("Could not rename (no permission?)", "Yeniden adlandırılamadı (izin yok mu?)"))
        rename = false; onDismiss()
    }

    if (delete) AlertDialog(
        onDismissRequest = { delete = false },
        title = { Text(t("Delete file?", "Dosya silinsin mi?")) },
        text = { Text(doc.name) },
        confirmButton = {
            TextButton(onClick = {
                if (doc.file.delete()) {
                    Prefs.movePath(doc.path, null)
                    FilesState.files.removeAll { it.path == doc.path }
                    MediaScannerConnection.scanFile(ctx, arrayOf(doc.path), null, null)
                    FileUtils.toast(ctx, t("Deleted", "Silindi"))
                } else FileUtils.toast(ctx, t("Could not delete", "Silinemedi"))
                delete = false; onDismiss()
            }) { Text(t("Delete", "Sil"), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { delete = false }) { Text(t("Cancel", "İptal")) } }
    )

    if (details) AlertDialog(
        onDismissRequest = { details = false },
        title = { Text(t("Details", "Ayrıntılar")) },
        text = {
            Column {
                Text(t("Name: ", "Ad: ") + doc.name)
                Text(t("Size: ", "Boyut: ") + FileUtils.humanSize(doc.size))
                Text(t("Modified: ", "Değiştirilme: ") + FileUtils.humanDate(doc.modified))
                Text(t("Location: ", "Konum: ") + (doc.file.parent ?: ""))
            }
        },
        confirmButton = { TextButton(onClick = { details = false }) { Text("OK") } }
    )
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick = onClick) { Icon(icon, null) }
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ActionRow(icon: ImageVector, label: String, tint: androidx.compose.ui.graphics.Color = LocalContentColor.current, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint); Spacer(Modifier.width(20.dp)); Text(label, color = tint)
    }
}
