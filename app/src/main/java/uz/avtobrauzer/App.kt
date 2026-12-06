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
