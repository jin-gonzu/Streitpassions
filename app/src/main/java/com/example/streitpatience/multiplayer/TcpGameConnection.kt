package com.example.streitpatience.multiplayer

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.streitpatience.BuildConfig
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.SocketFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * TCP-Transport zum Online-Relay-Server (server/-Modul im Repo, läuft z. B.
 * auf einem Raspberry Pi im LAN):
 * zeilenbasierte JSON-Nachrichten, non-blocking send() über eine FIFO-Queue
 * mit Sender-Thread, alle Callbacks auf dem Main-Thread.
 *
 * Ablauf: [connect] baut die Verbindung im Hintergrund auf. Als allererste
 * Zeile geht ein Lobby-`join` (Raum + Name) raus. Der Server antwortet
 * `joined` (Spieler-Slot + Raum-Host-Rolle -> [onJoined]) oder `error`
 * (-> [onLobbyError]). Meldet der Server den Verlust des Gegenparts
 * (`peer_left` -> [onPeerLeft]) oder den Beitritt eines Ersatzspielers
 * (`peer_joined` -> [onPeerJoined]), gehen diese Lobby-Nachrichten an die
 * eigenen Callbacks – niemals an [onMessage]. Alle weiteren Zeilen – das
 * eigentliche Spiel-Protokoll (hello/new/state/bye/stopp) – werden 1:1 an
 * [onMessage] durchgereicht; der Server relayed sie nur an den Gegenpart
 * im selben Raum.
 *
 * Lobby-Zustandsmaschine (Defense-in-Depth gegen einen bösartigen Server/
 * MITM, die serverseitige Allowlist bleibt zwingend erforderlich):
 * Die erste valide `joined`-Antwort wird nur einmal und nur für den
 * konfigurierten Raum akzeptiert; doppelte, späte oder fremde
 * `joined`-Nachrichten werden ignoriert. `error` gilt nur vor dem
 * erfolgreichen Join als Lobby-Fehler und wird danach ignoriert.
 * `peer_left`/`peer_joined` vor dem Join werden ignoriert. Auch das
 * Spiel-Protokoll (hello/new/state/bye/stopp) wird vor der ersten
 * akzeptierten `joined`-Antwort ignoriert und erst danach an [onMessage]
 * durchgereicht.
 *
 * TLS: bei tls=true wird nach dem TCP-Connect die Zertifikatskette gegen die
 * System-CAs geprüft und der Hostname verifiziert (z. B. Let's Encrypt via
 * DuckDNS, siehe server/README.md). Bei tls=false (Cleartext, nur LAN)
 * gilt: Release-Builds ([debugBuild] = false) lehnen tls=false generell ab
 * (nur TLS, vgl. network_security_config.xml); Debug-Builds lassen über
 * [CleartextTargetPolicy] ausschließlich lokale/private Ziele zu (Loopback,
 * site-local, link-local, IPv6-ULA) – öffentliche Cleartext-Ziele werden
 * bereits vor dem Connect abgelehnt.
 *
 * @param mainPoster Auslieferung der Callbacks (Main-Thread); in Unit-Tests direkt ausführbar injizierbar.
 */
