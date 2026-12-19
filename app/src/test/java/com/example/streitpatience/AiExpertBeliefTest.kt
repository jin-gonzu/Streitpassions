package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Tests für das Informationsmodell der EXPERTE-KI (Belief über verdeckte Karten):
 *
 * - Eigene verdeckte Karten (owner == KI) werden NIEMALS permutiert – die KI kennt
 *   sie vollständig. In jeder Determinisierung behalten sie ihre Identität.
 * - Verdeckte gegnerische Karten werden über alle Permutationen des Pools verteilt
 *   (bei 2 verdeckten Karten beide Reihenfolgen vertreten).
 * - Die KI nutzt das Wissen über eigene verdeckte Karten tatsächlich
 *   (verdecktes Ass auf dem Dreizehner -> aufdecken und auf Ass-Stapel spielen).
 * - Default-Limits sind endlich (keine unbegrenzte Vollberechnung der Partie).
 * - executeNext gelingt zuverlässig über ein begrenztes Schrittfenster
 *   (echter API-Pfad, Anti-Freeze-Vertrag).
 * - stoppHint-Zustand (nach Stopp-Ruf) stört chooseAction nicht.
 * - Parse-Robustheit: kaputter gespeicherter Wert -> Default.
 */
class AiExpertBeliefTest {

    private val lim = ExpertAiEngine.ExpertLimits(
        maxTimeMs = 300, maxNodes = 3000, maxTranspositions = 10000,
        maxDepth = 20, determinizations = 6, fullPermutationLimit = 5
    )

