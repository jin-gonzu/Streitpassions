package com.example.streitpatience

import kotlin.math.abs

enum class Suit(val symbol: String, val isRed: Boolean) {
    HERZ("♥", true), KARO("♦", true), KREUZ("♣", false), PIK("♠", false)
}

/** rank: 1 = Ass ... 11 = Bube, 12 = Dame, 13 = König. owner: 0 = Rot, 1 = Schwarz */
class Card(val suit: Suit, val rank: Int, val owner: Int, var faceUp: Boolean = false) {
    val rankText get() = when (rank) { 1 -> "A"; 11 -> "B"; 12 -> "D"; 13 -> "K"; else -> "$rank" }
}

enum class PileType { HAND, WASTE, RESERVE, TABLEAU, FOUNDATION }

class Pile(val type: PileType, val owner: Int = -1) {
    val cards = mutableListOf<Card>()
    val top get() = cards.lastOrNull()
}

class Game {
    val hands = List(2) { Pile(PileType.HAND, it) }
    val wastes = List(2) { Pile(PileType.WASTE, it) }
    val reserves = List(2) { Pile(PileType.RESERVE, it) }   // Dreizehner-Stapel
    val tableau = List(8) { Pile(PileType.TABLEAU) }        // 0-3 links, 4-7 rechts
    val foundations = List(8) { Pile(PileType.FOUNDATION) } // Ass-Stapel
    val allPiles = hands + wastes + reserves + tableau + foundations

    var currentPlayer = 0
        private set
    var winner: Int? = null
        private set

    init { newGame() }

    fun newGame() {
        allPiles.forEach { it.cards.clear() }
        for (p in 0..1) {
            val deck = Suit.values()
                .flatMap { s -> (1..13).map { Card(s, it, p) } }
                .shuffled().toMutableList()
            repeat(13) { reserves[p].cards.add(deck.removeAt(0)) }
            reserves[p].top?.faceUp = true
            val firstRow = if (p == 0) 4 else 0
            for (i in firstRow until firstRow + 4) {
                tableau[i].cards.add(deck.removeAt(0).apply { faceUp = true })
            }
            hands[p].cards.addAll(deck)
        }
        // Höhere offene Dreizehner-Karte beginnt
        currentPlayer = if (reserves[1].top!!.rank > reserves[0].top!!.rank) 1 else 0
        winner = null
    }

    fun isSource(pile: Pile): Boolean {
        if (winner != null || pile.top?.faceUp != true) return false
        return when (pile.type) {
            PileType.TABLEAU -> true
            PileType.HAND, PileType.RESERVE -> pile.owner == currentPlayer
            else -> false
        }
    }

    fun canMove(from: Pile, to: Pile): Boolean {
        if (from === to || !isSource(from)) return false
        val card = from.top ?: return false
        val target = to.top
        return when (to.type) {
            PileType.FOUNDATION ->
                if (target == null) card.rank == 1
                else card.suit == target.suit && card.rank == target.rank + 1
            PileType.TABLEAU ->
                target == null ||
                    (card.suit.isRed != target.suit.isRed && card.rank == target.rank - 1)
            PileType.WASTE ->
                if (to.owner == currentPlayer) from.type == PileType.HAND
                else fitsOpponent(card, target)
            PileType.RESERVE -> to.owner != currentPlayer && fitsOpponent(card, target)
            PileType.HAND -> false
        }
    }

    private fun fitsOpponent(card: Card, target: Card?) =
        target != null && target.faceUp && card.suit == target.suit &&
            abs(card.rank - target.rank) == 1

    fun move(from: Pile, to: Pile): Boolean {
        if (!canMove(from, to)) return false
        val endsTurn = to.type == PileType.WASTE && to.owner == currentPlayer
        to.cards.add(from.cards.removeAt(from.cards.lastIndex))
        if (from.type == PileType.RESERVE) from.top?.faceUp = true
        checkWinner()
        if (endsTurn) currentPlayer = 1 - currentPlayer
        return true
    }

    /** Antippen des eigenen Handstapels: Karte aufdecken oder Ablage wenden. */
    fun tapHand(pile: Pile) {
        if (winner != null || pile !== hands[currentPlayer]) return
        val waste = wastes[currentPlayer]
        if (pile.cards.isEmpty()) {
            if (waste.cards.isEmpty()) { currentPlayer = 1 - currentPlayer; return }
            pile.cards.addAll(waste.cards.asReversed())
            pile.cards.forEach { it.faceUp = false }
            waste.cards.clear()
        } else {
            pile.top?.faceUp = true
        }
    }

    private fun checkWinner() {
        val p = currentPlayer
        if (hands[p].top == null && wastes[p].top == null && reserves[p].top == null) winner = p
    }

    /** Prüft, ob das Spiel blockiert ist (kein Spieler kann einen gültigen Zug machen). */
    fun isBlocked(): Boolean {
        if (winner != null) return false
        
        // Temporär currentPlayer für jeden Spieler setzen und prüfen
        val originalPlayer = currentPlayer
        try {
            for (p in 0..1) {
                currentPlayer = p
                // Prüfe alle möglichen Quellen für diesen Spieler
                for (from in allPiles) {
                    if (from.top?.faceUp == true) {
                        val isSource = when (from.type) {
                            PileType.TABLEAU -> true
                            PileType.HAND, PileType.RESERVE -> from.owner == p
                            else -> false
                        }
                        if (isSource) {
                            // Prüfe alle möglichen Ziele
                            for (to in allPiles) {
                                if (from !== to) {
                                    val card = from.top ?: continue
                                    val target = to.top
                                    val canMove = when (to.type) {
                                        PileType.FOUNDATION ->
                                            if (target == null) card.rank == 1
                                            else card.suit == target.suit && card.rank == target.rank + 1
                                        PileType.TABLEAU ->
                                            target == null ||
                                                (card.suit.isRed != target.suit.isRed && card.rank == target.rank - 1)
                                        PileType.WASTE ->
                                            if (to.owner == p) from.type == PileType.HAND
                                            else fitsOpponent(card, target)
                                        PileType.RESERVE -> to.owner != p && fitsOpponent(card, target)
                                        PileType.HAND -> false
                                    }
                                    if (canMove) {
                                        return false // Spieler p kann einen Zug machen
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return true // Kein Spieler kann einen Zug machen
        } finally {
            currentPlayer = originalPlayer
        }
    }
}
