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
 * - Zeilen, die vor der ersten vollen Besetzung eintreffen, werden gepuffert
 *   und beim Beitritt des Gastes an diesen ausgeliefert ([flushBuffer]).
 *   Gepuffert werden ausschließlich valide `hello`-Spiel-Nachrichten –
 *   `state`/`new`/etc. eines allein wartenden Clients veralten und dürfen
 *   den Gegenpart nie erreichen. Der Puffer ist zusätzlich begrenzt: pro
 *   Raum nach Zeilenzahl ([maxBufferedLines]) und Zeichen
 *   ([maxBufferedCharsPerRoom]) sowie global über alle Räume nach Zeichen
 *   ([maxBufferedCharsTotal]); beim Flush und beim Löschen eines Raums
 *   werden die Zeichen-Kontingente wieder freigegeben. Sobald ein Raum
 *   einmal voll war, wird nicht mehr gepuffert – Zeilen ohne Gegenpart
 *   werden verworfen, damit kein veralteter Spielstand an einen
 *   Ersatzspieler geflusht wird (der Verbleibende sendet seinen aktuellen
 *   Stand nach dem Handshake ohnehin erneut).
 *
 * Threading: Alle Strukturänderungen UND alle Peer-Benachrichtigungen
 * (sendLine = nicht blockierendes Enqueue in die Peer-Queue, siehe
 * [Peer] und [SocketPeer]) laufen unter [lock] – dadurch ist die
 * Benachrichtigungs-Reihenfolge von join/leave/flush/relay je Peer
 * deterministisch (identisch zur Lock-Reihenfolge). Nur [Peer.close] des
 * Gehenden läuft in [leave] bewusst NACH dem Lock (close wartet gebunden
 * auf das Auslaufen des Writer-Threads und darf den Manager nicht
 * blockieren); das betrifft eine andere Verbindung als die peer_left-
 * Zustellung, die Reihenfolge zwischen beiden ist kein Teil des Protokolls.
 */
