package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Property- und Szenario-Tests für die EXPERTE-KI ([AiDifficulty.EXPERTE]).
 *
 * Prüft über viele Zufallspartien und Regelvarianten:
 * - Jede EXPERTE-Aktion ist legal (canMove/canMoveSequence vor Ausführung).
 * - Kein übersehener Pflichtzug: Ist ein Ass-Stapel-Zug offen, spielt EXPERTE
 *   einen Foundation-Zug (oder einen Zug, der sofort gewinnt) – nie etwas
 *   anderes, das einen Stopp-Anspruch erzeugen würde.
 * - Nach keiner EXPERTE-Aktion ist ein Stopp-Anspruch gegen die KI offen.
 * - MUST_PLAY: offene spielbare Handkarte wird nie auf die eigene Ablage gelegt.
 * - wasteCardsPlayable=false: eigene Ablage wird nie als Quelle genutzt.
 * - Permutationsinvarianz über Zufallsstellungen.
 * - Simulationen verändern das reale Spiel nicht (serialize + Historie identisch).
 * - Determinismus (gleiches Seed -> gleiche Aktion) und Cache-Konsistenz.
 */
class AiExpertPropertyTest {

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

    private fun experte(seed: Long, lim: ExpertAiEngine.ExpertLimits = fastLimits) =
        AiPlayer(1, AiDifficulty.EXPERTE, seed, expertLimits = lim)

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

    /** Alle legalen Einzelzug-Paare des aktuellen Spielers. */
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

    /** Zufällige Mittelgame-Stellung: neues Spiel + [moves] Zufallszüge beider Spieler. */
    private fun randomPosition(seed: Long, moves: Int, rules: GameRules = GameRules()): Game {
        val g = Game()
        g.newGame(Random(seed))
        g.rules = rules
        val rng = Random(seed * 31 + 7)
        var n = 0
        while (n < moves && !g.isGameOver()) {
            val options = legalMoves(g)
            if (options.isNotEmpty()) {
                val (f, t) = options[rng.nextInt(options.size)]
                g.move(f, t)
            } else {
                val p = g.currentPlayer
                if (g.reserves[p].top?.faceUp == false) g.tapReserve(g.reserves[p])
                else g.tapHand(g.hands[p])
            }
            n++
        }
        return g
    }

    /** KI-Stellung: KI am Zug, Stopp-Zustand neutral. */
    private fun aiToMove(g: Game): Game {
        g.currentPlayer = 1
        g.stoppClaimableFor = null
        g.stoppHint = false
        return g
    }

    private fun cloneGame(g: Game): Game {
        val c = Game.emptyState()
        c.deserialize(g.serialize())
        return c
    }

    /** Permutiert die verdeckten gegnerischen Karten (faceDown, owner==0) untereinander. */
    private fun permuteHiddenOpponentCards(game: Game, rng: Random) {
        val hidden = mutableListOf<Pair<Pile, Int>>()
        for (pile in game.allPiles) {
            for ((i, c) in pile.cards.withIndex()) {
                if (!c.faceUp && c.owner == 0) hidden.add(pile to i)
            }
        }
        val identities = hidden.map { pos -> val c = pos.first.cards[pos.second]; c.suit to c.rank }.shuffled(rng)
        for (entry in hidden.zip(identities)) {
            val pos = entry.first
            val id = entry.second
            pos.first.cards[pos.second] = Card(id.first, id.second, 0, faceUp = false)
        }
    }

    private fun visibleSignature(game: Game): String = buildString {
        append("p=").append(game.currentPlayer).append(";s=").append(game.stoppClaimableFor)
        for (pile in game.allPiles) {
            append('|').append(pile.type.ordinal).append(':').append(pile.owner).append('[')
            for (c in pile.cards) {
                if (c.faceUp || c.owner == 1) append("${c.suit.name}${c.rank}${c.owner}+,")
                else append("?,")
            }
            append(']')
        }
    }

    // ========== 1. Pflichtzug-Priorität über Zufallsstellungen ==========

