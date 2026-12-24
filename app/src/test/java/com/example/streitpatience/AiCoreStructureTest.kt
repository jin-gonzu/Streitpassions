package com.example.streitpatience

import com.example.streitpatience.ai.core.AiActionExecutor
import com.example.streitpatience.ai.core.GameLegalMoveGenerator
import com.example.streitpatience.ai.core.PositionHistory
import com.example.streitpatience.ai.core.StateSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AiCoreStructureTest {

    private fun emptyGame(player: Int = 1): Game {
        val game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = player
        return game
    }

    @Test
    fun pileIdSurvivesSerializeRoundTrip() {
        val game = Game()
        game.newGame(42L)
        val id = PileId.of(game, game.hands[0])
        val restored = StateSnapshot.of(game).game

        assertNotSame(game.hands[0], restored.hands[0])
        assertEquals(id, PileId.of(restored, restored.hands[0]))
        assertSame(restored.hands[0], id.resolve(restored))
    }

    @Test
    fun snapshotIsIndependentClone() {
        val game = Game()
        game.newGame(42L)
        val snapshot = StateSnapshot.of(game)

        assertEquals(boardKey(game), boardKey(snapshot.game))
        snapshot.game.hands[0].cards.clear()
        assertTrue(game.hands[0].cards.isNotEmpty())
        assertEquals(boardKey(snapshot.game), boardKey(snapshot.snapshot().game))
    }

    @Test
    fun executorResolvesActionIdsOnTargetGame() {
        val source = emptyGame()
        source.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        val target = StateSnapshot.of(source).game
        val action = AiAction.Play(source.hands[1], source.wastes[1])

        val result = AiActionExecutor().execute(target, action, 1, trackStateChange = true)

        assertTrue(result.success)
        assertTrue(result.stateChanged)
        assertTrue(source.wastes[1].cards.isEmpty())
        assertEquals(1, target.wastes[1].cards.size)
        assertTrue(target.hands[1].cards.isEmpty())
    }

    @Test
    fun executorKeepsTapHandCompatibilityButReportsNoop() {
        val game = emptyGame()
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))

        val result = AiActionExecutor().execute(game, AiAction.TapHand, 1, trackStateChange = true)

        assertTrue("Bisheriges AiPlayer-Verhalten bleibt success=true", result.success)
        assertFalse("Eine offene Handkarte ohne Aktion darf nicht als Änderung gelten", result.stateChanged)
    }

    @Test
    fun executorTracksChangesOnlyOnRequest() {
        val game = emptyGame()
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        val action = AiAction.Play(game.hands[1], game.wastes[1])

        val result = AiActionExecutor().execute(game, action, 1)

        assertTrue(result.success)
        assertFalse("Ohne Diagnoseflag wird kein Gesamtzustand berechnet", result.stateChanged)
    }

    @Test
    fun executorHandlesSequenceTapReserveAndNone() {
        val game = emptyGame()
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = true
        )
        game.tableau[0].cards.add(Card(Suit.HERZ, 6, 0, true))
        game.tableau[0].cards.add(Card(Suit.KREUZ, 5, 0, true))
        game.tableau[1].cards.add(Card(Suit.KREUZ, 7, 0, true))
        game.reserves[1].cards.add(Card(Suit.HERZ, 9, 1, false))
        val executor = AiActionExecutor()

        val sequence = executor.execute(
            game,
            AiAction.PlaySequence(game.tableau[0], 0, game.tableau[1]),
            1,
            trackStateChange = true
        )
        assertTrue(sequence.success)
        assertTrue(sequence.stateChanged)

        val reserve = executor.execute(game, AiAction.TapReserve, 1, trackStateChange = true)
        assertTrue(reserve.success)
        assertTrue(reserve.stateChanged)
        assertTrue(game.reserves[1].top!!.faceUp)

        val none = executor.execute(game, AiAction.None, 1, trackStateChange = true)
        assertFalse(none.success)
        assertFalse(none.stateChanged)
    }

    @Test
    fun executorRejectsForeignPileInsteadOfThrowing() {
        val game = emptyGame()
        val foreign = Pile(PileType.HAND, 1)
        foreign.cards.add(Card(Suit.HERZ, 5, 1, true))
        val action = AiAction.Play(foreign, game.wastes[1])

        val result = AiActionExecutor().execute(game, action, 1, trackStateChange = true)

        assertFalse(result.success)
        assertFalse(result.stateChanged)
    }

    @Test(expected = IllegalArgumentException::class)
    fun pileIdRejectsTypeOwnerMismatch() {
        val game = emptyGame()
        PileId.of(game, Pile(PileType.WASTE, 1, 0))
    }

    @Test
    fun legalGeneratorProducesOnlyLegalMovesAndMultiCardSequences() {
        val game = emptyGame()
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = true
        )
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        game.tableau[0].cards.add(Card(Suit.HERZ, 6, 0, true))
        game.tableau[0].cards.add(Card(Suit.KREUZ, 5, 0, true))
        game.tableau[1].cards.add(Card(Suit.KREUZ, 7, 0, true))

        val moves = GameLegalMoveGenerator().cardMoves(game)

        assertTrue(moves.isNotEmpty())
        assertTrue(moves.all { move ->
            when (move) {
                is AiAction.Play -> game.canMove(move.from, move.to)
                is AiAction.PlaySequence ->
                    move.startIndex < move.from.cards.lastIndex &&
                        game.canMoveSequence(move.from, move.startIndex, move.to)
            }
        })
        assertTrue(moves.filterIsInstance<AiAction.PlaySequence>().isNotEmpty())
        assertTrue(moves.indexOfFirst { it is AiAction.PlaySequence } >
            moves.indexOfLast { it is AiAction.Play })
    }

    @Test
    fun legalGeneratorUsesFixedFoundationSuitOrder() {
        val expected = mapOf(
            Suit.HERZ to listOf(0, 4),
            Suit.KARO to listOf(1, 5),
            Suit.KREUZ to listOf(2, 6),
            Suit.PIK to listOf(3, 7)
        )
        for ((suit, slots) in expected) {
            val game = emptyGame()
            game.hands[1].cards.add(Card(suit, 1, 1, true))

            val targets = GameLegalMoveGenerator().cardMoves(game)
                .filterIsInstance<AiAction.Play>()
                .filter { it.to.type == PileType.FOUNDATION }
                .map { it.to }

            assertEquals("Ass-Stapel für $suit", slots.map { game.foundations[it] }, targets)
        }
    }

    @Test
    fun positionHistoryRecordsAndClearsTurnStates() {
        val game = emptyGame()
        val history = PositionHistory()

        assertTrue(history.record(game))
        assertFalse(history.record(game))
        assertTrue(history.isVisited(game))
        history.clear()
        assertFalse(history.isVisited(game))
    }
}
