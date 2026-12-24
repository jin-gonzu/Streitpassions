plugins {
    id("com.android.application") version "9.5.3" apply false
    // KGP-Version fuer AGP Built-in Kotlin pinnen (nicht anwenden – AGP 9
    // bringt Kotlin selbst mit; apply false deklariert nur die Version)
    id("org.jetbrains.kotlin.android") version "2.5.0" apply false
}
