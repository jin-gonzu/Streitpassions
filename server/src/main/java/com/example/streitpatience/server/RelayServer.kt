package com.example.streitpatience.server

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.Reader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext

/** Aufwach-Intervall für Lese-Fristen (SO_TIMEOUT-Slice, siehe [readLineLimited]). */
private const val LESE_SLICE_MILLIS = 1_000L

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
 * Timeouts/Slow-Writer: Die erste Zeile (join) muss binnen [joinTimeoutMillis]
 * ABSOLUT vollständig sein, jede weitere Zeile binnen [idleTimeoutMillis]
 * (Frist ab Beginn der jeweiligen Zeile) – SO_TIMEOUT dient nur noch als
 * kleiner Aufwach-Slice ([readLineLimited]), ein Char-Tröpfeln verlängert
 * die Frist also nicht. Ausgehende Zeilen laufen je Peer über eine gebundene
 * Queue (Zeilen + Bytes) mit Writer-Thread ([SocketPeer]): sendLine blokiert
 * nie, volle Queue oder Schreibfehler trennen den Peer.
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
    /**
     * Lese-Timeout bis zur ersten Zeile (join) in ms: Verbindet sich ein
     * Client und sendet nichts, wird er nach Ablauf getrennt, statt einen
     * Handler-Thread zu belegen. Richtwert 15 s.
     */
    private val joinTimeoutMillis: Long = 15_000,
    /**
     * Idle-Timeout für bestehende Sitzungen in ms: Greift pro Zeile, startet
     * also bei jeder empfangenen Nachricht neu – lange, langsame Partien mit
     * Pausen unter 30 min bleiben unbehelligt, tote Verbindungen gehen weg.
     */
    private val idleTimeoutMillis: Long = 30 * 60_000L,
    /**
     * Max. Zeilen je Outbound-Queue eines Peers ([SocketPeer]): Liest der
     * Gegenpart nicht ab, wird die Verbindung getrennt, statt unbegrenzt
     * Memory zu stapeln (Zeilen sind per [maxLineChars] begrenzt).
     */
    private val outboundQueueLines: Int = 32,
    /**
     * Max. gepufferte Bytes je Outbound-Queue eines Peers (Richtwert 1 MiB;
     * bei [maxConnections]=64 also höchstens ~64 MiB Queue-Bytes plus
     * transiente Verarbeitung). Volle Byte-Queue trennt den Peer.
     */
    private val outboundQueueBytes: Int = 1024 * 1024,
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

    /** Zeit (über [now]) des letzten Cleanup-Laufs über alle IPs. */
    private var lastJoinCleanup: Long = 0

    /** Nur für Tests: Anzahl bisheriger Cleanup-Läufe über die join-Map. */
    internal var joinCleanupRuns = 0
        private set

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
            // SO_TIMEOUT dient nur als Aufwach-Slice für die ABSOLUTEN
            // Lese-Fristen (readLineLimited): Ein Client, der pro Slice
            // mindestens ein Zeichen sendet, bedient ein bloßes
            // SO_TIMEOUT immer wieder neu (Slowloris) – die Frist prüft
            // readLineLimited daher nach jedem Slice und jedem Zeichen.
            socket.soTimeout = LESE_SLICE_MILLIS.toInt()
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            val first = readLineLimited(reader, maxLineChars, joinTimeoutMillis)
            if (first == null) {
                socket.closeQuietly()
                return
            }
            // Join-Rate-Limit pro Absender-IP: Es zählt nur diese erste Zeile
            // (join-Versuch), Relay-Nachrichten später nicht.
            val ip = socket.inetAddress?.hostAddress ?: "?"
            if (!joinErlaubt(ip)) {
                val begrenzer = SocketPeer(socket, "?", outboundQueueLines, outboundQueueBytes)
                begrenzer.sendLine(
                    LobbyProtocol.error(LobbyProtocol.ERR_RATE_LIMITED, "zu viele join-Versuche von $ip")
                )
                log("join abgelehnt: rate_limited ($ip)")
                begrenzer.close()
                return
            }
            val join = LobbyProtocol.parseJoin(first)
            peer = SocketPeer(socket, join?.name ?: "?", outboundQueueLines, outboundQueueBytes)
            val p = peer
            if (join == null) {
                p.sendLine(LobbyProtocol.error(LobbyProtocol.ERR_BAD_JOIN, "erste Zeile muss ein join sein"))
                p.close()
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
                // Absolute Frist je Zeile: Die Zeile muss binnen
                // idleTimeoutMillis VOLLSTÄNDIG sein (Frist startet nach
                // der jeweils vorherigen Zeile neu).
                val line = readLineLimited(reader, maxLineChars, idleTimeoutMillis) ?: break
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
     *
     * Abgelaufene Einträge werden für die aktuelle IP direkt entfernt;
     * Einträge inzwischen inaktiver IPs räumt ein zeitgesteuertes Cleanup
     * ab, das höchstens einmal pro Fenster über die Map läuft (statt bei
     * jedem Join alles zu iterieren).
     *
     * Internal statt private, damit Tests das Fenster ohne echte
     * Verbindungen deterministisch (injizierte Uhr, beliebige IPs) prüfen
     * können.
     *
     * @return false, wenn das Limit überschritten ist – dann wird die
     * Verbindung mit `rate_limited` getrennt.
     */
    @Synchronized
    internal fun joinErlaubt(ip: String): Boolean {
        val t = now()
        if (t - lastJoinCleanup >= joinWindowMillis) {
            val iter = joinVersuche.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                entry.value.removeAll { ts -> t - ts >= joinWindowMillis }
                if (entry.value.isEmpty()) iter.remove()
            }
            lastJoinCleanup = t
            joinCleanupRuns++
        }
        val fenster = joinVersuche.getOrPut(ip) { ArrayDeque() }
        while (fenster.isNotEmpty() && t - fenster.first() >= joinWindowMillis) fenster.removeFirst()
        fenster.addLast(t)
        return fenster.size <= maxJoinsPerWindow
    }

    /** Nur für Tests: Anzahl der aktuell im Rate-Limit verzeichneten IPs. */
    @Synchronized
    internal fun joinRateIps(): Int = joinVersuche.size

    private fun Socket.closeQuietly() {
        runCatching { close() }
    }
}

