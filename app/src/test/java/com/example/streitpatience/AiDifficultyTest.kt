package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit-Tests für die Schwierigkeitsgrade des Computergegners (Issue #17).
 *
 * EASY und MEDIUM wählen per seeded Random; mit festem Seed sind ihre
 * Züge deterministisch und damit reproduzierbar testbar:
 * - EASY (fester Seed) spielt auf identischen Stellungen dieselbe Zugfolge
 * - HARD behält die bisherige bestMove-Logik (immer der beste Zug)
 * - EASY spielt absichtlich suboptimale Züge, MEDIUM mischt bester Zug
 *   und Zufallszug
 */
class AiDifficultyTest {
    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
    }

    private fun card(suit: Suit, rank: Int, owner: Int = 1, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    /**
     * Stellung mit einem klar besten Zug und mehreren schwächeren Kandidaten:
     * - Bester Zug (Score 99): König ♠ von der Hand auf den Ass-Stapel (Dame ♠)
     * - Schwächere Kandidaten (Score 69): eigene Karten (Hand und Dreizehner)
     *   auf die leeren Tableau-Felder
     */
    private fun bestMoveAndAlternatives() {
        game.foundations[0].cards.add(card(Suit.PIK, 12, 0))  // Dame ♠: König ♠ passt
        game.hands[1].cards.add(card(Suit.PIK, 13, 1))         // bester Zug: Ass-Stapel
        game.reserves[1].cards.add(card(Suit.HERZ, 7, 1))      // nur Tableau-Kandidaten
        // Spieler 0 hält eine Karte, damit die künstliche Stellung nicht als
        // Blockade (Unentschieden) gewertet wird
        game.hands[0].cards.add(card(Suit.KARO, 1, 0))
        game.currentPlayer = 1
    }

    /** Signatur des Spielzustands (ohne Zeitstempel) für Vergleich zweier Partien. */
    private fun stateSignature(g: Game): String = buildString {
        append("currentPlayer=${g.currentPlayer}")
        for (p in g.allPiles) {
            append("|${p.type}/${p.owner}:")
            for (c in p.cards) append("${c.suit.name}${c.rank}${if (c.faceUp) "+" else "-"},")
        }
    }

    // ========== HARD: bisherige bestMove-Logik ==========

    @Test
    fun testHard_AlwaysPicksBestFoundationMove() {
        bestMoveAndAlternatives()
        for (seed in 0L..9L) {
            val ai = AiPlayer(1, AiDifficulty.HARD, seed)
            val action = ai.chooseAction(game)
            assertTrue("HARD muss einen Zug wählen (seed=$seed)", action is AiAction.Play)
            action as AiAction.Play
            assertSame("HARD muss von der Hand spielen (seed=$seed)", game.hands[1], action.from)
            assertSame("HARD muss auf den Ass-Stapel spielen (seed=$seed)", game.foundations[0], action.to)
        }
    }

    @Test
    fun testHard_IgnoresSeed() {
        bestMoveAndAlternatives()
        for (seed in listOf(0L, 1L, 42L, 999L)) {
            val action = AiPlayer(1, AiDifficulty.HARD, seed).chooseAction(game)
            val actionDefault = AiPlayer(1, AiDifficulty.HARD).chooseAction(game)
            assertEquals("HARD darf das Seed ignorieren (seed=$seed)", action, actionDefault)
        }
    }

    // ========== EASY: reproduzierbar und absichtlich suboptimal ==========

    @Test
    fun testEasy_SameSeedPlaysIdenticalMoveSequence() {
        for (seed in listOf(1L, 42L, 987654321L)) {
            // Zwei identische Stellungen, gleicher Seed: gleiche Zugfolge
            setUp()
            bestMoveAndAlternatives()
            val game1 = game
            val ai1 = AiPlayer(1, AiDifficulty.EASY, seed)
            setUp()
            bestMoveAndAlternatives()
            val game2 = game
            val ai2 = AiPlayer(1, AiDifficulty.EASY, seed)
            assertEquals(
                "Gleicher Seed muss identische Ausgangslage ergeben",
                stateSignature(game1), stateSignature(game2)
            )
            ai1.takeTurn(game1)
            ai2.takeTurn(game2)
            assertEquals(
                "EASY mit festem Seed muss reproduzierbar spielen (seed=$seed)",
                stateSignature(game1), stateSignature(game2)
            )
        }
    }

    @Test
    fun testEasy_SometimesPicksSuboptimalMove() {
        bestMoveAndAlternatives()
        var suboptimal = false
        var best = false
        for (seed in 0L until 100L) {
            val action = AiPlayer(1, AiDifficulty.EASY, seed).chooseAction(game)
            assertTrue("EASY muss einen Zug wählen (seed=$seed)", action is AiAction.Play)
            action as AiAction.Play
            if (action.to === game.foundations[0]) best = true else suboptimal = true
        }
        assertTrue("EASY muss mindestens einmal den besten Zug wählen", best)
        assertTrue("EASY muss mindestens einmal bewusst suboptimal ziehen", suboptimal)
    }

    // ========== MEDIUM: Mischung aus bestem Zug und Zufallszug ==========

    @Test
    fun testMedium_MixesBestAndRandomMoves() {
        bestMoveAndAlternatives()
        var bestCount = 0
        var randomCount = 0
        for (seed in 0L until 100L) {
            val action = AiPlayer(1, AiDifficulty.MEDIUM, seed).chooseAction(game)
            assertTrue("MEDIUM muss einen Zug wählen (seed=$seed)", action is AiAction.Play)
            action as AiAction.Play
            if (action.to === game.foundations[0]) bestCount++ else randomCount++
        }
        assertTrue("MEDIUM muss den besten Zug mindestens einmal wählen ($bestCount/100)", bestCount > 0)
        assertTrue("MEDIUM muss mindestens einen Zufallszug wählen ($randomCount/100)", randomCount > 0)
    }

    // ========== Stufen unterscheiden sich ==========

    @Test
    fun testEasyDiffersFromHardAtLeastOnce() {
        bestMoveAndAlternatives()
        var differs = false
        for (seed in 0L until 100L) {
            val easy = AiPlayer(1, AiDifficulty.EASY, seed).chooseAction(game) as AiAction.Play
            val hard = AiPlayer(1, AiDifficulty.HARD, seed).chooseAction(game) as AiAction.Play
            if (easy.from !== hard.from || easy.to !== hard.to) {
                differs = true
                break
            }
        }
        assertTrue("EASY muss sich von HARD unterscheiden", differs)
    }

    @Test
    fun testEasyAndMediumProduceDifferentSequences() {
        bestMoveAndAlternatives()
        val game1 = game
        setUp()
        bestMoveAndAlternatives()
        // Feste Seeds, unter denen die Zugfolgen nachweislich auseinandergehen
        AiPlayer(1, AiDifficulty.EASY, 7L).takeTurn(game1)
        AiPlayer(1, AiDifficulty.MEDIUM, 7L).takeTurn(game)
        assertNotEquals(
            "EASY und MEDIUM müssen unterscheidbare Zugfolgen haben",
            stateSignature(game1), stateSignature(game)
        )
    }

    // ========== AiDifficulty.parse (Persistenz-Helfer) ==========

    @Test
    fun testParse_KnownValues() {
        assertEquals(AiDifficulty.EASY, AiDifficulty.parse("EASY"))
        assertEquals(AiDifficulty.MEDIUM, AiDifficulty.parse("MEDIUM"))
        assertEquals(AiDifficulty.HARD, AiDifficulty.parse("HARD"))
    }

    @Test
    fun testParse_InvalidOrNullFallsBackToDefault() {
        assertEquals("null muss MEDIUM ergeben", AiDifficulty.MEDIUM, AiDifficulty.parse(null))
        assertEquals(
            "Kaputter Wert muss MEDIUM ergeben",
            AiDifficulty.MEDIUM, AiDifficulty.parse("Katastrophe")
        )
        assertEquals(
            "Expliziter Default greift",
            AiDifficulty.HARD, AiDifficulty.parse("unsinn", AiDifficulty.HARD)
        )
        assertFalse("Apostroph-Verwechslung ist kein gültiger Wert", AiDifficulty.parse("easy") === AiDifficulty.EASY)
    }
}
