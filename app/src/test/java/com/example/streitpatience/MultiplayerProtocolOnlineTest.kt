package com.example.streitpatience

import com.example.streitpatience.multiplayer.MultiplayerProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests für die Lobby-Erweiterung des MultiplayerProtocol
 * (join/joined/error/peer_left/peer_joined, Raumcodes) – Client-Seite des
 * Online-Relay-Servers.
 */
class MultiplayerProtocolOnlineTest {

    @Test
    fun `join kodiert Raum normalisiert und Namen`() {
        val msg = MultiplayerProtocol.decode(MultiplayerProtocol.join(" ab7x ", "Max").encode())
        assertEquals(MultiplayerProtocol.TYPE_JOIN, msg.type)
        assertEquals("AB7X", msg.payload.getString("room"))
        assertEquals("Max", msg.payload.getString("name"))
    }

    @Test
    fun `slotOf liest den Spielerindex aus der joined-Antwort`() {
        val guest = MultiplayerProtocol.decode(
            MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_GUEST, 1, "Host").encode()
        )
        assertEquals(1, MultiplayerProtocol.slotOf(guest))
        val host = MultiplayerProtocol.decode(
            MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode()
        )
        assertEquals(0, MultiplayerProtocol.slotOf(host))
        // Ohne slot-Feld (andere Nachrichtentypen) -> null
        assertNull(MultiplayerProtocol.slotOf(MultiplayerProtocol.decode(MultiplayerProtocol.bye().encode())))
    }

    @Test
    fun `isRoomHostRole erkennt die Raum-Host-Rolle in joined`() {
        val host = MultiplayerProtocol.decode(
            MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode()
        )
        assertTrue(MultiplayerProtocol.isRoomHostRole(host))
        val guest = MultiplayerProtocol.decode(
            MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_GUEST, 0, "Gast").encode()
        )
        // Rolle guest, obwohl Slot 0 (Host-Wechsel: Schwarz-Spieler kann
        // Raum-Host sein und umgekehrt) – Rolle und Slot sind entkoppelt.
        assertFalse(MultiplayerProtocol.isRoomHostRole(guest))
        assertEquals(0, MultiplayerProtocol.slotOf(guest))
    }

    @Test
    fun `joined roundtrip liefert Rolle, Slot und Peer`() {
        val withPeer = MultiplayerProtocol.decode(
            MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_GUEST, 1, "Host").encode()
        )
        assertEquals(MultiplayerProtocol.TYPE_JOINED, withPeer.type)
        assertEquals(MultiplayerProtocol.ROLE_GUEST, withPeer.payload.getString("role"))
        assertEquals(1, MultiplayerProtocol.slotOf(withPeer))
        assertEquals("Host", MultiplayerProtocol.peerNameOf(withPeer))

        val withoutPeer = MultiplayerProtocol.decode(
            MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode()
        )
        assertNull(MultiplayerProtocol.peerNameOf(withoutPeer))
    }

    @Test
    fun `peer_left roundtrip liefert Name und Host-Flag`() {
        val msg = MultiplayerProtocol.decode(
            MultiplayerProtocol.peerLeft("ABCD", "Gast", true).encode()
        )
        assertEquals(MultiplayerProtocol.TYPE_PEER_LEFT, msg.type)
        assertEquals("Gast", MultiplayerProtocol.peerNameOf(msg))
        assertTrue(MultiplayerProtocol.peerLeftHostOf(msg))

        val notHost = MultiplayerProtocol.decode(
            MultiplayerProtocol.peerLeft("ABCD", null, false).encode()
        )
        assertNull(MultiplayerProtocol.peerNameOf(notHost))
        assertFalse(MultiplayerProtocol.peerLeftHostOf(notHost))
    }

    @Test
    fun `peer_joined roundtrip liefert den Namen des Neuankömmlings`() {
        val msg = MultiplayerProtocol.decode(
            MultiplayerProtocol.peerJoined("ABCD", "Ersatz").encode()
        )
        assertEquals(MultiplayerProtocol.TYPE_PEER_JOINED, msg.type)
        assertEquals("Ersatz", MultiplayerProtocol.peerNameOf(msg))
    }

    @Test
    fun `lobbyError roundtrip liefert Message`() {
        val msg = MultiplayerProtocol.decode(
            MultiplayerProtocol.lobbyError("room_full", "Raum ABCD ist voll").encode()
        )
        assertEquals(MultiplayerProtocol.TYPE_ERROR, msg.type)
        assertEquals("Raum ABCD ist voll", MultiplayerProtocol.errorMessageOf(msg))
    }

    @Test
    fun `isValidRoomCode prüft Länge und Alphabet`() {
        assertTrue(MultiplayerProtocol.isValidRoomCode("K7XQ"))
        assertTrue(MultiplayerProtocol.isValidRoomCode("9923"))
        assertFalse(MultiplayerProtocol.isValidRoomCode("K7X"))     // zu kurz
        assertFalse(MultiplayerProtocol.isValidRoomCode("K7XQ2"))   // zu lang
        assertFalse(MultiplayerProtocol.isValidRoomCode("K70Q"))    // 0 nicht im Alphabet
        assertFalse(MultiplayerProtocol.isValidRoomCode("KIOQ"))    // I/O nicht im Alphabet
        assertFalse(MultiplayerProtocol.isValidRoomCode("k7xq"))    // lowercase vor normalize
        assertTrue(MultiplayerProtocol.isValidRoomCode(MultiplayerProtocol.normalizeRoomCode("k7xq")))
    }

    @Test
    fun `randomRoomCode erzeugt gültige Codes`() {
        repeat(200) {
            val code = MultiplayerProtocol.randomRoomCode()
            assertEquals(4, code.length)
            assertTrue("$code sollte gültig sein", MultiplayerProtocol.isValidRoomCode(code))
        }
    }

    @Test
    fun `Lobby-Typen kollidieren nicht mit dem Spiel-Protokoll`() {
        val gameTypes = listOf(
            MultiplayerProtocol.TYPE_HELLO,
            MultiplayerProtocol.TYPE_NEW_GAME,
            MultiplayerProtocol.TYPE_STATE,
            MultiplayerProtocol.TYPE_BYE,
            MultiplayerProtocol.TYPE_STOPP
        )
        val lobbyTypes = listOf(
            MultiplayerProtocol.TYPE_JOIN,
            MultiplayerProtocol.TYPE_JOINED,
            MultiplayerProtocol.TYPE_PEER_LEFT,
            MultiplayerProtocol.TYPE_PEER_JOINED,
            MultiplayerProtocol.TYPE_ERROR
        )
        assertTrue(gameTypes.intersect(lobbyTypes.toSet()).isEmpty())
    }
}
