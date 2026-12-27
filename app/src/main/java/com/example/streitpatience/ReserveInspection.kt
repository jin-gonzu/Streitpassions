package com.example.streitpatience

/**
 * Issue #41/#84: Inhalt der Inspektions-Ansicht eines 13er-Stapels (Reserve).
 *
 * **Ist-Zustand (PO-Entscheidung zu #84):** Verdeckte Gegner-Karten kommen
 * regulär nicht vor – verdeckte Reserve-Karten gehören immer dem
 * Stapel-Besitzer. Deshalb gibt es keine Gegner-Anzahl für verdeckte Karten;
 * der Dialog-Footer zeigt nur „Offen: N Karten“ und „Verdeckt: M Karten“.
 * Verdeckte Karten werden grundsätzlich NUR als Anzahl gezählt, nie mit
 * Identität (Farbe/Rang) angezeigt. Aufgedeckte Karten sind dagegen ohnehin
 * offen auf dem Tisch sichtbar und werden vollständig mit Identität angezeigt
 * – eigene wie gegnerische ([faceUpCards], oberste zuerst); aufgedeckte
 * Gegner-Karten zusätzlich klar als „Gegner“ gekennzeichnet.
 */
data class ReserveInspection(
    /** Besitzer des 13er-Stapels (0 = Rot, 1 = Schwarz). */
    val owner: Int,
    /** Gesamtanzahl der Karten auf dem Stapel. */
    val totalCount: Int,
    /** Alle aufgedeckten Karten, oberste zuerst (mit Identität – öffentlich). */
    val faceUpCards: List<Card>,
    /** Anzahl der verdeckten Karten (ohne Identität). */
    val faceDownCount: Int
)

/**
 * Baut die Inspektions-Daten des 13er-Stapels. Nur für Reserven
 * ([PileType.RESERVE]); andere Stapel werfen, damit ein versehentlicher Aufruf
 * (z. B. Waste) sofort auffällt statt still eine unpassende Sicht zu liefern.
 */
fun Pile.reserveInspection(): ReserveInspection {
    require(type == PileType.RESERVE) {
        "reserveInspection() nur für 13er-Stapel (RESERVE), nicht für ${type}"
    }
    val faceUp = cards.reversed().filter { it.faceUp }
    val faceDown = cards.filter { !it.faceUp }
    return ReserveInspection(
        owner = this.owner,
        totalCount = cards.size,
        faceUpCards = faceUp,
        faceDownCount = faceDown.size
    )
}
