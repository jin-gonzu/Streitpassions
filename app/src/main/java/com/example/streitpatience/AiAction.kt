package com.example.streitpatience

sealed interface AiAction {
    /**
     * Gemeinsame Basis der beiden Karten-Züge: Quelle und Ziel des Zugs.
     * (Issue #33: neben dem Einzelkarten-Zug gibt es den Folgen-Zug.)
     */
    sealed interface CardMove : AiAction {
        val from: Pile
        val to: Pile
    }

    data class Play(override val from: Pile, override val to: Pile) : CardMove

    /**
     * Kartenfolge verschieben (Issue #33, Hausregel sequenceMovesEnabled):
     * Die gültige Folge ab [startIndex] im Tableau-Stapel [from] wandert als
     * Ganzes auf [to] (Ausführung via Game.moveSequence()). Nur Folgen ab
     * zwei Karten – Einzelkarten laufen über den normalen [Play]-Kandidaten.
     */
    data class PlaySequence(
        override val from: Pile,
        val startIndex: Int,
        override val to: Pile
    ) : CardMove

    data object TapHand : AiAction

    /**
     * Eigene 13er-Stapel-Top-Karte manuell aufdecken (Game.tapReserve).
     * Freie Aktion ohne Zugwechsel – die KI führt sie aus, wenn die
     * Top-Karte ihres Dreizehner-Stapels verdeckt ist und kein offener
     * Foundation-Pflichtzug das Umdrehen bei aktivem Stopp verbietet.
     */
    data object TapReserve : AiAction
    data object None : AiAction
}
