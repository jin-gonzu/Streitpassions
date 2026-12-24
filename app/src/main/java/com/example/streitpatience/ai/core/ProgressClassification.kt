package com.example.streitpatience.ai.core

import com.example.streitpatience.AiAction
import com.example.streitpatience.Game
import com.example.streitpatience.Pile
import com.example.streitpatience.PileType
import com.example.streitpatience.baseCanMove
import com.example.streitpatience.hasVisibleFollowUpCardForEmptyTableau

/**
 * Fortschrittsklasse einer Aktion aus Sicht des Spielers am Zug.
 *
 * Bewusst klein und verständlich gehalten. Aktuell nutzt diese Definition die
 * Simulations-Diagnose (AiVsAiSimulationTest); die lernfreundliche
 * [com.example.streitpatience.ai.policy.EasyPolicy] bleibt unverändert.
 *
 * - [FOUNDATION]: Zug auf einen Ass-Stapel.
 * - [REST_REDUCTION]: Eine eigene Restkarte (Hand/Ablage/Dreizehner) verlässt
 *   ihren Stapel auf ein anderes Ziel als die eigene Ablage – das reduziert
 *   die Restkartenzahl (Hand + Ablage + Dreizehner) um eins und damit direkt
 *   die Siegbedingung. Streit-Züge auf Gegnstapel zählen ebenfalls dazu.
 * - [REVEAL]: Eine verdeckte Karte wird aufgedeckt (freie Aktion TapHand/
 *   TapReserve oder ein Tableau-Zug, der eine verdeckte Karte freilegt).
 * - [FOLLOW_UP]: Tableau-Umsortierung mit sofort erkennbarem Folgefortschritt
 *   (freigelegte Karte hat ein Ass-Stapel-/Tableau-Ziel oder die geleerte
 *   Spalte nimmt eine eigene sichtbare Hand-/Dreizehner-Spitze auf).
 * - [NONE]: kein erkannter Fortschritt (z. B. Parken auf der eigenen Ablage,
 *   Ablage-Wenden, PASS, reine Slot-Schieberei).
 */
internal enum class ProgressKind {
    FOUNDATION,
    REST_REDUCTION,
    REVEAL,
    FOLLOW_UP,
    NONE
}

/** Zentrale Fortschrittsbewertung für die Simulations-Diagnose. */
internal object ProgressClassifier {

    /** Klassifiziert eine beliebige KI-Aktion; [player] muss der Spieler am Zug sein. */
    fun classifyAction(game: Game, player: Int, action: AiAction): ProgressKind = when (action) {
        is AiAction.CardMove -> classifyCardMove(game, player, action)
        AiAction.TapReserve ->
            if (game.reserves[player].top?.faceUp == false) ProgressKind.REVEAL else ProgressKind.NONE
        AiAction.TapHand -> classifyTapHand(game, player)
        AiAction.None -> ProgressKind.NONE
    }

    private fun classifyTapHand(game: Game, player: Int): ProgressKind {
        val hand = game.hands[player]
        // Aufdecken einer verdeckten Handkarte ist Fortschritt; Wenden der
        // Ablage und PASS nicht (Hand-/Ablage-Zyklen ohne Restabbau).
        return if (hand.top?.faceUp == false) ProgressKind.REVEAL else ProgressKind.NONE
    }

    /** Klassifiziert einen legalen Karten-Zug; [player] muss der Spieler am Zug sein. */
    fun classifyCardMove(game: Game, player: Int, move: AiAction.CardMove): ProgressKind {
        val from = move.from
        val to = move.to
        if (to.type == PileType.FOUNDATION) return ProgressKind.FOUNDATION

        val ownRestSource = from === game.hands[player] ||
            from === game.wastes[player] ||
            from === game.reserves[player]
        // Parken auf der eigenen Ablage reduziert die Restkartenzahl nicht.
        if (ownRestSource && to !== game.wastes[player]) return ProgressKind.REST_REDUCTION

        if (from.type == PileType.TABLEAU) {
            val keepCount = when (move) {
                is AiAction.Play -> from.cards.size - 1
                is AiAction.PlaySequence -> move.startIndex
            }
            if (keepCount <= 0) {
                // Die Quell-Spalte wird leer: Rückt eine eigene sichtbare
                // Hand-/Dreizehner-Spitze nach, ist das ein Folgefortschritt.
                return if (hasVisibleFollowUpCardForEmptyTableau(game, player)) {
                    ProgressKind.FOLLOW_UP
                } else {
                    ProgressKind.NONE
                }
            }
            val exposed = from.cards[keepCount - 1]
            if (!exposed.faceUp) return ProgressKind.REVEAL
            // Hat die freigelegte Karte sofort ein produktives Ziel?
            val source = Pile(PileType.TABLEAU).apply { cards.add(exposed) }
            val hasFoundationTarget = exposed.rank == 1 ||
                game.foundations.any { game.baseCanMove(source, it) }
            val hasTableauTarget = game.tableau.any {
                it !== from && it !== to && it.top != null && game.baseCanMove(source, it)
            }
            if (hasFoundationTarget || hasTableauTarget) return ProgressKind.FOLLOW_UP
        }
        return ProgressKind.NONE
    }

    /**
     * Alle legalen, sinnvollen Aktionen des Spielers am Zug: Karten-Züge nach
     * [GameLegalMoveGenerator] plus die freien Aktionen, die der Spielstand
     * hergibt (Reserve aufdecken, Hand aufdecken, Ablage wenden, PASS).
     * Bewusst keine No-ops (z. B. TapHand bei offener Handkarte) und kein
     * Zudecken offener Dreizehner-Karten – legal, aber nie sinnvoll.
     */
    fun legalAlternatives(game: Game, player: Int): List<AiAction> {
        val actions = mutableListOf<AiAction>()
        actions.addAll(GameLegalMoveGenerator().cardMoves(game))
        if (game.reserves[player].top?.faceUp == false) actions.add(AiAction.TapReserve)
        val hand = game.hands[player]
        when {
            hand.top?.faceUp == false -> actions.add(AiAction.TapHand) // Aufdecken
            hand.cards.isEmpty() -> actions.add(AiAction.TapHand) // Wenden oder PASS
        }
        return actions
    }

    /** Legale Alternativen mit erkanntem Fortschritt (Klasse != [ProgressKind.NONE]). */
    fun progressAlternatives(game: Game, player: Int): List<AiAction> =
        legalAlternatives(game, player).filter {
            classifyAction(game, player, it) != ProgressKind.NONE
        }

    /**
     * True, wenn das Ziel der Aktion im friedlichen Wertebereich der
     * lernfreundlichen Policy liegt (kein Streit auf einen Gegnstapel,
     * keine eigene Ablage/Hand als Ziel). Freie Aktionen gelten als friedlich.
     */
    fun isPeacefulTarget(player: Int, action: AiAction): Boolean = when (action) {
        is AiAction.CardMove -> {
            val to = action.to
            (to.owner < 0 || to.owner == player) &&
                to.type != PileType.WASTE && to.type != PileType.HAND
        }
        else -> true
    }
}
