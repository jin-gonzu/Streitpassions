package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Tests für die Erwartungs-Semantik und Cache-Inkommtibilität der EXPERTE-KI:
 *
 * - Wurzelwert = Mittelwert über alle Determinisierungen (Nachweis über den
 *   Test-Hook rootValuesSingleDet an manuell permutierten Stellungen).
 * - Exakter Stopp-Filter: P1 (Tableau→Ass-Stapel) schlägt P2 (eigener Stapel),
 *   und bei offenem Pflichtzug wird der Zug nie beendet (kein Passen/Ablage).
 * - Cache-Schlüssel: Regeln, Stopp-Zustand und aktueller Spieler sind Teil des
 *   TT-Schlüssels – bei Änderung werden keine alten Einträge wiederverwendet.
 * - Wurzelaktionen zielen nie auf eigene Hand/Reserve und nie from==to.
 * - Harte Limits (1 ms / 1 Knoten) liefern trotzdem legale Aktionen.
 * - Streit-Zug auf gegnerische Stapel ist im Aktionsraum enthalten.
 * - Waste→Hand→Aufdecken→Foundation-Sequenz bei wasteCardsPlayable=false.
 */
class AiExpertExpectationTest {

    private val limits = ExpertAiEngine.ExpertLimits(
        maxTimeMs = 1500, maxNodes = 8000, maxTranspositions = 30000,
        maxDepth = 40, determinizations = 8, fullPermutationLimit = 5
    )

