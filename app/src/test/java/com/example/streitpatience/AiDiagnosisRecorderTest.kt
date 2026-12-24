package com.example.streitpatience

import com.example.streitpatience.ai.core.ProgressClassifier
import com.example.streitpatience.ai.core.ProgressKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit-Tests für die Simulations-Diagnose ([AiDiagnosisRecorder]) und den AiPlayer-Hook. */
class AiDiagnosisRecorderTest {

    private fun emptyGame(
        player: Int = 1,
        rules: GameRules = GameRules(
            stoppRuleEnabled = false,
            handCardRule = HandCardRuleOption.FREE
        )
    ): Game {
        val game = Game()
        game.rules = rules
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = player
        return game
    }

    /** Füllt alle Tableau-Spalten mit roten Neunen, auf die nichts passt. */
    private fun blockTableau(game: Game) {
        for (pile in game.tableau) {
            pile.cards.add(Card(Suit.HERZ, 9, 0, true))
        }
    }

    @Test
    fun progressActionCountsAsFortschritt() {
        val game = emptyGame()
        blockTableau(game)
        game.reserves[1].cards.add(Card(Suit.PIK, 1, 1, true))
        val foundationMove = AiAction.Play(game.reserves[1], game.foundations[3])

        val recorder = AiDiagnosisRecorder()
        recorder.record(game, 1, foundationMove, step = 1)

        assertEquals(DiagCounts(fortschritt = 1), recorder.counts(1))
        assertEquals(DiagCounts(), recorder.counts(0))
        val lines = recorder.recentLines()
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("klasse=FOUNDATION"))
        assertTrue(lines[0].contains("#1 p1"))
    }

    @Test
    fun parkingWithPeacefulProgressAlternativeCountsAsVermeidbar() {
        val game = emptyGame()
        blockTableau(game)
        // Offene, sonst nirgends spielbare Handkarte …
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        // … aber das Reserve-Ass hätte einen friedlichen Fortschrittszug.
        game.reserves[1].cards.add(Card(Suit.PIK, 1, 1, true))
        val parking = AiAction.Play(game.hands[1], game.wastes[1])

        val recorder = AiDiagnosisRecorder()
        recorder.record(game, 1, parking, step = 7)

        assertEquals(
            DiagCounts(vermeidbar = 1, vermeidbarFriedlich = 1),
            recorder.counts(1)
        )
        val line = recorder.recentLines().single()
        assertTrue(line.contains("klasse=NONE"))
        assertTrue(line.contains("alts=["))
    }

    @Test
    fun parkingWithOnlyStreitAlternativeCountsVermeidbarButNotFriedlich() {
        val game = emptyGame()
        blockTableau(game)
        // Handkarte passt nur als Streit auf die gegnerische Ablage (gleiche Farbe, Rang ±1).
        game.hands[1].cards.add(Card(Suit.HERZ, 6, 1, true))
        game.wastes[0].cards.add(Card(Suit.HERZ, 7, 0, true))
        val parking = AiAction.Play(game.hands[1], game.wastes[1])

        val recorder = AiDiagnosisRecorder()
        recorder.record(game, 1, parking, step = 3)

        assertEquals(DiagCounts(vermeidbar = 1), recorder.counts(1))
    }

    @Test
    fun parkingWithoutAnyProgressAlternativeCountsAsSackgasse() {
        val game = emptyGame()
        blockTableau(game)
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        val parking = AiAction.Play(game.hands[1], game.wastes[1])

        val recorder = AiDiagnosisRecorder()
        recorder.record(game, 1, parking, step = 5)

        assertEquals(DiagCounts(sackgasse = 1), recorder.counts(1))
        assertTrue(recorder.recentLines().single().contains("klasse=NONE"))
    }

    @Test
    fun revealFreeActionCountsAsFortschritt() {
        val game = emptyGame()
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, false))

        val recorder = AiDiagnosisRecorder()
        recorder.record(game, 1, AiAction.TapHand, step = 2)

        assertEquals(DiagCounts(fortschritt = 1), recorder.counts(1))
        assertEquals(ProgressKind.REVEAL, ProgressClassifier.classifyAction(game, 1, AiAction.TapHand))
    }

    @Test
    fun countersAreSeparatedPerPlayer() {
        val game = emptyGame()
        blockTableau(game)
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        game.reserves[1].cards.add(Card(Suit.PIK, 1, 1, true))
        val recorder = AiDiagnosisRecorder()
        recorder.record(game, 1, AiAction.Play(game.reserves[1], game.foundations[3]), step = 1)
        recorder.record(game, 1, AiAction.Play(game.hands[1], game.wastes[1]), step = 2)
        // Spieler 0 hat eine eigene (hier identisch aufgebaute) Partie-Seite:
        val game0 = emptyGame(player = 0)
        blockTableau(game0)
        game0.hands[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        recorder.record(game0, 0, AiAction.Play(game0.hands[0], game0.wastes[0]), step = 3)

        assertEquals(DiagCounts(fortschritt = 1, vermeidbar = 1, vermeidbarFriedlich = 1), recorder.counts(1))
        assertEquals(DiagCounts(sackgasse = 1), recorder.counts(0))
        assertEquals(
            DiagCounts(fortschritt = 1, vermeidbar = 1, vermeidbarFriedlich = 1, sackgasse = 1),
            recorder.total()
        )
    }

    @Test
    fun summaryLineAggregatesCounters() {
        val game = emptyGame()
        blockTableau(game)
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        game.reserves[1].cards.add(Card(Suit.PIK, 1, 1, true))
        val recorder = AiDiagnosisRecorder()
        recorder.record(game, 1, AiAction.Play(game.reserves[1], game.foundations[3]), step = 1)
        recorder.record(game, 1, AiAction.Play(game.hands[1], game.wastes[1]), step = 2)

        assertEquals(
            "p0[0/0/0/0] p1[1/1/1/0] gesamt[1/1/1/0]",
            recorder.summaryLine()
        )
    }

    @Test
    fun recentLinesAreBounded() {
        val game = emptyGame()
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, false))
        val recorder = AiDiagnosisRecorder()
        repeat(40) { step -> recorder.record(game, 1, AiAction.TapHand, step) }

        assertEquals(32, recorder.recentLines().size)
        assertEquals(40, recorder.counts(1).fortschritt)
        assertTrue(recorder.recentLines().last().contains("#39"))
    }

    @Test
    fun hookDeliversChosenActionOnPreActionState() {
        val game = Game()
        game.newGame(7L)
        val ai = AiPlayer(game.currentPlayer, AiDifficulty.EASY, seed = 3L)
        val historyBefore = game.moveHistory.size
        var calls = 0
        var historyAtHook = -1
        var actionAtHook: AiAction? = null
        ai.onActionChosen = { g, action ->
            calls++
            historyAtHook = g.moveHistory.size
            actionAtHook = action
        }

        assertTrue(ai.executeNext(game))

        assertEquals("Hook muss genau einmal pro Aktion feuern", 1, calls)
        assertEquals("Hook muss vor der Ausführung laufen", historyBefore, historyAtHook)
        assertNotNull(actionAtHook)
        assertTrue("Ausgeführte Aktion muss in der Historie landen",
            game.moveHistory.size > historyBefore)
    }

    @Test
    fun hookIsNullByDefaultAndDoesNotChangeBehavior() {
        val first = Game()
        first.newGame(11L)
        val second = Game()
        second.newGame(11L)
        val aiWithoutHook = AiPlayer(first.currentPlayer, AiDifficulty.EASY, seed = 5L)
        val aiWithHook = AiPlayer(second.currentPlayer, AiDifficulty.EASY, seed = 5L)
        aiWithHook.onActionChosen = { _, _ -> }

        aiWithoutHook.executeNext(first)
        aiWithHook.executeNext(second)

        assertEquals(boardKey(first), boardKey(second))
        assertEquals(first.moveHistory.size, second.moveHistory.size)
    }
}
