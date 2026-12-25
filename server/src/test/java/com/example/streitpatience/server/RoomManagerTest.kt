package com.example.streitpatience.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RoomManagerTest {

    /** Fake-Peer: zeichnet gesendete Zeilen auf und vermerkt close(). */
    private class FakePeer(override val name: String) : RoomManager.Peer {
        val lines = mutableListOf<String>()
        var closed = false
        override fun sendLine(line: String) { lines.add(line) }
        override fun close() { closed = true }
    }

    private fun joined(result: RoomManager.JoinResult) =
        result as? RoomManager.JoinResult.Joined

    @Test
    fun `erster Beitritt wird host auf Slot 0, Raum nicht voll`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val r = joined(rm.join("ABCD", host))
        assertEquals(LobbyProtocol.ROLE_HOST, r?.role)
        assertEquals(0, r?.slot)
        assertEquals(false, r?.roomFull)
        assertNull(r?.peerName)
        assertEquals(1, rm.roomSize("ABCD"))
    }

    @Test
    fun `zweiter Beitritt wird guest auf Slot 1, Raum voll, Peer-Name bekannt`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        val r = joined(rm.join("ABCD", guest))
        assertEquals(LobbyProtocol.ROLE_GUEST, r?.role)
        assertEquals(1, r?.slot)
        assertEquals(true, r?.roomFull)
        assertEquals("Host", r?.peerName)
        // Erstbeitritt: kein peer_joined an den Host (Flow läuft über relayed hello)
        assertTrue(host.lines.isEmpty())
    }

    @Test
    fun `dritter Beitritt auf vollen Raum wird abgelehnt`() {
        val rm = RoomManager()
        rm.join("ABCD", FakePeer("A"))
        rm.join("ABCD", FakePeer("B"))
        val r = rm.join("ABCD", FakePeer("C"))
        assertEquals(LobbyProtocol.ERR_ROOM_FULL, (r as? RoomManager.JoinResult.Error)?.code)
        assertEquals(2, rm.roomSize("ABCD"))
    }

    @Test
    fun `Zeilen vor dem zweiten Mitglied werden gepuffert und beim Beitritt geflusht`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        val hello1 = """{"type":"hello","payload":{"version":7,"name":"Host"}}"""
        val hello2 = """{"type":"hello","payload":{"version":7,"name":"Host2"}}"""
        rm.relay(host, hello1)
        rm.relay(host, hello2)
        // Noch niemand sonst im Raum -> nichts an andere verteilt
        assertTrue(host.lines.isEmpty())
        val r = joined(rm.join("ABCD", guest))
        assertTrue(r!!.roomFull)
        rm.flushBuffer("ABCD", guest)
        assertEquals(listOf(hello1, hello2), guest.lines)
    }

    @Test
    fun `Puffer ist bounded`() {
        val rm = RoomManager(maxBufferedLines = 3)
        val host = FakePeer("Host")
        rm.join("ABCD", host)
        repeat(10) { rm.relay(host, """{"type":"hello","payload":{"n":$it}}""") }
        val guest = FakePeer("Gast")
        rm.join("ABCD", guest)
        rm.flushBuffer("ABCD", guest)
        assertEquals(3, guest.lines.size)
        // Puffer behält die ersten 3 (hello zuerst)
        assertEquals("""{"type":"hello","payload":{"n":0}}""", guest.lines.first())
    }

    @Test
    fun `relay im vollen Raum geht nur an den Gegenpart`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        rm.relay(host, """{"type":"state","payload":{"n":1}}""")
        assertEquals(listOf("""{"type":"state","payload":{"n":1}}"""), guest.lines)
        assertTrue(host.lines.isEmpty())
        rm.relay(guest, """{"type":"state","payload":{"n":2}}""")
        assertEquals(listOf("""{"type":"state","payload":{"n":2}}"""), host.lines)
    }

    @Test
    fun `relay von unbekanntem Peer wird ignoriert`() {
        val rm = RoomManager()
        // valide, relaybare Nachricht: trotzdem darf nichts passieren
        rm.relay(FakePeer("Niemand"), """{"type":"hello","payload":{}}""") // darf nicht werfen
        assertEquals(0, rm.roomCount())
    }

    @Test
    fun `leave entfernt nur den Gehenden – Raum bleibt offen, Verbleibender wird benachrichtigt`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        rm.leave(guest)
        // Verbindung des Verbleibenden bleibt bestehen, der Raum auch
        assertFalse(host.closed)
        assertTrue(guest.closed)
        assertEquals(1, rm.roomCount())
        assertEquals(1, rm.roomSize("ABCD"))
        // peer_left an den Verbleibenden: Er ist (weiterhin) Raum-Host
        val left = LobbyProtocol.parsePeerLeft(host.lines.single())
        assertEquals("Gast", left?.peer)
        assertEquals(true, left?.host)
    }

    @Test
    fun `Verliert der Host die Verbindung wird der Verbleibende Raum-Host und ein neuer Beitritt übernimmt den freien Slot`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        rm.leave(host)
        // Gast behält Slot 1, wird aber Raum-Host
        val left = LobbyProtocol.parsePeerLeft(guest.lines.single())
        assertEquals("Host", left?.peer)
        assertEquals(true, left?.host)
        // Neuer Beitritt übernimmt den freien Slot 0, bleibt aber Rolle guest
        val replacement = FakePeer("Ersatz")
        val r = joined(rm.join("ABCD", replacement))
        assertEquals(LobbyProtocol.ROLE_GUEST, r?.role)
        assertEquals(0, r?.slot)
        assertEquals("Gast", r?.peerName)
        assertTrue(r!!.roomFull)
        // Der Verbleibende erfährt per peer_joined vom Neuankömmling
        assertEquals("Ersatz", LobbyProtocol.parsePeerJoined(guest.lines.last()))
        // Spieler-Indizes unverändert: Gast bleibt Slot 1, Ersatz ist Slot 0
        assertEquals(2, rm.roomSize("ABCD"))
    }

    @Test
    fun `Wiederbeitritt nach guest-leave übernimmt Slot 1`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        rm.leave(guest)
        val returning = FakePeer("Gast2")
        val r = joined(rm.join("ABCD", returning))
        assertEquals(LobbyProtocol.ROLE_GUEST, r?.role)
        assertEquals(1, r?.slot)
        assertEquals("Host", r?.peerName)
        assertEquals("Gast2", LobbyProtocol.parsePeerJoined(host.lines.last()))
    }

    @Test
    fun `Zeilen im halb offnen Raum nach voller Besetzung werden verworfen statt gepuffert`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        rm.leave(guest)
        host.lines.clear()
        // Verbleibender sendet ohne Gegenpart: nicht puffern (kein veralteter
        // Zustand darf an einen Ersatzspieler geflusht werden)
        rm.relay(host, """{"type":"state","payload":{"game":"alt"}}""")
        assertTrue(host.lines.isEmpty())
        val replacement = FakePeer("Ersatz")
        rm.join("ABCD", replacement)
        rm.flushBuffer("ABCD", replacement)
        assertTrue(replacement.lines.isEmpty())
    }

    @Test
    fun `leave des wartenden Host entfernt den Raum`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        rm.join("ABCD", host)
        rm.leave(host)
        assertTrue(host.closed)
        assertEquals(0, rm.roomCount())
    }

    @Test
    fun `beide Mitglieder nacheinander gegangen löscht den Raum`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        rm.leave(host)
        assertEquals(1, rm.roomCount())
        rm.leave(guest)
        assertTrue(guest.closed)
        assertEquals(0, rm.roomCount())
    }

    @Test
    fun `leave eines nicht beigetretenen Peers ist harmlos`() {
        val rm = RoomManager()
        rm.leave(FakePeer("X"))
        assertEquals(0, rm.roomCount())
    }

    @Test
    fun `gleicher Raumcode nach leave ist wieder frisch besetzbar`() {
        val rm = RoomManager()
        val a = FakePeer("A")
        rm.join("ABCD", a)
        rm.leave(a)
        val b = FakePeer("B")
        val r = joined(rm.join("ABCD", b))
        assertEquals(LobbyProtocol.ROLE_HOST, r?.role) // neuer Raum -> host
        assertEquals(0, r?.slot)
        assertFalse(r!!.roomFull)
    }

    // --- Relay-Policy (Security) -------------------------------------------

    @Test
    fun `relay leitet alle erlaubten Spiel-Typen in beide Richtungen weiter`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        val erlaubt = listOf(
            """{"type":"hello","payload":{"version":7,"name":"Host"}}""",
            """{"type":"new","payload":{}}""",
            """{"type":"state","payload":{"game":"{}"}}""",
            """{"type":"bye","payload":{}}""",
            """{"type":"stopp","payload":{}}"""
        )
        for (line in erlaubt) rm.relay(host, line)
        assertEquals(erlaubt, guest.lines)
        for (line in erlaubt) rm.relay(guest, line)
        assertEquals(erlaubt, host.lines)
    }

    @Test
    fun `reservierte Typen, unbekannte Typen und fehlerhaftes JSON erreichen den Peer nie`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        val verboten = listOf(
            LobbyProtocol.join("ABCD", "Fake"),
            LobbyProtocol.joined("ABCD", LobbyProtocol.ROLE_HOST, 0, "Fake"),
            LobbyProtocol.peerLeft("ABCD", "Fake", host = true),
            LobbyProtocol.peerJoined("ABCD", "Fake"),
            LobbyProtocol.error(LobbyProtocol.ERR_ROOM_FULL, "fake"),
            """{"type":"ganz_neu","payload":{}}""", // unbekannter Typ
            """{"payload":{}}""",                  // Typ fehlt
            "kein json",
            """{"type":"""                        // unvollstaendiges JSON
        )
        // beide Richtungen: nichts davon darf beim Gegenpart ankommen
        for (line in verboten) {
            rm.relay(host, line)
            rm.relay(guest, line)
        }
        assertTrue(guest.lines.isEmpty())
        assertTrue(host.lines.isEmpty())
        // Danach funktioniert das Relay unbeeinflusst weiter
        rm.relay(host, """{"type":"state","payload":{"game":"{}"}}""")
        assertEquals(listOf("""{"type":"state","payload":{"game":"{}"}}"""), guest.lines)
    }

    @Test
    fun `vor voller Besetzung werden nur valide hello-Nachrichten gepuffert`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        rm.join("ABCD", host)
        val hello = """{"type":"hello","payload":{"version":7,"name":"Host"}}"""
        rm.relay(host, """{"type":"new","payload":{}}""")
        rm.relay(host, """{"type":"state","payload":{"game":"{}"}}""")
        rm.relay(host, """{"type":"bye","payload":{}}""")
        rm.relay(host, """{"type":"stopp","payload":{}}""")
        rm.relay(host, LobbyProtocol.join("ABCD", "Fake"))
        rm.relay(host, "kein json")
        rm.relay(host, hello)
        val guest = FakePeer("Gast")
        rm.join("ABCD", guest)
        rm.flushBuffer("ABCD", guest)
        assertEquals(listOf(hello), guest.lines)
    }

    // --- Puffer-Zeichenlimits ----------------------------------------------

    @Test
    fun `Zeichenlimit pro Raum begrenzt den Puffer`() {
        val hello = """{"type":"hello","payload":{}}""" // 29 Zeichen
        val rm = RoomManager(maxBufferedCharsPerRoom = 40)
        val host = FakePeer("Host")
        rm.join("ABCD", host)
        rm.relay(host, hello) // 29 <= 40 -> gepuffert
        rm.relay(host, hello) // 29 + 29 > 40 -> verworfen
        val guest = FakePeer("Gast")
        rm.join("ABCD", guest)
        rm.flushBuffer("ABCD", guest)
        assertEquals(listOf(hello), guest.lines)
    }

    @Test
    fun `globales Zeichenlimit begrenzt alle Raeume zusammen und wird beim Flush freigegeben`() {
        val hello = """{"type":"hello","payload":{}}""" // 29 Zeichen
        val rm = RoomManager(maxBufferedCharsTotal = 60)
        val hostA = FakePeer("A")
        val hostB = FakePeer("B")
        val hostC = FakePeer("C")
        rm.join("AAAA", hostA)
        rm.join("BBBB", hostB)
        rm.join("CCCC", hostC)
        rm.relay(hostA, hello) // 29 von 60
        rm.relay(hostB, hello) // 58 von 60
        rm.relay(hostC, hello) // 58 + 29 > 60 -> verworfen
        // Flush von A und B gibt die Zeichen wieder frei
        val gastA = FakePeer("gA")
        rm.join("AAAA", gastA)
        rm.flushBuffer("AAAA", gastA)
        val gastB = FakePeer("gB")
        rm.join("BBBB", gastB)
        rm.flushBuffer("BBBB", gastB)
        assertEquals(listOf(hello), gastA.lines)
        assertEquals(listOf(hello), gastB.lines)
        // Jetzt reicht das globale Kontingent fuer C
        rm.relay(hostC, hello)
        val gastC = FakePeer("gC")
        rm.join("CCCC", gastC)
        rm.flushBuffer("CCCC", gastC)
        assertEquals(listOf(hello), gastC.lines)
    }

    @Test
    fun `globales Zeichenlimit wird beim Loeschen eines Raums freigegeben`() {
        val hello = """{"type":"hello","payload":{}}""" // 29 Zeichen
        val rm = RoomManager(maxBufferedCharsTotal = 29)
        val hostA = FakePeer("A")
        val hostB = FakePeer("B")
        rm.join("AAAA", hostA)
        rm.relay(hostA, hello) // kontingent voll
        rm.join("BBBB", hostB)
        rm.relay(hostB, hello) // verworfen: Limit erreicht
        rm.leave(hostA) // Raum AAAA geloescht -> 29 Zeichen frei
        rm.relay(hostB, hello) // jetzt gepuffert
        val gast = FakePeer("G")
        rm.join("BBBB", gast)
        rm.flushBuffer("BBBB", gast)
        assertEquals(listOf(hello), gast.lines)
    }

    @Test
    fun `maxRooms begrenzt die Raumzahl`() {
        val rm = RoomManager(maxRooms = 2)
        rm.join("AAAA", FakePeer("1"))
        rm.join("BBBB", FakePeer("2"))
        val r = rm.join("CCCC", FakePeer("3"))
        assertEquals(LobbyProtocol.ERR_SERVER_FULL, (r as? RoomManager.JoinResult.Error)?.code)
    }

    // --- Benachrichtigungs-Reihenfolge + Nebenläufigkeit (S3-Review) --------

    /**
     * Fake-Peer, dessen close() blockiert, bis die Freigabe kommt: close
     * (mit gebundenem Drain) muss außerhalb des RoomManager-Locks laufen –
     * ein blockierendes close darf keine anderen Räume aufhalten.
     */
    private class BlockierenderClosePeer(
        override val name: String,
        private val freigabe: CountDownLatch
    ) : RoomManager.Peer {
        val lines = mutableListOf<String>()
        val closeStarted = CountDownLatch(1)
        override fun sendLine(line: String) { lines.add(line) }
        override fun close() {
            closeStarted.countDown()
            freigabe.await()
        }
    }

    @Test
    fun `close des Gehenden laeuft ausserhalb des RoomManager-Locks`() {
        val rm = RoomManager()
        val freigabe = CountDownLatch(1)
        val host = BlockierenderClosePeer("Host", freigabe)
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        val t = Thread { rm.leave(host) }
        t.start()
        assertTrue(host.closeStarted.await(5, TimeUnit.SECONDS))
        // Während das close des Gehenden (gebundener Drain) blockiert:
        // peer_left wurde bereits unter dem Lock enqueuet und der Manager
        // bleibt voll benutzbar – andere Räume sind unbehelligt.
        assertEquals("Host", LobbyProtocol.parsePeerLeft(guest.lines.single())?.peer)
        val fertig = CountDownLatch(1)
        val nutzer = Thread { rm.join("BBBB", FakePeer("B")); fertig.countDown() }
        nutzer.isDaemon = true
        nutzer.start()
        assertTrue(
            "blockierendes close darf den RoomManager-Lock nicht halten",
            fertig.await(5, TimeUnit.SECONDS)
        )
        freigabe.countDown()
        t.join(5000)
        assertFalse(t.isAlive)
        assertEquals(1, rm.roomSize("ABCD")) // Raum bleibt mit dem Gast offen
    }

    @Test
    fun `peer_left geht peer_joined voran - Benachrichtigungen bleiben in logischer Reihenfolge`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        rm.leave(guest)
        rm.join("ABCD", FakePeer("Ersatz"))
        // Reihenfolge an den Verbleibenden: erst der Abgang, dann der Rejoin
        assertEquals(2, host.lines.size)
        assertEquals("Gast", LobbyProtocol.parsePeerLeft(host.lines[0])?.peer)
        assertEquals("Ersatz", LobbyProtocol.parsePeerJoined(host.lines[1]))
    }

    @Test
    fun `flushBuffer liefert den Puffer als unteilbaren Block gegenueber gleichzeitigem relay`() {
        // Ein Relay aus einem anderen Thread darf den gepufferten Block
        // weder aufspalten noch dazwischen einreihen – erlaubt sind nur
        // [hellos..., state] oder [state, hellos...] (Lock-Reihenfolge),
        // nie [hello1, state, hello2].
        repeat(100) {
            val rm = RoomManager()
            val host = FakePeer("Host")
            val guest = FakePeer("Gast")
            rm.join("ABCD", host)
            val hello1 = """{"type":"hello","payload":{"n":1}}"""
            val hello2 = """{"type":"hello","payload":{"n":2}}"""
            rm.relay(host, hello1)
            rm.relay(host, hello2)
            rm.join("ABCD", guest)
            val state = """{"type":"state","payload":{"s":true}}"""
            val start = CountDownLatch(1)
            val t1 = Thread { start.await(); rm.flushBuffer("ABCD", guest) }
            val t2 = Thread { start.await(); rm.relay(host, state) }
            t1.start()
            t2.start()
            start.countDown()
            t1.join(5000)
            t2.join(5000)
            assertFalse(t1.isAlive)
            assertFalse(t2.isAlive)
            assertTrue(
                "Puffer muss als unteilbarer Block zustellt werden: ${guest.lines}",
                guest.lines == listOf(hello1, hello2, state) ||
                    guest.lines == listOf(state, hello1, hello2)
            )
        }
    }

    @Test
    fun `Relay bleibt je Absender in Ordnung und Raeume sind unter Nebenläufigkeit isoliert`() {
        val rm = RoomManager()
        val h1 = FakePeer("H1"); val g1 = FakePeer("G1")
        val h2 = FakePeer("H2"); val g2 = FakePeer("G2")
        rm.join("AAAA", h1); rm.join("AAAA", g1)
        rm.join("BBBB", h2); rm.join("BBBB", g2)
        val start = CountDownLatch(1)
        val t1 = Thread {
            start.await()
            repeat(50) { i -> rm.relay(h1, """{"type":"state","payload":{"r":1,"i":$i}}""") }
        }
        val t2 = Thread {
            start.await()
            repeat(50) { i -> rm.relay(h2, """{"type":"state","payload":{"r":2,"i":$i}}""") }
        }
        t1.start()
        t2.start()
        start.countDown()
        t1.join(5000)
        t2.join(5000)
        // Je Absender exakte FIFO-Ordnung, kein Verlust, keine Vermischung
        assertEquals((0 until 50).map { """{"type":"state","payload":{"r":1,"i":$it}}""" }, g1.lines)
        assertEquals((0 until 50).map { """{"type":"state","payload":{"r":2,"i":$it}}""" }, g2.lines)
        assertTrue(h1.lines.isEmpty())
        assertTrue(h2.lines.isEmpty())
    }
}
