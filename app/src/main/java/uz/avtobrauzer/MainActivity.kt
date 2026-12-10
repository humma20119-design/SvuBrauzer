package uz.avtobrauzer

import android.Manifest
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.text.method.ScrollingMovementMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.StorageController

class MainActivity : AppCompatActivity() {
    private lateinit var gv: GeckoView
    private lateinit var urlE: EditText
    private lateinit var secureV: TextView
    private lateinit var ctxTag: TextView
    private lateinit var reloadV: TextView
    private lateinit var tabsV: TextView
    private lateinit var backV: TextView
    private lateinit var fwdV: TextView
    private lateinit var progress: ProgressBar
    private lateinit var logView: TextView
    private lateinit var findBar: View
    private lateinit var findText: EditText
    private lateinit var findCount: TextView

    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemInsets(findViewById<ViewGroup>(android.R.id.content).getChildAt(0))
        gv = findViewById(R.id.gecko)
        urlE = findViewById(R.id.url)
        secureV = findViewById(R.id.secure)
        ctxTag = findViewById(R.id.ctxTag)
        reloadV = findViewById(R.id.reload)
        tabsV = findViewById(R.id.tabs)
        backV = findViewById(R.id.back)
        fwdV = findViewById(R.id.forward)
        progress = findViewById(R.id.progress)
        logView = findViewById(R.id.log)
        findBar = findViewById(R.id.findBar)
        findText = findViewById(R.id.findText)
        findCount = findViewById(R.id.findCount)
        logView.movementMethod = ScrollingMovementMethod()

        Browser.runtime(this)
        Scenarios.installExamples(this)
        if (Browser.tabs.isEmpty()) Browser.newTab(this, url = Features.home)

        Browser.view = gv
        Browser.onChange = { runOnUiThread { render() } }
        AvtoLog.listener = { runOnUiThread { showLog() } }

