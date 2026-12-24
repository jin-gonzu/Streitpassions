package com.example.streitpatience.server

/**
 * Raum-Verwaltung des Relay-Servers – reine Logik ohne Sockets, dadurch per
 * Unit-Test prüfbar ([RoomManagerTest]).
 *
 * Regeln:
 * - Erster Beitritt zu einem Raumcode -> Rolle `host`, zweiter -> `guest`,
 *   weitere -> Fehler `room_full`.
 * - Zeilen, die vor dem zweiten Mitglied eintreffen (z. B. das `hello` des
 *   Hosts), werden gepuffert und beim Beitritt des Gastes an diesen
 *   ausgeliefert ([flushBuffer]).
 * - Verlässt ein Mitglied den Raum, werden beide Verbindungen geschlossen und
 *   der Raum entfernt: Ohne Gegenpart ist die Partie nicht fortsetzbar, der
 *   verbleibende Client sieht EOF und meldet „Verbindung verloren".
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
            val peerName: String?,
            /** true, wenn der Raum mit diesem Beitritt voll geworden ist. */
            val roomFull: Boolean
        ) : JoinResult

        data class Error(val code: String, val message: String) : JoinResult
    }

    private class Room(val code: String) {
        val members = mutableListOf<Peer>()
        val buffer = ArrayDeque<String>()
    }

    private val rooms = HashMap<String, Room>()

    @Synchronized
    fun join(code: String, peer: Peer): JoinResult {
        if (rooms.containsKey(code)) {
            val room = rooms[code]!!
            if (room.members.size >= 2) {
                return JoinResult.Error(LobbyProtocol.ERR_ROOM_FULL, "Raum $code ist voll")
            }
        } else if (rooms.size >= maxRooms) {
            return JoinResult.Error(LobbyProtocol.ERR_SERVER_FULL, "Server hat die maximale Raumzahl erreicht")
        }
        val room = rooms.getOrPut(code) { Room(code) }
        val role = if (room.members.isEmpty()) LobbyProtocol.ROLE_HOST else LobbyProtocol.ROLE_GUEST
        room.members.add(peer)
        val peerName = room.members.firstOrNull { it !== peer }?.name
        return JoinResult.Joined(code, role, peerName, roomFull = room.members.size == 2)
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
     * nicht voll, wird die Zeile gepuffert (bounded).
     */
    @Synchronized
    fun relay(from: Peer, line: String) {
        val room = rooms.values.firstOrNull { r -> r.members.any { it === from } } ?: return
        val others = room.members.filter { it !== from }
        if (others.isEmpty()) {
            if (room.buffer.size < maxBufferedLines) room.buffer.addLast(line)
            return
        }
        for (p in others) p.sendLine(line)
    }

    /**
     * Entfernt [peer] aus seinem Raum. War der Raum danach leer, wird er
     * gelöscht; hatte er noch ein Mitglied, werden beide Peers geschlossen
     * (Partie ohne Gegenpart nicht fortsetzbar) und der Raum entfernt.
     */
    @Synchronized
    fun leave(peer: Peer) {
        val entry = rooms.entries.firstOrNull { (_, r) -> r.members.any { it === peer } } ?: return
        val room = entry.value
        room.members.removeAll { it === peer }
        if (room.members.isEmpty()) {
            rooms.remove(entry.key)
        } else {
            for (m in room.members.toList()) m.close()
            rooms.remove(entry.key)
        }
        peer.close()
    }

    @Synchronized
    fun roomCount(): Int = rooms.size

    @Synchronized
    fun roomSize(code: String): Int = rooms[code]?.members?.size ?: 0
}
