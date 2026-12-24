package com.example.streitpatience

// ========== Zugpriorisierung (aus Game.kt ausgelagert) ==========

/**
 * Priorisierung von Zügen: DREIZEHNER → ASS_STAPEL → TABLEAU → WASTE.
 * Ein Zug mit niedrigerem [order] muss bevorzugt werden.
 * DREIZEHNER: Zug mit einer Dreizehner-Karte (König, Rang 13).
 * ASS_STAPEL: Zug auf einen Ass-Stapel (Foundation).
 * TABLEAU: Zug auf ein Tableau-Feld.
 * WASTE: Ablage auf den eigenen Waste sowie alle übrigen Ziele
 * (z. B. Gegner-Waste und Gegner-Reserve).
 */
enum class MovePriority(val order: Int) {
    DREIZEHNER(0),
    ASS_STAPEL(1),
    TABLEAU(2),
    WASTE(3)
}

/**
 * Zugpriorisierungs-Heuristiken (aus Game.kt ausgelagert): Bestimmt für den
 * aktuellen Spieler die Priorität einzelner Züge, alle gültigen Züge in
 * Prioritätsordnung (Dreizehner → Ass-Stapel → Tableau → Waste) sowie den
 * besten Zug. Grundlage für die "Stopp!"-Regel, Zug-Hinweise und die KI.
 *
 * Reine Kotlin-Logik ohne Android-Abhängigkeiten; Game behält dünne
 * Delegaten auf diese Funktionen, damit die öffentliche Spiel-API stabil
 * bleibt (Views, Unit-Tests).
 */
object MovePrioritizer {

    /**
     * Klassifiziert die Zugpriorität ohne Gültigkeitsprüfung (reine
     * Heuristik; ohne Karte null).
     */
    fun priorityOf(from: Pile, to: Pile): MovePriority? {
        val card = from.top ?: return null
        return when {
            card.rank == 13 -> MovePriority.DREIZEHNER
            to.type == PileType.FOUNDATION -> MovePriority.ASS_STAPEL
            to.type == PileType.TABLEAU -> MovePriority.TABLEAU
            else -> MovePriority.WASTE
        }
    }

    /**
     * Bestimmt die Priorität eines möglichen Zugs des aktuellen Spielers.
     * Reihenfolge: Dreizehner (König, Rang 13) → Ass-Stapel → Tableau → Waste.
     *
     * @return Priorität des Zugs oder null, wenn der Zug aktuell nicht zulässig ist.
     */
    fun movePriority(game: Game, from: Pile, to: Pile): MovePriority? {
        if (!game.canMove(from, to)) return null
        return priorityOf(from, to)
    }

    /**
     * Alle aktuell gültigen Züge des aktuellen Spielers, nach Priorität
     * sortiert (Dreizehner → Ass-Stapel → Tableau → Waste).
     */
    fun prioritizedMoves(game: Game): List<Pair<Pile, Pile>> {
        val moves = mutableListOf<Pair<Pile, Pile>>()
        for (from in game.allPiles) {
            if (!game.isSource(from)) continue
            for (to in game.allPiles) {
                if (to !== from && movePriority(game, from, to) != null) moves.add(from to to)
            }
        }
        return moves.sortedBy { movePriority(game, it.first, it.second)!!.order }
    }

    /**
     * Der aktuell gültige Zug des aktuellen Spielers mit der höchsten
     * Priorität, oder null, wenn kein Zug möglich ist.
     */
    fun bestMove(game: Game): Pair<Pile, Pile>? = prioritizedMoves(game).firstOrNull()

    /**
     * Prüft, ob der aktuelle Spieler neben dem Kandidatenzug (from → to)
     * einen gültigen Zug mit höherer Priorität hat.
     * Grundlage für die "Stopp!"-Regel und Zug-Hinweise.
     */
    fun hasHigherPriorityMove(game: Game, from: Pile, to: Pile): Boolean {
        val candidate = movePriority(game, from, to) ?: return false
        for (source in game.allPiles) {
            if (!game.isSource(source)) continue
            for (target in game.allPiles) {
                if (target === source) continue
                val priority = movePriority(game, source, target) ?: continue
                if (priority.order < candidate.order) return true
            }
        }
        return false
    }

}
