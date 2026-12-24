package com.example.streitpatience.ai.core

import com.example.streitpatience.AiAction
import com.example.streitpatience.Game
import com.example.streitpatience.fromId
import com.example.streitpatience.toId

internal data class ExecutionResult(
    val success: Boolean,
    /** Nur ausgewertet, wenn [AiActionExecutor.execute] mit trackStateChange=true läuft. */
    val stateChanged: Boolean
)

/** Zentrale Ausführung aller KI-Aktionen auf echten Spielen und Snapshots. */
internal class AiActionExecutor {
    fun execute(
        game: Game,
        action: AiAction,
        player: Int,
        trackStateChange: Boolean = false
    ): ExecutionResult {
        // Der aufwendige Gesamtzustand wird nur für Tests/Diagnose berechnet,
        // nicht bei jedem UI- oder Planungsschritt.
        val before = if (trackStateChange) PositionHistory.stateKey(game) else null
        val success = try {
            when (action) {
                is AiAction.Play -> game.move(
                    action.fromId(game).resolve(game),
                    action.toId(game).resolve(game)
                )
                is AiAction.PlaySequence -> game.moveSequence(
                    action.fromId(game).resolve(game),
                    action.startIndex,
                    action.toId(game).resolve(game)
                )
                AiAction.TapHand -> {
                    // Bestehendes AiPlayer-Verhalten bewusst beibehalten:
                    // TapHand meldet success=true; stateChanged zeigt einen No-op.
                    game.tapHand(game.hands[player])
                    true
                }
                AiAction.TapReserve -> game.tapReserve(game.reserves[player])
                AiAction.None -> false
            }
        } catch (_: IllegalArgumentException) {
            // Wie game.move() bei einer unbrauchbaren/fremden Pile-Referenz:
            // ablehnen statt den UI-Pfad mit einer Exception zu beenden.
            false
        }
        return ExecutionResult(
            success = success,
            stateChanged = before != null && before != PositionHistory.stateKey(game)
        )
    }
}
