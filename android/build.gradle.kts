// Same toolchain the machine already has cached:
// AGP 9.5.3 (built-in Kotlin) + Compose compiler plugin aligned to Kotlin 2.4.21.
plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
