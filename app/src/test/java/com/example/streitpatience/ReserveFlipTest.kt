package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests zum manuellen Umdrehen der obersten 13er-Stapel-Karte (Issue #42):
 * `tapReserve()` toggelt `faceUp` der obersten Karte – eine freie Aktion ohne
 * Zugwechsel (Issue #3), nur auf dem eigenen Stapel des Spielers am Zug
 * (Issue #46), für beide Spieler-Slots ansonsten identisch, und undo() stellt
 * den Zustand vor dem Umdrehen wieder her. In den Views (BaseGameView/GameView)
 * löst ein Tap auf einen 13er-Stapel genau dann `tapReserve()` aus, wenn die
 * oberste Karte verdeckt ist; bei offener Karte öffnet sich stattdessen die
 * Inspektions-Ansicht (Issue #41), die nur die aufgedeckten Karten zeigt.
 */
class ReserveFlipTest {
    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        game.newGame()
        // Issue #46: tapReserve() darf nur den eigenen 13er-Stapel umdrehen –
        // deterministisch Spieler 0 am Zug setzen.
        game.currentPlayer = 0
    }

    // ========== Umdrehen: beide Richtungen, beide Slots ==========

    @Test
    fun tapReserve_togglesTopCard_bothDirections() {
        val reserve = game.reserves[0]
        val top = reserve.top!!
        assertTrue(top.faceUp) // frisches Spiel: Top-Karte aufgedeckt
        assertTrue(game.tapReserve(reserve))
        assertFalse(top.faceUp)
        assertTrue(game.tapReserve(reserve))
        assertTrue(top.faceUp)
    }

    @Test
    fun tapReserve_bothPlayerSlots_identicalBehavior() {
        for (slot in 0..1) {
            // Issue #46: Jeder Spieler dreht nur seinen eigenen Stapel um.
            game.currentPlayer = slot
            val reserve = game.reserves[slot]
            val top = reserve.top!!
            assertTrue(top.faceUp)
            assertTrue(game.tapReserve(reserve))
            assertFalse("Slot $slot", top.faceUp)
            assertTrue(game.tapReserve(reserve))
            assertTrue("Slot $slot", top.faceUp)
        }
    }

    // ========== Außer dem Umdrehen ändert sich nichts am Spielzustand ==========

    @Test
    fun tapReserve_changesNothingButTopFaceUp() {
        // Deterministisches Brett ohne offenen Pflichtzug (Ass-Stapel):
        // Bei offenem Pflichtzug setzt tapReserve() regelkonform einen
        // Stopp-Anspruch (PO-Regel, Commit zu Issue #42) – das darf hier
        // nicht zufällig vom gemischten Blatt abhängen.
        for (pile in game.allPiles) pile.cards.clear()
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 0
        val reserve = game.reserves[0]
        reserve.cards.add(Card(Suit.HERZ, 7, 0, faceUp = true))

        val playerBefore = game.currentPlayer
        val sizesBefore = game.allPiles.map { it.cards.size }
        val stoppClaimBefore = game.stoppClaimableFor
        val stoppHintBefore = game.stoppHint
        val winnerBefore = game.winner
        val historySizeBefore = game.moveHistory.size

        assertTrue(game.tapReserve(reserve))

        assertEquals(playerBefore, game.currentPlayer)      // kein Zugwechsel
        assertEquals(sizesBefore, game.allPiles.map { it.cards.size })
        assertEquals(stoppClaimBefore, game.stoppClaimableFor)
        assertEquals(stoppHintBefore, game.stoppHint)
        assertEquals(winnerBefore, game.winner)
        assertNull(game.winner)
        // Nur der Historien-Eintrag für das Umdrehen kam hinzu
        assertEquals(historySizeBefore + 1, game.moveHistory.size)
        assertEquals(MoveKind.REVEAL_RESERVE, game.moveHistory.last().kind)
    }

    // ========== Guard: kein Umdrehen bei ungültigen Stapeln / Spielende ==========

    @Test
    fun tapReserve_rejectsNonReservePile() {
        val waste = game.wastes[0]
        waste.cards.add(Card(Suit.HERZ, 5, 0, faceUp = true))
        assertFalse(game.tapReserve(waste))
        assertTrue(waste.top!!.faceUp)
    }

    @Test
    fun tapReserve_rejectsEmptyReserve() {
        val reserve = game.reserves[0]
        reserve.cards.clear()
        assertFalse(game.tapReserve(reserve))
    }

    @Test
    fun tapReserve_rejectsOpponentReserve() {
        // Issue #46: Der Spieler am Zug (setUp: Spieler 0) darf den 13er-Stapel
        // des Gegners nicht umdrehen – die Karte bleibt unverändert.
        val opponent = game.reserves[1]
        val top = opponent.top!!
        assertFalse(game.tapReserve(opponent))
        assertTrue(top.faceUp)
    }

    @Test
    fun tapReserve_rejectedAfterGameOver() {
        game.winner = 0
        val reserve = game.reserves[0]
        val top = reserve.top!!
        assertFalse(game.tapReserve(reserve))
        assertTrue(top.faceUp)
    }

    // ========== Undo stellt den Zustand vor dem Umdrehen wieder her ==========

    @Test
    fun tapReserve_undoRestoresPreviousFaceUp() {
        // Issue #46: Nur der Besitzer darf umdrehen – Spieler 1 am eigenen Stapel.
        game.currentPlayer = 1
        val reserve = game.reserves[1]
        val top = reserve.top!!
        val playerBefore = game.currentPlayer
        assertTrue(top.faceUp)
        assertTrue(game.tapReserve(reserve))
        assertFalse(top.faceUp)
        assertTrue(game.undo())
        assertTrue(top.faceUp)
        // Undo des Umdrehens wechselt nicht den Spieler
        assertEquals(playerBefore, game.currentPlayer)
    }

    @Test
    fun tapReserve_undoAfterTwoFlips_restoresOriginal() {
        val reserve = game.reserves[0]
        val top = reserve.top!!
        game.tapReserve(reserve)
        game.tapReserve(reserve)
        assertTrue(top.faceUp)
        assertTrue(game.undo())
        assertFalse(top.faceUp)
        assertTrue(game.undo())
        assertTrue(top.faceUp)
    }

    // ========== Inspektions-Ansicht (Issue #41/#42): nie leer bei belegtem Stapel ==========

    @Test
    fun reserveInspection_realGame_showsActualCards() {
        for (slot in 0..1) {
            val inspection = game.reserves[slot].reserveInspection()
            assertEquals(13, inspection.totalCount)
            // Top-Karte liegt aufgedeckt: in der Ansicht sichtbar (nicht leer)
            assertEquals(1, inspection.faceUpCards.size)
            assertEquals(game.reserves[slot].top, inspection.faceUpCards.first())
            assertEquals(12, inspection.faceDownCount)
            assertEquals(inspection.totalCount,
                inspection.faceUpCards.size + inspection.faceDownCount)
        }
    }

    @Test
    fun reserveInspection_allFaceDown_stillCountsAllCards() {
        // Zustand, in dem die Ansicht früher „leer“ wirkte (Issue #42):
        // nur verdeckte Karten – Gesamtanzahl und verdeckte Anzahl liefern
        // trotzdem alle auf dem Stapel liegenden Karten.
        val reserve = game.reserves[0]
        reserve.cards.forEach { it.faceUp = false }
        val inspection = reserve.reserveInspection()
        assertEquals(13, inspection.totalCount)
        assertTrue(inspection.faceUpCards.isEmpty())
        assertEquals(13, inspection.faceDownCount)
        assertEquals(inspection.totalCount,
            inspection.faceUpCards.size + inspection.faceDownCount)
    }
}
