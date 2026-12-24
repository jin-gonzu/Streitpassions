package com.example.streitpatience.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Ende-zu-Ende-Test über echte Loopback-Sockets: zwei Clients, ein Raum,
 * Relay in beide Richtungen, Puffer-Flush, Trennen, offen bleibender Raum
 * mit Ersatzspieler (Rejoin) und Host-Wechsel.
 */
class RelayServerTest {

    private lateinit var server: RelayServer
    private lateinit var serverThread: Thread

    @Before
    fun setUp() {
        server = RelayServer(port = 0, bindAddress = "127.0.0.1", log = {})
        serverThread = Thread({ server.start() }, "test-server")
        serverThread.start()
        // Warten, bis der Server lauscht
        val deadline = System.currentTimeMillis() + 5000
        while (server.boundPort <= 0 && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertTrue("Server ist nicht gestartet", server.boundPort > 0)
    }

    @After
    fun tearDown() {
        server.stop()
        serverThread.join(5000)
    }

    private class TestClient(val name: String, port: Int) {
        val socket = Socket("127.0.0.1", port)
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
        val writer = OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)

        fun send(line: String) {
            writer.write(line + "\n")
            writer.flush()
        }

        fun read(): String? = reader.readLine()

        fun join(room: String) {
            send(LobbyProtocol.join(room, name))
        }

        fun close() = runCatching { socket.close() }
    }

    @Test
    fun `zwei Clients im selben Raum tauschen Nachrichten in beide Richtungen aus`() {
        val host = TestClient("Host", server.boundPort)
        host.join("ABCD")
        val hostJoined = LobbyProtocol.parseJoined(host.read()!!)
        assertEquals(LobbyProtocol.JoinedInfo(LobbyProtocol.ROLE_HOST, 0, null), hostJoined)

        // Host schreibt vor dem zweiten Mitglied -> wird gepuffert
        host.send("""{"type":"hello","payload":{"version":4,"name":"Host"}}""")

        val guest = TestClient("Gast", server.boundPort)
        guest.join("ABCD")
        val guestJoined = LobbyProtocol.parseJoined(guest.read()!!)
        assertEquals(LobbyProtocol.JoinedInfo(LobbyProtocol.ROLE_GUEST, 1, "Host"), guestJoined)

        // Gepuffertes hello des Hosts kommt beim Gast an
        val flushed = guest.read()!!
        assertEquals("hello", org.json.JSONObject(flushed).getString("type"))

        // Relay in beide Richtungen
        guest.send("""{"type":"hello","payload":{"version":4,"name":"Gast"}}""")
        assertEquals("hello", org.json.JSONObject(host.read()!!).getString("type"))

        host.send("""{"type":"state","payload":{"game":"{}"}}""")
        assertEquals("state", org.json.JSONObject(guest.read()!!).getString("type"))

        host.close()
        guest.close()
    }

    @Test
    fun `dritter Client auf vollen Raum bekommt error und wird getrennt`() {
        val a = TestClient("A", server.boundPort)
        a.join("WXYZ")
        a.read()
        val b = TestClient("B", server.boundPort)
        b.join("WXYZ")
        b.read()

        val c = TestClient("C", server.boundPort)
        c.join("WXYZ")
        val err = LobbyProtocol.parseError(c.read()!!)
        assertEquals(LobbyProtocol.ERR_ROOM_FULL, err?.first)
        assertNull("nach error wird die Verbindung geschlossen", c.read())
        a.close()
        b.close()
    }

    @Test
    fun `ungültige erste Zeile liefert bad_join`() {
        val c = TestClient("X", server.boundPort)
        c.send("""{"type":"hello","payload":{}}""")
        val err = LobbyProtocol.parseError(c.read()!!)
        assertEquals(LobbyProtocol.ERR_BAD_JOIN, err?.first)
        c.close()
    }

