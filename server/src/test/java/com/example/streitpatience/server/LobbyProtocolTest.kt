package com.example.streitpatience.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LobbyProtocolTest {

    @Test
    fun `join roundtrip parst Raum und Name`() {
        val line = LobbyProtocol.join("abcd", "Max")
        val join = LobbyProtocol.parseJoin(line)
        assertEquals("ABCD", join?.room) // wird normalisiert (uppercase)
        assertEquals("Max", join?.name)
    }

    @Test
    fun `parseJoin lehnt ungültige Raumcodes ab`() {
        assertNull(LobbyProtocol.parseJoin(LobbyProtocol.join("ABC", "Max"))) // zu kurz
        assertNull(LobbyProtocol.parseJoin(LobbyProtocol.join("ABCDE", "Max"))) // zu lang
        assertNull(LobbyProtocol.parseJoin(LobbyProtocol.join("AB0D", "Max"))) // 0 nicht im Alphabet
        assertNull(LobbyProtocol.parseJoin(LobbyProtocol.join("ABOI", "Max"))) // O/I nicht im Alphabet
        assertNull(LobbyProtocol.parseJoin("""{"type":"hello","payload":{}}"""))
        assertNull(LobbyProtocol.parseJoin("kein json"))
    }

    @Test
    fun `parseJoin akzeptiert alle Alphabet-Zeichen und Leerzeichen drumherum`() {
        for (c in LobbyProtocol.ROOM_ALPHABET) {
            val code = "$c$c$c$c"
            assertTrue("$code sollte gültig sein", LobbyProtocol.isValidRoomCode(code))
            assertEquals(code, LobbyProtocol.parseJoin(LobbyProtocol.join(" $code ", "X"))?.room)
        }
    }

    @Test
    fun `parseJoin begrenzt den Namen und setzt Default`() {
        val long = LobbyProtocol.parseJoin(LobbyProtocol.join("ABCD", "x".repeat(100)))
        assertEquals(24, long?.name?.length)
        assertEquals("?", LobbyProtocol.parseJoin(LobbyProtocol.join("ABCD", "   "))?.name)
    }

    @Test
    fun `joined roundtrip liefert Rolle und Peer`() {
        val withPeer = LobbyProtocol.parseJoined(LobbyProtocol.joined("ABCD", LobbyProtocol.ROLE_GUEST, "Max"))
        assertEquals(LobbyProtocol.ROLE_GUEST to "Max", withPeer)
        val withoutPeer = LobbyProtocol.parseJoined(LobbyProtocol.joined("ABCD", LobbyProtocol.ROLE_HOST, null))
        assertEquals(LobbyProtocol.ROLE_HOST to null, withoutPeer)
        assertNull(LobbyProtocol.parseJoined(LobbyProtocol.error("x", "y")))
    }

    @Test
    fun `error roundtrip liefert Code und Message`() {
        val parsed = LobbyProtocol.parseError(LobbyProtocol.error(LobbyProtocol.ERR_ROOM_FULL, "Raum ABCD ist voll"))
        assertEquals(LobbyProtocol.ERR_ROOM_FULL to "Raum ABCD ist voll", parsed)
        assertNull(LobbyProtocol.parseError(LobbyProtocol.join("ABCD", "x")))
    }

    @Test
    fun `isValidRoomCode prüft Länge und Alphabet`() {
        assertTrue(LobbyProtocol.isValidRoomCode("ABCD"))
        assertTrue(LobbyProtocol.isValidRoomCode("9923"))
        assertFalse(LobbyProtocol.isValidRoomCode("ABC"))
        assertFalse(LobbyProtocol.isValidRoomCode("ABC0"))
        assertFalse(LobbyProtocol.isValidRoomCode("abc")) // lowercase ist vor normalize ungültig
        assertTrue(LobbyProtocol.isValidRoomCode(LobbyProtocol.normalizeRoomCode("abc2")))
    }
}
