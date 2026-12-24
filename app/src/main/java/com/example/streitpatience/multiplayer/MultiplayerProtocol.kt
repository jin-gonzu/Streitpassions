package com.example.streitpatience.multiplayer

import com.example.streitpatience.Game
import com.example.streitpatience.Pile
import org.json.JSONObject

/**
 * Textprotokoll für den Bluetooth-Multiplayer.
 *
 * Nachrichten sind einzeilige JSON-Objekte der Form
 * `{"type":"...","payload":{...}}`, getrennt durch '\n'.
 *
 * Nachrichtentypen:
 * - `hello`  : Handshake nach Verbindungsaufbau (Version + Gerätename)
 * - `new`    : Neues Spiel. Mit Payload = vollständiger Spielzustand (vom Host),
 *              ohne Payload = Neustart-Anfrage (vom Gast)
 * - `state`  : Vollständiger Spielzustand nach einer lokalen Aktion
 * - `bye`    : Sauberes Trennen
 *
 * Das Protokoll ist transportunabhängig (reines Kotlin + org.json) und damit
 * in Unit-Tests prüfbar; Firebase könnte später als weiterer Transport folgen.
 */
object MultiplayerProtocol {
    /**
     * Protokoll-Version des hello-Handshakes. Wird mit jedem inkompatiblen
     * Änderung am synchronisierten Zustand hochgezählt – gemischte
     * App-Versionen werden schon am Handshake abgewiesen, statt später
     * auseinanderzulaufen.
     *
     * 2: rules-JSON v2 (GameRules.RULES_JSON_VERSION = 2, Hausregel
     * wasteCardsPlayable – eigene Waste-Karte als Zug-Quelle).
     * 3: rules-JSON v3 (GameRules.RULES_JSON_VERSION = 3, Hausregel
     * autoRevealReserveTop – automatische Aufdeckung der 13er-Top-Karte).
     * 4: rules-JSON v4 (GameRules.RULES_JSON_VERSION = 4, Hausregel
     * movePriorityEnforced entfernt – „Zugpriorisierung erzwingen" nicht mehr
     * Teil des Systems).
     * 5: Dreifachwiederholung mit persistierter Zählung und Remis-Angebot
     * (drawOfferPending) sowie entfernter automatischer Blockade-Remis-Regel.
     */
    const val VERSION = 5

    const val TYPE_HELLO = "hello"
    const val TYPE_NEW_GAME = "new"
    const val TYPE_STATE = "state"
    const val TYPE_BYE = "bye"

    data class Message(val type: String, val payload: JSONObject = JSONObject()) {
        fun encode(): String =
            JSONObject().put("type", type).put("payload", payload).toString()
    }

    /** Dekodiert eine empfangene Zeile. Wirft bei ungültigem JSON. */
    fun decode(line: String): Message {
        val root = JSONObject(line)
        return Message(root.getString("type"), root.optJSONObject("payload") ?: JSONObject())
    }

    // ========== Nachrichten bauen ==========

    fun hello(deviceName: String): Message = Message(
        TYPE_HELLO,
        JSONObject().put("version", VERSION).put("name", deviceName)
    )

    /** Vollständiger Spielzustand nach einer lokalen Aktion des Senders. */
    fun state(gameJson: String): Message = Message(
        TYPE_STATE,
        JSONObject().put("game", gameJson)
    )

    /** Neues Spiel vom Host: vollständiger Spielzustand. */
    fun newGame(gameJson: String): Message = Message(
        TYPE_NEW_GAME,
        JSONObject().put("game", gameJson)
    )

    /** Neustart-Anforderung vom Gast (ohne Zustand). */
    fun newGameRequest(): Message = Message(TYPE_NEW_GAME)

    fun bye(): Message = Message(TYPE_BYE)

    /** Extrahiert den serialisierten Spielzustand aus einer `new`/`state`-Nachricht. */
    fun gameOf(message: Message): String? =
        if (message.payload.has("game")) message.payload.getString("game") else null

    // ========== Stapel-IDs ==========

    /**
     * Stabile ID für einen Stapel: H0/H1 (Hand), W0/W1 (Ablage), R0/R1 (Reserve),
     * T0-T7 (Tableau), F0-F7 (Ass-Stapel).
     */
    fun pileId(game: Game, pile: Pile): String? {
        for (i in 0..1) {
            if (pile === game.hands[i]) return "H$i"
            if (pile === game.wastes[i]) return "W$i"
            if (pile === game.reserves[i]) return "R$i"
        }
        for (i in game.tableau.indices) if (pile === game.tableau[i]) return "T$i"
        for (i in game.foundations.indices) if (pile === game.foundations[i]) return "F$i"
        return null
    }

    /** Löst eine Stapel-ID wieder in den Stapel des Spiels auf. */
    fun pileById(game: Game, id: String): Pile? {
        if (id.length != 2) return null
        val index = id[1] - '0'
        if (index !in 0..7) return null
        return when (id[0]) {
            'H' -> game.hands.getOrNull(index)
            'W' -> game.wastes.getOrNull(index)
            'R' -> game.reserves.getOrNull(index)
            'T' -> game.tableau.getOrNull(index)
            'F' -> game.foundations.getOrNull(index)
            else -> null
        }
    }
}
