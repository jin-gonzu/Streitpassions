package com.example.streitpatience.ai.core

import com.example.streitpatience.AiAction

/** Austauschbare Strategie zur Auswahl eines Karten-Zugs. */
internal interface AiPolicy {
    /**
     * Liefert einen Karten-Zug oder null, wenn die übergeordnete Zugsteuerung
     * einen Fallback (Aufdecken, Ablegen oder Passen) ausführen soll.
     */
    fun chooseMove(view: AiStateView, context: AiTurnContext): AiAction.CardMove?
}
