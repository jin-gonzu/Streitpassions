package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tiefe Simulationstests über die öffentlichen Aktionsgrenzen hinaus:
 * Plan-Keys werden während der echten Ausführung Schritt für Schritt verifiziert,
 * HARD bleibt über Seeds deterministisch, Regelwechsel mitten im Plan erzwingen
 * eine legale Neuplanung, und Zufallspartien mit Folgen + MUST_PLAY bleiben
 * zyklusfrei und legal.
 */
class AiHardSimulationDeepTest {

    private fun baseGame(rules: GameRules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)): Game {
        val game = Game()
        game.rules = rules
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
        return game
    }

    private fun card(suit: Suit, rank: Int, owner: Int = 1, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    private fun blockRest(game: Game, fromIndex: Int = 2) {
        for (i in fromIndex until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
    }

    private fun freistelleScenario(): Game {
        val game = baseGame()
        game.tableau[0].cards.add(card(Suit.KARO, 5, 0))
        game.tableau[1].cards.add(card(Suit.HERZ, 7, 0))
        game.tableau[1].cards.add(card(Suit.KREUZ, 6, 0))
        blockRest(game)
        game.hands[1].cards.add(card(Suit.HERZ, 8, 1, false))
        game.hands[0].cards.add(card(Suit.HERZ, 1, 0, true))
        return game
    }

    private fun opponentWasteChainScenario(): Game {
        val game = baseGame(GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = false,
            wasteCardsPlayable = false,
            autoRevealReserveTop = false
        ))
        game.tableau[0].cards.add(card(Suit.HERZ, 12, 0))
        game.tableau[0].cards.add(card(Suit.KREUZ, 11, 0))
        game.tableau[0].cards.add(card(Suit.HERZ, 10, 0))
        game.tableau[1].cards.add(card(Suit.PIK, 13, 0))
        game.tableau[1].cards.add(card(Suit.KARO, 12, 0))
        game.tableau[2].cards.add(card(Suit.HERZ, 13, 0))
        game.tableau[2].cards.add(card(Suit.KREUZ, 12, 0))
        game.tableau[2].cards.add(card(Suit.KARO, 11, 0))
        for (i in 5 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 1, 0, false))
        }
        game.wastes[0].cards.add(card(Suit.KARO, 10, 0, true))
        game.wastes[1].cards.add(card(Suit.PIK, 1, 1, true))
        game.hands[0].cards.add(card(Suit.HERZ, 1, 0, false))
        return game
    }

    @Suppress("UNCHECKED_CAST")
    private fun planStateKey(ai: AiPlayer, game: Game): String {
        val method = AiPlayer::class.java.getDeclaredMethod("planStateKey", Game::class.java)
        method.isAccessible = true
        return method.invoke(ai, game) as String
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun planKeysAreReplayedExactlyDuringRealExecution() {
        val game = freistelleScenario()
        val ai = AiPlayer(1, AiDifficulty.HARD)
        assertTrue(ai.chooseAction(game) is AiAction.Play)

        val turnPlanField = AiPlayer::class.java.getDeclaredField("turnPlan")
        turnPlanField.isAccessible = true
        val planAfterKeysField = AiPlayer::class.java.getDeclaredField("planAfterKeys")
        planAfterKeysField.isAccessible = true
        val planPosField = AiPlayer::class.java.getDeclaredField("planPos")
        planPosField.isAccessible = true
        val planBaseKeyField = AiPlayer::class.java.getDeclaredField("planBaseKey")
        planBaseKeyField.isAccessible = true

        val plan = turnPlanField.get(ai) as List<AiAction>
        val afterKeys = planAfterKeysField.get(ai) as List<String>
        val baseKey = planBaseKeyField.get(ai) as String
        assertTrue("Der Plan muss mehrere Aktionen enthalten", plan.size >= 3)
        assertEquals(plan.size, afterKeys.size)

        var pos = planPosField.getInt(ai)
        var guard = 0
        while (pos < plan.size && game.currentPlayer == 1 && !game.isGameOver() && guard < 128) {
            val expected = if (pos == 0) baseKey else afterKeys[pos - 1]
            assertEquals("Plan-Key vor Schritt ${pos + 1} muss zum echten Zustand passen",
                expected, planStateKey(ai, game))

            when (val action = plan[pos]) {
                is AiAction.Play -> assertTrue(
                    "Geplanter Zug ${pos + 1} ist illegal",
                    game.canMove(action.from, action.to)
                )
                is AiAction.PlaySequence -> assertTrue(
                    "Geplante Folge ${pos + 1} ist illegal",
                    game.canMoveSequence(action.from, action.startIndex, action.to)
                )
                AiAction.TapHand, AiAction.TapReserve, AiAction.None -> {}
            }
            assertTrue("executeNext schlug im Plan-Schritt ${pos + 1} fehl", ai.executeNext(game))
            pos = planPosField.getInt(ai)
            guard++
        }

        assertTrue("Plan muss vollständig abgearbeitet oder der Zug regulär beendet sein",
            pos == plan.size || game.currentPlayer != 1 || game.isGameOver())
        assertTrue("Plan-Replay darf nicht eskalieren", guard < 128)
    }

    @Test
    fun hardPlanningIsDeterministicAcrossSeedsOnComplexChain() {
        val boardKeyMethod = AiPlayer::class.java.getDeclaredMethod("boardKey", Game::class.java)
        boardKeyMethod.isAccessible = true
        val keys = listOf(1L, 42L, 999L).map { seed ->
            val game = opponentWasteChainScenario()
            val ai = AiPlayer(1, AiDifficulty.HARD, seed = seed)
            ai.takeTurn(game)
            boardKeyMethod.invoke(ai, game) as String
        }
        assertEquals("HARD darf bei gleicher Stellung nicht vom Seed abhängen", keys[0], keys[1])
        assertEquals("HARD darf bei gleicher Stellung nicht vom Seed abhängen", keys[0], keys[2])
    }

    @Test
    fun midTurnRuleChangeForcesLegalReplanning() {
        val game = freistelleScenario()
        val ai = AiPlayer(1, AiDifficulty.HARD)
        assertTrue(ai.chooseAction(game) is AiAction.Play)
        assertTrue(ai.executeNext(game))
        assertEquals("Erste Plan-Aktion darf den Zug nicht beenden", 1, game.currentPlayer)

        game.rules = game.rules.copy(handCardRule = HandCardRuleOption.FREE)
        val before = game.serialize()
        val next = ai.chooseAction(game)

        assertEquals("Neuplanung darf das echte Brett nicht verändern", before, game.serialize())
        assertFalse("Nach Regelwechsel darf keine None-Aktion geliefert werden", next is AiAction.None)
        when (next) {
            is AiAction.Play -> assertTrue(
                "Neu geplanter Zug muss unter den neuen Regeln legal sein",
                game.canMove(next.from, next.to)
            )
            is AiAction.PlaySequence -> assertTrue(
                "Neu geplante Folge muss unter den neuen Regeln legal sein",
                game.canMoveSequence(next.from, next.startIndex, next.to)
            )
            AiAction.TapHand, AiAction.TapReserve, AiAction.None -> {}
        }
    }

    @Test
    fun seededRandomGamesWithSequencesAndMustPlayStayLegalCycleFreeAndBounded() {
        for (seed in 11L..16L) {
            val game = Game()
            game.newGame(kotlin.random.Random(seed))
            game.rules = GameRules(
                handCardRule = HandCardRuleOption.MUST_PLAY,
                sequenceMovesEnabled = true,
                autoRevealReserveTop = false
            )
            game.currentPlayer = 1
            val ai = AiPlayer(1, AiDifficulty.HARD, seed = seed)
            val seenStates = mutableSetOf<String>()
            var steps = 0

            while (steps < 128 && game.currentPlayer == 1 && !game.isGameOver()) {
                val action = ai.chooseAction(game)
                assertFalse("Seed $seed Schritt $steps: keine Aktion", action is AiAction.None)
                when (action) {
                    is AiAction.Play -> assertTrue(
                        "Seed $seed Schritt $steps: illegaler Zug",
                        game.canMove(action.from, action.to)
                    )
                    is AiAction.PlaySequence -> assertTrue(
                        "Seed $seed Schritt $steps: illegale Folge",
                        game.canMoveSequence(action.from, action.startIndex, action.to)
                    )
                    AiAction.TapHand, AiAction.TapReserve, AiAction.None -> {}
                }
                assertTrue("Seed $seed Schritt $steps: executeNext fehlgeschlagen",
                    ai.executeNext(game))
                assertTrue("Seed $seed Schritt $steps: Brettzustand wiederholt sich",
                    seenStates.add(game.serialize()))
                steps++
            }

            assertTrue("Seed $seed: Testfenster ist auf 128 Aktionen begrenzt", steps in 1..128)
            if (steps < 128) {
                assertTrue("Seed $seed: Zug muss vor Ablauf des Testfensters enden",
                    game.currentPlayer != 1 || game.isGameOver())
            }
        }
    }
}
