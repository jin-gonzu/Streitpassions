package com.example.streitpatience.server

import org.json.JSONObject

/**
 * Lobby-Protokoll zwischen App und Relay-Server. Zeilenbasiertes JSON im
 * gleichen Format wie das Spiel-Protokoll der App:
 * `{"type":"...","payload":{...}}`, eine Nachricht pro Zeile ('\n').
 *
 * Der Server versteht ausschließlich diese Lobby-Nachrichten. Sobald ein
 * Raum zwei Mitglieder hat, leitet er nur noch valide Spiel-Nachrichten
 * 1:1 an den jeweiligen Gegenpart weiter ([relayableGameType]) – Lobby-
 * Typen, unbekannte Typen und fehlerhaftes JSON erreicht den Gegenpart
 * nie (sonst könnte ein Client gefälschte Lobby-Nachrichten spoofen).
 *
 * - `join`        : Client -> Server, allererste Zeile nach Verbindungsaufbau
 *                   (Raumcode + Anzeigename). Legt den Raum an, falls nötig.
 * - `joined`      : Server -> Client: Beitritt bestätigt, Rolle host/guest
 *                   (Raum-Host-Rolle), `slot` = Spieler-Index 0/1 des Platzes
 *                   (+ Name des Gegenparts, falls schon vorhanden).
 * - `peer_left`   : Server -> verbleibendes Mitglied: Der Gegenpart hat den
 *                   Raum verlassen; der Raum bleibt offen, das verbleibende
 *                   Mitglied ist (weiterhin) Raum-Host (`host`).
 * - `peer_joined` : Server -> verbleibendes Mitglied: Ein (Ersatz-)Spieler
 *                   hat den frei gewordenen Platz übernommen.
 * - `error`       : Server -> Client: Beitritt abgelehnt (code + message),
 *                   danach wird die Verbindung serverseitig geschlossen.
 *
 * Raum-Host-Rolle und Spieler-Index (slot) sind bewusst entkoppelt: Verliert
 * der Host die Verbindung, wird der Gast Raum-Host, behält aber seinen
 * Spieler-Index (und damit seine Farbe).
 */
object LobbyProtocol {
    const val TYPE_JOIN = "join"
    const val TYPE_JOINED = "joined"
    const val TYPE_PEER_LEFT = "peer_left"
    const val TYPE_PEER_JOINED = "peer_joined"
    const val TYPE_ERROR = "error"

    const val ROLE_HOST = "host"
    const val ROLE_GUEST = "guest"

    const val ERR_BAD_JOIN = "bad_join"
    const val ERR_BAD_ROOM = "bad_room"
    const val ERR_ROOM_FULL = "room_full"
    const val ERR_SERVER_FULL = "server_full"

    /** Zu viele join-Versuche von derselben IP im Zeitfenster des Servers. */
    const val ERR_RATE_LIMITED = "rate_limited"

    // Spiel-Nachrichtentypen des App-Protokolls (MultiplayerProtocol, dort
    // TYPE_HELLO/TYPE_NEW_GAME/TYPE_STATE/TYPE_BYE/TYPE_STOPP). Der Server
    // kennt die App-Abhängigkeit bewusst nicht und spiegelt nur die Namen –
    // Protokollversion und Nachrichtenformat bleiben unverändert.
    const val GAME_HELLO = "hello"
    const val GAME_NEW = "new"
    const val GAME_STATE = "state"
    const val GAME_BYE = "bye"
    const val GAME_STOPP = "stopp"

    /** Typen, die das Relay nach dem Join an den Gegenpart weiterleiten darf. */
    private val relayableTypes =
        setOf(GAME_HELLO, GAME_NEW, GAME_STATE, GAME_BYE, GAME_STOPP)

    /**
     * Relay-Policy: Nur valide JSON-Objekte mit einem Spiel-Typ aus
     * [relayableTypes] dürfen an den Gegenpart gelangen. Reservierte
     * Lobby-Typen (`join`/`joined`/`peer_left`/`peer_joined`/`error`),
     * unbekannte/fehlende Typen und fehlerhaftes JSON werden verworfen.
     * Greift zentral in `RoomManager.relay`, damit sie kein Aufrufer
     * (auch kein Unit-Test) umgehen kann; vom Server selbst erzeugte
     * Lobby-Antworten laufen außerhalb des Relays weiter unbeeinflusst.
     *
     * @return der Typ der Nachricht, wenn sie relaybar ist, sonst null.
     */
    fun relayableGameType(line: String): String? = try {
        val type = JSONObject(line).optString("type")
        if (type in relayableTypes) type else null
    } catch (e: Exception) {
        null
    }


    /** Raumcodes: 4 Zeichen aus einem ohne Verwechslung lesbaren Alphabet (kein O/0, I/1). */
    const val ROOM_LENGTH = 4
    const val ROOM_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    private const val MAX_NAME_LENGTH = 24

    fun normalizeRoomCode(code: String): String = code.trim().uppercase()

    fun isValidRoomCode(code: String): Boolean =
        code.length == ROOM_LENGTH && code.all { it in ROOM_ALPHABET }

