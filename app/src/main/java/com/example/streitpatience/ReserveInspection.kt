package com.example.streitpatience

/**
 * Issue #41: Inhalt der Inspektions-Ansicht eines 13er-Stapels (Reserve).
 *
 * **Regelfrage-Entscheidung (konservativ):** Verdeckte Gegner-Karten auf dem
 * 13er-Stapel werden ausschließlich gezählt ([faceDownOpponentCount]), nie mit
 * ihrer Identität (Farbe/Rang) angezeigt – weder im Hotseat noch im
 * Bluetooth-Multiplayer. Begründung: Die Identität einer verdeckten Karte ist
 * nach den Streitpatience-Regeln keine zulässige Information; würde die
 * Ansicht sie zeigen, könnte ein Spieler beim Bluffen erwischt bzw. im
 * Multiplayer Information von der Anzeige des Gegners mitnehmen, die dort
 * verdeckt bleiben muss. Aufgedeckte Karten sind dagegen ohnehin offen auf
 * dem Tisch sichtbar und werden vollständig mit Identität angezeigt – eigene
 * wie gegnerische ([faceUpCards], oberste zuerst).
 */
data class ReserveInspection(
    /** Besitzer des 13er-Stapels (0 = Rot, 1 = Schwarz). */
    val owner: Int,
    /** Gesamtanzahl der Karten auf dem Stapel. */
    val totalCount: Int,
    /** Alle aufgedeckten Karten, oberste zuerst (mit Identität – öffentlich). */
    val faceUpCards: List<Card>,
    /** Anzahl der verdeckten Karten (ohne Identität). */
    val faceDownCount: Int,
    /** Anzahl der verdeckten Gegner-Karten (nur Anzahl, nie Identität). */
    val faceDownOpponentCount: Int
) {
    /** Aufgedeckte Gegner-Karten (Identität zulässig – offen auf dem Tisch). */
    val opponentFaceUpCount: Int
        get() = faceUpCards.count { it.owner != owner }
}

/**
 * Baut die Inspektions-Daten des 13er-Stapels. Nur für Reserven
 * ([PileType.RESERVE]); andere Stapel werfen, damit ein versehentlicher Aufruf
 * (z. B. Waste mit verdeckten Gegner-Karten) sofort auffällt statt still
 * verbotene Identitäten zu liefern.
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
        faceDownCount = faceDown.size,
        faceDownOpponentCount = faceDown.count { it.owner != this.owner }
    )
}
