package com.example.streitpatience.ai.core

import com.example.streitpatience.Game

/** Kopierbarer Suchzustand mit exakt der bisherigen Serialisierungs-Semantik. */
internal class StateSnapshot private constructor(override val game: Game) : AiStateView {
    companion object {
        fun of(source: Game): StateSnapshot = ofJson(source.serialize())

        fun ofJson(json: String): StateSnapshot = StateSnapshot(
            Game.emptyState().apply { deserialize(json) }
        )
    }

    override fun snapshot(): StateSnapshot = of(game)
}
