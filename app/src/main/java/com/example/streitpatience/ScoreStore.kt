package com.example.streitpatience

import org.json.JSONArray
import org.json.JSONObject

/**
 * Verwaltet Spielernamen, Punktestände und Highscores über mehrere Partien.
 * Reine Kotlin-Klasse ohne Android-Abhängigkeiten, damit sie in Unit-Tests läuft.
 * Persistenz erfolgt über serialize()/parse() (z. B. in SharedPreferences abgelegt).
 */
class ScoreStore {

    /** Punkte eines Spielers: Siege, Niederlagen, Unentschieden. */
    data class PlayerStats(val name: String, val wins: Int, val losses: Int, val draws: Int) {
        val games: Int get() = wins + losses + draws
    }

    /**
     * Bilanz des menschlichen Spielers gegen eine KI-Stufe (geräteweit;
     * im Einzelspieler-Modus ist der Mensch immer Spieler 0/Rot, die KI
     * Spieler 1). Dient der Anzeige im Startmenü und der Freischalt-
     * Bedingung der Stufe EXPERT („Unfair“: mindestens ein Sieg gegen HARD).
     */
    data class AiStats(val wins: Int, val losses: Int, val draws: Int) {
        val games: Int get() = wins + losses + draws
    }

    private val wins = mutableMapOf<String, Int>()
    private val losses = mutableMapOf<String, Int>()
    private val draws = mutableMapOf<String, Int>()
    private val aiWins = mutableMapOf<AiDifficulty, Int>()
    private val aiLosses = mutableMapOf<AiDifficulty, Int>()
    private val aiDraws = mutableMapOf<AiDifficulty, Int>()

    /**
     * Trägt das Ergebnis einer Partie ein.
     * @param name0 Name von Spieler Rot (owner 0)
     * @param name1 Name von Spieler Schwarz (owner 1)
     * @param winner 0 oder 1 bei Sieg, null bei Unentschieden
     */
    fun recordGame(name0: String, name1: String, winner: Int?) {
        val red = normalize(name0, DEFAULT_RED)
        val black = normalize(name1, DEFAULT_BLACK)
        if (winner == null) {
            draws[red] = (draws[red] ?: 0) + 1
            draws[black] = (draws[black] ?: 0) + 1
        } else {
            val winnerName = if (winner == 0) red else black
            val loserName = if (winner == 0) black else red
            wins[winnerName] = (wins[winnerName] ?: 0) + 1
            losses[loserName] = (losses[loserName] ?: 0) + 1
        }
    }

    /** Punkte eines Spielers (0/0/0, wenn noch nicht gespielt). */
    fun statsFor(name: String): PlayerStats {
        val n = normalize(name, DEFAULT_RED)
        return PlayerStats(n, wins[n] ?: 0, losses[n] ?: 0, draws[n] ?: 0)
    }

    /**
     * Trägt das Ergebnis einer Partie gegen die KI ein.
     * @param difficulty gespielte KI-Stufe
     * @param winner 0 = Mensch (Rot) gewonnen, 1 = KI gewonnen, null = Remis
     */
    fun recordAiGame(difficulty: AiDifficulty, winner: Int?) {
        when (winner) {
            0 -> aiWins[difficulty] = (aiWins[difficulty] ?: 0) + 1
            1 -> aiLosses[difficulty] = (aiLosses[difficulty] ?: 0) + 1
            else -> aiDraws[difficulty] = (aiDraws[difficulty] ?: 0) + 1
        }
    }

    /** Bilanz gegen eine KI-Stufe (0/0/0, wenn noch nicht gespielt). */
    fun aiStatsFor(difficulty: AiDifficulty): AiStats = AiStats(
        aiWins[difficulty] ?: 0, aiLosses[difficulty] ?: 0, aiDraws[difficulty] ?: 0
    )

    /** True, wenn der Mensch die Stufe [difficulty] mindestens einmal besiegt hat. */
    fun hasBeaten(difficulty: AiDifficulty): Boolean = (aiWins[difficulty] ?: 0) > 0

    /**
     * Highscore-Liste: nach Siegen absteigend, dann Unentschieden, dann Namen aufsteigend.
     * Spieler ohne Spiele fehlen in der Liste.
     */
    fun leaderboard(): List<PlayerStats> {
        val names = (wins.keys + losses.keys + draws.keys).distinct()
        return names.map { statsFor(it) }
            .sortedWith(
                compareByDescending<PlayerStats> { it.wins }
                    .thenByDescending { it.draws }
                    .thenBy { it.name }
            )
    }

