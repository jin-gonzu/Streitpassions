package com.example.streitpatience.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        rm.relay(host, "hello-line-1")
        rm.relay(host, "hello-line-2")
        // Noch niemand sonst im Raum -> nichts an andere verteilt
        assertTrue(host.lines.isEmpty())
        val r = joined(rm.join("ABCD", guest))
        assertTrue(r!!.roomFull)
        rm.flushBuffer("ABCD", guest)
        assertEquals(listOf("hello-line-1", "hello-line-2"), guest.lines)
    }

    @Test
    fun `Puffer ist bounded`() {
        val rm = RoomManager(maxBufferedLines = 3)
        val host = FakePeer("Host")
        rm.join("ABCD", host)
        repeat(10) { rm.relay(host, "line-$it") }
        val guest = FakePeer("Gast")
        rm.join("ABCD", guest)
        rm.flushBuffer("ABCD", guest)
        assertEquals(3, guest.lines.size)
        assertEquals("line-0", guest.lines.first()) // Puffer behält die ersten 3 (hello zuerst)
    }

    @Test
    fun `relay im vollen Raum geht nur an den Gegenpart`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        rm.relay(host, "zustand-1")
        assertEquals(listOf("zustand-1"), guest.lines)
        assertTrue(host.lines.isEmpty())
        rm.relay(guest, "zustand-2")
        assertEquals(listOf("zustand-2"), host.lines)
    }

    @Test
    fun `relay von unbekanntem Peer wird ignoriert`() {
        val rm = RoomManager()
        rm.relay(FakePeer("Niemand"), "x") // darf nicht werfen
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
        rm.relay(host, "state-alt")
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

    @Test
    fun `maxRooms begrenzt die Raumzahl`() {
        val rm = RoomManager(maxRooms = 2)
        rm.join("AAAA", FakePeer("1"))
        rm.join("BBBB", FakePeer("2"))
        val r = rm.join("CCCC", FakePeer("3"))
        assertEquals(LobbyProtocol.ERR_SERVER_FULL, (r as? RoomManager.JoinResult.Error)?.code)
    }
}
