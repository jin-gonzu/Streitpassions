package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stufenweise härtere Tests für die HARD-Simulation:
 * 1. Plan-Isolation, 2. Mehr-Aktions-Plan, 3. externe Neuplanung,
 * 4. konkurrierende Freistellen, 5. Aufdeck-Kette über Ablage-Wenden,
 * 6. MUST_PLAY nach Freistelle, 7. Folgen-Mapping, 8. seeded Zufallspartien.
 */
class AiHardSimulationStressTest {

    private fun baseGame(rules: GameRules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)): Game {
        val game = Game()
        game.rules = rules
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
        return game
    }

    private fun card(suit: Suit, rank: Int, owner: Int = 1, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    private fun blockRest(game: Game, fromIndex: Int = 2) {
        for (i in fromIndex until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
    }

    private fun freistellenScenario(): Game {
        val game = baseGame()
        game.tableau[0].cards.add(card(Suit.KARO, 5, 0))
        game.tableau[1].cards.add(card(Suit.HERZ, 7, 0))
        game.tableau[1].cards.add(card(Suit.KREUZ, 6, 0))
        blockRest(game)
        game.hands[1].cards.add(card(Suit.HERZ, 8, 1, false))
        game.hands[0].cards.add(card(Suit.HERZ, 1, 0, true))
        return game
    }

    @Test
    fun stufe1_planningAendertSerialisiertenSpielzustandNicht() {
        val game = freistellenScenario()
        val ai = AiPlayer(1, AiDifficulty.HARD)
        val before = game.serialize()

        val action = ai.chooseAction(game)

        assertEquals("chooseAction darf nur planen, nicht ausführen", before, game.serialize())
        assertEquals("Planung darf keine Zug-Historie erzeugen", 0, game.getMoveCount())
        assertTrue("Planung darf keinen LastMove erzeugen", game.lastMove == null)
        assertFalse("Planung muss GameLog.muted wieder zurücksetzen", GameLog.muted)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertEquals(game.tableau[0], action.from)
        assertEquals(game.tableau[1], action.to)
    }

    @Test
    fun stufe2_mehrAktionsPlanFuehrtFreistelleUndHandZugAus() {
        val game = freistellenScenario()
        val ai = AiPlayer(1, AiDifficulty.HARD)
        val before = game.serialize()
        assertTrue(ai.chooseAction(game) is AiAction.Play)
        assertEquals(before, game.serialize())

        val actions = ai.takeTurn(game)

        assertTrue("Der Plan muss mehrere Aktionen enthalten, war $actions", actions >= 3)
        assertTrue("5♦ muss auf den 6♣-Stapel gelegt worden sein",
            game.tableau[1].cards.any { it.suit == Suit.KARO && it.rank == 5 })
        assertTrue("Die aufgedeckte Handkarte muss die neue Freistelle nutzen",
            game.tableau[0].cards.any { it.suit == Suit.HERZ && it.rank == 8 })
        assertTrue("Die Handkarte darf nicht auf die Ablage geworfen worden sein",
            game.wastes[1].cards.isEmpty())
    }

    @Test
    fun stufe3_externeAenderungInvalidiertVeraltetenPlan() {
        val game = freistellenScenario()
        val ai = AiPlayer(1, AiDifficulty.HARD)
        val planned = ai.chooseAction(game)
        assertTrue(planned is AiAction.Play)
        planned as AiAction.Play

        // Externe Änderung (z. B. Undo/Stopp/anderer Zug): Der geplante
        // Quellstapel ist leer – die alte Plan-Aktion darf nicht durchgereicht werden.
        game.tableau[0].cards.clear()
        val next = ai.chooseAction(game)

        assertFalse("Veraltete Plan-Aktion darf nicht erneut geliefert werden",
            next is AiAction.Play && next.from === game.tableau[0] && next.to === game.tableau[1])
        if (next is AiAction.Play) {
            assertTrue("Neu geplante Aktion muss legal sein", game.canMove(next.from, next.to))
        } else if (next is AiAction.PlaySequence) {
            assertTrue("Neu geplante Folge muss legal sein",
                game.canMoveSequence(next.from, next.startIndex, next.to))
        }
    }

    @Test
    fun stufe4_konkurrierendeFreistellenWerdenDeterministischGeprueft() {
        val game = baseGame()
        game.tableau[0].cards.add(card(Suit.KARO, 5, 0))
        game.tableau[1].cards.add(card(Suit.KREUZ, 6, 0))
        game.tableau[2].cards.add(card(Suit.KREUZ, 7, 0))
        game.tableau[3].cards.add(card(Suit.HERZ, 8, 0))
        blockRest(game, 4)
        game.hands[1].cards.add(card(Suit.HERZ, 9, 1, false))
        game.hands[0].cards.add(card(Suit.HERZ, 1, 0, true))

        val ai = AiPlayer(1, AiDifficulty.HARD)
        val before = game.serialize()
        val action = ai.chooseAction(game)

        assertEquals(before, game.serialize())
        assertTrue("Es muss ein Freistellen-Kandidat geplant werden, war $action", action is AiAction.Play)
        action as AiAction.Play
        assertEquals(game.tableau[0], action.from)
        assertEquals(game.tableau[1], action.to)
        assertTrue(game.canMove(action.from, action.to))
    }

    @Test
    fun stufe5_ablageWendenUndAufdeckenGehoerenInDieSimulation() {
        val game = baseGame(GameRules(
            handCardRule = HandCardRuleOption.MUST_PLAY,
            wasteCardsPlayable = false
        ))
        game.tableau[0].cards.add(card(Suit.KARO, 5, 0))
        game.tableau[1].cards.add(card(Suit.HERZ, 7, 0))
        game.tableau[1].cards.add(card(Suit.KREUZ, 6, 0))
        blockRest(game)
        // Hand leer, Ablage gefüllt, 13er leer: Ohne wasteCardsPlayable ist die
        // Ablage keine Quelle. Erst Wenden + Aufdecken macht die Karte spielbar.
        game.wastes[1].cards.add(card(Suit.KREUZ, 9, 1, true))
        game.hands[0].cards.add(card(Suit.HERZ, 1, 0, true))

        val ai = AiPlayer(1, AiDifficulty.HARD)
        val before = game.serialize()
        val action = ai.chooseAction(game)

        assertEquals("Planung darf das echte Brett nicht ändern", before, game.serialize())
        assertTrue("Die Freistelle muss trotz leerer Hand simuliert werden, war $action",
            action is AiAction.Play)
        action as AiAction.Play
        assertEquals(game.tableau[0], action.from)
        assertEquals(game.tableau[1], action.to)

        ai.takeTurn(game)
        assertTrue("5♦ muss auf 6♣ liegen",
            game.tableau[1].cards.any { it.suit == Suit.KARO && it.rank == 5 })
        assertTrue("Die gewendete Ablagekarte muss die Freistelle nutzen",
            game.tableau[0].cards.any { it.suit == Suit.KREUZ && it.rank == 9 })
        assertTrue(game.wastes[1].cards.isEmpty())
    }

    @Test
    fun stufe6_mustPlayNutztDieNeuEntstandeneFreistelle() {
        val game = freistellenScenario()
        val ai = AiPlayer(1, AiDifficulty.HARD)

        ai.takeTurn(game)

        assertTrue("5♦ muss im selben Zug auf 6♣ gelegt werden",
            game.tableau[1].cards.any { it.suit == Suit.KARO && it.rank == 5 })
        assertTrue("MUST_PLAY: Die offene Handkarte muss auf die Freistelle, nicht auf die Ablage",
            game.tableau[0].cards.any { it.suit == Suit.HERZ && it.rank == 8 })
        assertTrue(game.wastes[1].cards.isEmpty())
    }

    @Test
    fun stufe7_folgenZugWirdAufKopieGemapptUndDannAusgefuehrt() {
        val game = baseGame(GameRules(
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = true
        ))
        // Folge ♥6 → ♣5 (von unten nach oben absteigend, Farbe wechselnd).
        game.tableau[0].cards.add(card(Suit.HERZ, 6, 0))
        game.tableau[0].cards.add(card(Suit.KREUZ, 5, 0))
        game.tableau[1].cards.add(card(Suit.KREUZ, 7, 0))
        blockRest(game)
        game.hands[1].cards.add(card(Suit.HERZ, 9, 1, false))
        game.hands[0].cards.add(card(Suit.HERZ, 1, 0, true))

        val ai = AiPlayer(1, AiDifficulty.HARD)
        val before = game.serialize()
        val action = ai.chooseAction(game)

        assertEquals(before, game.serialize())
        assertTrue("Erwartet PlaySequence, war $action", action is AiAction.PlaySequence)
        action as AiAction.PlaySequence
        assertEquals(game.tableau[0], action.from)
        assertEquals(0, action.startIndex)
        assertEquals(game.tableau[1], action.to)

        assertTrue(ai.executeNext(game))
        assertTrue(game.tableau[0].cards.isEmpty())
        assertEquals(listOf(7, 6, 5), game.tableau[1].cards.map { it.rank })
    }

    @Test
    fun stufe8_seededZufallspartienNurLegaleAktionenOhneZyklus() {
        for (seed in 1L..5L) {
            val game = Game()
            game.newGame(kotlin.random.Random(seed))
            game.rules = GameRules(
                handCardRule = HandCardRuleOption.MUST_PLAY,
                sequenceMovesEnabled = false,
                autoRevealReserveTop = false
            )
            game.currentPlayer = 1
            val ai = AiPlayer(1, AiDifficulty.HARD, seed = seed)
            val seenStates = mutableSetOf<String>()
            var steps = 0

            while (steps < 128 && game.currentPlayer == 1 && !game.isGameOver()) {
                val action = ai.chooseAction(game)
                assertFalse("Seed $seed Schritt $steps: keine Aktion geplant", action is AiAction.None)
                when (action) {
                    is AiAction.Play -> assertTrue(
                        "Seed $seed Schritt $steps: illegaler geplanter Zug ${action.from.type} -> ${action.to.type}",
                        game.canMove(action.from, action.to)
                    )
                    is AiAction.PlaySequence -> assertTrue(
                        "Seed $seed Schritt $steps: illegale geplante Folge",
                        game.canMoveSequence(action.from, action.startIndex, action.to)
                    )
                    AiAction.TapHand, AiAction.TapReserve, AiAction.None -> {}
                }
                assertTrue("Seed $seed Schritt $steps: executeNext schlug fehl", ai.executeNext(game))
                assertTrue("Seed $seed Schritt $steps: Brettzustand wiederholt sich",
                    seenStates.add(game.serialize()))
                steps++
            }

            assertTrue("Seed $seed: Zug muss nach spätestens 128 Aktionen enden",
                game.currentPlayer != 1 || game.isGameOver())
            assertNotEquals("Seed $seed: KI darf nicht ohne Aktion stehen bleiben", 0, steps)
        }
    }

    @Test
    fun stufe9_gegnerAblageUndDreiFreistellenKette() {
        val game = baseGame(GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = false,
            wasteCardsPlayable = false,
            autoRevealReserveTop = false
        ))
        // Stapel 1 (unten -> oben): Q♥, J♣, 10♥
        game.tableau[0].cards.add(card(Suit.HERZ, 12, 0))
        game.tableau[0].cards.add(card(Suit.KREUZ, 11, 0))
        game.tableau[0].cards.add(card(Suit.HERZ, 10, 0))
        // Stapel 2: K♠, Q♦
        game.tableau[1].cards.add(card(Suit.PIK, 13, 0))
        game.tableau[1].cards.add(card(Suit.KARO, 12, 0))
        // Stapel 3: K♥, Q♣, J♦
        game.tableau[2].cards.add(card(Suit.HERZ, 13, 0))
        game.tableau[2].cards.add(card(Suit.KREUZ, 12, 0))
        game.tableau[2].cards.add(card(Suit.KARO, 11, 0))
        // Stapel 4 und 5 sind die zwei Freistellen; 6-8 sind verdeckte Asse
        // (keine Quelle, und als Ziel nimmt ein Ass keine Tableau-Karte an).
        for (i in 5 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 1, 0, false))
        }
        game.wastes[0].cards.add(card(Suit.KARO, 10, 0, true))
        // KI-Ass in der Ablage verhindert den vorzeitigen Sieg. Mit
        // wasteCardsPlayable=false ist die Ablage keine Quelle; ganz am Ende
        // landet das Ass auf einem Ass-Stapel und füllt kein Tableau-Feld.
        game.wastes[1].cards.add(card(Suit.PIK, 1, 1, true))
        game.hands[0].cards.add(card(Suit.HERZ, 1, 0, false))

        val ai = AiPlayer(1, AiDifficulty.HARD, seed = 42)
        val before = game.serialize()
        val first = ai.chooseAction(game)
        assertEquals("Die Planung darf das echte Brett nicht ändern", before, game.serialize())
        assertTrue("Erster Zug muss J♦ auf die gegnerische 10♦ sein, war $first",
            first is AiAction.Play)
        first as AiAction.Play
        assertEquals(game.tableau[2], first.from)
        assertEquals(game.wastes[0], first.to)

        ai.takeTurn(game)

        assertEquals("Gegnerische Ablage muss 10♦, J♦, Q♦ enthalten",
            listOf(10, 11, 12),
            game.wastes[0].cards.map { it.rank })
        assertTrue(game.wastes[0].cards.all { it.suit == Suit.KARO })
        assertEquals("Stapel 2 muss K♠, Q♥, J♣, 10♥ enthalten",
            listOf(13, 12, 11, 10),
            game.tableau[1].cards.map { it.rank })
        assertEquals(listOf(Suit.PIK, Suit.HERZ, Suit.KREUZ, Suit.HERZ),
            game.tableau[1].cards.map { it.suit })
        assertTrue("Stapel 1 muss geleert sein", game.tableau[0].cards.isEmpty())
        assertTrue("Die beiden ursprünglichen Freistellen müssen wieder leer sein",
            game.tableau[3].cards.isEmpty() && game.tableau[4].cards.isEmpty())
        assertEquals("Am Ende müssen genau drei Freistellen entstehen",
            3, game.tableau.count { it.cards.isEmpty() })
        assertEquals(listOf(13, 12), game.tableau[2].cards.map { it.rank })
    }
}
