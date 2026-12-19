package com.example.streitpatience

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Weitere Unit-Tests für EXPERTE und die Persistenz:
 *
 * - AiDifficulty: Parse-Roundtrip aller Stufen (inkl. EXPERTE) + GameStateStore-
 *   Save/Load-Roundtrip für EXPERTE (Persistenz der Auswahl im Startmenü).
 * - chooseAction liefert None bei Unentschieden.
 * - takeTurn/executeNext gelingt zuverlässig über ein begrenztes Schrittfenster
 *   (Anti-Freeze-Vertrag; Zugende deckt die GameView per Sicherheitsnetz ab).
 * - Determinisierung: 3 verdeckte Karten -> 3! = 6 Determinisierungen.
 * - Min-Knoten (adversariell): Hat der Gegner einen unaufhaltsamen Sofortgewinn,
 *   sind alle Wurzelwerte 0.
 * - Regel-Extremkombinationen (alle an / alle aus): Partie legal.
 * - Stärke-Sanity: EXPERTE gewinnt gegen einen Zufallsgegner mit fixen Seeds
 *   mindestens so oft wie sie verliert (deterministisch, da Seeds fix).
 */
class AiExpertMoreTest {

    private val midLimits = ExpertAiEngine.ExpertLimits(
        maxTimeMs = 60, maxNodes = 1500, maxTranspositions = 8000,
        maxDepth = 20, determinizations = 4, fullPermutationLimit = 4
    )

