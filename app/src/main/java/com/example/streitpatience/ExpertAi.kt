package com.example.streitpatience

/**
 * EXPERTE-KI (Schwierigkeitsstufe [AiDifficulty.EXPERTE]).
 *
 * Informationsmodell:
 * - Die KI kennt alle eigenen Karten vollständig – auch die eigenen verdeckten
 *   Karten (owner == KI-Spieler), egal auf welchem Stapel sie liegen.
 * - Von gegnerischen Karten kennt sie nur die sichtbaren Informationen. Die
 *   Identitäten (Farbe/Rang) verdeckter gegnerischer Karten (faceUp == false,
 *   owner != KI-Spieler) sind unbekannt; ihre Reihenfolge darf nicht als
 *   sicheres Wissen verwendet werden. (Jeder Spieler hat ein eigenes volles
 *   52er-Deck – die verdeckten gegnerischen Karten stammen aus der
 *   gegnerischen Deck-Hälfte abzüglich der sichtbaren gegnerischen Karten.)
 * - Die Strategie maximiert die erwartete Gewinnwahrscheinlichkeit über alle
 *   gegnerischen Kartenreihenfolgen, die mit den sichtbaren Informationen
 *   konsistent sind: Dazu werden Determinisierungen der verdeckten gegnerischen
 *   Karten gebildet (bei wenigen verdeckten Karten alle Permutationen, sonst
 *   eine feste Stichprobe aus einem Seed, der nur vom sichtbaren Zustand abhängt)
 *   und der Erwartungswert über die Determinisierungen gebildet.
 *
 * Suchmodell:
 * - Expectimax über Aktionen (Tiefe = Anzahl Aktionen): Max-Knoten am KI-Zug,
 *   Min-Knoten am Gegnerzug (adversariell – die KI maximiert die Gewinn-
 *   wahrscheinlichkeit gegen bestmögliches gegnerisches Spiel), Endwert 1/0
 *   bei Sieg/Niederlage der KI (Unentschieden zählt nicht als Sieg; laut
 *   Aufgabenstellung gibt es ohnehin kein Unentschieden – freiwilliges Beenden
 *   des menschlichen Spielers ist Aufgabe und Sieg für die EXPERTE, siehe
 *   [Game.resign]).
 * - Pflichtzüge und Stopp sind vollständig im Modell: Eine Aktion, die einen
 *   Stopp-Anspruch gegen den ziehenden Spieler hinterlässt
 *   ([Game.stoppClaimableFor]), wird am KI-Knoten verworfen, sobald eine
 *   claim-freie Alternative existiert (dadurch kann die EXPERTE keinen
 *   Pflichtzug übersehen und keinen Stopp-Anspruch des Spielers erzeugen).
 *   Am Gegner-Knoten wird ein solcher Anspruch sofort durch
 *   [Game.claimStopp] der KI eingelöst ("Stopp!"-Ruf im Suchmodell).
 * - Die MUST_PLAY-Handregel wird respektiert: Bei spielbarer offener Handkarte
 *   ([Game.mustPlayHandCard]) ist das Ablegen auf den eigenen Waste keine
 *   legale Aktion.
 *
 * Limits:
 * - Die Suche arbeitet mit explizitem Zeit-, Knoten- und Speicherlimit
 *   ([ExpertLimits]); eine unbegrenzte Vollberechnung der ganzen Partie findet
 *   nicht statt. Innerhalb der Limits wird die Gewinnwahrscheinlichkeit
 *   maximiert; am Tiefenlimit wird eine Heuristik (Restkarten-Rennen) verwendet.
 * - Cache (Transpositionstabelle): Ein Eintrag wird nur wiederverwendet, wenn
 *   sichtbarer Brettzustand, eigene Karteninformation, Gegner-Belief (d.h. die
 *   determinisierten verdeckten Karten), aktueller Spieler, Regeln und
 *   Stopp-Zustand identisch sind – der Schlüssel enthält exactly diese Daten.
 * - Simulationen laufen auf Deep-Copies und verändern das reale Spiel nicht.
 * - Die Strategie wird nach jeder Zustandsänderung neu berechnet (pro Aktion
 *   wird [chooseAction] erneut aufgerufen).
 *
 * Reine Kotlin-Logik ohne Android-Abhängigkeiten (wie AiPlayer), damit Unit-Tests
 * vollständige Züge spielen können.
 */
