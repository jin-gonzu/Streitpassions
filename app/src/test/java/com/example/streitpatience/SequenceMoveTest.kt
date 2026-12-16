package com.example.streitpatience

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Tests für das Kartenfolgen-Verschieben (Hausregel). */
class SequenceMoveTest {
    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        game.rules = GameRules(sequenceMovesEnabled = true)
    }

    private fun card(suit: Suit, rank: Int) = Card(suit, rank, 0, true)

    /** Baut eine gültige Folge (Kreuz 7, Herz 6, Pik 5) in Tableau 0. */
    private fun buildRun() {
        val pile = game.tableau[0]
        pile.cards.clear()
        pile.cards.add(card(Suit.KREUZ, 7))
        pile.cards.add(card(Suit.HERZ, 6))
        pile.cards.add(card(Suit.PIK, 5))
    }

    @Test
    fun testCanMoveSequence_MustPlayHandCard_BlocksSequence() {
        // Deterministisches Brett (Game() teilt zufällig aus und würfelt den
        // Startspieler): Folge in Tableau 0, leeres Ziel Tableau 1, Spieler 0
        // am Zug mit offener 4♦.
        game.allPiles.forEach { it.cards.clear() }
        game.winner = null
        game.currentPlayer = 0
        game.rules = GameRules(sequenceMovesEnabled = true, handCardRule = HandCardRuleOption.MUST_PLAY)
        buildRun()
        game.hands[0].cards.add(card(Suit.KARO, 4))
        assertTrue(game.mustPlayHandCard())   // 4♦ auf die Folgen-Spitze PIK 5
        // Die Handkarten-Regel sperrt auch Folgen-Züge – ohne die
        // allowsMove-Prüfung in canMoveSequence ließe sich die Pflicht über
        // einen Folgen-Zug umgehen.
        assertFalse(game.canMoveSequence(game.tableau[0], 0, game.tableau[1]))
        assertFalse(game.moveSequence(game.tableau[0], 0, game.tableau[1]))
        // Gleiche Situation mit freier Handkarte: Folge ist wieder erlaubt
        game.rules = GameRules(sequenceMovesEnabled = true, handCardRule = HandCardRuleOption.FREE)
        assertTrue(game.canMoveSequence(game.tableau[0], 0, game.tableau[1]))
    }

    // ========== TESTS FÜR isRun() ==========

    @Test
    fun testIsRun_ValidSequenceFromAnyIndex() {
        buildRun()
        assertTrue(game.isRun(game.tableau[0], 0))
        assertTrue(game.isRun(game.tableau[0], 1))
        assertTrue(game.isRun(game.tableau[0], 2))
    }

    @Test
    fun testIsRun_SameColorIsInvalid() {
        val pile = game.tableau[0]
        pile.cards.clear()
        pile.cards.add(card(Suit.KREUZ, 7))
        pile.cards.add(card(Suit.PIK, 6)) // beide schwarz
        assertFalse(game.isRun(pile, 0))
        assertTrue(game.isRun(pile, 1)) // Einzelkarte ist immer eine Folge
    }

    @Test
    fun testIsRun_RankGapIsInvalid() {
        val pile = game.tableau[0]
        pile.cards.clear()
        pile.cards.add(card(Suit.KREUZ, 7))
        pile.cards.add(card(Suit.HERZ, 5)) // Lücke: 6 fehlt
        assertFalse(game.isRun(pile, 0))
    }

    @Test
    fun testIsRun_AscendingIsInvalid() {
        val pile = game.tableau[0]
        pile.cards.clear()
        pile.cards.add(card(Suit.KREUZ, 5))
        pile.cards.add(card(Suit.HERZ, 6)) // aufsteigend
        assertFalse(game.isRun(pile, 0))
    }

    @Test
    fun testIsRun_NonTableauPileIsInvalid() {
        game.reserves[0].cards.clear()
        game.reserves[0].cards.add(card(Suit.KREUZ, 7))
        game.reserves[0].cards.add(card(Suit.HERZ, 6))
        assertFalse(game.isRun(game.reserves[0], 0))
    }

    @Test
    fun testIsRun_IndexOutOfBoundsIsInvalid() {
        buildRun()
        assertFalse(game.isRun(game.tableau[0], -1))
        assertFalse(game.isRun(game.tableau[0], 3))
    }

    // ========== TESTS FÜR canMoveSequence() ==========

    @Test
    fun testCanMoveSequence_ValidRunOntoMatchingCard() {
        buildRun()
        val target = game.tableau[1]
        target.cards.clear()
        target.cards.add(card(Suit.KARO, 8)) // rote 8: die schwarze 7 passt
        assertTrue(game.canMoveSequence(game.tableau[0], 0, target))
    }

    @Test
    fun testCanMoveSequence_EmptyTableauAcceptsRun() {
        buildRun()
        val target = game.tableau[1]
        target.cards.clear()
        assertTrue(game.canMoveSequence(game.tableau[0], 0, target))
    }

    @Test
    fun testCanMoveSequence_SameColorOnTargetIsInvalid() {
        buildRun()
        val target = game.tableau[1]
        target.cards.clear()
        target.cards.add(card(Suit.PIK, 8)) // schwarze 8: die schwarze 7 passt nicht
        assertFalse(game.canMoveSequence(game.tableau[0], 0, target))
    }

    @Test
    fun testCanMoveSequence_PartialRunFromMiddle() {
        buildRun()
        val target = game.tableau[1]
        target.cards.clear()
        target.cards.add(card(Suit.PIK, 7)) // Herz 6 (rot) passt auf Pik 7 (schwarz)
        assertTrue(game.canMoveSequence(game.tableau[0], 1, target))
        // Pik 5 unter Herz 6: für die Teilfolge ab Index 1 irrelevant
    }

    @Test
    fun testCanMoveSequence_BrokenRunFromMiddleIsInvalid() {
        val pile = game.tableau[0]
        pile.cards.clear()
        pile.cards.add(card(Suit.KREUZ, 7))
        pile.cards.add(card(Suit.HERZ, 6))
        pile.cards.add(card(Suit.PIK, 4)) // Lücke zur 6
        val target = game.tableau[1]
        target.cards.clear()
        target.cards.add(card(Suit.PIK, 7))
        assertFalse(game.canMoveSequence(pile, 0, target)) // ganze Folge: Lücke
        assertFalse(game.canMoveSequence(pile, 1, target)) // Teilfolge: ebenfalls Lücke
        assertFalse(game.canMoveSequence(pile, 2, target)) // Einzelkarte Pik 4 passt nicht auf Pik 7
    }

    @Test
    fun testCanMoveSequence_FoundationIsNotASequenceTarget() {
        buildRun()
        assertFalse(game.canMoveSequence(game.tableau[0], 0, game.foundations[0]))
    }

    @Test
    fun testCanMoveSequence_NonTableauSourceIsInvalid() {
        game.hands[0].cards.clear()
        game.hands[0].cards.add(card(Suit.KREUZ, 7))
        game.hands[0].cards.add(card(Suit.HERZ, 6))
        assertFalse(game.canMoveSequence(game.hands[0], 0, game.tableau[1]))
    }

    @Test
    fun testCanMoveSequence_SamePileIsInvalid() {
        buildRun()
        assertFalse(game.canMoveSequence(game.tableau[0], 0, game.tableau[0]))
    }

    @Test
    fun testCanMoveSequence_DisabledHouseRuleIsInvalid() {
        game.rules = GameRules(sequenceMovesEnabled = false)
        buildRun()
        val target = game.tableau[1]
        target.cards.clear()
        assertFalse(game.canMoveSequence(game.tableau[0], 0, target))
    }

    // ========== TESTS FÜR moveSequence() ==========

    @Test
    fun testMoveSequence_TransfersAllCardsInOrder() {
        buildRun()
        val target = game.tableau[1]
        target.cards.clear()
        assertTrue(game.moveSequence(game.tableau[0], 0, target))
        assertEquals(0, game.tableau[0].cards.size)
        assertEquals(3, target.cards.size)
        assertEquals(7, target.cards[0].rank)
        assertEquals(6, target.cards[1].rank)
        assertEquals(5, target.cards[2].rank)
        assertEquals(Suit.KREUZ, target.cards[0].suit)
        assertEquals(Suit.HERZ, target.cards[1].suit)
        assertEquals(Suit.PIK, target.cards[2].suit)
    }

    @Test
    fun testMoveSequence_PartialRunLeavesCardsBelow() {
        val pile = game.tableau[0]
        pile.cards.clear()
        pile.cards.add(card(Suit.KARO, 8))
        pile.cards.add(card(Suit.KREUZ, 7))
        pile.cards.add(card(Suit.HERZ, 6))
        val target = game.tableau[1]
        target.cards.clear()
        assertTrue(game.moveSequence(pile, 1, target))
        assertEquals(1, pile.cards.size)
        assertEquals(8, pile.cards[0].rank)
        assertEquals(2, target.cards.size)
        assertEquals(7, target.cards[0].rank)
        assertEquals(6, target.cards[1].rank)
    }

    @Test
    fun testMoveSequence_InvalidMoveDoesNotChangeState() {
        buildRun()
        val target = game.tableau[1]
        target.cards.clear()
        target.cards.add(card(Suit.PIK, 8)) // Farbe passt nicht
        assertFalse(game.moveSequence(game.tableau[0], 0, target))
        assertEquals(3, game.tableau[0].cards.size)
        assertEquals(1, target.cards.size)
    }

    @Test
    fun testMoveSequence_DoesNotEndTurn() {
        buildRun()
        val target = game.tableau[1]
        target.cards.clear()
        val before = game.currentPlayer
        assertTrue(game.moveSequence(game.tableau[0], 0, target))
        assertEquals(before, game.currentPlayer)
    }

    // ========== TESTS FÜR undo() EINER KARTENFOLGE ==========

    @Test
    fun testUndo_RestoresEntireSequenceInOriginalOrder() {
        buildRun()
        val target = game.tableau[1]
        target.cards.clear()
        game.moveSequence(game.tableau[0], 0, target)
        assertTrue(game.undo())
        assertEquals(3, game.tableau[0].cards.size)
        assertEquals(0, target.cards.size)
        assertEquals(7, game.tableau[0].cards[0].rank)
        assertEquals(6, game.tableau[0].cards[1].rank)
        assertEquals(5, game.tableau[0].cards[2].rank)
    }

    @Test
    fun testUndo_RestoresPartialRunWithCardsBelow() {
        val pile = game.tableau[0]
        pile.cards.clear()
        pile.cards.add(card(Suit.KARO, 8))
        pile.cards.add(card(Suit.KREUZ, 7))
        pile.cards.add(card(Suit.HERZ, 6))
        val target = game.tableau[1]
        target.cards.clear()
        game.moveSequence(pile, 1, target)
        assertTrue(game.undo())
        assertEquals(3, pile.cards.size)
        assertEquals(0, target.cards.size)
        assertEquals(8, pile.cards[0].rank)
        assertEquals(7, pile.cards[1].rank)
        assertEquals(6, pile.cards[2].rank)
    }

    @Test
    fun testUndo_AfterSequenceAndSingleMove() {
        buildRun()
        val target = game.tableau[1]
        target.cards.clear()
        game.moveSequence(game.tableau[0], 0, target)
        // Einzelzug danach: Pik 5 zurück auf das leere Tableau 0
        assertTrue(game.move(target, game.tableau[0]))
        assertEquals(1, game.tableau[0].cards.size)
        // Erster Undo: Einzelzug
        assertTrue(game.undo())
        assertEquals(0, game.tableau[0].cards.size)
        assertEquals(3, target.cards.size)
        // Zweiter Undo: gesamte Folge
        assertTrue(game.undo())
        assertEquals(3, game.tableau[0].cards.size)
        assertEquals(0, target.cards.size)
    }
}
