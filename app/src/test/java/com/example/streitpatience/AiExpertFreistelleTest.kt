package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit-Tests zur gemeldeten Partie-Situation (Screenshot): 8 Tableau-Felder mit je
 * einer Karte, B♣ allein auf seinem Feld, gegnerischer Dreizehner-Top D♣, eigene Hand
 * 34 Karten mit 5♠ verdeckt oben.
 *
 * Gemeldetes Fehlverhalten: Die EXPERTE deckte zuerst die 5♠ auf (TapHand), musste sie
 * danach wegen MUST_PLAY auf die eigene Ablage legen (Zugende, keine Restkarte abgebaut)
 * und baute keine Freistelle. Korrekt wäre: erst Freistelle bauen (B♣ -> D♣ auf den
 * gegnerischen Dreizehner ODER 3♠ -> 4♥), dann 5♠ auf die Freistelle legen.
 *
 * Ursache des Fehlers (gefixt): Die Fortschritts-Toleranz (0.02) war größer als das
 * Heuristikgewicht einer Restkarte (1/104 ≈ 0.0096) – bei flacher Suche (große Partie,
 * Zeitlimit) entscheidet dann die Klasse, und "Aufdecken" (2) schlug "Freistelle bauen"
 * (damals Klasse 1). Jetzt: Toleranz 0.001 (Wertunterschiede entscheiden) und
 * Freistellen-bauende Züge sind Klasse 3 (auch bei exaktem Gleichstand vorn).
 */
class AiExpertFreistelleTest {

