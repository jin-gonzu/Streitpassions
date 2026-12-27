package com.example.streitpatience

/**
 * Darstellungsstil der Karten:
 * - MODERN: Symbol + Zahl, direkt per Canvas gezeichnet.
 * - CLASSIC: PNG-Kartengrafiken (Bitmap) aus res/drawable.
 * Global in LayoutSettings gespeichert (Issue #73: nicht mehr pro Layout).
 */
enum class CardStyle(val value: String) {
    MODERN("modern"),
    CLASSIC("classic");

    companion object {
        /** Parst den gespeicherten Wert; unbekannte/fehlende Werte ergeben MODERN. */
        fun fromValue(value: String?): CardStyle =
            entries.firstOrNull { it.value == value } ?: MODERN
    }
}
