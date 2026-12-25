package com.example.streitpatience.multiplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regressionstest für den Sitzungsguard ([MultiplayerSessionGuard]),
 * an den [MultiplayerManager] alle Sitzungs-Callbacks delegiert:
 * Callbacks einer alten Verbindung dürfen eine neuere Sitzung weder
 * schließen noch deren State verändern.
 *
 * Der Test treibt den Guard mit Fake-Verbindungen deterministisch durch
 * das konkrete Angriffsszenario (alte Verbindung A erhält error/disconnect
 * nach Start von Sitzung B; B bleibt verbunden/unverändert) – ohne
 * Android-Kontext, ohne echte Sockets, ohne neue Libraries.
 *
 * Warum nicht direkt gegen [MultiplayerManager]: In JVM-Unit-Tests sind
 * dessen Android-Abhängigkeiten nicht sinnvoll verfügbar (Context/
 * getString, Handler-Main-Poster der TcpGameConnection, fest verdrahtete
 * Erzeugung echter Sockets/Threads in connectOnline). Deshalb ist die
 * Guard-Logik in eine eigene Android-freie Klasse ausgelagert; der Manager
 * bezieht seine aktuelle Verbindung ausschließlich von hier, sodass die
 * hier geprüften Invarianten (B bleibt aktuell, B wird nie geschlossen)
 * genau die Voraussetzungen sind, unter denen der UI-State von B
 * unverändert bleibt.
 */
class MultiplayerSessionGuardTest {

    /** Fake-Verbindung, die close()-Aufrufe mitzählt. */
    private class FakeConnection : GameConnection {
        var closeCount = 0
            private set
        override val isConnected: Boolean get() = closeCount == 0
        override fun send(message: MultiplayerProtocol.Message): Boolean = isConnected
        override fun close() {
            closeCount++
        }
    }

    @Test
    fun `spaeter error und disconnect von alter Sitzung A treffen neue Sitzung B nicht`() {
        val guard = MultiplayerSessionGuard()
        val a = FakeConnection()
        val b = FakeConnection()

        // Sitzung A läuft; der Server lehnt den Beitritt per error ab.
        guard.begin(a)
        assertTrue("A ist aktuell – Fehler darf angezeigt werden", guard.lobbyError(a))
        assertEquals("Eigene Verbindung wird vor dem Nullen geschlossen", 1, a.closeCount)
        assertNull(guard.current)

        // Der Nutzer startet danach Sitzung B.
        guard.begin(b)
        assertTrue(guard.isCurrent(b))
        assertFalse(guard.isCurrent(a))

        // Der bösartige Server A hielt das Socket offen und trennt jetzt
        // spät: Das späte onDisconnected von A darf B weder schließen
        // noch als aktuelle Sitzung ablösen.
        assertFalse("Später Disconnect von A wird verworfen", guard.disconnected(a))
        assertSame("B bleibt die aktuelle Sitzung", b, guard.current)
        assertEquals("B darf nicht geschlossen werden", 0, b.closeCount)

        // Auch ein spätes error von A wird verworfen (A wird dabei nur
        // selbst geschlossen, B bleibt unangetastet).
        assertFalse("Später Lobby-Fehler von A wird verworfen", guard.lobbyError(a))
        assertSame(b, guard.current)
        assertEquals(0, b.closeCount)

        // Und auch joined/message/peer-Callbacks von A werden nicht admitted.
        assertFalse(guard.isCurrent(a))
        assertTrue(guard.isCurrent(b))
    }

    @Test
    fun `disconnect der aktuellen Sitzung wird weiterhin normal behandelt`() {
        val guard = MultiplayerSessionGuard()
        val a = FakeConnection()
        guard.begin(a)

        assertTrue(guard.disconnected(a))
        assertNull(guard.current)
        // Doppeltes/spätes onDisconnected derselben Verbindung wird ignoriert.
        assertFalse(guard.disconnected(a))
    }

    @Test
    fun `stop beendet nur die aktuelle Sitzung und spaete Callbacks danach sind wirkungslos`() {
        val guard = MultiplayerSessionGuard()
        val a = FakeConnection()
        val b = FakeConnection()
        guard.begin(a)
        assertSame(a, guard.end())
        assertNull(guard.current)

        guard.begin(b)
        assertSame(b, guard.end())
        assertNull(guard.current)

        // Späte Callbacks der beendeten Verbindungen lösen nichts mehr aus.
        assertFalse(guard.disconnected(a))
        assertFalse(guard.disconnected(b))
        assertFalse(guard.lobbyError(b))
        assertNull(guard.current)
    }

    @Test
    fun `null-Verbindung und fremde Verbindungen werden nie admitted`() {
        val guard = MultiplayerSessionGuard()
        val a = FakeConnection()
        guard.begin(a)

        assertFalse(guard.isCurrent(null))
        assertFalse(guard.disconnected(null))
        assertFalse(guard.lobbyError(null))
        assertFalse(guard.isCurrent(FakeConnection()))
        assertFalse(guard.disconnected(FakeConnection()))
        assertSame(a, guard.current)
        assertEquals(0, a.closeCount)
    }
}
