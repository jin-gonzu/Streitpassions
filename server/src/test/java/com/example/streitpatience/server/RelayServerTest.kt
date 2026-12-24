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
 * Relay in beide Richtungen, Puffer-Flush, Trennen.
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
        assertEquals(LobbyProtocol.ROLE_HOST to null, hostJoined)

        // Host schreibt vor dem zweiten Mitglied -> wird gepuffert
        host.send("""{"type":"hello","payload":{"version":4,"name":"Host"}}""")

        val guest = TestClient("Gast", server.boundPort)
        guest.join("ABCD")
        val guestJoined = LobbyProtocol.parseJoined(guest.read()!!)
        assertEquals(LobbyProtocol.ROLE_GUEST to "Host", guestJoined)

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
    fun `trennt ein Client, sieht der andere EOF`() {
        val a = TestClient("A", server.boundPort)
        a.join("QQQQ")
        a.read()
        val b = TestClient("B", server.boundPort)
        b.join("QQQQ")
        b.read()

        b.close()
        // Der Server schließt nach leave beide Verbindungen -> A liest EOF
        assertNull(a.read())
        a.close()
    }
}
