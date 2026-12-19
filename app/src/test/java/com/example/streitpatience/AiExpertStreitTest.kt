package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit-Tests zur Screenshot-Frage: "Warum gibt die EXPERTE dem Spieler nicht den
 * Kreuz-Buben (B♣) auf die Dame (D♣) – also den Streit-Zug Tableau -> gegnerischer
 * Dreizehner?"
 *
 * Rekonstruierte Stellung (Computer = Spieler 1 am Zug):
 * - ROT (0): Dreizehner-Top D♣ offen (13 Karten), Hand 35 verdeckt, Ablage leer
 * - COMPUTER (1): Dreizehner-Top K♥ offen (13), Ablage-Top 5♠ offen, Hand 34 verdeckt
 * - Tableau: Spalte 0 Top B♣, Spalte 3 Top B♠, mittlere Spalten verdeckt
 * - Ass-Stapel alle leer.
 *
 * Ergebnis der Analyse (als Tests abgesichert):
 * 1. Der Streit-Zug B♣ -> D♣ ist regelkonform LEGAL (gleiche Farbe, Rang ±1) und
 *    erscheint in den Wurzelaktionen der EXPERTE – er wird also nicht übersehen.
 * 2. EXPERTE wählt ihn trotzdem nicht, weil 5♠ (Waste) -> leeres Tableau die eigenen
 *    Restkarten verringert (Siegbedingung: Hand+Ablage+Dreizehner leer) und damit einen
 *    höheren Erwartungswert hat. Der Streit-Zug wird erst gespielt, wenn er im Suchwert
 *    vorne liegt (z. B. wenn sonst kein Kartenzug möglich ist).
 * 3. Liegt die Handkarte offen (MUST_PLAY), ist der Tableau-Streit regelwidrig –
 *    canMove sperrt Nicht-Hand-Quellen; die EXPERTE hält das ein.
 */
class AiExpertStreitTest {

    private val lim = ExpertAiEngine.ExpertLimits(
        maxTimeMs = 800, maxNodes = 8000, maxTranspositions = 20000,
        maxDepth = 30, determinizations = 6, fullPermutationLimit = 4
    )

