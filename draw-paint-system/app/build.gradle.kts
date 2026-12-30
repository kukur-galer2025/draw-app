import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Kunci rilis dibaca dari keystore.properties (tidak ikut repositori). Tanpa file itu, build rilis tidak ditandatangani.
val releaseKeys = Properties()
rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { releaseKeys.load(it) }

android {
    namespace = "com.drawpaint.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.drawpaint.app"
        minSdk = 29
        targetSdk = 37
        versionCode = 19
        versionName = "0.19.0"
        // POCO Pad M1 dan HP Android memakai ARM; library x86 (untuk emulator) tidak ikut supaya APK lebih kecil.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        // Khusus mencoba di emulator PC: gradlew assembleDebug -Pemulator
        if (project.hasProperty("emulator")) ndk { abiFilters += "x86_64" }
    }

    signingConfigs {
        if (releaseKeys.isNotEmpty()) create("release") {
            storeFile = rootProject.file(releaseKeys.getProperty("storeFile"))
            storePassword = releaseKeys.getProperty("storePassword")
            keyAlias = releaseKeys.getProperty("keyAlias")
            keyPassword = releaseKeys.getProperty("keyPassword")
        }
    }
    buildTypes {
        debug { isDebuggable = false } //UJI
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseKeys.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Low-latency rendering (front-buffered) dan prediksi gerakan pen
    implementation("androidx.graphics:graphics-core:1.0.4")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.input:input-motionprediction:1.0.1")

    // Kolaborasi: HTTP API + websocket (protokol Pusher ke Laravel Reverb)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Pengenalan tulisan tangan di perangkat (cari tulisan, ubah ke teks). Model bahasa diunduh sekali, lalu offline.
    implementation("com.google.mlkit:digital-ink-recognition:19.0.0")
    // Tulisan di dalam foto dan slide, dibaca di perangkat. Modelnya ikut di APK.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Pindai dokumen dengan kamera (deteksi tepi, luruskan, bersihkan). Modulnya dipasang Google Play services.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")

    // Masuk dengan Google: pemilih akun dari Google Play services. Tanpa layanan itu, masuk dengan email tetap jalan.
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")

    // Teks per huruf dari PDF di semua versi Android, dan ekspor yang memakai halaman PDF aslinya (Apache 2.0). BouncyCastle
    // hanya untuk PDF yang dikunci sertifikat, jadi tidak ikut.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0") { exclude(group = "org.bouncycastle") }

    // Unit test JVM (logika sinkron tanpa perangkat). org.json bawaan Android hanya stub saat unit test.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
