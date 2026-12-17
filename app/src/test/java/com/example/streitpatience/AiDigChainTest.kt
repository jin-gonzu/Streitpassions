package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Issue #40 (Ausgrab-Kette): Kann die harte KI eine Folge freilegen, indem
 * sie Karten einzeln auf Freistellen ausgräbt?
 *
 * Szenario: tableau[0] = 5♠ 4♥ 3♠ 2♥ (2 oben), tableau[1] = 6♥, restliche
 * Tableau-Felder leer (Freistellen). Wunschkette: 2→leer, 3→leer, 4→leer,
 * 5→6♥, 4→5, 3→4, 2→3 – am Ende trägt der 6♥-Stapel 6-5-4-3-2 und der
 * Quellstapel ist leer (aus den Freistellen ist eine geworden).
 */
class AiDigChainTest {

    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = false,
            autoRevealReserveTop = true
        )
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
        // Dauerhafte Restkarten der KI (checkWinner darf nicht vor Kettenende zuschlagen)
        for (r in 1..13) game.reserves[1].cards.add(Card(Suit.KREUZ, r, 1, false))
        // Restkarte des Gegners (keepAlive; kein Ass, damit die #31-Gegenzug-
        // Penalty in testHardMovesWholeSequenceWithSequenceRule nicht greift)
        game.hands[0].cards.add(Card(Suit.KREUZ, 13, 0, true))
        // Stapel A: 5♠ 4♥ 3♠ 2♥ (2 oben)
        game.tableau[0].cards.add(Card(Suit.PIK, 5, 0, true))
        game.tableau[0].cards.add(Card(Suit.HERZ, 4, 0, true))
        game.tableau[0].cards.add(Card(Suit.PIK, 3, 0, true))
        game.tableau[0].cards.add(Card(Suit.HERZ, 2, 0, true))
        // Stapel B: 6♥
        game.tableau[1].cards.add(Card(Suit.HERZ, 6, 0, true))
    }

    private fun chainRanks() = game.tableau[1].cards.map { it.rank }

    @Test
    fun testHardDigsFullChainOntoEmptySlots() {
        val ai = AiPlayer(1, AiDifficulty.HARD, seed = 42)
        ai.takeTurn(game)
        // Kern: die Folge 5-4-3-2 landet auf der 6♥ (danach may die KI die
        // entstandene Freistelle mit Reserve-Karten wieder belegen).
        assertEquals("Kette 6-5-4-3-2 auf dem 6♥-Stapel", listOf(6, 5, 4, 3, 2), chainRanks())
    }

}
