package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests für [Game.isFoundationComplete] – die Grundlage der UI-Markierung
 * vollendeter Ass-Stapel (umgedreht mit Kartenrücken).
 */
class FoundationCompleteTest {
    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
    }

    private fun fillFoundation(pile: Pile, count: Int, owner: Int = 0) {
        pile.cards.clear()
        for (rank in 1..count) {
            pile.cards.add(Card(Suit.HERZ, rank, owner, faceUp = true))
        }
    }

    @Test
    fun emptyFoundationIsNotComplete() {
        assertFalse(game.isFoundationComplete(game.foundations[0]))
    }

    @Test
    fun foundationWithTwelveCardsIsNotComplete() {
        fillFoundation(game.foundations[0], 12)
        assertFalse(game.isFoundationComplete(game.foundations[0]))
    }

    @Test
    fun foundationWithThirteenCardsIsComplete() {
        fillFoundation(game.foundations[0], 13)
        assertTrue(game.isFoundationComplete(game.foundations[0]))
    }

    @Test
    fun reserveWithThirteenCardsIsNotComplete() {
        // Der Dreizehner-Stapel hat ebenfalls 13 Karten – die Typ-Prüfung
        // muss ihn von vollendeten Ass-Stapeln unterscheiden.
        game.newGame(1L)
        assertEquals(13, game.reserves[0].cards.size)
        assertFalse(game.isFoundationComplete(game.reserves[0]))
    }

    @Test
    fun tableauWithThirteenCardsIsNotComplete() {
        val pile = game.tableau[0]
        pile.cards.clear()
        for (rank in 1..13) {
            pile.cards.add(Card(Suit.PIK, rank, 1, faceUp = true))
        }
        assertFalse(game.isFoundationComplete(pile))
    }
}
