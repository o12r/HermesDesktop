// Root build: plugin versions only (applied in subprojects).
plugins {
    kotlin("jvm") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    // Compose Multiplatform 1.13.0 (Kotlin 2.4.20 support; Runtime 1.13.0 = the version :shared pins).
    id("org.jetbrains.compose") version "1.13.0" apply false
}