    /** Serialisiert alle Punkte als JSON-String. */
    fun serialize(): String {
        val array = JSONArray()
        for (stats in leaderboard()) {
            array.put(JSONObject()
                .put("name", stats.name)
                .put("wins", stats.wins)
                .put("losses", stats.losses)
                .put("draws", stats.draws))
        }
        return array.toString()
    }

    /** Ersetzt den Inhalt durch den Zustand aus einem serialize()-String.
     * Bei ungültigem JSON bleibt der bisherige Inhalt unverändert. */
    fun parse(json: String) {
        val parsedWins = mutableMapOf<String, Int>()
        val parsedLosses = mutableMapOf<String, Int>()
        val parsedDraws = mutableMapOf<String, Int>()
        val array = JSONArray(json)
        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            val name = o.getString("name")
            if (o.optInt("wins", 0) > 0) parsedWins[name] = o.getInt("wins")
            if (o.optInt("losses", 0) > 0) parsedLosses[name] = o.getInt("losses")
            if (o.optInt("draws", 0) > 0) parsedDraws[name] = o.getInt("draws")
        }
        wins.clear()
        wins.putAll(parsedWins)
        losses.clear()
        losses.putAll(parsedLosses)
        draws.clear()
        draws.putAll(parsedDraws)
    }

    /** Entfernt alle gespeicherten Ergebnisse. */
    fun clear() {
        wins.clear()
        losses.clear()
        draws.clear()
        aiWins.clear()
        aiLosses.clear()
        aiDraws.clear()
    }

    /**
     * Serialisiert die KI-Stufen-Bilanz als JSON-Array (eigene Methode und
     * eigener Prefs-Schlüssel, damit das garantierte Spieler-Format von
     * [serialize] unverändert bleibt). Leere Stufen werden ausgelassen.
     */
    fun serializeAiStats(): String {
        val array = JSONArray()
        for (difficulty in AiDifficulty.values()) {
            val stats = aiStatsFor(difficulty)
            if (stats.games == 0) continue
            array.put(JSONObject()
                .put("difficulty", difficulty.name)
                .put("wins", stats.wins)
                .put("losses", stats.losses)
                .put("draws", stats.draws))
        }
        return array.toString()
    }

    /** Ersetzt die KI-Stufen-Bilanz durch den Zustand aus [serializeAiStats].
     *  Unlesbare Einträge und unbekannte Stufen-Namen werden übersprungen. */
    fun parseAiStats(json: String) {
        val parsedWins = mutableMapOf<AiDifficulty, Int>()
        val parsedLosses = mutableMapOf<AiDifficulty, Int>()
        val parsedDraws = mutableMapOf<AiDifficulty, Int>()
        val array = JSONArray(json)
        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            val difficulty = runCatching { AiDifficulty.valueOf(o.getString("difficulty")) }
                .getOrNull() ?: continue
            if (o.optInt("wins", 0) > 0) parsedWins[difficulty] = o.getInt("wins")
            if (o.optInt("losses", 0) > 0) parsedLosses[difficulty] = o.getInt("losses")
            if (o.optInt("draws", 0) > 0) parsedDraws[difficulty] = o.getInt("draws")
        }
        aiWins.clear()
        aiWins.putAll(parsedWins)
        aiLosses.clear()
        aiLosses.putAll(parsedLosses)
        aiDraws.clear()
        aiDraws.putAll(parsedDraws)
    }

    companion object {
        const val DEFAULT_RED = "Rot"
        const val DEFAULT_BLACK = "Schwarz"

        /** Namenslimit (Issue #77): 20 Zeichen – gilt fuer Eingabefelder
         *  (android:maxLength) und hier als Defense in Depth auch fuer
         *  geladene/online Namen. */
        const val MAX_NAME_LENGTH = 20

        /** Leere Namen fallen auf den Standardnamen zurück, sonst wird getrimmt
         *  und auf [MAX_NAME_LENGTH] Zeichen gekürzt (Issue #77). */
        fun normalize(name: String, fallback: String): String {
            val trimmed = name.trim()
            return if (trimmed.isEmpty()) fallback else trimmed.take(MAX_NAME_LENGTH)
        }
    }
}
