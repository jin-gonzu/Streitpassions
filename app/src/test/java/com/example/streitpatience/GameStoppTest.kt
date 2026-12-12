package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests für die "Stopp!"-Regel: Ein Spieler muss eine Karte auf den Ass-Stapel
 * legen, sobald das möglich ist. Überieht er das bei Zugwechsel, darf der
 * Gegner "Stopp!" rufen.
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

    @Test
    fun testHasFoundationMove_AceOnHandIsMandatory() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
        assertTrue("Ein offenes Ass muss auf den Ass-Stapel können", game.hasFoundationMove(p))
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
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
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
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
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
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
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
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])

        assertFalse("Der säumige Spieler darf sich nicht selbst stoppen", game.claimStopp(p))
    }

    @Test
    fun testStopp_HintClearsAfterNextMove() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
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
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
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
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])

        game.newGame()
        assertNull("Neues Spiel löscht offene Stopp-Ansprüche", game.stoppClaimableFor)
        assertFalse(game.stoppHint)
    }

    @Test
    fun testStopp_UndoClearsStoppState() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertEquals(p, game.stoppClaimableFor)

        assertTrue(game.undo())
        assertNull("Undo entfernt auch den Stopp-Anspruch", game.stoppClaimableFor)
    }
}