/**
 * readLine() mit Zeichenlimit und ABSOLUTER Frist.
 *
 * Zwei Schutzschichten:
 * - Zeichenlimit [maxChars]: Ein einzelner Client darf den Server nicht per
 *   endloser Zeile (OOM auf dem Pi) aus dem Tritt bringen.
 * - Absolute Frist [fristMillis]: SO_TIMEOUT allein wäre durch JEDES
 *   eingehende Zeichen neu bedient – ein Slowloris könnte eine Zeile
 *   endlos tröpfeln lassen. [RelayServer] setzt SO_TIMEOUT daher nur als
 *   kleinen Aufwach-Slice ([LESE_SLICE_MILLIS]); jede
 *   [SocketTimeoutException] ist kein Timeout im Sinne der Frist, sondern
 *   nur der Anlass, die Deadline erneut zu prüfen (und weiterzulesen, solange
 *   sie nicht abgelaufen ist). Die Deadline wird zusätzlich nach jedem
 *   gelesenen Zeichen geprüft – ein Client, der pro Slice maximal ein
 *   Zeichen sendet, wird also genauso abgelehnt wie ein stiller.
 *
 * Die Frist gilt je Aufruf: für die erste Zeile mit dem kurzen Join-Timeout,
 * für jede weitere Zeile mit dem Idle-Timeout (Frist startet nach der
 * jeweils vorherigen vollständigen Zeile neu).
 *
 * [uhr] ist bewusst NICHT die injizierbare Rate-Limit-Uhr von RelayServer
 * (die steuert ausschließlich das join-Zeitfenster), sondern eine separate,
 * nur für Tests injizierbare Echtzeit-Uhr.
 *
 * Internal statt private, damit die Frist-Semantik deterministisch mit
 * Fake-Reader/Fake-Clock geprüft werden kann ([ReadLineLimitedTest]) –
 * ohne Drip-Feed gegen einen echten Server.
 *
 * @return die Zeile ohne '\n'; null bei EOF vor dem ersten Zeichen; bei EOF
 * mitten in der Zeile die unvollständige Restzeile. Wirft [IOException] bei
 * überschrittener Frist oder überlangem Zeilenanfang.
 */
internal fun readLineLimited(
    reader: Reader,
    maxChars: Int,
    fristMillis: Long,
    uhr: () -> Long = System::currentTimeMillis
): String? {
    val deadline = uhr() + fristMillis
    val sb = StringBuilder()
    while (true) {
        if (uhr() >= deadline) throw IOException("Zeile nicht binnen $fristMillis ms vollständig (Lese-Frist)")
        val c = try {
            reader.read()
        } catch (e: SocketTimeoutException) {
            // Aufwach-Slice (SO_TIMEOUT): nur die Frist erneut prüfen.
            continue
        }
        if (c == -1) return if (sb.isEmpty()) null else sb.toString()
        if (c == '\n'.code) return sb.toString()
        if (c == '\r'.code) continue
        sb.append(c.toChar())
        if (sb.length > maxChars) throw IOException("Zeile zu lang (>$maxChars Zeichen)")
    }
}

