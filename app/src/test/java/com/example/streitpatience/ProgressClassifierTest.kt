package com.example.streitpatience

import com.example.streitpatience.ai.core.ProgressClassifier
import com.example.streitpatience.ai.core.ProgressKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit-Tests für die zentrale Fortschrittsbewertung ([ProgressClassifier]). */
class ProgressClassifierTest {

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
    fun foundationMoveIsFoundation() {
        val game = emptyGame()
        game.tableau[0].cards.add(Card(Suit.PIK, 1, 0, true))
        val move = AiAction.Play(game.tableau[0], game.foundations[0])
        assertEquals(ProgressKind.FOUNDATION, ProgressClassifier.classifyCardMove(game, 1, move))
    }

    @Test
    fun handToTableauIsRestReduction() {
        val game = emptyGame()
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        val move = AiAction.Play(game.hands[1], game.tableau[0])
        assertEquals(ProgressKind.REST_REDUCTION, ProgressClassifier.classifyCardMove(game, 1, move))
    }

    @Test
    fun wasteToTableauIsRestReduction() {
        val game = emptyGame()
        game.wastes[1].cards.add(Card(Suit.KREUZ, 7, 1, true))
        val move = AiAction.Play(game.wastes[1], game.tableau[0])
        assertEquals(ProgressKind.REST_REDUCTION, ProgressClassifier.classifyCardMove(game, 1, move))
    }

    @Test
    fun reserveToFoundationIsFoundation() {
        val game = emptyGame()
        game.reserves[1].cards.add(Card(Suit.KARO, 1, 1, true))
        val move = AiAction.Play(game.reserves[1], game.foundations[1])
        assertEquals(ProgressKind.FOUNDATION, ProgressClassifier.classifyCardMove(game, 1, move))
    }

    @Test
    fun parkingOnOwnWasteIsNoProgress() {
        val game = emptyGame()
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        val move = AiAction.Play(game.hands[1], game.wastes[1])
        assertEquals(ProgressKind.NONE, ProgressClassifier.classifyCardMove(game, 1, move))
    }

    @Test
    fun streitFromHandCountsAsRestReductionButIsNotPeaceful() {
        val game = emptyGame()
        game.hands[1].cards.add(Card(Suit.HERZ, 6, 1, true))
        game.wastes[0].cards.add(Card(Suit.HERZ, 7, 0, true))
        val move = AiAction.Play(game.hands[1], game.wastes[0])
        assertEquals(ProgressKind.REST_REDUCTION, ProgressClassifier.classifyCardMove(game, 1, move))
        assertFalse(ProgressClassifier.isPeacefulTarget(1, move))
    }

