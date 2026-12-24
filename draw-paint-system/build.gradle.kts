plugins {
    id("com.android.application") version "9.5.0" apply false
    // AGP 9 sudah membawa dukungan Kotlin bawaan; plugin compose tetap diperlukan.
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
