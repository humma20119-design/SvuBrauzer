package uz.avtobrauzer

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class AutomationException(msg: String) : Exception(msg)

class Tab(val id: Int, val contextId: String?, val session: GeckoSession, val incognito: Boolean = false) {
    var url = ""
    var title = ""
    var canGoBack = false
    var canGoForward = false
    var progress = 0
    var desktop = false
    var loading = false
    /** Har safar sahifa yuklanib bo'lganda bittaga oshadi. */
    var stopCount = 0
    var port: WebExtension.Port? = null
    var portReady = CompletableDeferred<Unit>()
    val pending = HashMap<Int, Pair<WebExtension.Port, CompletableDeferred<JSONObject>>>()

    val label: String
        get() = (title.ifBlank { url }).take(45) + (contextId?.let { "  [$it]" } ?: "")
}

suspend fun <T> GeckoResult<T>.await(): T? = suspendCancellableCoroutine<T?> { c ->
    accept(
        { v -> if (c.isActive) c.resume(v) },
        { e -> if (c.isActive) c.resumeWithException(e ?: AutomationException("GeckoResult xatosi")) }
    )
}

fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

/** Brauzer yadrosi: bitta GeckoRuntime, tablar, kengaytma bilan aloqa. Faqat asosiy oqimda ishlatiladi. */
object Browser {
    private const val EXT_ID = "avto@avtobrauzer.uz"
    private const val EXT_URI = "resource://android/assets/automation/"
    const val HOME = "https://duckduckgo.com/"

    private var runtime: GeckoRuntime? = null
    var extension: WebExtension? = null
        private set
    val tabs = mutableListOf<Tab>()
    var active: Tab? = null
        private set
    /** Ekrandagi GeckoView (skrinshot uchun). Activity yo'q bo'lsa null. */
    var view: GeckoView? = null
    var onChange: (() -> Unit)? = null

    private var nextTabId = 1
    private var nextReq = 1

    fun runtime(ctx: Context): GeckoRuntime {
        runtime?.let { return it }
        val settings = GeckoRuntimeSettings.Builder()
            .consoleOutput(true)
            .remoteDebuggingEnabled(true)
            .aboutConfigEnabled(true)
            .build()
        val rt = GeckoRuntime.create(ctx.applicationContext, settings)
        runtime = rt
        rt.webExtensionController.ensureBuiltIn(EXT_URI, EXT_ID).accept({ ext ->
            if (ext != null) {
                extension = ext
                ext.setMessageDelegate(BackgroundBridge, "browser")
                tabs.forEach { attachExt(it, ext) }
                AvtoLog.add("Avtomatlashtirish kengaytmasi yuklandi")
            }
        }, { e -> AvtoLog.add("Kengaytma yuklanmadi: ${e?.message}") })
        return rt
    }

    fun newTab(
        ctx: Context,
        url: String? = null,
        contextId: String? = null,
        open: Boolean = true,
        select: Boolean = true,
        incognito: Boolean = false,
    ): Tab {
        val app = ctx.applicationContext
        val rt = runtime(app)
        val sb = GeckoSessionSettings.Builder()
        val ctxId = if (incognito && contextId.isNullOrBlank()) "maxfiy-$nextTabId" else contextId
        if (!ctxId.isNullOrBlank()) sb.contextId(ctxId)
        if (incognito) sb.usePrivateMode(true)
        Features.userAgent.ifBlank { null }?.let { sb.userAgentOverride(it) }
        val session = GeckoSession(sb.build())
        val tab = Tab(nextTabId++, ctxId?.ifBlank { null }, session, incognito)
        setupDelegates(app, tab)
        extension?.let { attachExt(tab, it) }
        tabs.add(tab)
        if (open) session.open(rt)
        if (select) active = tab
        if (url != null) navigate(tab, url)
        changed()
        return tab
    }

    fun navigate(tab: Tab, url: String) {
        tab.session.loadUri(url)
    }

    /** Kompyuter (desktop) versiyasini ochish yoki mobil versiyaga qaytish. */
    fun setDesktop(tab: Tab, on: Boolean) {
        tab.desktop = on
        val st = tab.session.settings
        st.userAgentMode = if (on) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        st.viewportMode = if (on) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        tab.session.reload()
        changed()
    }

    fun select(tab: Tab) {
        active = tab
        changed()
    }

    fun close(tab: Tab) {
        if (!tabs.remove(tab)) return
        tab.pending.values.forEach { it.second.completeExceptionally(AutomationException("Tab yopildi")) }
        tab.pending.clear()
        tab.session.close()
        if (active === tab) active = tabs.lastOrNull()
        changed()
    }

    fun changed() {
        onChange?.invoke()
    }

