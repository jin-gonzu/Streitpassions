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
 * Prefs-Datei und vorhandene Schlüssel bleiben kompatibel. Checkpoints sind
 * seit Version 2 mit einem Format-Flag versehen; unversionierte Alt-Stände
 * werden beim ersten Restore bewusst verworfen.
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
        prefs.getString(KEY_SCORES, null)?.let { json ->
            try {
                scores.parse(json)
            } catch (e: Exception) {
                // Defekte Daten: leerer Punktestand statt Absturz oder Teilimport
                scores.clear()
            }
        }
        // KI-Stufen-Bilanz unter eigenem Schlüssel (Format von serialize()
        // bleibt unverändert); defekte Daten ergeben eine leere Bilanz.
        prefs.getString(KEY_AI_SCORES, null)?.let { aiJson ->
            try {
                scores.parseAiStats(aiJson)
            } catch (e: Exception) {
                // Defekte Daten: leere KI-Bilanz statt Absturz oder Teilimport
            }
        }
    }

    /** Trägt ein Partieergebnis genau einmal ein und sichert Scores plus ID gemeinsam.
     * @param aiDifficulty gespielte KI-Stufe bei Einzelspieler-Partien (Mensch =
     *        Spieler 0), null bei Hotseat/Online – dann wird keine Stufen-Bilanz
     *        geführt.
     * @return true, wenn das Ergebnis neu verbucht wurde. */
    fun recordResult(
        resultId: String,
        nameRed: String,
        nameBlack: String,
        winner: Int?,
        aiDifficulty: AiDifficulty? = null
    ): Boolean {
        require(resultId.isNotBlank()) { "resultId darf nicht leer sein" }
        if (prefs.getString(KEY_LAST_RECORDED_RESULT_ID, null) == resultId) return false
        scores.recordGame(nameRed, nameBlack, winner)
        val editor = prefs.edit()
            .putString(KEY_SCORES, scores.serialize())
            .putString(KEY_LAST_RECORDED_RESULT_ID, resultId)
        if (aiDifficulty != null) {
            scores.recordAiGame(aiDifficulty, winner)
            editor.putString(KEY_AI_SCORES, scores.serializeAiStats())
            // Freischaltung „Unfair“: erster Sieg des Menschen gegen HARD.
            if (aiDifficulty == AiDifficulty.HARD && winner == 0) {
                editor.putBoolean(KEY_UNFAIR_UNLOCKED, true)
            }
        }
        editor.apply()
        return true
    }

    fun lastRecordedResultId(): String? = prefs.getString(KEY_LAST_RECORDED_RESULT_ID, null)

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

    // ========== Freischaltung der Stufe EXPERT („Unfair“) ==========

    /**
     * True, wenn die Stufe EXPERT („Unfair“) spielbar ist: entweder wurde
     * das Freischalt-Flag gesetzt (erster Sieg gegen HARD oder Bestandsschutz)
     * oder die gespeicherte Stufen-Bilanz enthält mindestens einen Sieg
     * gegen HARD.
     */
    fun isUnfairUnlocked(): Boolean =
        prefs.getBoolean(KEY_UNFAIR_UNLOCKED, false) || scores.hasBeaten(AiDifficulty.HARD)

    /**
     * Bestandsschutz beim Update: Wer die Stufe EXPERT bereits als
     * gespeicherte Schwierigkeit hat, darf sie weiter spielen, ohne erst
     * gegen HARD gewinnen zu müssen. Idempotent.
     */
    fun grandfatherUnfairIfExpertSaved() {
        if (loadAiDifficulty() == AiDifficulty.EXPERT) {
            prefs.edit().putBoolean(KEY_UNFAIR_UNLOCKED, true).apply()
        }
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

    // ========== HUD-Spielzeit der laufenden Partie ==========

    /**
     * Persistiert die bis zum letzten onPause akkumulierte HUD-Spielzeit der
     * laufenden Partie. [gameId] identifiziert die Partie (Muster wie
     * MainActivity.resultId: "Seed:startedAtMs") – nach einem App-Neustart
     * wird der Wert nur übernommen, wenn er zur restaurierten Partie passt.
     */
    fun saveHudElapsedMs(gameId: String, elapsedMs: Long) {
        prefs.edit()
            .putString(KEY_HUD_GAME_ID, gameId)
            .putLong(KEY_HUD_ELAPSED_MS, elapsedMs)
            .apply()
    }

    /**
     * Gespeicherte HUD-Spielzeit zur Partie [gameId]; 0L, wenn kein Eintrag
     * für genau diese Partie vorliegt (neue Partie, frische Installation).
     */
    fun savedHudElapsedMs(gameId: String): Long =
        if (prefs.getString(KEY_HUD_GAME_ID, null) == gameId) {
            prefs.getLong(KEY_HUD_ELAPSED_MS, 0L)
        } else {
            0L
        }

    // ========== Spielstand-Checkpoint ==========

    /**
     * Stellt einen gespeicherten Spielstand in [game] wieder her.
     * Defekte Stände werden verworfen. Beendete Stände werden ebenfalls
     * geliefert, damit die Activity ihr Ergebnis idempotent nachbuchen kann.
     * @return true, wenn ein gültiger Checkpoint geladen wurde
     */
    fun restoreSavedGame(game: Game): Boolean {
        val json = prefs.getString(KEY_SAVED_GAME, null) ?: return false
        if (prefs.getInt(KEY_SAVED_GAME_VERSION, 0) != CHECKPOINT_VERSION) {
            // Unversionierte Alt-Checkpoints enthalten keinen Lokal/Online-Modus und
            // werden bewusst verworfen, statt ggf. online als Hot-Seat zu laden.
            clearSavedGame()
            return false
        }
        try {
            game.deserialize(json)
        } catch (e: Exception) {
            // Defekte Daten: verwerfen, Menü mit neuem Spiel starten
            clearSavedGame()
            return false
        }
        return true
    }

    /**
     * Speichert einen lokalen Checkpoint einschließlich beendeter Stände für
     * die Ergebnis-Recovery. Online-Partien ([localRestoreAllowed] false) und
     * explizit beendete Sitzungen ([gameStarted] false) werden gelöscht.
     */
    fun saveGameState(
        game: Game,
        gameStarted: Boolean,
        localRestoreAllowed: Boolean = true
    ) {
        val canRestore = localRestoreAllowed && gameStarted
        if (!canRestore && !prefs.contains(KEY_SAVED_GAME) &&
            !prefs.contains(KEY_SAVED_GAME_VERSION)
        ) return
        val editor = prefs.edit()
        if (canRestore) {
            editor.putString(KEY_SAVED_GAME, game.serialize())
            editor.putInt(KEY_SAVED_GAME_VERSION, CHECKPOINT_VERSION)
        } else {
            editor.remove(KEY_SAVED_GAME)
            editor.remove(KEY_SAVED_GAME_VERSION)
            // Auch die HUD-Spielzeit der beendeten Partie entsorgen, damit sie
            // nie in eine spätere Partie mit zufällig gleicher ID einschleppt.
            editor.remove(KEY_HUD_GAME_ID)
            editor.remove(KEY_HUD_ELAPSED_MS)
        }
        editor.apply()
    }

    /** Entfernt den gespeicherten Spielstand einschließlich Formatversion. */
    fun clearSavedGame() {
        prefs.edit()
            .remove(KEY_SAVED_GAME)
            .remove(KEY_SAVED_GAME_VERSION)
            .apply()
    }

    companion object {
        /**
         * Dateiname der Prefs: identisch mit dem von Activity.getPreferences()
         * für die MainActivity verwendeten (lokaler Klassenname), damit
         * bestehende Installationen ihre Daten behalten.
         */
        internal const val CHECKPOINT_VERSION = 2
        private const val PREFS_NAME = "MainActivity"
        private const val KEY_SAVED_GAME = "savedGame"
        private const val KEY_SAVED_GAME_VERSION = "savedGameVersion"
        private const val KEY_SCORES = "scores"
        private const val KEY_LAST_RECORDED_RESULT_ID = "lastRecordedResultId"
        private const val KEY_NAME_RED = "nameRed"
        private const val KEY_NAME_BLACK = "nameBlack"
        private const val KEY_VS_AI = "vsAi"
        private const val KEY_AI_DIFFICULTY = "aiDifficulty"
        private const val KEY_AI_SCORES = "aiScores"
        private const val KEY_UNFAIR_UNLOCKED = "unfairUnlocked"
        private const val KEY_ONBOARDING_DONE = "onboardingDone"
        private const val KEY_HAS_PLAYED_GAME = "hasPlayedGame"
        private const val KEY_HUD_GAME_ID = "hudGameId"
        private const val KEY_HUD_ELAPSED_MS = "hudElapsedMs"
    }
}
