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
    fun `parseJoin filtert ISO-Control-Zeichen aus dem Namen wie die App`() {
        // Escaped Control-Zeichen (\u0000, \n) sind valides JSON und kommen
        // durch den Parser - sie muessen wie in MultiplayerProtocol.sanitizeDisplayName
        // herausgefiltert werden, bevor der Name peers/Anzeigen erreicht.
        assertEquals(
            "MaxB",
            LobbyProtocol.parseJoin(LobbyProtocol.join("ABCD", "Ma\u0000x\u0001B"))?.name
        )
        assertEquals("AB", LobbyProtocol.parseJoin(LobbyProtocol.join("ABCD", "A\nB"))?.name)
        assertEquals("AB", LobbyProtocol.parseJoin(LobbyProtocol.join("ABCD", "A\tB"))?.name)
        // Nur Control-Zeichen/Leerzeichen -> Default "?"
        assertEquals("?", LobbyProtocol.parseJoin(LobbyProtocol.join("ABCD", "\u0000 \n"))?.name)
        // Filter vor dem Kuerzen: 25 Zeichen inkl. NUL ergeben 24 sichtbare
        assertEquals(
            24,
            LobbyProtocol.parseJoin(LobbyProtocol.join("ABCD", "x".repeat(24) + "\u0000y"))?.name?.length
        )
    }

    @Test
    fun `rohes JSON mit NUL oder LF im Namen wird als Ganzes abgelehnt`() {
        // Literal (nicht escaped) Steuerzeichen im String sind kein valides
        // JSON: org.json wirft, parseJoin liefert null -> der Client wird per
        // bad_join abgewiesen, der Name erreicht den Server nie.
        assertNull(LobbyProtocol.parseJoin("{\"type\":\"join\",\"payload\":{\"room\":\"ABCD\",\"name\":\"A\u0000B\"}}"))
        assertNull(LobbyProtocol.parseJoin("{\"type\":\"join\",\"payload\":{\"room\":\"ABCD\",\"name\":\"A\nB\"}}"))
    }

    @Test
    fun `joined roundtrip liefert Rolle, Slot und Peer`() {
        val withPeer = LobbyProtocol.parseJoined(LobbyProtocol.joined("ABCD", LobbyProtocol.ROLE_GUEST, 1, "Max"))
        assertEquals(LobbyProtocol.JoinedInfo(LobbyProtocol.ROLE_GUEST, 1, "Max"), withPeer)
        val withoutPeer = LobbyProtocol.parseJoined(LobbyProtocol.joined("ABCD", LobbyProtocol.ROLE_HOST, 0, null))
        assertEquals(LobbyProtocol.JoinedInfo(LobbyProtocol.ROLE_HOST, 0, null), withoutPeer)
        assertNull(LobbyProtocol.parseJoined(LobbyProtocol.error("x", "y")))
    }

    @Test
    fun `peer_left roundtrip liefert Name und Host-Flag`() {
        val parsed = LobbyProtocol.parsePeerLeft(LobbyProtocol.peerLeft("ABCD", "Gast", true))
        assertEquals(LobbyProtocol.PeerLeftInfo("Gast", true), parsed)
        val withoutName = LobbyProtocol.parsePeerLeft(LobbyProtocol.peerLeft("ABCD", null, false))
        assertEquals(LobbyProtocol.PeerLeftInfo(null, false), withoutName)
        assertNull(LobbyProtocol.parsePeerLeft(LobbyProtocol.joined("ABCD", LobbyProtocol.ROLE_HOST, 0, null)))
    }

    @Test
    fun `peer_joined roundtrip liefert den Namen des Neuankömmlings`() {
        assertEquals("Ersatz", LobbyProtocol.parsePeerJoined(LobbyProtocol.peerJoined("ABCD", "Ersatz")))
        assertNull(LobbyProtocol.parsePeerJoined(LobbyProtocol.peerJoined("ABCD", null)))
        assertNull(LobbyProtocol.parsePeerJoined(LobbyProtocol.error("x", "y")))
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
