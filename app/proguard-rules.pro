# AndroidX
-dontwarn androidx.**
-keep class androidx.** { *; }

# Kotlin
-keep class kotlin.Metadata { *; }
-keep class kotlin.** { *; }
-keep interface kotlin.** { *; }

# R-Klassen
-keep class **.R$* { *; }

# View-Klassen (für GameView)
-keep class com.example.streitpatience.** { *; }