    @Test
    fun tableauShuffleExposingFoundationCardIsFollowUp() {
        val game = emptyGame()
        game.tableau[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        game.tableau[0].cards.add(Card(Suit.KREUZ, 2, 1, true))
        game.tableau[1].cards.add(Card(Suit.KARO, 3, 0, true))
        val move = AiAction.Play(game.tableau[0], game.tableau[1])
        assertEquals(ProgressKind.FOLLOW_UP, ProgressClassifier.classifyCardMove(game, 1, move))
    }

    @Test
    fun pointlessTableauShuffleIsNoProgress() {
        val game = emptyGame()
        game.tableau[0].cards.add(Card(Suit.KREUZ, 2, 1, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 3, 0, true))
        // Keine eigene Hand-/Reserve-Spitze, die auf die geleerte Spalte folgen könnte.
        val move = AiAction.Play(game.tableau[0], game.tableau[1])
        assertEquals(ProgressKind.NONE, ProgressClassifier.classifyCardMove(game, 1, move))
    }

    @Test
    fun emptyingColumnWithVisibleFollowUpCardIsFollowUp() {
        val game = emptyGame()
        game.tableau[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        game.tableau[1].cards.add(Card(Suit.KARO, 3, 0, true))
        game.hands[1].cards.add(Card(Suit.PIK, 9, 1, true))
        val move = AiAction.Play(game.tableau[0], game.tableau[1])
        assertEquals(ProgressKind.FOLLOW_UP, ProgressClassifier.classifyCardMove(game, 1, move))
    }

    @Test
    fun tapReserveOnFaceDownTopIsReveal() {
        val game = emptyGame()
        game.reserves[1].cards.add(Card(Suit.PIK, 13, 1, false))
        assertEquals(ProgressKind.REVEAL, ProgressClassifier.classifyAction(game, 1, AiAction.TapReserve))
        game.reserves[1].cards[0].faceUp = true
        assertEquals(ProgressKind.NONE, ProgressClassifier.classifyAction(game, 1, AiAction.TapReserve))
    }

    @Test
    fun tapHandVariantsAreClassified() {
        val game = emptyGame()
        // Verdeckte Handkarte aufdecken = Fortschritt.
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, false))
        assertEquals(ProgressKind.REVEAL, ProgressClassifier.classifyAction(game, 1, AiAction.TapHand))
        // Offene Handkarte: TapHand wäre ein No-op.
        game.hands[1].cards[0].faceUp = true
        assertEquals(ProgressKind.NONE, ProgressClassifier.classifyAction(game, 1, AiAction.TapHand))
        // Ablage wenden (Hand leer, Ablage voll) = kein Fortschritt.
        game.hands[1].cards.clear()
        game.wastes[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        assertEquals(ProgressKind.NONE, ProgressClassifier.classifyAction(game, 1, AiAction.TapHand))
        // PASS (Hand und Ablage leer) = kein Fortschritt.
        game.wastes[1].cards.clear()
        assertEquals(ProgressKind.NONE, ProgressClassifier.classifyAction(game, 1, AiAction.TapHand))
    }

    @Test
    fun legalAlternativesContainParkingAndPass() {
        val game = emptyGame()
        blockTableau(game)
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        val alternatives = ProgressClassifier.legalAlternatives(game, 1)
        val parking = AiAction.Play(game.hands[1], game.wastes[1])
        assertTrue("Parken auf eigener Ablage muss legal sein", alternatives.contains(parking))
        assertEquals(ProgressKind.NONE, ProgressClassifier.classifyAction(game, 1, parking))
        // Hand offen und nicht leer: kein TapHand (weder Aufdecken noch Wenden/PASS).
        assertFalse(alternatives.contains(AiAction.TapHand))
        // HERZ 5 passt auf keine rote 9 und auf keinen leeren Ass-Stapel:
        // keine Fortschrittsalternative – echte Sackgasse.
        assertTrue(ProgressClassifier.progressAlternatives(game, 1).isEmpty())
    }

    @Test
    fun progressAlternativesFindFoundationMoveAndPass() {
        val game = emptyGame()
        blockTableau(game)
        game.reserves[1].cards.add(Card(Suit.PIK, 1, 1, true))
        val alternatives = ProgressClassifier.legalAlternatives(game, 1)
        // PASS ist legal, aber kein Fortschritt.
        assertTrue(alternatives.contains(AiAction.TapHand))
        val progress = ProgressClassifier.progressAlternatives(game, 1)
        assertTrue("Ass vom Dreizehner auf den Ass-Stapel muss Fortschritt sein", progress.isNotEmpty())
        assertTrue(progress.all { it is AiAction.Play && it.to.type == PileType.FOUNDATION })
        assertTrue(progress.all {
            ProgressClassifier.classifyAction(game, 1, it) == ProgressKind.FOUNDATION
        })
        assertTrue(progress.all { ProgressClassifier.isPeacefulTarget(1, it) })
    }

    @Test
    fun mustPlayBlocksNonHandSourcesInAlternatives() {
        val game = emptyGame(
            rules = GameRules(
                stoppRuleEnabled = false,
                handCardRule = HandCardRuleOption.MUST_PLAY
            )
        )
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        game.tableau[0].cards.add(Card(Suit.PIK, 1, 0, true))
        val alternatives = ProgressClassifier.legalAlternatives(game, 1)
        val tableauAce = AiAction.Play(game.tableau[0], game.foundations[3])
        assertFalse(
            "MUST_PLAY sperrt bei offener Handkarte fremde Quellen",
            alternatives.contains(tableauAce)
        )
        assertTrue(alternatives.contains(AiAction.Play(game.hands[1], game.wastes[1])))
    }

    @Test
    fun peacefulTargetAcceptsTableauAndFoundation() {
        val game = emptyGame()
        game.hands[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        assertTrue(ProgressClassifier.isPeacefulTarget(1, AiAction.Play(game.hands[1], game.tableau[0])))
        assertTrue(ProgressClassifier.isPeacefulTarget(1, AiAction.Play(game.hands[1], game.foundations[0])))
        assertTrue(ProgressClassifier.isPeacefulTarget(1, AiAction.TapHand))
        assertFalse(ProgressClassifier.isPeacefulTarget(1, AiAction.Play(game.hands[1], game.wastes[1])))
        assertFalse(ProgressClassifier.isPeacefulTarget(1, AiAction.Play(game.hands[1], game.wastes[0])))
        assertFalse(ProgressClassifier.isPeacefulTarget(1, AiAction.Play(game.hands[1], game.reserves[0])))
    }
}
