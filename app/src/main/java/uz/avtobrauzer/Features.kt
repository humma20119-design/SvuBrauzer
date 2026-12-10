package uz.avtobrauzer

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** SvuBrauzer imkoniyatlari: sozlamalar, xatcho'plar, tarix, user skriptlar, reklama bloklash, tungi rejim. */
object Features {
    private val prefs: SharedPreferences by lazy {
        App.instance.getSharedPreferences("svu", Context.MODE_PRIVATE)
    }
    private val scope = MainScope()

    val ENGINES = listOf(
        "DuckDuckGo" to "https://duckduckgo.com/?q=",
        "Google" to "https://www.google.com/search?q=",
        "Yandex" to "https://yandex.ru/search/?text=",
        "Bing" to "https://www.bing.com/search?q=",
    )

    private val AD_PATTERNS = listOf(
        "*://*.doubleclick.net/*",
        "*://*.googlesyndication.com/*",
        "*://*.googleadservices.com/*",
        "*://*.google-analytics.com/*",
        "*://*.googletagmanager.com/*",
        "*://*.googletagservices.com/*",
        "*://adservice.google.com/*",
        "*://*.adnxs.com/*",
        "*://*.criteo.com/*",
        "*://*.criteo.net/*",
        "*://*.taboola.com/*",
        "*://*.outbrain.com/*",
        "*://*.scorecardresearch.com/*",
        "*://*.amazon-adsystem.com/*",
        "*://*.moatads.com/*",
        "*://*.pubmatic.com/*",
        "*://*.rubiconproject.com/*",
        "*://*.openx.net/*",
        "*://*.adsrvr.org/*",
        "*://*.popads.net/*",
        "*://*.propellerads.com/*",
        "*://*.mgid.com/*",
        "*://an.yandex.ru/*",
        "*://mc.yandex.ru/*",
        "*://*.adfox.ru/*",
        "*://*.adriver.ru/*",
    )

    private const val DARK_ON = """(() => {
  let s = document.getElementById('__svu_dark');
  if (!s) { s = document.createElement('style'); s.id = '__svu_dark'; (document.head || document.documentElement).appendChild(s); }
  s.textContent = 'html{filter:invert(.92) hue-rotate(180deg)!important;background:#fff!important}' +
    'img,video,picture,canvas,iframe,embed,object,[style*="background-image"]{filter:invert(1) hue-rotate(180deg)!important}';
  return true;
})()"""

    private const val DARK_OFF = """(() => {
  const s = document.getElementById('__svu_dark');
  if (s) s.remove();
  return true;
})()"""

    // ---------- Oddiy sozlamalar ----------
    var adblock: Boolean
        get() = prefs.getBoolean("adblock", true)
        set(v) {
            prefs.edit().putBoolean("adblock", v).apply()
            applyBackground()
        }

    var dark: Boolean
        get() = prefs.getBoolean("dark", false)
        set(v) = prefs.edit().putBoolean("dark", v).apply()

    /** Tarmoq so'rovlarini jurnalga yozish (saqlanmaydi). */
    var netlog = false

    var home: String
        get() = prefs.getString("home", null)?.ifBlank { null } ?: Browser.HOME
        set(v) = prefs.edit().putString("home", v.trim()).apply()

    var engine: Int
        get() = prefs.getInt("engine", 0).coerceIn(0, ENGINES.size - 1)
        set(v) = prefs.edit().putInt("engine", v).apply()

    /** Bo'sh bo'lsa standart User-Agent ishlatiladi. Faqat yangi tablarga ta'sir qiladi. */
    var userAgent: String
        get() = prefs.getString("ua", "") ?: ""
        set(v) = prefs.edit().putString("ua", v.trim()).apply()

    fun searchUrl(q: String) = ENGINES[engine].second + URLEncoder.encode(q, "UTF-8")

    /** Manzil satridagi matnni URL'ga aylantiradi. */
    fun toUrl(text: String): String = when {
        text.contains("://") || text.startsWith("about:") || text.startsWith("view-source:") -> text
        text.contains('.') && !text.contains(' ') -> "https://$text"
        else -> searchUrl(text)
    }

    // ---------- JSON ro'yxatlar ----------
    private fun arr(key: String): JSONArray = try {
        JSONArray(prefs.getString(key, "[]"))
    } catch (e: Exception) {
        JSONArray()
    }

