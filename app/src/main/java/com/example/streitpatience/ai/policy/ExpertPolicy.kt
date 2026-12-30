package com.example.streitpatience.ai.policy

import com.example.streitpatience.AiAction
import com.example.streitpatience.AiDifficulty
import com.example.streitpatience.AiPlayer
import com.example.streitpatience.AiScoring
import com.example.streitpatience.Game
import com.example.streitpatience.GameLog
import com.example.streitpatience.PileType
import com.example.streitpatience.ai.core.AiActionExecutor
import com.example.streitpatience.ai.core.AiPolicy
import com.example.streitpatience.ai.core.AiStateView
import com.example.streitpatience.ai.core.AiTurnContext
import com.example.streitpatience.ai.core.GameLegalMoveGenerator
import com.example.streitpatience.ai.core.LegalMoveGenerator
import com.example.streitpatience.ai.core.StateSnapshot
import com.example.streitpatience.boardKey
import com.example.streitpatience.boardKeyAfterMove
import com.example.streitpatience.remainingCards

/**
 * Suchbasierte Strategie für [AiDifficulty.EXPERT]: Bewertung über komplette
 * Zugzyklen statt Einzelaktionen.
 *
 * Warum Zugzyklen: Ein Zug endet im Spiel nur über den Fallback (Karte auf die
 * eigene Ablage legen oder passen) – niemals über einen bewerteten Kandidaten
 * (Hand→eigene Ablage hat Score 0 und fällt unter [MIN_MOVE_SCORE]). Eine
 * Bewertung nur direkt nach dem eigenen Kandidatenschritt sähe daher nie den
 * Gegner. Die Bewertung simuliert deshalb auf einer [StateSnapshot]-Kopie den
 * kompletten Zyklus:
 *
 * 1. Eigener Kandidatenzug ausführen (Terminalzustand → sofortiger Wert).
 * 2. Sofortiger Stopp-Anspruch des Gegners auf den eigenen Zug (wie die
 *    Simulationsschleife in AiVsAiSimulationTest).
 * 3. Rest des eigenen Zuges greedy nach der HARD-Heuristik weiterspielen,
 *    inklusive Fallback (Aufdecken, Ablegen auf eigene Ablage = Zugende, Pass).
 * 4. Kompletten gegnerischen Zug greedy nach der HARD-Heuristik simulieren,
 *    danach eigener Stopp-Anspruch auf den Gegnerzug.
 * 5. Statische Bewertung des Endzustands aus Sicht von [player]: Restkarten-
 *    Differenz (Hand + Ablage + Dreizehner) ×1000, Reserve-Differenz ×300,
 *    Fortschritts-Mobilität ×100 (nur Züge, die sofort Restkarten abbauen
 *    oder den Gegner belasten – reine Tableau-Umsortierung zählt nicht mehr,
 *    sie hat im Live-Spiel ganze Züge ohne Rest-Fortschritt verbrannt) und
 *    nichtlinearer Endgame-Term ×400. Terminalzustände (Sieg/Niederlage/
 *    Remis) haben eigene Werte.
 *
 * Kandidatenauswahl: Alle legalen Züge werden mit der HARD-Heuristik
 * ([AiScoring]) vorsortiert und auf die besten [maxOwnCandidates] begrenzt.
 * Gespielt wird ein Zug nur, wenn sein Zugzyklus-Wert den ebenfalls
 * bewerteten **Fallback** (Aufdecken, Ablegen = Zugende, Pass) schlägt –
 * sonst liefert die Policy null und der [AiPlayer] führt seinen Fallback
 * aus. Das lässt vorbereitende Züge zu, die der Heuristik-Score allein
 * nicht rechtfertigt, und verhindert Züge, die nur die Dreifachwiederholung
 * füttern. Der Loop-Schutz ist streng wie in [EasyPolicy]: Folgezustände aus
 * [AiTurnContext.loopGuard] werden übersprungen, kein Rückfall in den
 * ungefilterten Pool. Bei Gleichstand gewinnt der in der HARD-Vorsortierung
 * besser platzierte Kandidat (deterministisch).
 *
 * Die Zug-Simulationen sind greedy-Approximationen beider Seiten (ohne
 * HARD-Zugplanung und Ausgrab-Ketten) – bewusst billig, damit die Suche in
 * Simulationen schnell bleibt. Pflichtzüge (Foundation) haben in der Heuristik
 * immer den Höchstscore und werden daher in der Greedy-Simulation nie
 * übersehen; der Fallback erreicht sie nur, wenn kein Foundation-Zug existiert.
 *
 * Bewusste Grenzen (spätere Ausbaustufen): greedy statt suchbasierter
 * Zugfortsetzung. Die Kandidatensuche arbeitet mit einem deterministischen
 * Arbeitsbudget in Aktions-Einheiten ([candidateWorkBudget]): Teure Kandidaten
 * (viele simulierte Aktionen) verbrauchen mehr Budget, sodass in komplexen
 * Stellungen weniger Kandidaten bewertet werden und die Entscheidung in
 * Echtzeit spielbar bleibt. Bewusst kein Wall-Clock-Deckel – der würde die
 * bit-identische Reproduzierbarkeit der Simulationen brechen.
 */
