package com.example.streitpatience.server

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext

/**
 * TCP-Relay-Server für Online-Partien der Streitpatience-App.
 *
 * Pro Verbindung (Thread): allererste Zeile muss ein Lobby-`join` sein
 * (Raum + Name). Der Server antwortet `joined` (Rolle host/guest + Spieler-
 * Slot) oder `error` (z. B. `room_full`) und schließt bei Fehler. Danach
 * werden alle Zeilen 1:1 an den Gegenpart im selben Raum durchgereicht – das
 * Spiel-Protokoll (`hello`/`new`/`state`/`bye`) wird nicht interpretiert.
 *
 * Verlässt ein Spieler den Raum, bleibt der Raum mit dem Verbleibenden offen
 * (dieser erhält `peer_left` und wird ggf. neuer Raum-Host); ein neuer
 * Beitritt mit demselben Code übernimmt den freien Platz (`peer_joined` an
 * den Verbleibenden). Erst wenn beide gegangen sind, wird der Raum gelöscht.
 *
 * TLS: Wird ein [SSLContext] übergeben (PKCS12-Keystore, z. B. Let's Encrypt
 * via certbot), lauscht der Server mit TLS – dann ist keine Reverse-Proxy
 * davor nötig. Ohne SSLContext: Klartext, nur für das LAN gedacht.
 *
 * bewusst ohne Frameworks: eine Handvoll Threads + RoomManager reichen für
 * ein paar gleichzeitige 2-Spieler-Partien auf einem Raspberry Pi 3.
 */
