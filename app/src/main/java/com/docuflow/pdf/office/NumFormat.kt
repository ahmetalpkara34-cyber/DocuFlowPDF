package com.docuflow.pdf.office

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Formats spreadsheet cell values the way Excel would display them, for the common number and date formats. */
object NumFormat {

    private val builtIn = mapOf(
        0 to "General", 1 to "0", 2 to "0.00", 3 to "#,##0", 4 to "#,##0.00", 9 to "0%", 10 to "0.00%", 11 to "0.00E+00",
        12 to "# ?/?", 13 to "# ??/??", 14 to "yyyy-mm-dd", 15 to "d-mmm-yy", 16 to "d-mmm", 17 to "mmm-yy", 18 to "h:mm AM/PM",
        19 to "h:mm:ss AM/PM", 20 to "h:mm", 21 to "h:mm:ss", 22 to "yyyy-mm-dd h:mm", 37 to "#,##0 ;(#,##0)",
        38 to "#,##0 ;[Red](#,##0)", 39 to "#,##0.00;(#,##0.00)", 40 to "#,##0.00;[Red](#,##0.00)", 45 to "mm:ss",
        46 to "[h]:mm:ss", 47 to "mm:ss.0", 48 to "##0.0E+0", 49 to "@"
    )

    /** Format 14 is "short date in the reader's locale" (Excel shows 15.01.2026 in Turkish, 1/15/2026 in US English). */
    fun builtInFormat(id: Int): String? = if (id == 14) localShortDate() else builtIn[id]

