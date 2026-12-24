package com.example.streitpatience.server

import org.json.JSONObject

/**
 * Lobby-Protokoll zwischen App und Relay-Server. Zeilenbasiertes JSON im
 * gleichen Format wie das Spiel-Protokoll der App:
 * `{"type":"...","payload":{...}}`, eine Nachricht pro Zeile ('\n').
 *
 * Der Server versteht ausschließlich diese Lobby-Nachrichten. Sobald ein
 * Raum zwei Mitglieder hat, leitet er alle weiteren Zeilen nur noch 1:1 an
 * den jeweiligen Gegenpart weiter (dumb relay) – die Spiel-Nachrichten
 * (`hello`/`new`/`state`/`bye` aus MultiplayerProtocol der App) liest er
 * nicht mit.
 *
 * - `join`   : Client -> Server, allererste Zeile nach Verbindungsaufbau
 *              (Raumcode + Anzeigename). Legt den Raum an, falls nötig.
 * - `joined` : Server -> Client: Beitritt bestätigt, Rolle host/guest (+ Name
 *              des Gegenparts, falls schon vorhanden).
 * - `error`  : Server -> Client: Beitritt abgelehnt (code + message), danach
 *              wird die Verbindung serverseitig geschlossen.
 */
object LobbyProtocol {
    const val TYPE_JOIN = "join"
    const val TYPE_JOINED = "joined"
    const val TYPE_ERROR = "error"

    const val ROLE_HOST = "host"
    const val ROLE_GUEST = "guest"

    const val ERR_BAD_JOIN = "bad_join"
    const val ERR_BAD_ROOM = "bad_room"
    const val ERR_ROOM_FULL = "room_full"
    const val ERR_SERVER_FULL = "server_full"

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

    fun joined(room: String, role: String, peerName: String?): String =
        JSONObject()
            .put("type", TYPE_JOINED)
            .put(
                "payload",
                JSONObject()
                    .put("room", room)
                    .put("role", role)
                    .apply { if (peerName != null) put("peer", peerName) }
            )
            .toString()

    fun error(code: String, message: String): String =
        JSONObject()
            .put("type", TYPE_ERROR)
            .put("payload", JSONObject().put("code", code).put("message", message))
            .toString()

    data class Join(val room: String, val name: String)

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
                val name = payload.optString("name").trim().take(MAX_NAME_LENGTH).ifEmpty { "?" }
                Join(room, name)
            }
        }
    } catch (e: Exception) {
        null
    }

    /** Liest role/peer aus einer `joined`-Zeile (für Tests und Debugging). */
    fun parseJoined(line: String): Pair<String, String?>? = try {
        val root = JSONObject(line)
        if (root.optString("type") != TYPE_JOINED) {
            null
        } else {
            val p = root.getJSONObject("payload")
            p.getString("role") to p.optString("peer").ifEmpty { null }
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