    private fun setupDelegates(app: Context, tab: Tab) {
        val s = tab.session
        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                tab.url = url
                tab.loading = true
                tab.progress = 5
                tab.port = null
                if (tab.portReady.isCompleted) tab.portReady = CompletableDeferred()
                changed()
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.loading = false
                tab.progress = 100
                tab.stopCount++
                if (success) Features.onPageLoaded(tab)
                changed()
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                tab.progress = progress
                changed()
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                tab.title = title ?: ""
                changed()
            }
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                tab.canGoBack = canGoBack
                changed()
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                tab.canGoForward = canGoForward
                changed()
            }

            // target=_blank va window.open() -> yangi tab (shu context bilan)
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                val t = newTab(app, contextId = tab.contextId, open = false, select = true, incognito = tab.incognito)
                AvtoLog.add("Yangi oyna ochildi: $uri")
                return GeckoResult.fromValue(t.session)
            }
        }
    }

    private fun attachExt(tab: Tab, ext: WebExtension) {
        tab.session.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                tab.port = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val m = message as? JSONObject ?: return
                        when (m.optString("type")) {
                            "res" -> tab.pending.remove(m.optInt("id"))?.second?.complete(m)
                            "log" -> AvtoLog.add("[sahifa] " + m.optString("text"))
                        }
                    }

                    override fun onDisconnect(port: WebExtension.Port) {
                        val dead = tab.pending.filterValues { it.first === port }.keys.toList()
                        dead.forEach {
                            tab.pending.remove(it)?.second?.completeExceptionally(
                                AutomationException("Sahifa yopildi yoki boshqa sahifaga o'tildi")
                            )
                        }
                        if (tab.port === port) {
                            tab.port = null
                            if (tab.portReady.isCompleted) tab.portReady = CompletableDeferred()
                        }
                    }
                })
                if (!tab.portReady.isCompleted) tab.portReady.complete(Unit)
            }
        }, "browser")
    }

    /** Sahifadagi content.js ga buyruq yuborish va javobni kutish. */
    suspend fun cmd(tab: Tab, cmd: String, args: JSONObject = JSONObject(), timeoutMs: Long = 20000): Any? {
        withTimeoutOrNull(timeoutMs) { tab.portReady.await() }
            ?: throw AutomationException("Sahifa tayyor emas (kengaytma ulanmadi): ${tab.url}")
        val port = tab.port ?: throw AutomationException("Sahifa bilan aloqa yo'q")
        val id = nextReq++
        val d = CompletableDeferred<JSONObject>()
        tab.pending[id] = port to d
        args.put("id", id).put("cmd", cmd)
        port.postMessage(args)
        val res = withTimeoutOrNull(timeoutMs) { d.await() }
        tab.pending.remove(id)
        if (res == null) throw AutomationException("'$cmd' $timeoutMs ms ichida javob bermadi")
        if (!res.optBoolean("ok")) throw AutomationException(res.optString("error"))
        return res.opt("result").takeUnless { it == JSONObject.NULL }
    }

    /** Ko'rinib turgan tabdan skrinshot olib, Pictures/AvtoBrauzer ga saqlaydi. */
    suspend fun screenshot(ctx: Context, tab: Tab, name: String): String {
        val v = view ?: throw AutomationException("Skrinshot uchun ilova ekranda ochiq bo'lishi kerak")
        if (active !== tab) {
            select(tab)
            delay(800)
        }
        if (v.session !== tab.session) delay(500)
        val bmp = v.capturePixels().await() ?: throw AutomationException("Rasm olinmadi")
        return saveImage(ctx, bmp, name)
    }

    private fun saveImage(ctx: Context, bmp: Bitmap, name: String): String {
        val fname = "$name-${stamp()}.png"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fname)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AvtoBrauzer")
            }
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw AutomationException("Rasm faylini yaratib bo'lmadi")
            ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return "Pictures/AvtoBrauzer/$fname"
        }
        val f = File(ctx.getExternalFilesDir("screens"), fname)
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f.absolutePath
    }
}

/** Fon skripti (background.js) bilan aloqa: tarmoq va cookie'lar. */
object BackgroundBridge : WebExtension.MessageDelegate {
    private var port: WebExtension.Port? = null
    private var ready = CompletableDeferred<Unit>()
    private val pending = HashMap<Int, CompletableDeferred<JSONObject>>()
    private var nextId = 1

    override fun onConnect(port: WebExtension.Port) {
        this.port = port
        port.setDelegate(object : WebExtension.PortDelegate {
            override fun onPortMessage(message: Any, port: WebExtension.Port) {
                val m = message as? JSONObject ?: return
                when (m.optString("type")) {
                    "res" -> pending.remove(m.optInt("id"))?.complete(m)
                    "net" -> AvtoLog.add(
                        "[tarmoq] " + (if (m.optBoolean("blocked")) "⛔ " else "") +
                            "${m.optString("method")} ${m.optString("kind")} ${m.optString("url").take(160)}"
                    )
                }
            }

            override fun onDisconnect(port: WebExtension.Port) {
                if (this@BackgroundBridge.port === port) {
                    this@BackgroundBridge.port = null
                    ready = CompletableDeferred()
                }
            }
        })
        ready.complete(Unit)
        Features.applyBackground()
    }

    suspend fun cmd(cmd: String, args: JSONObject, timeoutMs: Long = 10000): Any? {
        withTimeoutOrNull(timeoutMs) { ready.await() }
            ?: throw AutomationException("Fon skripti ulanmagan")
        val p = port ?: throw AutomationException("Fon skripti ulanmagan")
        val id = nextId++
        val d = CompletableDeferred<JSONObject>()
        pending[id] = d
        args.put("id", id).put("cmd", cmd)
        p.postMessage(args)
        val res = withTimeoutOrNull(timeoutMs) { d.await() }
        pending.remove(id)
        if (res == null) throw AutomationException("Fon buyrug'i '$cmd' javob bermadi")
        if (!res.optBoolean("ok")) throw AutomationException(res.optString("error"))
        return res.opt("result").takeUnless { it == JSONObject.NULL }
    }
}
