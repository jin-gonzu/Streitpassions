package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests für den MovePrioritizer (Zugpriorisierung, aus Game.kt nach
 * AiPlayer.kt ausgelagert): Klassifikation der Prioritäten und die
 * Unterscheidung zwischen der kanonischen Variante (canMove, inkl.
 * Hausregeln) und der Basis-Variante (baseCanMove, für die Hausregel
 * movePriorityEnforced ohne Rekursion).
 */
class MovePrioritizerTest {

    private lateinit var game: Game

    /** Leert das Brett nach newGame() und setzt deterministische Karten für Spieler 0. */
    private fun setupBoard(rules: GameRules = GameRules()) {
        game = Game()
        game.rules = rules
        game.newGame()
        game.allPiles.forEach { it.cards.clear() }
        game.currentPlayer = 0
        game.winner = null
    }

    // ========== priorityOf (Klassifikation ohne Gültigkeitsprüfung) ==========

    @Test
    fun testPriorityOf_King_IsAlwaysDreizehner() {
        setupBoard()
        val king = Card(Suit.KREUZ, 13, 0, true)
        game.tableau[0].cards.add(king)
        // König hat unabhängig vom Ziel die höchste Priorität
        assertEquals(MovePriority.DREIZEHNER, MovePrioritizer.priorityOf(game.tableau[0], game.wastes[0]))
        assertEquals(MovePriority.DREIZEHNER, MovePrioritizer.priorityOf(game.tableau[0], game.foundations[0]))
    }

    @Test
    fun testPriorityOf_FoundationTableauWaste() {
        setupBoard()
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        assertEquals(MovePriority.ASS_STAPEL, MovePrioritizer.priorityOf(game.hands[0], game.foundations[0]))

        val five = Card(Suit.HERZ, 5, 0, true)
        val six = Card(Suit.KREUZ, 6, 0, true)
        game.tableau[0].cards.add(six)
        game.hands[0].cards.removeAt(game.hands[0].cards.lastIndex)
        game.hands[0].cards.add(five)
        assertEquals(MovePriority.TABLEAU, MovePrioritizer.priorityOf(game.hands[0], game.tableau[0]))
        assertEquals(MovePriority.WASTE, MovePrioritizer.priorityOf(game.hands[0], game.wastes[0]))
    }

    @Test
    fun testPriorityOf_EmptySource_IsNull() {
        setupBoard()
        assertNull(MovePrioritizer.priorityOf(game.hands[0], game.tableau[0]))
    }

    // ========== Basis-Variante vs. kanonische Variante ==========

    @Test
    fun testHasHigherPriorityBaseMove_DetectsTableauOverWaste() {
        setupBoard()
        val five = Card(Suit.HERZ, 5, 0, true)
        val six = Card(Suit.KREUZ, 6, 0, true)
        game.hands[0].cards.add(five)
        game.tableau[0].cards.add(six)
        // Kandidat: Handkarte auf eigenen Waste (WASTE); die Karte ginge
        // aber auch auf das Tableau (TABLEAU) -> höhere Basis-Priorität
        assertTrue(
            MovePrioritizer.hasHigherPriorityBaseMove(game, game.hands[0], game.wastes[0])
        )
    }

    @Test
    fun testHasHigherPriorityMove_RespectsHouseRules_BaseVariantDoesNot() {
        // Mit erzwungener Zugpriorisierung ist der Waste-Kandidat über canMove()
        // ungültig (ein Tableau-Zug höherer Priorität existiert): Die kanonische
        // Variante liefert deshalb false (Kandidat keine gültiger Zug), die
        // Basis-Variante bleibt bei ihrer reinen Basis-Sicht true.
        setupBoard(GameRules(movePriorityEnforced = true))
        val five = Card(Suit.HERZ, 5, 0, true)
        val six = Card(Suit.KREUZ, 6, 0, true)
        game.hands[0].cards.add(five)
        game.tableau[0].cards.add(six)

        assertFalse(game.canMove(game.hands[0], game.wastes[0]))
        assertFalse(game.hasHigherPriorityMove(game.hands[0], game.wastes[0]))
        assertTrue(MovePrioritizer.hasHigherPriorityBaseMove(game, game.hands[0], game.wastes[0]))
        // Der Tableau-Zug selbst bleibt die beste Wahl
        assertEquals(
            game.tableau[0],
            MovePrioritizer.bestMove(game)?.second
        )
    }

    @Test
    fun testDelegates_GameMatchesPrioritizer() {
        // Game hält dünne Delegaten auf den MovePrioritizer; beide Sichtweisen
        // müssen identische Ergebnisse liefern (öffentliche Spiel-API stabil).
        setupBoard()
        val five = Card(Suit.HERZ, 5, 0, true)
        val six = Card(Suit.KREUZ, 6, 0, true)
        game.hands[0].cards.add(five)
        game.tableau[0].cards.add(six)
        assertEquals(
            game.prioritizedMoves(),
            MovePrioritizer.prioritizedMoves(game)
        )
        assertEquals(game.bestMove(), MovePrioritizer.bestMove(game))
    }
}