class RoomManager(
    private val maxRooms: Int = 1000,
    private val maxBufferedLines: Int = 100,
    /** Max. gepufferte Zeichen je Raum (Richtwert 16 Ki). */
    private val maxBufferedCharsPerRoom: Int = 16 * 1024,
    /** Max. gepufferte Zeichen über alle Räume hinweg (Richtwert 256 Ki). */
    private val maxBufferedCharsTotal: Int = 256 * 1024
) {
    /**
     * Ein Client-Anschluss: Der Server schreibt Zeilen darüber und schließt ihn.
     */
    interface Peer {
        val name: String

        /**
         * Stellt eine Zeile beim Peer bereit. Muss NICHT blockierend sein
         * (typisch: begrenztes Enqueue in eine Outbound-Queue) und darf
         * nicht werfen; Fehler werden intern als „Peer tot“ behandelt.
         * Der RoomManager ruft sendLine unter seinem Lock auf, um die
         * Benachrichtigungs-Reihenfolge deterministisch zu halten –
         * blockierendes Socket-I/O gehört in einen Writer-Thread
         * (siehe [SocketPeer]).
         */
        fun sendLine(line: String)

        /** Darf gebunden blockieren (Drain); der RoomManager ruft close außerhalb seines Locks. */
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
        /** Aktuell gepufferte Zeichen dieses Raums (für die Limits). */
        var bufferedChars = 0
        /** Raum-Host-Rolle – entkoppelt vom Spieler-Slot. */
        var host: Peer? = null
        /** True, sobald der Raum einmal voll war (ab dann wird nicht mehr gepuffert). */
        var everFull = false
    }

    private val rooms = HashMap<String, Room>()

    /** Aktuell gepufferte Zeichen über alle Räume (für [maxBufferedCharsTotal]). */
    private var totalBufferedChars = 0

    /** Monitor der Raum-Verwaltung; Enqueues laufen darunter, close nie. */
    private val lock = Any()

    fun join(code: String, peer: Peer): JoinResult = synchronized(lock) { joinLocked(code, peer) }

    private fun joinLocked(code: String, peer: Peer): JoinResult {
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
        // sendLine ist ein nicht blockierendes Enqueue und darf daher unter
        // dem Lock laufen: Die Reihenfolge relativ zu leave/flush/relay
        // bleibt dadurch deterministisch (Lock-Reihenfolge).
        if (roomFull && rejoin) {
            for (m in room.members) {
                if (m.peer !== peer) m.peer.sendLine(LobbyProtocol.peerJoined(code, peer.name))
            }
        }
        return JoinResult.Joined(code, role, slot, peerName, roomFull)
    }

    /**
     * Liefert die gepufferten Zeilen (z. B. hello des Hosts) an den neu
     * beigetretenen Gast aus und gibt das Zeichen-Kontingent des Raums
     * im globalen Limit wieder frei. Die Zustellung (Enqueue) läuft unter
     * dem Lock: Der Puffer geht als unteilbarer Block raus und kann mit
     * einem gleichzeitigen Relay nicht verflochten werden.
     */
    fun flushBuffer(code: String, to: Peer) {
        synchronized(lock) {
            val room = rooms[code] ?: return
            for (line in room.buffer) to.sendLine(line)
            totalBufferedChars -= room.bufferedChars
            room.buffer.clear()
            room.bufferedChars = 0
        }
    }

    /**
     * Leitet eine Spiel-Nachricht an den Gegenpart weiter. Die Relay-Policy
     * ([LobbyProtocol.relayableGameType]) greift hier zentral: Reservierte
     * Lobby-Typen, unbekannte Typen und fehlerhaftes JSON werden verworfen
     * (auch aus dem Puffer herausgehalten) – auch direkte Aufrufer (z. B.
     * Unit-Tests) können sie nicht umgehen. Die Prüfung läuft bewusst vor
     * dem Lock, damit im Lock kein JSON-Parsing anfällt; das Enqueue an den
     * Gegenpart läuft dagegen unter dem Lock (deterministische Reihenfolge).
     *
     * Ist der Raum noch nie voll gewesen (wartender Host), wird nur ein
     * valides `hello` gepuffert (bounded); danach werden Zeilen ohne
     * Gegenpart verworfen (siehe Klassendoku).
     */
    fun relay(from: Peer, line: String) {
        val type = LobbyProtocol.relayableGameType(line) ?: return
        synchronized(lock) { relayLocked(from, line, type) }
    }

    private fun relayLocked(from: Peer, line: String, type: String) {
        val room = rooms.values.firstOrNull { r -> r.members.any { it.peer === from } } ?: return
        val others = room.members.filter { it.peer !== from }
        if (others.isEmpty()) {
            if (!room.everFull &&
                type == LobbyProtocol.GAME_HELLO &&
                room.buffer.size < maxBufferedLines &&
                room.bufferedChars + line.length <= maxBufferedCharsPerRoom &&
                totalBufferedChars + line.length <= maxBufferedCharsTotal
            ) {
                room.buffer.addLast(line)
                room.bufferedChars += line.length
                totalBufferedChars += line.length
            }
            return
        }
        for (m in others) m.peer.sendLine(line)
    }

    /**
     * Entfernt [peer] aus seinem Raum. Bleibt ein Mitglied übrig, bleibt der
     * Raum offen: Das verbleibende Mitglied wird (neu) Raum-Host und erhält
     * unter dem Lock eine `peer_left`-Nachricht – seine Verbindung bleibt
     * bestehen. War [peer] das letzte Mitglied, wird der Raum gelöscht.
     *
     * close des Gehenden läuft bewusst NACH dem Lock (gebundener Drain,
     * siehe [Peer.close]); es betrifft eine andere Verbindung als die
     * peer_left-Zustellung, deshalb ist deren Reihenfolge untereinander
     * kein Teil des Protokolls.
     */
    fun leave(peer: Peer) {
        val schliessen = synchronized(lock) { leaveLocked(peer) } ?: return
        schliessen.close()
    }

    private fun leaveLocked(peer: Peer): Peer? {
        val entry = rooms.entries.firstOrNull { (_, r) -> r.members.any { it.peer === peer } } ?: return null
        val room = entry.value
        room.members.removeAll { it.peer === peer }
        if (room.host === peer) room.host = room.members.firstOrNull()?.peer
        if (room.members.isEmpty()) {
            // Gepufferte Zeichen des gelöschten Raums im globalen Limit freigeben.
            totalBufferedChars -= room.bufferedChars
            room.buffer.clear()
            room.bufferedChars = 0
            rooms.remove(entry.key)
        } else {
            val remaining = room.members[0]
            remaining.peer.sendLine(
                LobbyProtocol.peerLeft(entry.key, peer.name, host = room.host === remaining.peer)
            )
        }
        return peer
    }

    fun roomCount(): Int = synchronized(lock) { rooms.size }

    fun roomSize(code: String): Int = synchronized(lock) { rooms[code]?.members?.size ?: 0 }
}
