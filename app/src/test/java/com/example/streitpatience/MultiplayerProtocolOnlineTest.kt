package com.example.streitpatience

import com.example.streitpatience.multiplayer.MultiplayerProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests für die Lobby-Erweiterung des MultiplayerProtocol
 * (join/joined/error, Raumcodes) – Client-Seite des Online-Relay-Servers.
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
    fun `roleToPlayer mappt host und guest auf Spielerindizes`() {
        assertEquals(0, MultiplayerProtocol.roleToPlayer(MultiplayerProtocol.ROLE_HOST))
        assertEquals(1, MultiplayerProtocol.roleToPlayer(MultiplayerProtocol.ROLE_GUEST))
        assertNull(MultiplayerProtocol.roleToPlayer("x"))
    }

    @Test
    fun `joined roundtrip liefert Rolle und Peer`() {
        val withPeer = MultiplayerProtocol.decode(
            MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_GUEST, "Host").encode()
        )
        assertEquals(MultiplayerProtocol.TYPE_JOINED, withPeer.type)
        assertEquals(1, MultiplayerProtocol.roleToPlayer(withPeer.payload.getString("role")))
        assertEquals("Host", MultiplayerProtocol.peerNameOf(withPeer))

        val withoutPeer = MultiplayerProtocol.decode(
            MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, null).encode()
        )
        assertNull(MultiplayerProtocol.peerNameOf(withoutPeer))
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
            MultiplayerProtocol.TYPE_BYE
        )
        val lobbyTypes = listOf(
            MultiplayerProtocol.TYPE_JOIN,
            MultiplayerProtocol.TYPE_JOINED,
            MultiplayerProtocol.TYPE_ERROR
        )
        assertTrue(gameTypes.intersect(lobbyTypes.toSet()).isEmpty())
    }
}
