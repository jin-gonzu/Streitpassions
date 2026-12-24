package com.example.streitpatience

import com.example.streitpatience.ai.core.AiConfig
import com.example.streitpatience.ai.core.AiTurnContext
import com.example.streitpatience.ai.core.GameAiView
import com.example.streitpatience.ai.policy.EasyPolicy
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EasyPolicyTest {

    private fun emptyGame(): Game {
        val game = Game()
        game.rules = GameRules(
            stoppRuleEnabled = false,
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = false
        )
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
        game.hands[0].cards.add(Card(Suit.KARO, 1, 0, true))
        return game
    }

    private fun alternativesGame(): Game {
        val game = emptyGame()
        game.foundations[0].cards.add(Card(Suit.PIK, 12, 0, true))
        game.hands[1].cards.add(Card(Suit.PIK, 13, 1, true))
        game.reserves[1].cards.add(Card(Suit.HERZ, 7, 1, true))
        return game
    }

    /** Schwarze 2 auf rote 3 legt ein Ass frei und ist deshalb eine nutzbare Umsortierung. */
    private fun usefulShuffleGame(): Game {
        val game = emptyGame()
        game.tableau[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        game.tableau[0].cards.add(Card(Suit.KREUZ, 2, 1, true))
        game.tableau[1].cards.add(Card(Suit.KARO, 3, 0, true))
        for (index in 2 until game.tableau.size) {
            game.tableau[index].cards.add(Card(Suit.PIK, 13, 0, true))
        }
        return game
    }

    private fun choose(
        game: Game,
        config: AiConfig,
        seed: Long,
        loopGuard: Set<String> = emptySet(),
        tableauShuffles: Int = 0
    ) = EasyPolicy(config).chooseMove(
        GameAiView(game),
        AiTurnContext(1, loopGuard, Random(seed), config, tableauShuffles)
    )

    @Test
    fun bestProbabilityOneAlwaysChoosesBestFoundationMove() {
        val game = alternativesGame()
        val action = choose(game, AiConfig(easyBestMoveProbability = 1.0), seed = 42L)

        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame(game.foundations[0], action.to)
    }

    @Test
    fun zeroProbabilityUsesSeededRandomAndAllowsSuboptimalMoves() {
        var best = false
        var suboptimal = false
        for (seed in 0L until 100L) {
            val game = alternativesGame()
            val action = choose(
                game,
                AiConfig(easyBestMoveProbability = 0.0),
                seed
            )
            assertTrue(action is AiAction.Play)
            action as AiAction.Play
            if (action.to === game.foundations[0]) best = true else suboptimal = true
        }
        assertTrue("Zufallsauswahl soll auch den besten Zug treffen", best)
        assertTrue("Zufallsauswahl soll suboptimale Züge erlauben", suboptimal)
    }

    @Test
    fun visitedFollowerReturnsNullInsteadOfReusingPool() {
        val game = emptyGame()
        game.foundations[0].cards.add(Card(Suit.PIK, 12, 0, true))
        game.hands[1].cards.add(Card(Suit.PIK, 13, 1, true))
        for (pile in game.tableau) pile.cards.add(Card(Suit.HERZ, 13, 0, true))
        val onlyMove = AiAction.Play(game.hands[1], game.foundations[0])
        val visited = setOf(boardKeyAfterMove(game, onlyMove))

        val action = choose(game, AiConfig(easyBestMoveProbability = 1.0), 1L, visited)

        assertNull("Bei ausschliesslich besuchten Folgezuständen muss der Fallback greifen", action)
    }

    @Test
    fun pointlessSingleCardSlotSwapIsFiltered() {
        val game = emptyGame()
        game.tableau[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        for (index in 2 until game.tableau.size) {
            game.tableau[index].cards.add(Card(Suit.PIK, 13, 0, true))
        }

        val action = choose(game, AiConfig(easyBestMoveProbability = 1.0), 1L)

        assertNull("Einzige Karte auf leere Spalte ist nur ein Slot-Tausch", action)
    }

    @Test
    fun pointlessSingleCardBetweenOccupiedTableauPilesIsFiltered() {
        val game = emptyGame()
        game.tableau[0].cards.add(Card(Suit.KREUZ, 2, 1, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 3, 0, true))
        game.tableau[2].cards.add(Card(Suit.KARO, 3, 0, true))
        game.tableau[3].cards.add(Card(Suit.HERZ, 3, 1, true))
        for (index in 4 until game.tableau.size) {
            game.tableau[index].cards.add(Card(Suit.PIK, 13, 0, true))
        }

        val action = choose(game, AiConfig(easyBestMoveProbability = 1.0), 1L)

        assertNull(
            "Schwarze 2 nur zwischen roten Dreien hin- und herzulegen ist kein nutzbarer Zug",
            action
        )
    }

    @Test
    fun usefulShuffleExposingFoundationCardIsAllowed() {
        val game = usefulShuffleGame()

        val action = choose(game, AiConfig(easyBestMoveProbability = 1.0), 1L)

        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.tableau[0], action.from)
        assertSame(game.tableau[1], action.to)
    }

    @Test
    fun tableauShuffleLimitForcesFallback() {
        val game = usefulShuffleGame()

        val action = choose(
            game,
            AiConfig(easyBestMoveProbability = 1.0, easyMaxTableauShuffles = 0),
            1L
        )

        assertNull("Ohne erlaubte Tableau-Umsortierung muss der Fallback greifen", action)
    }

    @Test
    fun shuffleCapUsesContextAndResetsWithoutPolicyMutation() {
        val game = usefulShuffleGame()
        val config = AiConfig(easyBestMoveProbability = 1.0, easyMaxTableauShuffles = 1)
        val policy = EasyPolicy(config)
        fun context(shuffles: Int) = AiTurnContext(1, emptySet(), Random(1L), config, shuffles)

        assertTrue(policy.chooseMove(GameAiView(game), context(0)) is AiAction.Play)
        assertNull("Erreichter Shuffle-Zähler sperrt weitere Umsortierungen",
            policy.chooseMove(GameAiView(game), context(1)))
        assertTrue("Ein neuer Zug mit Zähler 0 erlaubt wieder eine Umsortierung",
            policy.chooseMove(GameAiView(game), context(0)) is AiAction.Play)
    }

    @Test
    fun sameSeedProducesSameDecision() {
        val firstGame = alternativesGame()
        val secondGame = alternativesGame()
        val config = AiConfig(easyBestMoveProbability = 0.0)

        val first = choose(firstGame, config, 42L)
        val second = choose(secondGame, config, 42L)

        assertTrue(first is AiAction.Play && second is AiAction.Play)
        first as AiAction.Play
        second as AiAction.Play
        assertEquals(PileId.of(firstGame, first.from), PileId.of(secondGame, second.from))
        assertEquals(PileId.of(firstGame, first.to), PileId.of(secondGame, second.to))
    }
}