/**
 * Peer-Implementierung über einen Socket mit gebundener Outbound-Queue und
 * eigenem Writer-Thread: `sendLine` blokiert nie (kein Slow-Writer kann den
 * Handler-Thread oder den RoomManager-Lock blockieren – der RoomManager
 * ruft sendLine unter seinem Lock auf, um die Benachrichtigungs-Reihenfolge
 * deterministisch zu halten) und wirft nie. Der Writer-Thread schreibt
 * asynchron. Die Queue ist DOPPELT begrenzt – nach Zeilen
 * ([queueKapazitaet]) und nach Bytes ([maxQueuedBytes]): Liest der Gegenpart
 * nicht ab, wird der Peer getrennt, statt unbegrenzt Memory zu stapeln
 * (32 Zeilen x 256 Ki Zeichen wären allein zu viel). Ein solcher
 * Überlauf-Trenn-Vorgang wartet bewusst NICHT auf den Writer und führt
 * auch KEIN socket-I/O aus – sendLine läuft unter dem RoomManager-Lock –,
 * sondern delegiert socket.close() an einen Daemon-Closer-Thread (pro Peer
 * maximal einer, durch den atomaren geschlossen-Guard); nur [close] – das
 * außerhalb des Locks läuft – wartet gebunden und schließt synchron. Der
 * Writer-Thread terminiert spätestens nach geschlossen=true binnen eines
 * poll-Slice (200 ms) – auch wenn der Giftpfeil bei voller Queue nicht
 * mehr hineinpasst; FIFO hält die Reihenfolge, sodass eine letzte
 * error/peer_left-Zeile noch zugestellt wird.
 *
 * Internal statt private, damit die Queue-/Cleanup-Logik deterministisch
 * getestet werden kann ([SocketPeerTest]).
 */
