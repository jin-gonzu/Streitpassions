package com.example.streitpatience

import android.content.Context

/**
 * Lädt und speichert die Hausregeln in SharedPreferences.
 */
class GameSettings(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Aktuell gespeicherte Hausregeln (ohne gespeicherte Werte: Standardregeln). */
    fun load(): GameRules = GameRules(
        stoppRuleEnabled = prefs.getBoolean(KEY_STOPP, true),
        movePriorityEnforced = prefs.getBoolean(KEY_PRIORITY, false),
        handCardRule = enumOrDefault(prefs.getString(KEY_HAND, null), HandCardRuleOption.FREE),
        sequenceMovesEnabled = prefs.getBoolean(KEY_SEQUENCE, true)
    )

    fun save(rules: GameRules) {
        prefs.edit()
            .putBoolean(KEY_STOPP, rules.stoppRuleEnabled)
            .putBoolean(KEY_PRIORITY, rules.movePriorityEnforced)
            .putString(KEY_HAND, rules.handCardRule.name)
            .putBoolean(KEY_SEQUENCE, rules.sequenceMovesEnabled)
            .apply()
    }

    /** Anzeige-Modus der vergrößerten Handkarte (Issue #1), Standard: automatisch. */
    fun loadHandCardZoomMode(): HandCardZoomMode =
        enumOrDefault(prefs.getString(KEY_HAND_ZOOM, null), HandCardZoomMode.AUTO)

    fun saveHandCardZoomMode(mode: HandCardZoomMode) {
        prefs.edit().putString(KEY_HAND_ZOOM, mode.name).apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
        if (name == null) default
        else runCatching { enumValueOf<T>(name) }.getOrDefault(default)

    companion object {
        private const val PREFS_NAME = "streitpatience_rules"
        private const val KEY_STOPP = "stopp_rule_enabled"
        private const val KEY_PRIORITY = "move_priority_enforced"
        private const val KEY_HAND = "hand_card_rule"
        private const val KEY_SEQUENCE = "sequence_moves_enabled"
        private const val KEY_HAND_ZOOM = "hand_card_zoom_mode"
    }
}
