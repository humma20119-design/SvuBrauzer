buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // GeckoView 161 Kotlin 2.4 bilan yig'ilgan, shuning uchun AGP ichidagi Kotlin'ni yangilaymiz
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}

plugins {
    id("com.android.application") version "9.1.1" apply false
}
