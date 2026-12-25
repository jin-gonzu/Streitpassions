package com.example.streitpatience.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.io.Reader
import java.net.SocketTimeoutException

/**
 * Deterministische Tests der absoluten Lese-Frist ([readLineLimited]) mit
 * Fake-Reader/Fake-Clock – bewusst KEIN Drip-Feed gegen einen echten Server.
 *
 * Kern-Semantik: SO_TIMEOUT dient nur als Aufwach-Slice; jedes einzelne
 * Zeichen bedient die Frist NICHT neu. Ein Client, der seine Zeile langsam
 * tröpfelt (jedes Zeichen pünktlich innerhalb jedes Slices), wird an der
 * absoluten Deadline genauso abgeschnitten wie ein stiller Client.
 */
class ReadLineLimitedTest {

    /**
     * Fake-Reader, der pro Lesevorgang genau EIN Zeichen liefert (Drip) und
     * jeden Lesevorgang an [uhr] weiterreicht: Die injizierte Uhr zählt
     * Lesevorgänge und schlägt je Lesevorgang um [millisJeLesevorgang] vor.
     * ready() = false, damit ein übergeordneter BufferedReader nicht
     * vorausliest.
     */
    private class TropfenReader(
        daten: String,
        private val millisJeLesevorgang: Long,
        private val jeLesevorgang: () -> Unit = {}
    ) : Reader() {
        private val daten = daten.toCharArray()
        private var pos = 0
        var lesevorgaenge = 0
            private set

        val uhr: () -> Long = { lesevorgaenge * millisJeLesevorgang }

        override fun read(cbuf: CharArray, off: Int, len: Int): Int {
            jeLesevorgang()
            lesevorgaenge++
            if (pos >= daten.size) return -1
            cbuf[off] = daten[pos++]
            return 1
        }

        override fun ready() = false
        override fun close() {}
    }

    /** Fake-Reader, der beim ersten Lesevorgang einen SO_TIMEOUT-Slice wirft und danach tröpfelt. */
    private class SliceReader(daten: String) : Reader() {
        private val daten = daten.toCharArray()
        private var pos = 0
        var geworfen = false
            private set

        override fun read(cbuf: CharArray, off: Int, len: Int): Int {
            if (!geworfen) {
                geworfen = true
                throw SocketTimeoutException("SO_TIMEOUT-Slice")
            }
            if (pos >= daten.size) return -1
            cbuf[off] = daten[pos++]
            return 1
        }

        override fun ready() = false
        override fun close() {}
    }

    @Test
    fun `Zeile innerhalb der absoluten Frist wird vollstaendig gelesen`() {
        // 100 ms je Zeichen, Frist 1000 ms: "hallo\n" (6 Lesevorgänge) passt locker
        val reader = TropfenReader("hallo\n", millisJeLesevorgang = 100)
        assertEquals("hallo", readLineLimited(reader, maxChars = 1024, fristMillis = 1000, uhr = reader.uhr))
    }

    @Test
    fun `Drip-Feed wird an der absoluten Frist abgeschnitten obwohl jedes Zeichen puenktlich kommt`() {
        // 200 ms je Zeichen, Frist 1000 ms: Die 11-zeichen Zeile braeuchte
        // 2200 ms – nach dem 5. Zeichen (t = 1000 ms) ist die Frist um.
        // Mit einem blossen SO_TIMEOUT (pro read() neu bedient) ueberlebte
        // dieser Drip-Feed; die absolute Frist schneidet ihn ab.
        val reader = TropfenReader("1234567890\n", millisJeLesevorgang = 200)
        try {
            readLineLimited(reader, maxChars = 1024, fristMillis = 1000, uhr = reader.uhr)
            fail("Frist-Ueberschreitung muss IOException werfen")
        } catch (e: IOException) {
            assertTrue("Meldung muss die Frist nennen: ${e.message}", e.message!!.contains("Lese-Frist"))
        }
        assertEquals(5, reader.lesevorgaenge) // abgeschnitten mitten in der Zeile
    }

    @Test
    fun `ueberschrittene Frist wird geprueft, bevor ueberhaupt gelesen wird`() {
        // Uhr springt nach der Deadline-Berechnung jenseits der Frist: Der
        // Reader darf gar nicht erst befragt werden (read() wuerde hier
        // AssertionError werfen).
        var aufrufe = 0
        val uhr = { aufrufe++; if (aufrufe == 1) 5000L else 10_000L }
        val reader = object : Reader() {
            override fun read(cbuf: CharArray, off: Int, len: Int): Int =
                throw AssertionError("bei abgelaufener Frist darf nicht gelesen werden")

            override fun ready() = false
            override fun close() {}
        }
        try {
            readLineLimited(reader, maxChars = 1024, fristMillis = 1000, uhr = uhr)
            fail("Frist-Ueberschreitung muss IOException werfen")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Lese-Frist"))
        }
    }

    @Test
    fun `SO_TIMEOUT-Slice ist kein Timeout - nach dem Slice wird weitergelesen`() {
        // Der Reader wirft zuerst einen Slice (SO_TIMEOUT) und liefert dann
        // die Zeile: readLineLimited darf den Slice nicht als Fehler werten.
        val reader = SliceReader("ok\n")
        assertEquals("ok", readLineLimited(reader, maxChars = 1024, fristMillis = 1000, uhr = { 0 }))
        assertTrue("SliceReader muss seinen Slice geworfen haben", reader.geworfen)
    }

    @Test
    fun `Slice mit abgelaufener Frist beendet die Verbindung statt endlos weiterzulesen`() {
        // Der Reader wirft zunaechst den Slice; die Uhr ist danach ueber der
        // Deadline -> Abbruch statt weiterem Lesen. (Die Frist selbst wird
        // aus dem ERSTEN Uhrwert berechnet, spaetere Aufrufe zaehlen.)
        var aufrufe = 0
        val uhr = { aufrufe++; (aufrufe - 1) * 600L }
        val reader = SliceReader("1234567890\n")
        try {
            readLineLimited(reader, maxChars = 1024, fristMillis = 1000, uhr = uhr)
            fail("Frist-Ueberschreitung muss IOException werfen")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Lese-Frist"))
        }
        assertTrue("Slice muss geworfen worden sein", reader.geworfen)
    }

    @Test
    fun `EOF ohne Zeichen liefert null`() {
        val reader = TropfenReader("", millisJeLesevorgang = 0)
        assertNull(readLineLimited(reader, maxChars = 1024, fristMillis = 1000, uhr = reader.uhr))
    }

    @Test
    fun `EOF mitten in der Zeile liefert die Restzeile`() {
        val reader = TropfenReader("abc", millisJeLesevorgang = 10)
        assertEquals("abc", readLineLimited(reader, maxChars = 1024, fristMillis = 1000, uhr = reader.uhr))
    }

    @Test
    fun `CR wird ignoriert (CRLF-Zeilenenden)`() {
        val reader = TropfenReader("ab\r\n", millisJeLesevorgang = 10)
        assertEquals("ab", readLineLimited(reader, maxChars = 1024, fristMillis = 1000, uhr = reader.uhr))
    }

    @Test
    fun `Zeichenlimit bleibt unberuehrt`() {
        val reader = TropfenReader("123456789", millisJeLesevorgang = 0)
        try {
            readLineLimited(reader, maxChars = 5, fristMillis = 1000, uhr = reader.uhr)
            fail("ueberlange Zeile muss IOException werfen")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("zu lang"))
        }
    }
}