class RelayServer(
    private val port: Int,
    private val bindAddress: String = "0.0.0.0",
    private val sslContext: SSLContext? = null,
    private val roomManager: RoomManager = RoomManager(),
    private val maxLineChars: Int = 256 * 1024,
    /** Maximal gleichzeitig offene Verbindungen (DoS-Schutz, Default für Raspberry Pi 3). */
    private val maxConnections: Int = 64,
    /** Max. join-Versuche pro Remote-IP innerhalb von [joinWindowMillis]. */
    private val maxJoinsPerWindow: Int = 30,
    private val joinWindowMillis: Long = 60_000,
    /** Injizierbare Uhr, damit Tests das Zeitfenster deterministisch steuern können. */
    private val now: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = ::println
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null

    /** Anzahl aktuell offener Verbindungen – begrenzt durch [maxConnections]. */
    private val activeConnections = AtomicInteger(0)

    /** Zeitstempel der join-Versuche je Remote-IP (älteste zuerst). */
    private val joinVersuche = HashMap<String, ArrayDeque<Long>>()

    /** Tatsächlich gebundener Port (nützlich bei port=0 in Tests); -1 vor start(). */
    @Volatile
    var boundPort: Int = -1
        private set

    /** Startet den Accept-Loop (blockiert den aufrufenden Thread). */
    fun start() {
        val ss = if (sslContext != null) {
            sslContext.serverSocketFactory.createServerSocket(
                port, 50, InetAddress.getByName(bindAddress)
            )
        } else {
            ServerSocket(port, 50, InetAddress.getByName(bindAddress))
        }
        serverSocket = ss
        boundPort = ss.localPort
        running.set(true)
        log("RelayServer lauscht auf $bindAddress:${ss.localPort} (TLS: ${sslContext != null})")
        while (running.get()) {
            val socket = try {
                ss.accept()
            } catch (e: Exception) {
                if (running.get()) log("accept fehlgeschlagen: ${e.message}")
                break
            }
            // Connection-Cap: Ist das Limit erreicht, wird die Verbindung SOFORT
            // geschlossen, bevor ein Handler-Thread gespawnt wird – ein Angreifer
            // kann so weder Threads noch Memory erschöpfen.
            if (activeConnections.get() >= maxConnections) {
                log("Verbindung abgewiesen: Limit von $maxConnections erreicht")
                runCatching { socket.close() }
                continue
            }
            activeConnections.incrementAndGet()
            Thread({ handle(socket) }, "relay-conn").start()
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
    }

    private fun handle(socket: Socket) {
        var peer: SocketPeer? = null
        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            val first = readLineLimited(reader, maxLineChars)
            if (first == null) {
                socket.closeQuietly()
                return
            }
            // Join-Rate-Limit pro Absender-IP: Es zählt nur diese erste Zeile
            // (join-Versuch), Relay-Nachrichten später nicht.
            val ip = socket.inetAddress?.hostAddress ?: "?"
            if (!joinErlaubt(ip)) {
                val begrenzer = SocketPeer(socket, "?")
                begrenzer.sendLine(
                    LobbyProtocol.error(LobbyProtocol.ERR_RATE_LIMITED, "zu viele join-Versuche von $ip")
                )
                log("join abgelehnt: rate_limited ($ip)")
                begrenzer.close()
                return
            }
            val join = LobbyProtocol.parseJoin(first)
            peer = SocketPeer(socket, join?.name ?: "?")
            val p = peer
            if (join == null) {
                peer.sendLine(LobbyProtocol.error(LobbyProtocol.ERR_BAD_JOIN, "erste Zeile muss ein join sein"))
                peer.close()
                return
            }
            when (val result = roomManager.join(join.room, p)) {
                is RoomManager.JoinResult.Joined -> {
                    p.sendLine(LobbyProtocol.joined(join.room, result.role, result.slot, result.peerName))
                    log("join: ${join.name} -> Raum ${join.room} als ${result.role} (Slot ${result.slot})")
                    if (result.roomFull) roomManager.flushBuffer(join.room, p)
                }
                is RoomManager.JoinResult.Error -> {
                    p.sendLine(LobbyProtocol.error(result.code, result.message))
                    log("join abgelehnt: ${result.code} (${join.name}, Raum ${join.room})")
                    p.close()
                    return
                }
            }
            // Relay-Schleife: alle weiteren Zeilen 1:1 an den Gegenpart
            while (true) {
                val line = readLineLimited(reader, maxLineChars) ?: break
                if (line.isBlank()) continue
                roomManager.relay(p, line)
            }
        } catch (e: IOException) {
            // Zeile zu lang oder Socket weg – Verbindung wird unten beendet
            log("Verbindungsfehler: ${e.message}")
        } catch (e: Exception) {
            log("Unerwarteter Fehler: ${e.message}")
        } finally {
            peer?.let { runCatching { roomManager.leave(it) } }
            socket.closeQuietly()
            activeConnections.decrementAndGet()
        }
    }

    /**
     * Registriert einen join-Versuch von [ip] und prüft das Zeitfenster
     * ([maxJoinsPerWindow] Versuche je [joinWindowMillis]).
     * @return false, wenn das Limit überschritten ist – dann wird die
     * Verbindung mit `rate_limited` getrennt.
     */
    @Synchronized
    private fun joinErlaubt(ip: String): Boolean {
        val t = now()
        val fenster = joinVersuche.getOrPut(ip) { ArrayDeque() }
        while (fenster.isNotEmpty() && t - fenster.first() >= joinWindowMillis) fenster.removeFirst()
        fenster.addLast(t)
        return fenster.size <= maxJoinsPerWindow
    }

    /**
     * readLine() mit Zeichenlimit: Ein einzelner Client darf den Server nicht
     * per endloser Zeile (OOM auf dem Pi) aus dem Tritt bringen.
     */
    private fun readLineLimited(reader: BufferedReader, maxChars: Int): String? {
        val sb = StringBuilder()
        while (true) {
            val c = reader.read()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString()
            if (c == '\r'.code) continue
            sb.append(c.toChar())
            if (sb.length > maxChars) throw IOException("Zeile zu lang (>$maxChars Zeichen)")
        }
    }

    private fun Socket.closeQuietly() {
        runCatching { close() }
    }

    /** Peer-Implementierung über einen Socket; sendLine wirft nie (dead peer -> close). */
    private class SocketPeer(
        private val socket: Socket,
        override val name: String
    ) : RoomManager.Peer {
        private val out = socket.getOutputStream()
        private val lock = Any()

        override fun sendLine(line: String) {
            try {
                synchronized(lock) {
                    out.write((line + "\n").toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                }
            } catch (e: IOException) {
                close()
            }
        }

        override fun close() {
            runCatching { socket.close() }
        }
    }
}
