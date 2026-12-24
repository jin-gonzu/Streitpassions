package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests für die lernfreundliche EASY-KI: friedfertig, kontrollierte Zufallsauswahl,
 * regelkonforme Pflichtzüge, strenger Loop-Fallback und nie "Stopp!".
 */
class EasyAiTest {

    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        game.rules = GameRules(
            stoppRuleEnabled = true,
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = true,
            wasteCardsPlayable = true,
            autoRevealReserveTop = true
        )
        for (pile in game.allPiles) pile.cards.clear()
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
    }

    private fun card(suit: Suit, rank: Int, owner: Int = 1, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    /** Wie giftScenario: Streit-Zug (♠3 -> gegnerischer ♠4) und ruhiger Zug (♥7 -> ♠8). */
    private fun streitScenario() {
        game.foundations[0].cards.add(card(Suit.PIK, 1, 0))
        game.tableau[0].cards.add(card(Suit.PIK, 2, 0))
        game.tableau[0].cards.add(card(Suit.PIK, 3, 0))
        game.tableau[1].cards.add(card(Suit.HERZ, 4, 0))
        game.tableau[2].cards.add(card(Suit.PIK, 8, 0))
        for (i in 3 until game.tableau.size) game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        game.hands[1].cards.add(card(Suit.HERZ, 7, 1))
        game.reserves[1].cards.add(card(Suit.HERZ, 13, 1))
        game.reserves[0].cards.add(card(Suit.PIK, 4, 0))
    }

    /** BestMoveAndAlternatives: ♠King (Hand) -> Ass-Stapel ist der beste Zug. */
    private fun alternativesScenario(g: Game) {
        // Statistiktests prüfen die Policy-Auswahl ohne Pflichtzug-Erzwingung.
        g.rules = g.rules.copy(stoppRuleEnabled = false)
        g.foundations[0].cards.add(card(Suit.PIK, 12, 0))
        g.hands[1].cards.add(card(Suit.PIK, 13, 1))
        g.reserves[1].cards.add(card(Suit.HERZ, 7, 1))
        g.hands[0].cards.add(card(Suit.KARO, 1, 0))
    }

    @Test
    fun testEasyNeverTargetsOpponentPiles() {
        streitScenario()
        var sawPlay = false
        for (seed in 0L until 100L) {
            val action = AiPlayer(1, AiDifficulty.EASY, seed).chooseAction(game)
            if (action is AiAction.Play) {
                sawPlay = true
                assertTrue(
                    "EASY darf nie auf gegnerische Stapel ziehen (seed=$seed)",
                    action.to.owner < 0 || action.to.owner == 1
                )
            }
        }
        assertTrue("Szenario muss überhaupt Züge erlauben", sawPlay)
    }

    @Test
    fun testEasyEnforcesMandatoryFoundationMove() {
        // Verdeckte Reserve-Top + offener P1-Pflichtzug (♦2 auf ♦A) + Stopp-Regel:
        // EASY bleibt strategisch einfach, übersieht aber keine Pflichtzüge.
        game.foundations[0].cards.add(card(Suit.KARO, 1, 0))
        game.tableau[0].cards.add(card(Suit.KARO, 2, 0))
        game.reserves[1].cards.add(card(Suit.HERZ, 9, 1, false))
        game.hands[0].cards.add(card(Suit.PIK, 5, 0))
        val easyAction = AiPlayer(1, AiDifficulty.EASY, 1L).chooseAction(game)
        assertTrue("EASY spielt den Pflichtzug", easyAction is AiAction.Play)
        easyAction as AiAction.Play
        assertSame(game.tableau[0], easyAction.from)
        assertSame(game.foundations[0], easyAction.to)
        val mediumAction = AiPlayer(1, AiDifficulty.MEDIUM, 1L).chooseAction(game)
        assertTrue("Kontrolle: MEDIUM spielt den Pflichtzug", mediumAction is AiAction.Play)
    }

    @Test
    fun testEasyNeverClaimsStopp() {
        game.stoppClaimableFor = 0 // Gegner hat einen Pflichtzug übersehen
        assertFalse("EASY ruft nie Stopp", AiPlayer(1, AiDifficulty.EASY, 1L).claimStoppIfClaimable(game))
        // Kontrolle auf frischer Instanz: MEDIUM ruft weiterhin.
        val game2 = Game()
        game2.rules = game.rules
        for (pile in game2.allPiles) pile.cards.clear()
        game2.clearMoveHistory()
        game2.resetGameState()
        game2.currentPlayer = 1
        game2.stoppClaimableFor = 0
        assertTrue("Kontrolle: MEDIUM ruft weiterhin Stopp",
            AiPlayer(1, AiDifficulty.MEDIUM, 1L).claimStoppIfClaimable(game2))
    }

    @Test
    fun testEasyBestMoveChanceRemainsLearningFriendly() {
        alternativesScenario(game)
        var bestCount = 0
        for (seed in 0L until 1000L) {
            val action = AiPlayer(1, AiDifficulty.EASY, seed).chooseAction(game)
            assertTrue("EASY muss einen Zug wählen (seed=$seed)", action is AiAction.Play)
            action as AiAction.Play
            if (action.to === game.foundations[0]) bestCount++
        }
        // Default 65 % direkt bester Zug; die Zufallsauswahl kann ihn zusätzlich
        // treffen, soll aber weiterhin regelmässig suboptimale Züge erlauben.
        assertTrue("EASY soll meist, aber nicht immer den besten Zug wählen ($bestCount/1000)",
            bestCount in 500..999)
    }

    @Test
    fun testEasySameSeedReproducible() {
        fun build(): Game {
            val g = Game()
            g.rules = game.rules
            for (pile in g.allPiles) pile.cards.clear()
            g.clearMoveHistory()
            g.resetGameState()
            g.currentPlayer = 1
            alternativesScenario(g)
            return g
        }
        val g1 = build()
        val g2 = build()
        AiPlayer(1, AiDifficulty.EASY, 42L).takeTurn(g1)
        AiPlayer(1, AiDifficulty.EASY, 42L).takeTurn(g2)
        assertEquals("Gleicher Seed muss zur selben Zugfolge führen", boardKey(g1), boardKey(g2))
    }

    @Test
    fun testEasyFallsBackWhenNoPeacefulMove() {
        // Keine friedlichen Züge: Hand- und Reserve-Karte haben kein Ziel
        // außer der eigenen Ablage (die EasyAi nicht als Kandidaten zulässt).
        for (i in game.tableau.indices) game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        game.hands[1].cards.add(card(Suit.KARO, 5, 1))
        game.reserves[1].cards.add(card(Suit.HERZ, 13, 1))
        game.hands[0].cards.add(card(Suit.PIK, 1, 0))
        val action = AiPlayer(1, AiDifficulty.EASY, 1L).chooseAction(game)
        assertTrue("Ohne friedlichen Zug legt EASY auf die eigene Ablage", action is AiAction.Play)
        action as AiAction.Play
        assertSame("Ziel ist die eigene Ablage (Zugende)", game.wastes[1], action.to)
    }
}
