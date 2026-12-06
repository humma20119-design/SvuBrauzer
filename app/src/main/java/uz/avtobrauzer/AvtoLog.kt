package uz.avtobrauzer

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ilova ichidagi umumiy jurnal (pastdagi qora panelda ko'rinadi). */
object AvtoLog {
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    var listener: (() -> Unit)? = null

    @Synchronized
    fun add(s: String) {
        lines.addLast("${fmt.format(Date())} $s")
        while (lines.size > 600) lines.removeFirst()
        android.util.Log.i("AvtoBrauzer", s)
        listener?.invoke()
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    @Synchronized
    fun clear() {
        lines.clear()
        listener?.invoke()
    }
}
