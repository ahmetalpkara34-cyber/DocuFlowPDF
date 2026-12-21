package com.docuflow.pdf.ai

import com.docuflow.pdf.t

/**
 * Translates many short pieces of a document (its paragraphs) and keeps them apart, so each one can be put
 * back in its place on the page. Uses the online service from Settings in batches, or the phone's own
 * translator when there is no key or the service is busy.
 */
object SegmentTranslator {
    private const val BATCH_CHARS = 5000
    private val MARK = Regex("^\\s*⟦(\\d+)⟧\\s?(.*)$")

    class Outcome(val texts: List<String>, val onDevice: Boolean, val note: String?)

    suspend fun translate(segments: List<String>, language: String, progress: (done: Int, total: Int) -> Unit): Outcome {
        val total = segments.size
        val out = segments.toMutableList()
        if (com.docuflow.pdf.data.Prefs.cloudAi != null) {
            try {
                var done = 0
                for (batch in batches(segments)) {
                    val body = batch.joinToString("\n") { i -> "⟦$i⟧ " + segments[i].replace('\n', ' ') }
                    val prompt = "Translate each numbered line below into $language. Keep every ⟦n⟧ marker at the start of its line, " +
                        "translate only the text after it, and output exactly one line per marker, in the same order, with nothing else. " +
                        "Keep numbers, names, codes and e-mail addresses unchanged. If a line is already in $language or cannot be translated, repeat it.\n\n$body"
                    val answer = AiClient.complete(prompt) ?: break
                    val got = HashMap<Int, String>()
                    answer.lines().forEach { l -> MARK.find(l)?.let { m -> got[m.groupValues[1].toInt()] = m.groupValues[2].trim() } }
                    batch.forEach { i -> got[i]?.takeIf { it.isNotBlank() }?.let { out[i] = it } }
                    done += batch.size; progress(done, total)
                }
                return Outcome(out, false, null)
            } catch (e: AiException) {
                if (!e.transient) throw e
                // Busy or offline: finish on the phone.
                val rest = OfflineAi.translateSegments(segments, language) { progress(it, total) }
                return Outcome(rest, true, "${e.message} " + t("Translated on your phone instead.", "Bunun yerine telefonda çevrildi."))
            }
        }
        return Outcome(OfflineAi.translateSegments(segments, language) { progress(it, total) }, true, null)
    }

    private fun batches(segments: List<String>): List<List<Int>> {
        val res = ArrayList<List<Int>>(); var cur = ArrayList<Int>(); var size = 0
        segments.forEachIndexed { i, s ->
            if (cur.isNotEmpty() && size + s.length > BATCH_CHARS) { res += cur; cur = ArrayList(); size = 0 }
            cur += i; size += s.length + 8
        }
        if (cur.isNotEmpty()) res += cur
        return res
    }
}
