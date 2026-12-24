package com.example.streitpatience.ai.core

import com.example.streitpatience.Game
import com.example.streitpatience.boardKey
import com.example.streitpatience.planStateKey

/** Gemeinsamer Positions- und Loop-Schutz für Policies und Simulationen. */
internal class PositionHistory(
    private val turnStates: MutableSet<String> = mutableSetOf()
) {
    val states: Set<String> get() = turnStates

    fun clear() = turnStates.clear()

    fun record(game: Game): Boolean = turnStates.add(boardKey(game))

    fun isVisited(game: Game): Boolean = boardKey(game) in turnStates

    companion object {
        /** Schlüssel inklusive Spieler- und Stopp-Zustand für Aktionsvergleiche. */
        fun stateKey(game: Game): String =
            planStateKey(game) + "|${game.currentPlayer}|${game.stoppClaimableFor}|${game.stoppHint}"
    }
}
