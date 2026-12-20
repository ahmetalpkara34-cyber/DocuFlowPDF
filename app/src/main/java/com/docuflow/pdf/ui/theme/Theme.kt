package com.docuflow.pdf.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.docuflow.pdf.data.Prefs
import com.docuflow.pdf.data.ThemeMode
import com.docuflow.pdf.data.DocType

val Brand = Color(0xFFE5383B)

private val Light = lightColorScheme(
    primary = Brand, onPrimary = Color.White, primaryContainer = Color(0xFFFFDAD7), onPrimaryContainer = Color(0xFF410003),
    secondary = Color(0xFF3A6EA5), secondaryContainer = Color(0xFFD6E4FF),
    background = Color(0xFFF7F7FA), surface = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFF0F0F4),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFFFFFF),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFFF6B6B), onPrimary = Color(0xFF3B0003), primaryContainer = Color(0xFF7A1518),
    secondary = Color(0xFF9CC3FF), background = Color(0xFF121214), surface = Color(0xFF1C1C1F), surfaceVariant = Color(0xFF2A2A2E),
)

@Composable
fun DocuFlowTheme(content: @Composable () -> Unit) {
    val dark = when (Prefs.themeMode.value) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}

fun typeColor(t: DocType): Color = when (t) {
    DocType.PDF -> Color(0xFFE5383B)
    DocType.WORD -> Color(0xFF2B6CD9)
    DocType.EXCEL -> Color(0xFF1E8E4E)
    DocType.PPT -> Color(0xFFE26A1B)
    DocType.TXT -> Color(0xFF6B7280)
    DocType.IMAGE -> Color(0xFF8E44AD)
    DocType.OTHER -> Color(0xFF6B7280)
}

fun typeLabel(t: DocType): String = when (t) {
    DocType.PDF -> "PDF"; DocType.WORD -> "DOC"; DocType.EXCEL -> "XLS"; DocType.PPT -> "PPT"; DocType.TXT -> "TXT"; DocType.IMAGE -> "IMG"; DocType.OTHER -> "FILE"
}
