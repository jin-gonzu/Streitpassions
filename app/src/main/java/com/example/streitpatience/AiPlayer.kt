package com.example.streitpatience

import com.example.streitpatience.ai.core.AiActionExecutor
import com.example.streitpatience.ai.core.AiConfig
import com.example.streitpatience.ai.core.AiPolicy
import com.example.streitpatience.ai.core.AiTurnContext
import com.example.streitpatience.ai.core.GameAiView
import com.example.streitpatience.ai.core.PositionHistory
import com.example.streitpatience.ai.core.StateSnapshot
import com.example.streitpatience.ai.policy.EasyPolicy
import com.example.streitpatience.ai.policy.ExpertPolicy


/**
 * Einfacher Computergegner für den Einzelspieler-Modus.
 * Spielt standardmäßig als Spieler 1 (Schwarz).
 *
 * Die KI bewertet alle möglichen Züge und wählt den besten:
 * 1. Tableau-Karte auf den Ass-Stapel (100 Punkte)
 * 2. Eigene Karte (Hand/Dreizehner) auf den Ass-Stapel (99 Punkte)
 * 3. Eigene Karte auf die gegnerische Ablage – "Streit" (92 Punkte,
 *    Issue #32: attraktiveres Streit-Ziel als der Dreizehner)
 * 4. Eigene Karte auf den gegnerischen Dreizehner – "Streit" (90 Punkte;
 *    Issue #32: stark auf 0 abgewertet, wenn die Karte foundation-fertig
 *    ist (Ass oder auf einen Ass-Stapel spielbar) oder sofort tableau-
 *    fähig auf ein belegtes Tableau-Feld – solche Karten sind als
 *    Ass-Stapel-/Tableau-Material zu wertvoll, um sie im gegnerischen
 *    Dreizehner zu begraben)
 * 5. Tableau-Karte auf einen gegnerischen Stapel – "Streit" (89 Punkte;
 *    Issue #53: nur HARD wertet auf 0 ab, wenn die bewegte Karte der einzige
 *    Ass-Stapel-/Tableau-Landeplatz der bekannten nächsten Handkarte ist)
 * 6. Freistelle auf dem Tableau erschaffen durch Umsortierung (80 Punkte;
 *    Issue #34: nur mit eigener Folgekarte auf dem leeren Feld. HARD darf
 *    verdeckte Spitzen einbeziehen, MEDIUM ausschließlich offene Karten)
 * 7. Kartenfolge im Tableau gemeinsam verschieben (75 Punkte, Issue #33:
 *    nur wenn die Hausregel aktiviert ist; +5 wenn die Folge ihre Spalte
 *    komplett leert, -5 wenn sie ein leeres Tableau-Feld belegt)
 * 8. Eigene Karte ins belegte Tableau (70 Punkte)
 * 9. Eigene Karte auf eine leere Tableau-Freistelle (69 Punkte; Issue #30:
 *    nur HARD wertet gegnerische Karten vom eigenen 13er-Stapel auf 0 ab,
 *    wenn sie direkt auf ihrem verdeckten Vorgänger aufsetzen)
 *
 * Issue #35 (Phasen-/Rennbewertung): Wer zuerst seine Restkarten (Hand +
 * Ablage + Dreizehner) los ist, gewinnt. Je nach Verhältnis der Restkarten
 * beider Spieler (siehe [AiPhase]/[AiPlayer.phaseOf]) gewichtet scoreMove()
 * die Basis-Scores um: In Führung werden Tempo-Züge (Ass-Stapel-Züge und
 * eigene Ausspielzüge aufs Tableau) bevorzugt und Blockier-Züge (Streit auf
 * gegnerische Stapel) gedämpft; im Rückstand werden Blockier-Züge bevorzugt;
 * bei ausgeglichener Lage bleibt es bei der Basis-Bewertung (Status quo).
 * Auf 0 abgewertete Züge (Issues #30/#32/#34/#53) bleiben in jedem Modus
 * verboten.
 *
 * Gibt es keinen bewerteten Zug mehr, deckt die KI ihre Handkarte auf
 * (und spielt sie bei einer Gelegenheit) oder legt sie auf die eigene
 * Ablage, wodurch der Zug endet. Sind Hand und Ablage leer, wird der
 * Zug abgegeben.
 *
 * Reine Kotlin-Logik ohne Android-Abhängigkeiten, damit sie in
 * Unit-Tests vollständige Züge spielen kann.
 *
 * Die Karten-Zugauswahl liegt hinter [AiPolicy]: [EasyPolicy] implementiert EASY,
 * [GreedyAi] die Greedy-Auswahl für MEDIUM und HARD, [ExpertPolicy] die
 * suchbasierte 2-Ply-Auswahl für EXPERT. Fallbacks, Stopp-Ruf und
 * die übergreifende HARD-Zugplanung bleiben hier zentral koordiniert.
 *
 * Issue #40 (Ausgrab-Kette, nur HARD): Ein Tableau→Tableau-Zug, der eine
 * Karte freilegt, bleibt in scoreMove() unter der Mindestpunktzahl. HARD
 * gibt solchen Vorbereitungs-Zügen deshalb einen Kettenwert aus Basis-Score
 * plus Faktor × Score des besten eigenen Folgezugs, ermittelt auf einer
 * Zustandskopie. Die Greedy-Schleife in takeTurn() zieht die Restkette danach
 * automatisch. EASY und MEDIUM verwenden keine Ausgrab-Ketten und keine
 * Zug-Simulation. Auf-0-abgewertete Züge aus #30/#32/#34 bleiben verboten:
 * Der Kettenwert greift ausschließlich bei der sonst unbewerteten
 * Tableau-Umsortierung, nicht bei den abgewerteten Zugklassen.
 */
