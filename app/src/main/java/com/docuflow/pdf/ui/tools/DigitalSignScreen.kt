package com.docuflow.pdf.ui.tools

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.docuflow.pdf.data.DocFile
import com.docuflow.pdf.data.DocType
import com.docuflow.pdf.data.FileRepository
import com.docuflow.pdf.pdf.DigitalSign
import com.docuflow.pdf.pdf.PageRenderer
import com.docuflow.pdf.pdf.PdfOps
import com.docuflow.pdf.pdf.SignatureCheck
import com.docuflow.pdf.pdf.SigningCert
import com.docuflow.pdf.pdf.WrongPinException
import com.docuflow.pdf.t
import com.docuflow.pdf.ui.BusyDialog
import com.docuflow.pdf.ui.FilePickerDialog
import com.docuflow.pdf.ui.FilesState
import com.docuflow.pdf.ui.ResultCard
import com.docuflow.pdf.ui.SimpleTopBar
import com.docuflow.pdf.ui.editor.SignatureDialog
import com.docuflow.pdf.ui.openFile
import com.docuflow.pdf.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

private enum class Corner { BOTTOM_RIGHT, BOTTOM_LEFT, TOP_RIGHT, TOP_LEFT }

/** Draws the visible signature stamp and says where it goes, relative (0..1) to the displayed page. */
private fun signatureStamp(pageW: Float, pageH: Float, corner: Corner, name: String, reason: String, image: Bitmap?): Pair<Bitmap, RectF> {
    val scale = 5f
    val w = 210f * scale; val h = 70f * scale; val m = 28f
    val bmp = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val pl = if (corner == Corner.BOTTOM_LEFT || corner == Corner.TOP_LEFT) m else pageW - m - 210f
    val pt = if (corner == Corner.TOP_LEFT || corner == Corner.TOP_RIGHT) m else pageH - m - 70f
    val where = RectF(pl / pageW, pt / pageH, (pl + 210f) / pageW, (pt + 70f) / pageH)
    val left = 0f; val top = 0f
    val box = RectF(left, top, left + w, top + h)
    c.drawRoundRect(box, 4 * scale, 4 * scale, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 255, 255, 255) })
    c.drawRoundRect(box, 4 * scale, 4 * scale, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(43, 108, 217); style = Paint.Style.STROKE; strokeWidth = 1.2f * scale })
    var textLeft = box.left + 6 * scale
    image?.let { img ->
        val ih = h - 12 * scale; val iw = (ih * img.width / img.height).coerceAtMost(w * .42f)
        val r = RectF(box.left + 6 * scale, box.top + 6 * scale, box.left + 6 * scale + iw, box.top + 6 * scale + iw * img.height / img.width)
        c.drawBitmap(img, null, r, Paint(Paint.FILTER_BITMAP_FLAG)); textLeft = r.right + 6 * scale
    }
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(30, 30, 30); textSize = 7.5f * scale }
    val bold = Paint(p).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 8.5f * scale }
    val maxW = box.right - textLeft - 4 * scale
    fun fit(s: String, paint: Paint): String { var x = s; while (x.length > 3 && paint.measureText(x) > maxW) x = x.dropLast(2) + "…"; return x }
    var y = box.top + 14 * scale
    c.drawText(fit(t("Digitally signed by", "Dijital olarak imzalayan"), p), textLeft, y, p); y += 11 * scale
    c.drawText(fit(name, bold), textLeft, y, bold); y += 11 * scale
    c.drawText(fit(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date()), p), textLeft, y, p); y += 10 * scale
    if (reason.isNotBlank()) c.drawText(fit(reason, p), textLeft, y, p)
    return bmp to where
}

