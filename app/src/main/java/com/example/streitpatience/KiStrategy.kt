package com.example.streitpatience

/**
 * Gemeinsame Schnittstelle für die Karten-Zugauswahl der KI-Stufen.
 *
 * Die Strategie liefert genau einen bewerteten Karten-Zug oder null, wenn kein
 * solcher Zug vorhanden ist. Aufdecken, Ablegen, Zugende, Stopp-Ruf und die
 * HARD-Zugplanung bleiben Aufgaben des [AiPlayer].
 */
internal interface KiStrategy {
    /**
     * Wählt einen Zug für [game]. [loopGuard] enthält die bereits besuchten
     * Brettzustände des laufenden Zugs und verhindert Oszillationen.
     */
    fun chooseMove(game: Game, loopGuard: Set<String>): AiAction.CardMove?
}
