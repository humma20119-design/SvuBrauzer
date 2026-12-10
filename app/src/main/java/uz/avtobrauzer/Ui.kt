package uz.avtobrauzer

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** SvuBrauzer ranglari (qorong'i mavzu). */
object Pal {
    val BG = Color.parseColor("#0F1115")
    val SURF = Color.parseColor("#181C24")
    val SURF2 = Color.parseColor("#232834")
    val ACC = Color.parseColor("#4F8CFF")
    val ACC_DIM = Color.parseColor("#1C3566")
    val TXT = Color.parseColor("#E8EAF0")
    val SUB = Color.parseColor("#9AA3B2")
    val RED = Color.parseColor("#E5534B")
    val GREEN = Color.parseColor("#3FB97A")
    val PURPLE = Color.parseColor("#A970FF")
    private val CTX = listOf("#F5A524", "#3FB97A", "#E5534B", "#17C3B2", "#FF7AB6", "#C2D94C")
        .map { Color.parseColor(it) }

    fun forTab(t: Tab): Int = when {
        t.incognito -> PURPLE
        t.contextId == null -> ACC
        else -> CTX[(t.contextId.hashCode() and 0x7fffffff) % CTX.size]
    }
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun rounded(color: Int, radius: Float, strokeColor: Int = 0, strokeW: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
    if (strokeW > 0) setStroke(strokeW, strokeColor)
}

fun Context.label(text: CharSequence, size: Float = 14f, color: Int = Pal.TXT, bold: Boolean = false) =
    TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

fun Context.vbox() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.hbox() = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

/** Panel ichidagi bitta katakcha: belgi + nom. Faol bo'lsa ko'k rangda. */
fun Context.tile(icon: String, text: String, active: Boolean = false, onClick: () -> Unit): View =
    vbox().apply {
        gravity = Gravity.CENTER
        background = rounded(
            if (active) Pal.ACC_DIM else Pal.SURF2, dp(14).toFloat(),
            Pal.ACC, if (active) dp(1) else 0
        )
        setPadding(dp(4), dp(8), dp(4), dp(6))
        addView(label(icon, 21f).apply { gravity = Gravity.CENTER })
        addView(label(text, 10.5f, if (active) Pal.TXT else Pal.SUB).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(0, dp(3), 0, 0)
        })
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

/** Katakchalarni ustunlarga joylaydi. */
fun Context.grid(cols: Int, items: List<View>): LinearLayout {
    val col = vbox()
    items.chunked(cols).forEach { rowItems ->
        val row = hbox()
        for (i in 0 until cols) {
            val v = rowItems.getOrNull(i) ?: View(this)
            row.addView(v, LinearLayout.LayoutParams(0, dp(74), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        col.addView(row)
    }
    return col
}

fun Context.section(title: String) = label(title.uppercase(), 11f, Pal.SUB, bold = true).apply {
    letterSpacing = 0.08f
    setPadding(dp(4), dp(14), 0, dp(4))
}

fun Context.pill(text: String, bg: Int = Pal.SURF2, fg: Int = Pal.TXT, onClick: () -> Unit) =
    label(text, 13f, fg, bold = true).apply {
        gravity = Gravity.CENTER
        background = rounded(bg, dp(20).toFloat())
        setPadding(dp(10), dp(10), dp(10), dp(10))
        maxLines = 1
        isClickable = true
        setOnClickListener { onClick() }
    }

/** Pastdan chiqadigan panel (bottom sheet). */
fun Activity.sheet(title: String, body: View, footer: View? = null): Dialog {
    val d = Dialog(this)
    d.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val r = dp(22).toFloat()
    val root = vbox().apply {
        background = GradientDrawable().apply {
            setColor(Pal.SURF)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        setPadding(dp(14), dp(10), dp(14), dp(14))
    }
    root.addView(
        View(this).apply { background = rounded(Pal.SURF2, dp(3).toFloat()) },
        LinearLayout.LayoutParams(dp(42), dp(5)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(10)
        }
    )
    root.addView(label(title, 17f, bold = true).apply { setPadding(dp(4), 0, 0, dp(6)) })
    val sv = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(body)
    }
    root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    if (footer != null) {
        root.addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
    }
    d.setContentView(root)
    d.setCanceledOnTouchOutside(true)
    d.show()
    d.window?.let { w ->
        w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w.setGravity(Gravity.BOTTOM)
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    return d
}
