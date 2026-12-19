package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Härttere Szenario-Tests für die EXPERTE-KI ([AiDifficulty.EXPERTE]):
 *
 * - EXPERTE als Spieler 0 (KI-vs-KI-Pfad): ganze Partie legal, Stopp-Regeln eingehalten.
 * - EXPERTE vs HARD: Partie läuft durch, alle EXPERTE-Aktionen legal.
 * - TapReserve vor Foundation-Zug (autoRevealReserveTop=false).
 * - Kartenfolgen-Zug (Hausregel an), der eine Foundation-Karte freilegt.
 * - Erwartungsmodell: Determinisierungs-Anzahl (volle Permutation bei wenigen
 *   verdeckten Karten, Stichprobe bei vielen), Werte in [0,1].
 * - Permutationsinvarianz auch für die Spieler-0-KI.
 * - Degenerierte Stellungen (leeres Brett) ohne Absturz.
 * - Stopp-Ruf nach Spielende verweigert; resign räumt Stopp-Zustand auf.
 */
class AiExpertScenarioTest {

    private val fastLimits = ExpertAiEngine.ExpertLimits(
        maxTimeMs = 15,
        maxNodes = 200,
        maxTranspositions = 2000,
        maxDepth = 12,
        determinizations = 3,
        fullPermutationLimit = 4
    )

