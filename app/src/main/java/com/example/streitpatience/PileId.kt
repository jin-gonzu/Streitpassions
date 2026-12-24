package com.example.streitpatience

/** Stabile Identität eines Stapels über die feste Reihenfolge in [Game.allPiles]. */
@JvmInline
value class PileId(val index: Int) {
    fun resolve(game: Game): Pile {
        require(index in game.allPiles.indices) { "Ungültiger PileId-Index: $index" }
        return game.allPiles[index]
    }

    companion object {
        fun of(game: Game, pile: Pile): PileId {
            if (pile.slot >= 0) {
                require(pile.slot in game.allPiles.indices) { "Ungültiger Stapel-Slot: ${pile.slot}" }
                val target = game.allPiles[pile.slot]
                require(target.type == pile.type && target.owner == pile.owner) {
                    "Stapel-Slot passt nicht zum Zielspiel: ${pile.type}/${pile.owner}"
                }
                return PileId(pile.slot)
            }
            val index = game.allPiles.indexOf(pile)
            require(index >= 0) { "Stapel gehört nicht zum Spiel: ${pile.type}/${pile.owner}" }
            return PileId(index)
        }
    }
}

internal fun AiAction.CardMove.fromId(game: Game): PileId = PileId.of(game, from)
internal fun AiAction.CardMove.toId(game: Game): PileId = PileId.of(game, to)
