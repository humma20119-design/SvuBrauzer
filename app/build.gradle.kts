plugins {
    id("com.android.application")
}

android {
    namespace = "uz.avtobrauzer"
    compileSdk = 37

    defaultConfig {
        applicationId = "uz.avtobrauzer"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // GeckoView kutubxonalarini APK ichida siqib saqlash: yuklab olinadigan fayl ~2 baravar kichrayadi
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    // GeckoView juda katta: har bir protsessor turi uchun alohida APK
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview:161.0.20261130185826")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
