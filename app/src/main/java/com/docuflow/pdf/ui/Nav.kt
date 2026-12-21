package com.docuflow.pdf.ui

import android.net.Uri
import androidx.navigation.NavController
import com.docuflow.pdf.data.DocType
import com.docuflow.pdf.data.Prefs
import java.io.File

object Routes {
    const val MAIN = "main"
    const val VIEWER = "viewer?path={path}&page={page}"
    const val DOC = "doc?path={path}"
    const val EDITOR = "editor?path={path}&mode={mode}&page={page}"
    const val TOOL = "tool/{id}?path={path}"
    const val SCAN = "scan"
    const val AI = "ai?path={path}"
    const val SETTINGS = "settings"
    const val ORGANIZE = "organize?path={path}"
    const val FORM = "form?path={path}"
    const val DSIGN = "dsign?path={path}"

    fun viewer(p: String, page: Int = -1) = "viewer?path=${Uri.encode(p)}&page=$page"
    fun doc(p: String) = "doc?path=${Uri.encode(p)}"
    fun editor(p: String, mode: String = "annotate", page: Int = 0) = "editor?path=${Uri.encode(p)}&mode=$mode&page=$page"
    fun tool(id: String, p: String = "") = "tool/$id?path=${Uri.encode(p)}"
    fun ai(p: String) = "ai?path=${Uri.encode(p)}"
    fun organize(p: String) = "organize?path=${Uri.encode(p)}"
    fun form(p: String) = "form?path=${Uri.encode(p)}"
    fun dsign(p: String = "") = "dsign?path=${Uri.encode(p)}"
}

/** Opens any supported file in the right in-app viewer. */
fun NavController.openFile(f: File, page: Int = -1) {
    Prefs.addRecent(f.absolutePath)
    when (DocType.of(f.name)) {
        DocType.PDF -> navigate(Routes.viewer(f.absolutePath, page))
        else -> navigate(Routes.doc(f.absolutePath))
    }
}
