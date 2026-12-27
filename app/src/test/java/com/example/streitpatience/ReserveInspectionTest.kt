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

    // ========== Issue #84: Dialog-Raster-Modell (reine Funktionen) ==========

    @Test
    fun gridRows_topFirst_chunkedToColumns() {
        val reserve = reserveOf(0)
        // 9 aufgedeckte Karten (unten 1 … oben 9); faceUpCards ist oberste zuerst
        reserve.cards.addAll((1..9).map { ownCard(it, faceUp = true) })
        val rows = reserve.reserveInspection().gridRows(4)
        assertEquals(listOf(4, 4, 1), rows.map { it.size })
        assertEquals((9 downTo 1).toList(), rows.flatten().map { it.card.rank })
    }

    @Test
    fun gridRows_marksOpponentCards() {
        val reserve = reserveOf(0)
        // unten nach oben: eigene 5, Gegner-7, eigene 8 → oberste zuerst: 8, 7, 5
        reserve.cards.addAll(
            listOf(ownCard(5, faceUp = true), opponentCard(7, faceUp = true), ownCard(8, faceUp = true))
        )
        val cells = reserve.reserveInspection().gridRows(4).flatten()
        assertEquals(listOf(false, true, false), cells.map { it.isOpponent })
    }

    @Test
    fun gridRows_neverContainsFaceDownCards() {
        val reserve = reserveOf(0)
        // Künstlicher Zustand mit verdeckten Karten (auch Gegner): Das Raster
        // darf NUR aufgedeckte Karten enthalten – verdeckte nur als Anzahl.
        reserve.cards.addAll(
            listOf(ownCard(5), opponentCard(9), ownCard(7, faceUp = true))
        )
        val cells = reserve.reserveInspection().gridRows(4).flatten()
        assertEquals(1, cells.size)
        assertTrue(cells.all { it.card.faceUp })
        assertEquals(7, cells[0].card.rank)
    }

    @Test
    fun gridRows_emptyReserve_noRows() {
        assertTrue(reserveOf(1).reserveInspection().gridRows(4).isEmpty())
    }

    @Test
    fun gridRows_invalidColumns_rejected() {
        val reserve = reserveOf(0)
        reserve.cards.add(ownCard(5, faceUp = true))
        assertThrows(IllegalArgumentException::class.java) {
            reserve.reserveInspection().gridRows(0)
        }
    }

    @Test
    fun opponentTotalCount_sumsFaceUpAndFaceDownOpponent() {
        val reserve = reserveOf(0)
        reserve.cards.addAll(
            listOf(
                ownCard(5),
                opponentCard(9),               // verdeckte Gegner-Karte (nur Anzahl!)
                opponentCard(7, faceUp = true),
                ownCard(8, faceUp = true)
            )
        )
        val inspection = reserve.reserveInspection()
        assertEquals(1, inspection.opponentFaceUpCount)
        assertEquals(1, inspection.faceDownOpponentCount)
        assertEquals(2, inspection.opponentTotalCount)
    }

    // ========== Issue #84: TalkBack-Beschriftung (reine Funktionen) ==========

    @Test
    fun speechLabel_ownCard_andOpponentCard() {
        val own = ReserveInspectCell(ownCard(8, faceUp = true), isOpponent = false)
        assertEquals("Herz 8, aufgedeckt", own.speechLabel())
        val opponent = ReserveInspectCell(opponentCard(12, faceUp = true), isOpponent = true)
        assertEquals("Pik Dame, aufgedeckt, Gegner-Karte", opponent.speechLabel())
    }

    @Test
    fun rankSpeech_faceCardsAndNumbers() {
        assertEquals("Ass", ownCard(1).rankSpeech())
        assertEquals("Bube", ownCard(11).rankSpeech())
        assertEquals("Dame", ownCard(12).rankSpeech())
        assertEquals("König", ownCard(13).rankSpeech())
        assertEquals("8", ownCard(8).rankSpeech())
    }

    @Test
    fun suitSpeechName_allSuits() {
        assertEquals("Herz", Suit.HERZ.speechName())
        assertEquals("Karo", Suit.KARO.speechName())
        assertEquals("Kreuz", Suit.KREUZ.speechName())
        assertEquals("Pik", Suit.PIK.speechName())
    }
}
