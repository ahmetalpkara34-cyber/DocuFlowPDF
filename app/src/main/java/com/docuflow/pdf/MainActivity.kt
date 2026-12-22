package com.docuflow.pdf

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.docuflow.pdf.ui.Motion
import com.docuflow.pdf.ui.Motion.watchTouches
import com.docuflow.pdf.ui.Routes
import com.docuflow.pdf.ui.ai.AiScreen
import com.docuflow.pdf.ui.editor.PdfEditorScreen
import com.docuflow.pdf.ui.home.MainScreen
import com.docuflow.pdf.ui.home.SettingsScreen
import com.docuflow.pdf.ui.office.DocViewerScreen
import com.docuflow.pdf.ui.openFile
import com.docuflow.pdf.ui.scan.ScanScreen
import com.docuflow.pdf.ui.theme.DocuFlowTheme
import com.docuflow.pdf.ui.tools.DigitalSignScreen
import com.docuflow.pdf.ui.tools.FormFillScreen
import com.docuflow.pdf.ui.tools.OrganizeScreen
import com.docuflow.pdf.ui.tools.ToolScreen
import com.docuflow.pdf.ui.viewer.PdfViewerScreen
import com.docuflow.pdf.util.FileUtils
import java.io.File

class MainActivity : ComponentActivity() {
    private val pending = mutableStateOf<File?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            DocuFlowTheme {
                val nav = rememberNavController()
                val pathArg = navArgument("path") { type = NavType.StringType; defaultValue = "" }
                val pageArg = navArgument("page") { type = NavType.IntType; defaultValue = -1 }
                fun path(e: androidx.navigation.NavBackStackEntry) = e.arguments?.getString("path").orEmpty()

                // The theme's own background shows through while a page fades back behind a new one.
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).watchTouches()) {
                NavHost(nav, startDestination = Routes.MAIN,
                    enterTransition = { Motion.open(this) }, exitTransition = { Motion.stay() },
                    popEnterTransition = { Motion.back() }, popExitTransition = { Motion.close(this) }) {
                    composable(Routes.MAIN) { MainScreen(nav) }
                    composable(Routes.VIEWER, listOf(pathArg, pageArg)) { PdfViewerScreen(nav, path(it), it.arguments?.getInt("page") ?: -1) }
                    composable(Routes.DOC, listOf(pathArg)) { DocViewerScreen(nav, path(it)) }
                    composable(Routes.EDITOR, listOf(pathArg, pageArg, navArgument("mode") { type = NavType.StringType; defaultValue = "annotate" })) {
                        PdfEditorScreen(nav, path(it), it.arguments?.getString("mode") ?: "annotate", (it.arguments?.getInt("page") ?: 0).coerceAtLeast(0))
                    }
                    composable(Routes.TOOL, listOf(pathArg, navArgument("id") { type = NavType.StringType })) {
                        ToolScreen(nav, it.arguments?.getString("id").orEmpty(), path(it))
                    }
                    composable(Routes.SCAN) { ScanScreen(nav) }
                    composable(Routes.AI, listOf(pathArg)) { AiScreen(nav, path(it)) }
                    composable(Routes.SETTINGS) { SettingsScreen(nav) }
                    composable(Routes.ORGANIZE, listOf(pathArg)) { OrganizeScreen(nav, path(it)) }
                    composable(Routes.FORM, listOf(pathArg)) { FormFillScreen(nav, path(it)) }
                    composable(Routes.DSIGN, listOf(pathArg)) { DigitalSignScreen(nav, path(it)) }
                }
                }

                val p = pending.value
                LaunchedEffect(p) { if (p != null) { pending.value = null; nav.openFile(p) } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        val uri: Uri? = when (i?.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                                  else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null) FileUtils.fileFromUri(this, uri)?.let { pending.value = it }
    }
}