    fun localShortDate(): String {
        val pattern = (java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, Locale.getDefault()) as? SimpleDateFormat)?.toPattern()
            ?: return "yyyy-mm-dd"
        val y = if (pattern.contains("yyyy")) pattern else pattern.replace(Regex("y+"), "yyyy")
        return y.replace('M', 'm').replace("'", "")
    }

    private val rxCache = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    /** Number formatting runs for every cell: compile each pattern once. */
    private fun rx(p: String): Regex = rxCache.getOrPut(p) { Regex(p) }
    private val dateCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val reQuoted = Regex("\"[^\"]*\""); private val reBracket = Regex("\\[[^\\]]*\\]")
    private val reEscaped = Regex("\\\\."); private val rePad = Regex("_.")

    /** Called for every number cell, so the answer is kept per format string. */
    fun isDateFormat(fmt: String): Boolean = dateCache.getOrPut(fmt) { isDateFormatUncached(fmt) }

    private fun isDateFormatUncached(fmt: String): Boolean {
        val f = stripLiterals(fmt).lowercase()
        if (f.contains("general")) return false
        return f.any { it == 'y' || it == 'd' || it == 'h' || it == 's' } || (f.contains('m') && !f.contains('0') && !f.contains('#'))
    }

    private fun stripLiterals(fmt: String): String =
        fmt.replace(reQuoted, "").replace(reBracket, "").replace(reEscaped, "").replace(rePad, "")

    /** Formats [v] with an Excel number format string. */
    fun format(v: Double, fmtIn: String?): String {
        val fmt = fmtIn?.takeIf { it.isNotBlank() } ?: "General"
        if (fmt.equals("General", true) || fmt == "@") return general(v)
        val sections = splitSections(fmt)
        var section = sections[0]; var value = v
        if (v < 0 && sections.size > 1) { section = sections[1]; value = -v }
        else if (v == 0.0 && sections.size > 2) section = sections[2]
        return try {
            if (isDateFormat(section)) formatDate(value, section) else formatNumber(value, section)
        } catch (_: Exception) { general(v) }
    }

    fun general(v: Double): String {
        if (v.isNaN() || v.isInfinite()) return v.toString()
        if (v == Math.floor(v) && Math.abs(v) < 1e15) return v.toLong().toString()
        val abs = Math.abs(v)
        if (abs >= 1e11 || abs < 1e-9) return String.format(Locale.US, "%.5E", v).replace(rx("0+E"), "E").replace(".E", "E")
        // Like Excel's General format in a standard-width cell: at most 11 characters.
        var digits = 10
        while (true) {
            val str = BigDecimal(v).round(java.math.MathContext(digits, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString()
            if (str.length <= 11 || digits <= 1) return str
            digits--
        }
    }

    private fun splitSections(fmt: String): List<String> {
        val out = mutableListOf<String>(); val sb = StringBuilder(); var q = false; var br = false
        for (c in fmt) {
            when {
                c == '"' -> { q = !q; sb.append(c) }
                c == '[' && !q -> { br = true; sb.append(c) }
                c == ']' && !q -> { br = false; sb.append(c) }
                c == ';' && !q && !br -> { out += sb.toString(); sb.clear() }
                else -> sb.append(c)
            }
        }
        out += sb.toString(); return out
    }

    private fun formatNumber(v: Double, section: String): String {
        // Literal prefix/suffix: quoted text, escaped chars and currency codes such as [$€-407].
        val currency = rx("\\[\\$([^\\]-]*)[^\\]]*\\]").find(section)?.groupValues?.get(1) ?: ""
        var s = section.replace(rx("\\[\\$[^\\]]*\\]"), currency.replace("\\", "\\\\").replace("$", "\\$"))
            .replace(rx("\\[[^\\]]*\\]"), "")
        s = s.replace(rx("_."), " ").replace("*", "")
        val core = rx("[#0?,.%E+\\-]*[#0?][#0?,.%E+\\-]*").find(stripQuotes(s)) ?: return general(v)
        val plain = stripQuotes(s)
        val prefix = plain.substring(0, core.range.first)
        val suffix = plain.substring(core.range.last + 1)
        val pattern = core.value
        val percent = pattern.contains('%') || suffix.contains('%')
        var value = if (percent) v * 100 else v
        if (pattern.contains('E')) {
            val dec = pattern.substringAfter('.', "").takeWhile { it == '0' || it == '#' }.length
            return prefix + String.format(Locale.US, "%.${dec}E", value).replace("E", "E+").replace("E+-", "E-") + suffix
        }
        // Trailing commas scale by thousands.
        val numPart = pattern.replace("%", "")
        var scaled = numPart
        while (scaled.endsWith(",")) { value /= 1000; scaled = scaled.dropLast(1) }
        val decimals = scaled.substringAfter('.', "").count { it == '0' || it == '#' || it == '?' }
        val minDec = scaled.substringAfter('.', "").count { it == '0' }
        val grouping = scaled.substringBefore('.').contains(',')
        val minInt = scaled.substringBefore('.').count { it == '0' }.coerceAtLeast(if (scaled.startsWith(".")) 0 else 1)
        val df = DecimalFormat("", DecimalFormatSymbols(Locale.US)).apply {
            isGroupingUsed = grouping; groupingSize = 3
            maximumFractionDigits = decimals; minimumFractionDigits = minDec; minimumIntegerDigits = minInt
            roundingMode = RoundingMode.HALF_UP
        }
        return prefix + df.format(value) + (if (pattern.contains('%')) "%" else "") + suffix
    }

    private fun stripQuotes(s: String): String {
        val sb = StringBuilder(); var i = 0; var q = false
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> q = !q
                c == '\\' && !q && i + 1 < s.length -> { sb.append(s[i + 1]); i++ }
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    /** Converts an Excel serial date (1900 system) to a calendar in UTC. */
    fun serialToCalendar(serial: Double): Calendar {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        c.clear(); c.set(1899, Calendar.DECEMBER, 30)
        val days = Math.floor(serial).toInt()
        val ms = Math.round((serial - days) * 86_400_000.0)
        c.add(Calendar.DAY_OF_MONTH, days)
        c.add(Calendar.MILLISECOND, ms.toInt())
        return c
    }

    private fun formatDate(v: Double, section: String): String {
        // Keep quoted text and escaped characters (e.g. yyyy\-mm\-dd) as literals.
        val literals = mutableListOf<String>()
        val pre = StringBuilder(); var k = 0
        val sec = section.replace(rx("\\[(h+|m+|s+)\\]"), "$1").replace(rx("\\[[^\\]]*\\]"), "")
        while (k < sec.length) {
            val c = sec[k]
            when {
                c == '"' -> { val e = sec.indexOf('"', k + 1).let { if (it < 0) sec.length else it }; literals += sec.substring(k + 1, e); pre.append('\uE000' + literals.lastIndex); k = e }
                c == '\\' && k + 1 < sec.length -> { literals += sec[k + 1].toString(); pre.append('\uE000' + literals.lastIndex); k++ }
                c == '_' && k + 1 < sec.length -> { literals += " "; pre.append('\uE000' + literals.lastIndex); k++ }
                c == '*' -> k++
                else -> pre.append(c)
            }
            k++
        }
        val f = pre.toString()
        val ampm = f.contains("AM/PM", true) || f.contains("A/P", true)
        // Translate Excel tokens to SimpleDateFormat; 'm' is minutes after an hour or before seconds.
        val out = StringBuilder()
        val src = f.replace("AM/PM", "\u0001", true).replace("A/P", "\u0001", true)
        var i = 0; var lastWasHour = false
        while (i < src.length) {
            val c = src[i]; var j = i
            while (j < src.length && src[j].lowercaseChar() == c.lowercaseChar()) j++
            val n = j - i
            when (c.lowercaseChar()) {
                'y' -> { out.append(if (n <= 2) "yy" else "yyyy"); lastWasHour = false }
                'd' -> { out.append(when (n) { 1 -> "d"; 2 -> "dd"; 3 -> "EEE"; else -> "EEEE" }); lastWasHour = false }
                'h' -> { out.append((if (ampm) "h" else "H").repeat(n.coerceAtMost(2))); lastWasHour = true }
                's' -> { out.append("ss".take(n.coerceAtMost(2))); lastWasHour = false }
                'm' -> {
                    val nextIsSec = src.substring(j).trimStart(':', ' ', '.').startsWith("s", true)
                    if (lastWasHour || nextIsSec) out.append(if (n == 1) "m" else "mm")
                    else out.append(when (n) { 1 -> "M"; 2 -> "MM"; 3 -> "MMM"; 4 -> "MMMM"; else -> "MMMMM" })
                    lastWasHour = false
                }
                '\u0001' -> out.append("a")
                '0' -> out.append("S".repeat(n))
                in '\uE000'..'\uE0FF' -> for (x in i until j) out.append("'").append(literals[src[x] - '\uE000'].replace("'", "''")).append("'")
                else -> { if (c.isLetter()) out.append("'").append(src, i, j).append("'") else out.append(src, i, j) }
            }
            i = j
        }
        val sdf = SimpleDateFormat(out.toString(), Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return sdf.format(serialToCalendar(v).time)
    }
}
