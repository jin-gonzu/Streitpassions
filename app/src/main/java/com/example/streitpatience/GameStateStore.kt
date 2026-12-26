package com.example.streitpatience

import android.content.Context
import android.content.SharedPreferences

/**
 * Persistenz-Schicht (aus MainActivity ausgelagert): bündelt alle
 * SharedPreferences-Zugriffe der MainActivity – Punktestand ([ScoreStore]),
 * Spielernamen, Einzelspieler-Einstellung (vsAi) und den
 * Spielstand-Checkpoint ([Game.serialize]/[Game.deserialize]).
 *
 * Formatgarantie: Weder das JSON von [Game.serialize] noch das von
 * [ScoreStore.serialize] wird hier verändert – nur gespeichert und gelesen.
 * Multiplayer (multiplayer/) und gespeicherte Spielstände
 * hängen an genau diesen Formaten.
 *
 * Schlüssel und Prefs-Datei sind unverändert übernommen (siehe [PREFS_NAME]
 * und die KEY_-Konstanten), damit bestehende Installationen Punkte, Namen
 * und Spielstand behalten – keine Migration nötig.
 */
class GameStateStore internal constructor(
    private val prefs: SharedPreferences
) {
    /** Punktestand-Verwaltung; JSON-Format unverändert ([ScoreStore.serialize]/parse). */
    val scores = ScoreStore()

    constructor(context: Context) : this(
        // Gleiches Prefs-File wie bisher Activity.getPreferences(MODE_PRIVATE):
        // die Activity reicht getSharedPreferences(getLocalClassName(), ...) an
        // Context weiter; der lokale Klassenname der MainActivity ist "MainActivity".
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    // ========== Punktestand ==========

    /** Lädt gespeicherte Punkte; defekte Daten ergeben einen leeren Stand. */
    fun loadScores() {
        val json = prefs.getString(KEY_SCORES, null) ?: return
        try {
            scores.parse(json)
        } catch (e: Exception) {
            // Defekte Daten: leerer Punktestand statt Absturz
        }
    }

    fun saveScores() {
        prefs.edit().putString(KEY_SCORES, scores.serialize()).apply()
    }

    /** Trägt ein Partieergebnis ein und sichert es dauerhaft. */
    fun recordResult(nameRed: String, nameBlack: String, winner: Int?) {
        scores.recordGame(nameRed, nameBlack, winner)
        saveScores()
    }

    fun statsFor(name: String): ScoreStore.PlayerStats = scores.statsFor(name)

    // ========== Spielernamen & Einzelspieler-Modus ==========

    /** Gespeicherte Spielernamen (Standardnamen, wenn nichts hinterlegt ist). */
    data class PlayerNames(val red: String, val black: String)

    fun loadPlayerNames(): PlayerNames = PlayerNames(
        red = prefs.getString(KEY_NAME_RED, null) ?: ScoreStore.DEFAULT_RED,
        black = prefs.getString(KEY_NAME_BLACK, null) ?: ScoreStore.DEFAULT_BLACK
    )

    fun savePlayerNames(red: String, black: String, vsAi: Boolean) {
        prefs.edit()
            .putString(KEY_NAME_RED, red)
            .putString(KEY_NAME_BLACK, black)
            .putBoolean(KEY_VS_AI, vsAi)
            .apply()
    }

    /** Gespeicherte Einzelspieler-Einstellung (Computergegner aktiv). */
    fun loadVsAi(): Boolean = prefs.getBoolean(KEY_VS_AI, false)

    // ========== Schwierigkeit des Computergegners (Issue #17) ==========

    /**
     * Gespeicherte Schwierigkeit des Computergegners; ohne gespeicherten
     * oder mit unlesbarem Wert: [AiDifficulty.MEDIUM].
     */
    fun loadAiDifficulty(): AiDifficulty =
        AiDifficulty.parse(prefs.getString(KEY_AI_DIFFICULTY, null))

    /** Sichert die gewählte Schwierigkeit des Computergegners dauerhaft. */
    fun saveAiDifficulty(difficulty: AiDifficulty) {
        prefs.edit().putString(KEY_AI_DIFFICULTY, difficulty.name).apply()
    }

    // ========== Onboarding-Flag (Issue #39) ==========

    /**
     * True, sobald der Hausregel-Onboarding-Dialog beim ersten App-Start
     * einmal angezeigt und abgeschlossen wurde (Übernehmen oder
     * Überspringen). Danach erscheint der Dialog nie wieder; die Regeln
     * sind später über die Einstellungen änderbar.
     */
    fun isOnboardingDone(): Boolean = prefs.getBoolean(KEY_ONBOARDING_DONE, false)

    /** Markiert das Onboarding als erledigt (Issue #39). */
    fun markOnboardingDone() {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, true).apply()
    }

    // ========== Flag „erste Partie gespielt“ (Issue #66) ==========

    /**
     * True, sobald die erste Partie über „Spiel starten“ begonnen wurde.
     * Steuert zusammen mit [isOnboardingDone] den Hausregeln-Hinweis bei
     * der Rückkehr ins Startmenü: Die Hausregeln-Abfrage erscheint erst
     * nach der ersten Partie, nicht mehr beim allerersten App-Start.
     */
    fun hasPlayedGame(): Boolean = prefs.getBoolean(KEY_HAS_PLAYED_GAME, false)

    /** Markiert, dass bereits eine Partie gestartet wurde (Issue #66). */
    fun markGamePlayed() {
        prefs.edit().putBoolean(KEY_HAS_PLAYED_GAME, true).apply()
    }

    // ========== Spielstand-Checkpoint ==========

    /**
     * Stellt einen gespeicherten Spielstand in [game] wieder her.
     * Defekte oder bereits beendete Stände werden verworfen (Key gelöscht).
     * @return true, wenn eine laufende Partie geladen wurde
     */
    fun restoreSavedGame(game: Game): Boolean {
        val json = prefs.getString(KEY_SAVED_GAME, null) ?: return false
        try {
            game.deserialize(json)
        } catch (e: Exception) {
            // Defekte Daten: verwerfen, Menü mit neuem Spiel starten
            clearSavedGame()
            return false
        }
        if (game.winner != null || game.isDraw) {
            // Beendete Partie wird nicht wiederhergestellt
            clearSavedGame()
            return false
        }
        return true
    }

    /**
     * Speichert den laufenden Spielstand; beendete Partien werden gelöscht.
     * Ohne laufende Partie ([gameStarted] false) wird ein vorhandener
     * Checkpoint verworfen – ein explizit beendetes Spiel darf bei einem
     * App-Neustart nicht wieder auftauchen.
     */
    fun saveGameState(game: Game, gameStarted: Boolean) {
        val editor = prefs.edit()
        when {
            game.winner != null || game.isDraw ->
                // Beendete Partie wird nicht wiederhergestellt
                editor.remove(KEY_SAVED_GAME)
            gameStarted ->
                // Partie läuft (auch wenn sie nur ins Menü zurückgelegt wurde): Stand sichern
                editor.putString(KEY_SAVED_GAME, game.serialize())
            else ->
                // Keine laufende Partie (frisches Startmenü oder explizit
                // beendet): alten Checkpoint entfernen statt liegen lassen
                editor.remove(KEY_SAVED_GAME)
        }
        editor.apply()
    }

    /** Entfernt den gespeicherten Spielstand. */
    fun clearSavedGame() {
        prefs.edit().remove(KEY_SAVED_GAME).apply()
    }

    companion object {
        /**
         * Dateiname der Prefs: identisch mit dem von Activity.getPreferences()
         * für die MainActivity verwendeten (lokaler Klassenname), damit
         * bestehende Installationen ihre Daten behalten.
         */
        private const val PREFS_NAME = "MainActivity"
        private const val KEY_SAVED_GAME = "savedGame"
        private const val KEY_SCORES = "scores"
        private const val KEY_NAME_RED = "nameRed"
        private const val KEY_NAME_BLACK = "nameBlack"
        private const val KEY_VS_AI = "vsAi"
        private const val KEY_AI_DIFFICULTY = "aiDifficulty"
        private const val KEY_ONBOARDING_DONE = "onboardingDone"
        private const val KEY_HAS_PLAYED_GAME = "hasPlayedGame"
    }
}
