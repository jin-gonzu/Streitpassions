package com.example.streitpatience.ai.policy

import com.example.streitpatience.AiAction
import com.example.streitpatience.Game
import com.example.streitpatience.Pile
import com.example.streitpatience.PileType
import com.example.streitpatience.ai.core.AiConfig
import com.example.streitpatience.ai.core.AiPolicy
import com.example.streitpatience.ai.core.AiStateView
import com.example.streitpatience.ai.core.AiTurnContext
import com.example.streitpatience.ai.core.GameLegalMoveGenerator
import com.example.streitpatience.ai.core.LegalMoveGenerator
import com.example.streitpatience.baseCanMove
import com.example.streitpatience.boardKeyAfterMove
import com.example.streitpatience.hasVisibleFollowUpCardForEmptyTableau

/**
 * Lernfreundliche Strategie: einfache Prioritäten, kontrollierte Zufälligkeit
 * und konsequenter Fallback statt Rückkehr in bereits besuchte Zustände.
 */
internal class EasyPolicy(
    private val config: AiConfig = AiConfig(),
    private val moveGenerator: LegalMoveGenerator = GameLegalMoveGenerator()
) : AiPolicy {
    override fun chooseMove(view: AiStateView, context: AiTurnContext): AiAction.CardMove? {
        val game = view.game
        val player = context.player

        val ranked = moveGenerator.cardMoves(game)
            .filter { isPeaceful(it, player) && !isPointlessSlotSwap(it) }
            .map { move -> move to EasyRanker.score(game, player, move) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .filter {
                context.tableauShuffles < config.easyMaxTableauShuffles || !isTableauShuffle(it.first)
            }

        // Strenger Loop-Schutz: Kein Rückfall in den ungefilterten Pool.
        // null weist AiPlayer an, einen regelkonformen Fallback auszuführen.
        val fresh = ranked.filter { boardKeyAfterMove(game, it.first) !in context.loopGuard }
        if (fresh.isEmpty()) return null

        val selected = if (context.random.nextDouble() < config.easyBestMoveProbability) {
            fresh.first()
        } else {
            val pool = fresh.take(config.easyRandomCandidateCount)
            pool[context.random.nextInt(pool.size)]
        }
        return selected.first
    }

    private fun isPeaceful(move: AiAction.CardMove, player: Int): Boolean {
        val target = move.to
        return (target.owner < 0 || target.owner == player) &&
            target.type != PileType.WASTE && target.type != PileType.HAND
    }

    private fun isPointlessSlotSwap(move: AiAction.CardMove): Boolean = when (move) {
        is AiAction.Play ->
            move.from.type == PileType.TABLEAU && move.to.type == PileType.TABLEAU &&
                move.from.cards.size == 1 && move.to.top == null
        is AiAction.PlaySequence ->
            move.to.top == null && move.startIndex == 0
    }

    private fun isTableauShuffle(move: AiAction.CardMove): Boolean =
        move.from.type == PileType.TABLEAU && move.to.type == PileType.TABLEAU
}

/** Kleine, verständliche Bewertung nur für die lernfreundliche Policy. */
internal object EasyRanker {
    fun score(game: Game, player: Int, move: AiAction.CardMove): Int = when (move) {
        is AiAction.Play -> scorePlay(game, player, move)
        is AiAction.PlaySequence -> if (game.rules.sequenceMovesEnabled) {
            scoreTableauShuffle(game, player, move, 75)
        } else 0
    }

    private fun scorePlay(game: Game, player: Int, move: AiAction.Play): Int {
        val from = move.from
        val to = move.to
        if (to.owner >= 0 && to.owner != player) return 0
        if (to.type == PileType.WASTE || to.type == PileType.HAND) return 0
        return when {
            to.type == PileType.FOUNDATION -> if (from.type == PileType.TABLEAU) 100 else 99
            to.type == PileType.TABLEAU && from.type == PileType.TABLEAU ->
                scoreTableauShuffle(game, player, move, 40)
            to.type == PileType.TABLEAU && to.top != null -> 70
            to.type == PileType.TABLEAU -> 69
            else -> 0
        }
    }

    /** Tableau-Züge nur bei sofort erkennbarem Nutzen, nicht als reine Slotschieberei. */
    private fun scoreTableauShuffle(
        game: Game,
        player: Int,
        move: AiAction.CardMove,
        score: Int
    ): Int {
        val from = move.from
        val remainingCount = when (move) {
            is AiAction.Play -> from.cards.size - 1
            is AiAction.PlaySequence -> move.startIndex
        }
        if (remainingCount == 0) {
            return if (hasVisibleFollowUpCardForEmptyTableau(game, player)) score else 0
        }

        val exposed = from.cards[remainingCount - 1]
        if (!exposed.faceUp) return 0
        val source = Pile(PileType.TABLEAU).apply { cards.add(exposed) }
        val hasFoundationTarget = exposed.rank == 1 ||
            game.foundations.any { game.baseCanMove(source, it) }
        val hasTableauTarget = game.tableau.any {
            it !== from && it !== move.to && it.top != null && game.baseCanMove(source, it)
        }
        return if (hasFoundationTarget || hasTableauTarget) score else 0
    }
}