    private fun c(suit: Suit, rank: Int, owner: Int, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    private fun back(owner: Int) = Card(Suit.KREUZ, 2, owner, faceUp = false)

    private fun actionKey(game: Game, action: AiAction): String = when (action) {
        is AiAction.Play ->
            "Play:${game.allPiles.indexOf(action.from)}:${game.allPiles.indexOf(action.to)}"
        is AiAction.PlaySequence ->
            "Seq:${game.allPiles.indexOf(action.from)}:${action.startIndex}:${game.allPiles.indexOf(action.to)}"
        AiAction.TapHand -> "TapHand"
        AiAction.TapReserve -> "TapReserve"
        AiAction.None -> "None"
    }

    /**
     * User-Stellung, isoliert: Einziger möglicher Kartenzug ist der Streit B♣ -> D♣
     * (freit t3). Dazu TapHand (5♠ aufdecken). Bei flacher Suche (wie im echten Spiel
     * bei Zeitlimit) müssen die Werte fast gleich sein – die EXPERTE muss trotzdem den
     * Freistellen-Zug wählen, nicht aufdecken.
     */
    private fun isolatedPosition(): Game {
        val g = Game()
        g.allPiles.forEach { it.cards.clear() }
        g.clearMoveHistory()
        g.resetGameState()
        g.tableau[0].cards.add(c(Suit.PIK, 11, 0))   // B♠
        g.tableau[1].cards.add(c(Suit.HERZ, 4, 0))   // 4♥
        g.tableau[2].cards.add(c(Suit.KREUZ, 9, 0))  // 9♣ (kein Freistellen-Zug auf 4♥)
        g.tableau[3].cards.add(c(Suit.KREUZ, 11, 1)) // B♣ <- streit-quelle, allein auf t3
        g.tableau[4].cards.add(c(Suit.HERZ, 7, 0))
        g.tableau[5].cards.add(c(Suit.PIK, 10, 0))
        g.tableau[6].cards.add(c(Suit.HERZ, 8, 0))   // 8♥ (kein Zug auf B♠)
        g.tableau[7].cards.add(c(Suit.PIK, 11, 0))   // B♠
        repeat(12) { g.reserves[0].cards.add(back(0)) }
        g.reserves[0].cards.add(c(Suit.KREUZ, 12, 0)) // D♣ offen
        repeat(35) { g.hands[0].cards.add(back(0)) }
        repeat(12) { g.reserves[1].cards.add(back(1)) }
        g.reserves[1].cards.add(c(Suit.HERZ, 13, 1))  // K♥
        repeat(33) { g.hands[1].cards.add(back(1)) }
        g.hands[1].cards.add(c(Suit.PIK, 5, 1, faceUp = false)) // 5♠ verdeckt oben
        g.currentPlayer = 1
        return g
    }

    /** Volle User-Stellung mit zusätzlichem Freistellen-Zug 3♠ -> 4♥. */
    private fun fullPosition(): Game {
        val g = isolatedPosition()
        g.tableau[2].cards.clear()
        g.tableau[2].cards.add(c(Suit.PIK, 3, 0)) // 3♠ -> passt auf 4♥ (t1)
        return g
    }

    private fun shallowLimits() = ExpertAiEngine.ExpertLimits(
        maxTimeMs = 50, maxNodes = 300, maxTranspositions = 2000,
        maxDepth = 4, determinizations = 3, fullPermutationLimit = 4
    )

    private fun deepLimits() = ExpertAiEngine.ExpertLimits(
        maxTimeMs = 1500, maxNodes = 20000, maxTranspositions = 50000,
        maxDepth = 40, determinizations = 6, fullPermutationLimit = 4
    )

    // ========== 1. Isoliert: Streit/Freistelle schlägt Aufdecken auch bei flacher Suche ==========

    @Test
    fun testFreistelleMoveBeatsRevealAtShallowDepth() {
        val g = isolatedPosition()
        assertTrue(g.canMove(g.tableau[3], g.reserves[0])) // B♣ -> D♣ legal
        val ai = AiPlayer(1, AiDifficulty.EXPERTE, 42L, expertLimits = shallowLimits())
        val chosen = ai.chooseAction(g)
        val streitKey = actionKey(g, AiAction.Play(g.tableau[3], g.reserves[0]))
        assertEquals(
            "EXPERTE muss die Freistelle bauen (B♣ -> D♣), nicht die 5♠ aufdecken",
            streitKey, actionKey(g, chosen)
        )
    }

    // ========== 2. Volle Stellung: erster Zug baut eine Freistelle (kein TapHand) ==========

    @Test
    fun testFullPositionBuildsFreistelleFirst() {
        val g = fullPosition()
        assertTrue(g.canMove(g.tableau[2], g.tableau[1])) // 3♠ -> 4♥
        val ai = AiPlayer(1, AiDifficulty.EXPERTE, 42L, expertLimits = deepLimits())
        val chosen = ai.chooseAction(g)
        assertTrue("Erster Zug darf nicht bloss aufdecken sein", chosen !is AiAction.TapHand)
        assertTrue("Erster Zug muss ein Kartenzug sein", chosen is AiAction.Play)
        chosen as AiAction.Play
        assertTrue(g.canMove(chosen.from, chosen.to))
        assertEquals("Zug muss von einem einfeldrigen Tableau-Feld kommen (Freistelle)",
            1, chosen.from.cards.size)
        assertEquals(PileType.TABLEAU, chosen.from.type)
    }

    // ========== 3. Nach der Freistelle wird eine Restkarte aufs freie Feld gelegt ==========

    @Test
    fun testRestCardPlacedOntoFreedSlotAfterwards() {
        val g = isolatedPosition()
        val ai = AiPlayer(1, AiDifficulty.EXPERTE, 42L, expertLimits = deepLimits())
        val restBefore = g.hands[1].cards.size + g.wastes[1].cards.size + g.reserves[1].cards.size

        // 1. Freistelle bauen: B♣ -> D♣ (t3 wird frei)
        val a1 = ai.chooseAction(g)
        assertEquals(actionKey(g, AiAction.Play(g.tableau[3], g.reserves[0])), actionKey(g, a1))
        a1 as AiAction.Play
        assertTrue(g.move(a1.from, a1.to))
        assertTrue("t3 ist jetzt frei", g.tableau[3].cards.isEmpty())

        // 2. In den nächsten Zügen muss eine Restkarte (Hand/Dreizehner) auf die
        //    Freistelle t3 gelegt werden -> Restkarten sinken.
        var placed = false
        var steps = 0
        while (g.currentPlayer == 1 && !g.isGameOver() && steps < 6 && !placed) {
            steps++
            val a = ai.chooseAction(g)
            when (a) {
                is AiAction.Play -> {
                    assertTrue(g.canMove(a.from, a.to))
                    assertTrue(g.move(a.from, a.to))
                    if (a.to === g.tableau[3]) placed = true
                }
                is AiAction.PlaySequence -> {
                    assertTrue(g.canMoveSequence(a.from, a.startIndex, a.to))
                    assertTrue(g.moveSequence(a.from, a.startIndex, a.to))
                }
                is AiAction.TapHand -> g.tapHand(g.hands[1])
                is AiAction.TapReserve -> assertTrue(g.tapReserve(g.reserves[1]))
                AiAction.None -> break
            }
        }
        assertTrue("Eine Karte muss auf die Freistelle t3 gelegt werden", placed)
        val restAfter = g.hands[1].cards.size + g.wastes[1].cards.size + g.reserves[1].cards.size
        assertTrue("Restkarten muessen sinken ($restBefore -> $restAfter)", restAfter < restBefore)
    }

    // ========== 4. Gleichstand: Freistelle schlaegt Aufdecken (Fortschrittsklasse) ==========

    @Test
    fun testTiePrefersFreistelleOverReveal() {
        val g = isolatedPosition()
        // maxDepth = 1: keine Folgesuche, Werte = Heuristik des Folgezustands.
        // Streit (B♣->D♣) und Aufdecken aendern beide keine Restkarten.
        val ai = AiPlayer(1, AiDifficulty.EXPERTE, 42L, expertLimits = ExpertAiEngine.ExpertLimits(
            maxTimeMs = 500, maxNodes = 2000, maxTranspositions = 5000,
            maxDepth = 1, determinizations = 3, fullPermutationLimit = 4
        ))
        val chosen = ai.chooseAction(g)
        val streitKey = actionKey(g, AiAction.Play(g.tableau[3], g.reserves[0]))
        assertEquals("Freistellen-Zug muss vor dem blossen Aufdecken gewaehlt werden",
            streitKey, actionKey(g, chosen))
    }
}
