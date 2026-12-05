plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.akunaman.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.akunaman.app"
        minSdk = 28
        targetSdk = 34
        versionCode = 9
        versionName = "1.4.3"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

// Framework-only: tanpa dependensi AndroidX / coroutine / security-crypto.
// Semua yang dipakai (Activity, WebView, ListView, AndroidKeyStore,
// HttpURLConnection, org.json) sudah ada di framework Android + Kotlin stdlib.
// Ini juga yang membuat aplikasi bisa di-build manual tanpa Gradle daemon
// (lihat build-apk-manual.sh).
dependencies {
}