internal class ExpertPolicy(
    private val player: Int,
    private val moveGenerator: LegalMoveGenerator = GameLegalMoveGenerator(),
    private val maxOwnCandidates: Int = DEFAULT_MAX_OWN_CANDIDATES,
    private val maxOwnTurnActions: Int = DEFAULT_MAX_TURN_ACTIONS,
    private val maxOpponentTurnActions: Int = DEFAULT_MAX_TURN_ACTIONS,
    private val candidateWorkBudget: Int = DEFAULT_CANDIDATE_WORK_BUDGET
) : AiPolicy {

    private val executor = AiActionExecutor()

    /** Diagnose (Tests): Anzahl tatsächlich bewerteter Kandidaten der letzten Entscheidung. */
    internal var lastCandidateEvaluations: Int = 0
        private set

    /** HARD-Heuristik zur Vorsortierung und für den eigenen Greedy-Zug. */
    private val ownScoring = AiScoring(
        player, AiDifficulty.HARD,
        AiPlayer.DEFAULT_LEAD_THRESHOLD, AiPlayer.DEFAULT_TRAIL_THRESHOLD
    )

    /**
     * Gegnermodell: ein echter [AiPlayer] in HARD-Stärke, der auf
     * Simulationskopien komplette Züge inkl. Zugplanung spielt. Lazy, damit
     * die gegenseitige Konstruktion AiPlayer↔ExpertPolicy nicht rekursiv
     * wird (der HARD-AiPlayer nutzt seine ExpertPolicy nie).
     */
    private val opponentAi: AiPlayer by lazy { AiPlayer(1 - player, AiDifficulty.HARD) }

    override fun chooseMove(view: AiStateView, context: AiTurnContext): AiAction.CardMove? {
        val game = view.game
        val moves = moveGenerator.cardMoves(game)
        if (moves.isEmpty()) return null

        val ranked = moves
            .map { it to ownScoring.candidateScore(game, it) }
            .sortedByDescending { it.second }
            .take(maxOwnCandidates)

        // Baseline: Wert des Fallbacks (Aufdecken, Ablegen = Zugende, Pass).
        // Ein Karten-Zug wird nur gespielt, wenn sein Zugzyklus-Wert den
        // Fallback echt schlägt – das lässt vorbereitende Züge zu (die der
        // Score allein nicht rechtfertigt) und verhindert sinnlose Züge,
        // die nur die Dreifachwiederholung füttern.
        var bestScore = evaluateFallback(game)
        var best: AiAction.CardMove? = null
        val budget = WorkBudget(candidateWorkBudget)
        lastCandidateEvaluations = 0
        for ((move, _) in ranked) {
            // Arbeitsbudget erschöpft: besten bisherigen Kandidaten spielen.
            // Ein begonnener Kandidat wird immer vollständig zu Ende bewertet
            // (sonst wäre seine Zyklus-Bewertung unvollständig und irreführend).
            if (budget.remaining <= 0) break
            // Strenger Loop-Schutz wie EasyPolicy: besuchte Folgezustände
            // werden übersprungen, kein Rückfall in den ungefilterten Pool.
            if (boardKeyAfterMove(game, move) in context.loopGuard) continue
            // Shuffle-Deckel wie EasyPolicy: Tableau↔Tableau ist die einzige
            // restneutrale, umkehrbare Zugklasse – ohne Deckel dreht sich die
            // Suche in Deferral-Schleifen (jeder Shuffle „verspricht" den
            // produktiven Zug erst im nächsten Schritt) und füllt ein ganzes
            // Fenster mit Aktionen ohne Fortschritt.
            if (isTableauShuffle(move) && context.tableauShuffles >= MAX_TABLEAU_SHUFFLES_PER_TURN) {
                continue
            }
            val score = evaluateMove(game, move, budget)
            lastCandidateEvaluations++
            if (score > bestScore) {
                bestScore = score
                best = move
            }
        }
        return best
    }

    /**
     * Deterministisches Arbeitsbudget in Aktions-Einheiten: Jede simulierte
     * Aktion, jeder Kandidat und jeder StateSnapshot verbraucht Einheiten.
     * Rein zustandsabhängig gezählt – damit bleiben Simulationen bit-identisch
     * reproduzierbar (ein Wall-Clock-Deckel würde das brechen).
     */
    private class WorkBudget(var remaining: Int) {
        fun charge(units: Int = WORK_PER_ACTION) {
            remaining -= units
        }
    }

    /** Tableau↔Tableau-Zug (restneutral und umkehrbar – die Shuffle-Klasse). */
    private fun isTableauShuffle(move: AiAction.CardMove): Boolean =
        move.from.type == PileType.TABLEAU && move.to.type == PileType.TABLEAU

    /** Wert der Fallback-Aktion (wie AiPlayer.fallbackAction) über den Zugzyklus. */
    private fun evaluateFallback(game: Game): Long = muteGameLog {
        // Eigener, großzügiger Budget-Anteil: Die Fallback-Bewertung muss
        // immer vollständig laufen (faire Baseline), ist aber als einzelne
        // Zyklus-Bewertung ohnehin durch die Aktions-Caps begrenzt.
        val budget = WorkBudget(FALLBACK_WORK_BUDGET)
        budget.charge(WORK_PER_SNAPSHOT)
        val sim = StateSnapshot.of(game).game
        if (!simulateFallback(sim, player)) return@muteGameLog staticEval(sim)
        budget.charge()
        evaluateAfterOwnMove(sim, budget)
    }

    /** Bewertet einen eigenen Zug über den kompletten Zugzyklus (s. KDoc). */
    private fun evaluateMove(game: Game, move: AiAction.CardMove, budget: WorkBudget): Long = muteGameLog {
        budget.charge(WORK_PER_CANDIDATE + WORK_PER_SNAPSHOT)
        val sim = StateSnapshot.of(game).game
        if (!executeOn(sim, game, move, player)) return@muteGameLog Long.MIN_VALUE + 1
        evaluateAfterOwnMove(sim, budget)
    }

    private fun evaluateAfterOwnMove(sim: Game, budget: WorkBudget): Long {
        if (sim.isGameOver()) return terminalValue(sim)
        // Sofortiger Stopp-Anspruch des Gegners auf meinen Zug.
        if (sim.stoppClaimableFor == player) {
            budget.charge()
            sim.claimStopp(1 - player)
            if (sim.isGameOver()) return terminalValue(sim)
        }
        // Rest meines Zuges greedy weiterspielen (inkl. Fallback = Zugende).
        if (sim.currentPlayer == player) {
            simulateGreedyTurn(sim, player, ownScoring, maxOwnTurnActions, budget)
            if (sim.isGameOver()) return terminalValue(sim)
            if (sim.stoppClaimableFor == player) {
                budget.charge()
                sim.claimStopp(1 - player)
                if (sim.isGameOver()) return terminalValue(sim)
            }
        }
        if (sim.currentPlayer == player) return staticEval(sim) // Aktions-Cap erreicht
        // Kompletter gegnerischer Zug (echter HARD inkl. Zugplanung),
        // danach mein Stopp-Anspruch darauf. takeTurn ist nicht unterbrechbar –
        // seine Aktionen werden über die Historie nachbelastet und begrenzen
        // dadurch die Anzahl weiterer Kandidaten. Gegner-Aktionen wiegen
        // schwerer (HARD-Zugplanung mit Snapshots pro Aktion ist die teuerste
        // reale Arbeit pro Kandidat).
        val historyBefore = sim.moveHistory.size
        opponentAi.takeTurn(sim, maxOpponentTurnActions)
        budget.charge((sim.moveHistory.size - historyBefore) * WORK_PER_OPPONENT_ACTION)
        if (sim.stoppClaimableFor == 1 - player && !sim.isGameOver()) {
            budget.charge()
            sim.claimStopp(player)
        }
        if (sim.isGameOver()) return terminalValue(sim)
        return staticEval(sim)
    }

    /**
     * Spielt den Zug von [mover] auf [sim] greedy nach [scoring] zu Ende:
     * bester Kandidat über [MIN_MOVE_SCORE], sonst Fallback (Aufdecken,
     * Ablegen auf eigene Ablage = Zugende, Ablage wenden, Pass). Bricht bei
     * Wiederholung eines Brettzustands ab (Oszillations-Schutz).
     */
    private fun simulateGreedyTurn(
        sim: Game, mover: Int, scoring: AiScoring, maxActions: Int, budget: WorkBudget
    ) {
        val visited = HashSet<String>()
        var actions = 0
        while (actions < maxActions && !sim.isGameOver() && sim.currentPlayer == mover) {
            if (!visited.add(boardKey(sim))) break
            budget.charge()
            val move = moveGenerator.cardMoves(sim)
                .map { it to scoring.candidateScore(sim, it) }
                .filter { it.second > MIN_MOVE_SCORE }
                .maxByOrNull { it.second }?.first
            if (move != null) {
                if (!executeOn(sim, sim, move, mover)) break
            } else if (!simulateFallback(sim, mover)) {
                break
            }
            actions++
        }
    }

    /**
     * Fallback wie [AiPlayer.fallbackAction] (vereinfacht): verdeckte
     * Reserve-Spitze aufdecken, Handkarte aufdecken, aufgedeckte Handkarte auf
     * die eigene Ablage legen (Zugende), Ablage zur Hand wenden, sonst Pass.
     * Der Pflichtzug-Fall des Original-Fallbacks kann hier nicht auftreten:
     * Foundation-Züge haben immer Höchstscore und wären damit Kandidat.
     */
    private fun simulateFallback(sim: Game, mover: Int): Boolean {
        val reserveTop = sim.reserves[mover].top
        if (reserveTop != null && !reserveTop.faceUp) {
            return sim.tapReserve(sim.reserves[mover])
        }
        val hand = sim.hands[mover]
        val top = hand.top
        if (top != null && !top.faceUp) {
            sim.tapHand(hand)
            return true
        }
        if (top != null) {
            return sim.move(hand, sim.wastes[mover]) // Zugende
        }
        sim.tapHand(hand) // Ablage wenden oder Pass
        return true
    }

    /** Statische Bewertung aus Sicht von [player] (s. KDoc der Klasse). */
    private fun staticEval(state: Game): Long {
        val own = remainingCards(state, player)
        val opponent = remainingCards(state, 1 - player)
        var score = (opponent - own) * REST_CARD_WEIGHT
        // Reserve-Karten sind „zäher" als Hand-/Ablage-Karten: Nur die Spitze
        // ist zugänglich, jede muss einzeln ausgespielt werden. Eigene Reserve
        // zählt daher zusätzlich negativ, gegnerische positiv.
        score += (state.reserves[1 - player].cards.size - state.reserves[player].cards.size) *
            RESERVE_WEIGHT
        // Mobilität: nur echte Rest-Fortschritte beider Seiten zählen (eigene
        // Hand-/Ablage-/Reserve-Karten verlassen oder gegnerische Stapel
        // belasten). Reine Tableau-Umsortierung darf die Bewertung nicht
        // mehr aufblähen – sie hat im Live-Spiel ganze Züge ohne Rest-
        // Fortschritt verbrannt. currentPlayer wird dafür kurz umgeschaltet
        // (wie AiOpponentReply).
        score += (progressMoves(state, player) -
            progressMoves(state, 1 - player)) * MOBILITY_WEIGHT
        // Nichtlinearer Endgame-Term: Die letzten eigenen Restkarten sind viel
        // wertvoller als die ersten (Sieg naht), ein Gegner kurz vor dem Sieg
        // ist akut gefährlich. Linear allein unterschätzt den Endspurt.
        val ownClose = maxOf(0, ENDGAME_THRESHOLD - own)
        val oppClose = maxOf(0, ENDGAME_THRESHOLD - opponent)
        score += (ownClose * ownClose - oppClose * oppClose) * ENDGAME_WEIGHT
        return score
    }

    /** Anzahl sofort restabbauender Züge von [p] in [state]; schaltet currentPlayer kurz um. */
    private fun progressMoves(state: Game, p: Int): Int {
        val saved = state.currentPlayer
        state.currentPlayer = p
        return try {
            moveGenerator.cardMoves(state).count { isProgressMove(it, p) }
        } finally {
            state.currentPlayer = saved
        }
    }

    /**
     * True, wenn [move] aus Sicht von [p] sofort Restkarten abbaut: eine Karte
     * verlässt einen eigenen gezählten Stapel (Hand/Ablage/Reserve) – außer auf
     * einen eigenen gezählten Stapel (Hand→eigene Ablage ist restneutral und
     * Zugende) – oder der Zug belastet einen gezählten Stapel des Gegners
     * (Streit). Tableau-Umsortierung und Tableau→Foundation sind restneutral
     * und zählen bewusst nicht.
     */
    internal fun isProgressMove(move: AiAction.CardMove, p: Int): Boolean {
        val fromOwnCounted = move.from.owner == p && move.from.type in COUNTED_PILE_TYPES
        val toOwnCounted = move.to.owner == p && move.to.type in COUNTED_PILE_TYPES
        val toOpponentCounted = move.to.owner == 1 - p && move.to.type in COUNTED_PILE_TYPES
        return (fromOwnCounted && !toOwnCounted) || toOpponentCounted
    }

    private fun terminalValue(state: Game): Long = when (state.winner) {
        player -> WIN_VALUE
        null -> DRAW_VALUE
        else -> LOSS_VALUE
    }

    /**
     * Führt [move] (mit Stapel-Referenzen des Ausgangsspiels [source]) auf der
     * Kopie [sim] aus – Mapping über die stabile Reihenfolge in [Game.allPiles].
     */
    private fun executeOn(sim: Game, source: Game, move: AiAction.CardMove, mover: Int): Boolean {
        val fromIndex = source.allPiles.indexOf(move.from)
        val toIndex = source.allPiles.indexOf(move.to)
        if (fromIndex < 0 || toIndex < 0) return false
        val simMove = when (move) {
            is AiAction.Play -> AiAction.Play(sim.allPiles[fromIndex], sim.allPiles[toIndex])
            is AiAction.PlaySequence -> AiAction.PlaySequence(
                sim.allPiles[fromIndex], move.startIndex, sim.allPiles[toIndex]
            )
        }
        return executor.execute(sim, simMove, mover).success
    }

    /** GameLog während der Simulation stummschalten (wie AiPlayer.planTurn). */
    private fun <T> muteGameLog(block: () -> T): T {
        val previous = GameLog.muted
        GameLog.muted = true
        try {
            return block()
        } finally {
            GameLog.muted = previous
        }
    }

    companion object {
        /** Wie GreedyAi: Kandidaten brauchen einen Score über dieser Schwelle. */
        private const val MIN_MOVE_SCORE = 30
        private const val DEFAULT_MAX_OWN_CANDIDATES = 12
        private const val DEFAULT_MAX_TURN_ACTIONS = 16
        private const val MAX_TABLEAU_SHUFFLES_PER_TURN = 6
        private const val REST_CARD_WEIGHT = 1_000L
        private const val RESERVE_WEIGHT = 300L
        private const val MOBILITY_WEIGHT = 100L
        private const val ENDGAME_THRESHOLD = 8
        private const val ENDGAME_WEIGHT = 400L
        private const val WIN_VALUE = 1_000_000_000L
        private const val LOSS_VALUE = -1_000_000_000L
        private const val DRAW_VALUE = 0L

        /** Gezählte Stapel (Restkarten): Hand, Ablage, Dreizehner. */
        private val COUNTED_PILE_TYPES = setOf(PileType.HAND, PileType.WASTE, PileType.RESERVE)

        /** Arbeitsbudget-Einheiten: simulierte Aktion, Kandidat, StateSnapshot. */
        private const val WORK_PER_ACTION = 1
        private const val WORK_PER_CANDIDATE = 1
        private const val WORK_PER_SNAPSHOT = 3

        /**
         * Gewicht einer simulierten Gegner-Aktion: Die HARD-Zugplanung des
         * Gegnermodells (Snapshots pro Aktion) ist real deutlich teurer als
         * eine eigene Greedy-Aktion – das Gewicht kalibriert das Budget auf
         * die reale Laufzeit.
         */
        private const val WORK_PER_OPPONENT_ACTION = 3

        /**
         * Kandidaten-Budget pro Entscheidung in Aktions-Einheiten. Begrenzt die
         * Zahl bewerteter Kandidaten in komplexen Stellungen (Latenz-Deckel);
         * in einfachen Stellungen reichen 12 Kandidaten ohnehin weniger auf.
         */
        private const val DEFAULT_CANDIDATE_WORK_BUDGET = 100

        /** Budget-Anteil der Fallback-Bewertung (eine Zyklus-Bewertung, generous bemessen). */
        private const val FALLBACK_WORK_BUDGET = 64
    }
}
