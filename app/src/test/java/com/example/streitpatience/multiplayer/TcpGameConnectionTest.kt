package com.example.streitpatience.multiplayer

import com.example.streitpatience.BuildConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Loopback-Tests für [TcpGameConnection] gegen einen Fake-Relay-Server auf
 * 127.0.0.1: join-Handshake, joined/error-Auswertung, Lobby-Meldungen
 * (peer_left/peer_joined), Relay von Spiel-Nachrichten, close.
 * mainPoster läuft direkt (kein Android-Looper nötig).
 */
class TcpGameConnectionTest {

    private lateinit var server: ServerSocket
    private val serverLines = LinkedBlockingQueue<String>()
    private var serverWriter: OutputStreamWriter? = null
    private lateinit var serverThread: Thread

    @Before
    fun setUp() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    }

    @After
    fun tearDown() {
        runCatching { server.close() }
        if (::serverThread.isInitialized) serverThread.join(3000)
    }

    /** Startet den Fake-Server; das übergebene Skript liest/sendet auf der Client-Verbindung. */
    private fun startServer(script: (reader: BufferedReader, writer: OutputStreamWriter) -> Unit) {
        serverThread = thread {
            val client = server.accept()
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
            val writer = OutputStreamWriter(client.getOutputStream(), Charsets.UTF_8)
            serverWriter = writer
            try {
                script(reader, writer)
            } catch (e: Exception) {
                // Client hat zugemacht – im Test OK
            }
            runCatching { client.close() }
        }
    }

    private fun serverSend(line: String) {
        val w = serverWriter ?: throw IllegalStateException("Server noch nicht verbunden")
        w.write(line + "\n")
        w.flush()
    }

    private fun newClient(
        events: LinkedBlockingQueue<String>,
        host: String = "127.0.0.1",
        port: Int = server.localPort,
        debugBuild: Boolean = BuildConfig.DEBUG
    ): TcpGameConnection =
        TcpGameConnection(
            host = host,
            port = port,
            room = "ABCD",
            playerName = "Max",
            tls = false,
            onJoined = { slot, peer, roomHost -> events.add("joined:$slot:$peer:$roomHost") },
            onMessage = { events.add("msg:${it.type}") },
            onPeerLeft = { peer, roomHost -> events.add("peerLeft:$peer:$roomHost") },
            onPeerJoined = { peer -> events.add("peerJoined:$peer") },
            onLobbyError = { events.add("lobbyError:$it") },
            onDisconnected = { events.add("disc:$it") },
            mainPoster = { it() },
            debugBuild = debugBuild
        )

    private fun poll(events: LinkedBlockingQueue<String>): String =
        events.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("Timeout: kein Event")

    @Test
    fun `join wird als erste Zeile gesendet und joined löst onJoined mit Slot aus`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_GUEST, 1, "Host").encode() + "\n")
            writer.flush()
            serverLines.add(reader.readLine()) // hello des Clients
            // Verbindung offen halten bis Client schließt
            try { while (reader.readLine() != null) {} } catch (e: Exception) {}
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()

        // Server bekommt join mit Raum + Name
        val joinLine = serverLines.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("kein join empfangen")
        val joinMsg = MultiplayerProtocol.decode(joinLine)
        assertEquals(MultiplayerProtocol.TYPE_JOIN, joinMsg.type)
        assertEquals("ABCD", joinMsg.payload.getString("room"))
        assertEquals("Max", joinMsg.payload.getString("name"))

        // Client wertet joined aus (Slot 1, nicht Raum-Host)
        assertEquals("joined:1:Host:false", poll(events))

        // Client-send landet beim Server (FIFO nach dem join)
        conn.send(MultiplayerProtocol.hello("Max"))
        val helloLine = serverLines.poll(5, TimeUnit.SECONDS) ?: throw AssertionError("kein hello empfangen")
        assertEquals(MultiplayerProtocol.TYPE_HELLO, MultiplayerProtocol.decode(helloLine).type)

        conn.close()
    }

    @Test
    fun `relayed Spiel-Nachrichten gehen an onMessage, Lobby-Zeilen nicht`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode() + "\n")
            writer.flush()
            // ab jetzt relayed der Server nur noch weiter
            writer.write(MultiplayerProtocol.hello("Peer").encode() + "\n")
            writer.flush()
            writer.write(MultiplayerProtocol.state("{\"game\":1}").encode() + "\n")
            writer.flush()
            try { while (reader.readLine() != null) {} } catch (e: Exception) {}
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()

        assertEquals("joined:0:null:true", poll(events))
        assertEquals("msg:hello", poll(events))
        assertEquals("msg:state", poll(events))
        // keine Lobby-Typen bei onMessage
        assertTrue(events.isEmpty())

        conn.close()
    }

    @Test
    fun `peer_left und peer_joined gehen an eigene Callbacks, nicht an onMessage`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode() + "\n")
            writer.flush()
            // Gegner verloren, Raum bleibt offen; danach Ersatzspieler da
            writer.write(MultiplayerProtocol.peerLeft("ABCD", "Gast", true).encode() + "\n")
            writer.flush()
            writer.write(MultiplayerProtocol.peerJoined("ABCD", "Ersatz").encode() + "\n")
            writer.flush()
            try { while (reader.readLine() != null) {} } catch (e: Exception) {}
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()

        assertEquals("joined:0:null:true", poll(events))
        assertEquals("peerLeft:Gast:true", poll(events))
        assertEquals("peerJoined:Ersatz", poll(events))
        assertTrue(events.isEmpty())

        conn.close()
    }

    @Test
    fun `error vom Server landet in onLobbyError`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            writer.write(MultiplayerProtocol.lobbyError("room_full", "Raum ABCD ist voll").encode() + "\n")
            writer.flush()
            Thread.sleep(300)
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()
        assertEquals("lobbyError:Raum ABCD ist voll", poll(events))
        conn.close()
    }

    @Test
    fun `verbindungsabbruch durch Server landet in onDisconnected`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode() + "\n")
            writer.flush()
            // Server macht sofort zu -> Client sieht EOF
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()
        assertEquals("joined:0:null:true", poll(events))
        assertEquals("disc:null", poll(events))
        conn.close()
    }

    @Test
    fun `uebergrosse Zeile vom Server trennt die Verbindung (OOM-Schutz)`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode() + "\n")
            writer.flush()
            // 300 KB ohne Zeilenumbruch: ueberschreitet das Client-Limit (256K).
            // Ein bösartiger Server/MITM darf den Client so nicht in OOM treiben.
            writer.write("x".repeat(300_000) + "\n")
            writer.flush()
            // Server haelt die Verbindung offen; der Client muss selbst trennen
            try { while (reader.readLine() != null) {} } catch (e: Exception) {}
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()

        assertEquals("joined:0:null:true", poll(events))
        val disc = poll(events)
        assertTrue("Erwartet disc-Event nach uebergrosser Zeile, bekam: $disc", disc.startsWith("disc:"))
        conn.close()
    }

    @Test
    fun `doppelte joined-Nachrichten nach dem Join werden ignoriert`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_GUEST, 1, "Host").encode() + "\n")
            writer.flush()
            // Spaete/doppelte joined mit anderem Slot und Namen: darf nichts ausloesen
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, "Angriff").encode() + "\n")
            writer.flush()
            writer.write(MultiplayerProtocol.hello("Peer").encode() + "\n")
            writer.flush()
            try { while (reader.readLine() != null) {} } catch (e: Exception) {}
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()

        assertEquals("joined:1:Host:false", poll(events))
        assertEquals("msg:hello", poll(events))
        assertTrue(events.isEmpty())
        conn.close()
    }

    @Test
    fun `joined fuer einen fremden Raum wird ignoriert`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            // joined fuer einen anderen Raum darf den Join nicht abschliessen
            writer.write(MultiplayerProtocol.joined("WXYZ", MultiplayerProtocol.ROLE_HOST, 0, null).encode() + "\n")
            writer.flush()
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_GUEST, 1, "Host").encode() + "\n")
            writer.flush()
            try { while (reader.readLine() != null) {} } catch (e: Exception) {}
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()

        assertEquals("joined:1:Host:false", poll(events))
        assertTrue(events.isEmpty())
        conn.close()
    }

    @Test
    fun `error nach erfolgreichem Join wird ignoriert`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode() + "\n")
            writer.flush()
            // Spaeter (injizierter) error darf keine Lobby-Fehler-UI ausloesen
            writer.write(MultiplayerProtocol.lobbyError("room_full", "Spaeter Fehler").encode() + "\n")
            writer.flush()
            writer.write(MultiplayerProtocol.hello("Peer").encode() + "\n")
            writer.flush()
            try { while (reader.readLine() != null) {} } catch (e: Exception) {}
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()

        assertEquals("joined:0:null:true", poll(events))
        assertEquals("msg:hello", poll(events))
        assertTrue(events.isEmpty())
        conn.close()
    }

    @Test
    fun `peer_left und peer_joined vor dem Join werden ignoriert`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            writer.write(MultiplayerProtocol.peerLeft("ABCD", "Gast", true).encode() + "\n")
            writer.flush()
            writer.write(MultiplayerProtocol.peerJoined("ABCD", "Ersatz").encode() + "\n")
            writer.flush()
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode() + "\n")
            writer.flush()
            try { while (reader.readLine() != null) {} } catch (e: Exception) {}
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()

        assertEquals("joined:0:null:true", poll(events))
        assertTrue(events.isEmpty())
        conn.close()
    }

    @Test
    fun `cleartext zu oeffentlichem Ziel wird vor dem Connect abgelehnt`() {
        // 8.8.8.8 ist eine Literal-IP (kein DNS noetig); die Cleartext-Policy
        // lehnt VOR dem eigentlichen Connect ab – es werden keine Pakete
        // gesendet, der Test braucht kein Netz.
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events, host = "8.8.8.8", port = 53)
        conn.connect()

        val disc = poll(events)
        assertTrue("Erwartet disc-Event, bekam: $disc", disc.startsWith("disc:"))
        assertTrue("Erwartet Cleartext-Hinweis, bekam: $disc", disc.contains("Cleartext"))
        conn.close()
    }

    @Test
    fun `Spielnachrichten vor dem Join werden ignoriert`() {
        startServer { reader, writer ->
            serverLines.add(reader.readLine()) // join
            // hello/state VOR der joined-Antwort: darf nicht an onMessage gehen
            writer.write(MultiplayerProtocol.hello("Angreifer").encode() + "\n")
            writer.flush()
            writer.write(MultiplayerProtocol.state("{\"game\":1}").encode() + "\n")
            writer.flush()
            writer.write(MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode() + "\n")
            writer.flush()
            // erst nach dem Join wird das Spiel-Protokoll durchgereicht
            writer.write(MultiplayerProtocol.hello("Peer").encode() + "\n")
            writer.flush()
            try { while (reader.readLine() != null) {} } catch (e: Exception) {}
        }
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events)
        conn.connect()

        assertEquals("joined:0:null:true", poll(events))
        assertEquals("msg:hello", poll(events))
        assertTrue(events.isEmpty())
        conn.close()
    }

    @Test
    fun `cleartext wird in Release-Builds generell abgelehnt (nur TLS)`() {
        // debugBuild=false simuliert den Release-Build: tls=false wird auch
        // fuer Loopback vor jeder Aufloesung/Verbindung abgelehnt.
        val events = LinkedBlockingQueue<String>()
        val conn = newClient(events, debugBuild = false)
        conn.connect()

        val disc = poll(events)
        assertTrue("Erwartet disc-Event, bekam: $disc", disc.startsWith("disc:"))
        assertTrue("Erwartet Release-Hinweis, bekam: $disc", disc.contains("Release"))
        conn.close()
    }
}
