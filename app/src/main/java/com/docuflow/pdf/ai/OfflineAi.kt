package com.docuflow.pdf.ai

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.docuflow.pdf.t
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Basic document AI that runs entirely on the phone, with no API key and no account.
 * Summaries and key points pick the most representative sentences from the document (extractive),
 * so they are shorter and plainer than an online model's but never invent anything.
 */
object OfflineAi {
    /** Actions that work without a key. */
    val supported = setOf(AiAction.SUMMARIZE, AiAction.KEY_POINTS, AiAction.MIND_MAP, AiAction.OUTLINE, AiAction.SHORTEN,
        AiAction.TRANSLATE, AiAction.SENSITIVE, AiAction.ASK)

    private val stop = (
        "a an the and or but if then else of to in on at by for with from as is are was were be been being it its this that these those " +
        "there their they them he she his her we our you your i me my not no do does did done have has had can could will would shall should " +
        "may might must also into about over under than more most such which who whom whose what when where why how all any each other some " +
        "only own same so too very just one two per via etc page " +
        "ve veya ile ama fakat ancak de da ki bu şu o bir için gibi kadar daha en çok az olan olarak olan olup ise ya hem ne mi mı mu mü " +
        "her bazı tüm şey sonra önce göre karşı üzere diye değil var yok çünkü eğer yani ayrıca bunu şunu onu bunlar şunlar onlar biz siz ben sen " +
        "olarak olduğu olduğunu sayfa"
        ).split(" ").toSet()

    private fun words(s: String) = Regex("[\\p{L}\\p{N}]+").findAll(s.lowercase(Locale.ROOT)).map { it.value }
        .filter { it.length > 2 && it !in stop && !it.all(Char::isDigit) }
        .map { if (it.length > 6) it.take(6) else it } // crude stemming; helps with Turkish suffixes
        .toList()

    private fun sentences(text: String): List<String> {
        val clean = text.replace(Regex("\\[Page \\d+]"), "\n").replace("\r", "")
        val out = mutableListOf<String>()
        clean.split(Regex("\n\\s*\n")).forEach { para ->
            val joined = para.lines().joinToString(" ") { it.trim() }.replace(Regex("\\s+"), " ").trim()
            if (joined.isEmpty()) return@forEach
            Regex("(?<=[.!?…])\\s+(?=[\\p{Lu}\\d\"“(])").split(joined).forEach { s ->
                val t = s.trim()
                if (t.length in 25..600 && t.count(Char::isLetter) > t.length / 2) out += t
            }
        }
        return out
    }

    private fun rank(sents: List<String>): List<Pair<Int, Double>> {
        val tf = HashMap<String, Int>()
        val bags = sents.map { s -> words(s).also { w -> w.toSet().forEach { tf[it] = (tf[it] ?: 0) + 1 } } }
        val maxTf = (tf.values.maxOrNull() ?: 1).toDouble()
        return sents.indices.map { i ->
            val w = bags[i]
            val content = w.sumOf { (tf[it] ?: 0) / maxTf } / max(4.0, sqrt(w.size.toDouble()) * 2)
            val position = when (i) { 0 -> 0.35; 1 -> 0.2; 2 -> 0.1; else -> 0.0 } // opening sentences usually set out the topic
            i to content + position
        }.sortedByDescending { it.second }
    }

    private fun pick(text: String, count: Int): List<String> {
        val s = sentences(text)
        if (s.isEmpty()) return emptyList()
        val chosen = mutableListOf<Int>()
        for ((i, _) in rank(s)) {
            // Skip near-duplicates.
            val wi = words(s[i]).toSet()
            if (chosen.any { j -> val wj = words(s[j]).toSet(); wi.intersect(wj).size > 0.7 * minOf(wi.size, wj.size) }) continue
            chosen += i
            if (chosen.size >= count) break
        }
        return chosen.sorted().map { s[it] }
    }

    private fun keywords(text: String, n: Int): List<String> {
        val counts = HashMap<String, Int>(); val surface = HashMap<String, String>()
        Regex("[\\p{L}]{4,}").findAll(text).forEach { m ->
            val w = m.value; val k = w.lowercase(Locale.ROOT).let { if (it.length > 6) it.take(6) else it }
            if (k in stop || w.lowercase(Locale.ROOT) in stop) return@forEach
            counts[k] = (counts[k] ?: 0) + 1
            if (surface[k] == null || w.length < surface[k]!!.length) surface[k] = w
        }
        return counts.entries.sortedByDescending { it.value }.take(n).mapNotNull { surface[it.key] }
    }