    @Test
    fun testFoundationMoveNeverSkippedWhileOpen() {
        var checked = 0
        for (seed in 1L..5L) {
            val g = randomPosition(seed, (20 + seed % 30).toInt())
            if (g.isGameOver()) continue
            // Offenen Ass-Stapel-Zug für die KI sicherstellen: erste freie Quelle
            // mit offener Top nehmen und den passenden Vorgänger auf einen leeren
            // Ass-Stapel legen (Ass auf leeren Stapel geht von allein).
            if (!g.hasFoundationMove(1)) {
                val src = g.tableau.firstOrNull { it.top?.faceUp == true }
                    ?: listOf(g.hands[1], g.reserves[1], g.wastes[1]).firstOrNull { it.top?.faceUp == true }
                val f = g.foundations.firstOrNull { it.cards.isEmpty() }
                if (src != null && f != null && src.top!!.rank > 1) {
                    f.cards.add(card(src.top!!.suit, src.top!!.rank - 1, 0))
                }
            }
            if (!g.hasFoundationMove(1) || g.isGameOver()) continue
            aiToMove(g)
            g.vsAi = true
            val ai = experte(seed)
            var steps = 0
            while (g.currentPlayer == 1 && !g.isGameOver() && steps < 40) {
                steps++
                if (g.rules.stoppRuleEnabled && g.hasFoundationMove(1)) {
                        val action = ai.chooseAction(g)
                        // Simuliert auf einer Kopie, ob der Zug sofort gewinnt (dann ist
                        // kein Stopp mehr möglich – computeStoppClaimableFor greift nicht).
                        val sim = cloneGame(g)
                        val wins = when (action) {
                            is AiAction.Play -> {
                                sim.move(sim.allPiles[g.allPiles.indexOf(action.from)],
                                    sim.allPiles[g.allPiles.indexOf(action.to)])
                                sim.winner == 1
                            }
                            is AiAction.PlaySequence -> {
                                sim.moveSequence(sim.allPiles[g.allPiles.indexOf(action.from)],
                                    action.startIndex, sim.allPiles[g.allPiles.indexOf(action.to)])
                                sim.winner == 1
                            }
                            else -> false
                        }
                        assertTrue(
                            "Pflichtzug offen, aber EXPERTE wählte ${actionKey(g, action)} " +
                                "(kein Foundation-Zug, kein sofortiger Gewinn)",
                            (action is AiAction.Play && action.to.type == PileType.FOUNDATION) || wins
                        )
                        checked++
                    }
                    val action = ai.chooseAction(g)
                    when (action) {
                        is AiAction.Play -> {
                            assertTrue(g.canMove(action.from, action.to))
                            assertTrue(g.move(action.from, action.to))
                        }
                        is AiAction.PlaySequence -> {
                            assertTrue(g.canMoveSequence(action.from, action.startIndex, action.to))
                            assertTrue(g.moveSequence(action.from, action.startIndex, action.to))
                        }
                        is AiAction.TapHand -> g.tapHand(g.hands[1])
                        is AiAction.TapReserve -> assertTrue(g.tapReserve(g.reserves[1]))
                        AiAction.None -> break
                    }
                    assertNotEquals("Stopp-Anspruch gegen EXPERTE nach eigener Aktion", 1, g.stoppClaimableFor)
            }
        }
        assertTrue("Zu wenige Pflichtzug-Situationen geprüft ($checked)", checked >= 3)
    }

    // ========== 2. Legalität + Regeln über viele Partien mit Regelvarianten ==========

