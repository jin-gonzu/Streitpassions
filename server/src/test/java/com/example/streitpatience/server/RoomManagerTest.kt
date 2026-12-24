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
    fun `erster Beitritt wird host, Raum nicht voll`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val r = joined(rm.join("ABCD", host))
        assertEquals(LobbyProtocol.ROLE_HOST, r?.role)
        assertEquals(false, r?.roomFull)
        assertNull(r?.peerName)
        assertEquals(1, rm.roomSize("ABCD"))
    }

    @Test
    fun `zweiter Beitritt wird guest, Raum voll, Peer-Name bekannt`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        val r = joined(rm.join("ABCD", guest))
        assertEquals(LobbyProtocol.ROLE_GUEST, r?.role)
        assertEquals(true, r?.roomFull)
        assertEquals("Host", r?.peerName)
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
    fun `leave mit zwei Mitgliedern schließt beide und entfernt den Raum`() {
        val rm = RoomManager()
        val host = FakePeer("Host")
        val guest = FakePeer("Gast")
        rm.join("ABCD", host)
        rm.join("ABCD", guest)
        rm.leave(guest)
        assertTrue(host.closed)
        assertTrue(guest.closed)
        assertEquals(0, rm.roomCount())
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
