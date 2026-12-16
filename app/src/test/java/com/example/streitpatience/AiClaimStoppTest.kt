package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests für den KI-Klopfen-Pfad (GameView.kickAi/aiStep):
 *
 *   if (game.vsAi && game.winner == null && game.stoppClaimableFor == 0 && game.claimStopp(1)) { ... }
 *
 * Die View-Bedingung wird hier als [aiWouldKlopfen] gespiegelt und gegen alle
 * Fehlertypen des menschlichen Spielers (Spieler 0) geprüft: Die KI muss in
 * jedem Pflichtzug-Verstoß klopfen und den Zustand konsistent zurücksetzen –
 * und darf nicht klopfen, wenn kein Fehler vorliegt.
 */
class AiClaimStoppTest {

    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        // FREE: Mit MUST_PLAY waere das Ablegen bei leerem Tableau (Freistelle)
        // gesperrt (mustPlayHandCard) – die KI-Klopfen-Matrix testet hier FREE;
        // MUST_PLAY-Szenarien sind in GameStoppTest abgedeckt.
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = true,
            wasteCardsPlayable = true,
            autoRevealReserveTop = true
        )
        game.vsAi = true
        for (pile in game.allPiles) pile.cards.clear()
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 0 // Mensch ist am Zug
    }

    /** Spiegelt exakt die kickAi/aiStep-Bedingung aus GameView. */
    private fun aiWouldKlopfen(g: Game): Boolean =
        g.vsAi && g.winner == null && g.stoppClaimableFor == 0 && g.claimStopp(1)

    private fun card(suit: Suit, rank: Int, owner: Int = 0, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    /** Prüft den konsistenten Zustand nach erfolgreichem KI-Klopfen. */
    private fun assertAiClaimedCorrectly() {
        assertEquals("KI (Spieler 1) ist nach dem Klopfen am Zug", 1, game.currentPlayer)
        assertTrue("stoppHint aktiv", game.stoppHint)
        assertNull("Anspruch verbraucht", game.stoppClaimableFor)
        val info = game.lastStopp!!
        assertEquals(0, info.offender)
        assertEquals(1, info.caller)
    }

    // ========== KI klopft bei jedem Fehlertyp des Menschen ==========

    @Test
    fun testAiClaims_WhenHumanDiscardsWithOpenTableauP1() {
        game.tableau[0].cards.add(card(Suit.PIK, 1))               // P1: Ass auf leeren Ass-Stapel
        game.hands[0].cards.add(card(Suit.HERZ, 5))
        assertTrue(game.move(game.hands[0], game.wastes[0]))       // Ablegen = Zugende
        assertEquals(0, game.stoppClaimableFor)
        assertTrue("KI klopft beim Ablegen mit offenem P1", aiWouldKlopfen(game))
        assertAiClaimedCorrectly()
        assertEquals("Abgelegte Karte zurück auf der Hand", Suit.HERZ, game.hands[0].top?.suit)
        assertTrue(game.wastes[0].cards.isEmpty())
        assertEquals(PileType.TABLEAU, game.lastStopp?.missedFrom?.type)
    }

    @Test
    fun testAiClaims_WhenHumanDiscardsWithOpenReserveP2() {
        game.reserves[0].cards.add(card(Suit.KREUZ, 7, 0, false))
        game.reserves[0].cards.add(card(Suit.PIK, 1))               // P2: Reserve-Ass
        game.hands[0].cards.add(card(Suit.HERZ, 5))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertTrue(aiWouldKlopfen(game))
        assertAiClaimedCorrectly()
        assertEquals(PileType.RESERVE, game.lastStopp?.missedFrom?.type)
    }

    @Test
    fun testAiClaims_WhenHumanDiscardsWithOpenWasteP2() {
        game.wastes[0].cards.add(card(Suit.KARO, 1))                // P2: Waste-Ass (Hausregel an)
        game.hands[0].cards.add(card(Suit.HERZ, 5))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertTrue(aiWouldKlopfen(game))
        assertAiClaimedCorrectly()
        assertEquals(PileType.WASTE, game.lastStopp?.missedFrom?.type)
    }

    @Test
    fun testAiClaims_MidTurnMoveWithOpenP1() {
        game.foundations[0].cards.add(card(Suit.KARO, 1))          // ♦A -> Tableau-♦2 ist P1
        game.tableau[0].cards.add(card(Suit.KARO, 2))
        game.hands[0].cards.add(card(Suit.HERZ, 9))
        game.reserves[0].cards.add(card(Suit.KREUZ, 8, 0, false))   // verhindert Soforstsieg
        assertTrue(game.move(game.hands[0], game.tableau[1]))      // Mid-turn, kein Zugende
        assertEquals(0, game.currentPlayer)
        assertEquals(0, game.stoppClaimableFor)
        assertTrue("KI klopft mitten im Zug des Menschen", aiWouldKlopfen(game))
        assertAiClaimedCorrectly()
        assertEquals("♥9 zurück auf der Hand", Suit.HERZ, game.hands[0].top?.suit)
        assertTrue(game.tableau[1].cards.isEmpty())
    }

    @Test
    fun testAiClaims_RevealWithOpenP1() {
        game.tableau[0].cards.add(card(Suit.PIK, 1))               // P1
        game.hands[0].cards.add(card(Suit.HERZ, 9, 0, false))
        game.tapHand(game.hands[0])                                 // Reveal trotz P1
        assertTrue(game.hands[0].top!!.faceUp)
        assertEquals(0, game.stoppClaimableFor)
        assertTrue("KI klopft nach Reveal trotz P1", aiWouldKlopfen(game))
        assertAiClaimedCorrectly()
        assertFalse("Aufgedeckte Karte wieder zugedeckt", game.hands[0].top!!.faceUp)
    }

    @Test
    fun testAiClaims_WasteFlipWithOpenP1() {
        game.tableau[0].cards.add(card(Suit.PIK, 1))               // P1
        game.wastes[0].cards.add(card(Suit.KARO, 7))
        game.wastes[0].cards.add(card(Suit.HERZ, 9))
        game.tapHand(game.hands[0])                                 // Hand leer -> Ablage wenden
        assertEquals(0, game.stoppClaimableFor)
        assertTrue("KI klopft nach Ablage-Wenden trotz P1", aiWouldKlopfen(game))
        assertAiClaimedCorrectly()
        assertTrue("Hand nach Stopp leer", game.hands[0].cards.isEmpty())
        assertEquals(2, game.wastes[0].cards.size)
        assertTrue("Ablage-Karten wieder offen", game.wastes[0].cards.all { it.faceUp })
        assertEquals(Suit.HERZ, game.wastes[0].top?.suit)
    }

    @Test
    fun testAiClaims_PassWithOpenP1() {
        game.tableau[0].cards.add(card(Suit.PIK, 1))               // P1
        game.tapHand(game.hands[0])                                 // Hand+Waste leer -> Pass
        assertEquals(1, game.currentPlayer)                        // Zug gewechselt
        assertEquals(0, game.stoppClaimableFor)
        // Nach dem Pass ist der Mensch nicht mehr am Zug, aber der Anspruch
        // besteht weiter – kickAi prüft stoppClaimableFor == 0 unabhängig vom Zug.
        assertTrue("KI klopft nach Pass mit offenem P1", aiWouldKlopfen(game))
        assertEquals(1, game.currentPlayer)
        assertTrue(game.stoppHint)
    }

    @Test
    fun testAiClaims_SequenceMoveWithOpenP1() {
        game.foundations[0].cards.add(card(Suit.KARO, 1))
        game.tableau[0].cards.add(card(Suit.KARO, 2))              // P1
        game.tableau[1].cards.add(card(Suit.PIK, 4))
        game.tableau[1].cards.add(card(Suit.HERZ, 3))              // Folge ab Index 0
        game.reserves[0].cards.add(card(Suit.KREUZ, 8, 0, false))   // verhindert Soforstsieg
        assertTrue(game.moveSequence(game.tableau[1], 0, game.tableau[2]))
        assertEquals(0, game.stoppClaimableFor)
        assertTrue("KI klopft nach Folgen-Zug mit offenem P1", aiWouldKlopfen(game))
        assertAiClaimedCorrectly()
        assertEquals("Folge zurück auf Tableau[1]", 2, game.tableau[1].cards.size)
        assertTrue(game.tableau[2].cards.isEmpty())
    }

    // ========== KI klopft NICHT ohne Fehler ==========

    @Test
    fun testAiDoesNotClaim_RevealWithoutFoundationMove() {
        game.hands[0].cards.add(card(Suit.HERZ, 9, 0, false))
        game.tapHand(game.hands[0])
        assertNull(game.stoppClaimableFor)
        assertFalse("Kein Pflichtzug -> KI klopft nicht", aiWouldKlopfen(game))
        assertEquals(0, game.currentPlayer)
        assertTrue(game.hands[0].top!!.faceUp) // Reveal bleibt bestehen
    }

    @Test
    fun testAiDoesNotClaim_NormalMoveWithoutFoundationMove() {
        game.hands[0].cards.add(card(Suit.HERZ, 9))
        assertTrue(game.move(game.hands[0], game.tableau[0]))
        assertNull(game.stoppClaimableFor)
        assertFalse(aiWouldKlopfen(game))
        assertEquals(0, game.currentPlayer)
    }

    @Test
    fun testAiDoesNotClaim_DiscardWithoutFoundationMove() {
        game.hands[0].cards.add(card(Suit.HERZ, 9))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertNull(game.stoppClaimableFor)
        assertFalse(aiWouldKlopfen(game))
    }

    @Test
    fun testAiDoesNotClaim_WasteFlipWhenRuleDisabled() {
        game.rules = GameRules(wasteCardsPlayable = false)
        game.wastes[0].cards.add(card(Suit.KARO, 1)) // ohne Hausregel keine Quelle -> kein P2
        game.tapHand(game.hands[0]) // wenden
        assertNull(game.stoppClaimableFor)
        assertFalse(aiWouldKlopfen(game))
    }

    @Test
    fun testAiDoesNotClaim_WhenGameOver() {
        game.tableau[0].cards.add(card(Suit.PIK, 1))
        game.hands[0].cards.add(card(Suit.HERZ, 5))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(0, game.stoppClaimableFor)
        game.isDraw = true // Unentschieden
        assertFalse("Nach Spielende klopft die KI nicht mehr", aiWouldKlopfen(game))
        assertEquals(0, game.stoppClaimableFor) // Anspruch bleibt bestehen, ist aber nicht einlösbar
    }

    @Test
    fun testAiDoesNotClaimTwice() {
        game.tableau[0].cards.add(card(Suit.PIK, 1))
        game.hands[0].cards.add(card(Suit.HERZ, 5))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertTrue(aiWouldKlopfen(game))
        assertNull(game.stoppClaimableFor)
        assertFalse("Zweites Klopfen schlägt fehl (Anspruch verbraucht)", aiWouldKlopfen(game))
        assertEquals(1, game.currentPlayer)
    }

    // ========== Hin- und Her-Klopfen: KI klopft, wird selbst säumig, Mensch klopft zurück ==========

    @Test
    fun testHumanCanClaimBack_AfterAiClaimedAndAiIsSaeumig() {
        // Mensch säumt -> KI klopft
        game.tableau[0].cards.add(card(Suit.PIK, 1))
        game.hands[0].cards.add(card(Suit.HERZ, 5))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertTrue(aiWouldKlopfen(game))
        assertEquals(1, game.currentPlayer)
        // Jetzt ist die KI (Spieler 1) am Zug und säumt selbst:
        // P1 für Spieler 1: Ass im Tableau[1] (offene Karte, owner egal im Tableau)
        game.tableau[1].cards.add(card(Suit.KARO, 1, 1))
        game.hands[1].cards.add(card(Suit.PIK, 9, 1))
        assertTrue(game.move(game.hands[1], game.wastes[1])) // KI legt ab statt ♦A zu spielen
        assertEquals(1, game.stoppClaimableFor)
        assertTrue("Mensch (Spieler 0) klopft zurück", game.claimStopp(0))
        assertEquals(0, game.currentPlayer)
        assertEquals(1, game.lastStopp?.offender)
        assertEquals(0, game.lastStopp?.caller)
        assertEquals(PileType.TABLEAU, game.lastStopp?.missedFrom?.type)
    }
}
