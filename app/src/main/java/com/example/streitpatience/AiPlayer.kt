package com.example.streitpatience

/**
 * Einfacher Computergegner für den Einzelspieler-Modus.
 * Spielt standardmäßig als Spieler 1 (Schwarz).
 *
 * Die KI bewertet alle möglichen Züge und wählt den besten:
 * 1. Eigene Karte (Hand/Dreizehner) auf den Ass-Stapel (100 Punkte)
 * 2. Eigene Karte auf einen gegnerischen Stapel – "Streit" (90 Punkte)
 * 3. Eigene Karte ins Tableau (70 Punkte)
 * 4. Beliebige Tableau-Karte auf den Ass-Stapel (50 Punkte)
 *
 * Gibt es keinen bewerteten Zug mehr, deckt die KI ihre Handkarte auf
 * (und spielt sie bei einer Gelegenheit) oder legt sie auf die eigene
 * Ablage, wodurch der Zug endet. Sind Hand und Ablage leer, wird der
 * Zug abgegeben.
 *
 * Reine Kotlin-Logik ohne Android-Abhängigkeiten, damit sie in
 * Unit-Tests vollständige Züge spielen kann.
 */
sealed interface AiAction {
    data class Play(val from: Pile, val to: Pile) : AiAction
    data object TapHand : AiAction
    data object None : AiAction
}

class AiPlayer(private val player: Int = 1) {

    /**
     * Wählt die nächste Aktion der KI aus, ohne sie auszuführen.
     * Gibt [AiAction.None] zurück, wenn das Spiel vorbei ist oder
     * die KI gar nicht am Zug ist.
     */
    fun chooseAction(game: Game): AiAction {
        if (game.isGameOver() || game.currentPlayer != player) return AiAction.None

        bestMove(game)?.let { return it }

        val hand = game.hands[player]
        val top = hand.top
        if (top != null && !top.faceUp) return AiAction.TapHand          // Karte aufdecken
        if (top != null) return AiAction.Play(hand, game.wastes[player]) // Zug beenden
        if (game.wastes[player].cards.isNotEmpty()) return AiAction.TapHand // Ablage zurücknehmen
        return AiAction.TapHand                                          // Zug abgeben
    }

    /**
     * Führt genau eine Aktion der KI aus.
     * @return false, wenn keine Aktion möglich war
     */
    fun executeNext(game: Game): Boolean = when (val action = chooseAction(game)) {
        is AiAction.Play -> game.move(action.from, action.to)
        is AiAction.TapHand -> {
            game.tapHand(game.hands[player])
            true
        }
        AiAction.None -> false
    }

    /**
     * Spielt den kompletten Zug der KI, bis der Spielerwechsel oder
     * das Spielende eintritt.
     * @return Anzahl der ausgeführten Aktionen
     */
    fun takeTurn(game: Game, maxActions: Int = 128): Int {
        var actions = 0
        while (actions < maxActions && game.currentPlayer == player && !game.isGameOver()) {
            if (!executeNext(game)) break
            actions++
        }
        return actions
    }

    /** Bester vorhandener Zug über der Mindestpunktzahl, sonst null. */
    private fun bestMove(game: Game): AiAction.Play? {
        var best: AiAction.Play? = null
        var bestScore = MIN_MOVE_SCORE
        for (from in game.allPiles) {
            if (!game.isSource(from)) continue
            for (to in game.allPiles) {
                if (from === to) continue
                val score = scoreMove(game, from, to)
                if (score > bestScore) {
                    bestScore = score
                    best = AiAction.Play(from, to)
                }
            }
        }
        return best
    }

    private fun scoreMove(game: Game, from: Pile, to: Pile): Int {
        if (!game.canMove(from, to)) return 0
        val ownSource = (from.type == PileType.HAND || from.type == PileType.RESERVE) &&
            from.owner == player
        return when {
            ownSource && to.type == PileType.FOUNDATION -> 100
            // Angriff: Karte auf gegnerische Ablage oder Dreizehner
            ownSource && to.owner != player -> 90
            ownSource && to.type == PileType.TABLEAU -> 70
            to.type == PileType.FOUNDATION -> 50
            else -> 0
        }
    }

    companion object {
        /** Nur Züge ab dieser Punktzahl werden ausgeführt; alles darunter
         * (z. B. Tableau-Umsortierungen) lohnt sich nicht. */
        private const val MIN_MOVE_SCORE = 30
    }
}
