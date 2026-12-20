package com.docuflow.pdf.office

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writes a minimal, valid .docx file (paragraphs, headings and page breaks). */
object DocxWriter {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .filter { it == '\t' || it == '\n' || it >= ' ' }

    /** [pages] is a list of page texts; blank lines separate paragraphs. */
    fun writePages(pages: List<String>, out: File) {
        val body = StringBuilder()
        pages.forEachIndexed { pi, text ->
            val paras = text.replace("\r", "").split(Regex("\n\\s*\n"))
            paras.forEach { p ->
                val lines = p.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                if (lines.isEmpty()) return@forEach
                // Join wrapped lines into one paragraph; keep a line break when a line looks like a list item.
                body.append("<w:p><w:r>")
                lines.forEachIndexed { i, l ->
                    if (i > 0) {
                        if (l.first() in "•-–*0123456789" || lines[i - 1].endsWith(":")) body.append("<w:br/>") else body.append("<w:t xml:space=\"preserve\"> </w:t>")
                    }
                    body.append("<w:t xml:space=\"preserve\">${esc(l)}</w:t>")
                }
                body.append("</w:r></w:p>")
            }
            if (pi < pages.lastIndex) body.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>")
        }
        write(body.toString(), out)
    }

    private fun write(body: String, out: File) {
        ZipOutputStream(FileOutputStream(out)).use { z ->
            fun put(name: String, s: String) { z.putNextEntry(ZipEntry(name)); z.write(s.toByteArray()); z.closeEntry() }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            put("word/document.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>""")
        }
    }
}
