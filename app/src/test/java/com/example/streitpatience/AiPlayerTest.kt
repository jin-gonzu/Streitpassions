package com.example.streitpatience

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit-Tests für den Computergegner (AiPlayer).
 * Aufbau: Leeres Spielfeld, dann gezielt Karten für jeden Fall.
 */
class AiPlayerTest {
    private lateinit var game: Game
    private val ai = AiPlayer(1)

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

    /** Füllt alle Tableau-Reihen mit Königen: Auf einen König passt keine Karte. */
    private fun blockTableau() {
        game.tableau.forEach { it.cards.add(card(Suit.PIK, 13, 0)) }
    }

    /**
     * Gibt Spieler 0 eine spielbare Karte, damit die künstliche Stellung
     * nicht als Blockade (Unentschieden) gewertet wird und der KI-Zug
     * regulär endet.
     */
    private fun keepAlive() {
        game.hands[0].cards.add(card(Suit.HERZ, 1, 0))
    }

    @Test
    fun testChooseAction_NoneWhenNotAiTurn() {
        game.currentPlayer = 0
        assertTrue(ai.chooseAction(game) is AiAction.None)
    }

    @Test
    fun testChooseAction_NoneWhenGameOver() {
        game.currentPlayer = 1
        // Spiel als beendet markieren: Blockade zählt als Unentschieden
        game.isDraw = true
        assertTrue(ai.chooseAction(game) is AiAction.None)
    }

    @Test
    fun testChooseAction_PlaysOwnKingOntoFoundation() {
        game.foundations[0].cards.add(card(Suit.PIK, 12, 0))
        game.reserves[1].cards.add(card(Suit.PIK, 13))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.reserves[1], action.from)
        assertSame(game.foundations[0], action.to)
    }

    @Test
    fun testChooseAction_PrefersAttackOverTableau() {
        // Eigene Handkarte ♠5 passt auf den gegnerischen Dreizehner (♠6)
        game.hands[1].cards.add(card(Suit.PIK, 5))
        game.reserves[0].cards.add(card(Suit.PIK, 6, 0))
        val action = ai.chooseAction(game)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame(game.reserves[0], action.to)
    }

    @Test
    fun testChooseAction_TableauToTableauWithSingleCardCreatesSpace() {
        // Tableau→Tableau mit einzelner Karte ist legitim (Score 80, Freistelle
        // erschaffen) und darf ausgeführt werden – aber nicht als Angriff (89).
        game.tableau[0].cards.add(card(Suit.PIK, 9, 0))   // ♠9
        game.tableau[1].cards.add(card(Suit.HERZ, 8, 0))  // ♥8 passt auf ♠9
        // Alle übrigen Tableau-Felder blockieren, damit nur ♥8→♠9 infrage kommt
        for (i in 2 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        game.reserves[1].cards.add(card(Suit.KARO, 13))    // unspielbar, verhindert Spielende
        game.reserves[1].cards.add(card(Suit.HERZ, 13))
        keepAlive()
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.tableau[1], action.from)
        assertSame(game.tableau[0], action.to)
    }

    @Test
    fun testChooseAction_PlaysOwnCardOntoEmptyTableau() {
        // Leeres Tableau nimmt jede Karte auf; eigene Reserve wird geleert
        game.reserves[1].cards.add(card(Suit.HERZ, 7))
        val action = ai.chooseAction(game)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.reserves[1], action.from)
        assertSame(game.tableau.first(), action.to)
    }

    @Test
    fun testExecuteNext_FlipsFaceDownHandCard() {
        game.hands[1].cards.add(card(Suit.PIK, 5, 1, false))
        assertTrue(ai.executeNext(game))
        assertEquals("Karte sollte aufgedeckt sein", true, game.hands[1].top?.faceUp)
        assertEquals("Zug darf nicht wechseln", 1, game.currentPlayer)
    }

    @Test
    fun testExecuteNext_DiscardsFaceUpHandCardToEndTurn() {
        // König ♥ passt nirgendwo hin: Ass-Stapel bräuchte Dame ♥,
        // Tableau ist mit Königen blockiert
        blockTableau()
        game.hands[1].cards.add(card(Suit.HERZ, 13))
        assertTrue(ai.executeNext(game))
        assertEquals("Ablage muss den Zug beenden", 0, game.currentPlayer)
        assertEquals(Suit.HERZ, game.wastes[1].top?.suit)
    }

    @Test
    fun testTakeTurn_PlaysAceThenDiscardsAndPasses() {
        blockTableau()
        keepAlive()
        game.hands[1].cards.add(card(Suit.HERZ, 13, 1, false))      // König ♥ (verdeckt, unten)
        game.hands[1].cards.add(card(Suit.PIK, 1))                  // Ass ♠ (offen, oben)
        val actions = ai.takeTurn(game)
        assertTrue("Mindestens zwei Aktionen erwartet, war $actions", actions >= 2)
        // Ass wurde auf einen Ass-Stapel gespielt
        assertTrue(
            "Ass ♠ muss auf einem Ass-Stapel liegen",
            game.foundations.any { it.top?.suit == Suit.PIK && it.top?.rank == 1 }
        )
        // König wurde auf die eigene Ablage gelegt (Zug beendet)
        assertEquals(Suit.HERZ, game.wastes[1].top?.suit)
        assertEquals(0, game.currentPlayer)
    }

    @Test
    fun testTakeTurn_PassesWhenNoMovesAvailable() {
        // KI hat nur eine unspielbare Karte auf dem Dreizehner, Hand/Ablage leer
        blockTableau()
        game.reserves[1].cards.add(card(Suit.KARO, 2))
        ai.takeTurn(game)
        assertEquals("Zug muss abgegeben werden", 0, game.currentPlayer)
        assertEquals("Karte muss liegen bleiben", 1, game.reserves[1].cards.size)
    }

    @Test
    fun testTakeTurn_NeverMissesFoundationMoveBeforeTurnEnd() {
        // Bei Zugende darf kein Ass-Stapel-Zug mehr möglich sein,
        // sonst könnte der Mensch "Stopp!" rufen
        blockTableau()
        game.foundations[0].cards.add(card(Suit.PIK, 12, 0))        // Dame ♠ liegt offen
        game.hands[1].cards.add(card(Suit.PIK, 13))                 // König ♠ auf der Hand
        // Unspielbare Reserve-Karte verhindert, dass die KI direkt gewinnt
        game.reserves[1].cards.add(card(Suit.KARO, 2))
        keepAlive()
        ai.takeTurn(game)
        // Der König ♠ muss auf die Dame ♠ (Ass-Stapel) gespielt worden sein,
        // bevor die KI ihren Zug beendet hat.
        assertTrue(
            "König ♠ muss auf einem Ass-Stapel liegen",
            game.foundations.any { it.top?.suit == Suit.PIK && it.top?.rank == 13 }
        )
    }

    // ========== Serialisierung des Spielmodus ==========

    @Test
    fun testVsAiSerializationRoundtrip() {
        game.vsAi = true
        val restored = Game()
        restored.deserialize(game.serialize())
        assertTrue("vsAi muss erhalten bleiben", restored.vsAi)
    }

    @Test
    fun testVsAiDefaultFalseForOldSaves() {
        game.vsAi = true
        val legacyJson = JSONObject(game.serialize()).apply { remove("vsAi") }.toString()
        val restored = Game()
        restored.deserialize(legacyJson)
        assertFalse("Alte Spielstände sind standardmäßig 2-Spieler", restored.vsAi)
    }
}