internal class SocketPeer(
    private val socket: Socket,
    override val name: String,
    /** Max. gepufferte Zeilen; volle Zeilen-Queue -> Peer wird getrennt. */
    private val queueKapazitaet: Int = 32,
    /**
     * Max. gepufferte Bytes (inkl. '\n'); überschritten -> Peer wird
     * getrennt. Richtwert 1 MiB: bei maxConnections=64 höchstens ~64 MiB
     * Queue-Bytes plus transiente Verarbeitung.
     */
    private val maxQueuedBytes: Int = 1024 * 1024
) : RoomManager.Peer {
    private val out = socket.getOutputStream()
    private val queue = ArrayBlockingQueue<ByteArray>(queueKapazitaet)

    /** Aktuell in der Queue wartende Bytes (Giftpfeil zählt 0). */
    private val queuedBytes = AtomicInteger(0)

    /** Serialisiert Grenzprüfung + Enqueue + Byte-Verbuchung (kurz, nie blockierend). */
    private val enqueueLock = Any()

    private val geschlossen = AtomicBoolean(false)

    @Volatile
    private var writer: Thread? = null

    override fun sendLine(line: String) {
        if (geschlossen.get()) return
        val bytes = (line + "\n").toByteArray(StandardCharsets.UTF_8)
        writerStarten()
        var ueberlauf = false
        synchronized(enqueueLock) {
            if (geschlossen.get()) return
            // Volle Zeilen- ODER Byte-Queue = Gegenpart schreibt nicht ab ->
            // trennen statt unbounded Memory oder blockierendes I/O.
            if (queuedBytes.get() + bytes.size > maxQueuedBytes || !queue.offer(bytes)) {
                ueberlauf = true
            } else {
                queuedBytes.addAndGet(bytes.size)
            }
        }
        if (ueberlauf) trennen(mitDrain = false)
    }

    override fun close() = trennen(mitDrain = true)

    /**
     * Trennt den Peer (idempotent) und beendet den Writer-Thread sauber.
     * [mitDrain] nur aus [close] (läuft außerhalb des RoomManager-Locks):
     * gebundene Restlaufzeit, damit zuvor eingereihte Zeilen noch
     * zugestellt werden, dann synchron socket.close().
     * Der Giftpfeil ist dabei nur ein Beschleuniger für das geordnete
     * Auslaufen: Sein offer kann bei voller Queue fehlschlagen – der
     * Writer terminiert dann trotzdem, weil [schreiben] mit poll-Slice
     * arbeitet und bei geschlossen=true ohne POISON zurueckkehrt.
     * Beim Queue-Überlauf aus sendLine (läuft UNTER dem RoomManager-Lock)
     * und im Writer-Fehlerpfad dagegen ohne Drain: socket.close() wird an
     * [asyncSchliessen] delegiert – unter fremdem Lock findet kein
     * socket-I/O statt.
     */
    private fun trennen(mitDrain: Boolean) {
        if (!geschlossen.getAndSet(true)) {
            queue.offer(POISON)
            if (mitDrain) {
                val w = writer
                if (w != null && w !== Thread.currentThread()) {
                    runCatching { w.join(DRAIN_MILLIS) }
                }
                runCatching { socket.close() }
            } else {
                asyncSchliessen()
            }
        }
    }

    /**
     * socket.close() im eigenen Daemon-Thread, ohne auf den Writer zu warten.
     * Der atomare geschlossen-Guard in [trennen] garantiert, dass höchstens
     * EIN Closer-Thread pro Peer entsteht.
     */
    private fun asyncSchliessen() {
        liveClosers.incrementAndGet()
        val t = Thread({
            try {
                runCatching { socket.close() }
            } finally {
                liveClosers.decrementAndGet()
            }
        }, "relay-closer")
        t.isDaemon = true
        try {
            t.start()
        } catch (e: Throwable) {
            // Thread-Spawn gescheitert (z. B. OOM): Counter zurueckgeben und
            // synchron schliessen – besser als ein offener Socket.
            liveClosers.decrementAndGet()
            runCatching { socket.close() }
        }
    }

    /** Startet den Writer-Thread einmalig (lazy, erst ab erster Zeile). */
    private fun writerStarten() {
        if (writer == null) {
            synchronized(this) {
                if (writer == null) {
                    writer = Thread(::schreiben, "relay-writer").apply {
                        isDaemon = true
                        start()
                    }
                }
            }
        }
    }

    /** Nur für Tests: aktuell gepufferte Bytes (Thread-Leak-/Cleanup-Check). */
    internal fun wartendeBytes(): Int = queuedBytes.get()

    private fun schreiben() {
        liveWriters.incrementAndGet()
        try {
            while (true) {
                // poll mit kurzem Timeout statt take(): Ein take() wuerde
                // fuer immer parken, wenn trennen() den Giftpfeil bei
                // VOLLER Queue nicht einreihen kann (offer schlaegt fehl)
                // und geschlossen=true keine neuen Offers mehr zulaesst –
                // socket.close() weckt ein parkendes take() naemlich nicht.
                // POISON beschleunigt nur das geordnete Auslaufen (FIFO bis
                // zum Giftpfeil); die Terminierung haengt NICHT von ihm ab,
                // sondern hieran: null + geschlossen -> sauber zurueckkehren.
                val bytes = queue.poll(POLL_MILLIS, TimeUnit.MILLISECONDS)
                if (bytes == null) {
                    if (geschlossen.get()) return
                    continue
                }
                // Verbuchung unter demselben kleinen Lock wie der Enqueue:
                // poll ohne Lock (darf blockieren), Abbuchung exakt.
                synchronized(enqueueLock) {
                    queuedBytes.addAndGet(-bytes.size)
                }
                if (bytes === POISON) return
                try {
                    out.write(bytes)
                    out.flush()
                } catch (e: IOException) {
                    // Peer tot (Verbindung weg / Timeout-getrennt): beenden.
                    trennen(mitDrain = false)
                    return
                }
            }
        } finally {
            liveWriters.decrementAndGet()
        }
    }

    companion object {
        /** Leeres Sentinel-Array als Ausstiegssignal (Zeilen sind nie leer). */
        private val POISON = ByteArray(0)

        /** Max. Wartezeit in close(), bis der Writer anstehende Zeilen zugestellt hat. */
        private const val DRAIN_MILLIS = 1000L

        /**
         * poll-Slice des Writer-Threads: Nach geschlossen=true kehrt er
         * spaetestens nach Ablauf zurueck – auch ohne Giftpfeil (dessen
         * offer bei voller Queue fehlschlagen kann).
         */
        private const val POLL_MILLIS = 200L

        /** Nur für Tests: Anzahl lebender Writer-Threads (Thread-Leak-Check). */
        internal val liveWriters = AtomicInteger(0)

        /** Nur für Tests: Anzahl lebender Closer-Threads (Thread-Leak-Check). */
        internal val liveClosers = AtomicInteger(0)
    }
}
