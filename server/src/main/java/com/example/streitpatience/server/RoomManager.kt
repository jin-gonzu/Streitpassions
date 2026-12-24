package com.example.streitpatience.server

/**
 * Raum-Verwaltung des Relay-Servers – reine Logik ohne Sockets, dadurch per
 * Unit-Test prüfbar ([RoomManagerTest]).
 *
 * Regeln:
 * - Erster Beitritt zu einem Raumcode -> Platz (Slot) 0 und Rolle `host`,
 *   zweiter -> freier Slot und Rolle `guest`, weitere -> Fehler `room_full`.
 * - Rolle (Raum-Host: Code sehen, Neustart-Recht) und Spieler-Slot
 *   (0 = Rot, 1 = Schwarz) sind entkoppelt: Verliert der Raum-Host die
 *   Verbindung, wird das verbleibende Mitglied Raum-Host, behält aber
 *   seinen Slot (und damit seine Farbe).
 * - Verlässt ein Mitglied den Raum, bleibt der Raum mit dem Verbleibenden
 *   OFFEN ([leave] benachrichtigt ihn per `peer_left`). Erst wenn das
 *   letzte Mitglied geht, wird der Raum gelöscht. Ein neuer Beitritt mit
 *   demselben Code übernimmt den freien Slot inkl. Spieler-Index
 *   ([join] benachrichtigt den Verbleibenden per `peer_joined`).
 * - Zeilen, die vor der ersten vollen Besetzung eintreffen (z. B. das
 *   `hello` des wartenden Hosts), werden gepuffert und beim Beitritt des
 *   Gastes an diesen ausgeliefert ([flushBuffer]). Sobald ein Raum einmal
 *   voll war, wird nicht mehr gepuffert – Zeilen ohne Gegenpart werden
 *   verworfen, damit kein veralteter Spielstand an einen Ersatzspieler
 *   geflusht wird (der Verbleibende sendet seinen aktuellen Stand nach
 *   dem Handshake ohnehin erneut).
 */
class RoomManager(
    private val maxRooms: Int = 1000,
    private val maxBufferedLines: Int = 100
) {
    /** Ein Client-Anschluss: Der Server schreibt Zeilen darüber und schließt ihn. */
    interface Peer {
        val name: String
        /** Darf nicht werfen; Fehler werden intern als „Peer tot" behandelt. */
        fun sendLine(line: String)
        fun close()
    }

    sealed interface JoinResult {
        data class Joined(
            val room: String,
            val role: String,
            /** Spieler-Index des übernommenen Platzes (0 = Rot, 1 = Schwarz). */
            val slot: Int,
            val peerName: String?,
            /** true, wenn der Raum mit diesem Beitritt voll geworden ist. */
            val roomFull: Boolean
        ) : JoinResult

        data class Error(val code: String, val message: String) : JoinResult
    }

    private class Member(val peer: Peer, val slot: Int)

    private class Room(val code: String) {
        val members = mutableListOf<Member>()
        val buffer = ArrayDeque<String>()
        /** Raum-Host-Rolle – entkoppelt vom Spieler-Slot. */
        var host: Peer? = null
        /** True, sobald der Raum einmal voll war (ab dann wird nicht mehr gepuffert). */
        var everFull = false
    }

    private val rooms = HashMap<String, Room>()

    @Synchronized
    fun join(code: String, peer: Peer): JoinResult {
        val existing = rooms[code]
        if (existing != null && existing.members.size >= 2) {
            return JoinResult.Error(LobbyProtocol.ERR_ROOM_FULL, "Raum $code ist voll")
        }
        if (existing == null && rooms.size >= maxRooms) {
            return JoinResult.Error(LobbyProtocol.ERR_SERVER_FULL, "Server hat die maximale Raumzahl erreicht")
        }
        val room = rooms.getOrPut(code) { Room(code) }
        // Wiederbesetzung: Der Platz wurde durch ein vorheriges Verlassen frei.
        val rejoin = room.everFull
        val slot = if (room.members.isEmpty()) 0 else 1 - room.members[0].slot
        val role = if (room.members.isEmpty()) LobbyProtocol.ROLE_HOST else LobbyProtocol.ROLE_GUEST
        if (room.host == null) room.host = peer
        room.members.add(Member(peer, slot))
        val roomFull = room.members.size == 2
        if (roomFull) room.everFull = true
        val peerName = room.members.firstOrNull { it.peer !== peer }?.peer?.name
        // Dem verbleibenden Mitglied den Neuankömmling melden (Lobby-Nachricht,
        // kein Spiel-Relay) – nur beim Wiederbesetzen eines frei gewordenen
        // Platzes; der Erstbeitritt läuft unverändert über das relayed hello.
        if (roomFull && rejoin) {
            for (m in room.members) {
                if (m.peer !== peer) m.peer.sendLine(LobbyProtocol.peerJoined(code, peer.name))
            }
        }
        return JoinResult.Joined(code, role, slot, peerName, roomFull)
    }

    /** Liefert die gepufferten Zeilen (z. B. hello des Hosts) an den neu beigetretenen Gast aus. */
    @Synchronized
    fun flushBuffer(code: String, to: Peer) {
        val room = rooms[code] ?: return
        for (line in room.buffer) to.sendLine(line)
        room.buffer.clear()
    }

    /**
     * Leitet eine Spiel-Nachricht an den Gegenpart weiter. Ist der Raum noch
     * nie voll gewesen (wartender Host), wird die Zeile gepuffert (bounded);
     * danach werden Zeilen ohne Gegenpart verworfen (siehe Klassendoku).
     */
    @Synchronized
    fun relay(from: Peer, line: String) {
        val room = rooms.values.firstOrNull { r -> r.members.any { it.peer === from } } ?: return
        val others = room.members.filter { it.peer !== from }
        if (others.isEmpty()) {
            if (!room.everFull && room.buffer.size < maxBufferedLines) room.buffer.addLast(line)
            return
        }
        for (m in others) m.peer.sendLine(line)
    }

    /**
     * Entfernt [peer] aus seinem Raum. Bleibt ein Mitglied übrig, bleibt der
     * Raum offen: Das verbleibende Mitglied wird (neu) Raum-Host und erhält
     * eine `peer_left`-Nachricht – seine Verbindung bleibt bestehen. War
     * [peer] das letzte Mitglied, wird der Raum gelöscht.
     */
    @Synchronized
    fun leave(peer: Peer) {
        val entry = rooms.entries.firstOrNull { (_, r) -> r.members.any { it.peer === peer } } ?: return
        val room = entry.value
        room.members.removeAll { it.peer === peer }
        if (room.host === peer) room.host = room.members.firstOrNull()?.peer
        peer.close()
        if (room.members.isEmpty()) {
            rooms.remove(entry.key)
            return
        }
        val remaining = room.members[0]
        remaining.peer.sendLine(
            LobbyProtocol.peerLeft(entry.key, peer.name, host = room.host === remaining.peer)
        )
    }

    @Synchronized
    fun roomCount(): Int = rooms.size

    @Synchronized
    fun roomSize(code: String): Int = rooms[code]?.members?.size ?: 0
}
