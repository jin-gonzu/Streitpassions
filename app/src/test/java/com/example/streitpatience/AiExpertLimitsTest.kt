package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.random.Random

/**
 * Tests für Limit-Verhalten, Heuristik-Grenzfälle und Fortschrittslogik der EXPERTE-KI:
 *
 * - Zeitlimit 0 (maxTimeMs = -1): jeder Wurzelwert ist exakt Terminal- bzw.
 *   Heuristikwert des Folgezustands (reproduzierbar nachgerechnet).
 * - Gewählte Aktion ist (bis zur Fortschritts-Toleranz) Argmax der Wurzelwerte.
 * - Determinisierungen: 0 verdeckte Karten -> 1, 1 verdeckte -> 1! = 1.
 * - Fortschrittsklasse: bei wertgleichen Aktionen wird Aufdecken (TapHand) einem
 *   Tableau-Shuffle vorgezogen.
 * - MUST_PLAY: offene spielbare Handkarte sperrt alle anderen Quellen.
 * - AiPlayer(EXPERTE) delegiert wirklich an die ExpertAiEngine.
 * - Zeitlimit wird eingehalten.
 * - EXPERTE nutzt keine Phasen-Schwellwerte (intern deaktiviert).
 */
class AiExpertLimitsTest {

    private fun card(suit: Suit, rank: Int, owner: Int, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    private fun experte(
        seed: Long,
        lim: ExpertAiEngine.ExpertLimits = ExpertAiEngine.ExpertLimits()
    ) = AiPlayer(1, AiDifficulty.EXPERTE, seed, expertLimits = lim)

    private fun freshGame(): Game {
        val game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        return game
    }

    private fun actionKey(game: Game, action: AiAction): String = when (action) {
        is AiAction.Play ->
            "Play:${game.allPiles.indexOf(action.from)}:${game.allPiles.indexOf(action.to)}"
        is AiAction.PlaySequence ->
            "Seq:${game.allPiles.indexOf(action.from)}:${action.startIndex}:${game.allPiles.indexOf(action.to)}"
        AiAction.TapHand -> "TapHand"
        AiAction.TapReserve -> "TapReserve"
        AiAction.None -> "None"
    }

    private fun cloneGame(g: Game): Game {
        val c = Game.emptyState()
        c.deserialize(g.serialize())
        return c
    }

    private fun rest(g: Game, p: Int): Int =
        g.hands[p].cards.size + g.wastes[p].cards.size + g.reserves[p].cards.size

    /** Exakte Nachbildung der Engine-Heuristik (siehe ExpertAiEngine.heuristic). */
    private fun expectedHeuristic(g: Game, player: Int): Double {
        val own = rest(g, player)
        val opp = rest(g, 1 - player)
        if (own == 0) return 1.0
        if (opp == 0) return 0.0
        return (0.5 + (opp - own) / 104.0).coerceIn(0.0, 1.0)
    }

    /** Exakter Erwartungswert bei Zeitlimit 0: Terminalwert, sonst Heuristik. */
    private fun expectedValueAtLimit0(sim: Game, player: Int): Double {
        sim.winner?.let { return if (it == player) 1.0 else 0.0 }
        if (sim.isDraw) return 0.0
        if (rest(sim, sim.currentPlayer) == 0) return if (sim.currentPlayer == player) 1.0 else 0.0
        return expectedHeuristic(sim, player)
    }

    // ========== 1. Zeitlimit 0 -> exakte Terminal-/Heuristikwerte ==========

    @Test
    fun testZeroTimeLimitYieldsExactHeuristicValues() {
        // Keine verdeckten gegnerischen Karten -> genau 1 Determinisierung,
        // damit die Erwartungswerte exakt nachgerechnet werden können.
        val g = freshGame()
        g.foundations[0].cards.add(card(Suit.HERZ, 2, 1))
        g.hands[1].cards.add(card(Suit.HERZ, 3, 1))          // spielbar auf ♥2
        g.reserves[1].cards.add(card(Suit.KREUZ, 7, 1, faceUp = false)) // Restkarte -> kein Sofortgewinn
        g.hands[0].cards.add(card(Suit.PIK, 9, 0))           // Gegner: 1 Restkarte, offen
        g.currentPlayer = 1

        val ai = experte(1L, ExpertAiEngine.ExpertLimits(
            maxTimeMs = -1, maxNodes = Int.MAX_VALUE, maxTranspositions = 100000,
            maxDepth = 40, determinizations = 4, fullPermutationLimit = 4
        ))
        val roots = ai.expert.rootValues(g)
        assertTrue(roots.isNotEmpty())

        for ((a, v) in roots) {
            val sim = cloneGame(g)
            val ok = when (a) {
                is AiAction.Play -> sim.move(
                    sim.allPiles[g.allPiles.indexOf(a.from)],
                    sim.allPiles[g.allPiles.indexOf(a.to)]
                )
                is AiAction.PlaySequence -> sim.moveSequence(
                    sim.allPiles[g.allPiles.indexOf(a.from)], a.startIndex,
                    sim.allPiles[g.allPiles.indexOf(a.to)]
                )
                AiAction.TapHand -> { sim.tapHand(sim.hands[sim.currentPlayer]); true }
                AiAction.TapReserve -> sim.tapReserve(sim.reserves[sim.currentPlayer])
                AiAction.None -> false
            }
            assertTrue("Aktion muss auf der Kopie ausführbar sein: ${actionKey(g, a)}", ok)
            val expected = expectedValueAtLimit0(sim, 1)
            assertEquals("Wert bei Zeitlimit 0 falsch für ${actionKey(g, a)}", expected, v, 1e-9)
        }
    }

    // ========== 2. Gewählte Aktion ist (bis Toleranz) Argmax ==========

    @Test
    fun testChosenActionIsNearArgmax() {
        val lim = ExpertAiEngine.ExpertLimits(
            maxTimeMs = 60, maxNodes = 1500, maxTranspositions = 8000,
            maxDepth = 20, determinizations = 4, fullPermutationLimit = 4
        )
        for (seed in 1L..8L) {
            val g = Game()
            g.newGame(Random(seed))
            g.currentPlayer = 1
            g.stoppClaimableFor = null
            val ai = experte(seed, lim)
            val chosen = ai.chooseAction(g)
            val roots = ai.expert.lastRootValues
            assertTrue(roots.isNotEmpty())
            val maxV = roots.maxOf { it.second }
            val chosenEntry = roots.firstOrNull { actionKey(g, it.first) == actionKey(g, chosen) }
            assertTrue("Gewählte Aktion muss in den Wurzelwerten sein", chosenEntry != null)
            assertTrue(
                "Gewählte Aktion (${chosenEntry!!.second}) muss bis zur Fortschritts-Toleranz Argmax sein (max=$maxV)",
                chosenEntry.second >= maxV - 0.02
            )
        }
    }

    // ========== 3. Determinisierungs-Randfälle ==========

    @Test
    fun testZeroOrOneHiddenCardsYieldSingleDeterminization() {
        // 0 verdeckte gegnerische Karten
        val g0 = freshGame()
        g0.hands[1].cards.add(card(Suit.HERZ, 3, 1))
        g0.hands[0].cards.add(card(Suit.PIK, 9, 0)) // offen
        g0.currentPlayer = 1
        val ai0 = experte(2L, ExpertAiEngine.ExpertLimits(
            maxTimeMs = 200, maxNodes = 500, maxTranspositions = 1000,
            maxDepth = 8, determinizations = 8, fullPermutationLimit = 5))
        ai0.expert.rootValues(g0)
        assertEquals(1, ai0.expert.lastDeterminizationCount)

        // genau 1 verdeckte gegnerische Karte -> 1! = 1
        val g1 = freshGame()
        g1.hands[1].cards.add(card(Suit.HERZ, 3, 1))
        g1.hands[0].cards.add(card(Suit.PIK, 9, 0, faceUp = false))
        g1.currentPlayer = 1
        val ai1 = experte(3L, ExpertAiEngine.ExpertLimits(
            maxTimeMs = 200, maxNodes = 500, maxTranspositions = 1000,
            maxDepth = 8, determinizations = 8, fullPermutationLimit = 5))
        ai1.expert.rootValues(g1)
        assertEquals(1, ai1.expert.lastDeterminizationCount)
    }

    // ========== 4. Fortschrittsklasse: Aufdecken schlägt Shuffle ==========

    @Test
    fun testRevealPreferredOverTableauShuffleOnEqualValues() {
        // Tiefe 2 -> alle Werte heuristic-gleich (Shuffle ändert Rest nicht).
        // Dann muss die Fortschrittsklasse gewinnen: TapHand (2) vor Shuffle (1).
        val g = freshGame()
        g.tableau[0].cards.add(card(Suit.HERZ, 8, 0))
        g.tableau[1].cards.add(card(Suit.PIK, 9, 0))  // ♥8 -> ♠9 ist legaler Shuffle
        g.hands[1].cards.add(card(Suit.KREUZ, 5, 1, faceUp = false)) // verdeckt -> TapHand
        g.hands[0].cards.add(card(Suit.KARO, 4, 0, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(4L, ExpertAiEngine.ExpertLimits(
            maxTimeMs = 500, maxNodes = 2000, maxTranspositions = 5000,
            maxDepth = 2, determinizations = 2, fullPermutationLimit = 4
        ))
        val action = ai.chooseAction(g)
        assertEquals("Bei wertgleichen Aktionen muss aufgedeckt werden (TapHand), nicht geschuffelt",
            "TapHand", actionKey(g, action))
    }

    // ========== 5. MUST_PLAY sperrt andere Quellen ==========

    @Test
    fun testMustPlayRestrictsSourceToHand() {
        val g = freshGame()
        g.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        g.hands[1].cards.add(card(Suit.HERZ, 5, 1))   // offen, spielbar auf ♠6
        g.tableau[0].cards.add(card(Suit.PIK, 6, 0))  // ♥5 passt auf ♠6
        g.tableau[1].cards.add(card(Suit.HERZ, 7, 0)) // ♠6 könnte hierhin – aber Quelle gesperrt
        g.hands[0].cards.add(card(Suit.KARO, 4, 0, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(5L)
        val action = ai.chooseAction(g)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertEquals("MUST_PLAY: nur die Handkarte ist legale Quelle", g.hands[1], action.from)
        assertTrue(g.canMove(action.from, action.to))
    }

    // ========== 6. AiPlayer(EXPERTE) delegiert an die Engine ==========

    @Test
    fun testAiPlayerExperteDelegatesToEngine() {
        val g = Game()
        g.newGame(Random(42L))
        g.currentPlayer = 1
        g.stoppClaimableFor = null
        val lim = ExpertAiEngine.ExpertLimits(
            maxTimeMs = 60, maxNodes = 1000, maxTranspositions = 4000,
            maxDepth = 16, determinizations = 3, fullPermutationLimit = 4
        )
        val ai = experte(6L, lim)
        val viaPlayer = ai.chooseAction(g)
        val g2 = cloneGame(g)
        val viaEngine = experte(6L, lim).expert.chooseAction(g2)
        assertEquals(actionKey(g, viaPlayer), actionKey(g2, viaEngine))
    }

    // ========== 7. Zeitlimit wird eingehalten ==========

    @Test
    fun testTimeLimitRespectedOnFreshGame() {
        val g = Game()
        g.newGame(Random(7L))
        g.currentPlayer = 1
        g.stoppClaimableFor = null
        val ai = experte(7L, ExpertAiEngine.ExpertLimits(
            maxTimeMs = 50, maxNodes = 100000, maxTranspositions = 100000,
            maxDepth = 60, determinizations = 12, fullPermutationLimit = 5
        ))
        val start = System.currentTimeMillis()
        val action = ai.chooseAction(g)
        val elapsed = System.currentTimeMillis() - start
        assertTrue("Aktion erwartet", action !is AiAction.None)
        if (action is AiAction.Play) assertTrue(g.canMove(action.from, action.to))
        assertTrue("Zeitlimit grob eingehalten (elapsed=${elapsed}ms)", elapsed < 5000)
    }

    // ========== 8. EXPERTE nutzt keine Phasen-Schwellwerte ==========

    @Test
    fun testExpertePhaseThresholdsDisabled() {
        // EXPERTE arbeitet mit der Suche, nicht mit der Phasen-Heuristik:
        // Schwellwerte sind auf "deaktiviert" (100) gestellt.
        assertEquals(100, AiDifficulty.EXPERTE.defaultLeadThreshold)
        assertEquals(100, AiDifficulty.EXPERTE.defaultTrailThreshold)
        // EASY/MEDIUM/HARD unverändert
        assertTrue(AiDifficulty.HARD.defaultLeadThreshold < 100)
        assertTrue(AiDifficulty.MEDIUM.defaultLeadThreshold < 100)
        assertEquals(100, AiDifficulty.EASY.defaultLeadThreshold)
    }
}
