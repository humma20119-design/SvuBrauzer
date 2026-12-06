package uz.avtobrauzer

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.method.ScrollingMovementMethod
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.mozilla.geckoview.GeckoView
import java.net.URLEncoder

class MainActivity : AppCompatActivity() {
    private lateinit var gv: GeckoView
    private lateinit var urlE: EditText
    private lateinit var tabsBtn: Button
    private lateinit var progress: ProgressBar
    private lateinit var logView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemInsets(findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0))
        gv = findViewById(R.id.gecko)
        urlE = findViewById(R.id.url)
        tabsBtn = findViewById(R.id.tabs)
        progress = findViewById(R.id.progress)
        logView = findViewById(R.id.log)
        logView.movementMethod = ScrollingMovementMethod()

        Browser.runtime(this)
        Scenarios.installExamples(this)
        if (Browser.tabs.isEmpty()) Browser.newTab(this, url = Browser.HOME)

        Browser.view = gv
        Browser.onChange = { runOnUiThread { render() } }
        AvtoLog.listener = { runOnUiThread { showLog() } }

        urlE.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_GO || id == EditorInfo.IME_ACTION_DONE) { go(); true } else false
        }
        findViewById<Button>(R.id.back).setOnClickListener { Browser.active?.session?.goBack() }
        tabsBtn.setOnClickListener { showTabs() }
        findViewById<Button>(R.id.menu).setOnClickListener { showMenu(it) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val t = Browser.active
                if (t != null && t.canGoBack) t.session.goBack() else moveTaskToBack(true)
            }
        })

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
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
        super.onDestroy()
    }

    private fun render() {
        if (Browser.tabs.isEmpty()) {
            Browser.newTab(this, url = Browser.HOME)
            return
        }
        val t = Browser.active ?: Browser.tabs.last().also { Browser.select(it) }
        // Ochilmagan sessiyani (yangi oyna hali tayyor emas) GeckoView'ga bermaymiz
        if (gv.session !== t.session && t.session.isOpen) {
            gv.releaseSession()
            gv.setSession(t.session)
        }
        if (!urlE.hasFocus()) urlE.setText(t.url)
        tabsBtn.text = Browser.tabs.size.toString()
        progress.visibility = if (t.loading || Runner.running) View.VISIBLE else View.INVISIBLE
    }

    private fun showLog() {
        logView.text = AvtoLog.text()
        if (Runner.running) logView.visibility = View.VISIBLE
        val layout = logView.layout ?: return
        val scroll = layout.getLineTop(logView.lineCount) - logView.height
        logView.scrollTo(0, scroll.coerceAtLeast(0))
    }

    private fun go() {
        val text = urlE.text.toString().trim()
        if (text.isEmpty()) return
        val url = when {
            text.contains("://") || text.startsWith("about:") -> text
            text.contains('.') && !text.contains(' ') -> "https://$text"
            else -> "https://duckduckgo.com/?q=" + URLEncoder.encode(text, "UTF-8")
        }
        val t = Browser.active ?: Browser.newTab(this)
        Browser.navigate(t, url)
        urlE.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(urlE.windowToken, 0)
    }

    private fun showTabs() {
        val tabs = Browser.tabs.toList()
        val labels = tabs.map { (if (it === Browser.active) "● " else "   ") + it.label }.toTypedArray()
        val dlg = AlertDialog.Builder(this)
            .setTitle("Tablar (yopish uchun uzoq bosing)")
            .setItems(labels) { _, i -> Browser.select(tabs[i]) }
            .setPositiveButton("+ Yangi") { _, _ -> Browser.newTab(this, url = Browser.HOME) }
            .setNeutralButton("+ Alohida akkaunt") { _, _ -> askContext() }
            .create()
        dlg.show()
        dlg.listView?.setOnItemLongClickListener { _, _, pos, _ ->
            Browser.close(tabs[pos])
            dlg.dismiss()
            true
        }
    }

    private fun askContext() {
        val e = EditText(this).apply { hint = "Context nomi, masalan: akkaunt2" }
        AlertDialog.Builder(this)
            .setTitle("Alohida cookie/login bilan tab")
            .setView(e)
            .setPositiveButton("Ochish") { _, _ ->
                val name = Scenarios.safeName(e.text.toString()).ifBlank { "ctx${System.currentTimeMillis() % 1000}" }
                Browser.newTab(this, url = Browser.HOME, contextId = name)
            }
            .setNegativeButton("Bekor", null)
            .show()
    }

    private fun showMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        val m = pm.menu
        m.add(0, 1, 0, "Ssenariylar")
        if (Runner.running) m.add(0, 2, 0, "■ Ssenariyni to'xtatish")
        m.add(0, 3, 0, if (logView.visibility == View.VISIBLE) "Jurnalni yashirish" else "Jurnalni ko'rsatish")
        m.add(0, 4, 0, "Jurnalni tozalash")
        m.add(0, 5, 0, if (RemoteService.running) "Masofaviy boshqaruv: o'chirish" else "Masofaviy boshqaruv: yoqish")
        m.add(0, 6, 0, "Masofaviy boshqaruv ma'lumoti")
        m.add(0, 7, 0, "Accessibility sozlamalari")
        m.add(0, 8, 0, "Sahifani yangilash")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> showScenarios()
                2 -> Runner.stop()
                3 -> logView.visibility = if (logView.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                4 -> AvtoLog.clear()
                5 -> toggleRemote()
                6 -> showRemoteInfo()
                7 -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                8 -> Browser.active?.session?.reload()
            }
            true
        }
        pm.show()
    }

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
        val tv = TextView(this).apply {
            setTextIsSelectable(true)
            setPadding(48, 24, 48, 0)
            inputType = InputType.TYPE_NULL
            text = "Holat: ${if (RemoteService.running) "yoqilgan" else "o'chiq"}\n\n" +
                "Manzil: $addr\nToken: $token\n\n" +
                "Surface'dan tekshirish (bir xil Wi-Fi):\n" +
                "curl -H \"X-Token: $token\" $addr/status"
        }
        AlertDialog.Builder(this).setTitle("Masofaviy boshqaruv").setView(tv).setPositiveButton("OK", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
