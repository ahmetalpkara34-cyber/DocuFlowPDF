package com.docuflow.pdf

import java.util.Locale

/** Tiny two-language helper: Turkish when the device language is Turkish, English otherwise. */
val isTurkish: Boolean get() = Locale.getDefault().language == "tr"

fun t(en: String, tr: String): String = if (isTurkish) tr else en
