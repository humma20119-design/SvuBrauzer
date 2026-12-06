package uz.avtobrauzer

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import kotlin.concurrent.thread

/** Fonda ishlaydigan xizmat: telefonni Wi-Fi orqali (masalan, Surface'dan) boshqarish. */
class RemoteService : Service() {
    companion object {
        const val PORT = 8765
        var running = false
            private set
    }

    private var server: RemoteServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notif = Notifier.foreground(this, "Masofaviy boshqaruv: http://${RemoteServer.address()}:$PORT")
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, notif, type)
        if (server == null) {
            server = RemoteServer(applicationContext, PORT, RemoteServer.token(this)).also { it.start() }
        }
        running = true
        return START_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        running = false
        AvtoLog.add("Masofaviy boshqaruv o'chirildi")
        super.onDestroy()
    }
}

/**
 * Juda kichik HTTP server. Har bir so'rovda token kerak: "X-Token: ..." sarlavhasi yoki ?token=...
 *   GET  /status          tablar va holat
 *   GET  /scenarios       saqlangan ssenariylar
 *   POST /run             tanadagi JSON ssenariyni bajaradi, natijani qaytaradi
 *   POST /run/<nom>       saqlangan ssenariyni bajaradi
 *   POST /save/<nom>      tanadagi JSON'ni ssenariy sifatida saqlaydi
 *   POST /stop            bajarilayotganini to'xtatadi
 *   GET  /log             jurnal
 */
class RemoteServer(private val ctx: Context, private val port: Int, private val token: String) {
    companion object {
        fun token(ctx: Context): String {
            val p = ctx.getSharedPreferences("avto", Context.MODE_PRIVATE)
            p.getString("token", null)?.let { return it }
            val chars = "abcdefghjkmnpqrstuvwxyz23456789"
            val rnd = SecureRandom()
            val t = (1..16).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
            p.edit().putString("token", t).apply()
            return t
        }

        fun address(): String = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it is Inet4Address && it.isSiteLocalAddress }
                ?.hostAddress ?: "127.0.0.1"
        } catch (e: Exception) {
            "127.0.0.1"
        }
    }

    private var socket: ServerSocket? = null
    @Volatile private var alive = false

    fun start() {
        alive = true
        thread(name = "avto-server", isDaemon = true) {
            try {
                ServerSocket(port).use { ss ->
                    socket = ss
                    AvtoLog.add("Server ishlayapti: http://${address()}:$port")
                    while (alive) {
                        val c = ss.accept()
                        thread(isDaemon = true) { handle(c) }
                    }
                }
            } catch (e: Exception) {
                if (alive) AvtoLog.add("Server xatosi: ${e.message}")
            }
        }
    }

    fun stop() {
        alive = false
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }

    private fun handle(c: Socket) {
        c.use {
            try {
                val inp = BufferedInputStream(c.getInputStream())
                val reqLine = readLine(inp) ?: return
                val parts = reqLine.split(" ")
                val method = parts[0]
                val rawPath = parts.getOrElse(1) { "/" }
                val headers = HashMap<String, String>()
                while (true) {
                    val l = readLine(inp) ?: break
                    if (l.isEmpty()) break
                    val i = l.indexOf(':')
                    if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
                }
                val len = headers["content-length"]?.toIntOrNull() ?: 0
                val body = ByteArray(len)
                var r = 0
                while (r < len) {
                    val n = inp.read(body, r, len - r)
                    if (n < 0) break
                    r += n
                }
                val path = URLDecoder.decode(rawPath.substringBefore('?'), "UTF-8")
                val qToken = rawPath.substringAfter('?', "").split('&')
                    .firstOrNull { it.startsWith("token=") }?.substringAfter('=')
                if (headers["x-token"] != token && qToken != token) {
                    respond(c, 401, JSONObject().put("error", "token noto'g'ri"))
                    return
                }
                respond(c, 200, route(method, path, String(body, 0, r, Charsets.UTF_8)))
            } catch (e: Exception) {
                try {
                    respond(c, 500, JSONObject().put("error", e.message ?: e.toString()))
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun route(method: String, path: String, body: String): JSONObject = when {
        path == "/status" -> onMain {
            JSONObject()
                .put("running", Runner.running)
                .put("tabs", JSONArray().apply {
                    Browser.tabs.forEach {
                        put(
                            JSONObject().put("id", it.id).put("url", it.url).put("title", it.title)
                                .put("context", it.contextId ?: JSONObject.NULL)
                                .put("active", it === Browser.active)
                        )
                    }
                })
        }
        path == "/scenarios" -> JSONObject().put("scenarios", JSONArray(Scenarios.list(ctx)))
        path == "/log" -> JSONObject().put("log", AvtoLog.text())
        path == "/stop" -> onMain { Runner.stop(); JSONObject().put("ok", true) }
        path == "/run" && method == "POST" -> {
            val sc = JSONObject(body)
            onMain { Runner.runNow(ctx, sc, sc.optString("name", "remote"), newTab = sc.optBoolean("newTab", false)) }
        }
        path.startsWith("/run/") -> {
            val name = path.removePrefix("/run/")
            onMain { Runner.runNow(ctx, Scenarios.load(ctx, name), name, newTab = false) }
        }
        path.startsWith("/save/") && method == "POST" -> {
            val name = Scenarios.safeName(path.removePrefix("/save/"))
            Scenarios.save(ctx, name, body)
            JSONObject().put("ok", true).put("name", name)
        }
        else -> JSONObject().put("error", "Topilmadi: $method $path").put(
            "endpoints",
            JSONArray(listOf("GET /status", "GET /scenarios", "GET /log", "POST /run", "POST /run/<nom>", "POST /save/<nom>", "POST /stop"))
        )
    }

    private fun <T> onMain(block: suspend () -> T): T = runBlocking(Dispatchers.Main) { block() }

    private fun readLine(inp: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = inp.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            if (buf.size() > 16384) break
        }
        return buf.toString("UTF-8")
    }

    private fun respond(c: Socket, code: Int, body: JSONObject) {
        val bytes = body.toString(2).toByteArray(Charsets.UTF_8)
        val status = when (code) {
            200 -> "OK"
            401 -> "Unauthorized"
            else -> "Error"
        }
        val head = "HTTP/1.1 $code $status\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        val o = c.getOutputStream()
        o.write(head.toByteArray(Charsets.UTF_8))
        o.write(bytes)
        o.flush()
    }
}
