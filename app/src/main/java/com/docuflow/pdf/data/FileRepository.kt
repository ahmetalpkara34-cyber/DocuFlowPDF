package com.docuflow.pdf.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class DocType(val exts: Set<String>) {
    PDF(setOf("pdf")),
    WORD(setOf("docx", "doc")),
    EXCEL(setOf("xlsx", "xls", "csv")),
    PPT(setOf("pptx", "ppt")),
    TXT(setOf("txt", "md", "log", "json", "xml")),
    IMAGE(setOf("jpg", "jpeg", "png", "webp")),
    OTHER(emptySet());

    companion object {
        fun of(name: String): DocType {
            val e = name.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { e in it.exts } ?: OTHER
        }
    }
}

data class DocFile(val file: File) {
    val path: String get() = file.absolutePath
    val name: String get() = file.name
    val size: Long get() = file.length()
    val modified: Long get() = file.lastModified()
    val type: DocType get() = DocType.of(file.name)
}

object FileRepository {
    private val docExts = DocType.PDF.exts + DocType.WORD.exts + DocType.EXCEL.exts + DocType.PPT.exts + setOf("txt")

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

    /** Finds every document on the device. Uses MediaStore first, then a file-system walk as a fallback. */
    suspend fun scan(ctx: Context): List<DocFile> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, DocFile>()
        runCatching {
            val uri = MediaStore.Files.getContentUri("external")
            val proj = arrayOf(MediaStore.Files.FileColumns.DATA)
            val sel = docExts.joinToString(" OR ") { "${MediaStore.Files.FileColumns.DATA} LIKE ?" }
            val args = docExts.map { "%.$it" }.toTypedArray()
            ctx.contentResolver.query(uri, proj, sel, args, null)?.use { c ->
                val idx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                while (c.moveToNext()) {
                    val p = c.getString(idx) ?: continue
                    val f = File(p)
                    if (f.isFile && f.length() > 0) found[f.absolutePath] = DocFile(f)
                }
            }
        }
        if (hasAllFilesAccess()) {
            val root = Environment.getExternalStorageDirectory()
            walk(root, found, 0)
        }
        // Our own output folder is always included.
        outputDir(ctx).listFiles()?.forEach { if (it.isFile) found[it.absolutePath] = DocFile(it) }
        found.values.toList()
    }

    private fun walk(dir: File, out: MutableMap<String, DocFile>, depth: Int) {
        if (depth > 8) return
        val children = dir.listFiles() ?: return
        for (f in children) {
            if (f.name.startsWith(".")) continue
            if (f.isDirectory) {
                if (f.name == "Android" && depth == 0) continue
                walk(f, out, depth + 1)
            } else if (f.extension.lowercase() in docExts && f.length() > 0) {
                out[f.absolutePath] = DocFile(f)
            }
        }
    }

    /** Folder where every result produced by the app is stored. */
    fun outputDir(ctx: Context): File {
        val pub = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "DocuFlow")
        val dir = if (hasAllFilesAccess() && (pub.exists() || pub.mkdirs())) pub
        else File(ctx.getExternalFilesDir(null), "DocuFlow").apply { mkdirs() }
        return dir
    }

    /** Readable timestamp for default output names, e.g. 20261220_1530. */
    fun stamp(): String = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())

    /** Unique file in the output folder, e.g. "report_merged (2).pdf". */
    fun newOutput(ctx: Context, baseName: String, ext: String): File {
        val dir = outputDir(ctx)
        val clean = baseName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "document" }
        var f = File(dir, "$clean.$ext")
        var i = 2
        while (f.exists()) { f = File(dir, "$clean ($i).$ext"); i++ }
        return f
    }
}
