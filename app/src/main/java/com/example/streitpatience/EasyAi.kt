package com.example.streitpatience

/**
 * Leichte KI (ersetzt das bisherige EASY-Verhalten) – eigene Zugauswahl,
 * bewusst einfach und friedfertig gehalten, damit menschliche Spieler eine
 * gute Gewinnchance haben.
 *
 * Grundprinzipien:
 * - FRIEDFERTIG: Es werden nur eigene Abbau-Züge bewertet (Ass-Stapel,
 *   Tableau aus Hand/Dreizehner, Tableau-Umsortierung, Folgen). Züge auf
 *   gegnerische Stapel (Streit) und auf die eigene Ablage kommen nicht als
 *   Kandidaten in Frage – die eigene Ablage bleibt dem Zugende-Fallback
 *   in [AiPlayer.fallbackAction] vorbehalten.
 * - FEHLERQUOTE: Mit [errorRate] = 0.75 wird statt des besten ein zufälliger
 *   Kandidat aus dem friedlichen Pool gewählt. Nur in 25 % der Fälle geht es
 *   direkt um den besten Zug; ein Fehlerzug kann ihn zufällig trotzdem treffen.
 *   Dadurch spielt die KI meist suboptimal, aber deterministisch über den
 *   seeded Random von [AiPlayer].
 * - PFLICHTZÜGE: Die KI prüft nicht auf Pflichtzüge und priorisiert
 *   Ass-Stapel-Züge nicht zwangsweise – offene Pflichtzüge werden so
 *   regelmäßig übersehen (der Gegner darf dann "Stopp!" rufen). Die
 *   Pflichtzug-Erzwingung in [AiPlayer.faceDownReserveAction] und das
 *   Stopp-Rufen in [AiPlayer.claimStoppIfClaimable] sind für EASY aus.
 *
 * Reine Kotlin-Logik ohne Android-Abhängigkeiten. Der Loop-Schutz wird
 * wie in [AiPlayer.bestMove] über die übergebenen besuchten Zustände
 * abgebildet, damit die KI nicht oszilliert.
 */
internal class EasyAi(
    val player: Int,
    private val random: java.util.Random,
    private val errorRate: Double = DEFAULT_ERROR_RATE
) : KiStrategy {

    /**
     * Wählt einen friedlichen Zug. Gibt null zurück, wenn es keinen gibt –
     * dann übernimmt [AiPlayer.fallbackAction] (Aufdecken/Ablegen/Zug abgeben).
     * [loopGuard] sind die bereits besuchten Brettzustände des laufenden Zugs.
     */
    override fun chooseMove(game: Game, loopGuard: Set<String>): AiAction.CardMove? {
        val candidates = mutableListOf<Pair<AiAction.CardMove, Int>>()
        for (from in game.allPiles) {
            if (!game.isSource(from)) continue
            for (to in game.allPiles) {
                if (from === to) continue
                // Friedfertig: nie auf gegnerische Stapel, nie auf die eigene
                // Ablage (Zugende) und nie auf eine Hand.
                if (to.owner >= 0 && to.owner != player) continue
                if (to.type == PileType.WASTE || to.type == PileType.HAND) continue
                if (!game.canMove(from, to)) continue
                val score = score(from, to)
                if (score > 0) candidates.add(AiAction.Play(from, to) to score)
            }
        }
        if (game.rules.sequenceMovesEnabled) {
            for (from in game.tableau) {
                for (startIndex in 0 until from.cards.lastIndex) {
                    for (to in game.tableau) {
                        if (to === from) continue
                        if (!game.canMoveSequence(from, startIndex, to)) continue
                        candidates.add(AiAction.PlaySequence(from, startIndex, to) to SEQUENCE_SCORE)
                    }
                }
            }
        }
        if (candidates.isEmpty()) return null
        // Loop-Schutz wie in bestMove: Bekannte Folgezustände meiden, solange
        // eine frische Alternative existiert.
        val pool = if (loopGuard.size > 1) {
            val fresh = candidates.filter { boardKeyAfterMove(game, it.first) !in loopGuard }
            if (fresh.isNotEmpty()) fresh else candidates
        } else candidates
        // 75 % Fehlerquote: zufälliger statt bester Zug. Nur die übrigen
        // 25 % wählen direkt den besten Kandidaten.
        if (random.nextDouble() < errorRate) return pool[random.nextInt(pool.size)].first
        // Bester Kandidat; bei Gleichstand gewinnt der zuerst gesammelte.
        var best = pool.first()
        for (candidate in pool.drop(1)) {
            if (candidate.second > best.second) best = candidate
        }
        return best.first
    }

    /** Einfache Abbau-Heuristik ohne Phasen-, Gegenzug- oder Ketten-Bewertung. */
    private fun score(from: Pile, to: Pile): Int = when {
        to.type == PileType.FOUNDATION -> if (from.type == PileType.TABLEAU) 100 else 99
        to.type == PileType.TABLEAU && to.top != null ->
            if (from.type == PileType.TABLEAU) TABLEAU_SHUFFLE_SCORE else 70
        to.type == PileType.TABLEAU ->
            if (from.type == PileType.TABLEAU) TABLEAU_SHUFFLE_SCORE else 69
        else -> 0
    }

    companion object {
        /** Anteil zufälliger statt bester Züge (0.75 = nur 25 % direkt beste Züge). */
        const val DEFAULT_ERROR_RATE = 0.75
        /** Tableau-Umsortierung ist erlaubt, aber niedrig priorisiert. */
        private const val TABLEAU_SHUFFLE_SCORE = 40
        /** Folgen-Zug (Hausregel), wie bisher zwischen Freistelle (80) und Aufbau (70). */
        private const val SEQUENCE_SCORE = 75
    }
}
