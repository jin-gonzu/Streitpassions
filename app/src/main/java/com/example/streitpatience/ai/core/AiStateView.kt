package com.example.streitpatience.ai.core

import com.example.streitpatience.Game
import com.example.streitpatience.GameRules
import com.example.streitpatience.Pile

/**
 * Lese-Sicht einer Policy auf den Spielstand.
 *
 * Zunächst bewusst Full-State, damit die bestehende HARD-Planung ihr
 * Verhalten nicht durch eine versteckte Informationsänderung verliert.
 * EasyPolicy wertet nur legale Aktionen und offene Zuginformationen aus.
 * Eine stärkere Maskierung gegnerischer Karten ist ein separater Schritt.
 */
internal interface AiStateView {
    val game: Game
    val currentPlayer: Int get() = game.currentPlayer
    val rules: GameRules get() = game.rules
    val piles: List<Pile> get() = game.allPiles

    fun positionKey(): String = PositionHistory.stateKey(game)

    fun snapshot(): StateSnapshot = StateSnapshot.of(game)
}

internal class GameAiView(override val game: Game) : AiStateView
