package com.example.streitpatience

/**
 * Loop-Schutz: Kompakter Schlüssel des Brettzustands – alle Stapel in
 * fester Reihenfolge mit allen Karten (Farbe, Rang, Besitzer, Offenheit).
 */
internal fun boardKey(game: Game): String =
    game.allPiles.joinToString(";") { pileKey(it.type, it.owner, it.cards) }

/**
 * Schlüssel für die Zugreihenfolge-Planung: Brettzustand plus Hausregeln –
 * ändert sich eines von beiden (z. B. Regelwechsel in den Einstellungen),
 * wird die geplante Folge verworfen und neu geplant.
 */
internal fun planStateKey(game: Game): String =
    boardKey(game) + "|" + game.rules.toJson().toString()

/**
 * Loop-Schutz: Schlüssel des Brettzustands nach dem Kandidatenzug [move],
 * ohne den Spielzustand zu verändern – die bewegten Karten werden aus dem
 * Quell-Schlüssel entfernt und an den Ziel-Schlüssel angehängt.
 */
internal fun boardKeyAfterMove(game: Game, move: AiAction.CardMove): String {
    val fromIndex = game.allPiles.indexOf(move.from)
    val toIndex = game.allPiles.indexOf(move.to)
    if (fromIndex < 0 || toIndex < 0) return boardKey(game)
    val from = game.allPiles[fromIndex]
    val to = game.allPiles[toIndex]
    val keepCount = when (move) {
        is AiAction.Play -> from.cards.size - 1
        is AiAction.PlaySequence -> move.startIndex
    }
    val fromKey = pileKey(from.type, from.owner, from.cards.subList(0, keepCount))
    val toKey = pileKey(
        to.type, to.owner,
        to.cards + from.cards.subList(keepCount, from.cards.size)
    )
    return game.allPiles.mapIndexed { i, pile ->
        when (i) {
            fromIndex -> fromKey
            toIndex -> toKey
            else -> pileKey(pile.type, pile.owner, pile.cards)
        }
    }.joinToString(";")
}

private fun pileKey(type: PileType, owner: Int, cards: List<Card>): String =
    type.ordinal.toString() + ":" + owner + "[" +
        cards.joinToString(",") {
            "${it.suit.ordinal}.${it.rank}.${it.owner}.${if (it.faceUp) '1' else '0'}"
        } + "]"