    fun join(room: String, name: String): String =
        JSONObject()
            .put("type", TYPE_JOIN)
            .put("payload", JSONObject().put("room", room).put("name", name))
            .toString()

    fun joined(room: String, role: String, slot: Int, peerName: String?): String =
        JSONObject()
            .put("type", TYPE_JOINED)
            .put(
                "payload",
                JSONObject()
                    .put("room", room)
                    .put("role", role)
                    .put("slot", slot)
                    .apply { if (peerName != null) put("peer", peerName) }
            )
            .toString()

    /**
     * Server -> verbleibendes Mitglied: Der Gegenpart [peerName] hat den Raum
     * verlassen. [host] = true, wenn das empfangende Mitglied (neu) Raum-Host
     * ist – im halb offnen Raum ist das immer der Fall.
     */
    fun peerLeft(room: String, peerName: String?, host: Boolean): String =
        JSONObject()
            .put("type", TYPE_PEER_LEFT)
            .put(
                "payload",
                JSONObject()
                    .put("room", room)
                    .put("host", host)
                    .apply { if (peerName != null) put("peer", peerName) }
            )
            .toString()

    /** Server -> verbleibendes Mitglied: [peerName] hat den freien Platz übernommen. */
    fun peerJoined(room: String, peerName: String?): String =
        JSONObject()
            .put("type", TYPE_PEER_JOINED)
            .put(
                "payload",
                JSONObject()
                    .put("room", room)
                    .apply { if (peerName != null) put("peer", peerName) }
            )
            .toString()

    fun error(code: String, message: String): String =
        JSONObject()
            .put("type", TYPE_ERROR)
            .put("payload", JSONObject().put("code", code).put("message", message))
            .toString()

    data class Join(val room: String, val name: String)

    /** Rolle, Spieler-Slot und Gegenpart-Name aus einer `joined`-Zeile. */
    data class JoinedInfo(val role: String, val slot: Int, val peer: String?)

    /** Name des Gegangenen und Host-Flag aus einer `peer_left`-Zeile. */
    data class PeerLeftInfo(val peer: String?, val host: Boolean)

    /**
     * Parst die allererste Zeile eines Clients als `join`-Nachricht.
     * @return null, wenn die Zeile kein gültiges join ist (Raumcode-Prüfung inklusive).
     */
    fun parseJoin(line: String): Join? = try {
        val root = JSONObject(line)
        if (root.optString("type") != TYPE_JOIN) {
            null
        } else {
            val payload = root.optJSONObject("payload")
            val room = payload?.let { normalizeRoomCode(it.optString("room")) }
            if (payload == null || room == null || !isValidRoomCode(room)) {
                null
            } else {
                Join(room, sanitizeName(payload.optString("name")))
            }
        }
    } catch (e: Exception) {
        null
    }

    /**
     * Bereinigt einen Anzeigenamen wie die App
     * (`MultiplayerProtocol.sanitizeDisplayName`): ISO-Steuerzeichen
     * entfernen, trimmen, auf [MAX_NAME_LENGTH] Zeichen kürzen; leer
     * ergibt "?". Verhindert, dass ein präparierter Name (z. B. mit
     * Control-Zeichen) vom Server unverändert an den Gegenpart gelangt.
     */
    private fun sanitizeName(name: String): String =
        name.filter { !it.isISOControl() }.trim().take(MAX_NAME_LENGTH).ifEmpty { "?" }


    /** Liest role/slot/peer aus einer `joined`-Zeile (für Tests und Debugging). */
    fun parseJoined(line: String): JoinedInfo? = try {
        val root = JSONObject(line)
        if (root.optString("type") != TYPE_JOINED) {
            null
        } else {
            val p = root.getJSONObject("payload")
            JoinedInfo(
                p.getString("role"),
                p.optInt("slot", -1),
                p.optString("peer").ifEmpty { null }
            )
        }
    } catch (e: Exception) {
        null
    }

    /** Liest peer/host aus einer `peer_left`-Zeile (für Tests und Debugging). */
    fun parsePeerLeft(line: String): PeerLeftInfo? = try {
        val root = JSONObject(line)
        if (root.optString("type") != TYPE_PEER_LEFT) {
            null
        } else {
            val p = root.getJSONObject("payload")
            PeerLeftInfo(p.optString("peer").ifEmpty { null }, p.optBoolean("host", false))
        }
    } catch (e: Exception) {
        null
    }

    /** Liest den Namen des Neuankömmlings aus einer `peer_joined`-Zeile. */
    fun parsePeerJoined(line: String): String? = try {
        val root = JSONObject(line)
        if (root.optString("type") != TYPE_PEER_JOINED) {
            null
        } else {
            root.getJSONObject("payload").optString("peer").ifEmpty { null }
        }
    } catch (e: Exception) {
        null
    }

    /** Liest code/message aus einer `error`-Zeile (für Tests und Debugging). */
    fun parseError(line: String): Pair<String, String>? = try {
        val root = JSONObject(line)
        if (root.optString("type") != TYPE_ERROR) {
            null
        } else {
            val p = root.getJSONObject("payload")
            p.getString("code") to p.getString("message")
        }
    } catch (e: Exception) {
        null
    }
}
