package com.example.streitpatience

import kotlin.math.roundToInt

/**
 * Bewertungsheuristik der KI – aus AiPlayer.kt ausgelagert (Refactoring Schritt 3a).
 * Bewertet Züge über scoreMove/scoreSequenceMove, bestimmt die Spiellage (phaseOf)
 * und den Kandidaten-Score. Der Zustand (player, difficulty, Schwellwerte) kommt
 * per Konstruktor von AiPlayer; die Heuristik-Helfer liegen in AiHeuristics.kt.
 */
internal class AiScoring(
    val player: Int,
    val difficulty: AiDifficulty,
    val leadThreshold: Int,
    val trailThreshold: Int
) {
    /**
     * Basis-Score eines Kandidaten (Issue #33: Einzelzug oder Folge) – für
     * die Debug-Logzeilen in chooseAction()/bestMove(), damit dort für
     * Folgen-Züge nicht irrtümlich der Einzelkarten-Score mitgedruckt wird.
     */
    fun candidateScore(game: Game, move: AiAction.CardMove): Int = when (move) {
        is AiAction.Play -> scoreMove(game, move.from, move.to)
        is AiAction.PlaySequence -> scoreSequenceMove(game, move.from, move.startIndex, move.to)
    }

    /**
     * Issue #35: Spiellage von [playerIdx] anhand der Restkarten
     * (Hand + Ablage + Dreizehner) beider Spieler: Wer zuerst ohne Restkarten
     * ist, gewinnt – weniger Restkarten bedeuten also Führung im Rennen.
     * Erst ab den konfigurierbaren Schwellwerten ([leadThreshold] bzw.
     * [trailThreshold], Standard je 4) zählt der Unterschied als Führung bzw.
     * Rückstand; dazwischen bleibt alles beim Status quo.
     */
    fun phaseOf(game: Game, playerIdx: Int = player): AiPhase {
        val own = remainingCards(game, playerIdx)
        val opponent = remainingCards(game, 1 - playerIdx)
        return when {
            own + leadThreshold <= opponent -> AiPhase.FUEHRUNG
            opponent + trailThreshold <= own -> AiPhase.RUECKSTAND
            else -> AiPhase.STATUS_QUO
        }
    }

    /**
     * Heuristische Bewertung des Zugs from -> to für den Spieler [movingPlayer]
     * (Issue #31: Standard die KI selbst; für die HARD-Gegenzug-Simulation wird
     * dieselbe Heuristik aus der Perspektive des Gegners bewertet). MEDIUM
     * überspringt alle Look-aheads auf verdeckte Folgekarten und reduziert
     * Angriffe nach der Phasen-Bewertung um 25 %.
     */
    fun scoreMove(game: Game, from: Pile, to: Pile, movingPlayer: Int = player): Int {
        if (!game.canMove(from, to)) return 0
        // "Eigener Stapel" = Hand, Dreizehner oder – bei aktivierter Hausregel
        // wasteCardsPlayable – der eigene Waste. Kann ein Waste-Kandidat
        // überhaupt hier ankommen, hat canMove() die Hausregel bereits
        // geprüft (isSource lässt den eigenen Waste nur mit Flag zu); die
        // Bewertung ist damit konsistent zu Hand/Reserve.
        val ownSource = (from.type == PileType.HAND || from.type == PileType.RESERVE ||
            from.type == PileType.WASTE) && from.owner == movingPlayer
        val fromTableau = from.type == PileType.TABLEAU
        // "Gegnerischer Stapel" = gegnerische Ablage oder gegnerischer Dreizehner
        // (owner 0 bei player=1). Tableau hat owner=-1 und zählt nicht als Angriff.
        val toOpponent = to.owner >= 0 && to.owner != movingPlayer
        val base = when {
            fromTableau && to.type == PileType.FOUNDATION ->
                if (foundationSlotOk(game, from.top, to)) 100 else 0
            ownSource && to.type == PileType.FOUNDATION ->
                if (foundationSlotOk(game, from.top, to)) 99 else 0
            // Issue #32 (Streit-Zielbewertung): Eigene Karte auf einen
            // gegnerischen Stapel – wohin und mit welcher Karte angreifen?
            // Die gegnerische Ablage (WASTE) ist das attraktivere Streit-Ziel
            // (92): Der Gegner kann die Karte dort nur umständlich wieder
            // ausspielen. Der gegnerische Dreizehner (RESERVE) bekommt 90,
            // wird aber stark auf 0 abgewertet, wenn die Angriffskarte woanders
            // dringend gebraucht wird – foundation-fertig (Ass bzw. auf einen
            // Ass-Stapel spielbar) oder sofort auf ein belegtes Tableau-Feld
            // tableau-fähig (Details gegen GameRules.baseCanMove). Solche
            // Karten gehören als Material auf Ass-Stapel bzw. Tableau, nicht
            // als Munition in den gegnerischen Dreizehner begraben.
            ownSource && toOpponent -> when {
                to.type == PileType.WASTE -> 92
                to.type == PileType.RESERVE &&
                    (isFoundationReady(game, from) || hasImmediateTableauTarget(game, from)) -> 0
                else -> 90
            }
            // Issue #53 (nicht für MEDIUM): Der Streit mit einer Tableau-Karte
            // bleibt nur dann 89 Punkte wert, wenn er der bekannten nächsten Handkarte des
            // ziehenden Spielers nicht deren EINZIGEN Ass-Stapel-/Tableau-
            // Landeplatz wegnimmt. Sonst stirbt die Handkarte nach dem Streit
            // auf der eigenen Ablage (Zugende mit Tempo-Verlust) und der Zug
            // wird auf 0 abgewertet – Basis 0 liegt VOR der Phasen-Gewichtung,
            // die Abschaltung greift damit auch im Rückstand (89+15=104
            // überholt sonst den Hand→Tableau-Zug mit 70 Punkten).
            fromTableau && toOpponent ->
                if (difficulty == AiDifficulty.MEDIUM) {
                    // MEDIUM kennt die nächste verdeckte Handkarte nicht und
                    // simuliert ihr Aufdecken nicht.
                    89
                } else if (streitBuriesSoleHandCardTarget(game, from, movingPlayer)) {
                    0
                } else {
                    89
                }
            // Zusätzliche Freistelle auf dem Tableau erschaffen: Das Ziel ist
            // belegt, die Quelle hat nur eine Karte und wird danach leer.
            // Issue #34: Die Freistelle ist nur etwas wert, wenn die KI im
            // selben Zug eine eigene Folgekarte (Hand-Top oder Reserve-Top)
            // dorthin legen kann – sonst nützte sie nur dem Gegner, und der
            // Zug wird auf 0 abgewertet (konsistent zu #30/#32). MEDIUM
            // berücksichtigt dabei keine verdeckten Folgekarten.
            // Tableau→Tableau: Konsolidierung auf einen belegten Stapel
            // (from.size > 1). Nur HARD bewertet das – EASY/MEDIUM sind rein
            // greedy und sollen keine Tableau-Umsortierung spielen (sonst
            // Oszillationen: zwei sich aufhebende Konsolidierungen bekämen
            // denselben Score). Für EASY/MEDIUM fällt der Zug auf else=0.
            fromTableau && to.type == PileType.TABLEAU && to.top != null && from.cards.size > 1 &&
                difficulty == AiDifficulty.HARD ->
                if (exposedCardHasImmediateTarget(game, from, player)) TABLEAU_CONSOLIDATE_SCORE
                else TABLEAU_CONSOLIDATE_LOW_SCORE
            fromTableau && to.type == PileType.TABLEAU && to.top != null && from.cards.size == 1 -> {
                // MEDIUM kennt nur bereits offene Folgekarten. Der Look-ahead
                // auf verdeckte Hand-/Reserve-Spitzen bleibt HARD vorbehalten.
                val hasFollowUp = if (difficulty == AiDifficulty.MEDIUM) {
                    hasVisibleFollowUpCardForEmptyTableau(game, movingPlayer)
                } else {
                    hasFollowUpCardForEmptyTableau(game, movingPlayer)
                }
                if (hasFollowUp) 80 else 0
            }
            ownSource && to.type == PileType.TABLEAU && to.top != null -> 70
            ownSource && to.type == PileType.TABLEAU && to.top == null -> {
                // Issue #30: Eine gegnerische Karte (owner != player) vom eigenen
                // 13er-Stapel (Reserve) wird auf 0 abgewertet, wenn sie direkt auf
                // ihrem Vorgänger aufsetzt (gleiche Farbe, Rang ±1): Der Gegner
                // stapelt sie sonst sofort auf den Stapel zurück (90-Punkte-Streit),
                // der Zug wäre vergeblich. Ausnahme bei echtem Folgeschaden: Setzt
                // die Karte nicht auf ihrem Vorgänger auf (z. B. liegt 9♠ nicht
                // direkt unter der gezogenen Karte), bleibt die alte Bewertung –
                // der Gegner kann die Karte dann nicht zurückstapeln.
                // MEDIUM liest dafür keine verdeckte Vorgängerkarte aus.
                val card = from.top
                if (difficulty != AiDifficulty.MEDIUM &&
                    from.type == PileType.RESERVE && card != null && card.owner != player &&
                    sitsOnFittingPredecessor(from, card)
                ) 0 else 69
            }
            else -> 0
        }
        // Issue #35 (Phasen-/Rennbewertung): Basis-Score je nach Spiellage
        // gewichten. Tempo-Züge = Ass-Stapel-Züge und eigene Ausspielzüge
        // (Hand/Dreizehner) aufs Tableau – sie verringern die eigenen
        // Restkarten bzw. räumen Karten endgültig ab. Blockier-Züge = Streit
        // auf gegnerische Stapel – sie bremsen das gegnerische Rennen.
        // Auf 0 abgewertete Kandidaten (Issues #30/#32/#34/#53) bleiben in
        // jedem Modus verboten und werden nicht durch einen Bonus belebt.
        if (base <= 0) return 0
        val tempoMove = to.type == PileType.FOUNDATION ||
            (ownSource && to.type == PileType.TABLEAU)
        val blockingMove = toOpponent
        val phasedScore = when (phaseOf(game, movingPlayer)) {
            AiPhase.FUEHRUNG ->
                base + (if (tempoMove) FUEHRUNG_TEMPO_BONUS else 0) -
                    (if (blockingMove) FUEHRUNG_BLOCK_ABZUG else 0)
            AiPhase.RUECKSTAND ->
                base + (if (blockingMove) RUECKSTAND_BLOCK_BONUS else 0)
            AiPhase.STATUS_QUO -> base
        }
        return if (difficulty == AiDifficulty.MEDIUM && blockingMove) {
            (phasedScore * MEDIUM_ATTACK_FACTOR).roundToInt()
        } else {
            phasedScore
        }
    }

    /**
     * Issue #33 (Kartenfolgen verschieben): Heuristische Bewertung eines
     * Folgen-Zugs (mindestens zwei Karten) von einem Tableau-Stapel auf
     * einen anderen. Die Basis (SEQUENCE_MOVE_SCORE, ~75) liegt zwischen
     * dem Freistelle-Erschaffen mit einer Einzelkarte (80) und dem
     * Tableau-Bauen aus Hand/Dreizehner (70):
     * - Bonus (+5), wenn die Folge ihre Quell-Spalte komplett leert
     *   (startIndex == 0): Es entsteht eine neue Freistelle – genau das
     *   Ziel der 80-Punkte-Einzelzug-Wertung.
     * - Abzug (-5), wenn die Folge ein leeres Tableau-Feld belegt: Sie
     *   verbraucht damit eine Freistelle, die sonst z. B. für einen König
     *   gebraucht werden könnte.
     * Voraussetzung ist die Hausregel (canMoveSequence prüft
     * rules.sequenceMovesEnabled selbst); ohne sie ist der Score 0.
     */
    fun scoreSequenceMove(game: Game, from: Pile, startIndex: Int, to: Pile): Int {
        if (!game.canMoveSequence(from, startIndex, to)) return 0
        var score = SEQUENCE_MOVE_SCORE
        if (startIndex == 0) score += SEQUENCE_FREES_COLUMN_BONUS
        if (to.top == null) score -= SEQUENCE_EMPTY_TARGET_PENALTY
        return score
    }

    companion object {
        /** Issue #33: Basis-Score eines Folgen-Zugs (Tableau → Tableau). */
        private const val SEQUENCE_MOVE_SCORE = 75

        /**
         * Tableau→Tableau-Konsolidierung auf einen belegten Stapel, wenn die
         * Quelle mehr als eine Karte hält (from.size > 1). Ohne diesen Branch
         * fiel der Zug auf else=0 in scoreMove() und war nur über die Dig-Chain
         * (#40) sichtbar – das führte zu Oszillationen (Karte erst aufs Ziel,
         * dann wieder auf die Freistelle). Wert zwischen Freistelle-erschaffen
         * (80) und Hand→Tableau (70).
         */
        private const val TABLEAU_CONSOLIDATE_SCORE = 75

        /**
         * Konsolidierung ohne freigelegten Nutz-Zug (exposedCardHasImmediateTarget
         * false): Unter MIN_MOVE_SCORE – der Zug ist kein Kandidat mehr, die KI
         * zieht stattdessen eine Karte oder gibt ab, statt zwischen zwei Stapeln
         * hin- und herzupendeln (Oszillation).
         */
        private const val TABLEAU_CONSOLIDATE_LOW_SCORE = 20

        /**
         * Issue #33: Bonus, wenn die Folge ihre Quell-Spalte komplett leert
         * (es entsteht eine neue Freistelle).
         */
        private const val SEQUENCE_FREES_COLUMN_BONUS = 5

        /**
         * Issue #33: Abzug, wenn die Folge ein leeres Tableau-Feld belegt
         * (sie verbraucht damit eine Freistelle).
         */
        private const val SEQUENCE_EMPTY_TARGET_PENALTY = 5

        /** MEDIUM bewertet Angriffe nach der Phasen-Bewertung nur zu 75 %. */
        private const val MEDIUM_ATTACK_FACTOR = 0.75

        /**
         * Issue #35: In Führung werden Tempo-Züge um diesen Bonus aufgewertet
         * (75+15=85 überholt den regulären Streit 92-15=77).
         */
        private const val FUEHRUNG_TEMPO_BONUS = 15

        /**
         * Issue #35: In Führung werden Blockier-Züge um diesen Abzug gedämpft
         * – sie kosten Tempo, das der Führende besser in Ausspielzüge steckt.
         */
        private const val FUEHRUNG_BLOCK_ABZUG = 15

        /**
         * Issue #35: Im Rückstand werden Blockier-Züge um diesen Bonus
         * aufgewertet (92+15=107 überholt auch den Ass-Stapel-Zug 99): Den
         * führenden Gegner zu bremsen ist dann wichtiger, als die gemeinsamen
         * Ass-Stapel mitzufüttern.
         */
        private const val RUECKSTAND_BLOCK_BONUS = 15

    }
}
