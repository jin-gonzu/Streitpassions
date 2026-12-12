package com.example.streitpatience

/**
 * Konfigurierbare Hausregeln (aus der Einstellungen-Aktivität).
 * Standardwerte entsprechen dem Verhalten der Vollregeln:
 * Stopp-Regel aktiv, keine erzwungene Zugreihenfolge, Handkarte frei.
 */
data class GameRules(
    /** "Stopp!"-Regel: Der Gegner darf Stopp rufen, wenn beim Zugwechsel ein Pflichtzug (Ass-Stapel) übersehen wurde. */
    val stoppRuleEnabled: Boolean = true,
    /** Zugpriorisierung erzwingen: Züge sind nur in der Reihenfolge Dreizehner → Ass-Stapel → Tableau → Waste erlaubt. */
    val movePriorityEnforced: Boolean = false,
    /** Handkarten-Regel: Eine aufgedeckte Handkarte mit gültigem Zug muss sofort gespielt werden. */
    val handCardRule: HandCardRuleOption = HandCardRuleOption.FREE,
    /** Kartenfolgen verschieben: Eine gültige Reihe im Tableau darf gemeinsam gezogen werden. */
    val sequenceMovesEnabled: Boolean = true,
) {
    /**
     * Hausregel-Prüfung, die zusätzlich zu Game.baseCanMove() läuft.
     * Nutzt bewusst nur baseCanMove() (nie canMove()), damit keine Rekursion entsteht.
     */
    fun allowsMove(game: Game, from: Pile, to: Pile): Boolean {
        if (movePriorityEnforced && hasHigherPriorityMove(game, from, to)) return false
        if (handCardRule == HandCardRuleOption.MUST_PLAY) {
            val hand = game.hands[game.currentPlayer]
            if (handCardMustBePlayed(game)) {
                // Solange die aufgedeckte Handkarte spielbar ist, darf nur diese
                // Karte gespielt werden – und nicht auf den eigenen Waste gelegt
                // werden (die Ablage beendet den Zug und ist nur bei unspielbarer
                // Karte zulässig).
                if (from !== hand) return false
                if (to === game.wastes[game.currentPlayer]) return false
            }
        }
        return true
    }

    /**
     * true, wenn es neben dem Kandidatenzug (from → to) einen Basis-zulässigen
     * Zug mit höherer Priorität gibt (Dreizehner → Ass-Stapel → Tableau → Waste).
     */
    private fun hasHigherPriorityMove(game: Game, from: Pile, to: Pile): Boolean {
        val candidate = priorityOf(from, to) ?: return false
        for (source in game.allPiles) {
            if (!game.isSource(source)) continue
            for (target in game.allPiles) {
                if (target === source || !game.baseCanMove(source, target)) continue
                val priority = priorityOf(source, target) ?: continue
                if (priority.order < candidate.order) return true
            }
        }
        return false
    }

    /** Klassifiziert die Zugpriorität analog zu Game.movePriority (ohne Gültigkeitsprüfung). */
    private fun priorityOf(from: Pile, to: Pile): MovePriority? {
        val card = from.top ?: return null
        return when {
            card.rank == 13 -> MovePriority.DREIZEHNER
            to.type == PileType.FOUNDATION -> MovePriority.ASS_STAPEL
            to.type == PileType.TABLEAU -> MovePriority.TABLEAU
            else -> MovePriority.WASTE
        }
    }

    /**
     * true, wenn die oberste, aufgedeckte Handkarte des aktuellen Spielers einen
     * Basis-zulässigen Zug auf ein echtes Ziel hat. Die Ablage auf den eigenen
     * Waste zählt dabei nicht als "spielen" – sonst wäre die Methode immer true,
     * sobald eine Handkarte offen liegt.
     */
    private fun handCardMustBePlayed(game: Game): Boolean {
        val player = game.currentPlayer
        val hand = game.hands[player]
        val card = hand.top ?: return false
        if (!card.faceUp) return false
        return game.allPiles.any {
            it !== hand && it !== game.wastes[player] && game.baseCanMove(hand, it)
        }
    }
}

/** Behandlung einer aufgedeckten Handkarte. */
enum class HandCardRuleOption {
    /** Aufgedeckte Handkarte darf liegen bleiben (Standard). */
    FREE,
    /**
     * Offizielle Streitpatience-Regel: Eine aufgedeckte Handkarte muss sofort
     * gespielt werden, wenn sie einen gültigen Zug hat. Solange das der Fall
     * ist, sind nur Züge mit dieser Karte erlaubt und die Ablage auf den
     * eigenen Waste ist gesperrt. Erst wenn die Karte nirgendwo spielbar ist,
     * darf sie auf den eigenen Waste gelegt werden (Zug endet).
     */
    MUST_PLAY
}