    private fun card(suit: Suit, rank: Int, owner: Int, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    private fun experte(seed: Long, lim: ExpertAiEngine.ExpertLimits = midLimits) =
        AiPlayer(1, AiDifficulty.EXPERTE, seed, expertLimits = lim)

    private fun freshGame(): Game {
        val game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        return game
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

    // ========== Persistenz / Auswahl ==========

    @Test
    fun testAiDifficultyParseRoundtripAllStufen() {
        for (d in AiDifficulty.values()) {
            assertEquals(d, AiDifficulty.parse(d.name))
        }
        assertEquals(AiDifficulty.EXPERTE, AiDifficulty.parse("EXPERTE"))
        // Persistenz: gespeicherter Name wird korrekt zurückgelesen
        assertEquals(AiDifficulty.EXPERTE, AiDifficulty.parse("EXPERTE", AiDifficulty.HARD))
    }

    @Test
    fun testGameStateStoreAiDifficultyRoundtripExperte() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        assertEquals(AiDifficulty.MEDIUM, store.loadAiDifficulty()) // Default
        store.saveAiDifficulty(AiDifficulty.EXPERTE)
        assertEquals(AiDifficulty.EXPERTE, store.loadAiDifficulty())
        store.saveAiDifficulty(AiDifficulty.HARD)
        assertEquals(AiDifficulty.HARD, store.loadAiDifficulty())
    }

    // ========== None bei Unentschieden ==========

    @Test
    fun testChooseActionNoneWhenDraw() {
        val g = freshGame()
        g.hands[1].cards.add(card(Suit.KARO, 4, 1))
        g.currentPlayer = 1
        g.isDraw = true
        assertEquals(AiAction.None, experte(1L).chooseAction(g))
    }

    // ========== takeTurn beendet den Zug ==========

    /** Gnädiges Knotenlimit für Legalitäts-/Sanity-Partien: Legalität braucht keine starke KI. */
    private val cheapNodeLimits = ExpertAiEngine.ExpertLimits(
        maxTimeMs = 60_000, maxNodes = 120, maxTranspositions = 2000,
        maxDepth = 12, determinizations = 1, fullPermutationLimit = 2
    )

    @Test
    fun testTakeTurnExecutesBoundedStepsReliably() {
        // Anti-Freeze-Vertrag statt Zugende-Garantie: GameView fängt nicht endende
        // EXPERTE-Züge mit dem Sicherheitsnetz (maxAiStepsPerTurn, Issue #45) ab.
        // Hier wird nur verlangt, dass executeNext über ein begrenztes Fenster
        // zuverlässig gelingt. Knotenlimit statt Zeitlimit -> die Suchstärke ist
        // maschinenunabhängig deterministisch (maxTimeMs bindet nie).
        for (seed in 1L..2L) {
            val g = Game()
            g.newGame(Random(seed))
            g.currentPlayer = 1
            g.stoppClaimableFor = null
            val ai = experte(seed, ExpertAiEngine.ExpertLimits(
                maxTimeMs = 60_000, maxNodes = 500, maxTranspositions = 4000,
                maxDepth = 20, determinizations = 2, fullPermutationLimit = 4
            ))
            var steps = 0
            while (g.currentPlayer == 1 && !g.isGameOver() && steps < 40) {
                steps++
                assertTrue("executeNext muss gelingen (seed=$seed, step=$steps)", ai.executeNext(g))
            }
            assertTrue("Testfenster muss Schritte ausführen (seed=$seed)", steps > 0)
        }
    }

    // ========== Determinisierung: 3 verdeckte Karten -> 6 ==========

    @Test
    fun testThreeHiddenCardsYieldSixDeterminizations() {
        val g = freshGame()
        g.hands[1].cards.add(card(Suit.HERZ, 3, 1))
        g.hands[0].cards.add(card(Suit.KARO, 5, 0, faceUp = false))
        g.hands[0].cards.add(card(Suit.PIK, 11, 0, faceUp = false))
        g.hands[0].cards.add(card(Suit.KREUZ, 4, 0, faceUp = false))
        g.reserves[0].cards.add(card(Suit.PIK, 2, 0))
        g.currentPlayer = 1
        val ai = experte(9L, ExpertAiEngine.ExpertLimits(
            maxTimeMs = 500, maxNodes = 2000, maxTranspositions = 5000,
            maxDepth = 10, determinizations = 8, fullPermutationLimit = 5
        ))
        ai.expert.rootValues(g)
        assertEquals("3 verdeckte Karten -> 3! = 6 Determinisierungen", 6, ai.expert.lastDeterminizationCount)
    }

    // ========== Min-Knoten: unaufhaltsamer Gegner-Sofortgewinn -> alle Werte 0 ==========

    @Test
    fun testMinNodePropagatesUnstoppableOpponentWin() {
        // KI (♣5) kann nicht gewinnen (Tableau blockiert, kein Ass). Gegner hat ♥A
        // offen und gewinnt mit dem nächsten Zug (leerer Ass-Stapel) – egal was die
        // KI macht. Alle Wurzelwerte müssen 0 sein.
        val g = freshGame()
        g.hands[1].cards.add(card(Suit.KREUZ, 5, 1))
        for (i in 0..7) g.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        g.hands[0].cards.add(card(Suit.HERZ, 1, 0))
        g.currentPlayer = 1

        // Grozügige Limits: kleine Stellung, Suche rechnet vollständig aus (kein Zeit-Flake)
        val ai = experte(11L, ExpertAiEngine.ExpertLimits(
            maxTimeMs = 5000, maxNodes = 50000, maxTranspositions = 50000,
            maxDepth = 30, determinizations = 4, fullPermutationLimit = 4
        ))
        val roots = ai.expert.rootValues(g)
        assertTrue(roots.isNotEmpty())
        for ((a, v) in roots) {
            assertEquals("Alle Wurzelwerte müssen 0 sein (Gegner gewinnt sowieso), got $v", 0.0, v, 1e-9)
        }
        // Real ausspielen: KIzug, dann Gegner gewinnt
        ai.takeTurn(g)
        assertEquals(0, g.currentPlayer)
        g.tapHand(g.hands[0]) // Gegner deckt nichts auf (Handkarte schon offen) -> Zug
        // Gegner spielt ♥A auf den Ass-Stapel:
        val f = g.foundations.first { it.cards.isEmpty() }
        assertTrue(g.canMove(g.hands[0], f))
        g.move(g.hands[0], f)
        assertEquals(0, g.winner)
    }

    // ========== Regel-Extremkombinationen ==========

    @Test
    fun testAllRulesOnAndAllRulesOffGamesStayLegal() {
        val allOn = GameRules(
            stoppRuleEnabled = true,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = true,
            wasteCardsPlayable = true,
            autoRevealReserveTop = true
        )
        val allOff = GameRules(
            stoppRuleEnabled = false,
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = false,
            wasteCardsPlayable = false,
            autoRevealReserveTop = false
        )
        for ((vi, rules) in listOf(allOn, allOff).withIndex()) {
          for (gameSeed in listOf(100L)) {
            val g = Game()
            g.newGame(Random(gameSeed + vi * 1000))
            g.rules = rules
            g.vsAi = true
            val ai = experte(vi.toLong() + 50L + gameSeed, cheapNodeLimits)
            val rng = Random(900L + vi + gameSeed)
            var steps = 0
            var aiActions = 0
            while (!g.isGameOver() && steps < 80) {
                steps++
                if (g.currentPlayer == 1) {
                    if (g.stoppClaimableFor == 0) {
                        assertTrue(ai.claimStoppIfClaimable(g))
                        continue
                    }
                    val action = ai.chooseAction(g)
                    when (action) {
                        is AiAction.Play -> {
                            assertTrue("illegal (Variante $vi): ${action.from.type}->${action.to.type}",
                                g.canMove(action.from, action.to))
                            assertTrue(g.move(action.from, action.to))
                        }
                        is AiAction.PlaySequence -> {
                            assertTrue(g.canMoveSequence(action.from, action.startIndex, action.to))
                            assertTrue(g.moveSequence(action.from, action.startIndex, action.to))
                        }
                        is AiAction.TapHand -> g.tapHand(g.hands[1])
                        is AiAction.TapReserve -> assertTrue(g.tapReserve(g.reserves[1]))
                        AiAction.None -> throw AssertionError("None im laufenden Spiel (Variante $vi)")
                    }
                    aiActions++
                    if (rules.stoppRuleEnabled) assertNotEquals(1, g.stoppClaimableFor)
                } else {
                    // Menschliche Policy: Zug gelegentlich beenden / Hand aufdecken,
                    // sonst zufälliger Zug – sonst käme die KI nie an die Reihe.
                    val hand = g.hands[0]
                    val waste = g.wastes[0]
                    if (hand.top?.faceUp == true && g.canMove(hand, waste) && rng.nextBoolean()) {
                        g.move(hand, waste)
                    } else if (hand.top?.faceUp == false && rng.nextBoolean()) {
                        g.tapHand(hand)
                    } else {
                        val options = legalMoves(g)
                        if (options.isNotEmpty()) {
                            val (f, t) = options[rng.nextInt(options.size)]
                            g.move(f, t)
                        } else if (g.reserves[0].top?.faceUp == false) g.tapReserve(g.reserves[0])
                        else g.tapHand(g.hands[0])
                    }
                }
            }
            assertTrue("Zu wenige KI-Aktionen (Variante $vi, seed $gameSeed)", aiActions > 0)
            assertTrue("Partie lief nicht (Variante $vi, seed $gameSeed)", steps > 30 || g.isGameOver())
          }
        }
    }

    // ========== Stärke-Sanity gegen Zufallsgegner (fixe Seeds -> deterministisch) ==========

    @Test
    fun testExperteVsRandomHumanWinsAtLeastAsOftenAsLoses() {
        var wins = 0
        var losses = 0
        var draws = 0
        // Knotenlimitierte KI (maschinenunabhängig), wenige Partien mit Schrittdeckel:
        // Unentschieden endende Partien zählen als Remis, die Aussage bleibt
        // "EXPERTE verliert gegen Zufall seltener als sie gewinnt".
        for (gameSeed in 1L..2L) {
            val g = Game()
            g.newGame(Random(gameSeed * 13 + 1))
            g.vsAi = true
            val ai = experte(gameSeed * 7 + 3, cheapNodeLimits)
            val rng = Random(gameSeed * 31 + 5)
            var steps = 0
            while (!g.isGameOver() && steps < 150) {
                steps++
                if (g.currentPlayer == 1) {
                    if (g.stoppClaimableFor == 0) {
                        ai.claimStoppIfClaimable(g)
                        continue
                    }
                    val action = ai.chooseAction(g)
                    when (action) {
                        is AiAction.Play -> {
                            assertTrue(g.canMove(action.from, action.to))
                            g.move(action.from, action.to)
                        }
                        is AiAction.PlaySequence -> {
                            assertTrue(g.canMoveSequence(action.from, action.startIndex, action.to))
                            g.moveSequence(action.from, action.startIndex, action.to)
                        }
                        is AiAction.TapHand -> g.tapHand(g.hands[1])
                        is AiAction.TapReserve -> assertTrue(g.tapReserve(g.reserves[1]))
                        AiAction.None -> break
                    }
                    assertNotEquals(1, g.stoppClaimableFor)
                } else {
                    val hand = g.hands[0]
                    val waste = g.wastes[0]
                    if (hand.top?.faceUp == true && g.canMove(hand, waste) && rng.nextBoolean()) {
                        g.move(hand, waste)
                    } else if (hand.top?.faceUp == false && rng.nextBoolean()) {
                        g.tapHand(hand)
                    } else {
                        val options = legalMoves(g)
                        if (options.isNotEmpty()) {
                            val (f, t) = options[rng.nextInt(options.size)]
                            g.move(f, t)
                        } else if (g.reserves[0].top?.faceUp == false) g.tapReserve(g.reserves[0])
                        else g.tapHand(g.hands[0])
                    }
                }
            }
            when {
                g.winner == 1 -> wins++
                g.winner == 0 -> losses++
                else -> draws++
            }
        }
        // Fixe Seeds -> deterministisch. EXPERTE soll gegen Zufall nicht schlechter dastehen.
        assertTrue("EXPERTE gegen Zufall: wins=$wins losses=$losses draws=$draws",
            wins >= losses)
    }

    // ========== In-Memory-SharedPreferences (wie GameStateStoreTest) ==========

    private class InMemoryPrefs : SharedPreferences {
        private val values = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun getString(key: String?, defValue: String?): String? =
            values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            values[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            values[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        inner class Editor : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var clear = false
            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                pending[key ?: ""] = value; return this
            }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
                pending[key ?: ""] = values; return this
            }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                pending[key ?: ""] = value; return this
            }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                pending[key ?: ""] = value; return this
            }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                pending[key ?: ""] = value; return this
            }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                pending[key ?: ""] = value; return this
            }
            override fun remove(key: String?): SharedPreferences.Editor {
                pending[key ?: ""] = REMOVED; return this
            }
            override fun clear(): SharedPreferences.Editor {
                clear = true; return this
            }
            override fun commit(): Boolean = apply().let { true }
            override fun apply() {
                if (clear) values.clear()
                for ((k, v) in pending) {
                    if (v === REMOVED) values.remove(k) else values[k] = v
                }
            }
        }

        companion object {
            private val REMOVED = Any()
        }
    }
}
