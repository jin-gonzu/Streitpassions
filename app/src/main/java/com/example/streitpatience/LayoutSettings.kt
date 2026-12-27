package com.example.streitpatience

import android.content.Context

/**
 * Lädt und speichert die App-Einstellungen in SharedPreferences
 * (Kartenstil, Zug-Hinweise, Debug-Drop-Zonen, KI-Geschwindigkeit).
 *
 * Issue #73: Die frühere Layout-Auswahl (LayoutMode) ist komplett entfernt –
 * es gibt nur noch das klassische Layout (GameView). Klassenname und
 * Prefs-Name bleiben aus Persistenz-Gründen bestehen (bestehende
 * Einstellungen der Nutzer bleiben erhalten).
 */
class LayoutSettings(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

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
        private const val KEY_CARD_STYLE = "card_style"
        private const val KEY_MOVE_HINTS = "move_hints"
        private const val KEY_DEBUG_DROP_ZONES = "debug_drop_zones"
        private const val KEY_AI_SPEED = "ai_speed"
    }
}
