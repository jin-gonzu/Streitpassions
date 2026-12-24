package com.example.streitpatience

import com.example.streitpatience.ai.core.AiConfig
import com.example.streitpatience.ai.core.AiTurnContext
import com.example.streitpatience.ai.core.GameAiView
import com.example.streitpatience.ai.policy.EasyPolicy
import java.util.Random

/**
 * Kompatibler Adapter der bisherigen KiStrategy-API auf die neue [EasyPolicy].
 * Der Default entspricht wie AiConfig einer Beste-Zug-Wahrscheinlichkeit von 65 %.
 */
internal class EasyAi(
    val player: Int,
    private val random: Random,
    errorRate: Double = DEFAULT_ERROR_RATE
) : KiStrategy {
    private val config = AiConfig(
        easyBestMoveProbability = (1.0 - errorRate).coerceIn(0.0, 1.0)
    )
    private val policy = EasyPolicy(config)

    override fun chooseMove(game: Game, loopGuard: Set<String>): AiAction.CardMove? =
        policy.chooseMove(
            GameAiView(game),
            AiTurnContext(player, loopGuard, random, config)
        )

    companion object {
        const val DEFAULT_ERROR_RATE = 0.35
    }
}
