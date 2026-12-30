package com.example.streitpatience

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class GameTest {
    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        // Klassische Regeln festsetzen; Tests für einzelne Hausregeln setzen
        // ihren Wert selbst (Default ist inzwischen der neue Standard).
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = true,
            autoRevealReserveTop = true
        )
    }

    // ========== TESTS FÃœR newGame() UND INITIALISIERUNG ==========

    @Test
    fun testNewGame_CreatesCorrectNumberOfPiles() {
        val allPiles = game.hands + game.wastes + game.reserves + game.tableau + game.foundations
        assertEquals(22, allPiles.size) // 2 hands + 2 wastes + 2 reserves + 8 tableau + 8 foundations
    }

    @Test
    fun testNewGame_EachPlayerHas13ReserveCards() {
        game.newGame()
        assertEquals(13, game.reserves[0].cards.size)
        assertEquals(13, game.reserves[1].cards.size)
    }

    @Test
    fun testNewGame_ReserveTopCardIsFaceUp() {
        game.newGame()
        assertTrue(game.reserves[0].top?.faceUp == true)
        assertTrue(game.reserves[1].top?.faceUp == true)
    }

    @Test
    fun testNewGame_EachPlayerHasHandCards() {
        game.newGame()
        // Jeder Spieler sollte Karten auf der Hand haben
        // 52 Karten pro Spieler - 13 Reserve = 39, aber 4 gehen ins Tableau
        // Also: 39 - 4 = 35? Lass uns die tatsÃ¤chliche Anzahl prÃ¼fen
        val player0Total = game.reserves[0].cards.size + game.hands[0].cards.size +
            game.wastes[0].cards.size + game.tableau.subList(4, 8).sumOf { it.cards.size }
        val player1Total = game.reserves[1].cards.size + game.hands[1].cards.size +
            game.wastes[1].cards.size + game.tableau.subList(0, 4).sumOf { it.cards.size }
        
        // Jeder Spieler sollte 52 Karten insgesamt haben
        assertEquals(52, player0Total)
        assertEquals(52, player1Total)
    }

    @Test
    fun testNewGame_TableauHas8Cards() {
        game.newGame()
        // 4 Karten fÃ¼r Spieler 0 (Tableau 0-3) + 4 Karten fÃ¼r Spieler 1 (Tableau 4-7)
        val tableauCards = game.tableau.sumOf { it.cards.size }
        assertEquals(8, tableauCards)
    }

    @Test
    fun testNewGame_TableauCardsAreFaceUp() {
        game.newGame()
        for (pile in game.tableau) {
            if (pile.cards.isNotEmpty()) {
                assertTrue("Tableau card should be face up", pile.top?.faceUp == true)
            }
        }
    }

    @Test
    fun testNewGame_HandsAreFaceDown() {
        game.newGame()
        for (card in game.hands[0].cards) {
            assertFalse("Hand cards should be face down initially", card.faceUp)
        }
        for (card in game.hands[1].cards) {
            assertFalse("Hand cards should be face down initially", card.faceUp)
        }
    }

    @Test
    fun testNewGame_StartPlayerIsSet() {
        game.newGame()
        // Der Startspieler wird basierend auf der hÃ¶heren Dreizehner-Karte bestimmt
        assertTrue(game.currentPlayer == 0 || game.currentPlayer == 1)
    }

    @Test
    fun testNewGame_StartPlayer_HigherRankStarts() {
        // Teste mehrere Spiele, um zu prÃ¼fen, dass der Spieler mit der hÃ¶heren Dreizehner-Karte beginnt
        val games = mutableListOf<Game>()
        repeat(25) {
            games.add(Game())
        }
        
        for (g in games) {
            val rank0 = g.reserves[0].top?.rank ?: 0
            val rank1 = g.reserves[1].top?.rank ?: 0
            
            if (rank1 > rank0) {
                assertEquals("Player 1 should start when their top reserve card has higher rank", 1, g.currentPlayer)
            } else if (rank0 > rank1) {
                assertEquals("Player 0 should start when their top reserve card has higher rank", 0, g.currentPlayer)
            }
            // Wenn die RÃ¤nge gleich sind, entscheidet die Farbe (Rot gewinnt) oder der Zufall
        }
    }

    @Test
    fun testDetermineStartPlayer_HigherRankStarts() {
        val low = Card(Suit.PIK, 5, 0)
        val high = Card(Suit.HERZ, 10, 1)
        assertEquals("Higher rank (player 0) should start", 0, game.determineStartPlayer(high, low))
        assertEquals("Higher rank (player 1) should start", 1, game.determineStartPlayer(low, high))
    }

    @Test
    fun testDetermineStartPlayer_EqualRank_RedBeatsBlack() {
        val red = Card(Suit.KARO, 7, 0)
        val black = Card(Suit.KREUZ, 7, 1)
        assertEquals("Red suit (player 0) should start on equal rank", 0, game.determineStartPlayer(red, black))
        assertEquals("Red suit (player 1) should start on equal rank", 1, game.determineStartPlayer(black, red))
    }

    @Test
    fun testDetermineStartPlayer_EqualRankSameColor_RandomResult() {
        val herz = Card(Suit.HERZ, 3, 0)
        val karo = Card(Suit.KARO, 3, 1)
        val results = (1..100).map { game.determineStartPlayer(herz, karo) }.toSet()
        assertTrue(
            "Same color and rank should be decided randomly (both players possible)",
            results.containsAll(listOf(0, 1))
        )
    }

    // ========== TESTS FÃœR isSource() ==========

    @Test
    fun testIsSource_OwnHandIsSource() {
        game.newGame()
        // Handkarten sind nach newGame face-down; erst face-up + eigener Zug macht sie zur Quelle
        game.currentPlayer = 0
        game.hands[0].top?.faceUp = true
        assertTrue(game.isSource(game.hands[0]))
        game.currentPlayer = 1
        game.hands[1].top?.faceUp = true
        assertTrue(game.isSource(game.hands[1]))
    }

    @Test
    fun testIsSource_OwnReserveIsSource() {
        game.newGame()
        // Reserve-Top ist nach newGame face-up; Quelle nur für den Spieler am Zug
        game.currentPlayer = 0
        assertTrue(game.isSource(game.reserves[0]))
        game.currentPlayer = 1
        assertTrue(game.isSource(game.reserves[1]))
    }

    @Test
    fun testIsSource_WasteIsNotSourceWhenRuleDisabled() {
        game.newGame()
        game.currentPlayer = 0
        game.rules = GameRules(wasteCardsPlayable = false, handCardRule = HandCardRuleOption.FREE)
        // Wastes kÃ¶nnen auch Quellen sein, wenn sie Karten haben
        // Aber standardmÃ¤ÃŸig sind sie leer nach newGame
        // Lass uns eine Karte auf den Waste legen
        game.hands[0].top?.faceUp = true
        assertTrue(game.move(game.hands[0], game.wastes[0])) // Hand -> eigener Waste
        
        // Jetzt sollte der Waste des aktuellen Spielers eine Quelle sein
        // Aber nur wenn er Karten hat und die oberste face-up ist
        // Hausregel aus: Waste ist Ziel-Stapel und laut isSource() keine Quelle
        assertFalse(game.isSource(game.wastes[0]))
    }

    @Test
    fun testIsSource_WasteIsSourceByDefault() {
        game.newGame()
        game.currentPlayer = 0
        // Hausregel wasteCardsPlayable ist Standard (an): oberste aufgedeckte
        // Karte des eigenen Waste ist Zug-Quelle
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        assertTrue(game.isSource(game.wastes[0]))
    }

    @Test
    fun testIsSource_OpponentHandIsNotSource() {
        game.newGame()
        game.currentPlayer = 0
        assertFalse(game.isSource(game.hands[1]))
    }

    @Test
    fun testIsSource_OpponentReserveIsNotSource() {
        game.newGame()
        game.currentPlayer = 0
        assertFalse(game.isSource(game.reserves[1]))
    }

    @Test
    fun testIsSource_FaceDownCardIsNotSource() {
        game.newGame()
        // Die Handkarten sind alle face-down
        assertFalse(game.isSource(game.hands[0])) // Sollte false sein, weil faceDown
    }

    @Test
    fun testIsSource_TableauIsSource() {
        game.newGame()
        assertTrue(game.isSource(game.tableau[0]))
    }

    @Test
    fun testIsSource_FoundationIsNotSource() {
        game.newGame()
        assertFalse(game.isSource(game.foundations[0]))
    }

    @Test
    fun testIsSource_AfterGameWon_ReturnsFalse() {
        game.newGame()
        // Simuliere ein gewonnenes Spiel
        game.winner = 0
        assertFalse(game.isSource(game.hands[0]))
    }

    // ========== Hausregel wasteCardsPlayable (eigener Waste als Zug-Quelle) ==========

    /** Raeumt alle Stapel und haelt Spieler 0 mit einer Reserve-Karte am Leben. */
    private fun wasteRuleBoard() {
        game.allPiles.forEach { it.cards.clear() }
        game.winner = null
        game.isDraw = false
        game.currentPlayer = 0
        // Verhindert, dass checkWinner() nach dem Leeren von Hand und Waste
        // vorzeitig einen Sieger bestimmt.
        game.reserves[0].cards.add(Card(Suit.PIK, 7, 0, false))
    }

    @Test
    fun testWasteRule_Disabled_WasteIsNoSource() {
        wasteRuleBoard()
        game.rules = GameRules(wasteCardsPlayable = false, handCardRule = HandCardRuleOption.FREE)
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        assertFalse("Mit ausgeschalteter Hausregel ist der Waste keine Quelle", game.isSource(game.wastes[0]))
        assertFalse(game.canMove(game.wastes[0], game.tableau[0]))
    }

    @Test
    fun testWasteRule_DefaultOn_WasteIsSource() {
        wasteRuleBoard()
        game.rules = GameRules() // wasteCardsPlayable = true (Standard-Hausregel)
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        assertTrue("Standardmäßig (Hausregel an) ist der eigene Waste eine Quelle", game.isSource(game.wastes[0]))
        assertTrue(game.canMove(game.wastes[0], game.tableau[0]))
    }

    @Test
    fun testWasteRule_Enabled_TopOwnWasteCardIsSource() {
        wasteRuleBoard()
        game.rules = GameRules(wasteCardsPlayable = true, handCardRule = HandCardRuleOption.FREE)
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        assertTrue(game.isSource(game.wastes[0]))
        // Nur der eigene Waste des Spielers am Zug ...
        game.wastes[1].cards.add(Card(Suit.HERZ, 5, 1, true))
        assertFalse(game.isSource(game.wastes[1]))
        // ... und nur mit aufgedeckter oberster Karte
        game.wastes[0].cards.clear()
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, false))
        assertFalse(game.isSource(game.wastes[0]))
    }

    @Test
    fun testWasteRule_Enabled_WasteCardReachesBaseTargets() {
        wasteRuleBoard()
        game.rules = GameRules(wasteCardsPlayable = true, handCardRule = HandCardRuleOption.FREE)
        // Ass-Stapel: Karo-Ass vom Waste auf leeren Foundation
        game.wastes[0].cards.add(Card(Suit.KARO, 1, 0, true))
        assertTrue(game.canMove(game.wastes[0], game.foundations[0]))
        assertTrue(game.move(game.wastes[0], game.foundations[0]))
        assertEquals(0, game.wastes[0].cards.size)
        assertEquals("Waste-Zug beendet den Zug nicht", 0, game.currentPlayer)
        // Tableau: Herz 5 auf leeres Feld
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        assertTrue(game.canMove(game.wastes[0], game.tableau[0]))
        assertTrue(game.move(game.wastes[0], game.tableau[0]))
        // Streit auf gegnerischen Waste: Herz 5 auf Herz 4
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        game.wastes[1].cards.add(Card(Suit.HERZ, 4, 1, true))
        assertTrue(game.canMove(game.wastes[0], game.wastes[1]))
        // Streit auf gegnerischen Reserve-Stapel: Herz 5 auf Herz 6
        game.reserves[1].cards.add(Card(Suit.HERZ, 6, 1, true))
        assertTrue(game.canMove(game.wastes[0], game.reserves[1]))
    }

    @Test
    fun testWasteRule_Enabled_OwnWasteStaysHandOnlyTarget() {
        wasteRuleBoard()
        game.rules = GameRules(wasteCardsPlayable = true, handCardRule = HandCardRuleOption.FREE)
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        // Eigener Waste als Ziel bleibt der Handkarte vorbehalten
        assertFalse(game.canMove(game.wastes[0], game.wastes[0]))
        game.hands[0].cards.add(Card(Suit.PIK, 9, 0, true))
        assertTrue("Hand -> eigener Waste bleibt erlaubt", game.canMove(game.hands[0], game.wastes[0]))
    }

    // ========== TESTS FÃœR canMove() ==========

    @Test
    fun testCanMove_SamePile_ReturnsFalse() {
        game.newGame()
        assertFalse(game.canMove(game.hands[0], game.hands[0]))
    }

    @Test
    fun testCanMove_ToFoundation_AceStartsFoundation() {
        game.newGame()
        game.currentPlayer = 0
        // Lege ein Ass auf eine leere Foundation
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        
        assertTrue(game.canMove(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testCanMove_ToFoundation_SequentialCards() {
        game.newGame()
        game.currentPlayer = 0
        // Lege ein Ass auf Foundation
        val ace = Card(Suit.HERZ, 1, 0, true)
        val two = Card(Suit.HERZ, 2, 0, true)
        
        game.foundations[0].cards.add(ace)
        game.hands[0].cards.add(two)
        
        assertTrue(game.canMove(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testCanMove_ToFoundation_WrongSuit_ReturnsFalse() {
        game.newGame()
        val aceHearts = Card(Suit.HERZ, 1, 0, true)
        val twoDiamonds = Card(Suit.KARO, 2, 0, true)
        
        game.foundations[0].cards.add(aceHearts)
        game.hands[0].cards.add(twoDiamonds)
        
        assertFalse(game.canMove(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testCanMove_ToFoundation_WrongRank_ReturnsFalse() {
        game.newGame()
        val ace = Card(Suit.HERZ, 1, 0, true)
        val three = Card(Suit.HERZ, 3, 0, true) // Sollte 2 sein
        
        game.foundations[0].cards.add(ace)
        game.hands[0].cards.add(three)
        
        assertFalse(game.canMove(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testCanMove_ToTableau_AlternatingColors() {
        game.newGame()
        game.currentPlayer = 0
        // Rote Karte (Herz) auf schwarze Karte (Kreuz)
        val redCard = Card(Suit.HERZ, 5, 0, true)
        val blackCard = Card(Suit.KREUZ, 6, 0, true)
        
        game.tableau[0].cards.add(blackCard)
        game.hands[0].cards.add(redCard)
        
        assertTrue(game.canMove(game.hands[0], game.tableau[0]))
    }

    @Test
    fun testCanMove_ToTableau_SameColor_ReturnsFalse() {
        game.newGame()
        // Beide rot
        val redCard1 = Card(Suit.HERZ, 5, 0, true)
        val redCard2 = Card(Suit.KARO, 6, 0, true)
        
        game.tableau[0].cards.add(redCard2)
        game.hands[0].cards.add(redCard1)
        
        assertFalse(game.canMove(game.hands[0], game.tableau[0]))
    }

    @Test
    fun testCanMove_ToTableau_DescendingRank() {
        game.newGame()
        game.currentPlayer = 0
        // 5 auf 6 (absteigend)
        val five = Card(Suit.HERZ, 5, 0, true)
        val six = Card(Suit.KREUZ, 6, 0, true)
        
        game.tableau[0].cards.add(six)
        game.hands[0].cards.add(five)
        
        assertTrue(game.canMove(game.hands[0], game.tableau[0]))
    }

    @Test
    fun testCanMove_ToTableau_AscendingRank_ReturnsFalse() {
        game.newGame()
        // 7 auf 6 (aufsteigend - falsch)
        val seven = Card(Suit.HERZ, 7, 0, true)
        val six = Card(Suit.KREUZ, 6, 0, true)
        
        game.tableau[0].cards.add(six)
        game.hands[0].cards.add(seven)
        
        assertFalse(game.canMove(game.hands[0], game.tableau[0]))
    }

    @Test
    fun testCanMove_ToTableau_EmptyTableau() {
        game.newGame()
        game.currentPlayer = 0
        game.tableau[0].cards.clear() // nach newGame liegt hier bereits 1 Karte
        // Leere Tableau kann jede Karte aufnehmen
        val king = Card(Suit.HERZ, 13, 0, true)
        game.hands[0].cards.add(king)
        
        // Tableau 4-7 gehÃ¶ren zu Spieler 1, also kÃ¶nnen wir nicht darauf legen
        // Tableau 0-3 gehÃ¶ren zu Spieler 0
        assertTrue(game.canMove(game.hands[0], game.tableau[0]))
    }

    @Test
    fun testCanMove_ToWaste_OwnWasteFromHand() {
        game.newGame()
        game.currentPlayer = 0
        // Von der eigenen Hand auf den eigenen Waste
        val card = Card(Suit.HERZ, 5, 0, true)
        game.hands[0].cards.add(card)
        
        assertTrue(game.canMove(game.hands[0], game.wastes[0]))
    }

    @Test
    fun testCanMove_ToWaste_OpponentWaste_ReturnsFalse() {
        game.newGame()
        val card = Card(Suit.HERZ, 5, 0, true)
        game.hands[0].cards.add(card)
        
        // Kann nicht auf den Waste des Gegners legen
        assertFalse(game.canMove(game.hands[0], game.wastes[1]))
    }

    @Test
    fun testCanMove_ToReserve_OpponentReserve_SameSuit_SequentialRank() {
        game.newGame()
        // Auf den Reserve-Stapel des Gegners: gleiche Farbe und aufeinanderfolgender Rang
        val fiveHearts = Card(Suit.HERZ, 5, 0, true)
        val sixHearts = Card(Suit.HERZ, 6, 1, true)
        
        game.reserves[1].cards.add(sixHearts)
        game.hands[0].cards.add(fiveHearts)
        game.currentPlayer = 0
        
        assertTrue(game.canMove(game.hands[0], game.reserves[1]))
    }

    @Test
    fun testCanMove_ToReserve_OpponentReserve_WrongSuit_ReturnsFalse() {
        game.newGame()
        val fiveHearts = Card(Suit.HERZ, 5, 0, true)
        val sixDiamonds = Card(Suit.KARO, 6, 1, true)
        
        game.reserves[1].cards.add(sixDiamonds)
        game.hands[0].cards.add(fiveHearts)
        game.currentPlayer = 0
        
        assertFalse(game.canMove(game.hands[0], game.reserves[1]))
    }

    @Test
    fun testCanMove_ToReserve_OwnReserve_ReturnsFalse() {
        game.newGame()
        game.currentPlayer = 0
        game.reserves[0].cards.clear() // leerer gegnerischer Stapel -> fitsOpponent false
        val card = Card(Suit.HERZ, 5, 0, true)
        game.hands[0].cards.add(card)
        
        // Kann nicht auf die eigene Reserve legen
        assertFalse(game.canMove(game.hands[0], game.reserves[0]))
    }

    // ========== TESTS FÃœR move() ==========

    @Test
    fun testMove_ValidMove_ReturnsTrue() {
        game.newGame()
        game.currentPlayer = 0
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        
        assertTrue(game.move(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testMove_InvalidMove_ReturnsFalse() {
        game.newGame()
        val two = Card(Suit.HERZ, 2, 0, true)
        game.hands[0].cards.add(two)
        
        // 2 kann nicht auf eine leere Foundation (nur Ass kann das)
        assertFalse(game.move(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testMove_InvalidMove_DoesNotChangeState() {
        game.newGame()
        val card = Card(Suit.HERZ, 2, 0, true)
        val initialSize = game.hands[0].cards.size
        game.hands[0].cards.add(card)
        
        val moveResult = game.move(game.hands[0], game.foundations[0])
        
        assertFalse(moveResult)
        // Der Zustand sollte unverÃ¤ndert sein
        assertEquals(initialSize + 1, game.hands[0].cards.size)
        assertEquals(0, game.foundations[0].cards.size)
    }

    @Test
    fun testMove_ValidMove_TransfersCard() {
        game.newGame()
        game.currentPlayer = 0
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        val initialHandSize = game.hands[0].cards.size
        
        assertTrue(game.move(game.hands[0], game.foundations[0]))
        
        assertEquals(initialHandSize - 1, game.hands[0].cards.size)
        assertEquals(1, game.foundations[0].cards.size)
        assertEquals(ace, game.foundations[0].top)
    }

    // ========== Hausregel autoRevealReserveTop (13er-Karte automatisch umdrehen) ==========

    @Test
    fun testMove_FromReserve_AutoRevealOn_BehaviorUnchanged() {
        game.newGame()
        game.rules = GameRules(autoRevealReserveTop = true) // explizit AN (nicht mehr Default)
        val card1 = Card(Suit.HERZ, 1, 0, true)
        val card2 = Card(Suit.HERZ, 2, 0, false) // Face down

        game.currentPlayer = 0
        game.reserves[0].cards.add(card2) // face-down Karte liegt unten
        game.reserves[0].cards.add(card1) // Ass (face-up, Rang 1) liegt oben

        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        // Bisheriges Verhalten: neue Top-Karte wird automatisch aufgedeckt
        assertTrue(game.reserves[0].top?.faceUp == true)
        // Undo stellt den verdeckten Zustand der darunterliegenden Karte wieder her
        assertTrue(game.undo())
        assertEquals(card1, game.reserves[0].top)
        assertTrue(game.reserves[0].top?.faceUp == true)
        assertTrue(game.reserves[0].cards[game.reserves[0].cards.lastIndex - 1].faceUp == false)
    }

    @Test
    fun testMove_FromReserve_AutoRevealDefaultOff_TopStaysFaceDown() {
        game.newGame()
        game.rules = GameRules() // Default: autoRevealReserveTop = false (Standard aus)
        val card1 = Card(Suit.HERZ, 1, 0, true)
        val card2 = Card(Suit.HERZ, 2, 0, false) // Face down

        game.currentPlayer = 0
        game.reserves[0].cards.add(card2) // face-down Karte liegt unten
        game.reserves[0].cards.add(card1) // Ass (face-up, Rang 1) liegt oben

        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        // Standard (aus): Die neue Top-Karte bleibt verdeckt und ist nicht spielbar
        assertTrue(game.reserves[0].top?.faceUp == false)
        assertFalse(game.isSource(game.reserves[0]))
        // Erst per Tap wird sie aufgedeckt und spielbar
        assertTrue(game.tapReserve(game.reserves[0]))
        assertTrue(game.reserves[0].top?.faceUp == true)
        assertTrue(game.isSource(game.reserves[0]))
    }

    @Test
    fun testMove_FromReserve_AutoRevealDisabled_FaceDownTopNotPlayable() {
        game.newGame()
        game.rules = GameRules(autoRevealReserveTop = false)
        val card1 = Card(Suit.HERZ, 1, 0, true)
        val card2 = Card(Suit.HERZ, 2, 0, false) // Face down

        game.currentPlayer = 0
        game.reserves[0].cards.add(card2) // face-down Karte liegt unten
        game.reserves[0].cards.add(card1) // Ass (face-up, Rang 1) liegt oben

        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        // Regel aus: Die neue Top-Karte bleibt verdeckt ...
        assertTrue(game.reserves[0].top?.faceUp == false)
        // ... und ist als verdeckte Karte NICHT spielbar (kein Blind Draw) ...
        assertFalse(game.isSource(game.reserves[0]))
        assertFalse(game.canMove(game.reserves[0], game.foundations[0]))
        // Erst nach manuellem Aufdecken per tapReserve() wird sie spielbar
        assertTrue(game.tapReserve(game.reserves[0]))
        assertTrue(game.reserves[0].top?.faceUp == true)
        assertTrue(game.isSource(game.reserves[0]))
        assertTrue(game.canMove(game.reserves[0], game.foundations[0]))
        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        assertEquals(card2, game.foundations[0].top)
    }

    @Test
    fun testMove_FromReserve_AutoRevealDisabled_FaceUpTopStillPlayable() {
        game.newGame()
        game.rules = GameRules(autoRevealReserveTop = false)
        game.currentPlayer = 0
        // Offene Top-Karte bleibt auch bei deaktivierter Regel ganz normal spielbar
        game.reserves[0].cards.add(Card(Suit.KARO, 5, 0, false))
        game.reserves[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        assertTrue(game.isSource(game.reserves[0]))
        assertTrue(game.move(game.reserves[0], game.foundations[0]))
    }

    @Test
    fun testUndo_FromReserve_AutoRevealDisabled_RestoresFaceUp() {
        game.newGame()
        game.rules = GameRules(autoRevealReserveTop = false)
        val card1 = Card(Suit.HERZ, 1, 0, true)
        val card2 = Card(Suit.HERZ, 2, 0, false)

        game.currentPlayer = 0
        game.reserves[0].cards.add(card2)
        game.reserves[0].cards.add(card1)

        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        // Regel aus: neue Top-Karte bleibt verdeckt und ist nicht spielbar
        assertTrue(game.reserves[0].top?.faceUp == false)
        assertFalse(game.isSource(game.reserves[0]))

        // Manuelles Aufdecken per tapReserve, dann spielen
        assertTrue(game.tapReserve(game.reserves[0]))
        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        assertEquals(card2, game.foundations[0].top)

        // Undo des Zugs: Karte liegt wieder offen auf der Reserve
        // (tapReserve hat sie ja aufgedeckt)
        assertTrue(game.undo())
        assertEquals(card2, game.reserves[0].top)
        assertTrue(game.reserves[0].top?.faceUp == true)

        // Undo des tapReserve: Karte liegt wieder verdeckt
        assertTrue(game.undo())
        assertTrue(game.reserves[0].top?.faceUp == false)

        // Undo des ersten Zugs: Karte liegt wieder offen auf der Reserve
        assertTrue(game.undo())
        assertEquals(card1, game.reserves[0].top)
        assertTrue(game.reserves[0].top?.faceUp == true)
    }

    // ========== Issue #46: tapReserve nur auf dem eigenen 13er-Stapel ==========

    @Test
    fun testTapReserve_OpponentReserve_ReturnsFalseAndLeavesCardUnchanged() {
        game.newGame()
        game.currentPlayer = 0
        // Issue #46: Der Spieler am Zug darf die verdeckte Top-Karte des
        // GEGNER-Stapels nicht aufdecken – sonst wäre sie ab sofort offen und
        // damit als Streit-Ziel legal (fitsOpponent verlangt nur faceUp).
        val opponentTop = game.reserves[1].top!!
        opponentTop.faceUp = false
        val ownTop = game.reserves[0].top!!
        ownTop.faceUp = false
        val historyBefore = game.moveHistory.size

        assertFalse(game.tapReserve(game.reserves[1]))
        assertFalse("Gegner-Karte darf nicht aufgedeckt werden", opponentTop.faceUp)
        assertEquals("Kein Historien-Eintrag", historyBefore, game.moveHistory.size)
        assertEquals("Kein Zugwechsel", 0, game.currentPlayer)
        assertNull(game.stoppClaimableFor)

        // Eigener Stapel bleibt wie bisher: Umdrehen erlaubt
        assertTrue(game.tapReserve(game.reserves[0]))
        assertTrue(ownTop.faceUp)
    }

    @Test
    fun testSerializeDeserialize_PreservesAutoRevealReserveTop() {
        game.newGame()
        game.rules = GameRules(autoRevealReserveTop = false)
        val restored = Game()
        restored.deserialize(game.serialize())
        assertFalse(restored.rules.autoRevealReserveTop)
        assertEquals(game.rules, restored.rules)
        // Ohne rules-Feld (altes Format) greift der Default false (Standard aus)
        val json = JSONObject(game.serialize())
        json.remove("rules")
        val restoredOld = Game()
        restoredOld.deserialize(json.toString())
        assertFalse(restoredOld.rules.autoRevealReserveTop)
    }

    @Test
    fun testMove_FromReserve_UncoversNextCard() {
        game.newGame()
        // FÃ¼ge eine Karte zur Reserve hinzu
        val card1 = Card(Suit.HERZ, 1, 0, true)
        val card2 = Card(Suit.HERZ, 2, 0, false) // Face down
        
        game.currentPlayer = 0
        game.reserves[0].cards.add(card2) // face-down Karte liegt unten
        game.reserves[0].cards.add(card1) // Ass (face-up, Rang 1) liegt oben
        
        val initialSize = game.reserves[0].cards.size
        
        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        
        assertEquals(initialSize - 1, game.reserves[0].cards.size)
        // Die nÃ¤chste Karte sollte jetzt face-up sein
        assertTrue(game.reserves[0].top?.faceUp == true)
    }

    @Test
    fun testMove_ToWaste_EndsTurn() {
        game.newGame()
        game.currentPlayer = 0
        val card = Card(Suit.HERZ, 5, 0, true)
        game.hands[0].cards.add(card)
        
        val initialPlayer = game.currentPlayer
        
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        
        // Der Zug sollte gewechselt haben
        assertEquals(1 - initialPlayer, game.currentPlayer)
    }

    @Test
    fun testMove_ToFoundation_DoesNotEndTurn() {
        game.newGame()
        game.currentPlayer = 0
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        
        val initialPlayer = game.currentPlayer
        
        assertTrue(game.move(game.hands[0], game.foundations[0]))
        
        // Der Zug sollte NICHT gewechselt haben
        assertEquals(initialPlayer, game.currentPlayer)
    }

    @Test
    fun testMove_ToTableau_DoesNotEndTurn() {
        game.newGame()
        game.currentPlayer = 0
        game.tableau[0].cards.clear() // leeres Tableau nimmt jede Karte auf
        val card = Card(Suit.HERZ, 5, 0, true)
        game.hands[0].cards.add(card)
        
        val initialPlayer = game.currentPlayer
        
        assertTrue(game.move(game.hands[0], game.tableau[0]))
        
        // Der Zug sollte NICHT gewechselt haben
        assertEquals(initialPlayer, game.currentPlayer)
    }

    // ========== TESTS FÃœR tapHand() ==========

    @Test
    fun testTapHand_DecksTopCard() {
        game.newGame()
        game.currentPlayer = 0
        val initialHandSize = game.hands[0].cards.size
        
        // Die oberste Karte sollte face-down sein
        val topCard = game.hands[0].top
        assertNotNull(topCard)
        val initialFaceUp = topCard!!.faceUp
        
        game.tapHand(game.hands[0])
        
        // Die oberste Karte sollte jetzt face-up sein
        val newTopCard = game.hands[0].top
        assertNotNull(newTopCard)
        assertTrue(newTopCard!!.faceUp)
        assertEquals(initialHandSize, game.hands[0].cards.size)
    }

    @Test
    fun testTapHand_EmptyHand_FlipsWasteAsFreeAction() {
        game.newGame()
        // Deterministisch: keine offenen Pflichtzuege auf dem Zufallsbrett
        game.allPiles.forEach { it.cards.clear() }
        // Leere die Hand und fÃ¼lle den Waste
        game.currentPlayer = 0
        game.hands[0].cards.clear()
        val card = Card(Suit.HERZ, 5, 0, true)
        game.wastes[0].cards.add(card)
        
        assertEquals(0, game.hands[0].cards.size)
        assertEquals(1, game.wastes[0].cards.size)
        
        val initialPlayer = game.currentPlayer
        game.tapHand(game.hands[0])
        
        // Die Hand sollte jetzt die Karten aus dem Waste haben (umgekehrt)
        assertEquals(1, game.hands[0].cards.size)
        assertEquals(0, game.wastes[0].cards.size)
        // Die Karte sollte face-down sein
        assertFalse(game.hands[0].top?.faceUp == true)
        // Issue #3: Das Wenden ist KEIN eigener Zug â€“ Spieler bleibt am Zug
        assertEquals(initialPlayer, game.currentPlayer)
        // Kein Stopp-Anspruch durch das Wenden
        assertNull(game.stoppClaimableFor)
    }

    @Test
    fun testTapHand_FlipWaste_IsUndoable() {
        game.newGame()
        game.currentPlayer = 0
        game.hands[0].cards.clear()
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, true))

        game.tapHand(game.hands[0])

        // Das Wenden ist eine freie Aktion (kein eigener Zug), seit Issue #14
        // aber rückgängig machbar: kein stilles Fehlschlagen von undo()
        assertEquals(0, game.getMoveCount())
        assertTrue(game.canUndo())
        assertTrue(game.undo())
        assertEquals(0, game.hands[0].cards.size)
        assertEquals(1, game.wastes[0].cards.size)
        assertFalse(game.canUndo())
    }

    @Test
    fun testTapHand_RevealCard_KeepsPlayerAndStoppState() {
        game.newGame()
        // Deterministisch: keine offenen Pflichtzuege auf dem Zufallsbrett
        game.allPiles.forEach { it.cards.clear() }
        game.hands[0].cards.add(Card(Suit.HERZ, 9, 0, false))
        game.currentPlayer = 0
        val initialPlayer = game.currentPlayer
        val initialHandSize = game.hands[0].cards.size
        assertFalse(game.hands[0].top!!.faceUp)

        game.tapHand(game.hands[0])

        // Karte aufdecken: unverÃ¤ndertes Verhalten (kein Zugwechsel, kein Stopp)
        assertTrue(game.hands[0].top!!.faceUp)
        assertEquals(initialHandSize, game.hands[0].cards.size)
        assertEquals(initialPlayer, game.currentPlayer)
        assertNull(game.stoppClaimableFor)
        assertEquals(0, game.getMoveCount())
    }

    @Test
    fun testTapHand_EmptyHandAndEmptyWaste_ChangesPlayer() {
        game.newGame()
        game.currentPlayer = 0
        // Leere sowohl Hand als auch Waste
        game.hands[0].cards.clear()
        game.wastes[0].cards.clear()
        
        val initialPlayer = game.currentPlayer
        game.tapHand(game.hands[0])
        
        // Der Spieler sollte gewechselt haben
        assertEquals(1 - initialPlayer, game.currentPlayer)
    }

    @Test
    fun testTapHand_WrongPlayer_ReturnsEarly() {
        game.newGame()
        game.currentPlayer = 1
        
        val initialHandSize = game.hands[0].cards.size
        
        // Spieler 0 versucht, die Hand von Spieler 1 zu tippen (sollte nichts passieren)
        // Aber die Methode prÃ¼ft nur, ob es die Hand des aktuellen Spielers ist
        // Also tippe ich die Hand von Spieler 1 als Spieler 1
        game.tapHand(game.hands[1])
        
        // FÃ¼r Spieler 0 sollte sich nichts geÃ¤ndert haben
        assertEquals(initialHandSize, game.hands[0].cards.size)
    }

    @Test
    fun testTapHand_AfterGameWon_ReturnsEarly() {
        game.newGame()
        game.winner = 0
        
        val initialHandSize = game.hands[0].cards.size
        
        game.tapHand(game.hands[0])
        
        // Nichts sollte passiert sein
        assertEquals(initialHandSize, game.hands[0].cards.size)
    }

    // ========== TESTS FÃœR checkWinner() UND GEWINNERERKENNUNG ==========

    @Test
    fun testWinnerDetection_Player0Wins() {
        game.newGame()
        game.currentPlayer = 0
        // Simuliere, dass Spieler 0 alle Karten losgeworden ist
        game.hands[0].cards.clear()
        game.wastes[0].cards.clear()
        game.reserves[0].cards.clear()
        
        game.checkWinner()
        
        assertEquals(0, game.winner)
    }

    @Test
    fun testWinnerDetection_Player1Wins() {
        game.newGame()
        // Simuliere, dass Spieler 1 alle Karten losgeworden ist
        game.currentPlayer = 1
        game.hands[1].cards.clear()
        game.wastes[1].cards.clear()
        game.reserves[1].cards.clear()
        
        game.checkWinner()
        
        assertEquals(1, game.winner)
    }

    @Test
    fun testWinnerDetection_NoWinnerYet() {
        game.newGame()
        // Normales Spiel, niemand hat gewonnen
        game.checkWinner()
        
        assertNull(game.winner)
    }

    @Test
    fun testWinnerDetection_Player0StillHasCards() {
        game.newGame()
        // Spieler 1 hat alle Karten los, aber Spieler 0 noch nicht
        game.currentPlayer = 1
        game.hands[1].cards.clear()
        game.wastes[1].cards.clear()
        game.reserves[1].cards.clear()
        
        game.checkWinner()
        
        // Spieler 1 sollte noch nicht gewonnen haben, weil Spieler 0 noch Karten hat
        // Aber die Logik prÃ¼ft nur den aktuellen Spieler
        assertEquals(1, game.winner)
    }

    @Test
    fun testMove_TriggersWinnerCheck() {
        game.newGame()
        // Leere alle Karten von Spieler 0
        game.hands[0].cards.clear()
        game.wastes[0].cards.clear()
        
        // Nur noch eine Karte in der Reserve
        game.reserves[0].cards.clear()
        
        // Spieler 0 ist am Zug, also sollte er gewinnen
        game.currentPlayer = 0
        
        // Irgendeine Bewegung ausfÃ¼hren (die den Winner-Check auslÃ¶st)
        val ace = Card(Suit.HERZ, 1, 1, true)
        game.hands[1].cards.add(ace)
        game.move(game.hands[1], game.foundations[0])
        
        // Spieler 1 sollte nicht gewonnen haben, weil er noch Karten hat
        assertNull(game.winner)
        
        // Jetzt leeren wir auch die letzten Karten von Spieler 1
        game.hands[1].cards.clear()
        game.wastes[1].cards.clear()
        game.reserves[1].cards.clear()
        
        game.currentPlayer = 1
        // Gueltiger Zug als Spieler 1 (Ass vom Tableau auf leere Foundation) loest checkWinner aus
        game.tableau[0].cards.clear()
        game.tableau[0].cards.add(Card(Suit.HERZ, 1, 1, true))
        assertTrue(game.move(game.tableau[0], game.foundations[0]))
        
        assertEquals(1, game.winner)
    }

    // ========== TESTS FÃœR canMove() MIT SPEZIFISCHEN REGELN ==========

    @Test
    fun testCanMove_DreizehnerToAceFoundation() {
        game.newGame()
        // Dreizehner (KÃ¶nig) auf Ass-Stapel ist eine spezielle Regel
        // Aber laut den Regeln: KÃ¶nig kann nicht auf Foundation (nur Ass bis KÃ¶nig in Reihenfolge)
        // Also: KÃ¶nig (13) kann nicht auf leere Foundation
        val king = Card(Suit.HERZ, 13, 0, true)
        game.hands[0].cards.add(king)
        
        assertFalse(game.canMove(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testCanMove_KingToEmptyTableau() {
        game.newGame()
        game.currentPlayer = 0
        game.tableau[0].cards.clear() // nach newGame liegt hier bereits 1 Karte
        val king = Card(Suit.HERZ, 13, 0, true)
        game.hands[0].cards.add(king)
        
        // KÃ¶nig kann auf leeres Tableau
        assertTrue(game.canMove(game.hands[0], game.tableau[0]))
    }

    @Test
    fun testCanMove_QueenToKingOnTableau() {
        game.newGame()
        game.currentPlayer = 0
        val king = Card(Suit.HERZ, 13, 0, true)
        val queen = Card(Suit.KREUZ, 12, 0, true) // Andere Farbe
        
        game.tableau[0].cards.add(king)
        game.hands[0].cards.add(queen)
        
        assertTrue(game.canMove(game.hands[0], game.tableau[0]))
    }

    // ========== HILFSMETHODEN FÃœR TESTS ==========

    private fun createCard(suit: Suit, rank: Int, owner: Int = 0, faceUp: Boolean = true): Card {
        return Card(suit, rank, owner, faceUp)
    }

    // ========== TESTS FÃœR isBlocked() ==========

    @Test
    fun testIsBlocked_NormalGameNotBlocked() {
        game = Game()
        assertFalse(game.isBlocked())
    }

    @Test
    fun testIsBlocked_GameWithValidMoveNotBlocked() {
        game = Game()
        // Add an ace to tableau that can be moved to foundation
        game.tableau[0].cards.clear()
        game.tableau[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        assertFalse(game.isBlocked())
    }

    @Test
    fun testIsBlocked_NoFaceUpCardsIsNotBlocked() {
        game = Game()
        // Make all cards face down
        for (pile in game.allPiles) {
            for (card in pile.cards) {
                card.faceUp = false
            }
        }
        // Mit dem Fix: Spieler können Hand-Karten aufdecken, also nicht blockiert
        // (außer Hand ist leer und Waste ist leer)
        // In einem neuen Spiel hat jeder Spieler Hand-Karten, die aufgedeckt werden können
        assertFalse(game.isBlocked())
    }

    @Test
    fun testIsBlocked_OnlyKingsOnTableauNotBlocked() {
        game = Game()
        // Clear all piles except tableau with kings
        for (pile in game.allPiles) {
            pile.cards.clear()
        }
        // Add kings to tableau (they can be moved to empty tableau)
        game.tableau[0].cards.add(Card(Suit.HERZ, 13, 0, true))
        game.tableau[1].cards.add(Card(Suit.KARO, 13, 0, true))
        
        // Kings can be moved to empty tableau, so game is not blocked
        assertFalse(game.isBlocked())
    }

    @Test
    fun testIsBlocked_WithWinnerNotBlocked() {
        game = Game()
        // Force a winner
        game.winner = 0
        // Game with winner is not blocked (it's already over)
        assertFalse(game.isBlocked())
    }

    // ========== NEUE TESTS FÜR DAS FIX: isBlocked() mit Hand-Aktionen ==========

    @Test
    fun testIsBlocked_FaceDownCardInHand_NotBlocked() {
        game = Game()
        // Leere alle Stapel außer eine face-down Karte in Hand von Spieler 0
        game.allPiles.forEach { it.cards.clear() }
        game.hands[0].cards.add(Card(Suit.HERZ, 5, 0, false))
        
        // Spieler 0 kann die Karte aufdecken durch tapHand -> nicht blockiert
        assertFalse(game.isBlocked())
    }

    @Test
    fun testIsBlocked_EmptyHandButHasWaste_NotBlocked() {
        game = Game()
        // Leere alle Stapel, aber Spieler 0 hat Waste mit Karten
        game.allPiles.forEach { it.cards.clear() }
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        
        // Spieler 0 kann Waste auf Hand zurücklegen durch tapHand -> nicht blockiert
        assertFalse(game.isBlocked())
    }

    @Test
    fun testIsBlocked_BothPlayersHaveFaceDownHandCards_NotBlocked() {
        game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.hands[0].cards.add(Card(Suit.HERZ, 5, 0, false))
        game.hands[1].cards.add(Card(Suit.KARO, 7, 1, false))
        
        // Beide Spieler können ihre Karten aufdecken -> nicht blockiert
        assertFalse(game.isBlocked())
    }

    @Test
    fun testIsBlocked_Player0HasFaceDownHand_Player1HasWaste_NotBlocked() {
        game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.hands[0].cards.add(Card(Suit.HERZ, 5, 0, false))
        game.wastes[1].cards.add(Card(Suit.KARO, 7, 1, true))
        
        // Beide Spieler haben Aktionen -> nicht blockiert
        assertFalse(game.isBlocked())
    }

    @Test
    fun testIsBlocked_TrueBlockade_AllHandsEmptyAllWastesEmptyNoValidMoves() {
        game = Game()
        game.allPiles.forEach { it.cards.clear() }
        
        // Erstelle eine Situation, in der wirklich keine Züge mehr möglich sind:
        // - Beide Spieler haben keine Hand-Karten und keine Waste-Karten
        // - Reserven sind leer
        // - Tableaus haben Karten, die nirgends hin können
        // - Foundations haben Karten, die nicht ergänzt werden können
        
        // Füge Reserve-Karten hinzu (aber die Spieler können sie nicht spielen, 
        // weil sie keine gültigen Ziele haben)
        game.reserves[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        game.reserves[1].cards.add(Card(Suit.KARO, 5, 1, true))
        
        // Fülle alle Tableaus mit Karten, die nicht zu den Reserve-Karten passen
        // 5 Herz kann auf 6 Kreuz/Pik (schwarz, Rang 6) oder auf Foundation wenn 4 Herz da ist
        // 5 Karo kann auf 6 Kreuz/Pik (schwarz, Rang 6) oder auf Foundation wenn 4 Karo da ist
        // Also: fülle Tableaus mit Karten, die nicht passen
        for (i in 0..7) {
            // Füge eine 7 Kreuz hinzu - 5 Herz/Karo kann nicht darauf (braucht 6)
            game.tableau[i].cards.add(Card(Suit.KREUZ, 7, 0, true))
        }
        
        // Fülle Foundations mit Karten, die nicht zu 5 passen
        for (i in 0..7) {
            // 5 braucht 4 auf Foundation - füge stattdessen 3 hinzu
            game.foundations[i].cards.add(Card(Suit.HERZ, 3, 0, true))
        }
        
        // Jetzt gibt es wirklich keine gültigen Züge mehr:
        // - Keine Hand-Aktionen (Hände sind leer)
        // - Keine Waste-Aktionen (Wastes sind leer)
        // - Reserve-Karten können nicht auf Tableau (7 Kreuz, braucht 6)
        // - Reserve-Karten können nicht auf Foundation (3 Herz, braucht 4)
        assertTrue(game.isBlocked())
    }

    @Test
    fun testIsBlocked_Player0HasNoActions_Player1HasFaceDownCard_NotBlocked() {
        game = Game()
        game.allPiles.forEach { it.cards.clear() }
        // Spieler 0: keine Hand, keine Waste, keine gültigen Züge
        // Spieler 1: hat face-down Karte in Hand
        game.hands[1].cards.add(Card(Suit.KARO, 7, 1, false))
        
        // Spieler 1 kann seine Karte aufdecken -> Spiel ist nicht blockiert
        assertFalse(game.isBlocked())
    }

    @Test
    fun testIsBlocked_Player0CanTapHand_Player1HasValidMove_NotBlocked() {
        game = Game()
        game.allPiles.forEach { it.cards.clear() }
        // Spieler 0: face-down Karte in Hand
        game.hands[0].cards.add(Card(Suit.HERZ, 5, 0, false))
        // Spieler 1: gültiger Zug verfügbar
        game.hands[1].cards.add(Card(Suit.KARO, 1, 1, true))
        
        // Beide Spieler haben Aktionen/Züge -> nicht blockiert
        assertFalse(game.isBlocked())
    }

    @Test
    fun testIsBlocked_ReserveCardsNotFaceUp_NoHandActions_NoValidMoves_IsBlocked() {
        game = Game()
        game.allPiles.forEach { it.cards.clear() }
        // Beide Spieler: leere Hände, leere Wastes
        // Reserven haben Karten, aber nur die oberste ist face-up
        game.reserves[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        game.reserves[1].cards.add(Card(Suit.KARO, 7, 1, true))
        // Aber keine gültigen Züge möglich (z.B. auf Tableau, das schon voll ist)
        game.tableau[0].cards.add(Card(Suit.KREUZ, 4, 0, true)) // 5 Herz kann nicht auf 4 Kreuz
        game.tableau[1].cards.add(Card(Suit.PIK, 6, 1, true)) // 7 Karo kann nicht auf 6 Pik
        
        // Prüfen: Können die Reserven-Karten irgendwo hin?
        // 5 Herz kann nicht auf 4 Kreuz (Farbe stimmt nicht: beide schwarz?)
        // Tatsächlich: Herz ist rot, Kreuz ist schwarz -> sollte passen!
        // Rang: 5 sollte auf 6 kommen, nicht auf 4
        // Also: 5 Herz auf 4 Kreuz: Rang stimmt nicht (5 != 4 + 1)
        
        // Lass uns eine Situation erstellen, wo wirklich keine Züge möglich sind
        game.allPiles.forEach { it.cards.clear() }
        // Füge Karten hinzu, die nirgends hingehören
        game.reserves[0].cards.add(Card(Suit.HERZ, 13, 0, true)) // König
        game.reserves[1].cards.add(Card(Suit.KARO, 13, 1, true)) // König
        // Tableaus haben schon Karten, die nicht passen
        game.tableau[0].cards.add(Card(Suit.HERZ, 12, 0, true)) // Dame
        game.tableau[1].cards.add(Card(Suit.KARO, 12, 1, true)) // Dame
        
        // Die Könige können auf leere Tableaus, also:
        // Wir müssen alle Tableaus füllen, sodass keine leeren mehr da sind
        for (i in 0..7) {
            if (game.tableau[i].cards.isEmpty()) {
                game.tableau[i].cards.add(Card(Suit.KREUZ, if (i % 2 == 0) 13 else 12, 0, true))
            }
        }
        
        // Jetzt sollten die Könige nicht mehr auf Tableau gelegt werden können
        // Aber sie könnten auf leere Foundations? Nein, nur Asse können das.
        
        // Tatsächlich: wenn alle Tableaus voll sind und keine gültigen Züge mehr,
        // und keine Hand-Aktionen mehr, dann sollte es blockiert sein
        
        // Vereinfachung: beide Spieler haben keine Hand, keine Waste, 
        // keine gültigen Züge von Reserve/Tableau
        game.allPiles.forEach { it.cards.clear() }
        // Füge Reserve-Karten hinzu, aber keine Ziele
        game.reserves[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        game.reserves[1].cards.add(Card(Suit.KARO, 5, 1, true))
        
        // Blockiere alle möglichen Ziele
        // Foundations: brauchen Asse
        // Tableaus: fülle mit Karten, die nicht passen
        for (i in 0..7) {
            game.tableau[i].cards.add(Card(Suit.KREUZ, 7, 0, true))
        }
        
        // Jetzt: 5 Herz kann nicht auf 7 Kreuz (Farbe: rot vs schwarz OK, aber Rang: 5 != 7 - 1 = 6)
        // 5 Karo kann nicht auf 7 Kreuz (Farbe: rot vs schwarz OK, aber Rang: 5 != 6)
        
        assertTrue(game.isBlocked())
    }

    @Test
    fun testIsBlocked_FaceDownReserveTop_TapReserveAvailable_NotBlocked() {
        // Issue #47: Das Aufdecken der eigenen verdeckten 13er-Spitze
        // (tapReserve) ist eine verfügbare Aktion – isBlocked() darf dann
        // nicht true liefern, sonst endet die Partie zu früh als Unentschieden.
        game.rules = GameRules(autoRevealReserveTop = false)
        game.allPiles.forEach { it.cards.clear() }
        // Beide Spieler: leere Hand, leere Ablage, keine normalen Züge
        // (Tableaus blockieren, Foundations brauchen Asse).
        game.reserves[0].cards.add(Card(Suit.HERZ, 5, 0, false)) // verdeckte Spitze
        game.reserves[1].cards.add(Card(Suit.KARO, 5, 1, false))
        for (i in 0..7) {
            game.tableau[i].cards.add(Card(Suit.KREUZ, 7, 0, true))
        }
        // Verdeckte Reserve-Spitze ist per tapReserve aufdeckbar -> keine Blockade
        assertFalse(game.isBlocked())
        // Die alte Blockade allein löst kein Remis mehr aus; maßgeblich ist die Dreifachwiederholung.
        game.currentPlayer = 0
        game.checkWinner()
        assertFalse(game.isDraw)
        assertTrue(game.winner == null)
        // Und der Spieler kann die Spitze tatsächlich aufdecken
        assertTrue(game.tapReserve(game.reserves[0]))
        assertTrue(game.reserves[0].top?.faceUp == true)
    }

    @Test
    fun testIsBlocked_SequenceMoveAvailable_NotBlocked() {
        // Issue #9: Mit aktiver Hausregel "Kartenfolgen verschieben" darf eine
        // Blockade nicht gewertet werden, solange ein legaler Folgenzug existiert.
        game.rules = GameRules(sequenceMovesEnabled = true)
        game.allPiles.forEach { it.cards.clear() }

        // Gueltige Folge (Kreuz 7, Herz 6, Pik 5) in Tableau 0:
        // Keine einzelne Karte davon hat ein Ziel (Pik 5 braucht rote 6,
        // Kreuz 7 ist nicht oberste Karte).
        game.tableau[0].cards.add(createCard(Suit.KREUZ, 7))
        game.tableau[0].cards.add(createCard(Suit.HERZ, 6))
        game.tableau[0].cards.add(createCard(Suit.PIK, 5))
        // Karo 8 in Tableau 1 nimmt die Folge als Ganzes auf (schwarz 7 auf rot 8),
        // aber keine einzelne Karte (Pik 5 passt nicht, Karo 8 hat kein Ziel).
        game.tableau[1].cards.add(createCard(Suit.KARO, 8))
        // Uebrige Tableaus blockieren: gleiche Farbe und Rang, keine Ziele.
        for (i in 2..7) {
            game.tableau[i].cards.add(createCard(Suit.HERZ, 12))
        }

        assertTrue(game.canMoveSequence(game.tableau[0], 0, game.tableau[1]))
        assertFalse(game.isBlocked()) // Folgenzug existiert -> keine Blockade
    }

    @Test
    fun testIsBlocked_SameBoardBlockedWithoutSequenceRule() {
        // Dieselbe Situation, Hausregel deaktiviert: nur dann ist es eine Blockade.
        game.rules = GameRules(sequenceMovesEnabled = false)
        game.allPiles.forEach { it.cards.clear() }
        game.tableau[0].cards.add(createCard(Suit.KREUZ, 7))
        game.tableau[0].cards.add(createCard(Suit.HERZ, 6))
        game.tableau[0].cards.add(createCard(Suit.PIK, 5))
        game.tableau[1].cards.add(createCard(Suit.KARO, 8))
        for (i in 2..7) {
            game.tableau[i].cards.add(createCard(Suit.HERZ, 12))
        }

        assertTrue(game.isBlocked())
    }

    // ========== TESTS FÃœR ZUGPRIORISIERUNG (Dreizehner â†’ Ass-Stapel â†’ Tableau â†’ Waste) ==========

    /** Leert das Brett nach newGame() und setzt deterministische Karten fÃ¼r Spieler 0. */
    private fun setupPriorityBoard() {
        game.newGame()
        game.allPiles.forEach { it.cards.clear() }
        game.currentPlayer = 0
        game.winner = null
    }

    @Test
    fun testMovePriority_InvalidMove_ReturnsNull() {
        setupPriorityBoard()
        val king = Card(Suit.HERZ, 13, 0, true)
        game.tableau[0].cards.add(king)
        // Gleicher Stapel ist nie ein gÃ¼ltiger Zug
        assertNull(game.movePriority(game.tableau[0], game.tableau[0]))
    }

    @Test
    fun testMovePriority_KingMove_IsDreizehner() {
        setupPriorityBoard()
        val king = Card(Suit.KREUZ, 13, 0, true)
        game.tableau[0].cards.add(king)
        // KÃ¶nig auf leeres Tableau: hÃ¶chste PrioritÃ¤t DREIZEHNER
        assertEquals(MovePriority.DREIZEHNER, game.movePriority(game.tableau[0], game.tableau[1]))
    }

    @Test
    fun testMovePriority_FoundationMove_IsAssStapel() {
        setupPriorityBoard()
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        assertEquals(MovePriority.ASS_STAPEL, game.movePriority(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testMovePriority_TableauMove_IsTableau() {
        setupPriorityBoard()
        val five = Card(Suit.HERZ, 5, 0, true)
        val six = Card(Suit.KREUZ, 6, 0, true)
        game.tableau[0].cards.add(six)
        game.hands[0].cards.add(five)
        assertEquals(MovePriority.TABLEAU, game.movePriority(game.hands[0], game.tableau[0]))
    }

    @Test
    fun testMovePriority_WasteMove_IsWaste() {
        setupPriorityBoard()
        val five = Card(Suit.HERZ, 5, 0, true)
        game.hands[0].cards.add(five)
        assertEquals(MovePriority.WASTE, game.movePriority(game.hands[0], game.wastes[0]))
    }

    @Test
    fun testMovePriority_KingBeatsFoundation() {
        setupPriorityBoard()
        val king = Card(Suit.KREUZ, 13, 0, true)
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.tableau[0].cards.add(king)
        game.hands[0].cards.add(ace)
        // KÃ¶nig-Zug hat Vorrang vor Ass-Stapel-Zug
        assertEquals(MovePriority.DREIZEHNER, game.movePriority(game.tableau[0], game.tableau[1]))
        assertEquals(MovePriority.ASS_STAPEL, game.movePriority(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testPrioritizedMoves_SortedByPriority() {
        setupPriorityBoard()
        val king = Card(Suit.KREUZ, 13, 0, true)
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.tableau[0].cards.add(king)
        game.hands[0].cards.add(ace)

        val moves = game.prioritizedMoves()
        val priorities = moves.map { game.movePriority(it.first, it.second)!! }

        // Aufsteigend sortiert: Dreizehner â†’ Ass-Stapel â†’ Tableau â†’ Waste
        assertEquals(priorities.sortedBy { it.order }, priorities)
        assertEquals(MovePriority.DREIZEHNER, priorities.first())
        assertEquals(MovePriority.WASTE, priorities.last())
        // Der erste Zug ist der KÃ¶nig vom Tableau
        assertSame(game.tableau[0], moves.first().first)
        // Der letzte Zug ist die Ablage auf den eigenen Waste
        assertSame(game.wastes[0], moves.last().second)
    }

    @Test
    fun testBestMove_ReturnsHighestPriorityMove() {
        setupPriorityBoard()
        val king = Card(Suit.KREUZ, 13, 0, true)
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.tableau[0].cards.add(king)
        game.hands[0].cards.add(ace)

        val best = game.bestMove()
        assertNotNull(best)
        assertSame(game.tableau[0], best!!.first)
        assertEquals(MovePriority.DREIZEHNER, game.movePriority(best.first, best.second))
    }

    @Test
    fun testBestMove_NoValidMove_ReturnsNull() {
        setupPriorityBoard()
        // Alle Karten verdeckt -> keine Quelle, kein Zug
        game.hands[0].cards.add(Card(Suit.HERZ, 5, 0, false))
        assertNull(game.bestMove())
        assertTrue(game.prioritizedMoves().isEmpty())
    }

    @Test
    fun testBestMove_DoesNotChangeState() {
        setupPriorityBoard()
        game.hands[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        val pilesBefore = game.allPiles.map { it.cards.size }
        val playerBefore = game.currentPlayer

        game.prioritizedMoves()
        game.bestMove()

        assertEquals(pilesBefore, game.allPiles.map { it.cards.size })
        assertEquals(playerBefore, game.currentPlayer)
        assertNull(game.winner)
    }

    @Test
    fun testHasHigherPriorityMove_WasteCandidateWithFoundationAvailable() {
        setupPriorityBoard()
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        // Waste-Ablage verfÃ¼gbar, aber Ass-Stapel hat Vorrang
        assertTrue(game.movePriority(game.hands[0], game.wastes[0]) == MovePriority.WASTE)
        assertTrue(game.hasHigherPriorityMove(game.hands[0], game.wastes[0]))
    }

    @Test
    fun testHasHigherPriorityMove_DreizehnerHasNoHigher() {
        setupPriorityBoard()
        val king = Card(Suit.KREUZ, 13, 0, true)
        game.tableau[0].cards.add(king)
        // HÃ¶chste PrioritÃ¤t: kein hÃ¶herer Zug mÃ¶glich
        assertFalse(game.hasHigherPriorityMove(game.tableau[0], game.tableau[1]))
    }

    @Test
    fun testHasHigherPriorityMove_FoundationCandidateWithKingAvailable() {
        setupPriorityBoard()
        val king = Card(Suit.KREUZ, 13, 0, true)
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.tableau[0].cards.add(king)
        game.hands[0].cards.add(ace)
        // Ass-Stapel-Zug verfÃ¼gbar, aber Dreizehner hat Vorrang
        assertTrue(game.hasHigherPriorityMove(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testHasHigherPriorityMove_InvalidCandidate_ReturnsFalse() {
        setupPriorityBoard()
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        // UngÃ¼ltiger Kandidat (eigene Reserve): false, kein Stopp-Grund
        assertFalse(game.hasHigherPriorityMove(game.hands[0], game.reserves[0]))
    }

    @Test
    fun testMove_PriorisierungBlockiertKeineZuege() {
        setupPriorityBoard()
        val king = Card(Suit.KREUZ, 13, 0, true)
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.tableau[0].cards.add(king)
        game.hands[0].cards.add(ace)

        // Trotz verfÃ¼gbarer hÃ¶herer PrioritÃ¤t bleibt der niedrige Zug erlaubt:
        // canMove/move dÃ¼rfen durch die Priorisierung nicht eingeschrÃ¤nkt werden
        assertTrue(game.canMove(game.hands[0], game.wastes[0]))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(1, game.wastes[0].cards.size)
    }

    // ========== TESTS FÜR hasMandatoryMove() (Issue #16) ==========

    @Test
    fun testHasMandatoryMove_KingOnQueenFoundation_ReturnsTrue() {
        setupPriorityBoard()
        val queen = Card(Suit.KREUZ, 12, 0, true)
        val king = Card(Suit.KREUZ, 13, 0, true)
        game.foundations[0].cards.add(queen)
        game.tableau[0].cards.add(king)
        // König auf Dame im Ass-Stapel bleibt ein Pflichtzug, auch nachdem die
        // hartkodierte Duplikat-Prüfung entfernt wurde (jetzt über canMove)
        assertTrue(game.hasMandatoryMove())
    }

    @Test
    fun testHasMandatoryMove_NoMovesAvailable_ReturnsFalse() {
        setupPriorityBoard()
        // Leeres Brett: keine Quelle, kein Ziel – kein Pflichtzug
        assertFalse(game.hasMandatoryMove())
    }

    // ========== TESTS FÜR SERIALISIERUNG (onSaveInstanceState) ==========

    @Test
    fun testSerializeDeserialize_RestoresExactState() {
        val json = game.serialize()
        val restored = Game()
        restored.deserialize(json)

        fun snapshot(g: Game) = g.allPiles.map { pile ->
            pile.cards.map { Triple(it.suit, it.rank, it.faceUp) }
        }
        assertEquals(snapshot(game), snapshot(restored))
        assertEquals(game.currentPlayer, restored.currentPlayer)
        assertEquals(game.winner, restored.winner)
        assertEquals(game.isDraw, restored.isDraw)
    }

    @Test
    fun testSerializeDeserialize_AfterMovesAndTapHand() {
        // Karte auf der Hand aufdecken und einen Zug machen, falls einer möglich ist
        game.tapHand(game.hands[game.currentPlayer])
        val from = game.allPiles.firstOrNull { game.isSource(it) } ?: return
        val to = game.allPiles.firstOrNull { game.canMove(from, it) } ?: return
        assertTrue(game.move(from, to))

        val json = game.serialize()
        val restored = Game()
        restored.deserialize(json)

        fun snapshot(g: Game) = g.allPiles.map { pile ->
            pile.cards.map { Triple(it.suit, it.rank, it.faceUp) }
        }
        assertEquals(snapshot(game), snapshot(restored))
        assertEquals(game.currentPlayer, restored.currentPlayer)
        assertEquals(game.isGameOver(), restored.isGameOver())
        assertEquals(0, restored.getMoveCount())
    }

    @Test
    fun testDeserialize_ClearsMoveHistory() {
        val from = game.allPiles.firstOrNull { game.isSource(it) } ?: return
        val to = game.allPiles.firstOrNull { game.canMove(from, it) } ?: return
        assertTrue(game.move(from, to))
        assertTrue(game.canUndo())

        game.deserialize(game.serialize())
        assertFalse(game.canUndo())
    }

    @Test
    fun testDeserialize_InvalidJsonThrows() {
        assertThrows(Exception::class.java) { game.deserialize("kein json") }
    }

    // ========== TESTS FÜR undo() (Rückgängig-Funktion) ==========

    @Test
    fun testUndo_NoMoves_ReturnsFalse() {
        assertFalse(game.canUndo())
        assertFalse(game.undo())
    }

    @Test
    fun testUndo_RevertsSimpleMove() {
        game.currentPlayer = 0
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        assertTrue(game.move(game.hands[0], game.foundations[0]))
        assertEquals(ace, game.foundations[0].top)
        assertEquals(1, game.getMoveCount())

        assertTrue(game.undo())
        assertEquals(ace, game.hands[0].top)
        assertEquals(0, game.foundations[0].cards.size)
        assertEquals(0, game.currentPlayer)
        assertEquals(0, game.getMoveCount())
        assertFalse(game.canUndo())
    }

    @Test
    fun testUndo_RestoresPlayerAfterTurnEnd() {
        game.currentPlayer = 0
        val card = Card(Suit.HERZ, 5, 0, true)
        game.hands[0].cards.add(card)
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(1, game.currentPlayer)

        assertTrue(game.undo())
        assertEquals(0, game.currentPlayer)
        assertEquals(card, game.hands[0].top)
        assertEquals(0, game.wastes[0].cards.size)
    }

    @Test
    fun testUndo_RestoresFaceUpOfExposedReserveCard() {
        game.currentPlayer = 0
        game.reserves[0].cards.clear()
        val hidden = Card(Suit.PIK, 10, 0, false)
        val ace = Card(Suit.PIK, 1, 0, true)
        game.reserves[0].cards.add(hidden)
        game.reserves[0].cards.add(ace)

        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        // move() deckt die freigelegte Reserve-Karte auf
        assertTrue(game.reserves[0].top!!.faceUp)

        assertTrue(game.undo())
        assertEquals(ace, game.reserves[0].top)
        // ursprünglicher Face-Up-Status der Karte darunter wiederhergestellt
        assertFalse(hidden.faceUp)
    }

    @Test
    fun testUndo_MultipleTimes_RevertsAllMoves() {
        game.currentPlayer = 0
        val aceHerz = Card(Suit.HERZ, 1, 0, true)
        val aceKaro = Card(Suit.KARO, 1, 0, true)
        game.hands[0].cards.add(aceHerz)
        game.hands[0].cards.add(aceKaro)
        assertTrue(game.move(game.hands[0], game.foundations[0]))
        assertTrue(game.move(game.hands[0], game.foundations[1]))
        assertEquals(2, game.getMoveCount())

        assertTrue(game.undo())
        assertTrue(game.undo())
        assertEquals(aceKaro, game.hands[0].top)
        assertEquals(0, game.getMoveCount())
        assertEquals(0, game.foundations[0].cards.size)
        assertEquals(0, game.foundations[1].cards.size)
    }

    @Test
    fun testUndo_TakesBackWinningMove() {
        game.currentPlayer = 0
        // Spieler 0 hat nur noch ein Ass auf der Reserve
        game.hands[0].cards.clear()
        game.wastes[0].cards.clear()
        game.reserves[0].cards.clear()
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.reserves[0].cards.add(ace)

        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        assertEquals(0, game.winner)
        // auch der spielentscheidende Zug ist rücknehmbar
        assertTrue(game.canUndo())

        assertTrue(game.undo())
        assertNull(game.winner)
        assertFalse(game.isGameOver())
        assertEquals(ace, game.reserves[0].top)
    }

    @Test
    fun testUndo_ResetsDrawState() {
        game.currentPlayer = 0
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        assertTrue(game.move(game.hands[0], game.foundations[0]))

        // simuliere eine erkannte Blockade (Unentschieden)
        game.isDraw = true
        assertTrue(game.isGameOver())

        assertTrue(game.undo())
        assertFalse(game.isDraw)
        assertFalse(game.isGameOver())
    }

    @Test
    fun testUndo_RevertsSequenceMove() {
        game.currentPlayer = 0
        // Tableau deterministic aufbauen: roter König, schwarze Dame als gültige Folge
        game.tableau[0].cards.clear()
        game.tableau[0].cards.add(Card(Suit.HERZ, 13, 0, true))
        game.tableau[0].cards.add(Card(Suit.KREUZ, 12, 0, true))
        game.tableau[1].cards.clear()

        assertTrue(game.moveSequence(game.tableau[0], 0, game.tableau[1]))
        assertEquals(2, game.tableau[1].cards.size)
        assertEquals(0, game.tableau[0].cards.size)

        assertTrue(game.undo())
        assertEquals(2, game.tableau[0].cards.size)
        assertEquals(0, game.tableau[1].cards.size)
        assertEquals(Suit.HERZ, game.tableau[0].cards[0].suit)
        assertEquals(Suit.KREUZ, game.tableau[0].cards[1].suit)
    }

    @Test
    fun testUndo_AfterCardMissingOnTarget_ReturnsFalseAndKeepsHistory() {
        game.currentPlayer = 0
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        assertTrue(game.move(game.hands[0], game.foundations[0]))

        // Ziel-Stapel wurde extern verändert: Karte ist nicht mehr oben
        game.foundations[0].cards.clear()

        assertFalse(game.undo())
        // Der Zug bleibt in der Historie, statt einen inkonsistenten Zustand zu erzeugen
        assertEquals(1, game.getMoveCount())
    }

    @Test
    fun testRestoreFrom_CopiesStateAndKeepsUndo() {
        val other = Game()
        val from = other.allPiles.firstOrNull { other.isSource(it) } ?: return
        val to = other.allPiles.firstOrNull { other.canMove(from, it) } ?: return
        fun snapshot(g: Game) = g.allPiles.map { p ->
            p.cards.map { Triple(it.suit, it.rank, it.faceUp) }
        }
        val before = snapshot(other)
        assertTrue(other.move(from, to))

        val target = Game()
        target.restoreFrom(other)

        assertEquals(other.currentPlayer, target.currentPlayer)
        assertEquals(other.getMoveCount(), target.getMoveCount())
        assertEquals(snapshot(other), snapshot(target))

        // Undo muss über die Stapel-Identität des Zielspiels funktionieren
        assertTrue(target.canUndo())
        assertTrue(target.undo())
        assertEquals(before, snapshot(target))
    }

    // ========== PARCELABLE-ROUNDTRIP: Zug-Historie über Rotation (Issue #20) ==========

    @Test
    fun testParcelableRoundtrip_PreservesEveryHistoryField() {
        // Deterministisches Brett: je einen Eintrag jeder über writeToParcel()/
        // readFromParcel() serialisierten Historien-Art erzeugen – MOVE,
        // REVEAL_HAND, WASTE_TO_HAND, Kartenfolge (cardCount > 1) und PASS –,
        // dann wie in onSaveInstanceState()/onRestoreInstanceState() über
        // Parcel schreiben und neu auslesen.
        for (pile in game.allPiles) pile.cards.clear()
        game.currentPlayer = 0

        // 1) MOVE: Reserve-Ass auf den Ass-Stapel; die Karte darunter war
        //    bereits offen (fromWasFaceUp == true, Face-Up-Restore der Reserve)
        game.reserves[0].cards.add(Card(Suit.PIK, 9, 0, true))
        game.reserves[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        assertTrue(game.move(game.reserves[0], game.foundations[0]))

        // 2) REVEAL_HAND: verdeckte Handkarte aufdecken (fromWasFaceUp == false)
        val hidden = Card(Suit.KARO, 3, 0, false)
        game.hands[0].cards.add(hidden)
        game.tapHand(game.hands[0])
        assertTrue(hidden.faceUp)

        // 3) WASTE_TO_HAND: leere Hand, Ablage mit zwei Karten wenden
        game.hands[0].cards.clear()
        game.wastes[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        game.wastes[0].cards.add(Card(Suit.KREUZ, 7, 0, true))
        game.tapHand(game.hands[0])

        // 4) Kartenfolgen-Zug: MOVE mit cardCount == 2 und insertIndex == 0
        game.tableau[0].cards.add(Card(Suit.HERZ, 13, 0, true))
        game.tableau[0].cards.add(Card(Suit.KREUZ, 12, 0, true))
        assertTrue(game.moveSequence(game.tableau[0], 0, game.tableau[1]))

        // 5) PASS: Spieler 1 mit leerer Hand und leerer Ablage gibt ab
        game.currentPlayer = 1
        game.tapHand(game.hands[1])

        assertEquals(
            listOf(MoveKind.MOVE, MoveKind.REVEAL_HAND, MoveKind.WASTE_TO_HAND, MoveKind.MOVE, MoveKind.PASS),
            game.moveHistory.map { it.kind }
        )
        val original = game.moveHistory.map { it.copy() }
        fun board(g: Game) = g.allPiles.map { pile ->
            pile.cards.map { listOf(it.suit, it.rank, it.owner, it.faceUp) }
        }

        // Parcel-Roundtrip wie in MainActivity.onSaveInstanceState()/
        // onRestoreInstanceState(): writeToParcel() -> CREATOR.createFromParcel().
        // (Die Parcel-Mechanik steckt im Java-Helper, weil der mockable
        // android.jar auf der JVM keine funktionsfähigen Parcel-Stubs liefert.)
        val restored = ParcelTestHelper.roundtrip(game)

        // Spielzustand insgesamt überlebt den Roundtrip
        assertEquals(game.currentPlayer, restored.currentPlayer)
        assertEquals(game.winner, restored.winner)
        assertEquals(game.isDraw, restored.isDraw)
        assertEquals(game.stoppClaimableFor, restored.stoppClaimableFor)
        assertEquals(game.stoppHint, restored.stoppHint)
        assertEquals(game.startedAtMs, restored.startedAtMs)
        assertEquals(game.endedAtMs, restored.endedAtMs)
        assertEquals(game.getMoveCount(), restored.getMoveCount())
        assertEquals(board(game), board(restored))

        // JEDES Historien-Feld muss am selben Platz wieder ankommen
        // (Issue #20: verschobene Felder ließen undo() den falschen Spieler
        // setzen, mit falschen Indizes crashen und PASS-Einträge droppen)
        assertEquals(original.size, restored.moveHistory.size)
        original.zip(restored.moveHistory).forEachIndexed { i, (o, r) ->
            assertEquals("from[$i]", game.allPiles.indexOf(o.from), restored.allPiles.indexOf(r.from))
            assertEquals("to[$i]", game.allPiles.indexOf(o.to), restored.allPiles.indexOf(r.to))
            assertEquals("kind[$i]", o.kind, r.kind)
            assertEquals("card[$i] suit", o.card?.suit, r.card?.suit)
            assertEquals("card[$i] rank", o.card?.rank, r.card?.rank)
            assertEquals("card[$i] owner", o.card?.owner, r.card?.owner)
            assertEquals("card[$i] faceUp", o.card?.faceUp, r.card?.faceUp)
            assertEquals("previousFromSize[$i]", o.previousFromSize, r.previousFromSize)
            assertEquals("previousToSize[$i]", o.previousToSize, r.previousToSize)
            assertEquals("fromWasFaceUp[$i]", o.fromWasFaceUp, r.fromWasFaceUp)
            assertEquals("previousCurrentPlayer[$i]", o.previousCurrentPlayer, r.previousCurrentPlayer)
            assertEquals("wasEndsTurn[$i]", o.wasEndsTurn, r.wasEndsTurn)
            assertEquals("cardCount[$i]", o.cardCount, r.cardCount)
            assertEquals("insertIndex[$i]", o.insertIndex, r.insertIndex)
            assertEquals("previousStoppClaimableFor[$i]", o.previousStoppClaimableFor, r.previousStoppClaimableFor)
            assertEquals("previousStoppHint[$i]", o.previousStoppHint, r.previousStoppHint)
        }
    }

    // ========== PARCELABLE-ROUNDTRIP: Hausregeln (Issue #24) ==========

    @Test
    fun testParcelableRoundtrip_PreservesRules() {
        // Rotation/Prozess-Tod während einer (Multiplayer-)Partie: Das
        // wiederhergestellte Spiel muss mit denselben Hausregeln
        // weiter validieren wie vorher.
        game.rules = GameRules(
            stoppRuleEnabled = false,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false,
            autoRevealReserveTop = false
        )
        val restored = ParcelTestHelper.roundtrip(game)
        assertEquals(game.rules, restored.rules)
    }

    @Test
    fun testRestoreFrom_CopiesRules() {
        // onRestoreInstanceState() übernimmt den Parcel-Stand per
        // restoreFrom(): Die Hausregeln müssen dabei mit übernommen werden,
        // sonst gingen sie nach dem Roundtrip verloren.
        val other = Game()
        other.rules = GameRules(
            stoppRuleEnabled = false,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false
        )
        val target = Game()
        target.rules = GameRules(stoppRuleEnabled = false, sequenceMovesEnabled = false)
        target.restoreFrom(other)
        assertEquals(other.rules, target.rules)
    }

    // ========== TESTS FÜR undo() IM EINZELSPIELER-MODUS (Issue #48) ==========

    /**
     * Spielfeld für die Issue-#48-Tests: geleerte Stapel, Spieler 0 am Zug.
     * Die verdeckten Reserve-Karten verhindern, dass checkWinner() nach dem
     * Leeren von Hand und Waste vorzeitig einen Sieger bestimmt (wie
     * wasteRuleBoard()).
     */
    private fun vsAiUndoBoard() {
        game.allPiles.forEach { it.cards.clear() }
        game.winner = null
        game.isDraw = false
        game.currentPlayer = 0
        game.reserves[0].cards.add(Card(Suit.PIK, 7, 0, false))
        game.reserves[1].cards.add(Card(Suit.KARO, 7, 1, false))
    }

    @Test
    fun testUndo_VsAi_OwnMoveStillUndoable() {
        vsAiUndoBoard()
        game.vsAi = true
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        assertTrue(game.move(game.hands[0], game.foundations[0]))

        // Eigener Zug im eigenen Zug: Undo bleibt erlaubt
        assertTrue(game.canUndo())
        assertTrue(game.undo())
        assertEquals(ace, game.hands[0].top)
        assertEquals(0, game.currentPlayer)
    }

    @Test
    fun testUndo_VsAi_AfterAiTurnEnd_NotUndoable() {
        vsAiUndoBoard()
        game.vsAi = true
        // Mensch: Handkarte auf die eigene Ablage -> Zugende, KI am Zug
        game.hands[0].cards.add(Card(Suit.PIK, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(1, game.currentPlayer)
        // Noch gehört der oberste Eintrag dem Menschen
        assertTrue(game.canUndo())
        // KI: Zugende-Ablage -> wieder Spieler 0 am Zug
        game.hands[1].cards.add(Card(Suit.HERZ, 8, 1, true))
        assertTrue(game.move(game.hands[1], game.wastes[1]))
        assertEquals(0, game.currentPlayer)

        // Issue #48: Der oberste Historien-Eintrag gehört der KI – Undo darf
        // nicht verfügbar sein (kein Re-Roll / Manipulation des KI-Zugs).
        assertFalse(game.canUndo())
        assertFalse(game.undo())
        // Zustand bleibt unverändert: Zugende-Ablage der KI liegt weiterhin dort
        assertEquals(0, game.currentPlayer)
        assertEquals(1, game.wastes[1].cards.size)
    }

    @Test
    fun testUndo_VsAi_DuringAiMidTurnMove_NotUndoable() {
        vsAiUndoBoard()
        game.vsAi = true
        game.hands[0].cards.add(Card(Suit.PIK, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        // KI-Mittelzug (kein Zugende): Ass auf den leeren Foundation-Stapel
        game.hands[1].cards.add(Card(Suit.KARO, 1, 1, true))
        assertTrue(game.move(game.hands[1], game.foundations[0]))
        assertEquals(1, game.currentPlayer)

        assertFalse(game.canUndo())
        assertFalse(game.undo())
        assertEquals(1, game.currentPlayer)
        assertEquals(1, game.foundations[0].cards.size)
    }

    @Test
    fun testUndo_HotSeat_AfterOpponentTurnStillUndoable() {
        vsAiUndoBoard()
        // Hot-Seat (keine KI): Jeder Eintrag darf weiterhin zurückgenommen werden
        game.hands[0].cards.add(Card(Suit.PIK, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        game.hands[1].cards.add(Card(Suit.HERZ, 8, 1, true))
        assertTrue(game.move(game.hands[1], game.wastes[1]))
        assertEquals(0, game.currentPlayer)

        assertTrue(game.canUndo())
        assertTrue(game.undo())
        // Zurück im Zug von Spieler 1, dessen Zugende-Ablage ist widerrufen
        assertEquals(1, game.currentPlayer)
        assertEquals(0, game.wastes[1].cards.size)
    }

    // ========== TESTS FÜR undo() NACH tapHand() (Issue #14) ==========

    @Test
    fun testUndo_AfterWasteFlip_RevertsFlip() {
        game.currentPlayer = 0
        game.hands[0].cards.clear()
        val bottom = Card(Suit.HERZ, 5, 0, true)
        val top = Card(Suit.KREUZ, 7, 0, true)
        game.wastes[0].cards.add(bottom)
        game.wastes[0].cards.add(top)

        game.tapHand(game.hands[0])
        assertEquals(2, game.hands[0].cards.size)
        assertEquals(0, game.wastes[0].cards.size)
        assertTrue(game.canUndo())

        assertTrue(game.undo())
        // Urzustand wiederhergestellt: Karten in ursprünglicher Reihenfolge,
        // wieder offen auf dem Waste, Spieler unverändert am Zug
        assertEquals(0, game.hands[0].cards.size)
        assertEquals(2, game.wastes[0].cards.size)
        assertEquals(bottom, game.wastes[0].cards[0])
        assertEquals(top, game.wastes[0].cards[1])
        assertTrue(bottom.faceUp)
        assertTrue(top.faceUp)
        assertEquals(0, game.currentPlayer)
        assertFalse(game.canUndo())
    }

    @Test
    fun testUndo_AfterWasteFlip_ThenRevertsEarlierMove() {
        game.currentPlayer = 0
        game.hands[0].cards.clear()
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        assertTrue(game.move(game.hands[0], game.foundations[0]))
        val wasteCard = Card(Suit.KREUZ, 7, 0, true)
        game.wastes[0].cards.add(wasteCard)

        // Waste-Umdrehen: frueher schlug undo() hier stumm fehl, weil die
        // Karte des letzten Zugs nicht mehr auf dem Waste lag
        game.tapHand(game.hands[0])
        assertTrue(game.canUndo())

        // Erst das Umdrehen zuruecknehmen ...
        assertTrue(game.undo())
        assertEquals(wasteCard, game.wastes[0].top)
        assertTrue(wasteCard.faceUp)
        assertEquals(0, game.hands[0].cards.size)
        // ... dann den aelteren Zug
        assertTrue(game.undo())
        assertEquals(ace, game.hands[0].top)
        assertEquals(0, game.foundations[0].cards.size)
        assertFalse(game.canUndo())
    }

    @Test
    fun testUndo_AfterPass_ReturnsTurnToPlayer() {
        game.currentPlayer = 0
        game.hands[0].cards.clear()
        game.wastes[0].cards.clear()

        game.tapHand(game.hands[0])
        // Passen: Zug abgegeben
        assertEquals(1, game.currentPlayer)
        assertTrue(game.canUndo())

        assertTrue(game.undo())
        assertEquals(0, game.currentPlayer)
        assertNull(game.stoppClaimableFor)
        assertFalse(game.stoppHint)
        assertFalse(game.canUndo())
    }

    @Test
    fun testUndo_AfterPass_KeepsStoppClaim() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        // Spieler 0 beendet den Zug, obwohl ein Pflichtzug (Ass auf leeren
        // Ass-Stapel) moeglich waere: Stopp-Anspruch gegen Spieler 0
        game.reserves[0].cards.add(Card(Suit.PIK, 1, 0, true))
        val king = Card(Suit.HERZ, 13, 0, true)
        game.hands[0].cards.add(king)
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(0, game.stoppClaimableFor)

        // Spieler 1 passt (leere Hand, leerer Waste)
        assertEquals(1, game.currentPlayer)
        game.tapHand(game.hands[1])
        assertEquals(0, game.currentPlayer)

        // undo() des Passens muss den Stopp-Anspruch wiederherstellen
        assertTrue(game.undo())
        assertEquals(1, game.currentPlayer)
        assertEquals(0, game.stoppClaimableFor)
    }

    @Test
    fun testUndo_AfterReveal_CoversHandCardAgain() {
        game.currentPlayer = 0
        game.hands[0].cards.clear()
        val hidden = Card(Suit.HERZ, 9, 0, false)
        game.hands[0].cards.add(hidden)

        game.tapHand(game.hands[0])
        assertTrue(game.hands[0].top!!.faceUp)
        assertTrue(game.canUndo())

        assertTrue(game.undo())
        // Aufgedeckte Karte ist wieder verdeckt, kein halber Zustand
        assertFalse(hidden.faceUp)
        assertEquals(hidden, game.hands[0].top)
        assertEquals(0, game.currentPlayer)
        assertFalse(game.canUndo())
    }

    @Test
    fun testUndo_AfterReveal_ThenRevertsEarlierMove() {
        game.currentPlayer = 0
        game.hands[0].cards.clear()
        val ace = Card(Suit.HERZ, 1, 0, true)
        val hidden = Card(Suit.KARO, 3, 0, false)
        game.hands[0].cards.add(hidden)
        game.hands[0].cards.add(ace)
        assertTrue(game.move(game.hands[0], game.foundations[0]))

        // Handkarte aufdecken und zuruecknehmen: frueher blieb die Karte
        // offen, obwohl der aeltere Zug rueckgaengig gemacht wurde
        game.tapHand(game.hands[0])
        assertTrue(hidden.faceUp)

        assertTrue(game.undo())
        assertFalse(hidden.faceUp)
        // Der aeltere Zug ist noch in der Historie
        assertTrue(game.canUndo())
        assertTrue(game.undo())
        assertEquals(ace, game.hands[0].top)
        assertEquals(0, game.foundations[0].cards.size)
        assertFalse(game.canUndo())
    }

    // ========== TESTS FÜR undoToLastHumanMove() (Undo trotz KI-Züge) ==========

    @Test
    fun testUndoToLastHumanMove_CanUndoWhenAiMoveOnTop() {
        vsAiUndoBoard()
        game.vsAi = true
        // Mensch: Handkarte auf Ablage -> Zugende
        game.hands[0].cards.add(Card(Suit.PIK, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(1, game.currentPlayer)
        // KI: Zugende-Ablage -> wieder Spieler 0
        game.hands[1].cards.add(Card(Suit.HERZ, 8, 1, true))
        assertTrue(game.move(game.hands[1], game.wastes[1]))
        assertEquals(0, game.currentPlayer)

        // Altes canUndo(): false (KI-Eintrag oben)
        assertFalse(game.canUndo())
        // Neues canUndoToLastHumanMove(): true (menschlicher Eintrag vorhanden)
        assertTrue(game.canUndoToLastHumanMove())
    }

    @Test
    fun testUndoToLastHumanMove_UndoesHumanAndAiMoves() {
        vsAiUndoBoard()
        game.vsAi = true
        val humanCard = Card(Suit.PIK, 9, 0, true)
        val aiCard = Card(Suit.HERZ, 8, 1, true)
        // Mensch: Hand -> Ablage (Zugende)
        game.hands[0].cards.add(humanCard)
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(1, game.currentPlayer)
        // KI: Hand -> Ablage (Zugende)
        game.hands[1].cards.add(aiCard)
        assertTrue(game.move(game.hands[1], game.wastes[1]))
        assertEquals(0, game.currentPlayer)

        // Undo muss BEIDE Züge zurücknehmen
        assertTrue(game.undoToLastHumanMove())
        assertEquals(humanCard, game.hands[0].top)
        assertEquals(aiCard, game.hands[1].top)
        assertEquals(0, game.wastes[0].cards.size)
        assertEquals(0, game.wastes[1].cards.size)
        assertEquals(0, game.currentPlayer)
        // Historie ist leer
        assertFalse(game.canUndoToLastHumanMove())
    }

    @Test
    fun testUndoToLastHumanMove_MultipleAiMovesBetween() {
        vsAiUndoBoard()
        game.vsAi = true
        val humanCard = Card(Suit.PIK, 9, 0, true)
        // Mensch: Hand -> Tableau (kein Zugende)
        game.hands[0].cards.add(humanCard)
        assertTrue(game.move(game.hands[0], game.tableau[0]))
        assertEquals(0, game.currentPlayer)
        // Mensch: noch eine Karte -> Ablage (Zugende)
        game.hands[0].cards.add(Card(Suit.KARO, 5, 0, true))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(1, game.currentPlayer)
        // KI: zwei Züge (Mittelzug + Zugende)
        game.hands[1].cards.add(Card(Suit.HERZ, 8, 1, true))
        assertTrue(game.move(game.hands[1], game.tableau[1]))
        assertEquals(1, game.currentPlayer) // Mittelzug, KI bleibt am Zug
        game.hands[1].cards.add(Card(Suit.KREUZ, 3, 1, true))
        assertTrue(game.move(game.hands[1], game.wastes[1]))
        assertEquals(0, game.currentPlayer)

        // Undo muss ALLE drei KI/human-Züge seit dem letzten menschlichen
        //Zugende zurücknehmen: KI-Zugende, KI-Mittelzug, menschliches Zugende.
        // Der menschliche Tableau-Zug bleibt bestehen (war vor dem Zugende).
        assertTrue(game.undoToLastHumanMove())
        assertEquals(humanCard, game.tableau[0].top) // Erster menschlicher Zug bleibt
        assertEquals(0, game.wastes[0].cards.size)    // Menschliches Zugende zurück
        assertEquals(0, game.wastes[1].cards.size)    // KI-Zugende zurück
        assertEquals(0, game.tableau[1].cards.size)   // KI-Mittelzug zurück
    }

    @Test
    fun testUndoToLastHumanMove_NoHumanMoves_ReturnsFalse() {
        vsAiUndoBoard()
        game.vsAi = true
        // Nur KI-Züge, kein menschlicher Eintrag
        game.hands[1].cards.add(Card(Suit.HERZ, 8, 1, true))
        game.currentPlayer = 1
        assertTrue(game.move(game.hands[1], game.wastes[1]))

        assertFalse(game.canUndoToLastHumanMove())
        assertFalse(game.undoToLastHumanMove())
    }

    @Test
    fun testUndoToLastHumanMove_NotVsAi_DelegatesToUndo() {
        vsAiUndoBoard()
        game.vsAi = false // Hot-Seat-Modus
        game.hands[0].cards.add(Card(Suit.PIK, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.wastes[0]))

        // Im Hot-Seat-Modus verhält sich undoToLastHumanMove wie undo()
        assertTrue(game.undoToLastHumanMove())
        assertEquals(0, game.wastes[0].cards.size)
    }

    // ========== STOPP/KLOPFEN: Anspruch direkt nach dem Ablegen (nicht erst beim Zugwechsel) ==========

    @Test
    fun testMove_StoppClaimImmediatelyAfterNonTurnEndingMove() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        // Reserve-Ass: Pflichtzug Stapel -> Ass-Stapel möglich
        game.reserves[0].cards.add(Card(Suit.PIK, 1, 0, true))
        game.hands[0].cards.add(Card(Suit.HERZ, 9, 0, true))
        // Hand -> leeres Tableau: kein Zugende, Spieler 0 bleibt am Zug
        assertTrue(game.move(game.hands[0], game.tableau[0]))
        assertEquals(0, game.currentPlayer)
        // Anspruch entsteht sofort nach dem Ablegen
        assertEquals(0, game.stoppClaimableFor)
    }

    @Test
    fun testMove_TableauToFoundation_IsNoStoppReason() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        game.reserves[0].cards.add(Card(Suit.PIK, 1, 0, true)) // weiterer Pflichtzug möglich
        game.tableau[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        assertTrue(game.move(game.tableau[0], game.foundations[0]))
        // Tableau -> Ass-Stapel ist der Pflichtzug selbst: kein Anspruch
        assertNull(game.stoppClaimableFor)
    }

    @Test
    fun testMove_ReserveToFoundation_WithTableauOption_Claim() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        // verdeckte Karte darunter, damit die Reserve nach dem Zug nicht leer ist (sonst: Spiel gewonnen)
        game.reserves[0].cards.add(Card(Suit.KREUZ, 7, 0, false))
        game.reserves[0].cards.add(Card(Suit.PIK, 1, 0, true))
        game.tableau[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        // Stapel -> Ass-Stapel, obwohl auch Tableau -> Ass-Stapel möglich: Anspruch
        assertEquals(0, game.stoppClaimableFor)
    }

    @Test
    fun testMove_OtherMove_WithTableauFoundationOption_Claim() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        game.reserves[0].cards.add(Card(Suit.KREUZ, 7, 0, true)) // Reserve nicht leer (kein Soforstsieg)
        game.tableau[0].cards.add(Card(Suit.HERZ, 1, 0, true)) // Tableau-Ass
        game.hands[0].cards.add(Card(Suit.PIK, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.tableau[1]))
        // Anderer Zug, danach Tableau -> Ass-Stapel möglich: Anspruch
        assertEquals(0, game.stoppClaimableFor)
    }

    @Test
    fun testMove_NoFoundationOption_NoClaim() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        game.reserves[0].cards.add(Card(Suit.PIK, 5, 0, true))
        game.hands[0].cards.add(Card(Suit.HERZ, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.tableau[0]))
        assertNull(game.stoppClaimableFor)
    }

    @Test
    fun testClaimStopp_AfterNonTurnEndingMove_UndoesLastMoveAndGivesTurnToCaller() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        game.reserves[0].cards.add(Card(Suit.PIK, 1, 0, true))
        val nine = Card(Suit.HERZ, 9, 0, true)
        game.hands[0].cards.add(nine)
        assertTrue(game.move(game.hands[0], game.tableau[0])) // kein Zugende
        assertEquals(0, game.stoppClaimableFor)
        // Spieler 1 klopft: Zug von Spieler 0 wird rückgängig, Spieler 1 ist am Zug
        assertTrue(game.claimStopp(1))
        assertEquals(1, game.currentPlayer)
        assertNull(game.stoppClaimableFor)
        assertTrue(game.stoppHint)
        assertEquals(nine, game.hands[0].top)
        assertEquals(0, game.tableau[0].cards.size)
    }

    @Test
    fun testClaimStopp_ByOffenderHimself_Rejected() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        game.reserves[0].cards.add(Card(Suit.PIK, 1, 0, true))
        game.hands[0].cards.add(Card(Suit.HERZ, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.tableau[0]))
        assertEquals(0, game.stoppClaimableFor)
        assertFalse(game.claimStopp(0))
        assertEquals(0, game.stoppClaimableFor)
    }

    @Test
    fun testUndo_OfMove_RestoresPreviousStoppClaim() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        game.reserves[0].cards.add(Card(Suit.PIK, 1, 0, true))
        game.hands[0].cards.add(Card(Suit.HERZ, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.tableau[0]))
        assertEquals(0, game.stoppClaimableFor)
        // undo() stellt den Stopp-Stand vor dem Zug wieder her (hier: null)
        assertTrue(game.undo())
        assertNull(game.stoppClaimableFor)
        assertEquals(9, game.hands[0].top?.rank)
    }

    // ========== STOPP/KLOPFEN: Pflichtzug auf GEGNERISCHER Karte (Issue #51) ==========
    // Das Tableau ist gemeinsam: Auch eine gegnerische Karte auf einer Tableau-
    // Spitze ist für den Spieler am Zug eine legale Quelle (isSource() prüft
    // für TABLEAU nur die Offenheit, KEINEN Owner-Check) – ein Zug damit auf
    // den Ass-Stapel ist immer Pflicht (P1).

    @Test
    fun testMove_OpponentTableauFoundationOption_ClaimAndStopp() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        game.reserves[0].cards.add(Card(Suit.KREUZ, 7, 0, true)) // Reserve nicht leer (kein Sofortsieg)
        // Gegnerisches Ass (Owner 1) auf Tableau-Spitze: P1 für Spieler 0
        game.tableau[0].cards.add(Card(Suit.HERZ, 1, 1, true))
        game.hands[0].cards.add(Card(Suit.PIK, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.tableau[1])) // anderer Zug, kein Zugende
        // Gegnerische Tableau-Karte als P1 begründet den Stopp-Anspruch
        assertEquals(0, game.stoppClaimableFor)
        assertEquals(PileType.TABLEAU, game.stoppClaimableMove?.first?.type)
        assertEquals(1, game.stoppClaimableMove?.second?.owner)
        // Spieler 1 klopft erfolgreich: Zug wird rückgängig gemacht
        assertTrue(game.claimStopp(1))
        assertEquals(1, game.currentPlayer)
        assertNull(game.stoppClaimableFor)
        assertTrue(game.stoppHint)
        assertEquals(9, game.hands[0].top?.rank)
        assertEquals(0, game.tableau[1].cards.size)
    }

    @Test
    fun testMove_OpponentCardOnOwnReserveTop_IsP2Claim() {
        game.currentPlayer = 0
        for (pile in game.allPiles) pile.cards.clear()
        // Gegnerisches Ass (Owner 1) oben auf dem EIGENEN 13er-Stapel (per
        // Streit dorthin gelegt): P2-Pflichtzug für Spieler 0
        game.reserves[0].cards.add(Card(Suit.KREUZ, 7, 0, false))
        game.reserves[0].cards.add(Card(Suit.PIK, 1, 1, true))
        game.hands[0].cards.add(Card(Suit.HERZ, 9, 0, true))
        assertTrue(game.move(game.hands[0], game.tableau[0])) // anderer Zug, kein Zugende
        assertEquals(0, game.stoppClaimableFor)
        assertEquals(PileType.RESERVE, game.stoppClaimableMove?.first?.type)
        assertEquals(1, game.stoppClaimableMove?.second?.owner)
        assertTrue(game.claimStopp(1))
        assertEquals(9, game.hands[0].top?.rank)
    }

    @Test
    fun testMove_AiOverlooksMandatoryMoveOnHumanCard_ClaimAllowedForHuman() {
        game.currentPlayer = 1 // Spieler 1 (KI) ist am Zug
        for (pile in game.allPiles) pile.cards.clear()
        game.reserves[1].cards.add(Card(Suit.KREUZ, 7, 1, true)) // Reserve nicht leer (kein Sofortsieg)
        // Menschliches Ass (Owner 0) auf Tableau-Spitze: P1 für Spieler 1
        game.tableau[0].cards.add(Card(Suit.HERZ, 1, 0, true))
        game.hands[1].cards.add(Card(Suit.PIK, 9, 1, true))
        assertTrue(game.move(game.hands[1], game.tableau[1])) // KI übersieht den Pflichtzug
        assertEquals(1, game.stoppClaimableFor)
        // Spiegelfall: Der Mensch darf klopfen (Klopfen-Pille aktiv)
        assertTrue(game.stoppClaimAllowedFor(0))
        assertFalse(game.stoppClaimAllowedFor(1))
        assertTrue(game.claimStopp(0))
        assertEquals(0, game.currentPlayer)
        assertNull(game.stoppClaimableFor)
        assertTrue(game.stoppHint)
        assertEquals(9, game.hands[1].top?.rank)
    }

    // ========== Online-Modus: KI-Flags zurücksetzen (Bug „Host spielt gegen den Computer“) ==========

    @Test
    fun testClearAiModes_ResetsBothFlags() {
        game.vsAi = true
        game.aiVsAi = true
        game.clearAiModes()
        assertFalse(game.vsAi)
        assertFalse(game.aiVsAi)
    }

    @Test
    fun testClearAiModes_SurvivesNewGame() {
        // Regression: Der Online-Host startet die Partie mit newGame() –
        // ein vorheriges vsAi=true darf danach nicht mehr gelten, sonst
        // zieht die lokale KI für Spieler 1 (isAiTurn) und sperrt die
        // eigene Eingabe (inputAllowed).
        game.vsAi = true
        game.clearAiModes()
        game.newGame(42L)
        assertFalse(game.vsAi)
        assertFalse(game.aiVsAi)
    }

    @Test
    fun testClearAiModes_AfterDeserializeOfVsAiState() {
        // Regression: Der Gast übernimmt den serialisierten Zustand des
        // Hosts inkl. vsAi – online muss das Flag danach false sein.
        val hostGame = Game()
        hostGame.vsAi = true
        hostGame.newGame(7L)
        val json = hostGame.serialize()
        game.deserialize(json, strict = true)
        assertTrue(game.vsAi) // Flag kommt aus dem Json
        game.clearAiModes()
        assertFalse(game.vsAi)
        assertFalse(game.aiVsAi)
    }
}
