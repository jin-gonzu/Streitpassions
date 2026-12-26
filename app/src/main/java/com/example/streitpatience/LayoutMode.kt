package com.example.streitpatience

import android.content.Context

/**
 * Das wählbare Layout des Spielfelds.
 * CLASSIC: bestehendes Layout in GameView.
 * ZONES:   3-Zonen-Layout (Computer oben, Ass-Stapel Mitte, Spieler unten).
 * EXTRA:   Blöcke 1-4 (Häuser gemeinsam in der Mitte, Stapel/Familien in den Blöcken).
 */
enum class LayoutMode(val value: String) {
    CLASSIC("classic"),
    ZONES("zones"),
    EXTRA("extra"),
    EXTRA_VERTICAL("extra_vertical");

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

    /** Gespeicherter globaler Kartenstil (Default: MODERN). */
    fun loadCardStyle(): CardStyle =
        CardStyle.fromValue(prefs.getString(KEY_CARD_STYLE, null))

    fun saveCardStyle(style: CardStyle) {
        prefs.edit().putString(KEY_CARD_STYLE, style.value).apply()
    }

    /** Zug-Hinweise (Hilfe): gültige Ziele beim Ziehen grün markieren (Default: aus). */
    fun loadMoveHints(): Boolean =
        prefs.getBoolean(KEY_MOVE_HINTS, false)

    fun saveMoveHints(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MOVE_HINTS, enabled).apply()
    }

    /** Debug: Drop-Zonen-Overlay beim Ziehen anzeigen (Issue #82, Default: aus). */
    fun loadDebugDropZones(): Boolean =
        prefs.getBoolean(KEY_DEBUG_DROP_ZONES, false)

    fun saveDebugDropZones(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEBUG_DROP_ZONES, enabled).apply()
    }

    /** Geschwindigkeit des Computergegners (Default: NORMAL). */
    fun loadAiSpeed(): AiSpeed =
        AiSpeed.fromValue(prefs.getString(KEY_AI_SPEED, null))

    fun saveAiSpeed(speed: AiSpeed) {
        prefs.edit().putString(KEY_AI_SPEED, speed.value).apply()
    }

    companion object {
        private const val PREFS_NAME = "streitpatience_layout"
        const val KEY_LAYOUT_MODE = "layout_mode"
        private const val KEY_CARD_STYLE = "card_style"
        private const val KEY_MOVE_HINTS = "move_hints"
        private const val KEY_DEBUG_DROP_ZONES = "debug_drop_zones"
        private const val KEY_AI_SPEED = "ai_speed"
    }
}
