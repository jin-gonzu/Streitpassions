package com.example.streitpatience

import org.junit.Assert.*
import org.junit.Test

/**
 * Tests für [JoinLink] (Feature „Partie teilen“): Der Link kommt von außen
 * (Messenger, Browser) und füllt den Online-Dialog vor – Baut und Parsen
 * müssen rund gehen, ungültige oder feindliche Links müssen strikt
 * abgelehnt werden (null), damit kein Unsinn in den Dialog gelangt.
 */
class JoinLinkTest {

    private val linkHost = "join.example.org"

    @Test
    fun `build und parse sind roundtrip-fähig`() {
        val link = JoinLink.build(linkHost, "example.org", 8443, "K7XQ")
        assertEquals(
            "https://join.example.org/join?server=example.org%3A8443&room=K7XQ",
            link
        )
        val data = JoinLink.parse(link)
        assertNotNull(data)
        assertEquals("example.org", data!!.host)
        assertEquals(8443, data.port)
        assertEquals("K7XQ", data.room)
    }

    @Test
    fun `build enthält kein TLS-Flag (TLS ist immer aktiv)`() {
        val link = JoinLink.build(linkHost, "example.org", 8443, "K7XQ")
        assertFalse(link.contains("tls"))
    }

    @Test
    fun `build und parse sind roundtrip-fähig (LAN-IP als Server)`() {
        val link = JoinLink.build(linkHost, "192.168.178.20", 8443, "J5YD")
        val data = JoinLink.parse(link)
        assertNotNull(data)
        assertEquals("192.168.178.20", data!!.host)
        assertEquals(8443, data.port)
        assertEquals("J5YD", data.room)
    }

    @Test
    fun `build normalisiert den Raumcode`() {
        val link = JoinLink.build(linkHost, "example.org", 8443, "k7xq")
        assertTrue(link.contains("room=K7XQ"))
        assertEquals("K7XQ", JoinLink.parse(link)!!.room)
    }

    @Test
    fun `parse akzeptiert Link ohne Port (Default-Port)`() {
        val data = JoinLink.parse("https://join.example.org/join?server=example.org&room=K7XQ")
        assertNotNull(data)
        assertEquals("example.org", data!!.host)
        assertEquals(OnlineSettings.DEFAULT_PORT, data.port)
    }

    @Test
    fun `parse akzeptiert alte Links mit tls-Flag (wird ignoriert)`() {
        // Rückwärtskompatibilität: Links aus der Zeit mit TLS-Schalter
        // (&tls=1 bzw. &tls=true) müssen weiter funktionieren – TLS ist
        // seit dem Wegfall des Schalters ohnehin immer aktiv.
        val mitEins = JoinLink.parse("https://join.example.org/join?server=example.org:8443&room=K7XQ&tls=1")
        assertNotNull(mitEins)
        assertEquals("K7XQ", mitEins!!.room)
        val mitTrue = JoinLink.parse("https://join.example.org/join?server=example.org:8443&room=K7XQ&tls=true")
        assertNotNull(mitTrue)
        assertEquals("example.org", mitTrue!!.host)
    }

    @Test
    fun `parse akzeptiert Pfad mit abschließendem Slash`() {
        val data = JoinLink.parse("https://join.example.org/join/?server=example.org:8080&room=K7XQ")
        assertNotNull(data)
    }

    @Test
    fun `parse normalisiert kleingeschriebenen Raumcode`() {
        val data = JoinLink.parse("https://join.example.org/join?server=example.org:8080&room=k7xq")
        assertNotNull(data)
        assertEquals("K7XQ", data!!.room)
    }

    @Test
    fun `parse lehnt null und leere Links ab`() {
        assertNull(JoinLink.parse(null))
        assertNull(JoinLink.parse(""))
        assertNull(JoinLink.parse("   "))
    }

    @Test
    fun `parse lehnt unparsebare und falsche Schemes ab`() {
        assertNull(JoinLink.parse("kein link"))
        assertNull(JoinLink.parse("ftp://join.example.org/join?server=a.de:1&room=K7XQ"))
        assertNull(JoinLink.parse("streitpatience://join?server=a.de:1&room=K7XQ"))
    }

    @Test
    fun `parse lehnt falschen Pfad ab`() {
        assertNull(JoinLink.parse("https://join.example.org/other?server=a.de:1&room=K7XQ"))
        assertNull(JoinLink.parse("https://join.example.org/?server=a.de:1&room=K7XQ"))
    }

    @Test
    fun `parse lehnt fehlende oder ungültige Server-Angabe ab`() {
        assertNull(JoinLink.parse("https://join.example.org/join?room=K7XQ"))
        assertNull(JoinLink.parse("https://join.example.org/join?server=&room=K7XQ"))
        // Leerzeichen in der Server-Angabe (URL-kodiert)
        assertNull(JoinLink.parse("https://join.example.org/join?server=bad%20host:8080&room=K7XQ"))
        // Ungültiger Port
        assertNull(JoinLink.parse("https://join.example.org/join?server=a.de:99999&room=K7XQ"))
        assertNull(JoinLink.parse("https://join.example.org/join?server=a.de:abc&room=K7XQ"))
    }

    @Test
    fun `parse lehnt fehlende oder ungültige Raumcodes ab`() {
        assertNull(JoinLink.parse("https://join.example.org/join?server=a.de:8080"))
        assertNull(JoinLink.parse("https://join.example.org/join?server=a.de:8080&room="))
        // Zu kurz / zu lang
        assertNull(JoinLink.parse("https://join.example.org/join?server=a.de:8080&room=K7X"))
        assertNull(JoinLink.parse("https://join.example.org/join?server=a.de:8080&room=K7XQY"))
        // Zeichen außerhalb des Raumcode-Alphabets (O, I, 0, 1 sind ausgeschlossen)
        assertNull(JoinLink.parse("https://join.example.org/join?server=a.de:8080&room=O7XQ"))
        assertNull(JoinLink.parse("https://join.example.org/join?server=a.de:8080&room=K1XQ"))
    }

    @Test
    fun `parse lehnt kaputte Query-Kodierung ab`() {
        assertNull(JoinLink.parse("https://join.example.org/join?server=%ZZ&room=K7XQ"))
    }
}
