package com.example.streitpatience

import com.example.streitpatience.multiplayer.MultiplayerProtocol
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiplayerProtocolTest {

    // ========== Stapel-IDs ==========

    @Test
    fun `pileId liefert für jeden Stapel eine ID und pileById loest sie auf`() {
        val game = Game()
        for (pile in game.allPiles) {
            val id = MultiplayerProtocol.pileId(game, pile)
            assertTrue("Keine ID für Stapel $pile", id != null)
            assertSame(pile, MultiplayerProtocol.pileById(game, id!!))
        }
    }

    @Test
    fun `pileById liefert eindeutige Stapel fuer alle IDs`() {
        val game = Game()
        val ids = listOf("H0", "H1", "W0", "W1", "R0", "R1") +
            (0..7).map { "T$it" } + (0..7).map { "F$it" }
        val piles = ids.map { MultiplayerProtocol.pileById(game, it) }
        assertEquals(22, piles.size)
        piles.forEach { assertTrue("Unbekannte ID", it != null) }
        assertEquals(piles.size, piles.toSet().size)
    }

    @Test
    fun `pileById akzeptiert keine ungueltigen IDs`() {
        val game = Game()
        assertNull(MultiplayerProtocol.pileById(game, ""))
        assertNull(MultiplayerProtocol.pileById(game, "X1"))
        assertNull(MultiplayerProtocol.pileById(game, "H"))
        assertNull(MultiplayerProtocol.pileById(game, "H9"))
    }

    // ========== Nachrichten ==========

    @Test
    fun `hello Nachricht ueberlebt encode und decode`() {
        val msg = MultiplayerProtocol.hello("Pixel 8")
        val decoded = MultiplayerProtocol.decode(msg.encode())
        assertEquals(MultiplayerProtocol.TYPE_HELLO, decoded.type)
        assertEquals(MultiplayerProtocol.VERSION, decoded.payload.getInt("version"))
        assertEquals("Pixel 8", decoded.payload.getString("name"))
    }

    @Test
    fun `state Nachricht traegt den serialisierten Spielzustand`() {
        val game = Game()
        val json = game.serialize()
        val decoded = MultiplayerProtocol.decode(MultiplayerProtocol.state(json).encode())
        assertEquals(MultiplayerProtocol.TYPE_STATE, decoded.type)
        assertEquals(json, MultiplayerProtocol.gameOf(decoded))
    }

    @Test
    fun `newGame Anfrage vom Gast hat keinen Zustand`() {
        val decoded = MultiplayerProtocol.decode(MultiplayerProtocol.newGameRequest().encode())
        assertEquals(MultiplayerProtocol.TYPE_NEW_GAME, decoded.type)
        assertNull(MultiplayerProtocol.gameOf(decoded))
    }

    @Test
    fun `bye Nachricht round trip`() {
        val decoded = MultiplayerProtocol.decode(MultiplayerProtocol.bye().encode())
        assertEquals(MultiplayerProtocol.TYPE_BYE, decoded.type)
        assertEquals(0, decoded.payload.length())
    }

    // ========== Zustands-Synchronisation ==========

    @Test
    fun `Zustand des Hosts stellt sich beim Gast identisch wieder her`() {
        val host = Game()
        // Host spielt einen Zug, falls einer möglich ist
        outer@ for (from in host.allPiles) {
            for (to in host.allPiles) {
                if (host.canMove(from, to) && host.move(from, to)) break@outer
            }
        }
        val guest = Game()
        val msg = MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
        guest.deserialize(MultiplayerProtocol.gameOf(msg)!!)
        assertEquals("Zustand weicht nach Synchronisation ab", host.serialize(), guest.serialize())
        assertEquals(host.currentPlayer, guest.currentPlayer)
        assertEquals(host.winner, guest.winner)
    }

    @Test
    fun `Mid-turn Stopp-Anspruch bleibt nach Sync auf dem Geraet des Gegners ruefbar`() {
        // Issue #22: Der Stopp-Anspruch entsteht direkt nach dem Ablegen, ohne
        // Zugwechsel. Der Säumige synchronisiert seinen Zustand mitten im
        // eigenen Zug – auf dem Gerät des Gegners muss der Stopp-Ruf genau
        // in diesem Fenster möglich sein (Bedingung des Klopfen-Buttons).
        val host = Game()
        host.newGame()
        for (pile in host.allPiles) pile.cards.clear()
        val offender = host.currentPlayer
        // ♦A auf dem Ass-Stapel macht die Tableau-♦2 schon VOR dem Zug zum
        // Pflichtzug; der Spieler legt stattdessen ♥3 vom Stapel auf ein
        // leeres Tableau-Feld – ein Zug OHNE Zugwechsel.
        host.foundations[0].cards.add(Card(Suit.KARO, 1, offender, true))
        host.tableau[0].cards.add(Card(Suit.KARO, 2, offender, true))
        host.reserves[offender].cards.add(Card(Suit.KREUZ, 9, offender, false))
        host.reserves[offender].cards.add(Card(Suit.HERZ, 3, offender, true))
        assertTrue(host.move(host.reserves[offender], host.tableau[1]))
        assertEquals("Anspruch entsteht mitten im Zug des Säumigen", offender, host.stoppClaimableFor)
        assertEquals("Zug läuft noch", offender, host.currentPlayer)

        // Synchronisation ans Gerät des Gegners (BT-Multiplayer-Pfad)
        val guest = Game()
        val msg = MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
        guest.deserialize(MultiplayerProtocol.gameOf(msg)!!)

        assertEquals("Anspruch überlebt die Synchronisation", offender, guest.stoppClaimableFor)
        assertEquals("Mitten im Zug des Säumigen", offender, guest.currentPlayer)
        // View-Bedingung des Klopfen-Buttons auf dem Gegner-Gerät
        // (BaseGameView: winner == null && stoppClaimableFor != null &&
        //  stoppClaimAllowedFor(localPlayer)) – Issue #22 verlangt, dass sie
        // genau hier erfüllt ist, obwohl der Gegner nicht am Zug ist.
        assertTrue("Stopp-Ruf muss auf dem Gerät des Gegners sofort möglich sein",
            guest.winner == null && guest.stoppClaimAllowedFor(1 - offender))
        assertTrue("claimStopp gelingt dem Gegner-Gerät", guest.claimStopp(1 - offender))
        assertEquals("Nach dem Ruf ist der Rufende am Zug", 1 - offender, guest.currentPlayer)
        assertEquals("Übersehener Pflichtzug (Tableau-♦2) wird im Stopp-Dialog genannt",
            2, guest.lastStopp?.missedCard?.rank)
    }

    @Test
    fun `Neustart durch Host synchronisiert beide Geraete`() {
        val host = Game()
        val guest = Game()
        // Gast hat zuvor einen abweichenden Zustand
        val before = guest.serialize()
        assertTrue(before != host.serialize())
        val msg = MultiplayerProtocol.decode(MultiplayerProtocol.newGame(host.serialize()).encode())
        guest.deserialize(MultiplayerProtocol.gameOf(msg)!!)
        assertEquals(host.serialize(), guest.serialize())
    }

    @Test
    fun `Mehrere Zuege hintereinander bleiben synchron`() {
        // Deterministisch: feste Seeds statt Zufallsblatt – ein zufälliges
        // Spiel mit zufälligen Zügen ist per se flaky (kein Zug möglich,
        // seltene Stopp-Konstellationen). 10 feste Deals decken die Fälle ab.
        var totalMoves = 0
        for (seed in 1..10) {
            val host = Game()
            host.newGame(kotlin.random.Random(seed))
            val guest = Game()
            guest.deserialize(MultiplayerProtocol.gameOf(
                MultiplayerProtocol.decode(MultiplayerProtocol.newGame(host.serialize()).encode())
            )!!)
            var moves = 0
            for (round in 0 until 20) {
                var moved = false
                outer@ for (from in host.allPiles) {
                    for (to in host.allPiles) {
                        if (host.canMove(from, to) && host.move(from, to)) {
                            moved = true
                            break@outer
                        }
                    }
                }
                if (!moved) {
                    // Ausgangsblatt ohne legalen Zug: Hand antippen (deckt auf /
                    // wendet die Ablage / gibt ab) – wie im echten Spiel.
                    host.tapHand(host.hands[host.currentPlayer])
                    if (host.winner != null) break
                    moved = true
                }
                if (!moved) break
                moves++
                guest.deserialize(MultiplayerProtocol.gameOf(
                    MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
                )!!)
                assertEquals("seed=$seed round=$round", host.serialize(), guest.serialize())
            }
            totalMoves += moves
        }
        assertTrue("Kein Zug möglich – Szenario prüfen", totalMoves > 0)
    }

    // ========== Hausregeln im synchronisierten Zustand (Issue #24) ==========

    @Test
    fun `Serialize-Deserialize-Roundtrip mit nicht-Default-GameRules haelt rules fest`() {
        val host = Game()
        host.rules = GameRules(
            stoppRuleEnabled = false,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false,
            wasteCardsPlayable = true,
            autoRevealReserveTop = false
        )
        // Gast startet mit eigenen, davon abweichenden Hausregeln
        val guest = Game()
        guest.rules = GameRules(stoppRuleEnabled = true)

        val msg = MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
        guest.deserialize(MultiplayerProtocol.gameOf(msg)!!)

        assertEquals(host.rules, guest.rules)
        // Beide Geräte serialisieren identisch -> gleiche Regelbasis für die
        // Zug-Validierung auf beiden Geräten
        assertEquals(host.serialize(), guest.serialize())
    }

    @Test
    fun `State-Roundtrip mit wasteCardsPlayable uebernimmt die Hausregel`() {
        // Hausregel (eigene Waste-Karte als Zug-Quelle): Der Gast muss sie
        // aus dem synchronisierten Zustand übernehmen, sonst validieren die
        // Geräte die Züge unterschiedlich (Desync).
        val host = Game()
        host.rules = GameRules(wasteCardsPlayable = true)
        val guest = Game()
        guest.rules = GameRules(wasteCardsPlayable = false)

        guest.deserialize(MultiplayerProtocol.gameOf(
            MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
        )!!)

        assertTrue(guest.rules.wasteCardsPlayable)
        assertEquals(host.rules, guest.rules)
        assertEquals(host.serialize(), guest.serialize())
    }

    @Test
    fun `State-Roundtrip mit autoRevealReserveTop uebernimmt die Hausregel`() {
        // Hausregel (13er-Karte automatisch umdrehen): Der Gast muss sie aus
        // dem synchronisierten Zustand übernehmen, sonst validieren die
        // Geräte die Züge unterschiedlich (Desync).
        val host = Game()
        host.rules = GameRules(autoRevealReserveTop = false)
        val guest = Game()
        guest.rules = GameRules() // Default: Regel an

        guest.deserialize(MultiplayerProtocol.gameOf(
            MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
        )!!)

        assertFalse(guest.rules.autoRevealReserveTop)
        assertEquals(host.rules, guest.rules)
        assertEquals(host.serialize(), guest.serialize())
    }

    @Test
    fun `Protokoll-Version deckt den aktuellen synchronisierten Spielzustand ab`() {
        // Version 7 enthält den offenen Raum mit Rejoin (peer_left/peer_joined,
        // Slot-Vergabe in joined, Raum-Host-Rolle entkoppelt vom Spieler-Index);
        // das Regel-Format bleibt davon unabhängig bei Version 4.
        assertEquals(7, MultiplayerProtocol.VERSION)
        assertEquals(4, GameRules.RULES_JSON_VERSION)
    }

    @Test
    fun `Stopp-Nachricht Roundtrip`() {
        val msg = MultiplayerProtocol.decode(MultiplayerProtocol.stopp(1).encode())
        assertEquals(MultiplayerProtocol.TYPE_STOPP, msg.type)
        assertEquals(1, MultiplayerProtocol.stoppCallerOf(msg))
        // Ohne caller-Angabe (andere Nachrichtentypen) -> null
        assertNull(MultiplayerProtocol.stoppCallerOf(MultiplayerProtocol.decode(MultiplayerProtocol.bye().encode())))
    }

    @Test
    fun `Serialisierung ohne rules-Feld faellt auf Default-GameRules zurueck`() {
        // Altes Format (App-Versionen vor Issue #24): serialize() ohne
        // rules-Objekt. Der Empfänger muss die Standardregeln übernehmen,
        // statt seine eigenen Hausregeln beizubehalten.
        val game = Game()
        val root = JSONObject(game.serialize())
        assertTrue("Voraussetzung: rules ist Teil der Serialisierung", root.has("rules"))
        root.remove("rules")

        game.rules = GameRules(
            stoppRuleEnabled = false,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false
        )
        game.deserialize(root.toString())

        assertEquals(GameRules(), game.rules)
    }

    @Test
    fun `Stopp-Ruf auf dem Geraet des Gegners synchronisiert zurueck zum Host`() {
        // QA-Lücke: Nach claimStopp() auf dem Guest muss der Host-Zustand
        // (currentPlayer = Rufer, stoppHint, entfernter Historie-Eintrag,
        // gespielte Karte zurück auf der Hand des Säumigen) korrekt syncen.
        val host = Game()
        host.newGame()
        for (pile in host.allPiles) pile.cards.clear()

        val offender = host.currentPlayer
        // ♦A auf Ass-Stapel macht Tableau-♦2 zum Pflichtzug; Säumiger legt
        // stattdessen ♥3 vom Stapel aufs Tableau (mid-turn, kein Zugwechsel).
        host.foundations[0].cards.add(Card(Suit.KARO, 1, offender, true))
        host.tableau[0].cards.add(Card(Suit.KARO, 2, offender, true))
        host.reserves[offender].cards.add(Card(Suit.KREUZ, 9, offender, false))
        host.reserves[offender].cards.add(Card(Suit.HERZ, 3, offender, true))
        assertTrue(host.move(host.reserves[offender], host.tableau[1]))
        assertEquals(offender, host.stoppClaimableFor)

        // Sync zum Guest, dort klopft der Gegner.
        val guest = Game()
        guest.deserialize(MultiplayerProtocol.gameOf(
            MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
        )!!)
        val caller = 1 - offender
        assertTrue(guest.claimStopp(caller))
        assertEquals(caller, guest.currentPlayer)
        assertTrue(guest.stoppHint)

        // Guest-Zustand zurück zum Host synchronisieren.
        host.deserialize(MultiplayerProtocol.gameOf(
            MultiplayerProtocol.decode(MultiplayerProtocol.state(guest.serialize()).encode())
        )!!)
        assertEquals("Host sieht den Rufer am Zug", caller, host.currentPlayer)
        assertTrue("stoppHint ist synchronisiert", host.stoppHint)
        assertNull("Anspruch ist auf beiden Geräten verbraucht", host.stoppClaimableFor)
        assertEquals("Säumiger abgeleitete Offender stimmt", offender, host.stoppOffender)
        // Hinweis: deserialize() leert die moveHistory – claimStopp() auf dem
        // Guest kann den säumigen Zug daher NICHT rückgängig machen (Karte
        // zurücklegen). Das ist das bekannte MP-Verhalten: Nach jedem Sync ist
        // Rückgängig nicht möglich. Die ♥3 bleibt auf Tableau[1] liegen.
        assertEquals("Karte bleibt wegen geleerter Historie auf dem Tableau",
            Suit.HERZ, host.tableau[1].top?.suit)
        assertEquals(3, host.tableau[1].top?.rank)
        // Beide Geräte serialisieren identisch.
        assertEquals(host.serialize(), guest.serialize())
    }
}
