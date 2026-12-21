package com.docuflow.pdf.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class ScrollMode { CONTINUOUS, PAGE }
enum class Orientation { VERTICAL, HORIZONTAL }

data class RecentEntry(val path: String, val time: Long)

/** All persisted state: recents, favorites, bookmarks, last page and settings. */
object Prefs {
    private lateinit var sp: SharedPreferences

    val themeMode = mutableStateOf(ThemeMode.SYSTEM)
    val revision = mutableStateOf(0) // bumped whenever lists change so UI can recompose

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("docuflow", Context.MODE_PRIVATE)
        themeMode.value = runCatching { ThemeMode.valueOf(sp.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM)
    }

    private fun bump() { revision.value++ }

    // ---- settings ----
    fun setTheme(m: ThemeMode) { themeMode.value = m; sp.edit().putString("theme", m.name).apply() }

    /** The Claude (Anthropic) API key. */
    var apiKey: String
        get() = sp.getString("api_key", "") ?: ""
        set(v) = sp.edit().putString("api_key", v.trim()).apply()

    var geminiKey: String
        get() = sp.getString("gemini_key", "") ?: ""
        set(v) = sp.edit().putString("gemini_key", v.trim()).apply()

    var aiProvider: com.docuflow.pdf.ai.AiProvider
        get() = runCatching { com.docuflow.pdf.ai.AiProvider.valueOf(sp.getString("ai_provider", null)!!) }
            .getOrElse { if (apiKey.isNotBlank()) com.docuflow.pdf.ai.AiProvider.CLAUDE else com.docuflow.pdf.ai.AiProvider.OFFLINE }
        set(v) = sp.edit().putString("ai_provider", v.name).apply()

    /** The online AI service to use, or null when AI runs on the phone (no service chosen, or its key is missing). */
    val cloudAi: com.docuflow.pdf.ai.AiProvider?
        get() = when (val p = aiProvider) {
            com.docuflow.pdf.ai.AiProvider.GEMINI -> p.takeIf { geminiKey.isNotBlank() }
            com.docuflow.pdf.ai.AiProvider.CLAUDE -> p.takeIf { apiKey.isNotBlank() }
            com.docuflow.pdf.ai.AiProvider.OFFLINE -> null
        }

    var scrollMode: ScrollMode
        get() = runCatching { ScrollMode.valueOf(sp.getString("scroll", "CONTINUOUS")!!) }.getOrDefault(ScrollMode.CONTINUOUS)
        set(v) = sp.edit().putString("scroll", v.name).apply()

    var orientation: Orientation
        get() = runCatching { Orientation.valueOf(sp.getString("orient", "VERTICAL")!!) }.getOrDefault(Orientation.VERTICAL)
        set(v) = sp.edit().putString("orient", v.name).apply()

    var nightReading: Boolean
        get() = sp.getBoolean("night", false)
        set(v) = sp.edit().putBoolean("night", v).apply()

    var keepScreenOn: Boolean
        get() = sp.getBoolean("screen_on", true)
        set(v) = sp.edit().putBoolean("screen_on", v).apply()

    var sortMode: Int
        get() = sp.getInt("sort", 0)
        set(v) = sp.edit().putInt("sort", v).apply()

    // ---- recents ----
    fun recents(): List<RecentEntry> {
        val arr = JSONArray(sp.getString("recents", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it); RecentEntry(o.getString("p"), o.getLong("t"))
        }
    }

    fun addRecent(path: String) {
        val list = recents().filter { it.path != path }.toMutableList()
        list.add(0, RecentEntry(path, System.currentTimeMillis()))
        val arr = JSONArray()
        list.take(100).forEach { arr.put(JSONObject().put("p", it.path).put("t", it.time)) }
        sp.edit().putString("recents", arr.toString()).apply(); bump()
    }

    fun removeRecent(path: String) {
        val arr = JSONArray()
        recents().filter { it.path != path }.forEach { arr.put(JSONObject().put("p", it.path).put("t", it.time)) }
        sp.edit().putString("recents", arr.toString()).apply(); bump()
    }

    fun clearRecents() { sp.edit().putString("recents", "[]").apply(); bump() }

    // ---- favorites ----
    fun favorites(): Set<String> = sp.getStringSet("favs", emptySet())!!.toSet()
    fun isFavorite(path: String) = path in favorites()
    fun toggleFavorite(path: String) {
        val s = favorites().toMutableSet()
        if (!s.add(path)) s.remove(path)
        sp.edit().putStringSet("favs", s).apply(); bump()
    }

    /** Keeps lists consistent after rename/delete. */
    fun movePath(old: String, new: String?) {
        val favs = favorites().toMutableSet()
        if (favs.remove(old) && new != null) favs.add(new)
        sp.edit().putStringSet("favs", favs).apply()
        val arr = JSONArray()
        recents().forEach {
            if (it.path == old) { if (new != null) arr.put(JSONObject().put("p", new).put("t", it.time)) }
            else arr.put(JSONObject().put("p", it.path).put("t", it.time))
        }
        sp.edit().putString("recents", arr.toString()).apply()
        val bm = bookmarks(old)
        sp.edit().remove("bm_$old").apply()
        if (new != null && bm.isNotEmpty()) sp.edit().putString("bm_$new", bm.joinToString(",")).apply()
        bump()
    }

    // ---- bookmarks (page indices, 0-based) ----
    fun bookmarks(path: String): List<Int> =
        (sp.getString("bm_$path", "") ?: "").split(",").mapNotNull { it.toIntOrNull() }.sorted()

    fun toggleBookmark(path: String, page: Int): Boolean {
        val s = bookmarks(path).toMutableSet()
        val added = s.add(page)
        if (!added) s.remove(page)
        sp.edit().putString("bm_$path", s.sorted().joinToString(",")).apply(); bump()
        return added
    }

    fun allBookmarkedFiles(): List<String> =
        sp.all.keys.filter { it.startsWith("bm_") && bookmarks(it.removePrefix("bm_")).isNotEmpty() }
            .map { it.removePrefix("bm_") }

    // ---- last page ----
    fun lastPage(path: String) = sp.getInt("lp_$path", 0)
    fun setLastPage(path: String, page: Int) = sp.edit().putInt("lp_$path", page).apply()
}
