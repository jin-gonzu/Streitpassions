package com.example.streitpatience.ai.core

import com.example.streitpatience.AiAction
import com.example.streitpatience.Game
import com.example.streitpatience.foundationSlotOk
import com.example.streitpatience.isSource

/** Zentrale, reihenfolgetreue Generierung legaler Karten-Züge. */
internal interface LegalMoveGenerator {
    fun cardMoves(game: Game): List<AiAction.CardMove>
}

internal class GameLegalMoveGenerator : LegalMoveGenerator {
    override fun cardMoves(game: Game): List<AiAction.CardMove> = buildList {
        for (from in game.allPiles) {
            if (!game.isSource(from)) continue
            for (to in game.allPiles) {
                if (from === to) continue
                if (game.canMove(from, to) && foundationSlotOk(game, from.top, to)) {
                    add(AiAction.Play(from, to))
                }
            }
        }
        if (game.rules.sequenceMovesEnabled) {
            for (from in game.tableau) {
                // Einzelkarten laufen über Play; Folgen beginnen wie bisher
                // nur ab mindestens zwei Karten.
                for (startIndex in 0 until from.cards.lastIndex) {
                    for (to in game.tableau) {
                        if (to === from) continue
                        if (game.canMoveSequence(from, startIndex, to)) {
                            add(AiAction.PlaySequence(from, startIndex, to))
                        }
                    }
                }
            }
        }
    }
}