        urlE.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_GO || id == EditorInfo.IME_ACTION_DONE) {
                go(); true
            } else false
        }
        reloadV.setOnClickListener {
            val t = Browser.active ?: return@setOnClickListener
            if (t.loading) t.session.stop() else t.session.reload()
        }
        secureV.setOnClickListener { showSiteInfo() }
        backV.setOnClickListener { Browser.active?.session?.goBack() }
        fwdV.setOnClickListener { Browser.active?.session?.goForward() }
        findViewById<View>(R.id.home).setOnClickListener { openUrl(Features.home) }
        findViewById<View>(R.id.tools).setOnClickListener { showTools() }
        findViewById<View>(R.id.tabsBox).apply {
            setOnClickListener { showTabs() }
            setOnLongClickListener {
                Browser.newTab(this@MainActivity, url = Features.home)
                toast("Yangi tab")
                true
            }
        }
        setupFind()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val t = Browser.active
                when {
                    findBar.visibility == View.VISIBLE -> closeFind()
                    t != null && t.canGoBack -> t.session.goBack()
                    else -> moveTaskToBack(true)
                }
            }
        })

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        Browser.view = gv
        render()
    }

    override fun onDestroy() {
        if (Browser.view === gv) Browser.view = null
        Browser.onChange = null
        AvtoLog.listener = null
        gv.releaseSession()
        scope.cancel()
        super.onDestroy()
    }

    // ================= Ekranni yangilash =================

    private fun render() {
        if (Browser.tabs.isEmpty()) {
            Browser.newTab(this, url = Features.home)
            return
        }
        val t = Browser.active ?: Browser.tabs.last().also { Browser.select(it) }
        // Ochilmagan sessiyani (yangi oyna hali tayyor emas) GeckoView'ga bermaymiz
        if (gv.session !== t.session && t.session.isOpen) {
            gv.releaseSession()
            gv.setSession(t.session)
        }
        if (!urlE.hasFocus()) urlE.setText(t.url)
        secureV.text = when {
            t.incognito -> "🕶"
            t.url.startsWith("https://") -> "🔒"
            t.url.startsWith("http://") -> "⚠️"
            else -> "🌐"
        }
        val tag = when {
            t.incognito -> "MAXFIY"
            t.contextId != null -> t.contextId
            else -> null
        }
        ctxTag.visibility = if (tag != null) View.VISIBLE else View.GONE
        if (tag != null) {
            ctxTag.text = tag
            ctxTag.setTextColor(Pal.forTab(t))
        }
        tabsV.text = Browser.tabs.size.let { if (it > 99) "∞" else it.toString() }
        backV.alpha = if (t.canGoBack) 1f else 0.35f
        fwdV.alpha = if (t.canGoForward) 1f else 0.35f
        reloadV.text = if (t.loading) "✕" else "⟳"
        when {
            t.loading -> {
                progress.isIndeterminate = false
                progress.progress = t.progress
                progress.visibility = View.VISIBLE
            }
            Runner.running -> {
                progress.isIndeterminate = true
                progress.visibility = View.VISIBLE
            }
            else -> progress.visibility = View.INVISIBLE
        }
    }

    private fun showLog() {
        logView.text = AvtoLog.text()
        if (Runner.running) logView.visibility = View.VISIBLE
        val layout = logView.layout ?: return
        val scroll = layout.getLineTop(logView.lineCount) - logView.height
        logView.scrollTo(0, scroll.coerceAtLeast(0))
    }

    private fun hideKeyboard(v: View) {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun go() {
        val text = urlE.text.toString().trim()
        if (text.isEmpty()) return
        openUrl(Features.toUrl(text))
        urlE.clearFocus()
        hideKeyboard(urlE)
    }

    private fun openUrl(url: String) {
        val t = Browser.active ?: Browser.newTab(this)
        Browser.navigate(t, url)
    }

    // ================= Sahifadan qidirish =================

    private fun setupFind() {
        findText.doAfterTextChanged { find(it?.toString().orEmpty(), 0) }
        findText.setOnEditorActionListener { _, _, _ -> find(null, 0); true }
        findViewById<View>(R.id.findNext).setOnClickListener { find(null, 0) }
        findViewById<View>(R.id.findPrev).setOnClickListener { find(null, GeckoSession.FINDER_FIND_BACKWARDS) }
        findViewById<View>(R.id.findClose).setOnClickListener { closeFind() }
    }

    private fun openFind() {
        findBar.visibility = View.VISIBLE
        findText.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(findText, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeFind() {
        Browser.active?.session?.finder?.clear()
        findText.setText("")
        findCount.text = ""
        findBar.visibility = View.GONE
        hideKeyboard(findText)
    }

    /** text = null bo'lsa keyingi/oldingi moslik. */
    private fun find(text: String?, flags: Int) {
        val t = Browser.active ?: return
        if (text != null && text.isEmpty()) {
            t.session.finder.clear()
            findCount.text = ""
            return
        }
        t.session.finder.find(text, flags).accept({ r ->
            if (r != null) findCount.text = if (r.total > 0) "${r.current}/${r.total}" else "0"
        }, { })
    }

    // ================= ⚡ Asboblar paneli =================

    private fun showTools() {
        val t = Browser.active
        var dlg: Dialog? = null
        fun act(f: () -> Unit): () -> Unit = { dlg?.dismiss(); f() }

        val body = vbox()

        // Joriy sahifa kartasi
        val card = vbox().apply {
            background = rounded(Pal.SURF2, dp(14).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        card.addView(label(t?.title?.ifBlank { null } ?: "Sahifa", 14f, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        card.addView(label(t?.url ?: "", 12f, Pal.SUB).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        val stats = label(if (Features.adblock) "🛡 Reklama bloklash yoqilgan" else "🛡 Reklama bloklash o'chiq", 12f, Pal.GREEN)
        stats.setPadding(0, dp(6), 0, 0)
        if (!Features.adblock) stats.setTextColor(Pal.SUB)
        card.addView(stats)
        body.addView(card)
        if (Features.adblock) scope.launch {
            try {
                val n = Features.blockedCount()
                stats.text = "🛡 $n ta reklama va treker bloklandi"
            } catch (e: Exception) {
            }
        }

        val url = t?.url ?: ""
        body.addView(section("Sahifa"))
        body.addView(grid(4, listOf(
            tile("🔎", "Qidirish", onClick = act { openFind() }),
            tile(if (Features.isBookmarked(url)) "★" else "☆", "Xatcho'p", Features.isBookmarked(url), act { toggleBookmark() }),
            tile("🖥", "Kompyuter rejimi", t?.desktop == true, act { t?.let { Browser.setDesktop(it, !it.desktop) } }),
            tile("📷", "Skrinshot", onClick = act { screenshot() }),
            tile("</>", "Sahifa kodi", onClick = act { viewSource() }),
            tile("🔗", "Nusxalash", onClick = act { copyUrl() }),
            tile("📤", "Ulashish", onClick = act { share() }),
            tile("⟳", "Yangilash", onClick = act { t?.session?.reload() }),
        )))

        body.addView(section("Himoya va akkauntlar"))
        body.addView(grid(4, listOf(
            tile("🛡", "Reklama bloklash", Features.adblock, act {
                Features.adblock = !Features.adblock
                toast(if (Features.adblock) "Reklama bloklash yoqildi" else "Reklama bloklash o'chirildi")
                t?.session?.reload()
            }),
            tile("🌙", "Tungi rejim", Features.dark, act {
                Features.dark = !Features.dark
                Features.applyDark(t)
            }),
            tile("🕶", "Maxfiy tab", onClick = act { Browser.newTab(this, url = Features.home, incognito = true) }),
            tile("👥", "Alohida akkaunt", onClick = act { askContext() }),
            tile("🍪", "Cookie'lar", onClick = act { showCookies() }),
            tile("📡", "Tarmoq kuzatuvi", Features.netlog, act { toggleNetlog() }),
        )))

        body.addView(section("Avtomatlashtirish"))
        body.addView(grid(4, listOfNotNull(
            tile("▶", "Ssenariylar", onClick = act { showScenarios() }),
            if (Runner.running) tile("■", "To'xtatish", true, act { Runner.stop() }) else null,
            tile("📜", "User skriptlar", onClick = act { showScripts() }),
            tile("💻", "JS konsol", onClick = act { showConsole() }),
            tile("🧾", "Jurnal", logView.visibility == View.VISIBLE, act {
                logView.visibility = if (logView.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }),
            tile("📶", "Masofaviy boshqaruv", RemoteService.running, act { toggleRemote() }),
            tile("♿", "Accessibility", onClick = act { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }),
        )))

        body.addView(section("Ilova"))
        body.addView(grid(4, listOf(
            tile("📚", "Xatcho'plar", onClick = act { showBookmarks() }),
            tile("🕘", "Tarix", onClick = act { showHistory() }),
            tile("⚙", "Sozlamalar", onClick = act { showSettings() }),
            tile("ℹ", "Masofaviy ma'lumot", onClick = act { showRemoteInfo() }),
        )))

        dlg = sheet("⚡ SvuBrauzer", body)
    }

    // ================= Tablar =================

    private fun showTabs() {
        var dlg: Dialog? = null
        val list = vbox()
        for (tab in Browser.tabs.toList()) {
            val active = tab === Browser.active
            val row = hbox().apply {
                background = rounded(
                    if (active) Pal.ACC_DIM else Pal.SURF2, dp(14).toFloat(),
                    Pal.ACC, if (active) dp(1) else 0
                )
                setPadding(dp(12), dp(10), dp(4), dp(10))
                isClickable = true
                setOnClickListener {
                    Browser.select(tab)
                    dlg?.dismiss()
                }
            }
            val dot = View(this).apply {
                background = rounded(Pal.forTab(tab), dp(5).toFloat())
            }
            row.addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(10) })
            val texts = vbox()
            texts.addView(label(tab.title.ifBlank { tab.url.ifBlank { "Yangi tab" } }, 14f, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            val host = Uri.parse(tab.url).host ?: tab.url
            val extra = buildString {
                append(host)
                if (tab.incognito) append(" · maxfiy")
                else if (tab.contextId != null) append(" · ").append(tab.contextId)
                if (tab.desktop) append(" · 🖥")
            }
            texts.addView(label(extra, 12f, Pal.SUB).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(label("✕", 18f, Pal.SUB).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setOnClickListener {
                    Browser.close(tab)
                    dlg?.dismiss()
                    if (Browser.tabs.size > 1) showTabs()
                }
            })
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, dp(4), 0, dp(4))
            })
        }

        val footer = hbox()
        fun add(v: View) = footer.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        })
        add(pill("＋ Yangi", Pal.ACC) { dlg?.dismiss(); Browser.newTab(this, url = Features.home) })
        add(pill("👥 Akkaunt") { dlg?.dismiss(); askContext() })
        add(pill("🕶 Maxfiy") { dlg?.dismiss(); Browser.newTab(this, url = Features.home, incognito = true) })
        add(pill("🗑", fg = Pal.RED) {
            dlg?.dismiss()
            AlertDialog.Builder(this)
                .setTitle("Barcha tablar yopilsinmi?")
                .setPositiveButton("Yopish") { _, _ -> Browser.tabs.toList().forEach { Browser.close(it) } }
                .setNegativeButton("Bekor", null)
                .show()
        })

        dlg = sheet("Tablar (${Browser.tabs.size})", list, footer)
    }

    private fun askContext() {
        val e = EditText(this).apply { hint = "Akkaunt nomi, masalan: akkaunt2" }
        AlertDialog.Builder(this)
            .setTitle("Alohida cookie/login bilan tab")
            .setMessage("Bir xil nomdagi tablar bitta akkauntni bo'lishadi.")
            .setView(padded(e))
            .setPositiveButton("Ochish") { _, _ ->
                val name = Scenarios.safeName(e.text.toString()).ifBlank { "ctx${System.currentTimeMillis() % 1000}" }
                Browser.newTab(this, url = Features.home, contextId = name)
            }
            .setNegativeButton("Bekor", null)
            .show()
    }

    // ================= Sahifa amallari =================

    private fun showSiteInfo() {
        val t = Browser.active ?: return
        val msg = buildString {
            append(t.url).append("\n\n")
            append(if (t.url.startsWith("https://")) "🔒 Shifrlangan ulanish (HTTPS)" else "⚠️ Ulanish shifrlanmagan").append("\n")
            append("Akkaunt: ").append(if (t.incognito) "maxfiy" else t.contextId ?: "asosiy").append("\n")
            append("Rejim: ").append(if (t.desktop) "kompyuter" else "mobil")
        }
        AlertDialog.Builder(this).setTitle(t.title.ifBlank { "Sayt" }).setMessage(msg)
            .setPositiveButton("OK", null)
            .setNeutralButton("Cookie'lar") { _, _ -> showCookies() }
            .show()
    }

    private fun toggleBookmark() {
        val t = Browser.active ?: return
        if (!t.url.startsWith("http")) return toast("Bu sahifani saqlab bo'lmaydi")
        val added = Features.toggleBookmark(t.url, t.title)
        toast(if (added) "★ Xatcho'pga qo'shildi" else "Xatcho'pdan olib tashlandi")
    }

    private fun screenshot() {
        val t = Browser.active ?: return
        scope.launch {
            try {
                val path = Browser.screenshot(this@MainActivity, t, "svu")
                toast("Saqlandi: $path")
            } catch (e: Exception) {
                toast("Skrinshot xatosi: ${e.message}")
            }
        }
    }

    private fun viewSource() {
        val t = Browser.active ?: return
        if (!t.url.startsWith("http")) return toast("Bu sahifaning kodi ochilmaydi")
        Browser.newTab(this, url = "view-source:" + t.url, contextId = t.contextId, incognito = t.incognito)
    }

    private fun copyUrl() {
        val t = Browser.active ?: return
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", t.url))
        toast("Manzil nusxalandi")
    }

    private fun share() {
        val t = Browser.active ?: return
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, t.url)
            putExtra(Intent.EXTRA_SUBJECT, t.title)
        }
        startActivity(Intent.createChooser(i, "Ulashish"))
    }

    private fun showCookies() {
        val t = Browser.active ?: return
        if (!t.url.startsWith("http")) return toast("Bu sahifada cookie yo'q")
        if (t.contextId != null) toast("Diqqat: cookie'lar asosiy akkaunt uchun ko'rsatiladi")
        scope.launch {
            try {
                val res = BackgroundBridge.cmd("cookies", JSONObject().put("action", "get").put("url", t.url)) as? JSONArray
                    ?: JSONArray()
                val text = if (res.length() == 0) "Cookie topilmadi" else (0 until res.length()).joinToString("\n\n") { i ->
                    val c = res.getJSONObject(i)
                    "${c.optString("name")} = ${c.optString("value").take(80)}\n   ${c.optString("domain")}${c.optString("path")}"
                }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Cookie'lar (${res.length()})")
                    .setView(selectableText(text))
                    .setPositiveButton("Yopish", null)
                    .setNegativeButton("🗑 Tozalash") { _, _ ->
                        scope.launch {
                            try {
                                val n = BackgroundBridge.cmd("cookies", JSONObject().put("action", "clear").put("url", t.url))
                                toast("$n ta cookie o'chirildi")
                                t.session.reload()
                            } catch (e: Exception) {
                                toast("Xato: ${e.message}")
                            }
                        }
                    }
                    .show()
            } catch (e: Exception) {
                toast("Cookie'lar o'qilmadi: ${e.message}")
            }
        }
    }

    private fun toggleNetlog() {
        Features.netlog = !Features.netlog
        val on = Features.netlog
        if (on) logView.visibility = View.VISIBLE
        scope.launch {
            try {
                BackgroundBridge.cmd("netlog", JSONObject().put("on", on))
                toast(if (on) "Tarmoq so'rovlari jurnalga yoziladi" else "Tarmoq kuzatuvi o'chirildi")
            } catch (e: Exception) {
                toast("Xato: ${e.message}")
            }
        }
    }

    // ================= Xatcho'plar va tarix =================

    private fun showBookmarks() {
        val list = Features.bookmarks()
        if (list.isEmpty()) return toast("Xatcho'plar yo'q. ⚡ → ☆ bilan qo'shing")
        val dlg = AlertDialog.Builder(this)
            .setTitle("📚 Xatcho'plar (o'chirish — uzoq bosing)")
            .setItems(list.map { it.title.take(60) }.toTypedArray()) { _, i -> openUrl(list[i].url) }
            .setNegativeButton("Yopish", null)
            .create()
        dlg.show()
        dlg.listView?.setOnItemLongClickListener { _, _, pos, _ ->
            Features.removeBookmark(list[pos].url)
            dlg.dismiss()
            toast("O'chirildi")
            true
        }
    }

    private fun showHistory() {
        val list = Features.history()
        if (list.isEmpty()) return toast("Tarix bo'sh")
        AlertDialog.Builder(this)
            .setTitle("🕘 Tarix")
            .setItems(list.map { it.title.take(60) + "\n" + (Uri.parse(it.url).host ?: "") }.toTypedArray()) { _, i ->
                openUrl(list[i].url)
            }
            .setPositiveButton("Yopish", null)
            .setNegativeButton("🗑 Tozalash") { _, _ ->
                Features.clearHistory()
                toast("Tarix tozalandi")
            }
            .show()
    }

    // ================= User skriptlar =================

    private fun showScripts() {
        val list = Features.scripts()
        val labels = list.map { (if (it.on) "✅ " else "⏸ ") + it.name + "\n     " + it.match.ifBlank { "barcha saytlar" } }
        val dlg = AlertDialog.Builder(this)
            .setTitle("📜 User skriptlar")
            .setMessage(if (list.isEmpty()) "Har bir sahifa ochilganda avtomatik ishlaydigan JS kodlar.\nBosish — tahrirlash, uzoq bosish — yoqish/o'chirish." else null)
            .setItems(labels.toTypedArray()) { _, i -> editScript(i) }
            .setPositiveButton("＋ Yangi") { _, _ -> editScript(-1) }
            .setNegativeButton("Yopish", null)
            .create()
        dlg.show()
        dlg.listView?.setOnItemLongClickListener { _, _, pos, _ ->
            val l = Features.scripts().toMutableList()
            l[pos] = l[pos].copy(on = !l[pos].on)
            Features.saveScripts(l)
            dlg.dismiss()
            showScripts()
            true
        }
    }

    private fun editScript(index: Int) {
        val old = Features.scripts().getOrNull(index)
        val nameE = EditText(this).apply { hint = "Nomi"; setText(old?.name ?: "") }
        val matchE = EditText(this).apply {
            hint = "Sayt andozasi, masalan: *kundalik.com*"
            setText(old?.match ?: "")
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val codeE = codeEditor(old?.code ?: "// Masalan:\ndocument.querySelectorAll('.reklama').forEach(e => e.remove());")
        val box = vbox().apply {
            addView(nameE)
            addView(matchE)
            addView(codeE)
        }
        val b = AlertDialog.Builder(this)
            .setTitle(if (old == null) "Yangi user skript" else "Skriptni tahrirlash")
            .setView(padded(ScrollView(this).apply { addView(box) }))
            .setPositiveButton("Saqlash") { _, _ ->
                val name = nameE.text.toString().trim().ifBlank { "skript${System.currentTimeMillis() % 1000}" }
                val s = Features.UserScript(name, matchE.text.toString().trim(), codeE.text.toString(), old?.on ?: true)
                val l = Features.scripts().toMutableList()
                if (old == null) l.add(s) else l[index] = s
                Features.saveScripts(l)
                toast("Saqlandi. Keyingi sahifa yuklanishida ishlaydi")
            }
            .setNegativeButton("Bekor", null)
        if (old != null) b.setNeutralButton("🗑 O'chirish") { _, _ ->
            val l = Features.scripts().toMutableList()
            l.removeAt(index)
            Features.saveScripts(l)
            toast("O'chirildi")
        }
        b.show()
    }

    // ================= JS konsol =================

    private fun showConsole() {
        val t = Browser.active ?: return
        val codeE = codeEditor("document.title")
        val out = selectableText("Natija shu yerda chiqadi").apply { setPadding(0, dp(10), 0, 0) }
        val box = vbox().apply {
            addView(codeE)
            addView(out)
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("💻 JS konsol")
            .setView(padded(ScrollView(this).apply { addView(box) }))
            .setPositiveButton("▶ Bajarish", null)
            .setNeutralButton("Sahifa muhitida", null)
            .setNegativeButton("Yopish", null)
            .create()
        dlg.show()
        fun run(cmd: String) {
            out.text = "…"
            scope.launch {
                out.text = try {
                    val r = Browser.cmd(t, cmd, JSONObject().put("code", codeE.text.toString()), 15000)
                    when (r) {
                        null -> "undefined / null"
                        is JSONObject -> r.toString(2)
                        is JSONArray -> r.toString(2)
                        else -> r.toString()
                    }
                } catch (e: Exception) {
                    "✖ " + e.message
                }
            }
        }
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { run("eval") }
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { run("pageEval") }
    }

    // ================= Sozlamalar =================

    private fun showSettings() {
        val box = vbox()
        box.addView(label("Bosh sahifa", 13f, Pal.SUB))
        val homeE = EditText(this).apply {
            setText(Features.home)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = true
        }
        box.addView(homeE)

        box.addView(label("Qidiruv tizimi", 13f, Pal.SUB).apply { setPadding(0, dp(12), 0, 0) })
        val rg = RadioGroup(this)
        Features.ENGINES.forEachIndexed { i, (name, _) ->
            rg.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = name
                tag = i
                isChecked = i == Features.engine
            })
        }
        box.addView(rg)

        box.addView(label("User-Agent (bo'sh — standart; yangi tablarga ta'sir qiladi)", 13f, Pal.SUB).apply {
            setPadding(0, dp(12), 0, 0)
        })
        val uaE = EditText(this).apply {
            setText(Features.userAgent)
            hint = "Mozilla/5.0 ..."
            textSize = 12f
        }
        box.addView(uaE)

        box.addView(pill("🗑 Barcha sayt ma'lumotlarini tozalash", fg = Pal.RED) { confirmClearData() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(16)
        })
        box.addView(label("SvuBrauzer 0.2 · GeckoView", 11f, Pal.SUB).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        })

        AlertDialog.Builder(this)
            .setTitle("⚙ Sozlamalar")
            .setView(padded(ScrollView(this).apply { addView(box) }))
            .setPositiveButton("Saqlash") { _, _ ->
                Features.home = homeE.text.toString().trim().ifBlank { Browser.HOME }.let { Features.toUrl(it) }
                rg.findViewById<RadioButton>(rg.checkedRadioButtonId)?.let { Features.engine = it.tag as Int }
                Features.userAgent = uaE.text.toString()
                toast("Saqlandi")
            }
            .setNegativeButton("Bekor", null)
            .show()
    }

    private fun confirmClearData() {
        AlertDialog.Builder(this)
            .setTitle("Hamma narsa tozalansinmi?")
            .setMessage("Barcha saytlardagi cookie, login, kesh va saqlangan ma'lumotlar o'chadi. Hamma akkauntlardan chiqib ketasiz.")
            .setPositiveButton("Tozalash") { _, _ ->
                Browser.runtime(this).storageController.clearData(StorageController.ClearFlags.ALL)
                    .accept({ toast("Tozalandi") }, { e -> toast("Xato: ${e?.message}") })
            }
            .setNegativeButton("Bekor", null)
            .show()
    }

    // ================= Ssenariylar va masofaviy boshqaruv =================

    private fun showScenarios() {
        val names = Scenarios.list(this)
        val items = (names.map { "▶  $it" } + "＋ Yangi ssenariy").toTypedArray()
        val dlg = AlertDialog.Builder(this)
            .setTitle("Ssenariylar (tahrirlash uchun uzoq bosing)")
            .setItems(items) { _, i ->
                if (i == names.size) openEditor(null)
                else {
                    logView.visibility = View.VISIBLE
                    try {
                        Runner.start(this, Scenarios.load(this, names[i]), names[i])
                    } catch (e: Exception) {
                        toast("Xato: ${e.message}")
                    }
                }
            }
            .setNegativeButton("Yopish", null)
            .create()
        dlg.show()
        dlg.listView?.setOnItemLongClickListener { _, _, pos, _ ->
            dlg.dismiss()
            openEditor(names.getOrNull(pos))
            true
        }
    }

    private fun openEditor(name: String?) {
        startActivity(Intent(this, ScenarioActivity::class.java).apply { if (name != null) putExtra("name", name) })
    }

    private fun toggleRemote() {
        val i = Intent(this, RemoteService::class.java)
        if (RemoteService.running) stopService(i)
        else {
            ContextCompat.startForegroundService(this, i)
            gv.postDelayed({ showRemoteInfo() }, 600)
        }
    }

    private fun showRemoteInfo() {
        val addr = "http://${RemoteServer.address()}:${RemoteService.PORT}"
        val token = RemoteServer.token(this)
        val text = "Holat: ${if (RemoteService.running) "yoqilgan" else "o'chiq"}\n\n" +
            "Manzil: $addr\nToken: $token\n\n" +
            "Surface'dan tekshirish (bir xil Wi-Fi):\n" +
            "curl -H \"X-Token: $token\" $addr/status"
        AlertDialog.Builder(this).setTitle("Masofaviy boshqaruv").setView(selectableText(text))
            .setPositiveButton("OK", null).show()
    }

    // ================= Yordamchilar =================

    private fun padded(v: View): View = LinearLayout(this).apply {
        setPadding(dp(20), dp(8), dp(20), 0)
        addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun selectableText(s: String) = TextView(this).apply {
        text = s
        setTextIsSelectable(true)
        textSize = 13f
        setPadding(dp(20), dp(12), dp(20), 0)
    }

    private fun codeEditor(initial: String) = EditText(this).apply {
        setText(initial)
        typeface = Typeface.MONOSPACE
        textSize = 13f
        minLines = 6
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setHorizontallyScrolling(false)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