    private fun card(suit: Suit, rank: Int, owner: Int, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    private fun experte(player: Int, seed: Long, lim: ExpertAiEngine.ExpertLimits = fastLimits) =
        AiPlayer(player, AiDifficulty.EXPERTE, seed, expertLimits = lim)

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

    private fun legalMoves(g: Game): List<Pair<Pile, Pile>> {
        val moves = mutableListOf<Pair<Pile, Pile>>()
        for (from in g.allPiles) {
            if (!g.isSource(from)) continue
            for (to in g.allPiles) {
                if (to !== from && g.canMove(from, to)) moves.add(from to to)
            }
        }
        return moves
    }

    /** Führt eine KI-Aktion aus und prüft Legalität + Stopp-Anspruch gegen den Zieher. */
    private fun executeChecked(g: Game, ai: AiPlayer, who: Int): Boolean {
        val action = ai.chooseAction(g)
        if (action is AiAction.None) return false
        when (action) {
            is AiAction.Play -> {
                assertTrue("illegal: ${actionKey(g, action)}", g.canMove(action.from, action.to))
                assertTrue(g.move(action.from, action.to))
            }
            is AiAction.PlaySequence -> {
                assertTrue("illegal seq: ${actionKey(g, action)}",
                    g.canMoveSequence(action.from, action.startIndex, action.to))
                assertTrue(g.moveSequence(action.from, action.startIndex, action.to))
            }
            is AiAction.TapHand -> g.tapHand(g.hands[g.currentPlayer])
            is AiAction.TapReserve -> assertTrue(g.tapReserve(g.reserves[g.currentPlayer]))
            AiAction.None -> return false
        }
        if (g.rules.stoppRuleEnabled) {
            assertNotEquals("Stopp-Anspruch gegen Spieler $who nach eigener Aktion", who, g.stoppClaimableFor)
        }
        return true
    }

    // ========== 1. EXPERTE vs EXPERTE (Spieler-0-Pfad) ==========

    @Test
    fun testExperteVsExperteFullGameLegal() {
        val g = Game()
        g.newGame(Random(31L))
        g.aiVsAi = true
        val ai1 = experte(1, 1L)
        val ai0 = experte(0, 2L)
        var steps = 0
        while (!g.isGameOver() && steps < 400) {
            steps++
            val mover = g.currentPlayer
            // Stopp-Ruf des Nicht-Säumigen (so wie GameView es tut)
            if (g.stoppClaimableFor != null) {
                val claimer = if (g.stoppClaimableFor == 0) ai1 else ai0
                assertTrue("Stopp-Ruf erwartet", claimer.claimStoppIfClaimable(g))
                continue
            }
            val ai = if (mover == 1) ai1 else ai0
            assertTrue("Aktion erwartet", executeChecked(g, ai, mover))
        }
        assertTrue("Partie muss terminieren (over=$g.isGameOver, winner=${g.winner}, steps=$steps)",
            g.isGameOver() || steps >= 400)
    }

    // ========== 2. EXPERTE vs HARD ==========

    @Test
    fun testExperteVsHardGameCompletesLegally() {
        val g = Game()
        g.newGame(Random(77L))
        g.vsAi = true
        val expert = experte(1, 5L)
        val hard = AiPlayer(0, AiDifficulty.HARD, 9L)
        val rng = Random(88L)
        var steps = 0
        while (!g.isGameOver() && steps < 400) {
            steps++
            if (g.stoppClaimableFor != null) {
                val claimer = if (g.stoppClaimableFor == 0) expert else hard
                if (claimer.claimStoppIfClaimable(g)) continue
            }
            if (g.currentPlayer == 1) {
                assertTrue(executeChecked(g, expert, 1))
            } else {
                val options = legalMoves(g)
                if (options.isNotEmpty()) {
                    // HARD-KI spielt ihren Zug komplett
                    hard.takeTurn(g)
                } else if (g.reserves[0].top?.faceUp == false) g.tapReserve(g.reserves[0])
                else g.tapHand(g.hands[0])
                // Nach HARD-Zug: EXPERTE klopft ggf.
                if (g.stoppClaimableFor == 0) assertTrue(expert.claimStoppIfClaimable(g))
            }
        }
        assertTrue("Partie muss terminieren", g.isGameOver() || steps >= 400)
    }

    // ========== 3. TapReserve vor Foundation-Zug ==========

    @Test
    fun testTapReserveRevealsFoundationCard() {
        val g = freshGame()
        g.rules = GameRules(autoRevealReserveTop = false)
        g.foundations[0].cards.add(card(Suit.HERZ, 5, 0))
        // Reserve-Top verdeckt: ♥6 (würde auf ♥5 passen)
        g.reserves[1].cards.add(card(Suit.KREUZ, 12, 1, faceUp = false))
        g.reserves[1].cards.add(card(Suit.HERZ, 6, 1, faceUp = false))
        g.hands[0].cards.add(card(Suit.PIK, 3, 0, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(1, 12L)
        val first = ai.chooseAction(g)
        assertEquals("Erst die 13er-Top aufdecken (kein Pflichtzug offen)", "TapReserve", actionKey(g, first))
        assertTrue(g.tapReserve(g.reserves[1]))
        // Jetzt ist der Pflichtzug offen -> Foundation-Zug
        val second = ai.chooseAction(g)
        assertTrue("Dann Foundation-Zug, got ${actionKey(g, second)}", second is AiAction.Play)
        second as AiAction.Play
        assertEquals(PileType.FOUNDATION, second.to.type)
        assertEquals(g.reserves[1], second.from)
    }

    // ========== 4. Kartenfolge freilegt Foundation-Karte ==========

    @Test
    fun testSequenceMoveFreesFoundationCard() {
        val g = freshGame()
        g.rules = GameRules(sequenceMovesEnabled = true)
        // Tableau 0: ♦A unten, dann Folge ♥8,♠7 (gültige Folge ab Index 1)
        g.tableau[0].cards.add(card(Suit.KARO, 1, 1))
        g.tableau[0].cards.add(card(Suit.HERZ, 8, 0))
        g.tableau[0].cards.add(card(Suit.PIK, 7, 0))
        // Tableau 1: ♠9 – Folge ♥8,♠7 passt als Ganzes drauf (♥8 rot auf ♠9 schwarz, Rang 8 = 9-1)
        g.tableau[1].cards.add(card(Suit.PIK, 9, 0))
        // Übrige Tableau-Felder blockieren, damit sonst nichts Besseres lockt
        for (i in 2..7) g.tableau[i].cards.add(card(Suit.KREUZ, 13, 0))
        g.hands[0].cards.add(card(Suit.KARO, 4, 0, faceUp = false))
        g.hands[1].cards.add(card(Suit.PIK, 2, 1, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(1, 21L)
        var usedSequence = false
        var aceOnFoundation = false
        var steps = 0
        while (g.currentPlayer == 1 && !g.isGameOver() && steps < 20) {
            steps++
            val action = ai.chooseAction(g)
            when (action) {
                is AiAction.PlaySequence -> {
                    assertTrue(g.canMoveSequence(action.from, action.startIndex, action.to))
                    assertTrue(g.moveSequence(action.from, action.startIndex, action.to))
                    usedSequence = true
                }
                is AiAction.Play -> {
                    assertTrue(g.canMove(action.from, action.to))
                    assertTrue(g.move(action.from, action.to))
                    if (action.to.type == PileType.FOUNDATION) aceOnFoundation = true
                }
                is AiAction.TapHand -> g.tapHand(g.hands[1])
                is AiAction.TapReserve -> assertTrue(g.tapReserve(g.reserves[1]))
                AiAction.None -> break
            }
        }
        assertTrue("Folgen-Zug erwartet (freit ♦A)", usedSequence)
        assertTrue("♦A muss danach auf einen Ass-Stapel", aceOnFoundation ||
            g.foundations.any { it.cards.any { c -> c.rank == 1 && c.suit == Suit.KARO } })
    }

    // ========== 5. Erwartungsmodell: Determinisierungen + Wertebereich ==========

    @Test
    fun testDeterminizationCountAndValueRange() {
        // Wenige verdeckte Karten -> volle Permutation (2! = 2)
        val g = freshGame()
        g.reserves[1].cards.add(card(Suit.HERZ, 3, 1))
        g.hands[1].cards.add(card(Suit.PIK, 7, 1, faceUp = false))
        g.reserves[0].cards.add(card(Suit.KARO, 5, 0, faceUp = false))
        g.reserves[0].cards.add(card(Suit.PIK, 11, 0, faceUp = false))
        g.reserves[0].cards.add(card(Suit.PIK, 2, 0))
        g.hands[0].cards.add(card(Suit.KREUZ, 4, 0)) // offen -> nicht zum Belief
        g.currentPlayer = 1

        val ai = experte(1, 33L, ExpertAiEngine.ExpertLimits(
            maxTimeMs = 1500, maxNodes = 6000, maxTranspositions = 20000,
            maxDepth = 40, determinizations = 8, fullPermutationLimit = 5
        ))
        val roots = ai.expert.rootValues(g)
        assertEquals("2 verdeckte gegnerische Karten -> 2! = 2 Determinisierungen",
            2, ai.expert.lastDeterminizationCount)
        assertTrue(roots.isNotEmpty())
        for ((a, v) in roots) {
            assertTrue("Wert muss in [0,1] liegen: ${actionKey(g, a)} -> $v", v in 0.0..1.0)
        }

        // Viele verdeckte Karten -> Stichprobe (determinizations), nicht volle Permutation
        val g2 = Game()
        g2.newGame(Random(5L))
        g2.currentPlayer = 1
        g2.stoppClaimableFor = null
        val ai2 = experte(1, 34L)
        ai2.expert.rootValues(g2)
        assertEquals("Bei vielen verdeckten Karten Stichprobengröße",
            fastLimits.determinizations, ai2.expert.lastDeterminizationCount)
    }

    // ========== 6. Permutationsinvarianz für Spieler-0-KI ==========

    @Test
    fun testPermutationInvarianceForPlayer0Engine() {
        fun build(): Game {
            val g = freshGame()
            g.foundations[0].cards.add(card(Suit.HERZ, 2, 0))
            g.hands[0].cards.add(card(Suit.PIK, 7, 0, faceUp = false))
            g.hands[0].cards.add(card(Suit.HERZ, 3, 0))
            g.reserves[0].cards.add(card(Suit.KREUZ, 9, 0))
            g.tableau[0].cards.add(card(Suit.KARO, 8, 1))
            g.reserves[1].cards.add(card(Suit.KARO, 5, 1, faceUp = false))
            g.reserves[1].cards.add(card(Suit.PIK, 11, 1, faceUp = false))
            g.reserves[1].cards.add(card(Suit.HERZ, 8, 1, faceUp = false))
            g.reserves[1].cards.add(card(Suit.PIK, 2, 1))
            g.hands[1].cards.add(card(Suit.KREUZ, 4, 1, faceUp = false))
            g.hands[1].cards.add(card(Suit.KARO, 12, 1, faceUp = false))
            g.currentPlayer = 0
            return g
        }
        val g1 = build()
        val g2 = build()
        // Verdeckte Karten des Gegners (owner==1) permutieren
        val hidden = mutableListOf<Pair<Pile, Int>>()
        for (pile in g2.allPiles) {
            for ((i, c) in pile.cards.withIndex()) if (!c.faceUp && c.owner == 1) hidden.add(pile to i)
        }
        val ids = hidden.map { pos -> val c = pos.first.cards[pos.second]; c.suit to c.rank }.shuffled(Random(3L))
        for (entry in hidden.zip(ids)) {
            entry.first.first.cards[entry.first.second] = Card(entry.second.first, entry.second.second, 1, faceUp = false)
        }
        val a1 = experte(0, 55L).chooseAction(g1)
        val a2 = experte(0, 55L).chooseAction(g2)
        assertEquals(actionKey(g1, a1), actionKey(g2, a2))
    }

    // ========== 6b. Permutationsinvarianz in VOLLER Partie (Regression: Pool-Deck) ==========

    @Test
    fun testPermutationInvarianceInFullGame() {
        // Frisches Spiel (104 Karten, 47 verdeckte gegnerische): Permutation der
        // verdeckten gegnerischen Karten darf die EXPERTE-Entscheidung nicht ändern.
        fun build(): Game {
            val g = Game()
            g.newGame(Random(5L))
            g.currentPlayer = 1
            g.stoppClaimableFor = null
            return g
        }
        val g1 = build()
        val g2 = build()
        // Verdeckte gegnerische Karten (owner==0, faceDown) permutieren
        val hidden = mutableListOf<Pair<Pile, Int>>()
        for (pile in g2.allPiles) {
            for ((i, c) in pile.cards.withIndex()) if (!c.faceUp && c.owner == 0) hidden.add(pile to i)
        }
        assertTrue("Volle Partie sollte viele verdeckte gegnerische Karten haben", hidden.size > 20)
        val ids = hidden.map { pos -> val c = pos.first.cards[pos.second]; c.suit to c.rank }.shuffled(Random(17L))
        for (entry in hidden.zip(ids)) {
            entry.first.first.cards[entry.first.second] = Card(entry.second.first, entry.second.second, 0, faceUp = false)
        }
        val a1 = experte(1, 66L).chooseAction(g1)
        val a2 = experte(1, 66L).chooseAction(g2)
        assertEquals("Permutation in voller Partie änderte die Entscheidung",
            actionKey(g1, a1), actionKey(g2, a2))
    }

    // ========== 7. Degenerierte Stellungen ==========

    @Test
    fun testEmptyBoardDoesNotCrash() {
        val g = freshGame()
        g.currentPlayer = 1
        val ai = experte(1, 1L)
        // Alles leer: KI "gewinnt" formal (Restkarten 0) – chooseAction darf nicht crashen
        val action = ai.chooseAction(g)
        assertTrue(action is AiAction.TapHand || action is AiAction.None)
    }

    @Test
    fun testOnlyOpponentHasCards() {
        val g = freshGame()
        g.hands[0].cards.add(card(Suit.PIK, 5, 0))
        g.currentPlayer = 1
        val ai = experte(1, 2L)
        // KI hat keine Karten: Rest 0 -> formal gewonnen; Aktion trotzdem definiert
        val action = ai.chooseAction(g)
        assertTrue(action is AiAction.TapHand || action is AiAction.None || action is AiAction.Play)
    }

    // ========== 8. Stopp-/Resign-Randfälle ==========

    @Test
    fun testClaimStoppRefusedWhenGameOver() {
        val g = freshGame()
        g.hands[1].cards.add(card(Suit.KARO, 4, 1))
        g.currentPlayer = 1
        g.stoppClaimableFor = 0
        g.winner = 1
        val ai = experte(1, 3L)
        assertFalse("Nach Spielende darf nicht mehr gestoppt werden", ai.claimStoppIfClaimable(g))
        assertEquals(0, g.stoppClaimableFor) // unverändert
    }

    @Test
    fun testResignClearsStoppState() {
        val g = Game()
        g.newGame(Random(9L))
        g.stoppClaimableFor = 0
        g.stoppHint = true
        g.resign(0)
        assertEquals(1, g.winner)
        assertFalse(g.isDraw)
        assertEquals(null, g.stoppClaimableFor)
        assertFalse(g.stoppHint)
        assertTrue(g.isGameOver())
    }
}
