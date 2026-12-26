package com.example.streitpatience.multiplayer

import com.example.streitpatience.Game
import com.example.streitpatience.Pile
import org.json.JSONObject

/**
 * Textprotokoll für den Multiplayer (Online über Relay-Server).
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
     * 6: „Stopp!“-Ruf als eigene Protokoll-Nachricht (stopp) und lastStopp
     * im serialisierten Spielzustand – online wird der Ruf auf dem Gerät
     * des Säumigen ausgeführt (dort existiert die Zug-Historie).
     * 7: Raum bleibt bei Verbindungsverlust offen – Lobby-Nachrichten
     * peer_left/peer_joined, `joined` mit Spieler-Slot statt Rollen-Mapping
     * (host/guest ist jetzt die Raum-Host-Rolle, entkoppelt vom
     * Spieler-Index), Rejoin mit Zustands-Sync durch den Verbleibenden.
     */
    const val VERSION = 7

    const val TYPE_HELLO = "hello"
    const val TYPE_NEW_GAME = "new"
    const val TYPE_STATE = "state"
    const val TYPE_BYE = "bye"
    const val TYPE_STOPP = "stopp"

    // ========== Lobby-Nachrichten (nur Client <-> Online-Relay-Server) ==========
    // Der Relay-Server (server/-Modul im Repo) spricht vor dem Spiel-Protokoll
    // ein kleines Lobby-Protokoll. Diese Typen wertet nur TcpGameConnection aus;
    // sie werden nie an den Spiel-Peer gesendet.
    const val TYPE_JOIN = "join"
    const val TYPE_JOINED = "joined"
    const val TYPE_PEER_LEFT = "peer_left"
    const val TYPE_PEER_JOINED = "peer_joined"
    const val TYPE_ERROR = "error"

    const val ROLE_HOST = "host"
    const val ROLE_GUEST = "guest"

    /** Raumcodes: 4 Zeichen aus einem ohne Verwechslung lesbaren Alphabet (kein O/0, I/1). */
    const val ROOM_LENGTH = 4
    const val ROOM_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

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
        JSONObject().put("version", VERSION).put("name", sanitizeDisplayName(deviceName))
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

    /** „Stopp!“-Ruf an den Gegner: Bitte, den Anspruch lokal auszuführen
     *  (auf dem Gerät des Säumigen existiert die Zug-Historie für das
     *  Rückgängigmachen). Payload: caller = Index des Rufenden. */
    fun stopp(caller: Int): Message = Message(
        TYPE_STOPP,
        JSONObject().put("caller", caller)
    )

    /** Liest den Rufenden aus einer `stopp`-Nachricht; null bei fehlendem/ungültigem Feld. */
    fun stoppCallerOf(message: Message): Int? =
        message.payload.optInt("caller", -1).takeIf { it in 0..1 }

    /** Extrahiert den serialisierten Spielzustand aus einer `new`/`state`-Nachricht. */
    fun gameOf(message: Message): String? =
        if (message.payload.has("game")) message.payload.getString("game") else null

    // ========== Lobby-Nachrichten bauen/lesen ==========

    /** Allererste Zeile an den Relay-Server: Raum beitreten/anlegen. */
    fun join(room: String, name: String): Message = Message(
        TYPE_JOIN,
        JSONObject().put("room", normalizeRoomCode(room)).put("name", sanitizeDisplayName(name))
    )

    /** Server-Antwort join (wird serverseitig gebaut; hier nur gelesen).
     *  role = Raum-Host-Rolle (host/guest), slot = Spieler-Index 0/1. */
    fun joined(room: String, role: String, slot: Int, peerName: String?): Message = Message(
        TYPE_JOINED,
        JSONObject().put("room", room).put("role", role).put("slot", slot)
            .apply { if (peerName != null) put("peer", peerName) }
    )

    /** Server-Meldung peer_left (wird serverseitig gebaut; hier nur gelesen):
     *  Der Gegenpart hat den Raum verlassen, der Raum bleibt offen.
     *  host = true, wenn der Empfänger (neu) Raum-Host ist. */
    fun peerLeft(room: String, peerName: String?, host: Boolean): Message = Message(
        TYPE_PEER_LEFT,
        JSONObject().put("room", room).put("host", host)
            .apply { if (peerName != null) put("peer", peerName) }
    )

    /** Server-Meldung peer_joined (wird serverseitig gebaut; hier nur gelesen):
     *  Ein (Ersatz-)Spieler hat den freien Platz übernommen. */
    fun peerJoined(room: String, peerName: String?): Message = Message(
        TYPE_PEER_JOINED,
        JSONObject().put("room", room)
            .apply { if (peerName != null) put("peer", peerName) }
    )

    /** Server-Antwort bei abgelehntem Beitritt. */
    fun lobbyError(code: String, message: String): Message = Message(
        TYPE_ERROR,
        JSONObject().put("code", code).put("message", message)
    )

    /** Spieler-Index aus einer `joined`-Nachricht (0 = Rot, 1 = Schwarz);
     *  null bei fehlendem/ungültigem Feld. */
    fun slotOf(message: Message): Int? =
        message.payload.optInt("slot", -1).takeIf { it in 0..1 }

    /** True, wenn eine `joined`-Nachricht die Raum-Host-Rolle vergibt. */
    fun isRoomHostRole(message: Message): Boolean =
        message.payload.optString("role") == ROLE_HOST

    /** Host-Flag aus einer `peer_left`-Nachricht (Empfänger ist Raum-Host). */
    fun peerLeftHostOf(message: Message): Boolean =
        message.payload.optBoolean("host", false)

    /** Anzeigename des Gegenparts aus einer Lobby-Nachricht: fehlender Peer
     *  liefert null, vorhandene Namen werden mit [sanitizeDisplayName]
     *  bereinigt (Server-Angaben sind nicht vertrauenswürdig). */
    fun peerNameOf(message: Message): String? =
        message.payload.optString("peer").ifEmpty { null }?.let { sanitizeDisplayName(it) }

    /** Fehlermeldung aus einer `error`-Nachricht. */
    fun errorMessageOf(message: Message): String? =
        message.payload.optString("message").ifEmpty { null }

    fun normalizeRoomCode(code: String): String = code.trim().uppercase()

    fun isValidRoomCode(code: String): Boolean =
        code.length == ROOM_LENGTH && code.all { it in ROOM_ALPHABET }

    /** Namenslimit (Issue #77): 16 Zeichen – wie ScoreStore.MAX_NAME_LENGTH,
     *  damit Online-Namen (hello/join) dasselbe Limit haben wie lokale Namen
     *  (Online-Namen laufen NICHT über ScoreStore.normalize). */
    private const val MAX_NAME_LENGTH = 16

    /**
     * Bereinigt einen Anzeigenamen: Steuerzeichen entfernen, trimmen, auf
     * 16 Zeichen kürzen (Issue #77); leer ergibt "?". Schützt die UI davor,
     * dass ein Gegenpart per überlangem oder präpariertem Namen spooft
     * (hello-Namen gehen peer-to-peer und werden vom Server nicht gekürzt).
     */
    fun sanitizeDisplayName(name: String): String {
        val cleaned = name.filter { !it.isISOControl() }.trim().take(MAX_NAME_LENGTH)
        return cleaned.ifEmpty { "?" }
    }

    /**
     * Zufallsquelle für Raumcodes: SecureRandom – ein vorhersagbarer
     * java.util.Random (Zeit-Seed) würde Raumcodes erraten lassen.
     */
    internal val defaultCodeRandom: java.util.Random = java.security.SecureRandom()

    /** Zufälliger Raumcode für „Online hosten“ (Client-seitig erzeugt). */
    fun randomRoomCode(random: java.util.Random = defaultCodeRandom): String =
        (1..ROOM_LENGTH).joinToString("") { ROOM_ALPHABET[random.nextInt(ROOM_ALPHABET.length)].toString() }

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