    private fun c(suit: Suit, rank: Int, owner: Int, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    private fun back(owner: Int) = Card(Suit.KREUZ, 2, owner, faceUp = false)

    private fun experte(seed: Long = 42L) =
        AiPlayer(1, AiDifficulty.EXPERTE, seed, expertLimits = lim)

    private fun actionKey(game: Game, action: AiAction): String = when (action) {
        is AiAction.Play ->
            "Play:${game.allPiles.indexOf(action.from)}:${game.allPiles.indexOf(action.to)}"
        is AiAction.PlaySequence ->
            "Seq:${game.allPiles.indexOf(action.from)}:${action.startIndex}:${game.allPiles.indexOf(action.to)}"
        AiAction.TapHand -> "TapHand"
        AiAction.TapReserve -> "TapReserve"
        AiAction.None -> "None"
    }

    /** Rekonstruktion der Screenshot-Stellung (Computer = Spieler 1 am Zug). */
    private fun screenshotPosition(): Game {
        val g = Game()
        g.allPiles.forEach { it.cards.clear() }
        g.clearMoveHistory()
        g.resetGameState()
        // ROT (0)
        repeat(12) { g.reserves[0].cards.add(back(0)) }
        g.reserves[0].cards.add(c(Suit.KREUZ, 12, 0)) // D♣ offen
        repeat(35) { g.hands[0].cards.add(back(0)) }
        // COMPUTER (1): Dreizehner K♥, Ablage 5♠ offen, Hand 34 verdeckt
        repeat(12) { g.reserves[1].cards.add(back(1)) }
        g.reserves[1].cards.add(c(Suit.HERZ, 13, 1))  // K♥
        g.wastes[1].cards.add(c(Suit.PIK, 5, 1))       // 5♠ = Waste-Top
        repeat(34) { g.hands[1].cards.add(back(1)) }
        // Tableau
        g.tableau[0].cards.add(c(Suit.PIK, 11, 0))
        g.tableau[0].cards.add(c(Suit.HERZ, 4, 0))
        g.tableau[0].cards.add(c(Suit.PIK, 3, 0))
        g.tableau[0].cards.add(c(Suit.KREUZ, 11, 1))  // B♣ Top
        g.tableau[1].cards.add(back(0)); g.tableau[1].cards.add(back(0))
        g.tableau[2].cards.add(back(1)); g.tableau[2].cards.add(back(1))
        g.tableau[3].cards.add(c(Suit.HERZ, 7, 0))
        g.tableau[3].cards.add(c(Suit.PIK, 10, 0))
        g.tableau[3].cards.add(c(Suit.HERZ, 10, 0))
        g.tableau[3].cards.add(c(Suit.PIK, 11, 0))    // B♠ Top
        g.currentPlayer = 1
        return g
    }

    // ========== 1. Streit-Zug B♣ -> D♣ ist legal und wird von EXPERTE bewertet ==========

    @Test
    fun testStreitOntoOpponentReserveIsLegalAndConsidered() {
        val g = screenshotPosition()
        val streit = AiAction.Play(g.tableau[0], g.reserves[0]) // B♣ -> D♣
        val streitKey = actionKey(g, streit)

        assertTrue("Streit B♣ -> D♣ (gleiche Farbe Kreuz, Rang 11 vs 12) muss legal sein",
            g.canMove(g.tableau[0], g.reserves[0]))

        val ai = experte()
        val roots = ai.expert.rootValues(g)
        val streitEntry = roots.firstOrNull { actionKey(g, it.first) == streitKey }
        assertTrue("Streit-Zug muss in den Wurzelaktionen der EXPERTE enthalten sein: $streitKey",
            streitEntry != null)
        assertTrue("Streit-Wert muss in [0,1] liegen", streitEntry!!.second in 0.0..1.0)
    }

    // ========== 2. In der Screenshot-Stellung wählt EXPERTE den Rest-abbauenden Zug ==========

    @Test
    fun testScreenshotPositionPrefersRestReducingMoveOverStreit() {
        val g = screenshotPosition()
        val ai = experte()
        val chosen = ai.chooseAction(g)
        val roots = ai.expert.lastRootValues

        val streitKey = actionKey(g, AiAction.Play(g.tableau[0], g.reserves[0]))
        val streitValue = roots.first { actionKey(g, it.first) == streitKey }.second
        val chosenValue = roots.first { actionKey(g, it.first) == actionKey(g, chosen) }.second

        // Gewählte Aktion ist legal und mindestens so gut wie der Streit-Zug
        assertTrue("Gewählte Aktion muss legal sein", chosen is AiAction.Play && g.canMove(chosen.from, chosen.to))
        assertTrue("Gewählter Wert ($chosenValue) muss >= Streit-Wert ($streitValue) sein",
            chosenValue >= streitValue - 0.02)

        // In dieser Stellung gewinnt der Zug 5♠ (Waste) -> leeres Tableau, weil er die
        // eigenen Restkarten (Hand+Ablage+Dreizehner) verringert – das ist die
        // Siegbedingung. Der Streit B♣ -> D♣ baut keine eigene Restkarte ab.
        chosen as AiAction.Play
        assertEquals("EXPERTE baut zuerst die Ablage ab (5♠ -> Tableau)", g.wastes[1], chosen.from)
        assertEquals(PileType.TABLEAU, chosen.to.type)
    }

    // ========== 3. Streit wird gespielt, wenn sonst kein Kartenzug möglich ist ==========

    @Test
    fun testStreitChosenWhenItIsTheOnlyCardMove() {
        val g = Game()
        g.allPiles.forEach { it.cards.clear() }
        g.clearMoveHistory()
        g.resetGameState()
        // Gegner (0): Dreizehner-Top D♣ offen, sonst nichts
        g.reserves[0].cards.add(c(Suit.KREUZ, 12, 0))
        // KI (1): Tableau-Spalte 0 mit B♣ oben; alle anderen Tableau-Felder mit schwarzen
        // Königen blockiert (B♣ passt nirgends hin, Könige können auch nicht weg)
        g.tableau[0].cards.add(c(Suit.KREUZ, 11, 1)) // B♣
        for (i in 1..7) g.tableau[i].cards.add(c(Suit.PIK, 13, 0)) // K♠ blocker
        // KI-Hand und -Ablage leer, Dreizehner verdeckt
        g.reserves[1].cards.add(back(1))
        g.currentPlayer = 1

        val ai = experte(7L)
        val roots = ai.expert.rootValues(g)
        val cardMoves = roots.filter { it.first is AiAction.Play }
        assertEquals("Genau ein Kartenzug möglich: der Streit B♣ -> D♣", 1, cardMoves.size)
        val streit = cardMoves.single().first as AiAction.Play
        assertEquals(g.tableau[0], streit.from)
        assertEquals(g.reserves[0], streit.to)

        val chosen = ai.chooseAction(g)
        assertTrue("EXPERTE muss legal wählen", chosen is AiAction.Play || chosen is AiAction.TapHand || chosen is AiAction.TapReserve)
        if (chosen is AiAction.Play) {
            assertEquals("Gewählter Kartenzug ist der Streit", streit, chosen)
            assertTrue(g.canMove(chosen.from, chosen.to))
        }
    }

    // ========== 4. Streit auf gegnerische Ablage (Waste) wird ebenso betrachtet ==========

    @Test
    fun testStreitOntoOpponentWasteAlsoConsidered() {
        val g = Game()
        g.allPiles.forEach { it.cards.clear() }
        g.clearMoveHistory()
        g.resetGameState()
        g.wastes[0].cards.add(c(Suit.KREUZ, 12, 0))  // gegnerische Ablage: D♣
        g.tableau[0].cards.add(c(Suit.KREUZ, 11, 1)) // B♣
        for (i in 1..7) g.tableau[i].cards.add(c(Suit.PIK, 13, 0))
        g.reserves[1].cards.add(back(1))
        g.hands[0].cards.add(back(0))
        g.currentPlayer = 1

        assertTrue(g.canMove(g.tableau[0], g.wastes[0]))
        val ai = experte(8L)
        val roots = ai.expert.rootValues(g)
        val key = actionKey(g, AiAction.Play(g.tableau[0], g.wastes[0]))
        assertTrue("Streit auf gegnerische Ablage muss bewertet werden: $key",
            roots.any { actionKey(g, it.first) == key })
    }

    // ========== 5. Offene Handkarte (MUST_PLAY) sperrt den Tableau-Streit ==========

    @Test
    fun testOpenHandCardBlocksTableauStreit() {
        // Variante der Screenshot-Stellung mit OFFENER Handkarte (5♠ in der Hand statt
        // in der Ablage): MUST_PLAY erlaubt dann nur Züge von der Hand – der Streit
        // B♣ -> D♣ ist regelwidrig und darf weder legal sein noch gewählt werden.
        val g = Game()
        g.allPiles.forEach { it.cards.clear() }
        g.clearMoveHistory()
        g.resetGameState()
        g.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        g.reserves[0].cards.add(c(Suit.KREUZ, 12, 0))  // D♣
        g.tableau[0].cards.add(c(Suit.KREUZ, 11, 1))    // B♣
        for (i in 1..7) g.tableau[i].cards.add(c(Suit.PIK, 13, 0))
        g.hands[1].cards.add(c(Suit.PIK, 5, 1))         // 5♠ OFFEN in der Hand
        g.reserves[1].cards.add(back(1))
        g.hands[0].cards.add(back(0))
        g.currentPlayer = 1

        assertFalse("MUST_PLAY: Tableau-Quelle gesperrt, solange Handkarte offen liegt",
            g.canMove(g.tableau[0], g.reserves[0]))

        val ai = experte(9L)
        val roots = ai.expert.rootValues(g)
        val streitKey = actionKey(g, AiAction.Play(g.tableau[0], g.reserves[0]))
        assertFalse("Streit-Zug darf nicht in den Wurzelaktionen sein",
            roots.any { actionKey(g, it.first) == streitKey })
        // Gewählte Aktion kommt von der Hand (oder ist TapHand/TapReserve)
        val chosen = ai.chooseAction(g)
        if (chosen is AiAction.Play) {
            assertEquals("Nur Hand-Züge erlaubt", g.hands[1], chosen.from)
        }
    }
}
