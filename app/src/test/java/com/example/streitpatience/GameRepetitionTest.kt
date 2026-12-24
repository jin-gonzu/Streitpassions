package com.example.streitpatience

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Tests für die Remis-Regel "dieselbe vollständige Stellung zum dritten Mal". */
class GameRepetitionTest {

    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        game.rules = GameRules(
            stoppRuleEnabled = false,
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = false,
            wasteCardsPlayable = true,
            autoRevealReserveTop = false
        )
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 0
    }

    private fun keepReserves() {
        game.reserves[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        game.reserves[1].cards.add(Card(Suit.KARO, 5, 1, true))
    }

    private fun blockTableau() {
        for (pile in game.tableau) pile.cards.add(Card(Suit.PIK, 13, 0, true))
    }

    /** Die präparierte Ausgangsstellung zählt als erstes Vorkommen. */
    private fun startTracking() {
        game.clearMoveHistory()
    }

    private fun pass() {
        game.tapHand(game.hands[game.currentPlayer])
    }

    @Test
    fun passCycleDrawsOnlyOnThirdInitialPosition() {
        keepReserves()
        blockTableau()
        startTracking()

        pass()
        assertFalse(game.isDraw)
        pass()
        assertFalse("Zweites Vorkommen der Ausgangsstellung", game.isDraw)
        pass()
        assertFalse(game.isDraw)
        pass()

        assertTrue("Drittes Vorkommen der Ausgangsstellung", game.isDraw)
        assertNull(game.winner)
    }

    @Test
    fun reversibleTableauCycleDrawsOnThirdInitialPosition() {
        keepReserves()
        game.tableau[0].cards.add(Card(Suit.KREUZ, 8, 0, true))
        game.tableau[1].cards.add(Card(Suit.PIK, 8, 0, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 7, 0, true))
        for (index in 2 until game.tableau.size) {
            game.tableau[index].cards.add(Card(Suit.PIK, 13, 0, true))
        }
        startTracking()

        assertTrue(game.canMove(game.tableau[1], game.tableau[0]))
        game.move(game.tableau[1], game.tableau[0])
        assertFalse(game.isDraw)
        game.move(game.tableau[0], game.tableau[1])
        assertFalse("Rückzug erzeugt erst das zweite Vorkommen", game.isDraw)
        game.move(game.tableau[1], game.tableau[0])
        assertFalse(game.isDraw)
        game.move(game.tableau[0], game.tableau[1])

        assertTrue("Erneuter Rückzug erzeugt das dritte Vorkommen", game.isDraw)
    }

    @Test
    fun oldBlockadeDoesNotDrawWithoutRepetition() {
        keepReserves()
        blockTableau()
        startTracking()

        game.checkWinner()

        assertFalse("Passen und legale Optionen verhindern kein Remis mehr über isBlocked", game.isDraw)
    }

    @Test
    fun jsonRoundtripPreservesRepetitionCount() {
        keepReserves()
        blockTableau()
        startTracking()
        repeat(2) { pass() }

        val restored = Game.emptyState()
        restored.deserialize(game.serialize())
        repeat(2) { restored.tapHand(restored.hands[restored.currentPlayer]) }

        assertTrue(restored.isDraw)
    }

    @Test
    fun parcelRoundtripPreservesRepetitionCount() {
        keepReserves()
        blockTableau()
        startTracking()
        repeat(2) { pass() }

        val restored = ParcelTestHelper.roundtrip(game)
        repeat(2) { restored.tapHand(restored.hands[restored.currentPlayer]) }

        assertTrue(restored.isDraw)
    }

    @Test
    fun undoRestartsRepetitionCount() {
        keepReserves()
        blockTableau()
        startTracking()
        repeat(2) { pass() }

        assertTrue(game.undo())
        repeat(3) { pass() }
        assertFalse("Undo startet die Zählung neu", game.isDraw)
        pass()

        assertTrue(game.isDraw)
    }

    @Test
    fun legacyDrawWithoutRepetitionDataIsRestarted() {
        keepReserves()
        blockTableau()
        startTracking()
        val root = JSONObject(game.serialize())
        root.put("isDraw", true)
        root.put("endedAtMs", 123L)
        root.remove("positionRepetitions")

        val restored = Game.emptyState()
        restored.deserialize(root.toString())

        assertFalse(restored.isDraw)
        assertEquals(0L, restored.endedAtMs)
        repeat(3) { restored.tapHand(restored.hands[restored.currentPlayer]) }
        assertFalse(restored.isDraw)
        restored.tapHand(restored.hands[restored.currentPlayer])
        assertTrue(restored.isDraw)
    }

    @Test
    fun decliningDrawOfferRestartsCountAtZero() {
        keepReserves()
        blockTableau()
        startTracking()
        var offers = 0
        game.onDrawOffer = { offers++ }

        repeat(4) { pass() }

        assertEquals(1, offers)
        assertTrue(game.drawOfferPending)
        assertFalse(game.isDraw)
        assertTrue(game.isGameOver())

        game.declineDrawOffer()

        assertFalse(game.drawOfferPending)
        assertFalse(game.isDraw)
        assertFalse(game.isGameOver())
        repeat(4) { pass() }
        assertEquals("Ablehnen setzt den Zähler auf 0, nicht auf 1", 1, offers)
        pass()
        assertEquals(2, offers)
        assertTrue(game.drawOfferPending)
    }

    @Test
    fun acceptingDrawOfferEndsGame() {
        keepReserves()
        blockTableau()
        startTracking()
        var offers = 0
        game.onDrawOffer = { offers++ }
        repeat(4) { pass() }

        game.acceptDrawOffer()

        assertEquals(1, offers)
        assertTrue(game.isDraw)
        assertFalse(game.drawOfferPending)
        assertTrue(game.isGameOver())
        assertTrue(game.endedAtMs > 0L)
        assertNull(game.winner)
    }

    @Test
    fun aiVsAiAutoAcceptsEvenWithDrawOfferCallback() {
        keepReserves()
        blockTableau()
        startTracking()
        game.aiVsAi = true
        var offers = 0
        game.onDrawOffer = { offers++ }

        repeat(4) { pass() }

        assertEquals(0, offers)
        assertTrue(game.isDraw)
        assertFalse(game.drawOfferPending)
    }

    @Test
    fun pendingDrawOfferSurvivesJsonParcelAndRestoreFrom() {
        keepReserves()
        blockTableau()
        startTracking()
        game.onDrawOffer = { }
        repeat(4) { pass() }
        assertTrue(game.drawOfferPending)

        val fromJson = Game.emptyState()
        fromJson.deserialize(game.serialize())
        assertTrue(fromJson.drawOfferPending)
        assertFalse(fromJson.isDraw)
        fromJson.acceptDrawOffer()
        assertTrue(fromJson.isDraw)

        val fromParcel = ParcelTestHelper.roundtrip(game)
        assertTrue(fromParcel.drawOfferPending)
        assertFalse(fromParcel.isDraw)
        fromParcel.acceptDrawOffer()
        assertTrue(fromParcel.isDraw)

        val fromCopy = Game.emptyState()
        fromCopy.restoreFrom(game)
        assertTrue(fromCopy.drawOfferPending)
        assertFalse(fromCopy.isDraw)
        fromCopy.acceptDrawOffer()
        assertTrue(fromCopy.isDraw)
    }

    @Test
    fun restoreFromPreservesRepetitionCount() {
        keepReserves()
        blockTableau()
        startTracking()
        repeat(2) { pass() }
        val restored = Game.emptyState()
        restored.restoreFrom(game)
        var offers = 0
        restored.onDrawOffer = { offers++ }

        repeat(2) { restored.tapHand(restored.hands[restored.currentPlayer]) }

        assertEquals(1, offers)
        assertTrue(restored.drawOfferPending)
        assertFalse(restored.isDraw)
    }

    @Test
    fun pendingDrawOfferRejectsActions() {
        game.rules = game.rules.copy(stoppRuleEnabled = true, sequenceMovesEnabled = true)
        keepReserves()
        game.tableau[0].cards.add(Card(Suit.KREUZ, 8, 0, true))
        game.tableau[1].cards.add(Card(Suit.PIK, 8, 0, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 7, 0, true))
        startTracking()
        assertTrue(game.canMove(game.tableau[1], game.tableau[0]))
        assertTrue(game.canMoveSequence(game.tableau[1], 1, game.tableau[0]))
        game.onDrawOffer = { }
        repeat(4) { pass() }
        assertTrue(game.drawOfferPending)
        val player = game.currentPlayer
        val historySize = game.moveHistory.size

        game.tapHand(game.hands[player])

        assertEquals(player, game.currentPlayer)
        assertEquals(historySize, game.moveHistory.size)
        assertFalse(game.tapReserve(game.reserves[player]))
        assertFalse(game.canMove(game.tableau[1], game.tableau[0]))
        assertFalse(game.move(game.tableau[1], game.tableau[0]))
        assertFalse(game.canMoveSequence(game.tableau[1], 1, game.tableau[0]))
        assertFalse(game.moveSequence(game.tableau[1], 1, game.tableau[0]))
        game.stoppClaimableFor = 1
        assertFalse(game.stoppClaimAllowedFor(null))
        assertFalse(game.claimStopp(0))
        assertFalse(game.canUndo())
        assertEquals(7, game.tableau[1].top?.rank)
    }

    @Test
    fun moveSequenceCountsRepetitions() {
        game.rules = game.rules.copy(sequenceMovesEnabled = true)
        keepReserves()
        game.tableau[0].cards.add(Card(Suit.KREUZ, 8, 0, true))
        game.tableau[1].cards.add(Card(Suit.PIK, 8, 0, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 7, 0, true))
        startTracking()

        assertTrue(game.moveSequence(game.tableau[1], 1, game.tableau[0]))
        assertTrue(game.moveSequence(game.tableau[0], 1, game.tableau[1]))
        assertFalse("Rückzug erzeugt erst das zweite Vorkommen", game.isDraw)
        assertTrue(game.moveSequence(game.tableau[1], 1, game.tableau[0]))
        assertTrue(game.moveSequence(game.tableau[0], 1, game.tableau[1]))

        assertTrue(game.isDraw)
    }

    @Test
    fun tapReserveCountsRepetitions() {
        keepReserves()
        blockTableau()
        startTracking()

        repeat(2) { assertTrue(game.tapReserve(game.reserves[0])) }
        assertFalse("Zweimaliges Wenden erzeugt erst das zweite Vorkommen", game.isDraw)
        repeat(2) { assertTrue(game.tapReserve(game.reserves[0])) }

        assertTrue(game.isDraw)
    }

    @Test
    fun claimStoppRestartsRepetitionCountAtOne() {
        game.rules = game.rules.copy(stoppRuleEnabled = true)
        game.reserves[0].cards.add(Card(Suit.PIK, 1, 0, true))
        game.hands[0].cards.add(Card(Suit.HERZ, 9, 0, true))
        startTracking()
        assertTrue(game.move(game.hands[0], game.tableau[0]))
        assertEquals(0, game.stoppClaimableFor)
        assertTrue(JSONObject(game.serialize()).getJSONArray("positionRepetitions").length() > 1)

        assertTrue(game.claimStopp(1))

        val repetitions = JSONObject(game.serialize()).getJSONArray("positionRepetitions")
        assertEquals(1, repetitions.length())
        assertEquals(1, repetitions.getJSONObject(0).getInt("count"))
    }

    @Test
    fun winnerTakesPrecedenceOverLegacyDraw() {
        keepReserves()
        blockTableau()
        startTracking()
        val root = JSONObject(game.serialize())
        root.put("winner", 0)
        root.put("isDraw", true)
        root.put("endedAtMs", 123L)
        root.remove("positionRepetitions")

        val restored = Game.emptyState()
        restored.deserialize(root.toString())

        assertEquals(0, restored.winner)
        assertFalse(restored.isDraw)
        assertFalse(restored.drawOfferPending)
        assertEquals(123L, restored.endedAtMs)
    }

    @Test
    fun noOpTapDoesNotCountAsRepetition() {
        keepReserves()
        blockTableau()
        game.hands[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        startTracking()

        repeat(4) { game.tapHand(game.hands[0]) }

        assertFalse(game.isDraw)
        assertTrue(game.moveHistory.isEmpty())
    }
}
