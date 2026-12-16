package com.example.streitpatience

import android.content.Context
import android.content.SharedPreferences

/**
 * Lädt und speichert die Hausregeln in SharedPreferences.
 *
 * Für Unit-Tests gibt es einen internen Konstruktor mit reinen
 * SharedPreferences (analog GameStateStore); der Context-Konstruktor
 * bleibt die öffentliche Variante für die Activities.
 */
class GameSettings internal constructor(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    /** Aktuell gespeicherte Hausregeln (ohne gespeicherte Werte: Standardregeln). */
    fun load(): GameRules = GameRules(
        stoppRuleEnabled = prefs.getBoolean(KEY_STOPP, true),
        movePriorityEnforced = prefs.getBoolean(KEY_PRIORITY, false),
        handCardRule = enumOrDefault(prefs.getString(KEY_HAND, null), HandCardRuleOption.MUST_PLAY),
        sequenceMovesEnabled = prefs.getBoolean(KEY_SEQUENCE, false),
        wasteCardsPlayable = prefs.getBoolean(KEY_WASTE, true),
        autoRevealReserveTop = prefs.getBoolean(KEY_AUTO_REVEAL, false)
    )

    fun save(rules: GameRules) {
        prefs.edit()
            .putBoolean(KEY_STOPP, rules.stoppRuleEnabled)
            .putBoolean(KEY_PRIORITY, rules.movePriorityEnforced)
            .putString(KEY_HAND, rules.handCardRule.name)
            .putBoolean(KEY_SEQUENCE, rules.sequenceMovesEnabled)
            .putBoolean(KEY_WASTE, rules.wasteCardsPlayable)
            .putBoolean(KEY_AUTO_REVEAL, rules.autoRevealReserveTop)
            .apply()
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
        private const val KEY_WASTE = "waste_cards_playable"
        private const val KEY_AUTO_REVEAL = "auto_reveal_reserve_top"
    }
}