    private fun put(key: String, a: JSONArray) = prefs.edit().putString(key, a.toString()).apply()

    data class Item(val title: String, val url: String, val time: Long = 0)

    private fun items(key: String): List<Item> {
        val a = arr(key)
        return (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { Item(it.optString("t"), it.optString("u"), it.optLong("d")) }
        }
    }

    private fun saveItems(key: String, list: List<Item>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("t", it.title).put("u", it.url).put("d", it.time)) }
        put(key, a)
    }

    // Xatcho'plar
    fun bookmarks(): List<Item> = items("bookmarks")

    fun isBookmarked(url: String) = url.isNotBlank() && bookmarks().any { it.url == url }

    /** true — qo'shildi, false — olib tashlandi. */
    fun toggleBookmark(url: String, title: String): Boolean {
        val list = bookmarks().toMutableList()
        val had = list.removeAll { it.url == url }
        if (!had) list.add(0, Item(title.ifBlank { url }, url, System.currentTimeMillis()))
        saveItems("bookmarks", list)
        return !had
    }

    fun removeBookmark(url: String) = saveItems("bookmarks", bookmarks().filter { it.url != url })

    // Tarix
    fun history(): List<Item> = items("history")

    fun addHistory(url: String, title: String) {
        val list = history().toMutableList()
        list.removeAll { it.url == url }
        list.add(0, Item(title.ifBlank { url }, url, System.currentTimeMillis()))
        saveItems("history", list.take(300))
    }

    fun clearHistory() = put("history", JSONArray())

    // ---------- User skriptlar (Tampermonkey'ga o'xshash) ----------
    data class UserScript(val name: String, val match: String, val code: String, val on: Boolean)

    fun scripts(): List<UserScript> {
        val a = arr("scripts")
        return (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let {
                UserScript(it.optString("name"), it.optString("match"), it.optString("code"), it.optBoolean("on", true))
            }
        }
    }

    fun saveScripts(list: List<UserScript>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("name", it.name).put("match", it.match).put("code", it.code).put("on", it.on))
        }
        put("scripts", a)
    }

    /** Andoza: "*" — istalgan belgilar. Bo'sh andoza — barcha saytlar. */
    fun matches(pattern: String, url: String): Boolean {
        val p = pattern.trim()
        if (p.isEmpty() || p == "*") return true
        val re = p.split('*').joinToString(".*") { Regex.escape(it) }
        return Regex(re, RegexOption.IGNORE_CASE).matches(url)
    }

    // ---------- Sahifa bilan ishlash ----------
    /** Fon skripti ulanganda chaqiriladi: reklama bloklash holatini yuboradi. */
    fun applyBackground() {
        scope.launch {
            try {
                BackgroundBridge.cmd(
                    "adblock",
                    JSONObject().put("on", adblock).put("patterns", JSONArray(AD_PATTERNS))
                )
            } catch (e: Exception) {
                AvtoLog.add("Reklama bloklagich: ${e.message}")
            }
        }
    }

    suspend fun blockedCount(): Int =
        (BackgroundBridge.cmd("stats", JSONObject(), 3000) as? Number)?.toInt() ?: 0

    /** Joriy sahifada tungi rejimni yoqish/o'chirish. */
    fun applyDark(tab: Tab?) {
        tab ?: return
        if (!tab.url.startsWith("http")) return
        scope.launch {
            try {
                Browser.cmd(tab, "eval", JSONObject().put("code", if (dark) DARK_ON else DARK_OFF), 8000)
            } catch (e: Exception) {
                AvtoLog.add("Tungi rejim: ${e.message}")
            }
        }
    }

    /** Har bir sahifa yuklanib bo'lganda: tarix, tungi rejim, mos user skriptlar. */
    fun onPageLoaded(tab: Tab) {
        val url = tab.url
        if (!url.startsWith("http")) return
        if (!tab.incognito) addHistory(url, tab.title)
        val codes = mutableListOf<Pair<String, String>>()
        if (dark) codes += "tungi rejim" to DARK_ON
        scripts().filter { it.on && matches(it.match, url) }.forEach { codes += it.name to it.code }
        if (codes.isEmpty()) return
        scope.launch {
            for ((name, code) in codes) {
                try {
                    Browser.cmd(tab, "eval", JSONObject().put("code", code), 10000)
                } catch (e: Exception) {
                    AvtoLog.add("Skript '$name' xatosi: ${e.message}")
                }
            }
        }
    }
}
