package com.docuflow.pdf.ai

import com.docuflow.pdf.t
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException

/**
 * Calls Google's Gemini API with the user's own key from Settings. Google offers free keys at
 * aistudio.google.com, so this gives the smarter AI features without paying.
 * Plain HTTPS and JSON: no extra libraries.
 */
object GeminiClient {
    /**
     * Tried in order. The "-latest" names always point to Google's newest Flash models, so the app keeps working
     * when older models are retired; the others are extra fallbacks. Free models are often busy, and when one is
     * busy or out of free quota, another one usually isn't. A model that doesn't exist (any more) is skipped.
     */
    private val MODELS = listOf("gemini-flash-latest", "gemini-flash-lite-latest", "gemini-3.5-flash", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite")
    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/"

    /** Free keys have a per-minute token limit, so very long documents are cut shorter than with Claude. */
    const val MAX_CHARS = 300_000

    /** The answer is streamed, so this is the longest wait for its next piece before trying another model. */
    private const val READ_TIMEOUT_MS = 45_000
    /** After this long, stop trying more models. */
    private const val GIVE_UP_MS = 180_000L

    private sealed class Outcome {
        class Answer(val text: String) : Outcome()
        object Busy : Outcome()
        object Quota : Outcome()
        object Missing : Outcome()
    }

    /** Returns the model's answer as plain text. Throws [AiException] with a message for the user. */
    fun generate(key: String, system: String, prompt: String): String {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .toString()
        val start = System.currentTimeMillis()
        var busy = false; var quota = false
        for (round in 0..1) {
            if (round == 1) {
                // Every model was busy: that is usually over in a few seconds, so try once more.
                if (!busy || quota || System.currentTimeMillis() - start > 60_000) break
                Thread.sleep(3_000)
            }
            for (model in MODELS) {
                if (System.currentTimeMillis() - start > GIVE_UP_MS) break
                when (val r = call(key, model, body)) {
                    is Outcome.Answer -> return r.text
                    Outcome.Busy -> busy = true
                    Outcome.Quota -> quota = true
                    Outcome.Missing -> {}
                }
            }
        }
        throw when {
            quota -> AiException(t("The free Gemini limit is used up for now. Try again in a minute (or tomorrow, if the daily limit is reached).",
                "Ücretsiz Gemini sınırı şimdilik doldu. Bir dakika sonra (günlük sınır dolduysa yarın) tekrar deneyin."), transient = true)
            busy -> AiException(t("Gemini is very busy right now. Try again in a moment.", "Gemini şu anda çok yoğun. Birazdan tekrar deneyin."), transient = true)
            else -> AiException(t("No Gemini model is available for this key.", "Bu anahtarla kullanılabilecek bir Gemini modeli yok."))
        }
    }

    private fun call(key: String, model: String, body: String): Outcome {
        val c = URL("$ENDPOINT$model:streamGenerateContent?alt=sse").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 20_000
            c.readTimeout = READ_TIMEOUT_MS
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Accept", "text/event-stream")
            c.setRequestProperty("x-goog-api-key", key.trim())
            val code = try {
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                c.responseCode
            } catch (e: java.net.SocketTimeoutException) {
                return Outcome.Busy
            } catch (e: UnknownHostException) {
                throw AiException(t("No internet connection.", "İnternet bağlantısı yok."), transient = true)
            } catch (e: ConnectException) {
                throw AiException(t("No internet connection.", "İnternet bağlantısı yok."), transient = true)
            } catch (e: IOException) {
                throw AiException(t("Connection failed: ", "Bağlantı başarısız: ") + (e.message ?: e.javaClass.simpleName), transient = true)
            }
            if (code == 200) return read(c)
            val response = runCatching { c.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull().orEmpty()
            val err = runCatching { JSONObject(response).getJSONObject("error") }.getOrNull()
            val message = err?.optString("message").orEmpty()
            return when {
                code == 401 || (code == 400 && (message.contains("API key", true) || response.contains("API_KEY_INVALID"))) ->
                    throw AiException(t("The Gemini API key is not valid. Check it in Settings.", "Gemini API anahtarı geçerli değil. Ayarlar'dan kontrol edin."))
                code == 429 -> Outcome.Quota
                code == 404 -> Outcome.Missing
                code >= 500 -> Outcome.Busy
                else -> throw AiException(t("Gemini error: ", "Gemini hatası: ") + message.ifEmpty { "$code ${err?.optString("status").orEmpty()}" })
            }
        } finally { c.disconnect() }
    }

    /** Reads the streamed answer: one JSON object per "data:" line. */
    private fun read(c: HttpURLConnection): Outcome {
        val out = StringBuilder()
        var finish = ""; var blocked = false
        try {
            c.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                while (true) {
                    val line = r.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val d = runCatching { JSONObject(line.substring(5).trim()) }.getOrNull() ?: continue
                    if (d.has("error")) {
                        if (out.isEmpty()) return Outcome.Busy
                        throw AiException(t("Gemini stopped in the middle of the answer. Try again.", "Gemini yanıtın ortasında durdu. Tekrar deneyin."), transient = true)
                    }
                    if (d.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty().isNotEmpty()) blocked = true
                    val cand = d.optJSONArray("candidates")?.optJSONObject(0) ?: continue
                    cand.optString("finishReason").takeIf { it.isNotEmpty() }?.let { finish = it }
                    val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: continue
                    for (i in 0 until parts.length()) {
                        val p = parts.optJSONObject(i) ?: continue
                        if (!p.optBoolean("thought")) out.append(p.optString("text"))
                    }
                }
            }
        } catch (e: IOException) {
            if (out.isEmpty()) return Outcome.Busy
            throw AiException(t("Gemini stopped in the middle of the answer. Try again.", "Gemini yanıtın ortasında durdu. Tekrar deneyin."), transient = true)
        }
        val text = out.toString().trim()
        if (text.isEmpty()) {
            if (blocked || finish in setOf("SAFETY", "RECITATION", "PROHIBITED_CONTENT", "SPII", "BLOCKLIST"))
                throw AiException(t("The AI declined this request.", "AI bu isteği yanıtlamayı reddetti."))
            return Outcome.Busy
        }
        return Outcome.Answer(plain(text))
    }

    /** The app shows plain text: drop the Markdown that Gemini sometimes adds anyway. */
    internal fun plain(s: String): String = s.lines().joinToString("\n") { line ->
        line.replace(Regex("^#{1,6}\\s+"), "")
            .replace(Regex("^(\\s*)\\* "), "$1- ")
            .replace("**", "")
    }.trim()
}
