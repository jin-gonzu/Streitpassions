package com.example.streitpatience

import kotlin.math.roundToInt

/**
 * Gegenzug-Bewertung der KI (Issue #31 Minimax-lite, Issue #36 #31-light) –
 * aus AiPlayer.kt ausgelagert (Refactoring Schritt 3b).
 *
 * Bewertet die Top-N-Kandidaten zusaetzlich um den staerksten Gegenzug, den
 * sie dem Gegner schenkt: Kandidat auf einer Zustandskopie ausfuehren, dann
 * den besten 1-Ply-Zug des Gegners mit derselben Heuristik bewerten und sein
 * Score mit dem Faktor vom Kandidaten-Score abziehen.
 *
 * Zustand (player, Bewertungsheuristik) kommt per Konstruktor von AiPlayer.
 */
internal class AiOpponentReply(
    val player: Int,
    private val scoring: AiScoring
) {
    /**
     * Issue #31 (Minimax-lite): Bewertet die Top-N-Kandidaten (Basis-Score)
     * zusätzlich um den stärksten Gegenzug, den sie dem Gegner schenken:
     * Jeder Kandidat wird auf einer Zustandskopie (serialize/deserialize)
     * ausgeführt; danach wird der beste 1-Ply-Zug des Gegners mit derselben
     * Heuristik (scoreMove aus Gegnerperspektive) ermittelt und sein Score
     * mit [factor] vom Kandidaten-Score abgezogen. Issue #36: HARD nutzt
     * die vollen Parameter, MEDIUM die abgeschwächte #31-light-Variante.
     *
     * Ass-Stapel-Züge (Score 100/99) bleiben ausdrücklich unbestraft: Sie
     * sind immer stärker als jeder andere Zug und dürfen durch die
     * Gegenzug-Bewertung nicht unter andere Kandidaten rutschen (Gegenprobe
     * zu Issue #30/#31). Kandidaten außerhalb der Top-N behalten ihren
     * Basis-Score – sie können dadurch im Ranking aufrücken.
     * Issue #33: Folgen-Züge (PlaySequence) werden genauso simuliert wie
     * einzelne Play-Züge.
     *
     * @return Kandidaten in unveränderter Reihenfolge mit angepassten Scores
     */
    fun rankByOpponentReply(
        game: Game,
        candidates: List<Pair<AiAction.CardMove, Int>>,
        topN: Int,
        factor: Double
    ): List<Pair<AiAction.CardMove, Int>> {
        if (candidates.size < 2) return candidates
        val top = candidates.sortedByDescending { it.second }.take(topN)
        if (top.all { it.first.to.type == PileType.FOUNDATION }) return candidates
        if (BuildConfig.DEBUG) GameLog.add("KI #31: simuliere Gegenzug fuer Top-${top.size}-Kandidaten")
        // Ein Snapshot für alle Simulationen: deserialize() füllt jedes Mal
        // ein frisches Spiel-Objekt (die Simulation verändert den Zustand).
        val snapshot = game.serialize()
        val adjusted = HashMap<AiAction.CardMove, Int>()
        // Simulations-Züge nicht ins GameLog schreiben (verpesten sonst das Log).
        val previousMuted = GameLog.muted
        GameLog.muted = true
        try {
            for ((move, baseScore) in top) {
                if (move.to.type == PileType.FOUNDATION) continue
                adjusted[move] = baseScore - opponentReplyPenalty(game, snapshot, move, factor)
            }
        } finally {
            GameLog.muted = previousMuted
        }
        if (adjusted.isEmpty()) return candidates
        return candidates.map { (move, baseScore) ->
            move to (adjusted[move] ?: baseScore)
        }
    }

    /**
     * Score des besten Gegenzugs, den der Gegner nach dem Kandidatenzug
     * [move] sofort zur Verfügung hat, gewichtet mit [factor].
     * Der Kandidat wird dazu auf einer Kopie des Spielzustands ausgeführt
     * (Issue #33: auch Folgen-Züge über moveSequence()); scheitert die
     * Simulation ausnahmsweise, bleibt der Zug unbestraft (0).
     */
    private fun opponentReplyPenalty(
        game: Game,
        snapshot: String,
        move: AiAction.CardMove,
        factor: Double
    ): Int {
        val fromIndex = game.allPiles.indexOf(move.from)
        val toIndex = game.allPiles.indexOf(move.to)
        if (fromIndex < 0 || toIndex < 0) return 0
        val sim = Game.emptyState()
        sim.deserialize(snapshot)
        val executed = when (move) {
            is AiAction.Play -> sim.move(sim.allPiles[fromIndex], sim.allPiles[toIndex])
            is AiAction.PlaySequence ->
                sim.moveSequence(sim.allPiles[fromIndex], move.startIndex, sim.allPiles[toIndex])
        }
        if (!executed) return 0
        val reply = bestReplyScore(sim, 1 - player)
        if (BuildConfig.DEBUG && reply > 0) {
            GameLog.add("KI #31: ${GameLog.pile(move.from)} -> ${GameLog.pile(move.to)} " +
                "schenkt Gegner-Zug Score=$reply (Abzug ${reply * factor})")
        }
        return (reply * factor).roundToInt()
    }

    /**
     * Stärkster bewerteter Zug, den Spieler [mover] im (simulierten)
     * Zustand sofort hätte (gleiche Heuristik wie die eigene Zugwahl,
     * 1 Ply). 0, wenn er keinen bewerteten Zug hat. Der Zustand wird nur
     * für die Prüfung temporär auf [mover] umgeschaltet.
     * Issue #33: Bei aktivierter Hausregel zählen auch Folgen-Züge des
     * Gegners als mögliche Antwort – sie laufen in dieselbe Heuristik.
     */
    fun bestReplyScore(state: Game, mover: Int): Int {
        val previousPlayer = state.currentPlayer
        state.currentPlayer = mover
        var best = 0
        try {
            for (from in state.allPiles) {
                if (!state.isSource(from)) continue
                for (to in state.allPiles) {
                    if (from === to) continue
                    val score = scoring.scoreMove(state, from, to, mover)
                    if (score > best) best = score
                }
            }
            if (state.rules.sequenceMovesEnabled) {
                for (from in state.tableau) {
                    for (startIndex in 0 until from.cards.lastIndex) {
                        for (to in state.tableau) {
                            if (to === from) continue
                            if (!state.canMoveSequence(from, startIndex, to)) continue
                            val score = scoring.scoreSequenceMove(state, from, startIndex, to)
                            if (score > best) best = score
                        }
                    }
                }
            }
        } finally {
            state.currentPlayer = previousPlayer
        }
        return best
    }

    companion object {
        /**
         * Issue #31 (Minimax-lite): Nur die Top-N-Kandidaten der Basis-Bewertung
         * werden auf einer Zustandskopie simuliert (N klein halten: bestMove()
         * läuft im KI-Zug auf dem UI-Thread-Pfad, aiStep).
         */
        internal const val OPPONENT_REPLY_TOP_N = 4

        /**
         * Issue #31: Der Score des besten Gegenzugs wird mit diesem Faktor vom
         * Kandidaten-Score abgezogen (0.5: Ein geschenkter 100er-Zug kostet
         * 50 Punkte und stürzt damit jeden nicht-Founder-Zug unter die
         * nächstschwächere Kandidatenklasse; Founder-Züge bleiben unbestraft).
         */
        internal const val OPPONENT_REPLY_FACTOR = 0.5

        /**
         * Issue #36 (#31-light): MEDIUM simuliert nur die zwei besten
         * Kandidaten auf der Zustandskopie – die Stufe soll die Gegenzug-
         * Logik andeutungsweise nutzen, aber deutlich schwächer bleiben.
         */
        internal const val OPPONENT_REPLY_TOP_N_MEDIUM = 2

        /**
         * Issue #36 (#31-light): MEDIUM zieht nur ein Viertel des geschenkten
         * Gegenzugs ab – ein typischer 89-Punkte-Streit, der dem Gegner einen
         * 100er schenkt, bleibt mit 89 - 25 = 64 unter einem ruhigen 70er-
         * Zug, aber die Abstufung ist deutlich weicher als bei HARD.
         */
        internal const val OPPONENT_REPLY_FACTOR_MEDIUM = 0.25
    }
}
