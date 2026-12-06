package uz.avtobrauzer

import android.app.Application

class App : Application() {
    companion object {
        lateinit var instance: App
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Diqqat: GeckoView o'z ichki jarayonlarini ham ochadi va bu metod
        // ularda ham ishlaydi. Shuning uchun GeckoRuntime bu yerda emas,
        // Browser.runtime() orqali kerak bo'lganda yaratiladi.
    }
}

/** Android 15+ da ilova butun ekranni egallaydi: status bar, navigatsiya va klaviatura uchun joy qoldiramiz. */
fun applySystemInsets(root: android.view.View) {
    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
        val bars = insets.getInsets(
            androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout()
        )
        val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
        v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
        androidx.core.view.WindowInsetsCompat.CONSUMED
    }
}
