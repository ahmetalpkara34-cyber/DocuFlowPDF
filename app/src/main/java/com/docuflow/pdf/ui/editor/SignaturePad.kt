package com.docuflow.pdf.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.docuflow.pdf.t
import java.io.File
import java.io.FileOutputStream

/** Saved signatures are kept as transparent PNGs in the app's private storage. */
object SignatureStore {
    private fun dir(ctx: Context) = File(ctx.filesDir, "signatures").apply { mkdirs() }
    fun list(ctx: Context): List<File> = dir(ctx).listFiles()?.filter { it.extension == "png" }?.sortedByDescending { it.lastModified() } ?: emptyList()
    fun save(ctx: Context, b: Bitmap): File = File(dir(ctx), "sig_${System.currentTimeMillis()}.png").also { f ->
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    fun load(f: File): Bitmap? = BitmapFactory.decodeFile(f.absolutePath)
}

/** Lets the user pick a saved signature or draw a new one. Returns a transparent, tightly-cropped bitmap. */
@Composable
fun SignatureDialog(onDismiss: () -> Unit, onPicked: (Bitmap) -> Unit) {
    val ctx = LocalContext.current
    var saved by remember { mutableStateOf(SignatureStore.list(ctx)) }
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var color by remember { mutableStateOf(Color.Black) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var keep by remember { mutableStateOf(true) }
    var downAt by remember { mutableStateOf(Offset.Zero) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.95f), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Signature", "İmza"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, null) }
                }
                if (saved.isNotEmpty()) {
                    Text(t("Saved signatures", "Kayıtlı imzalar"), style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                        items(saved, key = { it.absolutePath }) { f ->
                            val bmp = remember(f) { SignatureStore.load(f) }
                            Box {
                                Box(Modifier.size(120.dp, 60.dp).clip(RoundedCornerShape(10.dp)).background(Color.White)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                    .clickable { bmp?.let(onPicked) }.padding(6.dp)) {
                                    bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
                                }
                                Icon(Icons.Default.Delete, null, Modifier.align(Alignment.TopEnd).padding(2.dp).size(20.dp)
                                    .clip(CircleShape).background(Color.White).clickable { f.delete(); saved = SignatureStore.list(ctx) }, tint = Color.Gray)
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                }
                Text(t("Draw a new signature", "Yeni imza çizin"), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)).background(Color.White)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))) {
                    if (strokes.isEmpty() && current.isEmpty()) Text(t("Sign here", "Buraya imzalayın"), Modifier.align(Alignment.Center), color = Color.LightGray)
                    Canvas(Modifier.fillMaxSize().onSizeChanged { size = it }.pointerInput(Unit) {
                        awaitEachGesture { downAt = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position }
                    }.pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { current = listOf(downAt, it) },
                            onDrag = { ch, _ -> current = current + ch.position },
                            onDragEnd = { strokes.add(current); current = emptyList() }
                        )
                    }) {
                        (strokes + listOf(current)).forEach { s ->
                            for (i in 1 until s.size) drawLine(color, s[i - 1], s[i], 3.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    HorizontalDivider(Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 40.dp), color = Color.LightGray)
                }
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(Color.Black, Color(0xFF1A3D9E), Color(0xFFC62828)).forEach { c ->
                        Box(Modifier.padding(4.dp).size(30.dp).clip(CircleShape).background(c)
                            .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.primary.copy(alpha = .5f), CircleShape)
                            .clickable { color = c })
                    }
                    Spacer(Modifier.weight(1f))
                    Checkbox(keep, { keep = it }); Text(t("Save", "Kaydet"))
                }
                Row {
                    TextButton(onClick = { strokes.clear() }) { Text(t("Clear", "Temizle")) }
                    Spacer(Modifier.weight(1f))
                    Button(enabled = strokes.isNotEmpty(), onClick = {
                        val bmp = strokesToBitmap(strokes, color, size)
                        if (keep) SignatureStore.save(ctx, bmp)
                        onPicked(bmp)
                    }) { Text(t("Use", "Kullan")) }
                }
            }
        }
    }
}

private fun strokesToBitmap(strokes: List<List<Offset>>, color: Color, size: IntSize): Bitmap {
    val pts = strokes.flatten()
    val pad = 12f
    val minX = (pts.minOf { it.x } - pad).coerceAtLeast(0f); val minY = (pts.minOf { it.y } - pad).coerceAtLeast(0f)
    val maxX = (pts.maxOf { it.x } + pad).coerceAtMost(size.width.toFloat()); val maxY = (pts.maxOf { it.y } + pad).coerceAtMost(size.height.toFloat())
    val scale = 2f
    val bmp = Bitmap.createBitmap(((maxX - minX) * scale).toInt().coerceAtLeast(1), ((maxY - minY) * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = android.graphics.Color.argb((color.alpha * 255).toInt(), (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt())
        style = android.graphics.Paint.Style.STROKE; strokeWidth = 7f * scale / 2; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
    }
    strokes.forEach { s ->
        val path = android.graphics.Path()
        s.forEachIndexed { i, o -> val x = (o.x - minX) * scale; val y = (o.y - minY) * scale; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        c.drawPath(path, p)
    }
    return bmp
}
