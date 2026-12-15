package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests zur 13er-Stapel-Inspektion (Issue #41): Aufgedeckte Karten vollständig
 * mit Identität und oberste zuerst, verdeckte Karten ausschließlich als
 * Anzahl – verdeckte Gegner-Karten NUR zählen, nie identifizieren
 * (konservative Regelfrage-Entscheidung, siehe ReserveInspection).
 */
class ReserveInspectionTest {

    private fun reserveOf(player: Int) = Pile(PileType.RESERVE, player)

    private fun ownCard(rank: Int, faceUp: Boolean = false) =
        Card(Suit.HERZ, rank, owner = 0, faceUp = faceUp)

    private fun opponentCard(rank: Int, faceUp: Boolean = false) =
        Card(Suit.PIK, rank, owner = 1, faceUp = faceUp)

    // ========== Aufgedeckte Karten: vollständig, oberste zuerst ==========

    @Test
    fun faceUpCards_topFirst() {
        val reserve = reserveOf(0)
        // unten nach oben: verdeckt, verdeckt, aufgedeckt (Gegner), aufgedeckt (oben)
        reserve.cards.addAll(
            listOf(ownCard(5), ownCard(6), opponentCard(7, faceUp = true), ownCard(8, faceUp = true))
        )
        val inspection = reserve.reserveInspection()
        assertEquals(listOf(8, 7), inspection.faceUpCards.map { it.rank })
        assertEquals(listOf(Suit.HERZ, Suit.PIK), inspection.faceUpCards.map { it.suit })
        assertEquals(listOf(true, true), inspection.faceUpCards.map { it.faceUp })
    }

    @Test
    fun counts_total_faceDown_opponent() {
        val reserve = reserveOf(0)
        reserve.cards.addAll(
            listOf(ownCard(5), ownCard(6), ownCard(7, faceUp = true), opponentCard(8, faceUp = true))
        )
        val inspection = reserve.reserveInspection()
        assertEquals(4, inspection.totalCount)
        assertEquals(2, inspection.faceDownCount)
        assertEquals(1, inspection.opponentFaceUpCount)
        // Im Regelbetrieb sind verdeckte Karten immer vom Besitzer ...
        assertEquals(0, inspection.faceDownOpponentCount)
    }

    // ========== Verdeckte Gegner-Karten: nur Anzahl, nie Identität ==========

    @Test
    fun faceDownOpponentCards_countedButNeverIdentified() {
        val reserve = reserveOf(0)
        // Künstlicher Zustand (regulär liegen verdeckte Karten nur im Eigendeal):
        // Falls doch je eine verdeckte Gegner-Karte auf dem Stapel landet, darf
        // die Ansicht sie nur zählen – die Identität bleibt aus faceUpCards raus.
        reserve.cards.addAll(
            listOf(ownCard(5), opponentCard(9, faceUp = false), ownCard(7, faceUp = true))
        )
        val inspection = reserve.reserveInspection()
        assertEquals(2, inspection.faceDownCount)
        assertEquals(1, inspection.faceDownOpponentCount)
        // Keine verdeckte Karte (egal von wem) mit Identität geliefert
        assertTrue(inspection.faceUpCards.all { it.faceUp })
        assertFalse(inspection.faceUpCards.any { it.rank == 9 })
    }

    @Test
    fun emptyReserve_zeroCounts() {
        val inspection = reserveOf(1).reserveInspection()
        assertEquals(0, inspection.totalCount)
        assertTrue(inspection.faceUpCards.isEmpty())
        assertEquals(0, inspection.faceDownCount)
        assertEquals(0, inspection.faceDownOpponentCount)
        assertEquals(0, inspection.opponentFaceUpCount)
    }

    @Test
    fun onlyFaceUpCards_noFaceDownLine() {
        val reserve = reserveOf(1)
        reserve.cards.add(opponentCard(13, faceUp = true))
        val inspection = reserve.reserveInspection()
        assertEquals(0, inspection.faceDownCount)
        assertEquals(0, inspection.opponentFaceUpCount)
    }

    // ========== Absicherung: nur Reserven sind inspizierbar ==========

    @Test
    fun nonReservePile_rejected() {
        val waste = Pile(PileType.WASTE, 0)
        waste.cards.add(ownCard(5, faceUp = false))
        assertThrows(IllegalArgumentException::class.java) {
            waste.reserveInspection()
        }
    }
}
