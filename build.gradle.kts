plugins {
    // AGP 9: Kotlin ist eingebaut (kein org.jetbrains.kotlin.android mehr). Das Compose-Compiler-Plugin
    // legt die Kotlin-Version fest. Material 3 1.5 (Expressive) braucht AGP ≥ 9.1 und compileSdk 37.1.
    id("com.android.application") version "9.4.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10" apply false
}