    @Test
    fun testLegalAndRuleCompliantAcrossRuleVariants() {
        // Repräsentative Teilmenge der Regelvarianten: Default (MUST_PLAY,
        // Stopp-Regel an), Folgen + Ablage nicht spielbar, sowie die
        // kombinierte Variante (Folgen, Ablage zu, Hand frei, Stopp aus).
        val variants = listOf(
            GameRules(),
            GameRules(sequenceMovesEnabled = true, wasteCardsPlayable = false),
            GameRules(sequenceMovesEnabled = true, wasteCardsPlayable = false,
                handCardRule = HandCardRuleOption.FREE, autoRevealReserveTop = true)
        )
        var aiActions = 0
        for ((vi, rules) in variants.withIndex()) {
            for (gameSeed in listOf(11L, 12L)) {
                val g = Game()
                g.newGame(Random(gameSeed + vi * 1000))
                g.rules = rules
                g.vsAi = true
                val ai = experte(100L + vi, fastLimits)
                val humanRng = Random(500L + gameSeed + vi)
                var steps = 0
                while (!g.isGameOver() && steps < 40) {
                    steps++
                    if (g.currentPlayer == 1) {
                        if (g.stoppClaimableFor == 0) {
                            assertTrue("EXPERTE muss Stopp rufen", ai.claimStoppIfClaimable(g))
                            continue
                        }
                        val action = ai.chooseAction(g)
                        assertTrue("None im laufenden Spiel", action !is AiAction.None)
                        when (action) {
                            is AiAction.Play -> {
                                assertTrue(
                                    "Illegale EXPERTE-Aktion (Variante $vi): ${actionKey(g, action)}",
                                    g.canMove(action.from, action.to)
                                )
                                if (rules.handCardRule == HandCardRuleOption.MUST_PLAY && g.mustPlayHandCard()) {
                                    assertFalse(
                                        "MUST_PLAY verletzt: Handkarte auf eigene Ablage (Variante $vi)",
                                        action.from === g.hands[1] && action.to === g.wastes[1]
                                    )
                                }
                                if (!rules.wasteCardsPlayable) {
                                    assertFalse(
                                        "wasteCardsPlayable=false: Ablage als Quelle genutzt (Variante $vi)",
                                        action.from === g.wastes[1]
                                    )
                                }
                                assertTrue(g.move(action.from, action.to))
                            }
                            is AiAction.PlaySequence -> {
                                assertTrue(
                                    "Illegale EXPERTE-Sequenz (Variante $vi)",
                                    g.canMoveSequence(action.from, action.startIndex, action.to)
                                )
                                assertTrue(g.moveSequence(action.from, action.startIndex, action.to))
                            }
                            is AiAction.TapHand -> g.tapHand(g.hands[1])
                            is AiAction.TapReserve -> assertTrue(g.tapReserve(g.reserves[1]))
                            AiAction.None -> {}
                        }
                        aiActions++
                        if (rules.stoppRuleEnabled) {
                            assertNotEquals("Stopp-Anspruch gegen EXPERTE (Variante $vi)", 1, g.stoppClaimableFor)
                        }
                    } else {
                        // Menschliche Policy: Zug gelegentlich beenden / Hand aufdecken
                        val hand = g.hands[0]
                        val waste = g.wastes[0]
                        if (hand.top?.faceUp == true && g.canMove(hand, waste) && humanRng.nextBoolean()) {
                            g.move(hand, waste)
                        } else if (hand.top?.faceUp == false && humanRng.nextBoolean()) {
                            g.tapHand(hand)
                        } else {
                            val options = legalMoves(g)
                            if (options.isNotEmpty()) {
                                val (f, t) = options[humanRng.nextInt(options.size)]
                                g.move(f, t)
                            } else if (g.reserves[0].top?.faceUp == false) g.tapReserve(g.reserves[0])
                            else g.tapHand(g.hands[0])
                        }
                    }
                }
            }
        }
        assertTrue("Zu wenige KI-Aktionen geprüft ($aiActions)", aiActions > 10)
    }

    // ========== 3. Permutationsinvarianz über Zufallsstellungen ==========

    @Test
    fun testPermutationInvarianceAcrossRandomPositions() {
        var compared = 0
        for (seed in 21L..36L) {
            val g1 = aiToMove(randomPosition(seed, 18))
            if (g1.isGameOver()) continue
            val g2 = cloneGame(g1)
            permuteHiddenOpponentCards(g2, Random(seed * 7 + 1))
            assertEquals(visibleSignature(g1), visibleSignature(g2))
            val a1 = experte(seed).chooseAction(g1)
            val a2 = experte(seed).chooseAction(g2)
            assertEquals(
                "Permutation der verdeckten gegnerischen Karten änderte die Entscheidung (seed=$seed)",
                actionKey(g1, a1), actionKey(g2, a2)
            )
            compared++
        }
        assertTrue("Zu wenige Stellungen verglichen ($compared)", compared >= 8)
    }

