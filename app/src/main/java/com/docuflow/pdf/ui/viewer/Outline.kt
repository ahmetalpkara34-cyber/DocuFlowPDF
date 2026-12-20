package com.docuflow.pdf.ui.viewer

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import java.io.File

/** Reads the PDF's bookmarks / table of contents as (title, pageIndex, level). */
object Outline {
    fun read(file: File): List<Triple<String, Int, Int>> = PDDocument.load(file).use { doc ->
        val out = mutableListOf<Triple<String, Int, Int>>()
        fun walk(node: PDOutlineNode, level: Int) {
            for (item in node.children()) {
                val page = runCatching {
                    val dest = item.destination ?: (item.action as? com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo)?.destination
                    when (dest) {
                        is PDPageDestination -> dest.page?.let { doc.pages.indexOf(it) } ?: dest.pageNumber
                        else -> runCatching { item.findDestinationPage(doc)?.let { doc.pages.indexOf(it) } }.getOrNull() ?: -1
                    }
                }.getOrDefault(-1)
                out += Triple(item.title ?: "", page, level)
                walk(item, level + 1)
            }
        }
        doc.documentCatalog.documentOutline?.let { walk(it, 0) }
        out
    }
}
