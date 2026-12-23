package com.example.streitpatience

import java.util.Random
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Tests der gemeinsamen KiStrategy-Schnittstelle über alle Schwierigkeitsgrade. */
class KiStrategyTest {
    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = true,
            autoRevealReserveTop = true
        )
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1

        // Eindeutig bester Zug: König von der Hand auf die Dame im Ass-Stapel.
        game.foundations[0].cards.add(Card(Suit.PIK, 12, 0, faceUp = true))
        game.hands[1].cards.add(Card(Suit.PIK, 13, 1, faceUp = true))
        game.reserves[1].cards.add(Card(Suit.HERZ, 7, 1, faceUp = true))
        game.hands[0].cards.add(Card(Suit.KARO, 1, 0, faceUp = true))
    }

    @Test
    fun testAllDifficultiesChooseThroughCommonInterface() {
        val strategies: List<Pair<String, KiStrategy>> = listOf(
            "EASY" to EasyAi(1, Random(42L), errorRate = 0.0),
            "MEDIUM" to greedyStrategy(AiDifficulty.MEDIUM),
            "HARD" to greedyStrategy(AiDifficulty.HARD)
        )

        for ((difficulty, strategy) in strategies) {
            val action = strategy.chooseMove(game, emptySet())
            assertTrue("$difficulty muss einen Karten-Zug wählen", action is AiAction.Play)
            action as AiAction.Play
            assertSame("$difficulty wählt die Hand als Quelle", game.hands[1], action.from)
            assertSame("$difficulty wählt den Ass-Stapel als Ziel", game.foundations[0], action.to)
        }
    }

    private fun greedyStrategy(difficulty: AiDifficulty): KiStrategy {
        val scoring = AiScoring(
            1,
            difficulty,
            difficulty.defaultLeadThreshold,
            difficulty.defaultTrailThreshold
        )
        val opponentReply = AiOpponentReply(1, scoring)
        val digChains = AiDigChains(1, difficulty, opponentReply)
        return GreedyAi(1, difficulty, scoring, opponentReply, digChains)
    }
}
