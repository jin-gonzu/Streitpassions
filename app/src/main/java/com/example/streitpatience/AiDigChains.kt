package com.example.streitpatience

import kotlin.math.roundToInt

/**
 * Ausgrab-Ketten der KI (Issue #40, Stufen-Modell Issue #36) –
 * aus AiPlayer.kt ausgelagert (Refactoring Schritt 3c).
 *
 * Bewertet Vorbereitungs-Zuege, die eine Karte freilegen, mit Basis + Faktor ×
 * Score des besten eigenen Folgezugs im selben Zug (Tiefe 1). Die Folgezug-
 * Bewertung kommt ueber [AiOpponentReply.bestReplyScore], die Heuristiken
 * (exposedCardHasImmediateTarget, hasProductiveTarget, sitsOnFittingPredecessor,
 * freistellenCandidates) liegen in AiHeuristics.kt.
 *
 * Zustand (player, difficulty) und die Gegenzug-Bewertung kommen per
 * Konstruktor von AiPlayer.
 */
internal class AiDigChains(
    val player: Int,
    private val difficulty: AiDifficulty,
    private val opponentReply: AiOpponentReply
) {
    /**
     * Issue #40 (Ausgrab-Kette): Kettenwert eines Vorbereitungs-Zugs – eines
     * einzelnen Tableau→Tableau-Zugs, dessen Quellstapel danach noch Karten
     * hält (from.cards.size > 1) und somit eine Karte freilegt. Solche Züge
     * bleiben in scoreMove() mit 0 Punkten unter der Mindestpunktzahl; hier
     * bekommen sie stattdessen Basis + Faktor × Score des besten eigenen
     * Folgezug im selben Zug: Der Zug wird wie in rankByOpponentReply()
     * (Issue #31) auf einer Zustandskopie (serialize/deserialize) ausgeführt
     * und danach der stärkste eigene Zug bewertet (bestReplyScore für die
     * KI selbst, Tiefe 1). Die Greedy-Schleife in takeTurn() zieht die
     * Restkette danach automatisch.
     *
     * Stufen (Issue #36-Modell): HARD bewertet Ausgrab-Ketten regulär (voller
     * Faktor – ein 100er-Folgezug hebt den Vorbereitungs-Zug auf 85, zwischen
     * Freistelle 80 und Streit 89). MEDIUM nutzt dieselbe Prüfung nur als
     * Notausgang, wenn kein regulärer Zug mehr bewertet ist; EASY gräbt nie.
     * Die Beschränkung verhindert, dass MEDIUM durch beliebige Umsortierungen
     * Shuffle-Oszillationen füttert.
     *
     * Auf-0-abgewertete Züge aus #30/#32/#34 können durch den Kettenwert
     * nicht wiederbelebt werden, mit einer HARD-Ausnahme für Reserve →
     * Freistelle mit nachweisbarer Freistellen-Folge (#30). Die übrigen
     * Abwertungen bleiben unverändert (eigene Karte auf gegnerischen
     * Dreizehner, Freistelle ohne Folgekarte).
     *
     * @return Effektiver Score des Zugs oder 0 (kein Kettenwert)
     */
    fun digChainScore(game: Game, from: Pile, to: Pile): Int {
        // Nur HARD bewertet Ausgrab-Ketten regulär. MEDIUM bekommt unten einen
        // separaten Notausgang, damit seine normale Zugauswahl unverändert bleibt.
        if (difficulty != AiDifficulty.HARD) return 0
        return chainScore(game, from, to, DIG_CHAIN_FACTOR)
    }

    /**
     * MEDIUM-Notausgang gegen vermeidbare Blockaden: Wie bei HARD wird ein
     * Vorbereitungszug nur mit einem nachweisbaren bewerteten Folgezug belohnt.
     * AiPlayer ruft diese Bewertung ausschließlich auf, wenn zuvor kein
     * regulärer Kandidat gefunden wurde. So wird nicht bei jeder freien
     * Umsortierung gegraben und das Risiko von Shuffle-Oszillationen bleibt klein.
     */
    fun mediumEscapeScore(game: Game, from: Pile, to: Pile): Int {
        if (difficulty != AiDifficulty.MEDIUM) return 0
        return chainScore(game, from, to, DIG_CHAIN_FACTOR_MEDIUM)
    }

    /** Gemeinsame Kettenbewertung; der Faktor steuert die Stufengewichtung. */
    private fun chainScore(game: Game, from: Pile, to: Pile, factor: Double): Int {
        if (from.type == PileType.RESERVE && to.type == PileType.TABLEAU && to.top == null) {
            return reserveSetupChainScore(game, from, to, factor)
        }
        if (from.type != PileType.TABLEAU || to.type != PileType.TABLEAU) return 0
        if (from.cards.size <= 1 || !game.canMove(from, to)) return 0
        // Vorrang: Freistellen-Kette – lohnt es sich, den Stapel ganz zu leeren?
        val freeSlotScore = freeSlotChainScore(game, from)
        if (freeSlotScore > 0) {
            if (BuildConfig.DEBUG) {
                GameLog.add("KI #40: Freistellen-Kette ${GameLog.pile(from)} in ${from.cards.size} Zügen (Score $freeSlotScore)")
            }
            return freeSlotScore
        }
        // Prefilter (Performance – bestMove() läuft im KI-Zug auf dem
        // UI-Thread-Pfad, aiStep): Ohne sofortiges Ziel der freigelegten
        // Karte kann die Simulation keinen bewerteten Folgezug finden.
        if (!exposedCardHasImmediateTarget(game, from, player)) return 0
        val fromIndex = game.allPiles.indexOf(from)
        val toIndex = game.allPiles.indexOf(to)
        if (fromIndex < 0 || toIndex < 0) return 0
        val sim = Game.emptyState()
        sim.deserialize(game.serialize())
        val previousMuted = GameLog.muted
        GameLog.muted = true
        val moved = try {
            sim.move(sim.allPiles[fromIndex], sim.allPiles[toIndex])
        } finally {
            GameLog.muted = previousMuted
        }
        if (!moved) return 0
        val followUp = opponentReply.bestReplyScore(sim, player)
        if (followUp <= 0) return 0
        val score = (DIG_CHAIN_BASE + followUp * factor).roundToInt()
        if (BuildConfig.DEBUG) {
            GameLog.add("KI #40: Vorbereitung ${GameLog.pile(from)} -> ${GameLog.pile(to)} " +
                "freilegt Folgezug Score=$followUp (Kettenwert $score)")
        }
        return score
    }

    /**
     * Look-ahead für Reserve → leere Freistelle. Die Issue-#30-Abwertung
     * verhindert sonst genau den Vorbereitungszug, der eine produktive
     * Freistellen-Folge ermöglicht. Belohnt wird nur die vollständige Folge:
     * Eine einzelne Tableau-Karte muss auf die bewegte Reserve-Karte passen
     * (dadurch entsteht eine neue Freistelle), und danach muss noch ein
     * bewerteter Zug möglich sein. Ohne diese Fortsetzung bleibt der Zug 0.
     */
    private fun reserveSetupChainScore(game: Game, from: Pile, to: Pile, factor: Double): Int {
        val card = from.top ?: return 0
        if (card.owner == player || !sitsOnFittingPredecessor(from, card)) return 0
        if (!game.canMove(from, to)) return 0
        val fromIndex = game.allPiles.indexOf(from)
        val toIndex = game.allPiles.indexOf(to)
        if (fromIndex < 0 || toIndex < 0) return 0

        val previousMuted = GameLog.muted
        GameLog.muted = true
        try {
            val sim = Game.emptyState()
            sim.deserialize(game.serialize())
            if (!sim.move(sim.allPiles[fromIndex], sim.allPiles[toIndex])) return 0
            if (sim.isGameOver() || sim.currentPlayer != player) return 0

            var bestFollowUp = 0
            for (followUp in freistellenCandidates(sim)) {
                val followFromIndex = sim.allPiles.indexOf(followUp.from)
                val followToIndex = sim.allPiles.indexOf(followUp.to)
                if (followFromIndex < 0 || followToIndex < 0) continue
                val followSim = Game.emptyState()
                followSim.deserialize(sim.serialize())
                if (!followSim.move(
                        followSim.allPiles[followFromIndex],
                        followSim.allPiles[followToIndex]
                    )
                ) continue
                if (followSim.isGameOver() || followSim.currentPlayer != player) continue
                bestFollowUp = maxOf(bestFollowUp, opponentReply.bestReplyScore(followSim, player))
            }
            if (bestFollowUp <= 0) return 0
            return (DIG_CHAIN_BASE + bestFollowUp * factor).roundToInt()
        } finally {
            GameLog.muted = previousMuted
        }
    }

    /**
     * Freistellen-Kette: Kann der Tableau-Stapel [from] innerhalb des eigenen
     * Zugs komplett geleert werden, sodass eine Freistelle entsteht?
     *
     * Schneller Negativ-Filter über die unterste Karte: Hat [bottom] kein
     * produktives Ziel (belegtes Tableau, Ass-Stapel, Streit auf Gegner –
     * eine leere Freistelle zählt nicht, die wäre nur ein Tausch), kann der
     * Stapel nicht sinnvoll geleert werden. Andernfalls wird die Kette lokal
     * entlang des Stapels simuliert (keine Zustandskopie nötig): Jede
     * freigelegte Zwischenkarte braucht ein produktives Ziel oder verbraucht
     * eine vorhandene Freistelle. Score = Basis minus Abzug pro Kettenzug.
     */
    private fun freeSlotChainScore(game: Game, from: Pile): Int {
        val bottom = from.cards.first()
        if (!hasProductiveTarget(game, bottom, from, player)) return 0
        var freeSlots = game.tableau.count { it !== from && it.top == null }
        for (i in from.cards.lastIndex downTo 1) {
            if (!hasProductiveTarget(game, from.cards[i], from, player)) {
                if (freeSlots > 0) freeSlots-- else return 0
            }
        }
        val k = from.cards.size
        return DIG_FREE_SLOT_BASE - (k - 1) * DIG_CHAIN_STEP_PENALTY
    }


    companion object {
        /**
         * Issue #40 (Ausgrab-Kette): Basis-Score eines Vorbereitungs-Zugs
         * (Tableau→Tableau, der eine Karte freilegt), bevor der Score des
         * besten eigenen Folgezug eingerechnet wird.
         */
        private const val DIG_CHAIN_BASE = 35

        /** Freistellen-Kette: Basis-Score für das komplette Leeren eines Tableau-Stapels. */
        private const val DIG_FREE_SLOT_BASE = 90

        /** Abzug pro Kettenzug – je länger die Kette, desto weniger attraktiv. */
        private const val DIG_CHAIN_STEP_PENALTY = 5

        /**
         * Issue #40: HARD wichtet den Score des besten Folgezug zur Hälfte
         * in den Kettenwert ein – ein 100er-Folgezug hebt den Vorbereitungs-
         * Zug auf 85, über der Freistelle (80) und unter dem Streit (89).
         */
        private const val DIG_CHAIN_FACTOR = 0.5

        /**
         * Issue #40 (#36-Stufen): Der MEDIUM-Notausgang wichtet den Folgezug
         * nur zu einem Viertel und bleibt damit deutlich schwächer als HARD.
         */
        private const val DIG_CHAIN_FACTOR_MEDIUM = 0.25

    }
}