    // ========== 4. Simulation verändert das reale Spiel nicht ==========

    @Test
    fun testSimulationDoesNotMutateRealGame() {
        for (seed in 41L..46L) {
            val g = aiToMove(randomPosition(seed, 22))
            if (g.isGameOver()) continue
            val before = g.serialize()
            val historySize = g.moveHistory.size
            val ai = experte(seed)
            ai.chooseAction(g)
            ai.expert.rootValues(g)
            ai.chooseAction(g)
            assertEquals("Realer Spielzustand darf durch die Suche nicht verändert werden", before, g.serialize())
            assertEquals("Historie darf durch die Suche nicht verändert werden", historySize, g.moveHistory.size)
        }
    }

    // ========== 5. Determinismus und Cache-Konsistenz ==========

    @Test
    fun testSameSeedSameDecisionAcrossEngines() {
        for (seed in 51L..56L) {
            val g = aiToMove(randomPosition(seed, 20))
            if (g.isGameOver()) continue
            val a1 = experte(999L).chooseAction(g)
            val g2 = cloneGame(g)
            val a2 = experte(999L).chooseAction(g2)
            assertEquals(actionKey(g, a1), actionKey(g2, a2))
        }
    }

    @Test
    fun testRootValuesStableAcrossRepeatedCalls() {
        val g = aiToMove(randomPosition(61L, 20))
        val ai = experte(77L, ExpertAiEngine.ExpertLimits(
            maxTimeMs = 1500, maxNodes = 6000, maxTranspositions = 20000,
            maxDepth = 40, determinizations = 8, fullPermutationLimit = 5
        ))
        val roots1 = ai.expert.rootValues(g)
        val roots2 = ai.expert.rootValues(g)
        assertEquals(roots1.size, roots2.size)
        for (i in roots1.indices) {
            assertEquals(actionKey(g, roots1[i].first), actionKey(g, roots2[i].first))
            assertEquals("Cache muss identische Werte liefern", roots1[i].second, roots2[i].second, 0.0)
        }
    }

    // ========== 6. Gezielte Szenarien ==========