    private fun card(suit: Suit, rank: Int, owner: Int, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    private fun experte(seed: Long, lim: ExpertAiEngine.ExpertLimits = limits) =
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

    /** Stellung mit genau 2 verdeckten gegnerischen Karten (2! = 2 Permutationen). */
    private fun twoHiddenBase(): Game {
        val g = freshGame()
        g.foundations[0].cards.add(card(Suit.HERZ, 2, 1))
        g.hands[1].cards.add(card(Suit.PIK, 7, 1, faceUp = false))
        g.hands[1].cards.add(card(Suit.HERZ, 3, 1))
        g.reserves[1].cards.add(card(Suit.KREUZ, 9, 1))
        g.tableau[0].cards.add(card(Suit.KARO, 8, 0))
        // Genau 2 verdeckte gegnerische Karten in der gegnerischen Hand:
        g.hands[0].cards.add(card(Suit.KARO, 5, 0, faceUp = false))
        g.hands[0].cards.add(card(Suit.PIK, 11, 0, faceUp = false))
        g.reserves[0].cards.add(card(Suit.PIK, 2, 0))
        g.currentPlayer = 1
        return g
    }

    // ========== 1. Wurzelwert = Mittelwert über die Permutationen ==========

    @Test
    fun testRootValueIsMeanOverHiddenPermutations() {
        // Minimales Endspiel: KI hat nur ♣5 (offen) auf der Hand; Tableau mit
        // schwarzen Königen blockiert, Ass-Stapel leer -> einziger Wurzelzug:
        // ♣5 auf die eigene Ablage. Der Ausgang hängt von den 2 verdeckten
        // gegnerischen Karten ab: oben ♥A -> Gegner räumt ♥A,♥2 auf den Ass-Stapel
        // und gewinnt (Wert 0); oben ♥2 -> Partie läuft weiter (Heuristik > 0).
        fun build(): Game {
            val g = freshGame()
            g.hands[1].cards.add(card(Suit.KREUZ, 5, 1))
            for (i in 0..7) g.tableau[i].cards.add(card(Suit.PIK, 13, 0))
            g.hands[0].cards.add(card(Suit.HERZ, 1, 0, faceUp = false))
            g.hands[0].cards.add(card(Suit.HERZ, 2, 0, faceUp = false))
            g.currentPlayer = 1
            return g
        }
        val g = build()
        val lim = ExpertAiEngine.ExpertLimits(
            maxTimeMs = 10000, maxNodes = 100000, maxTranspositions = 100000,
            maxDepth = 40, determinizations = 8, fullPermutationLimit = 5
        )

        // 2 verdeckte gegnerische Karten -> 2! = 2 Determinisierungen (volle Permutation)
        val ai = experte(101L, lim)
        ai.expert.rootValues(g)
        assertEquals("2 verdeckte Karten -> 2! = 2 Determinisierungen", 2, ai.expert.lastDeterminizationCount)

        // Dieselbe Stellung mit explizit vorgegebenen Determinisierungen (beide
        // Reihenfolgen der verdeckten ♥A/♥2) – Mittelwert über die Permutationen:
        fun detWith(top: Card, bottom: Card): Game {
            val d = build()
            d.hands[0].cards.clear()
            d.hands[0].cards.add(bottom)
            d.hands[0].cards.add(top)
            return d
        }
        val detWin = detWith(card(Suit.HERZ, 1, 0, faceUp = false), card(Suit.HERZ, 2, 0, faceUp = false)) // oben ♥A
        val detLoop = detWith(card(Suit.HERZ, 2, 0, faceUp = false), card(Suit.HERZ, 1, 0, faceUp = false)) // oben ♥2

        val vWin = experte(101L, lim).expert.rootValuesWithGivenDets(g, listOf(detWin))
        val vLoop = experte(101L, lim).expert.rootValuesWithGivenDets(g, listOf(detLoop))
        val vBoth = experte(101L, lim).expert.rootValuesWithGivenDets(g, listOf(detLoop, detWin))

        assertEquals("Nur ein Wurzelzug (♣5 -> eigene Ablage)", 1, vBoth.size)
        assertEquals("Permutation 'oben ♥A': Gegner gewinnt -> Wert 0", 0.0, vWin[0].second, 1e-9)
        assertTrue("Permutation 'oben ♥2': Wert in [0,1]", vLoop[0].second in 0.0..1.0)
        assertEquals("Wurzelwert muss exakt der Mittelwert über beide Permutationen sein",
            (vWin[0].second + vLoop[0].second) / 2.0, vBoth[0].second, 1e-9)
    }

    // ========== 2. Exakter Stopp-Filter: P1 vor P2, kein Zugende bei offenem Pflichtzug ==========

    @Test
    fun testP1TableauFoundationPreferredOverP2OwnPile() {
        // P1 offen: Tableau ♥6 -> Ass-Stapel ♥5. P2 offen: Dreizehner ♠6 -> Ass-Stapel ♠5.
        // Nur der P1-Zug ist claim-frei (P2 würde den P1 liegen lassen -> Stopp).
        // (Handkarte verdeckt, sonst sperrt MUST_PLAY die Tableau-Quelle.)
        val g = freshGame()
        g.foundations[0].cards.add(card(Suit.HERZ, 5, 0))
        g.tableau[0].cards.add(card(Suit.HERZ, 6, 0))
        g.foundations[1].cards.add(card(Suit.PIK, 5, 1))
        g.reserves[1].cards.add(card(Suit.PIK, 6, 1))
        g.hands[1].cards.add(card(Suit.KARO, 4, 1, faceUp = false))
        g.hands[0].cards.add(card(Suit.KREUZ, 9, 0, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(102L)
        val action = ai.chooseAction(g)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertEquals("P1 (Tableau->Foundation) muss gespielt werden", g.tableau[0], action.from)
        assertEquals(g.foundations[0], action.to)
    }

    @Test
    fun testNoTurnEndWhileFoundationMoveOpen() {
        // Pflichtzug aus dem Dreizehner offen; Hand und Ablage leer (Passen möglich).
        // Passen würde Stopp-Anspruch erzeugen -> verboten.
        val g = freshGame()
        g.foundations[0].cards.add(card(Suit.HERZ, 5, 0))
        g.reserves[1].cards.add(card(Suit.HERZ, 7, 1, faceUp = false))
        g.reserves[1].cards.add(card(Suit.HERZ, 6, 1))
        g.hands[0].cards.add(card(Suit.PIK, 4, 0, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(103L)
        val action = ai.chooseAction(g)
        assertFalse("Passen (TapHand) darf bei offenem Pflichtzug nicht gewählt werden",
            action is AiAction.TapHand)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertEquals(PileType.FOUNDATION, action.to.type)
        assertEquals(g.reserves[1], action.from)
    }

    // ========== 3. Cache-Schlüssel: Regeln / Stopp / Spieler ==========

    @Test
    fun testCacheKeyIncludesRules() {
        // Stellung mit einer gültigen Folge: mit sequenceMovesEnabled=an erscheint
        // ein PlaySequence in den Wurzelaktionen – und der TT darf keine Einträge
        // der Regel-aus-Auswertung wiederverwenden (rulesKey ist Teil des Schlüssels).
        fun build(): Game {
            val g = freshGame()
            g.tableau[0].cards.add(card(Suit.HERZ, 8, 0))
            g.tableau[0].cards.add(card(Suit.PIK, 7, 0))
            g.tableau[1].cards.add(card(Suit.PIK, 9, 0))
            // Handkarte verdeckt: sonst sperrt MUST_PLAY die Tableau-Quelle.
            g.hands[1].cards.add(card(Suit.HERZ, 3, 1, faceUp = false))
            g.hands[0].cards.add(card(Suit.KARO, 4, 0, faceUp = false))
            g.currentPlayer = 1
            return g
        }
        val g = build()
        g.rules = GameRules(sequenceMovesEnabled = false)
        val ai = experte(104L)
        val off = ai.expert.rootValues(g)
        assertTrue("Ohne Hausregel darf kein PlaySequence dabei sein",
            off.none { it.first is AiAction.PlaySequence })
        val keyOff = ai.expert.ttKeyForTest(g)

        g.rules = GameRules(sequenceMovesEnabled = true)
        val on = ai.expert.rootValues(g)
        assertTrue("Mit Hausregel muss ein PlaySequence legal sein",
            on.any { it.first is AiAction.PlaySequence })
        assertTrue("Regeln sind Teil des Cache-Schlüssels",
            ai.expert.ttKeyForTest(g) != keyOff)
    }

    @Test
    fun testCacheKeyIncludesStoppStateAndCurrentPlayer() {
        val g = twoHiddenBase()
        val ai = experte(105L)
        val keyBase = ai.expert.ttKeyForTest(g)

        // Gleiche Karten, anderer Stopp-Zustand -> anderer TT-Schlüssel
        val g2 = twoHiddenBase()
        g2.stoppClaimableFor = 0
        assertTrue("Stopp-Zustand ist Teil des Cache-Schlüssels",
            ai.expert.ttKeyForTest(g2) != keyBase)

        // Gleiche Karten, anderer aktueller Spieler -> anderer TT-Schlüssel
        val g3 = twoHiddenBase()
        g3.currentPlayer = 0
        assertTrue("Aktueller Spieler ist Teil des Cache-Schlüssels",
            ai.expert.ttKeyForTest(g3) != keyBase)

        // Gleiche Karten, anderes Spielende -> anderer TT-Schlüssel
        val g4 = twoHiddenBase()
        g4.winner = 1
        assertTrue("Spielende ist Teil des Cache-Schlüssels",
            ai.expert.ttKeyForTest(g4) != keyBase)

        // Identischer Zustand -> gleicher Schlüssel + Cache-Treffer bei Wiederholung
        assertEquals(keyBase, ai.expert.ttKeyForTest(twoHiddenBase()))
        ai.expert.rootValues(g)
        val hits1 = ai.expert.ttHits
        ai.expert.rootValues(g)
        assertTrue("Identischer Zustand muss TT-Treffer liefern", ai.expert.ttHits > hits1)
    }

    // ========== 4. Wurzelaktionen: nie eigene Hand/Reserve als Ziel, nie from==to ==========

    @Test
    fun testRootActionsNeverTargetOwnHandOrReserve() {
        val rng = Random(2024L)
        for (seed in 1L..10L) {
            val g = Game()
            g.newGame(Random(seed))
            g.currentPlayer = 1
            g.stoppClaimableFor = null
            val ai = experte(seed, ExpertAiEngine.ExpertLimits(
                maxTimeMs = 10, maxNodes = 100, maxTranspositions = 500,
                maxDepth = 8, determinizations = 2, fullPermutationLimit = 3))
            for ((a, _) in ai.expert.rootValues(g)) {
                if (a is AiAction.CardMove) {
                    assertFalse("from==to verboten", a.from === a.to)
                    assertFalse("eigene Hand ist nie Ziel", a.to === g.hands[1])
                    assertFalse("eigener Dreizehner ist nie Ziel", a.to === g.reserves[1])
                    assertFalse("eigener Dreizehner nie Quelle-Ziel-Kombination",
                        a.from === g.reserves[1] && a.to === g.reserves[1])
                }
            }
        }
    }

    // ========== 5. Harte Limits liefern trotzdem legale Aktionen ==========

    @Test
    fun testTinyLimitsStillReturnLegalAction() {
        val g = twoHiddenBase()
        val ai = experte(106L, ExpertAiEngine.ExpertLimits(
            maxTimeMs = 1, maxNodes = 1, maxTranspositions = 10,
            maxDepth = 2, determinizations = 1, fullPermutationLimit = 1))
        val start = System.currentTimeMillis()
        val action = ai.chooseAction(g)
        val elapsed = System.currentTimeMillis() - start
        assertTrue("Aktion erwartet", action !is AiAction.None)
        when (action) {
            is AiAction.Play -> assertTrue(g.canMove(action.from, action.to))
            is AiAction.PlaySequence ->
                assertTrue(g.canMoveSequence(action.from, action.startIndex, action.to))
            else -> {}
        }
        assertTrue("Suche muss im Zeitlimit bleiben (elapsed=${elapsed}ms)", elapsed < 5000)
    }

    // ========== 6. Streit-Zug auf gegnerische Stapel im Aktionsraum ==========

    @Test
    fun testStreitMoveOnOpponentPilesIsConsidered() {
        val g = freshGame()
        // KI-Handkarte ♥5; gegnerische Ablage-Top ♥6 -> Streit-Zug legal.
        g.hands[1].cards.add(card(Suit.HERZ, 5, 1))
        g.wastes[0].cards.add(card(Suit.HERZ, 6, 0))
        g.reserves[0].cards.add(card(Suit.PIK, 9, 0))
        // Alles andere blockieren: Tableau mit schwarzen Königen, Ass-Stapel leer.
        for (i in 0..7) g.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        g.reserves[1].cards.add(card(Suit.KREUZ, 2, 1, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(107L)
        val roots = ai.expert.rootValues(g)
        val keys = roots.map { actionKey(g, it.first) }
        assertTrue("Streit-Zug Hand->gegnerische Ablage muss im Aktionsraum sein: $keys",
            keys.contains("Play:${g.allPiles.indexOf(g.hands[1])}:${g.allPiles.indexOf(g.wastes[0])}"))
        // Und die gewählte Aktion ist legal
        val action = ai.chooseAction(g)
        if (action is AiAction.Play) assertTrue(g.canMove(action.from, action.to))
    }

    // ========== 7. wasteCardsPlayable=false: Waste->Hand->Aufdecken->Foundation ==========

    @Test
    fun testWasteToHandThenRevealThenFoundationWhenWasteNotPlayable() {
        val g = freshGame()
        g.rules = GameRules(wasteCardsPlayable = false)
        g.foundations[0].cards.add(card(Suit.HERZ, 5, 0))
        g.wastes[1].cards.add(card(Suit.HERZ, 6, 1)) // Ablage-Top, aber nicht als Quelle nutzbar
        g.hands[0].cards.add(card(Suit.PIK, 4, 0, faceUp = false))
        g.currentPlayer = 1

        val ai = experte(108L)
        val a1 = ai.chooseAction(g)
        assertEquals("Erst Ablage wenden (TapHand)", "TapHand", actionKey(g, a1))
        g.tapHand(g.hands[1])
        val a2 = ai.chooseAction(g)
        assertEquals("Dann Handkarte aufdecken (TapHand)", "TapHand", actionKey(g, a2))
        g.tapHand(g.hands[1])
        val a3 = ai.chooseAction(g)
        // Danach ist die ♥6 offen und spielbar; welche konkrete Karte gespielt wird,
        // entscheidet die Suche – sie muss aber legal sein.
        assertTrue("Dann ein Kartenzug", a3 is AiAction.Play)
        a3 as AiAction.Play
        assertTrue(g.canMove(a3.from, a3.to))
        assertEquals(g.hands[1], a3.from)
    }
}