class AiPlayer(
    val player: Int = 1,
    /** Schwierigkeitsgrad der Zugauswahl (Issue #17); Default = bisherige Logik. */
    private val difficulty: AiDifficulty = AiDifficulty.HARD,
    /** Seed des EASY-Zufallsgenerators: festes Seed = reproduzierbare Züge (Tests). */
    seed: Long = DEFAULT_SEED,
    /**
     * Issue #35 (#36/#17): Restkarten-Vorsprung (eigene weniger als der
     * Gegner), ab dem die KI als führend gilt und auf Tempo umschaltet.
     * null = Stufen-Default ([AiDifficulty.defaultLeadThreshold], Issue #36).
     */
    leadThreshold: Int? = null,
    /**
     * Issue #35 (#36/#17): Restkarten-Rückstand (eigene mehr als der
     * Gegner), ab dem die KI auf Blockieren umschaltet.
     * null = Stufen-Default ([AiDifficulty.defaultTrailThreshold], Issue #36).
     */
    trailThreshold: Int? = null,
    /** Gemeinsame Policy-Konfiguration; Defaults bleiben kompatibel. */
    private val config: AiConfig = AiConfig()
) {

    /**
     * Zufallsgenerator der EASY-Zugauswahl; über das Seed steuerbar.
     * Das Seed wird gestreut (SplitMix64-Finalizer), damit aufeinanderfolgende
     * Seeds (z. B. Millisekunden-Zeitstempel) keine korrelierten Züge liefern.
     */
    private val random = java.util.Random(mixSeed(seed))

    /**
     * Loop-Schutz (Bug „schwer“: 10↔Bube-Oszillation auf einer Freistelle):
     * Brettzustände, die der laufende KI-Zug bereits durchlaufen hat, als
     * Schlüssel über alle Stapel und Karten. chooseAction() trägt den Ausgangs-
     * zustand ein, executeNext() nach jedem ausgeführten Zug den Folgezustand;
     * bestMove() meidet Kandidaten, die auf einen bereits besuchten Zustand
     * zurückspringen – es sei denn, es gibt keine Alternative (dann greift der
     * ungefilterte Pool, die KI bleibt nicht stehen). Zurückgesetzt wird die
     * Menge, sobald ein neuer KI-Zug beginnt: letzter Historie-Eintrag stammt
     * dann vom Gegner (previousCurrentPlayer != player) oder die Historie ist
     * leer (neues Spiel). Issue #49: Nur echt erreichte Zustände dürfen hier
     * stehen – die Zugplanung (planTurn) trägt ihre Simulations-Zustände in
     * den eigenen Satz [planVisitedStates] ein, damit ein abgebrochener Plan
     * den Kandidatenfilter nicht mit nie erreichten Zuständen füttert.
     */
    private val visitedTurnStates = HashSet<String>()
    private val positionHistory = PositionHistory(visitedTurnStates)

    /**
     * Loop-Schutz der Zugplanung (Issue #49): Simulations-Zustände aus
     * planTurn(), damit die Planung selbst nicht oszilliert. Der Satz wird
     * zu Beginn jeder Planung geleert und danach verworfen; er füttert
     * niemals den Loop-Schutz der echten Zugausführung.
     */
    private val planVisitedStates = HashSet<String>()
    private val planPositionHistory = PositionHistory(planVisitedStates)

    /**
     * Satz, den der Kandidatenfilter in bestMove() gerade als Loop-Schutz
     * sieht: während der laufenden Planung die Simulations-Zustände
     * ([planVisitedStates]), sonst die echt erreichten Zustände
     * ([visitedTurnStates]).
     */
    private var loopGuardStates: MutableSet<String> = visitedTurnStates
    private val actionExecutor = AiActionExecutor()

    /**
     * Optionaler Diagnose-Hook (Simulation/Unit-Tests): wird in [executeNext]
     * nach der Aktionswahl und vor der Ausführung aufgerufen – der Spielstand
     * ist dabei noch unverändert. Default null; ohne Listener ändert sich das
     * Spielverhalten nicht (kein zusätzlicher Zufallsverbrauch o. Ä.).
     */
    var onActionChosen: ((Game, AiAction) -> Unit)? = null

    /**
     * Zugreihenfolge (nur HARD): Zu Zugbeginn plant die KI die komplette Folge
     * auf einer Simulationskopie (serialize/deserialize) und arbeitet sie danach
     * ab. [turnPlan] hält die geplanten Aktionen (mit echten Spiel-Stapeln),
     * [planAfterKeys] den erwarteten Brettzustand nach jeder Aktion,
     * [planBaseKey] den Zustand bei der Planung, [planPos] die Abarbeitungs-
     * position. Ändert sich der echte Zustand (z. B. neu aufgedeckte Karte
     * am Dreizehner/der Hand oder eine externe Änderung), wird neu geplant.
     * EASY/MEDIUM planen nicht: EASY wählt zufällig, MEDIUM pro Schritt greedy.
     */
    private val turnPlan = mutableListOf<AiAction>()
    private val planAfterKeys = mutableListOf<String>()
    private var planPos = 0
    private var planBaseKey = ""

    /**
     * Effektive Phasen-Schwellwerte (Issue #35/#36): expliziter Konstruktor-
     * Parameter oder Stufen-Default der Schwierigkeit (EASY = Phasen-
     * Bewertung aus, MEDIUM = weite Schwellwerte, HARD = Standard 4).
     */
    val leadThreshold: Int = leadThreshold ?: difficulty.defaultLeadThreshold
    val trailThreshold: Int = trailThreshold ?: difficulty.defaultTrailThreshold
    /** Bewertungsheuristik (Refactoring Schritt 3a: Klasse in AiScoring.kt). */
    private val scoring = AiScoring(player, difficulty, this.leadThreshold, this.trailThreshold)
    /** Gegenzug-Bewertung (Refactoring Schritt 3b: Klasse in AiOpponentReply.kt). */
    private val opponentReply = AiOpponentReply(player, scoring)
    /** Ausgrab-Ketten (Refactoring Schritt 3c: Klasse in AiDigChains.kt). */
    private val digChains = AiDigChains(player, difficulty, opponentReply)
    /** Greedy-Zugauswahl für MEDIUM und HARD. */
    private val greedyAi = GreedyAi(player, difficulty, scoring, opponentReply, digChains)
    /** Lernfreundliche Policy mit kontrollierter Zufälligkeit, nur für EASY. */
    private val easyPolicy = EasyPolicy(config)
    /** Suchbasierte 2-Ply-Minimax-Policy, nur für EXPERT. */
    private val expertPolicy = ExpertPolicy(player)
    /** Austauschbare Karten-Zugauswahl der aktiven Schwierigkeitsstufe. */
    private val moveStrategy: AiPolicy = when (difficulty) {
        AiDifficulty.EASY -> easyPolicy
        AiDifficulty.EXPERT -> expertPolicy
        else -> greedyAi
    }

    /**
     * Wählt die nächste Aktion der KI aus, ohne sie auszuführen.
     * Gibt [AiAction.None] zurück, wenn das Spiel vorbei ist oder
     * die KI gar nicht am Zug ist.
     */
    fun chooseAction(game: Game): AiAction {
        if (game.isGameOver() || game.currentPlayer != player) return AiAction.None

        // Loop-Schutz: Neuer KI-Zug beginnt, wenn der letzte Historie-Eintrag
        // vom Gegner stammt (oder die Historie leer ist) – besuchte Zustände
        // und ggf. vorhandene Zugreihenfolge zurücksetzen.
        if (isNewTurn(game)) {
            positionHistory.clear()
            clearTurnPlan()
        }
        positionHistory.record(game)

        // HARD: feste Zugreihenfolge abarbeiten; bei Zustandsänderung neu planen.
        if (difficulty == AiDifficulty.HARD && turnPlan.isNotEmpty()) {
            // Issue #50: Bricht die Planung vorzeitig ab (Loop-Erkennung oder
            // 128-Aktions-Deckel), bleibt nur ein Präfix, dessen Abarbeitung
            // den Zug nicht beendet – planPos kann dann turnPlan.size
            // erreichen, während currentPlayer unverändert bleibt. Nie über
            // die Plan-Grenze hinaus zugreifen: Reste verwerfen und neu planen.
            if (planPos >= turnPlan.size) {
                if (BuildConfig.DEBUG) {
                    GameLog.add("KI chooseAction: Zugfolge abgearbeitet, Zug läuft weiter – neu planen")
                }
                clearTurnPlan()
            } else {
                val expected = if (planPos == 0) planBaseKey else planAfterKeys[planPos - 1]
                if (planStateKey(game) == expected) {
                    if (BuildConfig.DEBUG) {
                        val a = turnPlan[planPos]
                        GameLog.add("KI chooseAction: Plan-Aktion ${planPos + 1}/${turnPlan.size} = " +
                            describeAction(game, a))
                    }
                    return turnPlan[planPos]
                }
                if (BuildConfig.DEBUG) {
                    GameLog.add("KI chooseAction: Zustand hat sich geändert – Zugfolge neu planen")
                }
                clearTurnPlan()
            }
        }
        if (difficulty == AiDifficulty.HARD && turnPlan.isEmpty()) {
            planTurn(game)
            if (planPos < turnPlan.size) {
                if (BuildConfig.DEBUG) {
                    val a = turnPlan[planPos]
                    GameLog.add("KI chooseAction: return frischer Plan[$planPos] of ${turnPlan.size}: " +
                        describeAction(game, a))
                }
                return turnPlan[planPos]
            }
        }

        // EASY und EXPERT dürfen keine Pflichtzüge übersehen (Stopp-Regel):
        // Bei EASY gilt das trotz schwacher Strategie, bei EXPERT würde die
        // Suche sonst Streit-Züge (Restkarten-Differenz +2) über Pflicht-
        // Foundation-Züge (+1) stellen und dafür "Stopp!"-reif werden.
        // HARD übersieht Pflichtzüge nicht, weil Foundation-Züge in seiner
        // Heuristik immer den Höchstscore haben.
        if ((difficulty == AiDifficulty.EASY || difficulty == AiDifficulty.EXPERT) &&
            game.rules.stoppRuleEnabled && game.hasFoundationMove(player)
        ) {
            mandatoryFoundationMove(game)?.let { return it }
        }

        // Erst nach der HARD-Planung bzw. bei den nicht planenden Stufen
        // darf eine freie Aufdeckaktion auf dem echten Spiel ausgeführt werden.
        faceDownReserveAction(game)?.let { return it }

        if (difficulty == AiDifficulty.EASY) {
            val easyMove = bestMove(game)
            if (easyMove != null) {
                if (BuildConfig.DEBUG) {
                    GameLog.add(
                        "KI chooseAction: EasyPolicy ${GameLog.pile(easyMove.from)} -> " +
                            GameLog.pile(easyMove.to)
                    )
                }
                return easyMove
            }
            return fallbackAction(game)
        }

        if (BuildConfig.DEBUG) GameLog.add("KI chooseAction: bestMove suchen (player=$player)")
        val move = bestMove(game)
        if (BuildConfig.DEBUG) GameLog.add("KI chooseAction: bestMove fertig")
        if (BuildConfig.DEBUG) {
            if (move != null) {
                GameLog.add("KI wählt: ${GameLog.pile(move.from)} -> ${GameLog.pile(move.to)} " +
                    "(Score ${candidateScore(game, move)})")
            } else {
                GameLog.add("KI: kein bestMove, Fallback. Hand=${GameLog.pile(game.hands[player])} " +
                    "Waste=${GameLog.pile(game.wastes[player])}")
            }
        }
        move?.let { return it }

        return fallbackAction(game)
    }

    /**
     * "Stopp!"-Ruf der KI: Ist ein Stopp-Anspruch gegen den Gegner offen
     * ([Game.stoppClaimableFor] != null und != KI-Spieler), löst die KI ihn
     * sofort ein ([Game.claimStopp]). Übersieht der menschliche Spieler einen
     * Pflichtzug, ruft die KI damit sofort "Stopp!" – außer bei EASY: Die
     * leichte KI ruft nie "Stopp!" (siehe EasyPolicy.kt).
     *
     * @return true, wenn die KI gerufen hat
     */
    fun claimStoppIfClaimable(game: Game): Boolean {
        // Die leichte KI ruft nie "Stopp!".
        if (difficulty == AiDifficulty.EASY) return false
        val offender = game.stoppClaimableFor ?: return false
        if (offender == player || game.isGameOver()) return false
        return game.claimStopp(player)
    }

    /**
     * Liefert bei aktivierter Stopp-Regel einen offenen Foundation-Pflichtzug.
     * Tableau-Pflichtzüge (P1) haben Vorrang vor Pflichtzügen von eigenen
     * Stapeln (P2). Ohne offenen Pflichtzug wird null zurückgegeben.
     */
    private fun mandatoryFoundationMove(game: Game): AiAction.Play? {
        if (!game.rules.stoppRuleEnabled || !game.hasFoundationMove(player)) return null
        val foundationMoves = game.prioritizedMoves()
            .filter {
                it.second.type == PileType.FOUNDATION &&
                    foundationSlotOk(game, it.first.top, it.second)
            }
        val move = if (game.hasFoundationMoveFrom(player, PileType.TABLEAU)) {
            foundationMoves.firstOrNull { it.first.type == PileType.TABLEAU }
        } else {
            foundationMoves.firstOrNull()
        } ?: return null
        return AiAction.Play(move.first, move.second)
    }

    /**
     * Aktion für eine verdeckte 13er-Spitze: Bei aktivem Stopp und offenem
     * Foundation-Pflichtzug wird dieser statt des verbotenen TapReserve
     * geliefert. Ohne Pflichtzug ist TapReserve die freie Informationsaktion.
     */
    private fun faceDownReserveAction(game: Game): AiAction? {
        val top = game.reserves[player].top ?: return null
        if (top.faceUp) return null
        if (game.rules.stoppRuleEnabled && game.hasFoundationMove(player)) {
            return mandatoryFoundationMove(game)
        }
        return AiAction.TapReserve
    }

    /**
     * Fallback ohne bewerteten Zug: Verdeckte 13er-Top-Karte aufdecken,
     * Handkarte aufdecken, aufgedeckte Handkarte auf die eigene Ablage legen
     * (Zugende), Ablage zurücknehmen oder – bei leerer Hand und Ablage – den
     * Zug abgeben (TapHand/Passen).
     */
    private fun fallbackAction(game: Game): AiAction {
        faceDownReserveAction(game)?.let { return it }
        val hand = game.hands[player]
        val top = hand.top
        if (top != null && !top.faceUp) {
            if (BuildConfig.DEBUG) GameLog.add("KI deckt Handkarte auf: ${GameLog.card(top)}")
            return AiAction.TapHand
        }
        if (top != null) {
            if (BuildConfig.DEBUG) GameLog.add("KI legt Handkarte ab (Zugende): ${GameLog.card(top)}")
            return AiAction.Play(hand, game.wastes[player])
        }
        if (game.wastes[player].cards.isNotEmpty()) {
            if (BuildConfig.DEBUG) GameLog.add("KI nimmt Ablage zurück")
            return AiAction.TapHand
        }
        if (BuildConfig.DEBUG) GameLog.add("KI gibt Zug ab")
        return AiAction.TapHand
    }

    /** Anzahl tatsächlich ausgeführter Tableau-Umsortierungen im aktuellen Zug. */
    private fun tableauShufflesThisTurn(game: Game): Int {
        val turnStart = game.moveHistory.indexOfLast { it.previousCurrentPlayer != player } + 1
        return game.moveHistory.subList(turnStart, game.moveHistory.size).count {
            it.kind == MoveKind.MOVE &&
                it.from.type == PileType.TABLEAU && it.to.type == PileType.TABLEAU
        }
    }

    /** True, wenn ein neuer KI-Zug beginnt (letzter Historie-Eintrag vom Gegner / Historie leer). */
    private fun isNewTurn(game: Game): Boolean {
        val lastEntry = game.moveHistory.lastOrNull()
        return lastEntry == null || lastEntry.previousCurrentPlayer != player
    }

    private fun clearTurnPlan() {
        turnPlan.clear()
        planAfterKeys.clear()
        planPos = 0
        planBaseKey = ""
    }

    /** Nach erfolgreicher Ausführung: geplante Aktion abhaken. */
    private fun onPlannedActionDone(action: AiAction) {
        if (planPos < turnPlan.size && turnPlan[planPos] == action) planPos++
    }

    /**
     * Plant die komplette Zugreihenfolge des KI-Zugs auf einer Simulationskopie:
     * wiederholt bestMove()/Fallback auf dem Klon, bis der Zug dort endet. Der
     * Loop-Schutz (planVisitedStates über die Simulations-Zustände) verhindert,
     * dass die Planung selbst oszilliert. Issue #49: Die Sim-Zustände laufen in
     * einem eigenen Satz, der nach der Planung verworfen wird – der Loop-Schutz
     * der echten Zugausführung (visitedTurnStates) bleibt unangetastet und wird
     * weiterhin nur mit echt erreichten Zuständen gefüttert. Die geplanten
     * Aktionen werden auf die echten Spiel-Stapel übersetzt (gleiche
     * allPiles-Reihenfolge wie in der Kopie).
     */
    private fun planTurn(game: Game, maxActions: Int = 128) {
        clearTurnPlan()
        planPositionHistory.clear()
        planBaseKey = planStateKey(game)
        val sim = StateSnapshot.of(game).game
        // Issue #49: Während der Planung sieht der Kandidatenfilter in
        // bestMove() die Simulations-Zustände statt der echten Zugzustände.
        loopGuardStates = planVisitedStates
        // Simulations-Züge (sim.move auf der Kopie) nicht ins GameLog schreiben.
        val previousMuted = GameLog.muted
        GameLog.muted = true
        // Debug: geplante Sim-Züge sammeln (muted unterdrückt add()) und nach der Planung ausgeben.
        val debugPlan = if (BuildConfig.DEBUG) mutableListOf<String>() else null
        // Sim-Aktionen werden parallel in simPlan gesammelt (nur sim-Stapel!).
        // turnPlan bekommt die gemappten game-Aktionen erst ganz am Ende – der
        // Loop-Replay unten darf nur sim-Stapel an sim.move übergeben, sonst
        // mutiert sim.move(a.from, a.to) mit game-Stapeln das echte Spiel.
        val simPlan = mutableListOf<AiAction>()
        if (BuildConfig.DEBUG) debugPlan?.add("deserialize check: boardKey(game)==boardKey(sim) -> ${boardKey(game) == boardKey(sim)}")
        try {
            var n = 0
            while (n < maxActions && sim.currentPlayer == player && !sim.isGameOver()) {
                if (!planPositionHistory.record(sim)) {
                    // Loop in der Planung: Die letzte Aktion hat zu einem bereits
                    // besuchten Zustand geführt. Letzte Aktion zurücknehmen und
                    // stattdessen den Fallback spielen (Karte ziehen/ablegen) –
                    // so endet der Plan mit einem produktivem Zug statt zu oszillieren.
                    if (BuildConfig.DEBUG) GameLog.add("KI planTurn: Loop in der Planung erkannt – letzter Zug wird durch Fallback ersetzt")
                    if (simPlan.isNotEmpty()) {
                        simPlan.removeAt(simPlan.lastIndex)
                        planAfterKeys.removeAt(planAfterKeys.lastIndex)
                        // Sim auf den Zustand vor der letzten Aktion zurücksetzen
                        sim.deserialize(game.serialize())
                        for (a in simPlan) {
                            actionExecutor.execute(sim, a, player)
                        }
                    }
                    val fb = fallbackAction(sim)
                    if (fb is AiAction.None) break
                    if (debugPlan != null && fb is AiAction.CardMove)
                        debugPlan.add("Plan ${n + 1} (Loop-Fallback): ${describeCardMove(sim, fb)}")
                    actionExecutor.execute(sim, fb, player)
                    if (debugPlan != null && fb is AiAction.CardMove) {
                        val realFb = toRealAction(game, sim, fb) as? AiAction.CardMove
                        if (realFb != null)
                            debugPlan.add("Mapping Plan ${n + 1} (Loop): sim ${GameLog.pile(fb.from)} -> ${GameLog.pile(fb.to)}  =>  game ${GameLog.pile(realFb.from)} -> ${GameLog.pile(realFb.to)}")
                    }
                    simPlan.add(fb)
                    planAfterKeys.add(planStateKey(sim))
                    n++
                    continue
                }
                val simAction: AiAction =
                    faceDownReserveAction(sim) ?: bestPlanningMove(sim) ?: fallbackAction(sim)
                if (simAction is AiAction.None) break
                if (debugPlan != null && simAction is AiAction.CardMove)
                    debugPlan.add("Plan ${n + 1}: ${describeCardMove(sim, simAction)}")
                actionExecutor.execute(sim, simAction, player)
                if (debugPlan != null && simAction is AiAction.CardMove) {
                    val realAction = toRealAction(game, sim, simAction) as? AiAction.CardMove
                    if (realAction != null)
                        debugPlan.add("Mapping Plan ${n + 1}: sim ${GameLog.pile(simAction.from)} -> ${GameLog.pile(simAction.to)}  =>  game ${GameLog.pile(realAction.from)} -> ${GameLog.pile(realAction.to)}")
                }
                simPlan.add(simAction)
                planAfterKeys.add(planStateKey(sim))
                n++
            }
        } finally {
            // Planung beendet (auch im Fehlerfall): Der Kandidatenfilter läuft
            // wieder über die echt erreichten Zustände des laufenden Zugs.
            loopGuardStates = visitedTurnStates
            GameLog.muted = previousMuted
        }
        // Erst jetzt sim -> game mappen: toRealAction liest nur Stapel-Indizes
        // (sim.allPiles ist seit deserialize stabil); sim wird ab hier nicht
        // mehr verändert, das echte game wurde während der Planung nie berührt.
        turnPlan.clear()
        for (a in simPlan) turnPlan.add(toRealAction(game, sim, a))
        if (BuildConfig.DEBUG) {
            debugPlan?.forEach { GameLog.add("KI planTurn: $it") }
            GameLog.add("KI planTurn: ${turnPlan.size} Aktionen geplant")
        }
    }

    /** Beschreibt eine Aktion mit den aktuellen Karten für das Ausführungs-Log. */
    private fun describeAction(game: Game, action: AiAction): String = when (action) {
        is AiAction.Play -> "Play(${GameLog.pile(action.from)} -> ${GameLog.pile(action.to)} " +
            "Karte=${GameLog.card(action.from.top)})"
        is AiAction.PlaySequence -> "PlaySequence(${GameLog.pile(action.from)} ab Index ${action.startIndex} -> " +
            "${GameLog.pile(action.to)})"
        AiAction.TapHand -> "TapHand(Hand=${GameLog.pile(game.hands[player])} " +
            "Top=${GameLog.card(game.hands[player].top)})"
        AiAction.TapReserve -> "TapReserve(Reserve=${GameLog.pile(game.reserves[player])} " +
            "Top=${GameLog.card(game.reserves[player].top)})"
        AiAction.None -> "None"
    }

    /** Loggt Erfolg und resultierende Stapel einer tatsächlich ausgeführten KI-Aktion. */
    private fun logExecutionResult(game: Game, action: AiAction, success: Boolean, movedCard: Card?) {
        if (!BuildConfig.DEBUG) return
        val cardInfo = movedCard?.let { " Karte=${GameLog.card(it)}" } ?: ""
        val details = when (action) {
            is AiAction.Play ->
                "fromTop=${GameLog.card(action.from.top)} toTop=${GameLog.card(action.to.top)}"
            is AiAction.PlaySequence ->
                "fromTop=${GameLog.card(action.from.top)} toTop=${GameLog.card(action.to.top)}"
            AiAction.TapHand -> "Hand=${GameLog.pile(game.hands[player])} Waste=${GameLog.pile(game.wastes[player])}"
            AiAction.TapReserve -> "Reserve=${GameLog.pile(game.reserves[player])} " +
                "Top=${GameLog.card(game.reserves[player].top)} faceUp=${game.reserves[player].top?.faceUp}"
            AiAction.None -> "keine Aktion"
        }
        GameLog.add("KI executeNext: Ergebnis=$success$cardInfo $details currentPlayer=${game.currentPlayer}")
    }

    /**
     * Führt genau eine Aktion der KI aus.
     * @return false, wenn keine Aktion möglich war
     */
    fun executeNext(game: Game): Boolean {
        if (BuildConfig.DEBUG) GameLog.add("KI executeNext: chooseAction aufrufen (currentPlayer=${game.currentPlayer})")
        val action = chooseAction(game)
        onActionChosen?.invoke(game, action)
        if (BuildConfig.DEBUG) GameLog.add("KI executeNext: action=${describeAction(game, action)}")
        val movedCard = if (BuildConfig.DEBUG) when (action) {
            is AiAction.Play -> action.from.top
            is AiAction.PlaySequence -> action.from.cards.getOrNull(action.startIndex)
            else -> null
        } else null
        if (BuildConfig.DEBUG) {
            when (action) {
                is AiAction.Play -> GameLog.add("KI executeNext: game.move starten")
                is AiAction.PlaySequence -> GameLog.add("KI executeNext: game.moveSequence starten")
                AiAction.TapHand -> GameLog.add("KI executeNext: tapHand starten")
                AiAction.TapReserve -> GameLog.add("KI executeNext: tapReserve starten")
                AiAction.None -> GameLog.add("KI executeNext: None -> false")
            }
        }
        val result = actionExecutor.execute(game, action, player)
        val ok = result.success
        if (ok) {
            onPlannedActionDone(action)
            positionHistory.record(game)
        } else {
            when (action) {
                is AiAction.Play, is AiAction.PlaySequence, AiAction.TapReserve -> clearTurnPlan()
                else -> {}
            }
        }
        if (action !== AiAction.None) {
            logExecutionResult(game, action, ok, movedCard)
        }
        if (!ok && BuildConfig.DEBUG) {
            when (action) {
                is AiAction.Play -> GameLog.add(
                    "KI-Fehler: move(${GameLog.pile(action.from)} -> ${GameLog.pile(action.to)}) " +
                        "abgelehnt – Grund: ${game.moveRejectionReason(action.from, action.to)}"
                )
                is AiAction.PlaySequence -> GameLog.add(
                    "KI-Fehler: moveSequence(${GameLog.pile(action.from)} ab Index " +
                        "${action.startIndex} -> ${GameLog.pile(action.to)}) abgelehnt – Grund: " +
                        game.moveSequenceRejectionReason(action.from, action.startIndex, action.to)
                )
                else -> {}
            }
        }
        return ok
    }

    /**
     * Spielt den kompletten Zug der KI, bis der Spielerwechsel oder
     * das Spielende eintritt.
     * @return Anzahl der ausgeführten Aktionen
     */
    fun takeTurn(game: Game, maxActions: Int = 128): Int {
        if (BuildConfig.DEBUG) GameLog.add("KI takeTurn: Start (player=$player, currentPlayer=${game.currentPlayer})")
        var actions = 0
        try {
            while (actions < maxActions && game.currentPlayer == player && !game.isGameOver()) {
                if (BuildConfig.DEBUG) GameLog.add("KI takeTurn: Schleife actions=$actions")
                if (!executeNext(game)) {
                    if (BuildConfig.DEBUG) GameLog.add("KI takeTurn: executeNext=false -> break")
                    break
                }
                actions++
            }
            if (BuildConfig.DEBUG) GameLog.add("KI takeTurn: Ende actions=$actions gameOver=${game.isGameOver()} currentPlayer=${game.currentPlayer}")
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                GameLog.add("KI-Fehler nach Zugbeginn (actions=$actions): ${e.message ?: e.javaClass.simpleName}")
            }
            throw e
        }
        return actions
    }

    /**
     * HARD-Planung: Zuerst die normale Score-Auswahl. Liefert sie keinen Zug,
     * werden legale Freistellen-Züge auf Kopien simuliert. Nur Züge, die nach
     * freien Aufdeckaktionen einen bewerteten Folgezug ermöglichen, kommen in den Plan.
     */
    private fun bestPlanningMove(game: Game): AiAction.CardMove? {
        bestMove(game)?.let { return it }
        val snapshot = game.serialize()
        var best: AiAction.CardMove? = null
        var bestScore = 0
        for (move in freistellenCandidates(game)) {
            if (boardKeyAfterMove(game, move) in loopGuardStates) continue
            val score = simulatedFollowUpScore(snapshot, game, move)
            if (score > bestScore) {
                bestScore = score
                best = move
            }
        }
        return best
    }

    /** Simuliert einen Kandidaten und bewertet den nächsten bewerteten Zug. */
    private fun simulatedFollowUpScore(
        snapshot: String,
        game: Game,
        move: AiAction.Play
    ): Int {
        val fromIndex = game.allPiles.indexOf(move.from)
        val toIndex = game.allPiles.indexOf(move.to)
        if (fromIndex < 0 || toIndex < 0) return 0
        val sim = StateSnapshot.ofJson(snapshot).game
        val executed = sim.move(sim.allPiles[fromIndex], sim.allPiles[toIndex])
        if (!executed) return 0
        if (sim.isGameOver() || sim.currentPlayer != player) return 0
        return followUpScoreAfterReveals(sim, 2)
    }

    /** Berücksichtigt beim Look-ahead auch das kostenlose Aufdecken/Umlegen. */
    private fun followUpScoreAfterReveals(state: Game, revealsLeft: Int): Int {
        bestMove(state)?.let { return maxOf(1, candidateScore(state, it)) }
        if (revealsLeft <= 0) return 0
        var best = 0

        val reserve = state.reserves[player]
        if (reserve.top?.faceUp == false) {
            val clone = StateSnapshot.of(state).game
            clone.tapReserve(clone.reserves[player])
            best = maxOf(best, followUpScoreAfterReveals(clone, revealsLeft - 1))
        }

        val hand = state.hands[player]
        val canTurnWaste = hand.cards.isEmpty() && state.wastes[player].cards.isNotEmpty()
        if (hand.top?.faceUp == false || canTurnWaste) {
            val clone = StateSnapshot.of(state).game
            clone.tapHand(clone.hands[player])
            best = maxOf(best, followUpScoreAfterReveals(clone, revealsLeft - 1))
        }
        return best
    }

    /**
     * Delegiert die Karten-Zugauswahl an die für die Stufe gewählte [AiPolicy].
     * HARD-Planung und Look-aheads verwenden denselben Weg wie chooseAction().
     */
    private fun bestMove(game: Game): AiAction.CardMove? =
        moveStrategy.chooseMove(
            GameAiView(game),
            AiTurnContext(
                player, loopGuardStates, random, config, tableauShufflesThisTurn(game)
            )
        )

    /** Dünner Delegate an die Bewertungsheuristik in [AiScoring]. */
    private fun candidateScore(game: Game, move: AiAction.CardMove): Int =
        scoring.candidateScore(game, move)

    fun phaseOf(game: Game, playerIdx: Int = player): AiPhase =
        scoring.phaseOf(game, playerIdx)

    companion object {
        /**
         * Issue #35: Standard-Schwelle der Restkarten-Differenz, ab der die
         * KI als führend gilt (Konstruktor-Parameter leadThreshold, für die
         * Schwierigkeitsgrade #17 konfigurierbar).
         */
        const val DEFAULT_LEAD_THRESHOLD = 4

        /**
         * Issue #35: Standard-Schwelle der Restkarten-Differenz, ab der die
         * KI im Rückstand gilt (Konstruktor-Parameter trailThreshold, für die
         * Schwierigkeitsgrade #17 konfigurierbar).
         */
        const val DEFAULT_TRAIL_THRESHOLD = 4

        /** Standard-Seed der EASY-Zufallsauswahl (Tests nutzen eigene Seeds). */
        const val DEFAULT_SEED = 20261217L

        /** Streut das Seed (SplitMix64), damit ähnliche Seeds unabhängige Züge ergeben. */
        private fun mixSeed(seed: Long): Long {
            var z = seed - 0x61C8864680B583EBL // + 0x9E3779B97F4A7C15 (SplitMix64)
            z = (z xor (z ushr 30)) * -0x40A7B89F4B3CE0E5L
            z = (z xor (z ushr 27)) * -0x6B2FB644ECCEEE15L
            return z xor (z ushr 31)
        }
    }
}