/** Creates, imports and uses certificates to sign PDFs, and checks the signatures a PDF already has. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DigitalSignScreen(nav: NavController, initialPath: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf(initialPath.takeIf { it.isNotEmpty() }?.let { File(it) }) }
    var picker by remember { mutableStateOf(file == null) }
    var certs by remember { mutableStateOf(DigitalSign.list(ctx)) }
    var selected by remember { mutableStateOf(certs.firstOrNull()) }
    var pin by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(true) }
    var corner by remember { mutableStateOf(Corner.BOTTOM_RIGHT) }
    var lastPage by remember { mutableStateOf(true) }
    var handImage by remember { mutableStateOf<Bitmap?>(null) }
    var drawSig by remember { mutableStateOf(false) }
    var createDialog by remember { mutableStateOf(false) }
    var importFile by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var checks by remember { mutableStateOf<List<SignatureCheck>?>(null) }
    var deleteCert by remember { mutableStateOf<SigningCert?>(null) }

    LaunchedEffect(file) {
        checks = null
        file?.let { f -> checks = withContext(Dispatchers.IO) { runCatching { DigitalSign.verify(f) }.getOrDefault(emptyList()) } }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        u?.let { FileUtils.fileFromUri(ctx, it) }?.let { importFile = it }
    }

    fun sign() = scope.launch {
        val f = file ?: return@launch; val cert = selected ?: return@launch
        error = null; result = null; busy = t("Signing…", "İmzalanıyor…")
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val box = if (visible) {
                    val (pageIndex, size) = PageRenderer.open(f).use { r -> val i = if (lastPage) r.pageCount - 1 else 0; i to r.pageSize(i) }
                    val (stamp, where) = signatureStamp(size.first, size.second, corner, cert.name, reason, handImage)
                    DigitalSign.VisibleBox(pageIndex, where, stamp)
                } else null
                val out = FileRepository.newOutput(ctx, "${f.nameWithoutExtension}_signed", "pdf")
                DigitalSign.sign(f, out, cert, pin.toCharArray(), reason, location, box)
                out
            }
        }
        busy = null
        r.onSuccess { out ->
            result = out; pin = ""
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(out.absolutePath), null, null)
            FilesState.files.add(0, DocFile(out))
        }.onFailure { e ->
            error = if (e is WrongPinException) t("Wrong PIN or password.", "PIN veya şifre yanlış.") else e.message ?: e.javaClass.simpleName
        }
    }

    Scaffold(topBar = { SimpleTopBar(t("Digital signature", "Dijital imza"), { nav.popBackStack() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(t("A digital signature proves who signed the PDF and that it hasn't been changed since. Adobe Acrobat and other readers can verify it.",
                "Dijital imza, PDF'i kimin imzaladığını ve sonradan değiştirilmediğini kanıtlar. Adobe Acrobat ve diğer okuyucular doğrulayabilir."),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // ---- document
            Label(t("Document", "Belge"))
            OutlinedCard(onClick = { picker = true }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PictureAsPdf, null); Spacer(Modifier.width(10.dp))
                    Text(file?.name ?: t("Choose a PDF", "PDF seçin"), Modifier.weight(1f)); Icon(Icons.Default.SwapHoriz, null)
                }
            }

            // ---- existing signatures
            checks?.takeIf { it.isNotEmpty() }?.let { list ->
                Label(t("Signatures in this document", "Bu belgedeki imzalar"))
                list.forEach { SignatureCheckCard(it) }
            }

            // ---- certificate
            Label(t("Signing certificate", "İmza sertifikası"))
            if (certs.isEmpty()) Text(t("You don't have a certificate yet. Create one, or import a .p12/.pfx file from your organization or a certificate authority.",
                "Henüz sertifikanız yok. Bir tane oluşturun veya kurumunuzdan ya da bir sertifika sağlayıcıdan aldığınız .p12/.pfx dosyasını içe aktarın."),
                style = MaterialTheme.typography.bodySmall)
            certs.forEach { c ->
                Row(Modifier.fillMaxWidth().selectable(c == selected, onClick = { selected = c }).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(c == selected, { selected = c })
                    Column(Modifier.weight(1f)) {
                        Text(c.name, fontWeight = FontWeight.SemiBold)
                        Text((if (c.selfSigned) t("Self-signed", "Kendinden imzalı") else t("Issued by ", "Veren: ") + c.issuer) +
                            " · " + t("valid until ", "geçerlilik: ") + DateFormat.getDateInstance().format(c.notAfter),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { deleteCert = c }) { Icon(Icons.Default.DeleteOutline, t("Delete", "Sil")) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { createDialog = true }) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text(t("Create", "Oluştur")) }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/x-pkcs12", "application/octet-stream", "*/*")) }) {
                    Icon(Icons.Default.FileOpen, null); Spacer(Modifier.width(4.dp)); Text(t("Import .p12/.pfx", ".p12/.pfx içe aktar")) }
            }

            // ---- details
            Label(t("Details (optional)", "Ayrıntılar (isteğe bağlı)"))
            OutlinedTextField(reason, { reason = it }, label = { Text(t("Reason, e.g. “I approve this document”", "Neden, ör. “Bu belgeyi onaylıyorum”")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(location, { location = it }, label = { Text(t("Location", "Konum")) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))

            SwitchRow(t("Show a signature box on the page", "Sayfada imza kutusu göster"), visible) { visible = it }
            if (visible) {
                Chips(listOf(true, false), lastPage, { lastPage = it }) { if (it) t("Last page", "Son sayfa") else t("First page", "İlk sayfa") }
                Chips(Corner.entries, corner, { corner = it }) {
                    when (it) { Corner.BOTTOM_RIGHT -> t("Bottom right", "Sağ alt"); Corner.BOTTOM_LEFT -> t("Bottom left", "Sol alt")
                        Corner.TOP_RIGHT -> t("Top right", "Sağ üst"); Corner.TOP_LEFT -> t("Top left", "Sol üst") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    handImage?.let { Image(it.asImageBitmap(), null, Modifier.height(40.dp).widthIn(max = 120.dp).background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(4.dp))); Spacer(Modifier.width(8.dp)) }
                    TextButton(onClick = { drawSig = true }) { Text(if (handImage == null) t("Add handwritten signature", "El yazısı imza ekle") else t("Change", "Değiştir")) }
                    if (handImage != null) TextButton(onClick = { handImage = null }) { Text(t("Remove", "Kaldır")) }
                }
            }

            Label(t("Certificate PIN or password", "Sertifika PIN'i veya şifresi"))
            PwField(pin, t("PIN / password", "PIN / şifre")) { pin = it }
            Button(onClick = { sign() }, enabled = file != null && selected != null && pin.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Icon(Icons.Default.VerifiedUser, null); Spacer(Modifier.width(8.dp)); Text(t("Sign", "İmzala"))
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            result?.let { Spacer(Modifier.height(12.dp)); ResultCard(listOf(it)) { f -> nav.openFile(f) } }

            Spacer(Modifier.height(16.dp))
            Text(t("Note: Turkey's qualified e-signature (e-imza) needs the smart card or USB token from an authorized provider and its own software; it can't be used from a regular app like this. Certificates created here are self-signed: they prove the file wasn't changed, but your identity isn't vouched for by an authority.",
                "Not: Türkiye'deki nitelikli e-imza, yetkili sağlayıcının akıllı kartı veya USB anahtarı ve kendi yazılımını gerektirir; bunun gibi sıradan bir uygulamadan kullanılamaz. Burada oluşturulan sertifikalar kendinden imzalıdır: dosyanın değiştirilmediğini kanıtlar, ancak kimliğiniz bir kurum tarafından onaylanmaz."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (picker) FilePickerDialog(t("Choose a PDF", "PDF seçin"), setOf(DocType.PDF), false, { picker = false; if (file == null) nav.popBackStack() }) {
        picker = false; file = it.firstOrNull(); result = null
    }
    if (drawSig) SignatureDialog(onDismiss = { drawSig = false }) { handImage = it; drawSig = false }
    if (createDialog) CreateCertDialog(onDismiss = { createDialog = false }) { name, email, org, newPin ->
        createDialog = false
        scope.launch {
            busy = t("Creating certificate…", "Sertifika oluşturuluyor…")
            val r = withContext(Dispatchers.IO) { runCatching { DigitalSign.create(ctx, name, email, org, newPin.toCharArray()) } }
            busy = null
            r.onSuccess { certs = DigitalSign.list(ctx); selected = certs.firstOrNull { c -> c.file == it.file } }
                .onFailure { error = it.message }
        }
    }
    importFile?.let { f ->
        var pw by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(onDismissRequest = { importFile = null },
            title = { Text(t("Import certificate", "Sertifikayı içe aktar")) },
            text = { Column { Text(f.name, style = MaterialTheme.typography.bodySmall); PwField(pw, t("File password", "Dosya şifresi")) { pw = it }
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) } } },
            confirmButton = { TextButton(onClick = {
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { DigitalSign.import(ctx, f, pw.toCharArray()) } }
                    r.onSuccess { c -> certs = DigitalSign.list(ctx); selected = certs.firstOrNull { it.file == c.file }; importFile = null
                        FileUtils.toast(ctx, t("Certificate imported. Use the same password as its PIN when signing.", "Sertifika içe aktarıldı. İmzalarken PIN olarak aynı şifreyi kullanın.")) }
                        .onFailure { e -> err = if (e is WrongPinException) t("Wrong password, or not a certificate file.", "Şifre yanlış veya bu bir sertifika dosyası değil.") else e.message }
                }
            }) { Text(t("Import", "İçe aktar")) } },
            dismissButton = { TextButton(onClick = { importFile = null }) { Text(t("Cancel", "İptal")) } })
    }
    deleteCert?.let { c ->
        AlertDialog(onDismissRequest = { deleteCert = null },
            title = { Text(t("Delete certificate?", "Sertifika silinsin mi?")) },
            text = { Text(t("“${c.name}” will be removed from this device. Documents already signed stay valid.", "“${c.name}” bu cihazdan kaldırılacak. Önceden imzalanan belgeler geçerli kalır.")) },
            confirmButton = { TextButton(onClick = { DigitalSign.delete(c); certs = DigitalSign.list(ctx); if (selected == c) selected = certs.firstOrNull(); deleteCert = null }) { Text(t("Delete", "Sil")) } },
            dismissButton = { TextButton(onClick = { deleteCert = null }) { Text(t("Cancel", "İptal")) } })
    }
    busy?.let { BusyDialog(it) }
}

@Composable
fun SignatureCheckCard(c: SignatureCheck) {
    val ok = c.intact && c.coversWholeFile && c.error == null
    val color = if (ok) androidx.compose.ui.graphics.Color(0xFF1E8E4E) else MaterialTheme.colorScheme.error
    OutlinedCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.padding(12.dp)) {
            Icon(if (ok) Icons.Default.VerifiedUser else Icons.Default.GppBad, null, tint = color)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(c.signer, fontWeight = FontWeight.SemiBold)
                c.date?.let { Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(it), style = MaterialTheme.typography.bodySmall) }
                Text(when {
                    c.error != null -> t("Couldn't check this signature: ", "Bu imza kontrol edilemedi: ") + c.error
                    !c.intact -> t("Invalid: the document was changed after signing.", "Geçersiz: belge imzadan sonra değiştirilmiş.")
                    !c.coversWholeFile -> t("Valid, but the document was changed or extended after this signature.", "Geçerli, ancak belge bu imzadan sonra değiştirilmiş veya eklenmiş.")
                    else -> t("Valid: the document hasn't been changed since it was signed.", "Geçerli: belge imzalandığından beri değiştirilmemiş.")
                }, color = color, fontSize = 13.sp)
                Text(if (c.selfSigned) t("Identity: self-signed certificate (not verified by an authority)", "Kimlik: kendinden imzalı sertifika (bir kurumca doğrulanmadı)")
                    else t("Certificate issued by ", "Sertifikayı veren: ") + c.issuer, style = MaterialTheme.typography.bodySmall)
                if (c.expired) Text(t("The certificate had expired when signing.", "Sertifika imza sırasında süresi dolmuştu."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                c.reason?.takeIf { it.isNotBlank() }?.let { Text(t("Reason: ", "Neden: ") + it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun CreateCertDialog(onDismiss: () -> Unit, onCreate: (String, String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var org by remember { mutableStateOf("") }
    var pin1 by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    val valid = name.isNotBlank() && pin1.length >= 4 && pin1 == pin2
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(t("Create a certificate", "Sertifika oluştur")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text(t("Your full name", "Adınız soyadınız")) }, singleLine = true)
                OutlinedTextField(email, { email = it }, label = { Text(t("Email (optional)", "E-posta (isteğe bağlı)")) }, singleLine = true)
                OutlinedTextField(org, { org = it }, label = { Text(t("Organization (optional)", "Kurum (isteğe bağlı)")) }, singleLine = true)
                PwField(pin1, t("PIN (at least 4 characters)", "PIN (en az 4 karakter)")) { pin1 = it }
                PwField(pin2, t("Repeat PIN", "PIN'i tekrarlayın")) { pin2 = it }
                if (pin2.isNotEmpty() && pin1 != pin2) Text(t("PINs don't match", "PIN'ler eşleşmiyor"), color = MaterialTheme.colorScheme.error)
                Text(t("The PIN protects your private key. It can't be recovered if you forget it.", "PIN özel anahtarınızı korur. Unutursanız kurtarılamaz."),
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onCreate(name, email, org, pin1) }) { Text(t("Create", "Oluştur")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "İptal")) } })
}