class TcpGameConnection(
    private val host: String,
    private val port: Int,
    private val room: String,
    private val playerName: String,
    private val tls: Boolean,
    private val onJoined: (slot: Int, peerName: String?, roomHost: Boolean) -> Unit,
    private val onMessage: (MultiplayerProtocol.Message) -> Unit,
    /** Gegenpart hat den Raum verlassen; roomHost = Empfänger ist (neu) Raum-Host. */
    private val onPeerLeft: (peerName: String?, roomHost: Boolean) -> Unit,
    /** Ein (Ersatz-)Spieler hat den freien Platz übernommen. */
    private val onPeerJoined: (peerName: String?) -> Unit,
    private val onLobbyError: (message: String) -> Unit,
    private val onDisconnected: (String?) -> Unit,
    private val mainPoster: (() -> Unit) -> Unit = { r -> Handler(Looper.getMainLooper()).post(r) },
    /** Zeilenlimit beim Empfang: ein bösartiger Server/MITM darf den Client
     *  nicht per endloser Zeile in OOM treiben (Server limitiert ebenso). */
    private val maxLineChars: Int = 256 * 1024,
    /** true in Debug-Builds: Release-Builds lassen tls=false generell nicht
     *  zu (nur TLS, siehe network_security_config.xml); Debug-Builds erlauben
     *  Cleartext nur für lokale/private Ziele ([CleartextTargetPolicy]).
     *  Injizierbar für Unit-Tests. */
    private val debugBuild: Boolean = BuildConfig.DEBUG
) : GameConnection {

    companion object {
        private const val TAG = "TcpGameConnection"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val CLOSE_GRACE_MS = 1000L
    }

    private val closed = AtomicBoolean(false)
    /** Lobby-Zustand: true ab der ersten akzeptierten `joined`-Antwort.
     *  Wird ausschließlich vom Lese-Thread in [handleLine] gelesen/gesetzt. */
    private val joinAccepted = AtomicBoolean(false)
    /** Konfigurierter Raum (normalisiert) – `joined` nur für diesen akzeptieren. */
    private val normalizedRoom = MultiplayerProtocol.normalizeRoomCode(room)
    private var socket: Socket? = null
    private val sendQueue = LinkedBlockingQueue<MultiplayerProtocol.Message>()
    private var senderThread: Thread? = null
    private val sendLock = Any()

    override val isConnected: Boolean get() = !closed.get() && socket?.isConnected == true

    /** Baut die Verbindung im Hintergrund auf; Fehler landen in onDisconnected.
     *  Ziel-Auflösung und Policy-Prüfung laufen vor der Socket-Erzeugung (kein
     *  Socket-Leck bei Auflösungs-/Policy-Fehlern); ein bereits erzeugter
     *  Socket wird im Fehlerfall sicher geschlossen. */
    fun connect() {
        Thread({
            var pendingSocket: Socket? = null
            try {
                val target = resolveTarget()
                val s = if (tls) {
                    SSLSocketFactory.getDefault().createSocket()
                } else {
                    SocketFactory.getDefault().createSocket()
                }
                pendingSocket = s
                s.connect(InetSocketAddress(target, port), CONNECT_TIMEOUT_MS)
                if (tls) verifyTls(s)
                mainPoster { setUp(s) }
                pendingSocket = null // Socket verantwortungsvoll an setUp übergeben
            } catch (e: Exception) {
                runCatching { pendingSocket?.close() }
                Log.w(TAG, "TCP-Verbindung zu $host:$port fehlgeschlagen", e)
                mainPoster { onDisconnected(e.message) }
            }
        }, "tcp-connect").start()
    }

    /**
     * Löst das Ziel einmalig auf und gibt die Adresse für den Connect zurück
     * (verhindert eine zweite, ggf. abweichende Auflösung). Cleartext
     * (tls=false) ist in Release-Builds generell unzulässig (nur TLS) und im
     * Debug-Build auf lokale/private Ziele begrenzt ([CleartextTargetPolicy]) –
     * öffentliche Ziele werden vor dem Connect abgelehnt.
     */
    private fun resolveTarget(): InetAddress {
        if (!tls && !debugBuild) {
            throw IOException("Cleartext (tls=false) ist in Release-Builds nicht erlaubt – bitte TLS aktivieren")
        }
        val addresses = InetAddress.getAllByName(host)
        if (addresses.isEmpty()) throw IOException("Host nicht auflösbar: $host")
        if (!tls && addresses.any { !CleartextTargetPolicy.isCleartextPermitted(it) }) {
            throw IOException("Cleartext (tls=false) nur zu lokalen/private Zielen erlaubt: $host")
        }
        return addresses[0]
    }

    /** TLS: Handshake + Hostname-Verifikation gegen das Sitzungszertifikat. */
    private fun verifyTls(s: Socket) {
        val ssl = s as? SSLSocket ?: throw IOException("TLS angefordert, aber kein SSLSocket")
        ssl.startHandshake()
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) {
            throw IOException("TLS-Hostname stimmt nicht: $host")
        }
    }

    private fun setUp(s: Socket) {
        if (closed.get()) {
            runCatching { s.close() }
            return
        }
        socket = s
        // Lobby-join als allererste Zeile (über die Queue, damit die Reihenfolge FIFO bleibt)
        synchronized(sendLock) { sendQueue.add(MultiplayerProtocol.join(room, playerName)) }
        senderThread = Thread({ senderLoop(s) }, "tcp-send").apply { start() }
        Thread({
            var reason: String? = null
            try {
                val reader = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))
                while (!closed.get()) {
                    val line = readLineLimited(reader, maxLineChars) ?: break
                    if (line.isBlank()) continue
                    handleLine(line)
                }
            } catch (e: IOException) {
                // Socket geschlossen, Verbindung verloren oder Zeile zu lang
                reason = e.message
            }
            if (!closed.getAndSet(true)) mainPoster { onDisconnected(reason) }
        }, "tcp-read").start()
    }

    /**
     * readLine() mit Zeichenlimit: Eine einzelne Zeile darf den Client nicht
     * per unbegrenztem Puffer in OOM treiben (Gegenstück zum Server-Limit).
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

    /**
     * Wertet eine empfangene Zeile aus: Lobby-Nachrichten (`joined`/`error`/
     * `peer_left`/`peer_joined`) werden hier nach der Lobby-Zustandsmaschine
     * behandelt (siehe Klassen-Doku); Spiel-Protokoll geht erst nach der
     * ersten akzeptierten `joined`-Antwort an [onMessage] (der Relay-Server
     * liest es nicht mit).
     */
    private fun handleLine(line: String) {
        val msg = try {
            MultiplayerProtocol.decode(line)
        } catch (e: Exception) {
            Log.w(TAG, "Ungültige Nachricht ignoriert", e)
            return
        }
        when (msg.type) {
            MultiplayerProtocol.TYPE_JOINED -> {
                if (joinAccepted.get()) return // doppelte/späte joined ignorieren
                val msgRoom = MultiplayerProtocol.normalizeRoomCode(msg.payload.optString("room"))
                if (msgRoom != normalizedRoom) {
                    Log.w(TAG, "joined für fremden Raum ignoriert: $msgRoom")
                    return
                }
                val slot = MultiplayerProtocol.slotOf(msg)
                if (slot == null) {
                    mainPoster { onLobbyError("Ungültige joined-Antwort vom Server") }
                } else {
                    joinAccepted.set(true)
                    mainPoster {
                        onJoined(
                            slot,
                            MultiplayerProtocol.peerNameOf(msg),
                            MultiplayerProtocol.isRoomHostRole(msg)
                        )
                    }
                }
            }
            MultiplayerProtocol.TYPE_PEER_LEFT -> {
                if (!joinAccepted.get()) return // vor dem Join ignorieren
                mainPoster {
                    onPeerLeft(
                        MultiplayerProtocol.peerNameOf(msg),
                        MultiplayerProtocol.peerLeftHostOf(msg)
                    )
                }
            }
            MultiplayerProtocol.TYPE_PEER_JOINED -> {
                if (!joinAccepted.get()) return // vor dem Join ignorieren
                mainPoster { onPeerJoined(MultiplayerProtocol.peerNameOf(msg)) }
            }
            MultiplayerProtocol.TYPE_ERROR -> {
                if (joinAccepted.get()) return // nach erfolgreichem Join ignorieren
                mainPoster {
                    onLobbyError(
                        MultiplayerProtocol.errorMessageOf(msg) ?: "Beitritt vom Server abgelehnt"
                    )
                }
            }
            else -> {
                if (!joinAccepted.get()) return // Spielnachrichten vor dem Join ignorieren
                mainPoster { onMessage(msg) }
            }
        }
    }

    override fun send(message: MultiplayerProtocol.Message): Boolean {
        if (closed.get() || socket == null) return false
        synchronized(sendLock) {
            if (closed.get()) return false
            sendQueue.add(message)
        }
        return true
    }

    private fun senderLoop(s: Socket) {
        try {
            // poll mit Timeout statt null-Close-Marker: LinkedBlockingQueue
            // erlaubt keine null-Elemente (NPE), daher läuft die Schleife bis
            // closed gesetzt ist.
            while (!closed.get()) {
                val message = sendQueue.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                val out = s.outputStream
                out.write((message.encode() + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }
        } catch (e: InterruptedException) {
            // close(): Thread darf jederzeit beendet werden
        } catch (e: IOException) {
            Log.e(TAG, "Senden fehlgeschlagen", e)
            if (!closed.getAndSet(true)) mainPoster { onDisconnected(e.message) }
        }
    }

    override fun close() {
        closed.set(true)
        val s = socket
        socket = null
        val sender = senderThread
        if (s == null) return
        if (sender == null || !sender.isAlive) {
            runCatching { s.close() }
            return
        }
        // Sender-Thread läuft noch: Er beendet sich wegen closed innerhalb
        // des poll-Timeouts; nach der Grace-Period wird der Socket hart geschlossen.
        Thread({
            runCatching { sender.join(CLOSE_GRACE_MS) }
            runCatching { s.close() }
        }, "tcp-close").start()
    }
}
