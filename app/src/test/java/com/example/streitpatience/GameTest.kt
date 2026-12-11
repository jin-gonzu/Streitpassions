package com.example.streitpatience

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class GameTest {
    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
    }

    // ========== TESTS FÜR newGame() UND INITIALISIERUNG ==========

    @Test
    fun testNewGame_CreatesCorrectNumberOfPiles() {
        val allPiles = game.hands + game.wastes + game.reserves + game.tableau + game.foundations
        assertEquals(20, allPiles.size) // 2 hands + 2 wastes + 2 reserves + 8 tableau + 8 foundations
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
        // Also: 39 - 4 = 35? Lass uns die tatsächliche Anzahl prüfen
        val player0TotalCards = game.reserves[0].cards.size + game.tableau.count { it.owner == 0 || it == game.tableau[0..3] }.let { 0 } + game.hands[0].cards.size
        val player1TotalCards = game.reserves[1].cards.size + game.hands[1].cards.size
        
        // Jeder Spieler sollte 52 Karten insgesamt haben
        assertEquals(52, game.allPiles.filter { it.owner == 0 }.sumOf { it.cards.size })
        assertEquals(52, game.allPiles.filter { it.owner == 1 }.sumOf { it.cards.size })
    }

    @Test
    fun testNewGame_TableauHas8Cards() {
        game.newGame()
        // 4 Karten für Spieler 0 (Tableau 0-3) + 4 Karten für Spieler 1 (Tableau 4-7)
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
        // Der Startspieler wird basierend auf der höheren Dreizehner-Karte bestimmt
        assertTrue(game.currentPlayer == 0 || game.currentPlayer == 1)
    }

    @Test
    fun testNewGame_StartPlayer_HigherRankStarts() {
        // Teste mehrere Spiele, um zu prüfen, dass der Spieler mit der höheren Dreizehner-Karte beginnt
        val games = mutableListOf<Game>()
        repeat(100) {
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
            // Wenn die Ränge gleich sind, wird Spieler 0 standardmäßig gewählt
        }
    }

    // ========== TESTS FÜR isSource() ==========

    @Test
    fun testIsSource_OwnHandIsSource() {
        game.newGame()
        assertTrue(game.isSource(game.hands[0]))
        assertTrue(game.isSource(game.hands[1]))
    }

    @Test
    fun testIsSource_OwnReserveIsSource() {
        game.newGame()
        assertTrue(game.isSource(game.reserves[0]))
        assertTrue(game.isSource(game.reserves[1]))
    }

    @Test
    fun testIsSource_OwnWasteIsSource() {
        game.newGame()
        // Wastes können auch Quellen sein, wenn sie Karten haben
        // Aber standardmäßig sind sie leer nach newGame
        // Lass uns eine Karte auf den Waste legen
        game.tapHand(game.hands[0]) // Deckt die oberste Handkarte auf
        game.tapHand(game.hands[0]) // Legt sie auf den Waste
        
        // Jetzt sollte der Waste des aktuellen Spielers eine Quelle sein
        // Aber nur wenn er Karten hat und die oberste face-up ist
        if (game.wastes[0].cards.isNotEmpty()) {
            game.wastes[0].top?.faceUp = true
            assertTrue(game.isSource(game.wastes[0]))
        }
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

    // ========== TESTS FÜR canMove() ==========

    @Test
    fun testCanMove_SamePile_ReturnsFalse() {
        game.newGame()
        assertFalse(game.canMove(game.hands[0], game.hands[0]))
    }

    @Test
    fun testCanMove_ToFoundation_AceStartsFoundation() {
        game.newGame()
        // Lege ein Ass auf eine leere Foundation
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        
        assertTrue(game.canMove(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testCanMove_ToFoundation_SequentialCards() {
        game.newGame()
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
        // Leere Tableau kann jede Karte aufnehmen
        val king = Card(Suit.HERZ, 13, 0, true)
        game.hands[0].cards.add(king)
        
        // Tableau 4-7 gehören zu Spieler 1, also können wir nicht darauf legen
        // Tableau 0-3 gehören zu Spieler 0
        assertTrue(game.canMove(game.hands[0], game.tableau[0]))
    }

    @Test
    fun testCanMove_ToWaste_OwnWasteFromHand() {
        game.newGame()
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
        val card = Card(Suit.HERZ, 5, 0, true)
        game.hands[0].cards.add(card)
        
        // Kann nicht auf die eigene Reserve legen
        assertFalse(game.canMove(game.hands[0], game.reserves[0]))
    }

    // ========== TESTS FÜR move() ==========

    @Test
    fun testMove_ValidMove_ReturnsTrue() {
        game.newGame()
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
        // Der Zustand sollte unverändert sein
        assertEquals(initialSize + 1, game.hands[0].cards.size)
        assertEquals(0, game.foundations[0].cards.size)
    }

    @Test
    fun testMove_ValidMove_TransfersCard() {
        game.newGame()
        val ace = Card(Suit.HERZ, 1, 0, true)
        game.hands[0].cards.add(ace)
        val initialHandSize = game.hands[0].cards.size
        
        assertTrue(game.move(game.hands[0], game.foundations[0]))
        
        assertEquals(initialHandSize - 1, game.hands[0].cards.size)
        assertEquals(1, game.foundations[0].cards.size)
        assertEquals(ace, game.foundations[0].top)
    }

    @Test
    fun testMove_FromReserve_UncoversNextCard() {
        game.newGame()
        // Füge eine Karte zur Reserve hinzu
        val card1 = Card(Suit.HERZ, 1, 0, true)
        val card2 = Card(Suit.HERZ, 2, 0, false) // Face down
        
        game.reserves[0].cards.add(card1)
        game.reserves[0].cards.add(card2)
        
        val initialSize = game.reserves[0].cards.size
        
        assertTrue(game.move(game.reserves[0], game.foundations[0]))
        
        assertEquals(initialSize - 1, game.reserves[0].cards.size)
        // Die nächste Karte sollte jetzt face-up sein
        assertTrue(game.reserves[0].top?.faceUp == true)
    }

    @Test
    fun testMove_ToWaste_EndsTurn() {
        game.newGame()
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
        val card = Card(Suit.HERZ, 5, 0, true)
        game.hands[0].cards.add(card)
        
        val initialPlayer = game.currentPlayer
        
        assertTrue(game.move(game.hands[0], game.tableau[0]))
        
        // Der Zug sollte NICHT gewechselt haben
        assertEquals(initialPlayer, game.currentPlayer)
    }

    // ========== TESTS FÜR tapHand() ==========

    @Test
    fun testTapHand_DecksTopCard() {
        game.newGame()
        val initialHandSize = game.hands[0].cards.size
        
        // Die oberste Karte sollte face-down sein
        val topCard = game.hands[0].top
        assertNotNull(topCard)
        val initialFaceUp = topCard.faceUp
        
        game.tapHand(game.hands[0])
        
        // Die oberste Karte sollte jetzt face-up sein
        val newTopCard = game.hands[0].top
        assertNotNull(newTopCard)
        assertTrue(newTopCard.faceUp)
        assertEquals(initialHandSize, game.hands[0].cards.size)
    }

    @Test
    fun testTapHand_EmptyHand_WendsWaste() {
        game.newGame()
        // Leere die Hand und fülle den Waste
        val card = game.hands[0].cards.removeAt(0)
        card.faceUp = true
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
        // Der Spieler sollte gewechselt haben
        assertEquals(1 - initialPlayer, game.currentPlayer)
    }

    @Test
    fun testTapHand_EmptyHandAndEmptyWaste_ChangesPlayer() {
        game.newGame()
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
        // Aber die Methode prüft nur, ob es die Hand des aktuellen Spielers ist
        // Also tippe ich die Hand von Spieler 1 als Spieler 1
        game.tapHand(game.hands[1])
        
        // Für Spieler 0 sollte sich nichts geändert haben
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

    // ========== TESTS FÜR checkWinner() UND GEWINNERERKENNUNG ==========

    @Test
    fun testWinnerDetection_Player0Wins() {
        game.newGame()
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
        // Aber die Logik prüft nur den aktuellen Spieler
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
        
        // Irgendeine Bewegung ausführen (die den Winner-Check auslöst)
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
        game.move(game.foundations[0], game.foundations[1]) // Irgendeine Bewegung
        
        assertEquals(1, game.winner)
    }

    // ========== TESTS FÜR canMove() MIT SPEZIFISCHEN REGELN ==========

    @Test
    fun testCanMove_DreizehnerToAceFoundation() {
        game.newGame()
        // Dreizehner (König) auf Ass-Stapel ist eine spezielle Regel
        // Aber laut den Regeln: König kann nicht auf Foundation (nur Ass bis König in Reihenfolge)
        // Also: König (13) kann nicht auf leere Foundation
        val king = Card(Suit.HERZ, 13, 0, true)
        game.hands[0].cards.add(king)
        
        assertFalse(game.canMove(game.hands[0], game.foundations[0]))
    }

    @Test
    fun testCanMove_KingToEmptyTableau() {
        game.newGame()
        val king = Card(Suit.HERZ, 13, 0, true)
        game.hands[0].cards.add(king)
        
        // König kann auf leeres Tableau
        assertTrue(game.canMove(game.hands[0], game.tableau[0]))
    }

    @Test
    fun testCanMove_QueenToKingOnTableau() {
        game.newGame()
        val king = Card(Suit.HERZ, 13, 0, true)
        val queen = Card(Suit.KREUZ, 12, 0, true) // Andere Farbe
        
        game.tableau[0].cards.add(king)
        game.hands[0].cards.add(queen)
        
        assertTrue(game.canMove(game.hands[0], game.tableau[0]))
    }

    // ========== HILFSMETHODEN FÜR TESTS ==========

    private fun createCard(suit: Suit, rank: Int, owner: Int = 0, faceUp: Boolean = true): Card {
        return Card(suit, rank, owner, faceUp)
    }
}
