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
 * 5. Statische Bewertung des Endzustands: Restkarten-Differenz (Hand + Ablage
 *    + Dreizehner) aus Sicht von [player] – wer zuerst ohne Restkarten ist,
 *    gewinnt. Terminalzustände (Sieg/Niederlage/Remis) haben eigene Werte.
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
 * Bewusste Grenzen (spätere Ausbaustufen): statische Bewertung nur über
 * Restkarten-Differenz (keine Mobilitäts-/Positions-Terme); greedy statt
 * suchbasierter Zugfortsetzung.
 */
internal class ExpertPolicy(
    private val player: Int,
    private val moveGenerator: LegalMoveGenerator = GameLegalMoveGenerator(),
    private val maxOwnCandidates: Int = DEFAULT_MAX_OWN_CANDIDATES,
    private val maxOwnTurnActions: Int = DEFAULT_MAX_TURN_ACTIONS,
    private val maxOpponentTurnActions: Int = DEFAULT_MAX_TURN_ACTIONS
) : AiPolicy {

    private val executor = AiActionExecutor()

    /** HARD-Heuristik zur Vorsortierung und für den eigenen Greedy-Zug. */
    private val ownScoring = AiScoring(
        player, AiDifficulty.HARD,
        AiPlayer.DEFAULT_LEAD_THRESHOLD, AiPlayer.DEFAULT_TRAIL_THRESHOLD
    )

    /** Gleiches Heuristik-Modell für den simulierten gegnerischen Zug. */
    private val opponentScoring = AiScoring(
        1 - player, AiDifficulty.HARD,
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
        for ((move, _) in ranked) {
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
            val score = evaluateMove(game, move)
            if (score > bestScore) {
                bestScore = score
                best = move
            }
        }
        return best
    }

    /** Tableau↔Tableau-Zug (restneutral und umkehrbar – die Shuffle-Klasse). */
    private fun isTableauShuffle(move: AiAction.CardMove): Boolean =
        move.from.type == PileType.TABLEAU && move.to.type == PileType.TABLEAU

    /** Wert der Fallback-Aktion (wie AiPlayer.fallbackAction) über den Zugzyklus. */
    private fun evaluateFallback(game: Game): Long = muteGameLog {
        val sim = StateSnapshot.of(game).game
        if (!simulateFallback(sim, player)) return@muteGameLog staticEval(sim)
        evaluateAfterOwnMove(sim)
    }

    /** Bewertet einen eigenen Zug über den kompletten Zugzyklus (s. KDoc). */
    private fun evaluateMove(game: Game, move: AiAction.CardMove): Long = muteGameLog {
        val sim = StateSnapshot.of(game).game
        if (!executeOn(sim, game, move, player)) return@muteGameLog Long.MIN_VALUE + 1
        evaluateAfterOwnMove(sim)
    }

    private fun evaluateAfterOwnMove(sim: Game): Long {
        if (sim.isGameOver()) return terminalValue(sim)
        // Sofortiger Stopp-Anspruch des Gegners auf meinen Zug.
        if (sim.stoppClaimableFor == player) {
            sim.claimStopp(1 - player)
            if (sim.isGameOver()) return terminalValue(sim)
        }
        // Rest meines Zuges greedy weiterspielen (inkl. Fallback = Zugende).
        if (sim.currentPlayer == player) {
            simulateGreedyTurn(sim, player, ownScoring, maxOwnTurnActions)
            if (sim.isGameOver()) return terminalValue(sim)
            if (sim.stoppClaimableFor == player) {
                sim.claimStopp(1 - player)
                if (sim.isGameOver()) return terminalValue(sim)
            }
        }
        if (sim.currentPlayer == player) return staticEval(sim) // Aktions-Cap erreicht
        // Kompletter gegnerischer Zug (echter HARD inkl. Zugplanung),
        // danach mein Stopp-Anspruch darauf.
        opponentAi.takeTurn(sim, maxOpponentTurnActions)
        if (sim.stoppClaimableFor == 1 - player && !sim.isGameOver()) {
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
    private fun simulateGreedyTurn(sim: Game, mover: Int, scoring: AiScoring, maxActions: Int) {
        val visited = HashSet<String>()
        var actions = 0
        while (actions < maxActions && !sim.isGameOver() && sim.currentPlayer == mover) {
            if (!visited.add(boardKey(sim))) break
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
        // Mobilität: produktive Züge (Score über MIN_MOVE_SCORE) beider Seiten.
        // currentPlayer wird dafür kurz umgeschaltet (wie AiOpponentReply).
        score += (productiveMoves(state, player, ownScoring) -
            productiveMoves(state, 1 - player, opponentScoring)) * MOBILITY_WEIGHT
        // Nichtlinearer Endgame-Term: Die letzten eigenen Restkarten sind viel
        // wertvoller als die ersten (Sieg naht), ein Gegner kurz vor dem Sieg
        // ist akut gefährlich. Linear allein unterschätzt den Endspurt.
        val ownClose = maxOf(0, ENDGAME_THRESHOLD - own)
        val oppClose = maxOf(0, ENDGAME_THRESHOLD - opponent)
        score += (ownClose * ownClose - oppClose * oppClose) * ENDGAME_WEIGHT
        return score
    }

    /** Anzahl produktiver Züge von [p] in [state]; schaltet currentPlayer kurz um. */
    private fun productiveMoves(state: Game, p: Int, scoring: AiScoring): Int {
        val saved = state.currentPlayer
        state.currentPlayer = p
        return try {
            moveGenerator.cardMoves(state).count { scoring.candidateScore(state, it) > MIN_MOVE_SCORE }
        } finally {
            state.currentPlayer = saved
        }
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
    }
}