    fun run(action: AiAction, text: String, language: String, question: String): String {
        val n = sentences(text).size
        return when (action) {
            AiAction.SUMMARIZE -> pick(text, (n / 8).coerceIn(3, 8)).joinToString(" ").ifEmpty { noText() }
            AiAction.SHORTEN -> pick(text, (n / 2).coerceIn(2, 40)).joinToString(" ").ifEmpty { noText() }
            AiAction.KEY_POINTS -> pick(text, (n / 6).coerceIn(3, 10)).joinToString("\n") { "• $it" }.ifEmpty { noText() }
            AiAction.OUTLINE -> outline(text)
            AiAction.MIND_MAP -> mindMap(text)
            AiAction.SENSITIVE -> sensitive(text)
            AiAction.ASK -> ask(text, question)
            AiAction.TRANSLATE -> translate(text, language)
            else -> throw AiException(t("This action needs a Gemini or Claude API key (Settings).", "Bu işlem için Gemini veya Claude API anahtarı gerekir (Ayarlar)."))
        }
    }

    private fun noText() = t("Not enough text to work with.", "Üzerinde çalışılacak yeterli metin yok.")

    private fun outline(text: String): String {
        // Short lines without a full stop are usually headings.
        val heads = text.lines().map { it.trim() }.filter { l ->
            l.length in 3..80 && !l.endsWith(".") && !l.endsWith(",") && l.first().isLetterOrDigit() && l.count(Char::isLetter) > l.length / 2 &&
                (l.first().isUpperCase() || l.first().isDigit()) && l.split(" ").size <= 10
        }.distinct().take(25)
        val abstract = pick(text, 3).joinToString(" ")
        val sb = StringBuilder(t("Abstract", "Özet")).append("\n").append(abstract.ifEmpty { noText() }).append("\n\n")
        sb.append(t("Outline", "Taslak")).append("\n")
        if (heads.size >= 2) heads.forEachIndexed { i, h -> sb.append("${i + 1}. $h\n") }
        else keywords(text, 6).forEachIndexed { i, k -> sb.append("${i + 1}. ${k.replaceFirstChar { it.titlecase() }}\n") }
        return sb.toString().trimEnd()
    }

    private fun mindMap(text: String): String {
        val sents = sentences(text)
        val title = text.lines().map { it.trim() }.firstOrNull { it.length in 3..90 && !it.startsWith("[Page") } ?: t("Document", "Belge")
        val sb = StringBuilder(title).append("\n")
        val used = HashSet<String>()
        keywords(text, 6).forEach { k ->
            sb.append("- ${k.replaceFirstChar { it.titlecase() }}\n")
            val key = k.lowercase(Locale.ROOT).take(6)
            sents.filter { it.lowercase(Locale.ROOT).contains(key) && it !in used }.take(2).forEach { s ->
                used += s
                sb.append("  - ${if (s.length > 110) s.take(107).trimEnd() + "…" else s}\n")
            }
        }
        return sb.toString().trimEnd()
    }

