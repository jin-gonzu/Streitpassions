package com.example.streitpatience

import com.example.streitpatience.ai.core.AiPolicy
import com.example.streitpatience.ai.core.AiStateView
import com.example.streitpatience.ai.core.AiTurnContext

/**
 * Kompatibles Bindeglied zwischen der bisherigen [KiStrategy]-API und [AiPolicy].
 * Aufdecken, Ablegen, Zugende, Stopp-Ruf und HARD-Zugplanung bleiben beim [AiPlayer].
 */
internal interface KiStrategy : AiPolicy {
    /** Wählt einen Zug für [game] unter Berücksichtigung bereits besuchter Zustände. */
    fun chooseMove(game: Game, loopGuard: Set<String>): AiAction.CardMove?

    override fun chooseMove(view: AiStateView, context: AiTurnContext): AiAction.CardMove? =
        chooseMove(view.game, context.loopGuard)
}
