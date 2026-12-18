package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regressionstests für die vollständige HARD-Planung vor der Ausführung. */
class AiHardPlanningTest {

    @Test
    fun hardPlansSingleTableauMoveBeforeExecutingIt() {
        val game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)

        game.tableau[0].cards.add(Card(Suit.KARO, 5, 0, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 7, 0, true))
        game.tableau[1].cards.add(Card(Suit.KREUZ, 6, 0, true))
        for (i in 2 until game.tableau.size) {
            game.tableau[i].cards.add(Card(Suit.PIK, 13, 0, true))
        }
        game.hands[1].cards.add(Card(Suit.HERZ, 8, 1, false))
        game.hands[0].cards.add(Card(Suit.HERZ, 1, 0, true))

        val ai = AiPlayer(1, AiDifficulty.HARD)
        val action = ai.chooseAction(game)

        assertTrue("Erwartet den geplanten Zug 5♦ → 6♣, war $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.tableau[0], action.from)
        assertSame(game.tableau[1], action.to)
        assertEquals("Die Planung darf das echte Brett noch nicht verändern", 5, game.tableau[0].top?.rank)
        assertTrue(ai.executeNext(game))
        assertEquals(5, game.tableau[1].top?.rank)
    }

    @Test
    fun hardReserveRevealIsExecutedOnlyAfterPlanning() {
        val game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
        game.reserves[1].cards.add(Card(Suit.KARO, 10, 1, false))
        game.hands[1].cards.add(Card(Suit.HERZ, 8, 1, false))
        game.hands[0].cards.add(Card(Suit.HERZ, 1, 0, true))

        val ai = AiPlayer(1, AiDifficulty.HARD)
        assertEquals(AiAction.TapReserve, ai.chooseAction(game))
        assertFalse("chooseAction darf die Reserve nicht vor der Ausführung umdrehen",
            game.reserves[1].top?.faceUp == true)

        assertTrue(ai.executeNext(game))
        assertTrue(game.reserves[1].top?.faceUp == true)
    }
}