    @Test
    fun `Raum bleibt nach Trennung offen und ein Ersatzspieler rückt nach`() {
        val a = TestClient("A", server.boundPort)
        a.join("QQQQ")
        assertEquals(LobbyProtocol.ROLE_HOST, LobbyProtocol.parseJoined(a.read()!!)?.role)
        val b = TestClient("B", server.boundPort)
        b.join("QQQQ")
        assertEquals(1, LobbyProtocol.parseJoined(b.read()!!)?.slot)

        // B trennt die Verbindung: A wird per peer_left benachrichtigt,
        // seine eigene Verbindung bleibt bestehen (kein EOF)
        b.close()
        val left = LobbyProtocol.parsePeerLeft(a.read()!!)
        assertEquals("B", left?.peer)
        assertEquals(true, left?.host)

        // Ersatzspieler C tritt mit demselben Code bei -> übernimmt Slot 1
        val c = TestClient("C", server.boundPort)
        c.join("QQQQ")
        val cJoined = LobbyProtocol.parseJoined(c.read()!!)
        assertEquals(LobbyProtocol.JoinedInfo(LobbyProtocol.ROLE_GUEST, 1, "A"), cJoined)
        // A erfährt per peer_joined vom Neuankömmling
        assertEquals("C", LobbyProtocol.parsePeerJoined(a.read()!!))

        // Relay funktioniert zwischen A und C
        a.send("""{"type":"state","payload":{"game":"{}"}}""")
        assertEquals("state", org.json.JSONObject(c.read()!!).getString("type"))
        c.send("""{"type":"state","payload":{"game":"{\"x\":1}"}}""")
        assertEquals("state", org.json.JSONObject(a.read()!!).getString("type"))

        a.close()
        c.close()
    }

    @Test
    fun `Host-Verlust macht den Gast zum Raum-Host, Spieler-Slots bleiben stabil`() {
        val host = TestClient("Host", server.boundPort)
        host.join("RRRR")
        host.read()
        val guest = TestClient("Gast", server.boundPort)
        guest.join("RRRR")
        guest.read()

        // Host geht: Gast bleibt auf Slot 1, wird aber Raum-Host
        host.close()
        val left = LobbyProtocol.parsePeerLeft(guest.read()!!)
        assertEquals("Host", left?.peer)
        assertEquals(true, left?.host)

        // Neuer Spieler übernimmt den freien Slot 0 (Rot), Gast bleibt Schwarz
        val replacement = TestClient("Ersatz", server.boundPort)
        replacement.join("RRRR")
        val rJoined = LobbyProtocol.parseJoined(replacement.read()!!)
        assertEquals(LobbyProtocol.JoinedInfo(LobbyProtocol.ROLE_GUEST, 0, "Gast"), rJoined)
        assertEquals("Ersatz", LobbyProtocol.parsePeerJoined(guest.read()!!))

        replacement.close()
        guest.close()
    }

    @Test
    fun `wenn beide gehen, wird der Raum gelöscht`() {
        val a = TestClient("A", server.boundPort)
        a.join("ZZZ2")
        a.read()
        val b = TestClient("B", server.boundPort)
        b.join("ZZZ2")
        b.read()
        a.close()
        // B bekommt peer_left, der Raum ist noch da
        assertEquals(true, LobbyProtocol.parsePeerLeft(b.read()!!)?.host)
        b.close()
        // Kurze Wartezeit, damit der Server das Verlassen von B verarbeitet,
        // bevor der neue Beitritt eintrifft (sonst wäre der Raum noch halb offen)
        Thread.sleep(300)

        // Neuer Beitritt mit demselben Code legt einen FRISCHEN Raum an
        val c = TestClient("C", server.boundPort)
        c.join("ZZZ2")
        val cJoined = LobbyProtocol.parseJoined(c.read()!!)
        assertEquals(LobbyProtocol.JoinedInfo(LobbyProtocol.ROLE_HOST, 0, null), cJoined)
        c.close()
    }
}
