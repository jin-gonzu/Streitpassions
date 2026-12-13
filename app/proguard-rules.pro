# Streitpatience: eigene Regeln bewusst minimal (Issue #27, Aufraeumarbeiten).
#
# Frueher standen hier blanket-keeps (-keep class kotlin.** / androidx.** /
# com.example.streitpatience.** { *; }), die Shrink/Obfuscation praktisch
# wirkungslos machten. Sie sind ersatzlos entfallen, weil die Standard-Regeln
# aus proguard-android-optimize.txt bereits alles Notwendige abdecken:
#
# - Manifest-Komponenten (SplashActivity, MainActivity, SettingsActivity,
#   FileProvider) behaelt R8 ueber die automatisch erzeugten aapt-Keep-Regeln.
# - Parcelable CREATOR-Felder (Card, Pile, Game) deckt die Standard-Regel
#   "-keepclassmembers class * implements android.os.Parcelable { ** CREATOR; }".
# - enum values()/valueOf() (Suit, PileType, MoveKind, MovePriority,
#   HandCardRuleOption, LayoutMode, CardStyle) deckt die Standard-Enum-Regel.
# - AndroidX, Kotlin und Coroutines liefern ihre Regeln als consumer-rules
#   (META-INF/proguard) selbst mit.
#
# Die App nutzt keinerlei Reflection (kein Class.forName/getIdentifier seit
# Issue #16) und keine XML-instanziierten Custom Views – die Layout-Views
# (GameView, ZonesGameView, ExtraBaseGameView, ExtraGameView,
# ExtraVerticalGameView) werden ausschließlich programmatisch referenziert
# und brauchen kein blanket-keep. org.json kommt aus dem Android-Framework
# und wird von R8 ueber die Plattform-Bibliothek aufgeloest.
