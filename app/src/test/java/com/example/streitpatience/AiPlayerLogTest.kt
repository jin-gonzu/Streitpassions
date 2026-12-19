package com.example.streitpatience

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AiPlayerLogTest {

    @Before
    fun setUp() {
        GameLog.muted = false
        GameLog.clear()
    }

    @After
    fun tearDown() {
        GameLog.muted = false
        GameLog.clear()
    }

    @Test
    fun planningDoesNotLogSimulatedMovesButExecutionDoes() {
        val game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = false
        )

        game.tableau[0].cards.add(Card(Suit.PIK, 9, 0, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 8, 0, true))
        game.tableau[2].cards.add(Card(Suit.KARO, 7, 0, true))
        game.tableau[3].cards.add(Card(Suit.KREUZ, 8, 0, true))
        for (i in 4 until game.tableau.size) {
            game.tableau[i].cards.add(Card(Suit.PIK, 13, 0, true))
        }
        game.hands[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        game.reserves[1].cards.add(Card(Suit.KARO, 13, 1, true))

        val ai = AiPlayer(1, AiDifficulty.HARD)
        ai.chooseAction(game)

        val planningLog = GameLog.dump()
        assertFalse(
            "Simulationen dürfen nicht wie echte Züge im Log erscheinen: $planningLog",
            planningLog.contains("Spieler 1:")
        )

        assertTrue(ai.executeNext(game))
        assertTrue("Echte KI-Bewegungen müssen im Log bleiben", GameLog.dump().contains("Spieler 1:"))
    }

    @Test
    fun executionLogsConcreteTapHandActionAndResult() {
        val game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
        for (i in game.tableau.indices) {
            game.tableau[i].cards.add(Card(Suit.PIK, 13, 0, true))
        }
        game.hands[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        game.hands[1].cards.add(Card(Suit.PIK, 5, 1, false))
        val ai = AiPlayer(1, AiDifficulty.HARD)

        assertTrue(ai.executeNext(game))

        val log = GameLog.dump()
        assertTrue(log.contains("action=TapHand"))
        assertTrue(log.contains("Top="))
        assertTrue(log.contains("Ergebnis=true"))
        assertTrue(log.contains("Hand="))
        assertTrue(log.contains("currentPlayer="))
        assertFalse(log.lines().any { it.contains("Plan-Aktion") && it.contains("null") })
    }
}