    private fun card(suit: Suit, rank: Int, owner: Int, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    private fun experte(seed: Long, l: ExpertAiEngine.ExpertLimits = lim) =
        AiPlayer(1, AiDifficulty.EXPERTE, seed, expertLimits = l)

    private fun freshGame(): Game {
        val game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        return game
    }

    /** Stellung mit eigenen verdeckten + gegnerischen verdeckten Karten. */
    private fun beliefPosition(): Game {
        val g = freshGame()
        g.foundations[0].cards.add(card(Suit.HERZ, 2, 1))
        g.hands[1].cards.add(card(Suit.KREUZ, 5, 1, faceUp = false)) // eigene verdeckte
        g.hands[1].cards.add(card(Suit.HERZ, 3, 1))                    // eigene offene
        g.reserves[1].cards.add(card(Suit.PIK, 9, 1, faceUp = false))  // eigene verdeckte
        g.tableau[0].cards.add(card(Suit.KARO, 8, 0))
        // gegnerische verdeckte Karten:
        g.hands[0].cards.add(card(Suit.KARO, 5, 0, faceUp = false))
        g.hands[0].cards.add(card(Suit.PIK, 11, 0, faceUp = false))
        g.reserves[0].cards.add(card(Suit.PIK, 2, 0))
        g.currentPlayer = 1
        return g
    }

    /** Liest die Identitäten der verdeckten Karten (faceDown, owner==who) je Determinisierung. */
    private fun hiddenIdentities(det: Game, who: Int): List<String> {
        val out = mutableListOf<String>()
        for (pile in det.allPiles) {
            for (c in pile.cards) {
                if (!c.faceUp && c.owner == who) out.add("${c.suit.name}${c.rank}")
            }
        }
        return out.sorted()
    }

    // ========== 1. Eigene verdeckte Karten werden nie permutiert ==========

    @Test
    fun testOwnHiddenCardsNeverPermutedAcrossDeterminizations() {
        val g = beliefPosition()
        val ownHiddenBefore = hiddenIdentities(g, 1)
        assertEquals(listOf("KREUZ5", "PIK9"), ownHiddenBefore) // 2 eigene verdeckte

        val dets = experte(1L).expert.determinizationsForTest(g)
        assertTrue(dets.size >= 2)
        for (d in dets) {
            assertEquals("Eigene verdeckte Karten müssen in jeder Determinisierung identisch bleiben",
                ownHiddenBefore, hiddenIdentities(d, 1))
        }
    }

    // ========== 2. Verdeckte gegnerische Karten: alle Permutationen vertreten ==========

    @Test
    fun testHiddenOpponentCardsCoverAllPermutationOrders() {
        val g = beliefPosition()
        val oppHiddenBefore = hiddenIdentities(g, 0)
        assertEquals(listOf("KARO5", "PIK11"), oppHiddenBefore)

        val dets = experte(2L).expert.determinizationsForTest(g)
        assertEquals("2 verdeckte gegnerische Karten -> 2! = 2 Determinisierungen", 2, dets.size)
        // Gleiche Identitäts-Menge in jeder Determinisierung (aus dem Pool), aber beide
        // Reihenfolgen müssen vertreten sein.
        val perDet = dets.map { hiddenIdentities(it, 0) }
        assertTrue("Jede Determinisierung muss dieselbe Menge verdeckter Karten tragen",
            perDet.all { it == perDet[0] })
        assertEquals(oppHiddenBefore.size, perDet[0].size)
        fun rawOrder(det: Game): List<String> {
            val out = mutableListOf<String>()
            for (pile in det.allPiles) for (c in pile.cards) {
                if (!c.faceUp && c.owner == 0) out.add("${c.suit.name}${c.rank}")
            }
            return out
        }
        val orders = dets.map { rawOrder(it) }.toSet()
        assertEquals("Beide Permutationen müssen vorkommen", 2, orders.size)
    }

    // ========== 3. KI nutzt Wissen über eigene verdeckte Karten ==========

    @Test
    fun testEngineUsesKnowledgeOfOwnHiddenAce() {
        // Eigenes Dreizehner-Ass liegt verdeckt oben: EXPERTE deckt auf und spielt es
        // auf den leeren Ass-Stapel (kennt die Karte -> sicherer Pflichtzug nach Aufdecken).
        val g = freshGame()
        g.rules = GameRules(autoRevealReserveTop = false)
        g.reserves[1].cards.add(card(Suit.PIK, 7, 1, faceUp = false))
        g.reserves[1].cards.add(card(Suit.PIK, 1, 1, faceUp = false)) // verdecktes Ass oben
        g.hands[0].cards.add(card(Suit.KARO, 4, 0, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(3L)
        val a1 = ai.chooseAction(g)
        assertEquals("Verdecktes eigenes Ass oben -> erst aufdecken", "TapReserve",
            when (a1) { AiAction.TapReserve -> "TapReserve"; else -> "other:$a1" })
        assertTrue(g.tapReserve(g.reserves[1]))
        val a2 = ai.chooseAction(g)
        assertTrue("Dann Ass auf den Ass-Stapel", a2 is AiAction.Play)
        a2 as AiAction.Play
        assertEquals(PileType.FOUNDATION, a2.to.type)
        assertEquals(g.reserves[1], a2.from)
        assertTrue(g.canMove(a2.from, a2.to))
    }

    // ========== 4. Default-Limits sind endlich ==========

    @Test
    fun testDefaultLimitsAreBounded() {
        val d = ExpertAiEngine.ExpertLimits()
        assertTrue("Zeitlimit muss endlich sein", d.maxTimeMs in 1..5000)
        assertTrue("Knotenlimit muss endlich sein", d.maxNodes in 1..200000)
        assertTrue("Speicherlimit (TT) muss endlich sein", d.maxTranspositions in 1..200000)
        assertTrue("Tiefenlimit muss endlich sein", d.maxDepth in 1..200)
        assertTrue("Determinisierungen endlich", d.determinizations in 1..1000)
        assertTrue("Vollpermutations-Limit klein", d.fullPermutationLimit in 1..8)
    }

    // ========== 5. executeNext gelingt zuverlässig (echter API-Pfad) ==========

    @Test
    fun testExecuteNextAlwaysSucceedsForBoundedSteps() {
        // Anti-Freeze-Vertrag (Issue #50/#45): executeNext darf nie fehlschlagen,
        // solange der Zug läuft. Dass die EXPERTE ihren Zug von selbst beendet,
        // garantiert das Produkt nicht – GameView fängt das mit dem Sicherheitsnetz
        // (maxAiStepsPerTurn) ab. Deshalb begrenztes Schrittfenster ohne Zugende-
        // Assertion. Knotenlimit statt Zeitlimit -> deterministisch auf jeder
        // Maschine (maxTimeMs praktisch unbegrenzt, maxNodes bindet immer).
        for (seed in 1L..2L) {
            val g = Game()
            g.newGame(Random(seed))
            g.currentPlayer = 1
            g.stoppClaimableFor = null
            val ai = experte(seed, ExpertAiEngine.ExpertLimits(
                maxTimeMs = 60_000, maxNodes = 400, maxTranspositions = 2000,
                maxDepth = 16, determinizations = 1, fullPermutationLimit = 4
            ))
            var steps = 0
            while (g.currentPlayer == 1 && !g.isGameOver() && steps < 40) {
                steps++
                assertTrue("executeNext muss gelingen (seed=$seed, step=$steps)", ai.executeNext(g))
                if (g.rules.stoppRuleEnabled) assertNotEquals(1, g.stoppClaimableFor)
            }
            assertTrue("Testfenster muss Schritte ausführen (seed=$seed)", steps > 0)
        }
    }

    // ========== 6. stoppHint-Zustand stört chooseAction nicht ==========

    @Test
    fun testStoppHintStateDoesNotBreakChooseAction() {
        val g = freshGame()
        g.hands[1].cards.add(card(Suit.HERZ, 3, 1))
        g.foundations[0].cards.add(card(Suit.HERZ, 2, 1))
        g.hands[0].cards.add(card(Suit.KARO, 4, 0, faceUp = false))
        g.currentPlayer = 1
        g.stoppHint = true // Zustand nach einem Stopp-Ruf
        val ai = experte(4L)
        val action = ai.chooseAction(g)
        assertTrue(action !is AiAction.None)
        if (action is AiAction.Play) assertTrue(g.canMove(action.from, action.to))
    }

    // ========== 7. Parse-Robustheit ==========

    @Test
    fun testParseGarbageFallsBackToDefault() {
        assertEquals(AiDifficulty.MEDIUM, AiDifficulty.parse("EXPERTE "))
        assertEquals(AiDifficulty.MEDIUM, AiDifficulty.parse("experte"))
        assertEquals(AiDifficulty.MEDIUM, AiDifficulty.parse(""))
        assertEquals(AiDifficulty.EXPERTE, AiDifficulty.parse("EXPERTE", AiDifficulty.EXPERTE))
        assertEquals(AiDifficulty.HARD, AiDifficulty.parse("kaputt", AiDifficulty.HARD))
    }
}
