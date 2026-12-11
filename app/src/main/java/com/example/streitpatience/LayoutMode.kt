package com.example.streitpatience

import android.content.Context

/**
 * Das wählbare Layout des Spielfelds.
 * CLASSIC: bestehendes Layout in GameView.
 * ZONES:   geplantes 3-Zonen-Layout (Computer oben, Ass-Stapel Mitte, Spieler unten).
 */
enum class LayoutMode(val value: String) {
    CLASSIC("classic"),
    ZONES("zones");

    companion object {
        /** Parst den gespeicherten Wert; unbekannte/fehlende Werte ergeben CLASSIC. */
        fun fromValue(value: String?): LayoutMode =
            entries.firstOrNull { it.value == value } ?: CLASSIC
    }
}

/**
 * Lädt und speichert die Layout-Auswahl in SharedPreferences.
 */
class LayoutSettings(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Aktuell gespeichertes Layout (ohne gespeicherten Wert: CLASSIC). */
    fun load(): LayoutMode = LayoutMode.fromValue(prefs.getString(KEY_LAYOUT_MODE, null))

    fun save(mode: LayoutMode) {
        prefs.edit().putString(KEY_LAYOUT_MODE, mode.value).apply()
    }

    companion object {
        private const val PREFS_NAME = "streitpatience_layout"
        const val KEY_LAYOUT_MODE = "layout_mode"
    }
}
