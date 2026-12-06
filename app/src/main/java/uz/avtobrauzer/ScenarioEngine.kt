package uz.avtobrauzer

import android.accessibilityservice.AccessibilityService
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * JSON ssenariylarni bajaruvchi dvigatel.
 * Har bir qadam: { "do": "amal", ...parametrlar, "save": "o'zgaruvchi", "retry": 2, "optional": true }
 */
class ScenarioEngine(
    private val ctx: Context,
    var tab: Tab,
    private val log: (String) -> Unit,
) {
    val vars = LinkedHashMap<String, Any?>()
    val createdTabs = mutableListOf<Tab>()

    private class BreakLoop : Exception()
    private class StopScenario : Exception()

    private val control = setOf("do", "save", "retry", "retryDelay", "optional", "timeout", "waitLoad", "comment")

    suspend fun run(sc: JSONObject) {
        sc.optJSONObject("vars")?.let { o -> o.keys().forEach { k -> vars[k] = o.get(k) } }
        sc.optString("start").takeIf { it.isNotBlank() }?.let { open(t(it), 30000) }
        try {
            runSteps(sc.getJSONArray("steps"))
        } catch (_: StopScenario) {
            log("■ stop qadami")
        }
    }

    fun varsJson(): JSONObject {
        val o = JSONObject()
        vars.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) }
        return o
    }

    private suspend fun runSteps(arr: JSONArray) {
        for (i in 0 until arr.length()) {
            yield() // to'xtatish tugmasi ishlashi uchun
            runStep(arr.getJSONObject(i))
        }
    }

    private suspend fun runStep(s: JSONObject) {
        val retry = s.optInt("retry", 0)
        var attempt = 0
        while (true) {
            try {
                exec(s)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: BreakLoop) {
                throw e
            } catch (e: StopScenario) {
                throw e
            } catch (e: Exception) {
                if (attempt < retry) {
                    attempt++
                    log("  ⟳ qayta urinish $attempt/$retry: ${e.message}")
                    delay(s.optLong("retryDelay", 1000))
                    continue
                }
                if (s.optBoolean("optional")) {
                    log("  ⚠ o'tkazib yuborildi: ${e.message}")
                    return
                }
                throw AutomationException("[${s.optString("do")}] ${e.message}")
            }
        }
    }

    private suspend fun exec(s: JSONObject) {
        val op = s.getString("do")
        val timeout = s.optLong("timeout", 20000)
        when (op) {
            // --- Navigatsiya ---
            "open" -> open(t(s.getString("url")), timeout)
            "back" -> { val n = tab.stopCount; tab.session.goBack(); waitStop(n, timeout) }
            "forward" -> { val n = tab.stopCount; tab.session.goForward(); waitStop(n, timeout) }
            "reload" -> { val n = tab.stopCount; tab.session.reload(); waitStop(n, timeout) }
            "waitLoad" -> waitLoad(timeout)
            "sleep", "wait" -> delay(num(value(s.opt("ms") ?: 1000)).toLong())
            "waitFor" -> waitFor(t(s.getString("sel")), timeout, appear = true)
            "waitGone" -> waitFor(t(s.getString("sel")), timeout, appear = false)
            "userAgent" -> tab.session.settings.userAgentOverride = s.optString("value").ifBlank { null }

            // --- Sahifa bilan ishlash ---
            "click", "type" -> {
                val n = tab.stopCount
                page(op, s, timeout)
                if (s.optBoolean("waitLoad")) waitStop(n, timeout)
            }
            "select", "check", "hover", "focus", "scroll" -> save(s, page(op, s, timeout))
            "read", "readAll", "count", "exists", "info", "html" -> {
                val r = page(op, s, timeout)
                save(s, r)
                log("  $op → ${str(r).take(200)}")
            }
            "js" -> save(s, page("eval", s, timeout))
            "pageJs" -> save(s, page("pageEval", s, timeout))
            "screenshot" -> {
                val path = Browser.screenshot(ctx, tab, t(s.optString("name", "shot")))
                vars[s.optString("save", "screenshot")] = path
                log("  📷 $path")
            }

            // --- O'zgaruvchilar ---
            "set" -> vars[s.getString("var")] = value(s.opt("value"))
            "inc" -> {
                val name = s.getString("var")
                val r = num(vars[name] ?: 0) + s.optDouble("by", 1.0)
                vars[name] = if (r % 1.0 == 0.0) r.toLong() else r
            }
            "append" -> {
                val name = s.getString("var")
                val arr = (vars[name] as? JSONArray) ?: JSONArray().also { vars[name] = it }
                arr.put(value(s.opt("value")) ?: JSONObject.NULL)
            }
            "log" -> log(t(s.optString("text")))
            "notify" -> Notifier.show(ctx, t(s.optString("title", "AvtoBrauzer")), t(s.optString("text")))
            "saveFile" -> {
                val dir = ctx.getExternalFilesDir("out") ?: File(ctx.filesDir, "out")
                val f = File(dir, t(s.getString("name"))).apply { parentFile?.mkdirs() }
                val text = t(s.optString("text"))
                if (s.optBoolean("append")) f.appendText(text + "\n") else f.writeText(text)
                vars[s.optString("save", "file")] = f.absolutePath
            }

            // --- Boshqaruv ---
            "if" -> {
                if (cond(s.getJSONObject("cond"))) runSteps(s.optJSONArray("then") ?: s.optJSONArray("steps") ?: JSONArray())
                else s.optJSONArray("else")?.let { runSteps(it) }
            }
            "repeat" -> {
                val times = num(value(s.opt("times") ?: 1)).toInt()
                val v = s.optString("as", "i")
                try {
                    for (i in 0 until times) {
                        vars[v] = i
                        runSteps(s.getJSONArray("steps"))
                    }
                } catch (_: BreakLoop) {
                }
            }
            "while" -> {
                val max = s.optInt("max", 1000)
                val v = s.optString("as", "i")
                var i = 0
                try {
                    while (i < max && cond(s.getJSONObject("cond"))) {
                        vars[v] = i
                        runSteps(s.getJSONArray("steps"))
                        i++
                    }
                } catch (_: BreakLoop) {
                }
            }
            "forEach" -> {
                val list = toList(value(s.opt("list")))
                val v = s.optString("as", "item")
                try {
                    list.forEachIndexed { i, item ->
                        vars[v] = item
                        vars["${v}_i"] = i
                        runSteps(s.getJSONArray("steps"))
                    }
                } catch (_: BreakLoop) {
                }
            }
            "break" -> throw BreakLoop()
            "stop" -> throw StopScenario()
            "fail" -> throw AutomationException(t(s.optString("text", "fail")))
            "try" -> {
                try {
                    runSteps(s.getJSONArray("steps"))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: BreakLoop) {
                    throw e
                } catch (e: StopScenario) {
                    throw e
                } catch (e: Exception) {
                    vars["error"] = e.message
                    s.optJSONArray("catch")?.let { runSteps(it) }
                }
            }
            "run" -> {
                val name = t(s.getString("name"))
                log("  ↳ '$name' ichki ssenariy")
                runSteps(Scenarios.load(ctx, name).getJSONArray("steps"))
            }

            // --- Tablar ---
            "tab" -> tabOp(s, timeout)

            // --- Tarmoq va cookie (fon skripti) ---
            "block", "unblock", "headers", "cookies", "netlog" -> save(s, BackgroundBridge.cmd(op, args(s), timeout))

            // --- Tizim darajasi (AccessibilityService) ---
            "sysClick" -> {
                if (!a11y().clickText(t(s.getString("text")))) throw AutomationException("Ekranda topilmadi: ${s.getString("text")}")
            }
            "sysTap" -> a11y().tap(num(value(s.opt("x"))).toFloat(), num(value(s.opt("y"))).toFloat())
            "sysSwipe" -> a11y().swipe(
                num(value(s.opt("x1"))).toFloat(), num(value(s.opt("y1"))).toFloat(),
                num(value(s.opt("x2"))).toFloat(), num(value(s.opt("y2"))).toFloat(),
                s.optLong("ms", 300),
            )
            "sysBack" -> a11y().performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            "sysHome" -> a11y().performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            "sysRead" -> {
                val text = a11y().screenText()
                save(s, text)
                log("  ekran → ${text.take(200)}")
            }

            else -> throw AutomationException("Noma'lum amal: $op")
        }
    }

    // ---------------- Yordamchilar ----------------

    private suspend fun page(cmd: String, s: JSONObject, timeout: Long): Any? =
        Browser.cmd(tab, cmd, args(s), timeout)

    private fun save(s: JSONObject, r: Any?) {
        val name = s.optString("save")
        if (name.isNotBlank()) vars[name] = r
    }

    private suspend fun open(url: String, timeout: Long) {
        val n = tab.stopCount
        Browser.navigate(tab, url)
        waitStop(n, timeout)
    }

    private suspend fun waitStop(before: Int, timeout: Long) {
        withTimeoutOrNull(timeout) { while (tab.stopCount <= before) delay(100) }
            ?: throw AutomationException("Sahifa $timeout ms ichida yuklanmadi")
    }

    private suspend fun waitLoad(timeout: Long) {
        if (!tab.loading) {
            val n = tab.stopCount
            withTimeoutOrNull(1500) { while (!tab.loading && tab.stopCount == n) delay(100) }
            if (!tab.loading) return
        }
        waitStop(tab.stopCount, timeout)
    }

    private suspend fun exists(sel: String): Boolean = try {
        truthy(Browser.cmd(tab, "exists", JSONObject().put("sel", sel), 5000))
    } catch (e: AutomationException) {
        false
    }

    private suspend fun waitFor(sel: String, timeout: Long, appear: Boolean) {
        val end = System.currentTimeMillis() + timeout
        while (true) {
            if (exists(sel) == appear) return
            if (System.currentTimeMillis() > end) {
                throw AutomationException("'$sel' ${if (appear) "chiqmadi" else "yo'qolmadi"} ($timeout ms)")
            }
            delay(300)
        }
    }

    private suspend fun tabOp(s: JSONObject, timeout: Long) {
        when (s.optString("action", "new")) {
            "new" -> {
                val nt = Browser.newTab(
                    ctx,
                    contextId = s.optString("context").ifBlank { null },
                    select = Browser.view != null && s.optBoolean("show", true),
                )
                createdTabs += nt
                tab = nt
                s.optString("url").takeIf { it.isNotBlank() }?.let { open(t(it), timeout) }
            }
            "switch" -> {
                val idx = num(value(s.opt("index") ?: 0)).toInt()
                tab = Browser.tabs.getOrNull(idx) ?: throw AutomationException("Tab yo'q: $idx")
                Browser.select(tab)
            }
            "last" -> {
                tab = Browser.tabs.lastOrNull() ?: throw AutomationException("Tab yo'q")
                Browser.select(tab)
            }
            "close" -> {
                val old = tab
                Browser.close(old)
                tab = Browser.active ?: Browser.tabs.lastOrNull() ?: Browser.newTab(ctx, select = Browser.view != null)
            }
            else -> throw AutomationException("tab action: new | switch | last | close")
        }
    }

    private fun a11y(): AutoAccessibilityService = AutoAccessibilityService.instance
        ?: throw AutomationException("Accessibility xizmati yoqilmagan (menyu → Accessibility)")

    private suspend fun cond(c: JSONObject): Boolean = when {
        c.has("exists") -> exists(t(c.getString("exists")))
        c.has("notExists") -> !exists(t(c.getString("notExists")))
        c.has("js") -> truthy(Browser.cmd(tab, "eval", JSONObject().put("code", t(c.getString("js")))))
        c.has("eq") -> c.getJSONArray("eq").let { same(arg(it, 0), arg(it, 1)) }
        c.has("ne") -> c.getJSONArray("ne").let { !same(arg(it, 0), arg(it, 1)) }
        c.has("contains") -> c.getJSONArray("contains").let { str(arg(it, 0)).contains(str(arg(it, 1)), ignoreCase = true) }
        c.has("gt") -> c.getJSONArray("gt").let { num(arg(it, 0)) > num(arg(it, 1)) }
        c.has("lt") -> c.getJSONArray("lt").let { num(arg(it, 0)) < num(arg(it, 1)) }
        c.has("urlContains") -> tab.url.contains(t(c.getString("urlContains")))
        c.has("var") -> truthy(lookup(c.getString("var")))
        c.has("not") -> !cond(c.getJSONObject("not"))
        c.has("and") -> {
            val a = c.getJSONArray("and")
            var r = true
            for (i in 0 until a.length()) if (!cond(a.getJSONObject(i))) { r = false; break }
            r
        }
        c.has("or") -> {
            val a = c.getJSONArray("or")
            var r = false
            for (i in 0 until a.length()) if (cond(a.getJSONObject(i))) { r = true; break }
            r
        }
        else -> throw AutomationException("Noma'lum shart: $c")
    }

    private fun arg(a: JSONArray, i: Int): Any? = value(a.opt(i))

    private fun same(a: Any?, b: Any?): Boolean {
        val x = str(a).trim().replace(',', '.').toDoubleOrNull()
        val y = str(b).trim().replace(',', '.').toDoubleOrNull()
        return if (x != null && y != null) x == y else str(a) == str(b)
    }

    private fun num(v: Any?): Double = when (v) {
        is Number -> v.toDouble()
        else -> str(v).trim().replace(" ", "").replace(',', '.').toDoubleOrNull()
            ?: throw AutomationException("Son emas: '${str(v)}'")
    }

    private fun truthy(v: Any?): Boolean = when (v) {
        null, JSONObject.NULL -> false
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        is String -> v.isNotEmpty() && v != "false" && v != "0"
        is JSONArray -> v.length() > 0
        else -> true
    }

    private fun toList(v: Any?): List<Any?> = when (v) {
        is JSONArray -> (0 until v.length()).map { v.opt(it) }
        is String -> v.lines().filter { it.isNotBlank() }
        null, JSONObject.NULL -> emptyList()
        else -> listOf(v)
    }

    private fun args(s: JSONObject): JSONObject {
        val o = JSONObject()
        for (k in s.keys()) if (k !in control) o.put(k, tplAny(s.get(k)))
        return o
    }

    private fun tplAny(v: Any?): Any? = when (v) {
        is String -> value(v)
        is JSONObject -> JSONObject().also { o -> v.keys().forEach { k -> o.put(k, tplAny(v.get(k))) } }
        is JSONArray -> JSONArray().also { a -> for (i in 0 until v.length()) a.put(tplAny(v.get(i))) }
        else -> v
    }

    // ---- Andozalar: {{nom}}, {{r.sarlavha}}, {{list[0]}}, {{list.length}}, {{soz|url}} ----
    private val tpl = Regex("""\{\{\s*([^}]+?)\s*\}\}""")
    private val single = Regex("""^\{\{\s*([^}|]+?)\s*\}\}$""")
    private val pathToken = Regex("""[^.\[\]]+""")

    /** Matn ichidagi barcha {{...}} larni almashtiradi. */
    fun t(s: String): String = tpl.replace(s) { m ->
        val parts = m.groupValues[1].split('|').map { it.trim() }
        var out = str(lookup(parts[0]))
        for (f in parts.drop(1)) {
            out = when (f) {
                "url" -> URLEncoder.encode(out, "UTF-8")
                "trim" -> out.trim()
                "upper" -> out.uppercase()
                "lower" -> out.lowercase()
                "json" -> JSONObject.quote(out)
                "digits" -> out.filter { it.isDigit() }
                else -> out
            }
        }
        out
    }

    /** Agar butun qiymat bitta {{x}} bo'lsa, asl turini (ro'yxat, son) saqlaydi. */
    private fun value(v: Any?): Any? {
        if (v !is String) return v
        val m = single.matchEntire(v)
        return if (m != null) lookup(m.groupValues[1]) else t(v)
    }

    private fun lookup(path: String): Any? {
        val tokens = pathToken.findAll(path).map { it.value }.toList()
        val first = tokens.firstOrNull() ?: return null
        var cur: Any? = when {
            vars.containsKey(first) -> vars[first]
            first == "url" -> tab.url
            first == "title" -> tab.title
            first == "now" -> System.currentTimeMillis()
            first == "date" -> SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            else -> null
        }
        for (tk in tokens.drop(1)) {
            val c = cur
            cur = when {
                tk == "length" && c is JSONArray -> c.length()
                tk == "length" && c is String -> c.length
                c is JSONArray -> {
                    val i = tk.toIntOrNull()
                    if (i != null) c.opt(if (i < 0) c.length() + i else i) else null
                }
                c is JSONObject -> c.opt(tk)
                else -> null
            }
        }
        return cur
    }

    private fun str(v: Any?): String = when (v) {
        null, JSONObject.NULL -> ""
        is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
        else -> v.toString()
    }
}
