package com.example.streitpatience

import com.example.streitpatience.multiplayer.MultiplayerProtocol
import org.junit.Assert.*
import org.junit.Test

/**
 * Security-Tests fuer das Multiplayer-Protokoll (Client-Seite):
 * Raumcode-Zufall (SecureRandom statt vorhersagbarem java.util.Random)
 * und Bereinigung von Anzeigenamen (Laenge/Steuerzeichen), damit ein
 * Gegenpart die UI nicht per überlangem Namen spoofen kann.
 */
class MultiplayerProtocolSecurityTest {

    @Test
    fun `Raumcode-Generator nutzt SecureRandom`() {
        assertTrue(
            "Raumcodes muessen aus SecureRandom stammen (nicht vorhersagbar)",
            MultiplayerProtocol.defaultCodeRandom is java.security.SecureRandom
        )
    }

    @Test
    fun `Raumcodes bleiben gueltig und variieren`() {
        val codes = (1..200).map { MultiplayerProtocol.randomRoomCode() }.toSet()
        assertTrue("Zu wenige unterschiedliche Raumcodes: ${codes.size}", codes.size > 150)
        for (code in codes) {
            assertTrue("Ungueltiger Raumcode: $code", MultiplayerProtocol.isValidRoomCode(code))
        }
    }

    @Test
    fun `join sendet bereinigten Namen (max 24 Zeichen)`() {
        val msg = MultiplayerProtocol.decode(MultiplayerProtocol.join("ABCD", "x".repeat(50)).encode())
        val name = msg.payload.getString("name")
        assertTrue("Name nicht gekuerzt: ${name.length} Zeichen", name.length <= 24)
    }

    @Test
    fun `sanitizeDisplayName kuerzt auf 24 Zeichen`() {
        assertEquals(24, MultiplayerProtocol.sanitizeDisplayName("a".repeat(100)).length)
    }

    @Test
    fun `sanitizeDisplayName entfernt Steuerzeichen`() {
        assertEquals("ab", MultiplayerProtocol.sanitizeDisplayName("a\u0000b\u0007\n"))
    }

    @Test
    fun `sanitizeDisplayName macht aus leerem Namen ein Fragezeichen`() {
        assertEquals("?", MultiplayerProtocol.sanitizeDisplayName("   "))
        assertEquals("?", MultiplayerProtocol.sanitizeDisplayName(""))
    }

    @Test
    fun `peerNameOf liefert null bei fehlendem Peer`() {
        val joined = MultiplayerProtocol.decode(
            MultiplayerProtocol.joined("ABCD", MultiplayerProtocol.ROLE_HOST, 0, null).encode()
        )
        assertNull(MultiplayerProtocol.peerNameOf(joined))
        val peerLeft = MultiplayerProtocol.decode(
            MultiplayerProtocol.peerLeft("ABCD", null, true).encode()
        )
        assertNull(MultiplayerProtocol.peerNameOf(peerLeft))
        val peerJoined = MultiplayerProtocol.decode(
            MultiplayerProtocol.peerJoined("ABCD", null).encode()
        )
        assertNull(MultiplayerProtocol.peerNameOf(peerJoined))
    }

    @Test
    fun `peerNameOf bereinigt vorhandene Peer-Namen (Laenge)`() {
        val msg = MultiplayerProtocol.decode(
            MultiplayerProtocol.joined(
                "ABCD", MultiplayerProtocol.ROLE_GUEST, 1, "  " + "x".repeat(50)
            ).encode()
        )
        assertEquals("x".repeat(24), MultiplayerProtocol.peerNameOf(msg))
    }

    @Test
    fun `peerNameOf entfernt Steuerzeichen aus Peer-Namen`() {
        val msg = MultiplayerProtocol.decode(
            MultiplayerProtocol.peerJoined("ABCD", "a\u0000b\u0007\n").encode()
        )
        assertEquals("ab", MultiplayerProtocol.peerNameOf(msg))
    }
}
