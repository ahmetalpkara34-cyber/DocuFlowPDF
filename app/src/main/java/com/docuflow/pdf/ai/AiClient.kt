package com.docuflow.pdf.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.errors.RateLimitException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import com.docuflow.pdf.data.Prefs
import com.docuflow.pdf.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class AiAction(val en: String, val tr: String) {
    SUMMARIZE("Summarize", "Özetle"),
    KEY_POINTS("Key points", "Ana noktalar"),
    MIND_MAP("Mind map", "Zihin haritası"),
    TRANSLATE("Translate", "Çevir"),
    OUTLINE("Abstract / outline", "Özet / taslak"),
    REWRITE("Rewrite", "Yeniden yaz"),
    REFINE("Refine", "İyileştir"),
    EXPAND("Expand", "Genişlet"),
    SHORTEN("Shorten", "Kısalt"),
    GRAMMAR("Grammar check", "Dilbilgisi kontrolü"),
    SENSITIVE("Sensitive info check", "Hassas bilgi kontrolü"),
    ASK("Ask a question", "Soru sor");

    val label: String get() = t(en, tr)
}

/** A message for the user. [transient]: the service was busy or unreachable, so trying again later (or on the phone) may work. */
class AiException(msg: String, val transient: Boolean = false) : Exception(msg)

/** Where the AI features run: on the phone (basic), Google Gemini (free key) or Claude (paid key). */
enum class AiProvider { OFFLINE, GEMINI, CLAUDE }

/**
 * Runs AI actions on the online service chosen in Settings: Claude through the official Anthropic Java SDK,
 * or Google Gemini through [GeminiClient], with the user's own key.
 */
object AiClient {
    private const val MODEL = "claude-opus-5-5"
    /** Very large documents are cut to this many characters; the UI tells the user when that happens. */
    const val MAX_CHARS = 600_000

    private var cachedKey: String? = null
    private var client: AnthropicClient? = null

    private const val SYSTEM = "You are a helpful document assistant inside a PDF reader app. Format answers as plain text with simple '-' bullets; do not use Markdown headings or tables."

    private fun client(): AnthropicClient {
        val key = Prefs.apiKey
        if (key.isBlank()) throw AiException(t("Add your Claude API key in Settings first.", "Önce Ayarlar'dan Claude API anahtarınızı ekleyin."))
        if (client == null || cachedKey != key) {
            client = AnthropicOkHttpClient.builder().apiKey(key).build(); cachedKey = key
        }
        return client!!
    }

    private fun instruction(action: AiAction, language: String, question: String): String {
        val reply = t("Reply in English unless asked otherwise.", "Aksi istenmedikçe Türkçe yanıt ver.")
        return when (action) {
            AiAction.SUMMARIZE -> "Summarize the document below in a few clear paragraphs. $reply"
            AiAction.KEY_POINTS -> "Extract the key points of the document below as a concise bulleted list. $reply"
            AiAction.MIND_MAP -> "Create a mind map of the document below as an indented outline: the central topic first, then main branches and sub-branches using '-' bullets and two-space indentation. $reply"
            AiAction.TRANSLATE -> "Translate the document below into $language. Keep the structure and paragraphs. Output only the translation."
            AiAction.OUTLINE -> "Write a short abstract followed by a structured article outline (numbered headings and sub-headings) for the document below. $reply"
            AiAction.REWRITE -> "Rewrite the text below in clear, natural language while keeping its meaning. Keep the original language. Output only the rewritten text."
            AiAction.REFINE -> "Polish the text below: improve clarity, flow and word choice without changing the meaning. Keep the original language. Output only the refined text."
            AiAction.EXPAND -> "Expand the text below with more detail, examples and explanation. Keep the original language and tone. Output only the expanded text."
            AiAction.SHORTEN -> "Shorten the text below to about half its length, keeping every important point. Keep the original language. Output only the shortened text."
            AiAction.GRAMMAR -> "Check the text below for grammar, spelling and punctuation mistakes. List each problem with the original phrase, the correction and a short reason, then give the fully corrected text. $reply"
            AiAction.SENSITIVE -> "Review the document below for sensitive information (personal data such as names with ID or phone numbers, addresses, emails, financial account or card numbers, passwords, health data, confidential business data). List each finding with where it appears and why it is sensitive, and suggest what to redact. If nothing is found, say so. $reply"
            AiAction.ASK -> "Answer the following question using the document below. If the answer is not in the document, say so. Question: $question. $reply"
        }
    }

    data class Result(val text: String, val truncated: Boolean)

    /** Added for the reader's side panel: page references become links that jump to the page. */
    private const val CITE = " When a point comes from a specific page (pages are marked [Page N]), add the page in brackets right after it, like (p. 3)."

    suspend fun run(action: AiAction, documentText: String, language: String = "English", question: String = "", citePages: Boolean = false): Result =
        withContext(Dispatchers.IO) {
            if (documentText.isBlank()) throw AiException(t("This document has no readable text.", "Bu belgede okunabilir metin yok."))
            val provider = Prefs.cloudAi
                ?: throw AiException(t("Add a Gemini or Claude API key in Settings first.", "Önce Ayarlar'dan bir Gemini veya Claude API anahtarı ekleyin."))
            val max = if (provider == AiProvider.GEMINI) GeminiClient.MAX_CHARS else MAX_CHARS
            val truncated = documentText.length > max
            val text = if (truncated) documentText.take(max) else documentText
            val cite = if (citePages && action in setOf(AiAction.SUMMARIZE, AiAction.KEY_POINTS, AiAction.OUTLINE, AiAction.MIND_MAP, AiAction.ASK, AiAction.SENSITIVE)) CITE else ""
            val prompt = "${instruction(action, language, question)}$cite\n\n<document>\n$text\n</document>"
            val out = if (provider == AiProvider.GEMINI) GeminiClient.generate(Prefs.geminiKey, SYSTEM, prompt) else claude(prompt)
            Result(out, truncated)
        }

    /** A plain request with the chosen online service (used to translate a PDF in place). Null when no key is set. */
    suspend fun complete(prompt: String): String? = withContext(Dispatchers.IO) {
        when (Prefs.cloudAi) {
            AiProvider.GEMINI -> GeminiClient.generate(Prefs.geminiKey, "You are a professional translator.", prompt)
            AiProvider.CLAUDE -> claude(prompt)
            else -> null
        }
    }

    private fun claude(prompt: String): String {
            val params = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(16000L)
                .system(SYSTEM)
                .addUserMessage(prompt)
                .fallbacksDefault()
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .build()
            val msg = try {
                client().beta().messages().create(params)
            } catch (e: UnauthorizedException) {
                throw AiException(t("The API key is not valid.", "API anahtarı geçerli değil."))
            } catch (e: RateLimitException) {
                throw AiException(t("Too many requests. Try again in a minute.", "Çok fazla istek. Bir dakika sonra tekrar deneyin."), transient = true)
            } catch (e: AnthropicServiceException) {
                throw AiException(t("AI service error: ", "AI servis hatası: ") + (e.message ?: e.statusCode()), transient = e.statusCode() >= 500)
            } catch (e: AiException) {
                throw e
            } catch (e: Exception) {
                throw AiException(t("Connection failed: ", "Bağlantı başarısız: ") + (e.message ?: e.javaClass.simpleName), transient = true)
            }
            if (msg.stopReason().orElse(null) == BetaStopReason.REFUSAL)
                throw AiException(t("The AI declined this request.", "AI bu isteği yanıtlamayı reddetti."))
            return msg.content().mapNotNull { b -> b.text().map { it.text() }.orElse(null) }.joinToString("\n").trim()
    }
}