class ExpertAiEngine(
    val player: Int,
    seed: Long,
    val limits: ExpertLimits = ExpertLimits()
) {

    /** Explizite Limits der Suche (Zeit/Knoten/Speicher) – siehe Klassendoku. */
    data class ExpertLimits(
        /** Hartes Zeitlimit pro Neuberechnung (ms). */
        val maxTimeMs: Long = 900,
        /** Maximale Anzahl ausgewerteter Suchknoten pro Neuberechnung. */
        val maxNodes: Int = 12000,
        /** Maximale Einträge der Transpositionstabelle (Speicherlimit). */
        val maxTranspositions: Int = 40000,
        /** Maximale Suchtiefe in Aktionen ab dem Wurzelknoten. */
        val maxDepth: Int = 60,
        /** Stichprobengröße der Determinisierungen bei vielen verdeckten Karten. */
        val determinizations: Int = 12,
        /** Bis zu dieser Anzahl verdeckter gegnerischer Karten werden ALLE
         *  Permutationen enumeriert (5! = 120), darüber nur Stichproben. */
        val fullPermutationLimit: Int = 5
    )

    private data class TtEntry(val depth: Int, val value: Double)

    private val baseSeed = mixSeed(seed)

    /** Loop-Schutz der echten Zugausführung: bereits erreichte Brettzustände des laufenden KI-Zugs. */
    private val visitedTurnKeys = HashSet<String>()

    /**
     * Harte Obergrenze für Aktionen innerhalb eines KI-Zugs. Der Loop-Schutz über
     * [visitedTurnKeys] allein garantiert keine kurze Zuglänge (der Pfad der
     * Maximalwert-Aktionen kann hunderte distincte Zustände durchlaufen, bevor er
     * sich wiederholt). Überschreitet die Zuglänge diese Grenze, wird – falls
     * vorhanden – eine zugbeendende Aktion gewählt. Deutlich unter dem
     * Sicherheitsnetz der GameView (maxAiStepsPerTurn = 400) und takeTurn (128).
     */
    private val HARD_TURN_STEP_LIMIT = 96

    /** Anzahl der in diesem KI-Zug bereits gewählten Aktionen. */
    private var turnSteps = 0

    /** Transpositionstabelle – Schlüssel siehe Klassendoku (Cache-Bedingung). */
    private val tt = HashMap<String, TtEntry>()

    private var nodes = 0

    /**
     * Toleranz um den Maximalwert, innerhalb der die Fortschrittsklasse entscheidet.
     * Muss DEUTLICH unter dem Heuristikgewicht einer Restkarte (1/104 ≈ 0.0096) liegen,
     * damit echte Wertunterschiede (z. B. Freistelle bauen vs. nur aufdecken) per Wert
     * entscheiden und nicht von der Klasse überschrieben werden. Reine Shuffle-Loops
     * haben exakt gleiche Werte (0 < Toleranz) und werden weiter über die Klasse beendet.
     */
    private val PROGRESS_EPS = 0.001

    /** Test/Debug: Anzahl der Neuberechnungen (chooseAction/rootValues). */
    internal var searchCount = 0

    /** Test/Debug: Anzahl der Cache-Treffer (Transpositionstabelle). */
    internal var ttHits = 0

    /** Test/Debug: Werte der Wurzelaktionen der letzten Neuberechnung. */
    internal var lastRootValues: List<Pair<AiAction, Double>> = emptyList()

    /** Test/Debug: Anzahl der Determinisierungen der letzten Neuberechnung. */
    internal var lastDeterminizationCount = 0

    // ========== Öffentliche API ==========

    /**
     * Wählt die nächste Aktion der EXPERTE aus, ohne sie auszuführen.
     * Wird nach jeder Zustandsänderung (auch mitten im Zug) neu berechnet.
     */
    fun chooseAction(game: Game): AiAction {
        if (game.isGameOver() || game.currentPlayer != player) return AiAction.None
        if (isNewTurn(game)) {
            visitedTurnKeys.clear()
            turnSteps = 0
        }
        // Loop-Schutz vorbereiten: Wurzelaktionen, deren Folgezustand im laufenden
        // Zug bereits besucht wurde, meiden – solange Alternativen existieren.
        val allActions = legalActions(game)
        val fresh = allActions.filter { resultKey(game, it) !in visitedTurnKeys }
        var pool = if (fresh.isNotEmpty()) fresh else allActions
        if (fresh.isEmpty()) {
            // Alle Folgezustände bereits besucht: nur noch zugbeendende Aktionen
            // zulassen (sonst Oszillation bis zur Aktionsgrenze).
            val ending = pool.filter { endsTurn(it, game) }
            if (ending.isNotEmpty()) pool = ending
        }
        if (turnSteps >= HARD_TURN_STEP_LIMIT) {
            // Harte Zuglängen-Begrenzung: ab dieser Schrittzahl nur noch
            // zugbeendende Aktionen (damit der Zug zuverlässig endet).
            val ending = pool.filter { endsTurn(it, game) }
            if (ending.isNotEmpty()) pool = ending
        }
        if (pool.isEmpty()) {
            turnSteps++
            return AiAction.TapHand
        }
        val roots = rootValues(game, pool)
        if (roots.isEmpty()) {
            turnSteps++
            return AiAction.TapHand
        }
        // Höchster Erwartungswert. Kandidaten innerhalb einer kleinen Toleranz um das
        // Maximum werden nach Fortschrittsklasse bevorzugt – sonst könnten wertgleiche
        // Tableau-Shuffles den Zug endlos in die Länge ziehen (jede Stellung ist neu,
        // der Loop-Schutz greift nicht): Zugende > Restkarten reduzieren > Aufdecken.
        val maxV = roots.maxOf { it.second }
        val near = roots.filter { it.second >= maxV - PROGRESS_EPS }
        var best = near.first()
        for (candidate in near.drop(1)) {
            val pc = progressClass(candidate.first, game)
            val pb = progressClass(best.first, game)
            if (pc > pb || (pc == pb && candidate.second > best.second)) best = candidate
        }
        resultKey(game, best.first)?.let { visitedTurnKeys.add(it) }
        turnSteps++
        return best.first
    }

    /**
     * Fortschrittsklasse einer Wurzelaktion (für die Gleichstands-Wahl):
     * 4 = beendet den Zug, 3 = eigener Fortschritt: verringert die eigenen Restkarten
     * (Hand/Ablage/Dreizehner -> Tableau/Foundation/gegnerischer Stapel) ODER creates
     * eine Freistelle (Tableau-Zug, der die Quellspalte leert – monotone Abnahme der
     * belegten Felder, also terminierungsicher), 2 = deckt eine eigene verdeckte Karte
     * auf, 1 = sonst (z. B. Tableau-Shuffle ohne Freistelle).
     */
    private fun progressClass(a: AiAction, game: Game): Int = when (a) {
        is AiAction.Play -> when {
            a.to.type == PileType.WASTE && a.to.owner == player -> 4
            a.from.type == PileType.HAND || a.from.type == PileType.RESERVE ||
                (a.from.type == PileType.WASTE && a.from.owner == player) -> 3
            // Tableau-Zug, dessen Quellfeld danach leer ist -> Freistelle
            a.from.type == PileType.TABLEAU && a.from.cards.size == 1 -> 3
            else -> 1
        }
        is AiAction.PlaySequence -> if (a.startIndex == 0) 3 else 1 // leere Spalte = Freistelle
        is AiAction.TapHand ->
            if (game.hands[player].cards.isEmpty() && game.wastes[player].cards.isEmpty()) 4
            else if (game.hands[player].top?.faceUp == false) 2
            else 1
        is AiAction.TapReserve ->
            if (game.reserves[player].top?.faceUp == false) 2 else 1
        AiAction.None -> 0
    }

    /** True, wenn [a] den Zug des KI-Spielers beendet (Ablage auf eigenen Waste / Passen). */
    private fun endsTurn(a: AiAction, game: Game): Boolean = when (a) {
        is AiAction.Play -> a.to.type == PileType.WASTE && a.to.owner == player
        is AiAction.TapHand -> game.hands[player].cards.isEmpty() && game.wastes[player].cards.isEmpty()
        else -> false
    }

    /**
     * Bewertet alle legalen Wurzelaktionen mit der erwarteten
     * Gewinnwahrscheinlichkeit der KI (Mittel über die Determinisierungen).
     * Wird von [chooseAction] genutzt und ist für Tests exponiert.
     */
    internal fun rootValues(game: Game): List<Pair<AiAction, Double>> =
        rootValuesWithDets(game, determinizations(game), computePool(game))

    /** Wie [rootValues], aber über einen vorgegebenen Aktions-Pool (z. B. mit Loop-Schutz). */
    internal fun rootValues(game: Game, pool: List<AiAction>): List<Pair<AiAction, Double>> =
        rootValuesWithDets(game, determinizations(game), pool)

    /**
     * Test-Hook: Bewerte mit genau EINER Determinisierung – der tatsächlichen
     * Kartenreihenfolge (deepClone ohne Umbesetzung). Dient dem Nachweis, dass
     * [rootValues] tatsächlich den Mittelwert über alle Determinisierungen bildet.
     */
    internal fun rootValuesSingleDet(game: Game): List<Pair<AiAction, Double>> =
        rootValuesWithDets(game, listOf(deepClone(game)), computePool(game))

    /** Test-Hook: Die Determinisierungen zum Zustand (für Mittelwert-Nachweise). */
    internal fun determinizationsForTest(game: Game): List<Game> = determinizations(game)

    /** Test-Hook: Bewerte mit vorgegebenen Determinisierungen. */
    internal fun rootValuesWithGivenDets(game: Game, dets: List<Game>): List<Pair<AiAction, Double>> =
        rootValuesWithDets(game, dets, computePool(game))

    /** Test-Hook: TT-Schlüssel zum Zustand (Cache-Bedingung: Regeln/Stopp/Spieler enthalten). */
    internal fun ttKeyForTest(g: Game): String = ttKey(g, g.rules.toJson().toString())

    /** Alle legalen Wurzelaktionen mit Loop-Schutz (bereits besuchte Folgezustände meiden). */
    private fun computePool(game: Game): List<AiAction> {
        val actions = legalActions(game)
        val fresh = actions.filter { resultKey(game, it) !in visitedTurnKeys }
        return if (fresh.isNotEmpty()) fresh else actions
    }

    private fun rootValuesWithDets(
        game: Game,
        dets: List<Game>,
        pool: List<AiAction>
    ): List<Pair<AiAction, Double>> {
        searchCount++
        nodes = 0
        lastDeterminizationCount = dets.size
        val deadline = System.currentTimeMillis() + limits.maxTimeMs
        if (pool.isEmpty()) {
            lastRootValues = emptyList()
            return emptyList()
        }
        val rulesKey = game.rules.toJson().toString()
        val out = ArrayList<Pair<AiAction, Double>>(pool.size)
        GameLog.muted = true
        try {
            for (a in pool) {
                var sum = 0.0
                for (d in dets) {
                    val sim = deepClone(d)
                    if (!applyAction(sim, mapAction(game, sim, a))) continue
                    sum += search(sim, limits.maxDepth - 1, deadline, rulesKey)
                }
                out.add(a to sum / dets.size)
            }
        } finally {
            GameLog.muted = false
        }
        lastRootValues = out
        return out
    }

    // ========== Suche ==========

    /**
     * Expectimax: [depth] verbleibende Aktionen. Max am KI-Knoten, Min am
     * Gegnerknoten. Liefert die Gewinnwahrscheinlichkeit der KI in [0, 1].
     */
    private fun search(g: Game, depth: Int, deadline: Long, rulesKey: String): Double {
        terminalValue(g)?.let { return it }
        if (depth <= 0) return heuristic(g)
        val key = ttKey(g, rulesKey)
        tt[key]?.let { entry ->
            if (entry.depth >= depth) {
                ttHits++
                return entry.value
            }
        }
        // Erst nach dem TT-Lookup zählen: Cache-Treffer verbrauchen keine Knoten.
        if (++nodes > limits.maxNodes || System.currentTimeMillis() > deadline) {
            // Limit-Treffer: Heuristikwert cachen, damit wiederholte Neuberechnungen
            // auf identischem Zustand (Cache-Bedingung erfüllt) stabil bleiben.
            val h = heuristic(g)
            if (tt.size < limits.maxTranspositions) tt[key] = TtEntry(depth, h)
            return h
        }
        val actions = legalActions(g)
        if (actions.isEmpty()) return heuristic(g)
        val maximize = g.currentPlayer == player
        var best = if (maximize) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY
        for (a in actions) {
            val sim = deepClone(g)
            if (!applyAction(sim, mapAction(g, sim, a))) continue
            // Stopp-Ruf im Suchmodell: Wer einen Pflichtzug liegen lässt, bekommt
            // sofort "Stopp!" vom Nicht-Säumigen (am Gegnerknoten ruft die KI).
            sim.stoppClaimableFor?.let { offender -> sim.claimStopp(1 - offender) }
            val v = search(sim, depth - 1, deadline, rulesKey)
            best = if (maximize) maxOf(best, v) else minOf(best, v)
        }
        if (best == Double.NEGATIVE_INFINITY || best == Double.POSITIVE_INFINITY) {
            best = heuristic(g)
        }
        if (tt.size < limits.maxTranspositions) tt[key] = TtEntry(depth, best)
        return best
    }

    /** Endwert: 1 = KI gewinnt, 0 = KI verliert (Unentschieden zählt nicht als Sieg). */
    private fun terminalValue(g: Game): Double? {
        g.winner?.let { return if (it == player) 1.0 else 0.0 }
        if (g.isDraw) return 0.0
        // checkWinner()-Bedingung für den Spieler am Zug (leer = gewonnen)
        if (restCards(g, g.currentPlayer) == 0) {
            return if (g.currentPlayer == player) 1.0 else 0.0
        }
        return null
    }

    /** Heuristik am Tiefen-/Zeitlimit: Restkarten-Rennen (weniger Restkarten = Führung). */
    private fun heuristic(g: Game): Double {
        val own = restCards(g, player)
        val opp = restCards(g, 1 - player)
        if (own == 0) return 1.0
        if (opp == 0) return 0.0
        return (0.5 + (opp - own) / 104.0).coerceIn(0.0, 1.0)
    }

    private fun restCards(g: Game, p: Int): Int =
        g.hands[p].cards.size + g.wastes[p].cards.size + g.reserves[p].cards.size

    // ========== Legale Aktionen ==========

    /**
     * Alle legalen Aktionen des Spielers am Zug im Suchmodell:
     * - Einzelkarten-Züge ([Game.canMove]) und Folgen-Züge ([Game.canMoveSequence])
     * - freie Aktionen: Handkarte aufdecken / Ablage wenden / passen (TapHand),
     *   13er-Top aufdecken (TapReserve)
     * - Zugende: offene Handkarte auf den eigenen Waste (nur wenn die
     *   MUST_PLAY-Regel es nicht verbietet)
     *
     * Pflichtzug-/Stopp-Filter: Hat der ziehende Spieler einen offenen
     * Ass-Stapel-Pflichtzug, begründen alle anderen Aktionen einen Stopp-Anspruch
     * gegen ihn. Am KI-Knoten werden solche Aktionen verworfen, sobald eine
     * claim-freie Alternative existiert – die EXPERTE übersieht dadurch nie
     * einen Pflichtzug und erzeugt keinen Stopp-Anspruch des Spielers.
     */
    private fun legalActions(g: Game): List<AiAction> {
        val all = mutableListOf<AiAction>()
        val hand = g.hands[g.currentPlayer]
        val waste = g.wastes[g.currentPlayer]
        val reserve = g.reserves[g.currentPlayer]
        for (from in g.allPiles) {
            if (!g.isSource(from)) continue
            for (to in g.allPiles) {
                if (to === from) continue
                if (g.canMove(from, to)) all.add(AiAction.Play(from, to))
            }
        }
        if (g.rules.sequenceMovesEnabled) {
            for (from in g.tableau) {
                for (startIndex in 0 until from.cards.lastIndex) {
                    for (to in g.tableau) {
                        if (to !== from && g.canMoveSequence(from, startIndex, to)) {
                            all.add(AiAction.PlaySequence(from, startIndex, to))
                        }
                    }
                }
            }
        }
        if (hand.top?.faceUp == false) all.add(AiAction.TapHand)
        if (hand.cards.isEmpty() && waste.cards.isNotEmpty()) all.add(AiAction.TapHand)
        if (hand.cards.isEmpty() && waste.cards.isEmpty()) all.add(AiAction.TapHand)
        if (reserve.top?.faceUp == false) all.add(AiAction.TapReserve)
        // MUST_PLAY: Offene, auf Ass-Stapel/Tableau spielbare Handkarte darf nicht
        // auf die eigene Ablage gelegt werden (Zugende wäre regelwidrig).
        if (g.mustPlayHandCard()) {
            all.removeAll { it is AiAction.Play && it.from === hand && it.to === waste }
        }
        // Stopp-Filter am KI-Knoten (siehe Doku): Nur nötig, wenn ein Pflichtzug
        // offen ist – sonst kann keine Aktion einen Anspruch begründen.
        if (g.rules.stoppRuleEnabled && g.currentPlayer == player && g.hasFoundationMove(player)) {
            val claimFree = all.filter { a -> simulateLeavesNoClaim(g, a) }
            if (claimFree.isNotEmpty()) return claimFree
        }
        return all
    }

    /** Simuliert [a] auf einer Kopie: true, wenn kein Stopp-Anspruch gegen den Zieher entsteht. */
    private fun simulateLeavesNoClaim(g: Game, a: AiAction): Boolean {
        val sim = deepClone(g)
        if (!applyAction(sim, mapAction(g, sim, a))) return false
        return sim.stoppClaimableFor == null
    }

    // ========== Determinisierung (Gegner-Belief) ==========

    /**
     * Erzeugt die Determinisierungen des aktuellen Zustands: Deep-Copies des
     * Spiels, in denen die verdeckten gegnerischen Karten (faceUp == false,
     * owner != KI) mit Karten aus der gegnerischen Deck-Hälfte besetzt werden,
     * die nicht sichtbar sind – bei wenigen verdeckten Karten alle
     * Permutationen, sonst [ExpertLimits.determinizations] Stichproben.
     *
     * Der Zufall wird pro Aufruf aus (Seed, sichtbarer Zustand) abgeleitet:
     * Identische sichtbare Information (unabhängig von der tatsächlichen
     * Reihenfolge der verdeckten Karten) ergibt identische Determinisierungen –
     * permutiert man die verdeckten gegnerischen Karten, ändert sich die
     * Entscheidung der EXPERTE nicht.
     */
    private fun determinizations(game: Game): List<Game> {
        val hidden = mutableListOf<Pair<Int, Int>>() // (Pile-Index, Karten-Index)
        for ((pi, pile) in game.allPiles.withIndex()) {
            for ((ci, card) in pile.cards.withIndex()) {
                if (!card.faceUp && card.owner != player) hidden.add(pi to ci)
            }
        }
        val base = deepClone(game)
        if (hidden.isEmpty()) return listOf(base)
        // Pool: die gegnerische Deck-Hälfte (jeder Spieler hat ein eigenes volles
        // 52er-Deck, owner == 1 - player) abzüglich der sichtbaren (faceUp)
        // gegnerischen Karten. Genau die verdeckten gegnerischen Karten sind also
        // der Pool – eigene Karten (andere Deck-Hälfte) gehen nicht ein.
        val visibleOpp = HashSet<String>()
        for (pile in game.allPiles) {
            for (card in pile.cards) {
                if (card.faceUp && card.owner != player) {
                    visibleOpp.add(card.suit.name + ":" + card.rank)
                }
            }
        }
        val pool = Suit.values().flatMap { s ->
            (1..13).map { r -> Card(s, r, 1 - player, faceUp = false) }
        }.filter { (it.suit.name + ":" + it.rank) !in visibleOpp }
        val rng = kotlin.random.Random(baseSeed xor visibleKey(game).hashCode().toLong())
        // Im echten Spiel (alle 52 Karten auf dem Brett) gilt pool.size == hidden.size.
        // Falls verdeckte Karten fehlen (nur in künstlichen Test-Stellungen), wird eine
        // seeded Teilmenge des Pools gewählt – abhängig nur von sichtbaren Informationen.
        val chosen = if (pool.size == hidden.size) pool
            else if (pool.size > hidden.size) pool.shuffled(rng).take(hidden.size)
            else return listOf(base)
        val result = ArrayList<Game>()
        if (hidden.size <= limits.fullPermutationLimit) {
            // Alle Permutationen enumerieren (Reihenfolge fest, aber alle Kombinationen).
            val indices = IntArray(chosen.size) { it }
            fun permute(k: Int) {
                if (result.size >= limits.maxNodes.coerceAtLeast(1) * 4) return
                if (k == indices.size) {
                    result.add(assignPermutation(base, hidden, chosen, indices))
                    return
                }
                for (i in k until indices.size) {
                    indices[k] = indices[i].also { indices[i] = indices[k] }
                    permute(k + 1)
                    indices[k] = indices[i].also { indices[i] = indices[k] }
                }
            }
            permute(0)
        } else {
            repeat(limits.determinizations) {
                val shuffled = chosen.shuffled(rng)
                result.add(assignPermutation(base, hidden, shuffled, IntArray(chosen.size) { it }))
            }
        }
        return result.ifEmpty { listOf(base) }
    }

    /** Belegt die verdeckten Positionen [hidden] mit den Pool-Karten gemäß [order]. */
    private fun assignPermutation(
        base: Game,
        hidden: List<Pair<Int, Int>>,
        pool: List<Card>,
        order: IntArray
    ): Game {
        val clone = deepClone(base)
        for ((idx, pos) in hidden.withIndex()) {
            val (pi, ci) = pos
            clone.allPiles[pi].cards[ci] = pool[order[idx]]
        }
        return clone
    }

    // ========== Hilfsfunktionen ==========

    private fun isNewTurn(game: Game): Boolean {
        val lastEntry = game.moveHistory.lastOrNull()
        return lastEntry == null || lastEntry.previousCurrentPlayer != player
    }

    /** Wendet [a] (auf [source] bezogen) auf [target] an; false bei None/nicht ausführbar. */
    private fun applyAction(target: Game, a: AiAction): Boolean = when (a) {
        is AiAction.Play -> target.move(a.from, a.to)
        is AiAction.PlaySequence -> target.moveSequence(a.from, a.startIndex, a.to)
        is AiAction.TapHand -> {
            target.tapHand(target.hands[target.currentPlayer])
            true
        }
        is AiAction.TapReserve -> target.tapReserve(target.reserves[target.currentPlayer])
        AiAction.None -> false
    }

    /** Bildet eine Aktion von [source]-Stapeln auf die Stapel von [target] ab (gleiche Reihenfolge). */
    private fun mapAction(source: Game, target: Game, a: AiAction): AiAction = when (a) {
        is AiAction.Play -> AiAction.Play(
            target.allPiles[source.allPiles.indexOf(a.from)],
            target.allPiles[source.allPiles.indexOf(a.to)]
        )
        is AiAction.PlaySequence -> AiAction.PlaySequence(
            target.allPiles[source.allPiles.indexOf(a.from)],
            a.startIndex,
            target.allPiles[source.allPiles.indexOf(a.to)]
        )
        else -> a
    }

    /**
     * Schlüssel des Brettzustands nach Ausführung von [a] (ohne das Spiel zu
     * verändern) – für den Loop-Schutz der Zugausführung.
     */
    private fun resultKey(game: Game, a: AiAction): String? {
        val sim = deepClone(game)
        if (!applyAction(sim, mapAction(game, sim, a))) return null
        return boardKey(sim)
    }

    /** Deep-Copy: neue Card-Instanzen (faceUp-Änderungen dürfen das Original nicht treffen). */
    private fun deepClone(g: Game): Game {
        val c = Game.emptyState()
        c.currentPlayer = g.currentPlayer
        c.winner = g.winner
        c.isDraw = g.isDraw
        c.stoppClaimableFor = g.stoppClaimableFor
        c.stoppHint = g.stoppHint
        c.vsAi = g.vsAi
        c.rules = g.rules
        for ((i, pile) in g.allPiles.withIndex()) {
            c.allPiles[i].cards.addAll(pile.cards.map { Card(it.suit, it.rank, it.owner, it.faceUp) })
        }
        // Historie mit umgebogenen Stapel-/Karten-Referenzen (claimStopp im
        // Suchmodell darf das Original nicht verändern).
        c.moveHistory.clear()
        for (e in g.moveHistory) {
            val from = c.allPiles.getOrNull(g.allPiles.indexOf(e.from)) ?: continue
            val to = c.allPiles.getOrNull(g.allPiles.indexOf(e.to)) ?: continue
            val card = e.card?.let { card -> findCard(c, g, card) }
            c.moveHistory.add(e.copy(from = from, to = to, card = card))
        }
        return c
    }

    /** Sucht die Kopie von [card] (aus dem Quellspiel [src]) im Klon [c]. */
    private fun findCard(c: Game, src: Game, card: Card): Card? {
        for ((pi, pile) in src.allPiles.withIndex()) {
            val idx = pile.cards.indexOfFirst { it === card }
            if (idx >= 0) return c.allPiles[pi].cards.getOrNull(idx)
        }
        return null
    }

    /** Schlüssel über alle Stapel und Karten (sichtbar + eigene + determinisierte Belief). */
    private fun boardKey(g: Game): String =
        g.allPiles.joinToString(";") { pileKey(it.type, it.owner, it.cards) }

    /**
     * TT-Schlüssel: sichtbarer Brettzustand + eigene Karteninformation +
     * Gegner-Belief (determinisierte verdeckte Karten) + aktueller Spieler +
     * Regeln + Stopp-Zustand + Spielende – identisch heißt cache-tauglich.
     */
    private fun ttKey(g: Game, rulesKey: String): String =
        boardKey(g) + "|p=" + g.currentPlayer +
            "|w=" + (g.winner?.toString() ?: "-") + "|d=" + g.isDraw +
            "|s=" + (g.stoppClaimableFor?.toString() ?: "-") + "|" + rulesKey

    /**
     * Schlüssel des SICHTBAREN Zustands (verdeckte gegnerische Karten nur als
     * Platzhalter) – Seed für die Determinisierung, damit die Entscheidung nicht
     * von der tatsächlichen Reihenfolge der verdeckten Karten abhängt.
     */
    private fun visibleKey(g: Game): String = buildString {
        append("p=").append(g.currentPlayer)
            .append("|w=").append(g.winner ?: "-")
            .append("|d=").append(g.isDraw)
            .append("|s=").append(g.stoppClaimableFor ?: "-")
        for (pile in g.allPiles) {
            append(';').append(pile.type.ordinal).append(':').append(pile.owner).append('[')
            for (card in pile.cards) {
                if (card.faceUp || card.owner == player) {
                    append(card.suit.ordinal).append('.').append(card.rank)
                        .append('.').append(card.owner).append(';')
                } else {
                    append("?");
                }
            }
            append(']')
        }
    }

    private fun pileKey(type: PileType, owner: Int, cards: List<Card>): String =
        type.ordinal.toString() + ":" + owner + "[" +
            cards.joinToString(",") {
                "${it.suit.ordinal}.${it.rank}.${it.owner}.${if (it.faceUp) '1' else '0'}"
            } + "]"

    private fun mixSeed(seed: Long): Long {
        var z = seed - 0x61C8864680B583EBL
        z = (z xor (z ushr 30)) * -0x40A7B89F4B3CE0E5L
        z = (z xor (z ushr 27)) * -0x6B2FB644ECCEEE15L
        return z xor (z ushr 31)
    }
}
