package com.example.streitpatience

/**
 * Einfacher Computergegner für den Einzelspieler-Modus.
 * Spielt standardmäßig als Spieler 1 (Schwarz).
 *
 * Die KI bewertet alle möglichen Züge und wählt den besten:
 * 1. Tableau-Karte auf den Ass-Stapel (100 Punkte)
 * 2. Eigene Karte (Hand/Dreizehner) auf den Ass-Stapel (99 Punkte)
 * 3. Eigene Karte auf einen gegnerischen Stapel – "Streit" (90 Punkte)
 * 4. Tableau-Karte auf einen gegnerischen Stapel – "Streit" (89 Punkte)
 * 5. Freistelle auf dem Tableau erschaffen durch Umsortierung (80 Punkte)
 * 6. Eigene Karte ins belegte Tableau (70 Punkte)
 * 7. Eigene Karte auf eine leere Tableau-Freistelle (69 Punkte)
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

        if (BuildConfig.DEBUG) GameLog.add("KI chooseAction: bestMove suchen (player=$player)")
        val move = bestMove(game)
        if (BuildConfig.DEBUG) GameLog.add("KI chooseAction: bestMove fertig")
        if (BuildConfig.DEBUG) {
            if (move != null) {
                GameLog.add("KI wählt: ${GameLog.pile(move.from)} -> ${GameLog.pile(move.to)} " +
                    "(Score ${scoreMove(game, move.from, move.to)})")
            } else {
                GameLog.add("KI: kein bestMove, Fallback. Hand=${GameLog.pile(game.hands[player])} " +
                    "Waste=${GameLog.pile(game.wastes[player])}")
            }
        }
        move?.let { return it }

        val hand = game.hands[player]
        val top = hand.top
        if (top != null && !top.faceUp) {
            if (BuildConfig.DEBUG) GameLog.add("KI deckt Handkarte auf: ${GameLog.card(top)}")
            return AiAction.TapHand
        }
        if (top != null) {
            if (BuildConfig.DEBUG) GameLog.add("KI legt Handkarte ab (Zugende): ${GameLog.card(top)}")
            return AiAction.Play(hand, game.wastes[player])
        }
        if (game.wastes[player].cards.isNotEmpty()) {
            if (BuildConfig.DEBUG) GameLog.add("KI nimmt Ablage zurück")
            return AiAction.TapHand
        }
        if (BuildConfig.DEBUG) GameLog.add("KI gibt Zug ab")
        return AiAction.TapHand
    }

    /**
     * Führt genau eine Aktion der KI aus.
     * @return false, wenn keine Aktion möglich war
     */
    fun executeNext(game: Game): Boolean {
        if (BuildConfig.DEBUG) GameLog.add("KI executeNext: chooseAction aufrufen (currentPlayer=${game.currentPlayer})")
        val action = chooseAction(game)
        if (BuildConfig.DEBUG) GameLog.add("KI executeNext: action=${when (action) { is AiAction.Play -> "Play(${GameLog.pile(action.from)} -> ${GameLog.pile(action.to)})"; AiAction.TapHand -> "TapHand"; AiAction.None -> "None" }}")
        return when (action) {
            is AiAction.Play -> {
                if (BuildConfig.DEBUG) GameLog.add("KI executeNext: game.move starten")
                val ok = game.move(action.from, action.to)
                if (BuildConfig.DEBUG) GameLog.add("KI executeNext: game.move Ergebnis=$ok")
                if (!ok && BuildConfig.DEBUG) {
                    GameLog.add("KI-Fehler: move(${GameLog.pile(action.from)} -> ${GameLog.pile(action.to)}) abgelehnt")
                }
                ok
            }
            is AiAction.TapHand -> {
                if (BuildConfig.DEBUG) GameLog.add("KI executeNext: tapHand starten")
                game.tapHand(game.hands[player])
                if (BuildConfig.DEBUG) GameLog.add("KI executeNext: tapHand fertig")
                true
            }
            AiAction.None -> {
                if (BuildConfig.DEBUG) GameLog.add("KI executeNext: None -> false")
                false
            }
        }
    }

    /**
     * Spielt den kompletten Zug der KI, bis der Spielerwechsel oder
     * das Spielende eintritt.
     * @return Anzahl der ausgeführten Aktionen
     */
    fun takeTurn(game: Game, maxActions: Int = 128): Int {
        if (BuildConfig.DEBUG) GameLog.add("KI takeTurn: Start (player=$player, currentPlayer=${game.currentPlayer})")
        var actions = 0
        try {
            while (actions < maxActions && game.currentPlayer == player && !game.isGameOver()) {
                if (BuildConfig.DEBUG) GameLog.add("KI takeTurn: Schleife actions=$actions")
                if (!executeNext(game)) {
                    if (BuildConfig.DEBUG) GameLog.add("KI takeTurn: executeNext=false -> break")
                    break
                }
                actions++
            }
            if (BuildConfig.DEBUG) GameLog.add("KI takeTurn: Ende actions=$actions gameOver=${game.isGameOver()} currentPlayer=${game.currentPlayer}")
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                GameLog.add("KI-Fehler nach Zugbeginn (actions=$actions): ${e.message ?: e.javaClass.simpleName}")
            }
            throw e
        }
        return actions
    }

    /** Bester vorhandener Zug über der Mindestpunktzahl, sonst null. */
    private fun bestMove(game: Game): AiAction.Play? {
        if (BuildConfig.DEBUG) GameLog.add("KI bestMove: allPiles=${game.allPiles.size} scanne...")
        var best: AiAction.Play? = null
        var bestScore = MIN_MOVE_SCORE
        var geprueft = 0
        var gueltig = 0
        for (from in game.allPiles) {
            if (!game.isSource(from)) {
                if (BuildConfig.DEBUG) GameLog.add("KI bestMove: ${GameLog.pile(from)} keine Quelle, übersprungen")
                continue
            }
            for (to in game.allPiles) {
                if (from === to) continue
                geprueft++
                val score = scoreMove(game, from, to)
                if (score > 0) gueltig++
                if (BuildConfig.DEBUG && score > 0) {
                    GameLog.add("KI bestMove: ${GameLog.pile(from)} -> ${GameLog.pile(to)} Score=$score")
                }
                if (score > bestScore) {
                    bestScore = score
                    best = AiAction.Play(from, to)
                    if (BuildConfig.DEBUG) GameLog.add("KI bestMove: neuer Bestwert Score=$score (${GameLog.pile(from)} -> ${GameLog.pile(to)})")
                }
            }
        }
        if (BuildConfig.DEBUG) GameLog.add("KI bestMove: fertig geprueft=$geprueft gueltig=$gueltig best=${best?.let { "${GameLog.pile(it.from)} -> ${GameLog.pile(it.to)} Score=$bestScore" } ?: "null"}")
        return best
    }

    private fun scoreMove(game: Game, from: Pile, to: Pile): Int {
        if (!game.canMove(from, to)) return 0
        val ownSource = (from.type == PileType.HAND || from.type == PileType.RESERVE) &&
            from.owner == player
        val fromTableau = from.type == PileType.TABLEAU
        // "Gegnerischer Stapel" = gegnerische Ablage oder gegnerischer Dreizehner
        // (owner 0 bei player=1). Tableau hat owner=-1 und zählt nicht als Angriff.
        val toOpponent = to.owner >= 0 && to.owner != player
        return when {
            fromTableau && to.type == PileType.FOUNDATION -> 100
            ownSource && to.type == PileType.FOUNDATION -> 99
            ownSource && toOpponent -> 90
            fromTableau && toOpponent -> 89
            // Zusätzliche Freistelle auf dem Tableau erschaffen: Ziel ist leer,
            // Quelle hat nur die eine Karte und ist danach ebenfalls leer
            fromTableau && to.type == PileType.TABLEAU && to.top != null && from.cards.size == 1 -> 80
            ownSource && to.type == PileType.TABLEAU && to.top != null -> 70
            ownSource && to.type == PileType.TABLEAU && to.top == null -> 69
            else -> 0
        }
    }

    companion object {
        /** Nur Züge ab dieser Punktzahl werden ausgeführt; alles darunter
         * (z. B. Tableau-Umsortierungen) lohnt sich nicht. */
        private const val MIN_MOVE_SCORE = 30
    }
}