    @Test
    fun testReserveRevealNotPlayedBeforeOpenFoundationMove() {
        // autoRevealReserveTop=false: Reserve-Top verdeckt. Tableau-Pflichtzug (P1)
        // offen – TapReserve würde einen Stopp-Anspruch erzeugen und ist verboten.
        val g = freshGame()
        g.rules = GameRules(autoRevealReserveTop = false)
        g.foundations[0].cards.add(card(Suit.HERZ, 5, 0))
        g.tableau[0].cards.add(card(Suit.HERZ, 6, 0))
        g.reserves[1].cards.add(card(Suit.PIK, 9, 1, faceUp = false))
        g.hands[0].cards.add(card(Suit.KARO, 3, 0, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(3L)
        val action = ai.chooseAction(g)
        assertTrue("Erwartet Foundation-Zug, got ${actionKey(g, action)}", action is AiAction.Play)
        action as AiAction.Play
        assertEquals(PileType.FOUNDATION, action.to.type)
        assertEquals(g.tableau[0], action.from)
    }

    @Test
    fun testWasteFoundationMovePlayedWhenRuleOn_AndNeverWhenOff() {
        // wasteCardsPlayable=true: P2-Pflichtzug aus der Ablage muss gespielt werden.
        val g = freshGame()
        g.rules = GameRules(wasteCardsPlayable = true)
        g.foundations[0].cards.add(card(Suit.HERZ, 10, 0))
        g.wastes[1].cards.add(card(Suit.HERZ, 11, 1))
        g.reserves[1].cards.add(card(Suit.KREUZ, 2, 1, faceUp = false))
        g.hands[0].cards.add(card(Suit.PIK, 3, 0, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(4L)
        val action = ai.chooseAction(g)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertEquals(g.wastes[1], action.from)
        assertEquals(PileType.FOUNDATION, action.to.type)

        // wasteCardsPlayable=false: Ablage ist keine Quelle – EXPERTE darf nicht von dort ziehen.
        val g2 = freshGame()
        g2.rules = GameRules(wasteCardsPlayable = false)
        g2.foundations[0].cards.add(card(Suit.HERZ, 10, 0))
        g2.wastes[1].cards.add(card(Suit.HERZ, 11, 1))
        g2.reserves[1].cards.add(card(Suit.KREUZ, 2, 1, faceUp = false))
        g2.hands[0].cards.add(card(Suit.PIK, 3, 0, faceUp = false))
        g2.currentPlayer = 1
        val ai2 = experte(4L)
        val action2 = ai2.chooseAction(g2)
        if (action2 is AiAction.Play) {
            assertFalse("wasteCardsPlayable=false: Ablage als Quelle", action2.from === g2.wastes[1])
        }
        if (action2 is AiAction.PlaySequence) {
            assertFalse("wasteCardsPlayable=false: Ablage als Quelle", action2.from === g2.wastes[1])
        }
    }

    @Test
    fun testForcedWinWithinOneTurnMultipleFoundationMoves() {
        // KI kann in einem Zug zwei Karten auf den Ass-Stapel legen und gewinnt.
        val g = freshGame()
        g.foundations[0].cards.add(card(Suit.HERZ, 2, 1))
        g.hands[1].cards.add(card(Suit.HERZ, 3, 1))
        g.reserves[1].cards.add(card(Suit.HERZ, 4, 1))
        g.hands[0].cards.add(card(Suit.PIK, 5, 0, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(8L)
        ai.takeTurn(g)
        assertEquals("Sieg innerhalb eines Zuges erwartet", 1, g.winner)
        assertTrue(g.isGameOver())
    }

    @Test
    fun testChooseActionReturnsNoneWhenNotAiTurnOrGameOver() {
        val g = aiToMove(randomPosition(71L, 10))
        val ai = experte(1L)
        g.currentPlayer = 0
        assertEquals(AiAction.None, ai.chooseAction(g))
        g.currentPlayer = 1
        g.winner = 1
        assertEquals(AiAction.None, ai.chooseAction(g))
    }

    @Test
    fun testStoppClaimThenAiMustNotLeaveClaimItself() {
        // Mensch hat Pflichtzug liegen lassen -> EXPERTE klopft; danach darf die
        // EXPERTE selbst keinen Stopp-Anspruch erzeugen.
        val g = freshGame()
        g.tableau[0].cards.add(card(Suit.HERZ, 1, 0))   // P1 für Spieler 0 offen
        g.hands[0].cards.add(card(Suit.PIK, 9, 0))
        g.hands[1].cards.add(card(Suit.KARO, 4, 1, faceUp = false))
        g.currentPlayer = 1
        g.stoppClaimableFor = 0

        val ai = experte(6L)
        assertTrue(ai.claimStoppIfClaimable(g))
        assertEquals(1, g.currentPlayer)
        // Jetzt ist die KI am Zug – sie darf keinen eigenen Stopp-Anspruch erzeugen.
        var steps = 0
        while (g.currentPlayer == 1 && !g.isGameOver() && steps < 30) {
            steps++
            val action = ai.chooseAction(g)
            when (action) {
                is AiAction.Play -> {
                    assertTrue(g.canMove(action.from, action.to))
                    assertTrue(g.move(action.from, action.to))
                }
                is AiAction.PlaySequence -> {
                    assertTrue(g.canMoveSequence(action.from, action.startIndex, action.to))
                    assertTrue(g.moveSequence(action.from, action.startIndex, action.to))
                }
                is AiAction.TapHand -> g.tapHand(g.hands[1])
                is AiAction.TapReserve -> assertTrue(g.tapReserve(g.reserves[1]))
                AiAction.None -> break
            }
            assertNotEquals(1, g.stoppClaimableFor)
        }
    }
}
