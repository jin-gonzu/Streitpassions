package com.example.streitpatience

/**
 * Greedy-Zugauswahl für MEDIUM und HARD als [KiStrategy].
 *
 * MEDIUM wählt deterministisch den besten aktuellen Score. HARD ergänzt
 * Gegenzug-Bewertung und Ausgrab-Ketten; seine übergreifende Zugplanung bleibt
 * in [AiPlayer]. Die Bewertungs- und Simulationskomponenten werden injiziert,
 * damit sich an ihrer bisherigen Logik nichts ändert.
 */
internal class GreedyAi(
    private val player: Int,
    private val difficulty: AiDifficulty,
    private val scoring: AiScoring,
    private val opponentReply: AiOpponentReply,
    private val digChains: AiDigChains
) : KiStrategy {

    /**
     * Bester vorhandener Zug über der Mindestpunktzahl, sonst null.
     * HARD bewertet zusätzlich Gegenzüge und plant später mit Simulation.
     * MEDIUM wählt deterministisch den besten aktuellen Greedy-Score: keine
     * Zufallsauswahl, keine Gegenzug- oder Ausgrab-Simulation und kein Wissen
     * über verdeckte Folgekarten. Angriffe werden in [AiScoring] um 25 %
     * reduziert. EASY verwendet stattdessen die eigene [EasyAi]-Strategie.
     * Bei Score-Gleichstand der 99er-Klasse geht die Reserve vor der Hand
     * (99er-Tiebreak, siehe bestCandidate).
     */
    override fun chooseMove(game: Game, loopGuard: Set<String>): AiAction.CardMove? {
        if (BuildConfig.DEBUG) GameLog.add("KI bestMove: allPiles=${game.allPiles.size} scanne... (Schwierigkeit=$difficulty)")
        val candidates = mutableListOf<Pair<AiAction.CardMove, Int>>()
        for (from in game.allPiles) {
            if (!game.isSource(from)) continue
            for (to in game.allPiles) {
                if (from === to) continue
                val score = scoring.scoreMove(game, from, to)
                // Issue #40 (Ausgrab-Kette): Nur HARD darf bei einer zu
                // niedrigen Basis-Bewertung eine Zug-Simulation für einen
                // Kettenwert starten. MEDIUM bleibt vollständig greedy.
                val effectiveScore =
                    if (score > MIN_MOVE_SCORE || difficulty != AiDifficulty.HARD) {
                        score
                    } else {
                        digChains.digChainScore(game, from, to)
                    }
                if (effectiveScore > MIN_MOVE_SCORE) {
                    candidates.add(AiAction.Play(from, to) to effectiveScore)
                    if (BuildConfig.DEBUG) {
                        GameLog.add("KI bestMove: ${GameLog.pile(from)} -> ${GameLog.pile(to)} Score=$effectiveScore")
                    }
                }
            }
        }
        // Issue #33 (Kartenfolgen verschieben): Zusätzlich Folgen-Züge als
        // Kandidaten aufnehmen, wenn die Hausregel aktiviert ist. Nur Folgen
        // ab zwei Karten (startIndex < lastIndex) – eine einzelne oberste
        // Karte läuft über den normalen Play-Kandidaten. canMoveSequence()
        // prüft die Hausregel, isRun, isSource und das Ziel selbst.
        if (game.rules.sequenceMovesEnabled) {
            for (from in game.tableau) {
                for (startIndex in 0 until from.cards.lastIndex) {
                    for (to in game.tableau) {
                        if (to === from) continue
                        if (!game.canMoveSequence(from, startIndex, to)) continue
                        val score = scoring.scoreSequenceMove(game, from, startIndex, to)
                        if (score > MIN_MOVE_SCORE) {
                            candidates.add(AiAction.PlaySequence(from, startIndex, to) to score)
                            if (BuildConfig.DEBUG) {
                                GameLog.add("KI bestMove: Sequenz ab Index $startIndex " +
                                    "${GameLog.pile(from)} -> ${GameLog.pile(to)} Score=$score")
                            }
                        }
                    }
                }
            }
        }
        if (candidates.isEmpty()) {
            if (BuildConfig.DEBUG) GameLog.add("KI bestMove: fertig, keine Kandidaten")
            return null
        }
        // Issue #31 (Minimax-lite): Nur HARD bewertet per Simulation, welchen
        // stärksten Zug der Kandidat dem Gegner schenkt (Top-4, Faktor 0.5).
        // MEDIUM behält die unmittelbare Greedy-Bewertung.
        val ranked = if (difficulty == AiDifficulty.HARD) {
            opponentReply.rankByOpponentReply(game, candidates, AiOpponentReply.OPPONENT_REPLY_TOP_N, AiOpponentReply.OPPONENT_REPLY_FACTOR)
        } else {
            candidates
        }
        // Loop-Schutz: Kandidaten, deren Folgezustand im laufenden KI-Zug schon
        // einmal besucht wurde (Rücksprung/Oszillation), werden gemieden –
        // solange mindestens eine frische Alternative existiert. Sind alle
        // Kandidaten betroffen, greift der ungefilterte Pool, damit die KI
        // nicht stehen bleibt. Issue #49: Während der Planung läuft der Schutz
        // über die Simulations-Zustände (loopGuard), bei der echten
        // Zugausführung nur über Zustände, die wirklich erreicht wurden.
        val pool = if (loopGuard.size > 1) {
            val fresh = ranked.filter { boardKeyAfterMove(game, it.first) !in loopGuard }
            if (fresh.isNotEmpty()) fresh else ranked
        } else ranked
        // Bester Kandidat mit Issue #36 (99er-Tiebreak): Bei gleichem Score
        // gewinnt weiterhin der zuerst gesammelte Kandidat – außer bei der
        // 99er-Klasse (eigene Karte von Hand oder Dreizehner auf den
        // Ass-Stapel), wo die Reserve vor der Hand geht (siehe bestCandidate).
        val move = bestCandidate(game, pool)
        if (BuildConfig.DEBUG) {
            GameLog.add("KI bestMove: fertig, ${candidates.size} Kandidaten, " +
                "gewählt: ${GameLog.pile(move.from)} -> ${GameLog.pile(move.to)} (Score ${scoring.candidateScore(game, move)})")
        }
        return move
    }

    /**
     * Issue #36 (99er-Tiebreak): Bester Kandidat der Liste. Bei gleichem
     * Score gewinnt wie bisher der zuerst gesammelte Kandidat – außer bei
     * der 99er-Klasse (eigene Karte von Hand oder Dreizehner auf den
     * Ass-Stapel): Dann geht die Reserve vor der Hand, wenn deren
     * aufgedeckte oberste Karte sofort spielbar ist (als Kandidat ist sie
     * das per Definition; die Prüfung hält den Tiebreak auch für künftige
     * Aufrufer robust). Grund: Eine spielbereite Karte auf dem Dreizehner
     * ist anfälliger – der Gegner kann sie per Streit begraben, solange sie
     * dort liegt; die Handkarte ist dagegen sicher. Ohne den Tiebreak
     * hätte maxBy wegen der Sammelreihenfolge von allPiles (Hände vor
     * Reserven) immer die Hand gewählt.
     */
    private fun bestCandidate(
        game: Game,
        list: List<Pair<AiAction.CardMove, Int>>
    ): AiAction.CardMove {
        var best = list.first()
        for (candidate in list.drop(1)) {
            if (candidate.second > best.second ||
                (candidate.second == best.second &&
                    reserveBeforeHandTiebreak(game, candidate.first, best.first) < 0) ||
                (candidate.second == best.second &&
                    reserveBeforeWasteTiebreak(candidate.first, best.first) < 0)
            ) {
                best = candidate
            }
        }
        return best.first
    }

    /**
     * Tiebreak „13er zuerst abbauen": Bei gleichem Score geht eine eigene
     * Reserve-Karte (Dreizehner) vor einer eigenen Waste-Karte (Ablage).
     * Grund: Der Dreizehner ist der Stapel, den es abzubauen gilt – jede
     * gespielte Reserve-Karte ist dauerhafter Fortschritt; die Ablage bleibt
     * als Puffer erhalten (ihre Karten kommen per tapHand ohnehin zurück auf
     * die Hand). Ohne Tiebreak gewinnt wegen der Sammelreihenfolge von
     * allPiles (Wastes vor Reserves) sonst immer der Waste.
     */
    private fun reserveBeforeWasteTiebreak(a: AiAction.CardMove, b: AiAction.CardMove): Int {
        val aReserve = a.from.type == PileType.RESERVE && a.from.owner == player
        val bReserve = b.from.type == PileType.RESERVE && b.from.owner == player
        val aWaste = a.from.type == PileType.WASTE && a.from.owner == player
        val bWaste = b.from.type == PileType.WASTE && b.from.owner == player
        return when {
            aReserve && bWaste -> -1
            bReserve && aWaste -> 1
            else -> 0
        }
    }

    /**
     * Issue #36 (99er-Tiebreak): Vergleicht zwei Kandidaten mit gleichem
     * Score: -1, wenn [a] vorgeht (Reserve vor Hand), 1, wenn [b] vorgeht,
     * sonst 0 (bisheriges Verhalten: der zuerst gesammelte Kandidat gewinnt).
     * Der Tiebreak greift nur für eigene Ass-Stapel-Züge (die 99er-Klasse,
     * einschließlich ihrer Phasen-Boni aus #35, die beide Quellen gleich
     * aufwerten) und nur, wenn die Reserve-Karte aufgedeckt und sofort
     * spielbar ist.
     */
    private fun reserveBeforeHandTiebreak(game: Game, a: AiAction.CardMove, b: AiAction.CardMove): Int {
        if (a.to.type != PileType.FOUNDATION || b.to.type != PileType.FOUNDATION) return 0
        val aFromReserve = a.from.type == PileType.RESERVE && a.from.owner == player
        val bFromReserve = b.from.type == PileType.RESERVE && b.from.owner == player
        val aFromHand = a.from.type == PileType.HAND && a.from.owner == player
        val bFromHand = b.from.type == PileType.HAND && b.from.owner == player
        return when {
            aFromReserve && bFromHand && reserveTopImmediatelyPlayable(game, a) -> -1
            bFromReserve && aFromHand && reserveTopImmediatelyPlayable(game, b) -> 1
            else -> 0
        }
    }


    companion object {
        /** Nur Züge über dieser Punktzahl werden ausgeführt. */
        private const val MIN_MOVE_SCORE = 30
    }
}
