package uz.avtobrauzer

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** Ssenariylarni ishga tushiradi. Bir vaqtda faqat bittasi bajariladi (qolganlari navbat kutadi). */
object Runner {
    private val scope = MainScope()
    private val mutex = Mutex()
    private var current: Job? = null

    val running: Boolean get() = current?.isActive == true

    fun start(ctx: Context, sc: JSONObject, name: String) {
        val app = ctx.applicationContext
        scope.launch { runNow(app, sc, name, newTab = false) }
    }

    fun stop() {
        current?.cancel()
    }

    /** Asosiy oqimda chaqiriladi. Natija: { ok, error?, vars, log }. */
    suspend fun runNow(ctx: Context, sc: JSONObject, name: String, newTab: Boolean): JSONObject = mutex.withLock {
        current = coroutineContext[Job]
        val out = JSONObject().put("name", name)
        val logs = JSONArray()
        val log: (String) -> Unit = { AvtoLog.add(it); logs.put(it) }

        val ctxId = sc.optString("context").ifBlank { null }
        val showUi = Browser.view != null
        val prev = Browser.active
        val tab = if (newTab || ctxId != null || prev == null) {
            Browser.newTab(ctx, contextId = ctxId, select = showUi && !newTab)
        } else {
            prev
        }
        val ownTab = tab !== prev

        val engine = ScenarioEngine(ctx, tab, log)
        log("▶ '$name' boshlandi")
        val t0 = System.currentTimeMillis()
        try {
            engine.run(sc)
            out.put("ok", true)
            log("✔ '$name' tugadi (${(System.currentTimeMillis() - t0) / 1000} s)")
        } catch (e: CancellationException) {
            out.put("ok", false).put("error", "To'xtatildi")
            log("■ '$name' to'xtatildi")
        } catch (e: Exception) {
            out.put("ok", false).put("error", e.message)
            log("✖ '$name' xato: ${e.message}")
            if (sc.optBoolean("notifyOnError", true) && !showUi) {
                Notifier.show(ctx, "Ssenariy xatosi: $name", e.message ?: "")
            }
        } finally {
            if (newTab && !sc.optBoolean("keepTab")) {
                (engine.createdTabs + tab).distinct().forEach { Browser.close(it) }
            } else if (ownTab && sc.optBoolean("closeTab")) {
                Browser.close(tab)
            }
            current = null
        }
        out.put("vars", engine.varsJson()).put("log", logs)
        saveResult(ctx, name, out)
        out
    }

    private fun saveResult(ctx: Context, name: String, out: JSONObject) {
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "results").apply { mkdirs() }
        File(dir, "$name-${stamp()}.json").writeText(out.toString(2))
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(100)?.forEach { it.delete() }
    }
}

/** Ssenariy fayllari: ilova ichidagi files/scenarios papkasidagi json fayllar */
object Scenarios {
    fun dir(ctx: Context) = File(ctx.filesDir, "scenarios").apply { mkdirs() }

    fun list(ctx: Context): List<String> =
        dir(ctx).listFiles { f -> f.name.endsWith(".json") }?.map { it.name.removeSuffix(".json") }?.sorted()
            ?: emptyList()

    fun loadText(ctx: Context, name: String): String {
        val f = File(dir(ctx), "$name.json")
        if (!f.exists()) throw AutomationException("Ssenariy topilmadi: $name")
        return f.readText()
    }

    fun load(ctx: Context, name: String) = JSONObject(loadText(ctx, name))

    /** JSON to'g'riligini tekshirib saqlaydi (xato bo'lsa JSONException). */
    fun save(ctx: Context, name: String, text: String) {
        val o = JSONObject(text)
        if (!o.has("steps")) throw AutomationException("'steps' ro'yxati yo'q")
        File(dir(ctx), "$name.json").writeText(text)
    }

    fun delete(ctx: Context, name: String) {
        File(dir(ctx), "$name.json").delete()
        unschedule(ctx, name)
    }

    fun safeName(s: String) = s.trim().replace(Regex("[^A-Za-z0-9_\\-]"), "_").trim('_')

    fun installExamples(ctx: Context) {
        val prefs = ctx.getSharedPreferences("avto", Context.MODE_PRIVATE)
        if (prefs.getBoolean("examples", false)) return
        ctx.assets.list("scenarios")?.forEach { f ->
            val target = File(dir(ctx), f)
            if (!target.exists()) target.writeText(ctx.assets.open("scenarios/$f").bufferedReader().readText())
        }
        prefs.edit().putBoolean("examples", true).apply()
    }

    fun schedule(ctx: Context, name: String, minutes: Long) {
        val req = PeriodicWorkRequestBuilder<ScenarioWorker>(minutes.coerceAtLeast(15), TimeUnit.MINUTES)
            .setInputData(workDataOf("name" to name))
            .build()
        WorkManager.getInstance(ctx)
            .enqueueUniquePeriodicWork("sc_$name", ExistingPeriodicWorkPolicy.UPDATE, req)
        AvtoLog.add("⏱ '$name' har ${minutes.coerceAtLeast(15)} daqiqada ishlaydi")
    }

    fun unschedule(ctx: Context, name: String) {
        WorkManager.getInstance(ctx).cancelUniqueWork("sc_$name")
    }
}

/** Jadval bo'yicha ishga tushirish (ilova yopiq bo'lsa ham). */
class ScenarioWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val name = inputData.getString("name") ?: return Result.failure()
        val res = withContext(Dispatchers.Main) {
            try {
                Runner.runNow(applicationContext, Scenarios.load(applicationContext, name), name, newTab = true)
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("error", e.message)
            }
        }
        return if (res.optBoolean("ok")) Result.success() else Result.failure()
    }
}
