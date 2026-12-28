package com.example.streitpatience.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Deterministische Tests der SocketPeer-Outbound-Queue (S3-Review): asynchrones
 * Schreiben außerhalb des Locks, Trennung bei voller Zeilen- und Byte-Queue
 * (Slow-Writer), No-Op nach close, Schreibfehler-Behandlung, Byte-Verbuchung
 * beim Drain und sauberes Beenden der Writer-Threads (kein Thread-Leak).
 * Kein Lasttest: kleine Queues und gebundene Wartezeiten.
 */
class SocketPeerTest {

    /** Loopback-Socket-Paar: Server-Seite (Peer) + Client-Seite (Gegenpart). */
    private class Paar(val server: Socket, val client: Socket, val lauscher: ServerSocket)

    /**
     * Optionale kleine Puffer erzwingen, dass ein write() rasch blockiert:
     * Ohne sie fassen die Loopback-Puffer unter Linux ganze Megabyte-Zeilen,
     * und Tests, die auf einen blockierten Writer angewiesen sind (volle
     * Queue -> fehlschlagender POISON-Offer), waeren nicht deterministisch.
     */
    private fun paar(sendePufferBytes: Int = 0, empfangsPufferBytes: Int = 0): Paar {
        val lauscher = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        val client = Socket()
        // Empfangspuffer VOR dem Connect setzen, damit das Fenster von
        // Anfang an klein bleibt.
        if (empfangsPufferBytes > 0) client.receiveBufferSize = empfangsPufferBytes
        client.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), lauscher.localPort))
        val server = lauscher.accept()
        if (sendePufferBytes > 0) server.sendBufferSize = sendePufferBytes
        return Paar(server, client, lauscher)
    }

    private fun schliessen(vararg sockets: AutoCloseable) {
        for (s in sockets) runCatching { s.close() }
    }

    /** Wartet bis [bedingung] wahr ist (max. 5 s, Poll-Intervall 10 ms). */
    private fun wartetBis(bedingung: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            if (bedingung()) return true
            Thread.sleep(10)
        }
        return bedingung()
    }

    @Test
    fun `Zeilen werden asynchron geschrieben und close beendet den Writer sauber`() {
        val p = paar()
        val basisW = SocketPeer.liveWriters.get()
        val basisC = SocketPeer.liveClosers.get()
        try {
            val peer = SocketPeer(p.server, "X", queueKapazitaet = 8)
            peer.sendLine("eins")
            peer.sendLine("zwei")
            peer.sendLine("drei")
            val reader = BufferedReader(InputStreamReader(p.client.getInputStream(), StandardCharsets.UTF_8))
            // FIFO: Die Zeilen kommen in Sendereihenfolge an
            assertEquals("eins", reader.readLine())
            assertEquals("zwei", reader.readLine())
            assertEquals("drei", reader.readLine())
            // Byte-Verbuchung: Nach dem Drain ist die Queue leer (Cleanup)
            assertTrue("Bytes muessen nach Drain auf 0 sein", wartetBis { peer.wartendeBytes() == 0 })
            peer.close()
            // Writer-Thread muss ohne Leak enden (kein weiterer Output mehr)
            assertTrue("Writer-/Closer-Thread leakt", wartetBis { SocketPeer.liveWriters.get() == basisW && SocketPeer.liveClosers.get() == basisC })
            assertNull(reader.readLine()) // EOF nach close
        } finally {
            schliessen(p.server, p.client, p.lauscher)
        }
    }

    @Test
    fun `volle Zeilen-Queue trennt den Peer statt unbounded Memory zu stapeln`() {
        // Kleine Puffer: Writer bleibt im write() stecken, damit die Queue
        // tatsaechlich voll laeuft (siehe paar()).
        val p = paar(sendePufferBytes = 4096, empfangsPufferBytes = 4096)
        val basisW = SocketPeer.liveWriters.get()
        val basisC = SocketPeer.liveClosers.get()
        try {
            // Client liest NIE ab -> Writer-Thread bleibt im write() stecken,
            // sobald die OS-Puffer voll sind; die kleine Queue laeuft danach
            // voll und der Peer wird getrennt. Byte-Limit bewusst hoch, damit
            // hier das ZEILEN-Limit zuschlaegt (das Byte-Limit testet der
            // eigene Test unten).
            val peer = SocketPeer(p.server, "X", queueKapazitaet = 4, maxQueuedBytes = 16 * 1024 * 1024)
            val gross = "x".repeat(256 * 1024)
            repeat(64) { peer.sendLine(gross) }
            assertTrue("Peer muss bei voller Zeilen-Queue getrennt werden", wartetBis { p.server.isClosed })
            // Und auch hier: kein Writer-Leak
            assertTrue("Writer-/Closer-Thread leakt", wartetBis { SocketPeer.liveWriters.get() == basisW && SocketPeer.liveClosers.get() == basisC })
        } finally {
            schliessen(p.server, p.client, p.lauscher)
        }
    }

    @Test
    fun `Byte-Limit trennt sofort bei einer einzeln zu grossen Zeile`() {
        val p = paar()
        val basisW = SocketPeer.liveWriters.get()
        val basisC = SocketPeer.liveClosers.get()
        try {
            // 151 Bytes Zeile gegen 100 Bytes Limit: Schon der erste Enqueue
            // ueberschreitet das Byte-Limit -> trennen wird SOFORT und
            // deterministisch entschieden (unabhaengig vom Writer); das
            // socket.close() selbst laeuft asynchron im Closer-Thread und
            // wird per gebundener Bedingung abgewartet.
            val peer = SocketPeer(p.server, "X", queueKapazitaet = 8, maxQueuedBytes = 100)
            peer.sendLine("y".repeat(150))
            assertTrue("Peer muss bei ueberschrittenem Byte-Limit getrennt werden", wartetBis { p.server.isClosed })
            assertTrue("Writer-/Closer-Thread leakt", wartetBis { SocketPeer.liveWriters.get() == basisW && SocketPeer.liveClosers.get() == basisC })
        } finally {
            schliessen(p.server, p.client, p.lauscher)
        }
    }

    @Test
    fun `volle Byte-Queue stapelt nur bis zum Limit und trennt dann`() {
        // Kleine Puffer: Writer bleibt im write() stecken, damit die Bytes
        // tatsaechlich aufstauen (siehe paar()).
        val p = paar(sendePufferBytes = 4096, empfangsPufferBytes = 4096)
        val basisW = SocketPeer.liveWriters.get()
        val basisC = SocketPeer.liveClosers.get()
        try {
            // Client liest nie ab; der Writer steckt nach dem Auffuellen der
            // OS-Puffer im write() fest. Das Byte-Limit (200 Ki) ist bewusst kleiner als
            // queueKapazitaet x Zeilengroesse (64 x 64 Ki): Die Trennung muss
            // vom BYTE-Limit kommen, nicht vom Zeilen-Limit.
            val peer = SocketPeer(p.server, "X", queueKapazitaet = 64, maxQueuedBytes = 200 * 1024)
            val gross = "z".repeat(64 * 1024)
            repeat(32) { peer.sendLine(gross) } // 2 MiB gesamt >> 200 Ki Limit
            assertTrue("Peer muss bei voller Byte-Queue getrennt werden", wartetBis { p.server.isClosed })
            assertTrue("Writer-/Closer-Thread leakt", wartetBis { SocketPeer.liveWriters.get() == basisW && SocketPeer.liveClosers.get() == basisC })
        } finally {
            schliessen(p.server, p.client, p.lauscher)
        }
    }

    @Test
    fun `sendLine nach close ist ein No-Op und wirft nie`() {
        val p = paar()
        val basisW = SocketPeer.liveWriters.get()
        val basisC = SocketPeer.liveClosers.get()
        try {
            val peer = SocketPeer(p.server, "X", queueKapazitaet = 2)
            peer.sendLine("a")
            peer.close()
            peer.sendLine("b") // darf nicht werfen und darf nicht mehr ankommen
            val reader = BufferedReader(InputStreamReader(p.client.getInputStream(), StandardCharsets.UTF_8))
            assertEquals("a", reader.readLine()) // vor dem Giftpfeil geschrieben (FIFO)
            assertTrue("Writer-/Closer-Thread leakt", wartetBis { SocketPeer.liveWriters.get() == basisW && SocketPeer.liveClosers.get() == basisC })
            assertNull("nach close darf keine Zeile mehr ankommen", reader.readLine())
        } finally {
            schliessen(p.server, p.client, p.lauscher)
        }
    }

    @Test
    fun `Writer terminiert auch, wenn der POISON-Offer bei voller Queue fehlschlaegt`() {
        // Kleine Socket-Puffer, damit der Writer nach Zeile 1 im write()
        // stecken bleibt (siehe paar()).
        val p = paar(sendePufferBytes = 4096, empfangsPufferBytes = 4096)
        val basisW = SocketPeer.liveWriters.get()
        val basisC = SocketPeer.liveClosers.get()
        try {
            // Reproduktion des Review-Falls: Queue EXAKT gefuellt, waehrend der
            // Writer noch im write() steckt (Client liest zunaechst nicht) ->
            // queue.offer(POISON) in close() schlaegt fehl. Danach liest der
            // Client weiter: Der Writer leert die Queue und muss OHNE
            // Giftpfeil terminieren (poll-Slice + geschlossen statt take()).
            val peer = SocketPeer(p.server, "X", queueKapazitaet = 2, maxQueuedBytes = 8 * 1024 * 1024)
            val gross = "x".repeat(1024 * 1024)
            peer.sendLine(gross) // Writer uebernimmt Zeile 1 und bleibt im write() stecken
            assertTrue("Zeile 1 muss vom Writer uebernommen sein", wartetBis { peer.wartendeBytes() == 0 })
            peer.sendLine(gross) // Queue: Zeile 2
            peer.sendLine(gross) // Queue: Zeile 3 -> EXAKT voll, offer(POISON) schlaegt fehl
            assertEquals(2 * (gross.length + 1), peer.wartendeBytes())

            // close (Drain-Pfad) aus einem anderen Thread: Der Giftpfeil
            // passt nicht in die volle Queue.
            val closer = Thread { peer.close() }
            closer.isDaemon = true
            closer.start()

            // Client liest JETZT weiter: Writer schreibt Zeile 1 zu Ende,
            // leert die Queue vollstaendig und kehrt dann ohne POISON
            // zurueck (max. ein poll-Slice nach geschlossen=true).
            val gelesen = java.util.concurrent.atomic.AtomicLong(0)
            val leser = Thread {
                val buf = ByteArray(64 * 1024)
                val inStream = p.client.getInputStream()
                try {
                    while (true) {
                        val n = inStream.read(buf)
                        if (n < 0) break
                        gelesen.addAndGet(n.toLong())
                    }
                } catch (e: IOException) {
                    // EOF/RST nach socket.close() - erwartbar
                }
            }
            leser.isDaemon = true
            leser.start()

            closer.join(5000)
            leser.join(5000)
            assertFalse(closer.isAlive)
            assertFalse(leser.isAlive)
            assertTrue("Socket muss nach close geschlossen sein", p.server.isClosed)
            // Writer UND Closer muessen ohne POISON binnen gebundener Zeit
            // auf ihre Basis zurueckgehen (mit take() wuerde der Writer
            // fuer immer parken: Thread-Leak).
            assertTrue(
                "Writer-/Closer-Thread leakt trotz fehlgeschlagenem POISON-Offer",
                wartetBis { SocketPeer.liveWriters.get() == basisW && SocketPeer.liveClosers.get() == basisC }
            )
            assertTrue("Queue muss leer abgebaut sein", peer.wartendeBytes() == 0)
            assertTrue("Client muss Daten empfangen haben", gelesen.get() > 0)
        } finally {
            schliessen(p.server, p.client, p.lauscher)
        }
    }

    @Test
    fun `Schreibfehler (totes Gegenpart) trennt den Peer`() {
        val p = paar()
        val basisW = SocketPeer.liveWriters.get()
        val basisC = SocketPeer.liveClosers.get()
        try {
            p.client.close() // Gegenpart weg -> write scheitert spaetestens beim naechsten Versuch
            val peer = SocketPeer(p.server, "X", queueKapazitaet = 8)
            repeat(16) { peer.sendLine("zeile") }
            assertTrue("Peer muss bei Schreibfehler getrennt werden", wartetBis { p.server.isClosed })
            assertTrue("Writer-/Closer-Thread leakt", wartetBis { SocketPeer.liveWriters.get() == basisW && SocketPeer.liveClosers.get() == basisC })
        } finally {
            schliessen(p.server, p.lauscher)
        }
    }
}
