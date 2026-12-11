package com.example.streitpatience

/**
 * Speichert einen Spielzug für die Rückgängig-Funktion.
 * Enthält alle Informationen, die benötigt werden, um einen Zug rückgängig zu machen.
 */
data class MoveHistory(
    val from: Pile,
    val to: Pile,
    val card: Card,
    val previousFromSize: Int,
    val previousToSize: Int,
    val fromWasFaceUp: Boolean? = null,
    val previousCurrentPlayer: Int,
    val wasEndsTurn: Boolean,
    /** Anzahl der Karten bei einem Kartenfolgen-Zug (1 = normaler Einzelzug). */
    val cardCount: Int = 1,
    /** Index, an dem die Folge im Quell-Stapel lag (nur bei cardCount > 1). */
    val insertIndex: Int = -1
) {
    /**
     * Prüft, ob dieser Zug ein Zug war, der den Spieler gewechselt hat
     */
    fun endsTurn(): Boolean = wasEndsTurn
}