    private fun ask(text: String, question: String): String {
        val q = words(question).toSet()
        if (q.isEmpty()) return t("Please ask a more specific question.", "Lütfen daha belirli bir soru sorun.")
        // Search paragraph by paragraph, remembering the page each came from.
        var page = 0
        val paras = mutableListOf<Pair<Int, String>>()
        text.split(Regex("\n\\s*\n")).forEach { p ->
            Regex("\\[Page (\\d+)]").find(p)?.let { page = it.groupValues[1].toInt() }
            val c = p.replace(Regex("\\[Page \\d+]"), "").lines().joinToString(" ") { it.trim() }.trim()
            if (c.length > 20) paras += page to c
        }
        val df = HashMap<String, Int>(); val bags = paras.map { words(it.second).toSet().also { b -> b.forEach { w -> df[w] = (df[w] ?: 0) + 1 } } }
        val scored = paras.indices.map { i ->
            i to q.sumOf { w -> if (w in bags[i]) ln(1.0 + paras.size.toDouble() / (df[w] ?: 1)) else 0.0 }
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(3)
        if (scored.isEmpty()) return t("I couldn't find anything about that in this document.", "Bu belgede bununla ilgili bir şey bulamadım.")
        val sb = StringBuilder(t("Most relevant passages:", "En ilgili bölümler:")).append("\n\n")
        scored.sortedBy { it.first }.forEach { (i, _) ->
            val (pg, p) = paras[i]
            if (pg > 0) sb.append(t("Page ", "Sayfa ")).append(pg).append(": ")
            sb.append(if (p.length > 700) p.take(697) + "…" else p).append("\n\n")
        }
        return sb.toString().trimEnd()
    }

    private fun sensitive(text: String): String {
        data class Hit(val kind: String, val value: String)
        val hits = mutableListOf<Hit>()
        fun mask(s: String) = if (s.length <= 4) "****" else s.take(2) + "*".repeat((s.length - 4).coerceAtMost(12)) + s.takeLast(2)
        Regex("[\\w.+-]+@[\\w-]+\\.[\\w.-]+").findAll(text).forEach { hits += Hit(t("Email address", "E-posta adresi"), it.value) }
        Regex("\\bTR\\d{2}(?:\\s?\\d{4}){5}\\s?\\d{2}\\b|\\b[A-Z]{2}\\d{2}(?:\\s?[A-Z0-9]{4}){3,7}\\b").findAll(text).forEach { hits += Hit("IBAN", it.value) }
        Regex("\\b(?:\\d[ -]?){13,19}\\b").findAll(text).forEach { m ->
            val d = m.value.filter(Char::isDigit)
            if (d.length in 13..19 && luhn(d)) hits += Hit(t("Payment card number", "Kart numarası"), m.value.trim())
        }
        Regex("\\b[1-9]\\d{10}\\b").findAll(text).forEach { if (tcKimlik(it.value)) hits += Hit(t("Turkish ID number (T.C. Kimlik)", "T.C. Kimlik numarası"), it.value) }
        Regex("(?:\\+\\d{1,3}[\\s.-]?)?\\(?\\d{3}\\)?[\\s.-]?\\d{3}[\\s.-]?\\d{2}[\\s.-]?\\d{2}\\b").findAll(text).forEach { m ->
            val d = m.value.filter(Char::isDigit)
            if (d.length in 10..13 && hits.none { it.value.filter(Char::isDigit).contains(d) }) hits += Hit(t("Phone number", "Telefon numarası"), m.value.trim())
        }
        Regex("(?i)(password|parola|şifre|pin|api[ _-]?key|token)\\s*[:=]\\s*\\S+").findAll(text).forEach { hits += Hit(t("Password or key", "Şifre veya anahtar"), it.value) }
        Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b").findAll(text).forEach { hits += Hit(t("IP address", "IP adresi"), it.value) }
        if (hits.isEmpty()) return t("No common kinds of sensitive data were found (emails, phone numbers, ID, card and IBAN numbers, passwords, IP addresses).\nNote: names, addresses and health details are not checked offline.",
            "Yaygın hassas veri türlerinden hiçbiri bulunmadı (e-posta, telefon, kimlik, kart ve IBAN numarası, şifre, IP adresi).\nNot: isim, adres ve sağlık bilgileri çevrimdışı kontrol edilmez.")
        val sb = StringBuilder(t("Found ${hits.size} item(s) you may want to redact:", "Gizlemek isteyebileceğiniz ${hits.size} öğe bulundu:")).append("\n\n")
        hits.groupBy { it.kind }.forEach { (k, list) ->
            sb.append("• ").append(k).append(" (").append(list.size).append("): ")
            sb.append(list.map { mask(it.value) }.distinct().take(5).joinToString(", ")).append("\n")
        }
        sb.append("\n").append(t("Tip: use Edit → Shape (filled rectangle) to cover them before sharing.", "İpucu: paylaşmadan önce Düzenle → Şekil (dolu dikdörtgen) ile üstlerini kapatın."))
        return sb.toString()
    }

    private fun luhn(d: String): Boolean {
        var sum = 0; var alt = false
        for (i in d.indices.reversed()) { var n = d[i] - '0'; if (alt) { n *= 2; if (n > 9) n -= 9 }; sum += n; alt = !alt }
        return sum % 10 == 0
    }

    private fun tcKimlik(s: String): Boolean {
        val d = s.map { it - '0' }
        if (d.size != 11 || d[0] == 0) return false
        val odd = d[0] + d[2] + d[4] + d[6] + d[8]; val even = d[1] + d[3] + d[5] + d[7]
        return ((odd * 7 - even) % 10 + 10) % 10 == d[9] && d.take(10).sum() % 10 == d[10]
    }

    private val langCodes = mapOf("Turkish" to TranslateLanguage.TURKISH, "English" to TranslateLanguage.ENGLISH, "German" to TranslateLanguage.GERMAN,
        "Spanish" to TranslateLanguage.SPANISH, "French" to TranslateLanguage.FRENCH, "Italian" to TranslateLanguage.ITALIAN,
        "Portuguese" to TranslateLanguage.PORTUGUESE, "Russian" to TranslateLanguage.RUSSIAN, "Arabic" to TranslateLanguage.ARABIC,
        "Chinese (Simplified)" to TranslateLanguage.CHINESE, "Japanese" to TranslateLanguage.JAPANESE, "Korean" to TranslateLanguage.KOREAN,
        "Hindi" to TranslateLanguage.HINDI, "Dutch" to TranslateLanguage.DUTCH, "Polish" to TranslateLanguage.POLISH, "Ukrainian" to TranslateLanguage.UKRAINIAN)

    /** Translates short pieces of text one by one on the phone (for translating a PDF in place). */
    fun translateSegments(segments: List<String>, language: String, onDone: (Int) -> Unit): List<String> {
        val target = langCodes[language] ?: throw AiException(t("This language isn't available offline.", "Bu dil çevrimdışı kullanılamıyor."))
        val sample = segments.joinToString(" ").take(2000)
        val detected = runCatching { Tasks.await(LanguageIdentification.getClient().identifyLanguage(sample), 20, TimeUnit.SECONDS) }.getOrNull()
        val source = detected?.takeIf { it != "und" }?.let { TranslateLanguage.fromLanguageTag(it) } ?: TranslateLanguage.ENGLISH
        if (source == target) return segments
        val tr = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        try {
            try { Tasks.await(tr.downloadModelIfNeeded(DownloadConditions.Builder().build()), 5, TimeUnit.MINUTES) }
            catch (e: Exception) { throw AiException(t("Couldn't download the translation model. Connect to the internet once and try again.", "Çeviri modeli indirilemedi. Bir kez internete bağlanıp tekrar deneyin.")) }
            return segments.mapIndexed { i, seg ->
                (if (seg.isBlank()) seg else runCatching { Tasks.await(tr.translate(seg), 60, TimeUnit.SECONDS) }.getOrDefault(seg)).also { onDone(i + 1) }
            }
        } finally { tr.close() }
    }

    /** On-device translation (Google ML Kit). The first use of a language downloads its model (~30 MB) once. */
    private fun translate(text: String, language: String): String {
        val target = langCodes[language] ?: throw AiException(t("This language isn't available offline.", "Bu dil çevrimdışı kullanılamıyor."))
        val body = text.replace(Regex("\\[Page \\d+]\\n?"), "").take(60_000)
        val detected = runCatching { Tasks.await(LanguageIdentification.getClient().identifyLanguage(body.take(2000)), 20, TimeUnit.SECONDS) }.getOrNull()
        val source = detected?.takeIf { it != "und" }?.let { TranslateLanguage.fromLanguageTag(it) } ?: TranslateLanguage.ENGLISH
        if (source == target) return body
        val tr = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        try {
            try { Tasks.await(tr.downloadModelIfNeeded(DownloadConditions.Builder().build()), 5, TimeUnit.MINUTES) }
            catch (e: Exception) { throw AiException(t("Couldn't download the translation model. Connect to the internet once and try again.", "Çeviri modeli indirilemedi. Bir kez internete bağlanıp tekrar deneyin.")) }
            return body.split(Regex("\n\\s*\n")).joinToString("\n\n") { p ->
                val joined = p.lines().joinToString(" ") { it.trim() }.trim()
                if (joined.isEmpty()) "" else try { Tasks.await(tr.translate(joined), 60, TimeUnit.SECONDS) }
                catch (e: java.util.concurrent.TimeoutException) { throw AiException(t("Translation took too long. Try a shorter document.", "Çeviri çok uzun sürdü. Daha kısa bir belge deneyin.")) }
            }.trim()
        } finally { tr.close() }
    }
}
