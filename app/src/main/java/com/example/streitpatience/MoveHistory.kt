package com.example.streitpatience

/**
 * Art eines Historien-Eintrags (Issue #14): Neben normalen Kartenbewegungen
 * ([MOVE]) werden auch tapHand-Aktionen in der Zug-Historie vermerkt, damit
 * undo() sie konsistent zurücknehmen kann: Aufdecken einer Handkarte
 * ([REVEAL_HAND]), Wenden der Ablage zurück auf die Hand ([WASTE_TO_HAND])
 * und Passen bei leerer Hand und leerer Ablage ([PASS]).
 */
enum class MoveKind { MOVE, REVEAL_HAND, WASTE_TO_HAND, PASS }

/**
 * Speichert einen Spielzug bzw. eine tapHand-Aktion für die
 * Rückgängig-Funktion.
 * Enthält alle Informationen, die benötigt werden, um eine Aktion rückgängig zu machen.
 */
data class MoveHistory(
    val from: Pile,
    val to: Pile,
    val card: Card?,
    val previousFromSize: Int,
    val previousToSize: Int,
    val fromWasFaceUp: Boolean? = null,
    val previousCurrentPlayer: Int,
    val wasEndsTurn: Boolean,
    /** Anzahl der Karten bei einem Kartenfolgen-Zug (1 = normaler Einzelzug). */
    val cardCount: Int = 1,
    /** Index, an dem die Folge im Quell-Stapel lag (nur bei cardCount > 1). */
    val insertIndex: Int = -1,
    /** Art der Aktion; nur [MoveKind.MOVE] ist eine echte Kartenbewegung. */
    val kind: MoveKind = MoveKind.MOVE,
    /** Stopp-Status vor der Aktion (für tapHand-Einträge, da diese ihn nicht verändern). */
    val previousStoppClaimableFor: Int? = null,
    val previousStoppHint: Boolean = false
) {
    /**
     * Prüft, ob dieser Zug ein Zug war, der den Spieler gewechselt hat
     */
    fun endsTurn(): Boolean = wasEndsTurn
}
