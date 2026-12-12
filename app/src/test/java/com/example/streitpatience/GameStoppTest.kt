package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests für die "Stopp!"-Regel: Ein Spieler muss eine Karte vom Tableau oder
 * vom Dreizehner-Stapel auf den Ass-Stapel legen, sobald das möglich ist.
 * Überieht er das direkt nach dem Ablegen, darf der Gegner sofort "Stopp!" rufen.
 */
class GameStoppTest {
    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
    }

    /** Räumt alle Stapel, damit die Tests deterministisch sind. */
    private fun clearBoard() {
        for (pile in game.allPiles) pile.cards.clear()
    }

    /** Offenbares Ass auf dem Dreizehner-Stapel von Spieler [p] (darunter eine verdeckte Karte). */
    private fun reserveAce(p: Int) {
        game.reserves[p].cards.add(Card(Suit.KREUZ, 7, p, false))
        game.reserves[p].cards.add(Card(Suit.PIK, 1, p, true))
    }

    @Test
    fun testHasFoundationMove_AceOnHandIsNotMandatory() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
        assertFalse("Hand-Ass ist kein Pflichtzug (nur Tableau und Dreizehner-Stapel)", game.hasFoundationMove(p))
    }

    @Test
    fun testHasFoundationMove_AceOnReserveIsMandatory() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.reserves[p].cards.add(Card(Suit.PIK, 1, p, true))
        assertTrue("Dreizehner-Ass ist ein Pflichtzug", game.hasFoundationMove(p))
    }

    @Test
    fun testHasFoundationMove_NoFittingCard() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertFalse("Fünf passt auf keinen leeren Ass-Stapel", game.hasFoundationMove(p))
    }

    @Test
    fun testHasFoundationMove_DoesNotChangeCurrentPlayer() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.reserves[p].cards.add(Card(Suit.KARO, 1, p, true))
        game.hasFoundationMove(1 - p)
        assertEquals("hasFoundationMove darf currentPlayer nicht verändern", p, game.currentPlayer)
    }

    @Test
    fun testStopp_EndingTurnWithForgottenFoundationMove_IsClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Ass (Pflichtzug) und Fünf auf der Hand; Spieler legt die Fünf auf
        // den eigenen Waste und beendet damit den Zug.
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))

        assertEquals("Übersehener Pflichtzug muss vermerkt werden", p, game.stoppClaimableFor)
        assertEquals(1 - p, game.currentPlayer)
    }

    @Test
    fun testStopp_EndingTurnWithoutFoundationMove_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))

        assertNull("Ohne Pflichtzug gibt es keinen Stopp-Grund", game.stoppClaimableFor)
        assertFalse(game.claimStopp(1 - p))
    }

    @Test
    fun testStopp_ClaimReturnsTurnToCaller() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])

        val caller = 1 - p
        assertTrue("Gegner muss rufen dürfen", game.claimStopp(caller))
        assertEquals("Stopp-Rufer ist direkt am Zug", caller, game.currentPlayer)
        assertTrue("Hinweis muss aktiv sein", game.stoppHint)
        assertNull("Anspruch ist nach dem Ruf verbraucht", game.stoppClaimableFor)
    }

    @Test
    fun testStopp_ClaimUndoesOffendersLastMove() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        val handBefore = game.hands[p].cards.size
        val wasteBefore = game.wastes[p].cards.size

        assertTrue(game.claimStopp(1 - p))
        assertEquals("Handkarte wird zurückgelegt", handBefore + 1, game.hands[p].cards.size)
        assertEquals("Ablage gibt die Karte ab", wasteBefore - 1, game.wastes[p].cards.size)
        assertEquals("Stopp-Rufer ist am Zug", 1 - p, game.currentPlayer)
    }

    @Test
    fun testStopp_OffenderCannotClaimAgainstHimself() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])

        assertFalse("Der säumige Spieler darf sich nicht selbst stoppen", game.claimStopp(p))
    }

    @Test
    fun testStopp_HintClearsAfterNextMove() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])
        game.claimStopp(1 - p)

        // Stopp-Rufer (1-p) macht irgendeinen Zug
        val caller = 1 - p
        game.hands[caller].cards.add(Card(Suit.KREUZ, 9, caller, true))
        assertTrue(game.move(game.hands[caller], game.tableau[0]))
        assertFalse("Hinweis verschwindet nach dem nächsten Zug", game.stoppHint)
    }

    @Test
    fun testStopp_ClaimWindowExpiresAfterNextTurnSwitch() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])

        // Gegner beendet seinen eigenen Zug, ohne etwas übersehen zu haben
        val opp = game.currentPlayer
        game.hands[opp].cards.add(Card(Suit.KREUZ, 9, opp, true))
        assertTrue(game.move(game.hands[opp], game.wastes[opp]))

        assertNull("Alter Anspruch verfällt beim nächsten Zugwechsel", game.stoppClaimableFor)
        assertFalse(game.claimStopp(p))
    }

    @Test
    fun testStopp_TurnPassByTapHand_WithFoundationMove_IsClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Leere Hand und Waste, aber offenes Ass auf dem Dreizehner-Stapel:
        // Zugwechsel über Antippen der Hand muss den Pflichtzug ebenfalls erkennen.
        game.reserves[p].cards.add(Card(Suit.PIK, 1, p, true))
        game.tapHand(game.hands[p])

        assertEquals(p, game.stoppClaimableFor)
        assertEquals(1 - p, game.currentPlayer)
    }

    @Test
    fun testStopp_NewGameClearsStoppState() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])

        game.newGame()
        assertNull("Neues Spiel löscht offene Stopp-Ansprüche", game.stoppClaimableFor)
        assertFalse(game.stoppHint)
        assertNull("Neues Spiel löscht die Stopp-Details", game.lastStopp)
    }

    @Test
    fun testStopp_ClaimStoresStoppInfoForDialog() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p)
        val five = Card(Suit.HERZ, 5, p, true)
        game.hands[p].cards.add(five)
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        assertEquals(p, info.offender)
        assertEquals(1 - p, info.caller)
        // gemachter Fehler: abgelegte Karte von Hand auf die Ablage
        assertEquals(five, info.playedCard)
        assertEquals(PileType.HAND, info.playedFrom?.type)
        assertEquals(PileType.WASTE, info.playedTo?.type)
        // übersehener Pflichtzug: Ass vom Dreizehner-Stapel auf einen Ass-Stapel
        assertEquals(1, info.missedCard?.rank)
        assertEquals(PileType.RESERVE, info.missedFrom?.type)
        assertEquals(PileType.FOUNDATION, info.missedTo?.type)
    }

    @Test
    fun testStopp_ReserveMoveUncoversAce_MissedMoveStillShownInDialog() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Reserve: unten verdecktes Ass, oben Pik 6 (offen)
        game.reserves[p].cards.add(Card(Suit.PIK, 1, p, false))
        game.reserves[p].cards.add(Card(Suit.PIK, 6, p, true))
        // A legt die Pik 6 vom Stapel aufs leere Tableau; dadurch wird das Ass aufgedeckt
        assertTrue(game.move(game.reserves[p], game.tableau[0]))
        assertEquals(p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        // gemachter Fehler: Pik 6 vom Stapel
        assertEquals(6, info.playedCard?.rank)
        assertEquals(PileType.RESERVE, info.playedFrom?.type)
        // übersehener Pflichtzug ist das aufgedeckte Ass – nicht "?"
        assertEquals(1, info.missedCard?.rank)
        assertEquals(PileType.RESERVE, info.missedFrom?.type)
        assertEquals(PileType.FOUNDATION, info.missedTo?.type)
        // Reserve wieder im Zustand vor dem Zug: 6 oben aufgedeckt, Ass darunter verdeckt
        assertEquals(6, game.reserves[p].top?.rank)
        assertTrue(game.reserves[p].top!!.faceUp)
        assertFalse(game.reserves[p].cards[0].faceUp)
    }

    @Test
    fun testStopp_UndoClearsStoppState() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertEquals(p, game.stoppClaimableFor)

        assertTrue(game.undo())
        assertNull("Undo entfernt auch den Stopp-Anspruch", game.stoppClaimableFor)
    }

    @Test
    fun testStopp_HandAceToFoundationEnablingTableauTwo_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // ♦2 im Tableau ist erst spielbar, NACHDEM ♦A auf dem Ass-Stapel liegt.
        // Verdeckte Reserve-Karte, damit das Spiel nach dem Zug nicht gewonnen ist.
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        game.hands[p].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))

        assertTrue(game.move(game.hands[p], game.foundations[0]))

        assertNull("♦2 war vor dem ♦A-Zug nicht spielbar – kein Stopp-Anspruch", game.stoppClaimableFor)
        assertNull(game.stoppClaimableMove)
        assertFalse("Gegner darf nicht stoppen", game.claimStopp(1 - p))
        assertEquals("♦A bleibt auf dem Ass-Stapel liegen", 1, game.foundations[0].top?.rank)
        assertTrue("Hand bleibt leer", game.hands[p].cards.isEmpty())
    }

    @Test
    fun testStopp_ReserveAceToFoundationEnablingTableauTwo_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        game.reserves[p].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))

        assertTrue(game.move(game.reserves[p], game.foundations[0]))

        assertNull("Vom Stapel gelegtes ♦A schaltet ♦2 erst frei – kein Stopp", game.stoppClaimableFor)
        assertFalse(game.claimStopp(1 - p))
        assertEquals(1, game.foundations[0].top?.rank)
    }

    @Test
    fun testStopp_HandAceToFoundation_WithPreExistingReserveAce_IsClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Dreizehner-Ass war schon VOR dem Zug ein Pflichtzug; trotzdem wird
        // die Handkarte ♦A auf einen leeren Ass-Stapel gelegt.
        game.reserves[p].cards.add(Card(Suit.PIK, 1, p, true))
        game.hands[p].cards.add(Card(Suit.KARO, 1, p, true))

        assertTrue(game.move(game.hands[p], game.foundations[0]))

        assertEquals("Übersehenes Dreizehner-Ass bleibt Stopp-Grund", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        assertEquals(PileType.HAND, info.playedFrom?.type)
        assertEquals(PileType.FOUNDATION, info.playedTo?.type)
        assertEquals(1, info.missedCard?.rank)
        assertEquals(PileType.RESERVE, info.missedFrom?.type)
        assertEquals(PileType.FOUNDATION, info.missedTo?.type)
        assertEquals("♦A liegt nach dem Stopp wieder auf der Hand", Suit.KARO, game.hands[p].top?.suit)
    }

    @Test
    fun testStopp_ReserveToFoundation_WithPreExistingTableauMove_IsClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Ass-Stapel 0 trägt bereits ♦A; das Tableau-Deckblatt ♦2 ist dadurch schon
        // VOR dem Zug ein Pflichtzug. Spieler legt stattdessen ♥A vom Stapel
        // auf den leeren Ass-Stapel 1.
        game.foundations[0].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))
        game.reserves[p].cards.add(Card(Suit.KREUZ, 7, p, false))
        game.reserves[p].cards.add(Card(Suit.HERZ, 1, p, true))
        game.hands[p].cards.add(Card(Suit.PIK, 5, p, true))

        assertTrue(game.move(game.reserves[p], game.foundations[1]))

        assertEquals(p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        assertEquals(2, info.missedCard?.rank)
        assertEquals(PileType.TABLEAU, info.missedFrom?.type)
    }
}
