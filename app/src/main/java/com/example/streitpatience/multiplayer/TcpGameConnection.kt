package com.example.streitpatience.multiplayer

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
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
 * auf einem Raspberry Pi im LAN). Gespiegelt an [BluetoothGameConnection]:
 * zeilenbasierte JSON-Nachrichten, non-blocking send() über eine FIFO-Queue
 * mit Sender-Thread, alle Callbacks auf dem Main-Thread.
 *
 * Ablauf: [connect] baut die Verbindung im Hintergrund auf. Als allererste
 * Zeile geht ein Lobby-`join` (Raum + Name) raus. Der Server antwortet
 * `joined` (Rolle host/guest -> [onJoined]) oder `error` (-> [onLobbyError]).
 * Alle weiteren Zeilen – das eigentliche Spiel-Protokoll
 * (hello/new/state/bye) – werden 1:1 an [onMessage] durchgereicht; der
 * Server relayed sie nur an den Gegenpart im selben Raum.
 *
 * TLS: bei tls=true wird nach dem TCP-Connect die Zertifikatskette gegen die
 * System-CAs geprüft und der Hostname verifiziert (z. B. Let's Encrypt via
 * DuckDNS, siehe server/README.md). Im LAN reicht tls=false (Klartext,
 * erlaubt über network_security_config.xml).
 *
 * @param mainPoster Auslieferung der Callbacks (Main-Thread); in Unit-Tests direkt ausführbar injizierbar.
 */
class TcpGameConnection(
    private val host: String,
    private val port: Int,
    private val room: String,
    private val playerName: String,
    private val tls: Boolean,
    private val onJoined: (role: Int, peerName: String?) -> Unit,
    private val onMessage: (MultiplayerProtocol.Message) -> Unit,
    private val onLobbyError: (message: String) -> Unit,
    private val onDisconnected: (String?) -> Unit,
    private val mainPoster: (() -> Unit) -> Unit = { r -> Handler(Looper.getMainLooper()).post(r) }
) : GameConnection {

    companion object {
        private const val TAG = "TcpGameConnection"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val CLOSE_GRACE_MS = 1000L
    }

    private val closed = AtomicBoolean(false)
    private var socket: Socket? = null
    private val sendQueue = LinkedBlockingQueue<MultiplayerProtocol.Message>()
    private var senderThread: Thread? = null
    private val sendLock = Any()

    override val isConnected: Boolean get() = !closed.get() && socket?.isConnected == true

    /** Baut die Verbindung im Hintergrund auf; Fehler landen in onDisconnected. */
    fun connect() {
        Thread({
            try {
                val s = if (tls) {
                    SSLSocketFactory.getDefault().createSocket()
                } else {
                    SocketFactory.getDefault().createSocket()
                }
                s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                if (tls) verifyTls(s)
                mainPoster { setUp(s) }
            } catch (e: Exception) {
                Log.w(TAG, "TCP-Verbindung zu $host:$port fehlgeschlagen", e)
                mainPoster { onDisconnected(e.message) }
            }
        }, "tcp-connect").start()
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
            try {
                val reader = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))
                while (!closed.get()) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    handleLine(line)
                }
            } catch (e: IOException) {
                // Socket geschlossen oder Verbindung verloren – unten behandeln
            }
            if (!closed.getAndSet(true)) mainPoster { onDisconnected(null) }
        }, "tcp-read").start()
    }

    /**
     * Wertet eine empfangene Zeile aus: Lobby-Antworten (`joined`/`error`)
     * werden hier behandelt, alles andere ist Spiel-Protokoll und geht an
     * [onMessage] (der Relay-Server liest es nicht mit).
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
                val role = MultiplayerProtocol.roleToPlayer(msg.payload.optString("role"))
                if (role == null) {
                    mainPoster { onLobbyError("Ungültige joined-Antwort vom Server") }
                } else {
                    mainPoster { onJoined(role, MultiplayerProtocol.peerNameOf(msg)) }
                }
            }
            MultiplayerProtocol.TYPE_ERROR -> {
                mainPoster {
                    onLobbyError(
                        MultiplayerProtocol.errorMessageOf(msg) ?: "Beitritt vom Server abgelehnt"
                    )
                }
            }
            else -> mainPoster { onMessage(msg) }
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
