package com.example.streitpatience

import kotlin.math.abs
import kotlin.math.roundToInt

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
 *    Issue #53: auf 0 abgewertet, wenn die bewegte Karte der einzige
 *    Ass-Stapel-/Tableau-Landeplatz der bekannten nächsten Handkarte ist –
 *    die Handkarte stürbe sonst nach dem Streit auf der eigenen Ablage)
 * 6. Freistelle auf dem Tableau erschaffen durch Umsortierung (80 Punkte;
 *    Issue #34: nur wenn die KI im selben Zug eine eigene Folgekarte
 *    (aufgedeckte Hand-Top oder Reserve-Top) laut baseCanMove auf das
 *    leere Feld legen kann; sonst wird der Zug auf 0 abgewertet)
 * 7. Kartenfolge im Tableau gemeinsam verschieben (75 Punkte, Issue #33:
 *    nur wenn die Hausregel aktiviert ist; +5 wenn die Folge ihre Spalte
 *    komplett leert, -5 wenn sie ein leeres Tableau-Feld belegt)
 * 8. Eigene Karte ins belegte Tableau (70 Punkte)
 * 9. Eigene Karte auf eine leere Tableau-Freistelle (69 Punkte; Issue #30:
 *    gegnerische Karten vom eigenen 13er-Stapel, die dort direkt auf ihrem
 *    Vorgänger aufsetzen, werden auf 0 abgewertet - der Gegner stapelt sie
 *    sonst sofort zurueck)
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
 * Issue #40 (Ausgrab-Kette): Ein Tableau→Tableau-Zug, der eine Karte
 * freilegt (Quellstapel hält danach noch Karten), bleibt in scoreMove()
 * mit 0 Punkten unter der Mindestpunktzahl – die KI könnte eingegrabene
 * Karten nie freilegen. bestMove() gibt solchen Vorbereitungs-Zügen
 * deshalb einen Kettenwert: Basis-Score plus Faktor × Score des besten
 * eigenen Folgezug im selben Zug (Tiefe 1), ermittelt auf einer Zustands-
 * kopie (serialize/deserialize wie in rankByOpponentReply(), Issue #31).
 * Ein Prefilter simuliert nur, wenn die neu aufgedeckte Karte schon jetzt
 * ein sofortiges Ziel hat (foundation-fertig, Streit-Passung, Tableau-
 * Ziel). Die Greedy-Schleife in takeTurn() zieht die Restkette danach
 * automatisch. Stufen (Issue #36-Modell): HARD wichtet den Folgezug zur
 * Hälfte (ein 100er-Folgezug hebt den Vorbereitungs-Zug auf 85 – zwischen
 * Freistelle 80 und Streit 89), MEDIUM nur zu einem Viertel, EASY bewertet
 * gar keine Kette. Auf-0-abgewertete Züge aus #30/#32/#34 bleiben verboten:
 * Der Kettenwert greift ausschließlich bei der sonst unbewerteten
 * Tableau-Umsortierung, nicht bei den abgewerteten Zugklassen.
 */
sealed interface AiAction {
    /**
     * Gemeinsame Basis der beiden Karten-Züge: Quelle und Ziel des Zugs.
     * (Issue #33: neben dem Einzelkarten-Zug gibt es den Folgen-Zug.)
     */
    sealed interface CardMove : AiAction {
        val from: Pile
        val to: Pile
    }

    data class Play(override val from: Pile, override val to: Pile) : CardMove

    /**
     * Kartenfolge verschieben (Issue #33, Hausregel sequenceMovesEnabled):
     * Die gültige Folge ab [startIndex] im Tableau-Stapel [from] wandert als
     * Ganzes auf [to] (Ausführung via Game.moveSequence()). Nur Folgen ab
     * zwei Karten – Einzelkarten laufen über den normalen [Play]-Kandidaten.
     */
    data class PlaySequence(
        override val from: Pile,
        val startIndex: Int,
        override val to: Pile
    ) : CardMove

    data object TapHand : AiAction

    /**
     * Eigene 13er-Stapel-Top-Karte manuell aufdecken (Game.tapReserve).
     * Freie Aktion ohne Zugwechsel – die KI führt sie aus, wenn die
     * Top-Karte ihres Dreizehner-Stapels verdeckt ist und kein offener
     * Foundation-Pflichtzug das Umdrehen bei aktivem Stopp verbietet.
     */
    data object TapReserve : AiAction
    data object None : AiAction
}

/**
 * Schwierigkeitsgrade des Computergegners (Issue #17) – steuern nur, wie
 * unter den regelkonformen Zügen ausgewählt wird ([AiPlayer.bestMove]):
 *
 * - [EASY]: wählt gleichverteilt zufällig unter allen bewerteten Zügen –
 *   bewusst suboptimal, damit Anfänger mithalten können.
 * - [MEDIUM]: wählt zur Hälfte den besten Zug, zur Hälfte zufällig.
 * - [HARD]: wählt immer den besten Zug (bisherige Logik).
 *
 * Issue #36 füllt die Stufen mit den Heuristiken aus #31–#35 (Mapping siehe
 * [defaultLeadThreshold]/[defaultTrailThreshold] und die Stufen-Parameter in
 * [AiPlayer.bestMove]): HARD nutzt alles im vollen Umfang (Minimax-lite aus
 * #31 mit Faktor 0.5/Top-4, Phasen-Bewertung aus #35 ab den Standard-
 * Schwellwerten), MEDIUM bewertet Gegenzüge nur abgeschwächt (#31-light:
 * Faktor 0.25, Top-2) und schaltet die Phasen-Bewertung erst bei klarer
 * Führung bzw. klarem Rückstand um (weite Schwellwerte), EASY verzichtet
 * ganz auf Phasen-Modi und bleibt beim reinen, seeded Zufalls-Wählen.
 *
 * EASY und MEDIUM ziehen ihre Zufälligkeit aus einem seeded Random
 * ([AiPlayer] Konstruktor-Parameter `seed`), damit Unit-Tests deterministisch
 * sind. Reine Kotlin-Logik ohne Android-Abhängigkeiten.
 */
enum class AiDifficulty {
    EASY, MEDIUM, HARD;

    /**
     * Issue #36 (#17/#35): Standard-Restkartenschwelle, ab der die Stufe die
     * Spiellage als Führung wertet und auf Tempo umschaltet. Kann im
     * AiPlayer-Konstruktor individuell überschrieben werden.
     * - EASY: Phasen-/Rennbewertung deaktiviert (nie FUEHRUNG, nur Status quo),
     * - MEDIUM: erst bei klarem Vorsprung (6 Karten) Tempo spielen,
     * - HARD: bisheriger Standard aus Issue #35 (4 Karten).
     */
    internal val defaultLeadThreshold: Int
        get() = when (this) {
            EASY -> PHASE_DISABLED_THRESHOLD
            MEDIUM -> MEDIUM_PHASE_THRESHOLD
            HARD -> AiPlayer.DEFAULT_LEAD_THRESHOLD
        }

    /**
     * Issue #36 (#17/#35): Standard-Restkartenschwelle für den Rückstand
     * (Blockieren statt Tempo), analog [defaultLeadThreshold].
     */
    internal val defaultTrailThreshold: Int
        get() = when (this) {
            EASY -> PHASE_DISABLED_THRESHOLD
            MEDIUM -> MEDIUM_PHASE_THRESHOLD
            HARD -> AiPlayer.DEFAULT_TRAIL_THRESHOLD
        }

    companion object {
        /** Liest einen gespeicherten Namen; unlesbare Werte ergeben [default]. */
        fun parse(name: String?, default: AiDifficulty = MEDIUM): AiDifficulty =
            if (name == null) default
            else runCatching { valueOf(name) }.getOrDefault(default)

        /**
         * Issue #36: Deaktiviert die Phasen-Bewertung – mehr Karten als die
         * 52 des Decks kann keiner der beiden Spieler als Vorsprung haben.
         */
        private const val PHASE_DISABLED_THRESHOLD = 100

        /** Issue #36: MEDIUM schaltet erst bei klaren Lagen (6 Karten) um. */
        private const val MEDIUM_PHASE_THRESHOLD = 6
    }
}

/**
 * Spiellage im Rennen um die wenigsten Restkarten (Issue #35): Wer zuerst
 * Hand, Ablage und Dreizehner leer hat, gewinnt – das Verhältnis der
 * Restkarten beider Spieler bestimmt, welche Zugart scoreMove() bevorzugt:
 *
 * - [FUEHRUNG]: Die KI hat deutlich weniger Restkarten als der Gegner –
 *   Tempo-Züge (Ass-Stapel-Züge, eigene Ausspielzüge aufs Tableau) werden
 *   bevorzugt, Blockier-Züge gedämpft.
 * - [RUECKSTAND]: Die KI hat deutlich mehr Restkarten – Blockier-Züge
 *   (Streit auf gegnerische Stapel) werden bevorzugt, um den Gegner zu
 *   bremsen, statt die gemeinsamen Ass-Stapel mitzufüttern.
 * - [STATUS_QUO]: Ausgeglichene Lage – bisherige Basis-Bewertung.
 *
 * Die Schwellwerte sind Konstruktor-Parameter des AiPlayer (für die
 * Schwierigkeitsgrade aus Issue #17 konfigurierbar; null = Stufen-Default
 * der Schwierigkeit, Issue #36: EASY aus, MEDIUM weite Schwellwerte,
 * HARD Standard).
 */
enum class AiPhase {
    FUEHRUNG,
    RUECKSTAND,
    STATUS_QUO
}

class AiPlayer(
    val player: Int = 1,
    /** Schwierigkeitsgrad der Zugauswahl (Issue #17); Default = bisherige Logik. */
    private val difficulty: AiDifficulty = AiDifficulty.HARD,
    /** Seed des Zufallsgenerators: festes Seed = reproduzierbare Züge (Tests). */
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
    trailThreshold: Int? = null
) {

    /**
     * Zufallsgenerator der Zugauswahl (EASY/MEDIUM); über das Seed steuerbar.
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

    /**
     * Loop-Schutz der Zugplanung (Issue #49): Simulations-Zustände aus
     * planTurn(), damit die Planung selbst nicht oszilliert. Der Satz wird
     * zu Beginn jeder Planung geleert und danach verworfen; er füttert
     * niemals den Loop-Schutz der echten Zugausführung.
     */
    private val planVisitedStates = HashSet<String>()

    /**
     * Satz, den der Kandidatenfilter in bestMove() gerade als Loop-Schutz
     * sieht: während der laufenden Planung die Simulations-Zustände
     * ([planVisitedStates]), sonst die echt erreichten Zustände
     * ([visitedTurnStates]).
     */
    private var loopGuardStates: MutableSet<String> = visitedTurnStates

    /**
     * Zugreihenfolge (nur HARD): Zu Zugbeginn plant die KI die komplette Folge
     * auf einer Simulationskopie (serialize/deserialize) und arbeitet sie danach
     * ab. [turnPlan] hält die geplanten Aktionen (mit echten Spiel-Stapeln),
     * [planAfterKeys] den erwarteten Brettzustand nach jeder Aktion,
     * [planBaseKey] den Zustand bei der Planung, [planPos] die Abarbeitungs-
     * position. Ändert sich der echte Zustand (z. B. neu aufgedeckte Karte
     * am Dreizehner/der Hand oder eine externe Änderung), wird neu geplant.
     * EASY/MEDIUM planen nicht – sie entscheiden pro Schritt (Zufall pro Schritt).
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
            visitedTurnStates.clear()
            clearTurnPlan()
        }
        visitedTurnStates.add(boardKey(game))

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

        // Erst nach der HARD-Planung bzw. bei den nicht planenden Stufen
        // darf eine freie Aufdeckaktion auf dem echten Spiel ausgeführt werden.
        faceDownReserveAction(game)?.let { return it }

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
     * Pflichtzug, ruft die KI damit sofort "Stopp!" – für alle Stufen gleich.
     *
     * @return true, wenn die KI gerufen hat
     */
    fun claimStoppIfClaimable(game: Game): Boolean {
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
            .filter { it.second.type == PileType.FOUNDATION }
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
        planVisitedStates.clear()
        planBaseKey = planStateKey(game)
        val sim = Game.emptyState()
        sim.deserialize(game.serialize())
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
                if (!planVisitedStates.add(boardKey(sim))) {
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
                            when (a) {
                                is AiAction.Play -> sim.move(a.from, a.to)
                                is AiAction.PlaySequence ->
                                    sim.moveSequence(a.from, a.startIndex, a.to)
                                is AiAction.TapHand -> sim.tapHand(sim.hands[player])
                                is AiAction.TapReserve -> sim.tapReserve(sim.reserves[player])
                                AiAction.None -> {}
                            }
                        }
                    }
                    val fb = fallbackAction(sim)
                    if (fb is AiAction.None) break
                    if (debugPlan != null && fb is AiAction.CardMove)
                        debugPlan.add("Plan ${n + 1} (Loop-Fallback): ${describeCardMove(sim, fb)}")
                    when (fb) {
                        is AiAction.Play -> sim.move(fb.from, fb.to)
                        is AiAction.PlaySequence ->
                            sim.moveSequence(fb.from, fb.startIndex, fb.to)
                        is AiAction.TapHand -> sim.tapHand(sim.hands[player])
                        is AiAction.TapReserve -> sim.tapReserve(sim.reserves[player])
                        AiAction.None -> {}
                    }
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
                when (simAction) {
                    is AiAction.Play -> sim.move(simAction.from, simAction.to)
                    is AiAction.PlaySequence ->
                        sim.moveSequence(simAction.from, simAction.startIndex, simAction.to)
                    is AiAction.TapHand -> sim.tapHand(sim.hands[player])
                    is AiAction.TapReserve -> sim.tapReserve(sim.reserves[player])
                    AiAction.None -> {}
                }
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

    /** Übersetzt eine auf der Kopie [sim] geplante Aktion in echte Spiel-Stapel. */
    private fun toRealAction(game: Game, sim: Game, action: AiAction): AiAction =
        when (action) {
            is AiAction.Play -> AiAction.Play(
                game.allPiles[sim.allPiles.indexOf(action.from)],
                game.allPiles[sim.allPiles.indexOf(action.to)]
            )
            is AiAction.PlaySequence -> AiAction.PlaySequence(
                game.allPiles[sim.allPiles.indexOf(action.from)],
                action.startIndex,
                game.allPiles[sim.allPiles.indexOf(action.to)]
            )
            else -> action // TapHand/TapReserve/None referenzieren keine Stapel
        }

    /** Debug: Sim-Zug als Logzeile inkl. canMove-Prüfung auf der Sim (vor dem Ausführen). */
    private fun describeCardMove(game: Game, move: AiAction.CardMove): String = when (move) {
        is AiAction.Play ->
            "Play(${GameLog.pile(move.from)} -> ${GameLog.pile(move.to)}) canMove(sim)=${game.canMove(move.from, move.to)}"
        is AiAction.PlaySequence ->
            "PlaySequence(${GameLog.pile(move.from)} ab ${move.startIndex} -> ${GameLog.pile(move.to)}) " +
                "canMoveSequence(sim)=${game.canMoveSequence(move.from, move.startIndex, move.to)}"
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
        if (BuildConfig.DEBUG) GameLog.add("KI executeNext: action=${describeAction(game, action)}")
        val movedCard = if (BuildConfig.DEBUG) when (action) {
            is AiAction.Play -> action.from.top
            is AiAction.PlaySequence -> action.from.cards.getOrNull(action.startIndex)
            else -> null
        } else null
        return when (action) {
            is AiAction.Play -> {
                if (BuildConfig.DEBUG) GameLog.add("KI executeNext: game.move starten")
                val ok = game.move(action.from, action.to)
                logExecutionResult(game, action, ok, movedCard)
                if (ok) {
                    onPlannedActionDone(action)
                    visitedTurnStates.add(boardKey(game))
                } else {
                    // Geplante Aktion nicht mehr ausführbar -> Folge verwerfen
                    clearTurnPlan()
                }
                if (!ok && BuildConfig.DEBUG) {
                    GameLog.add("KI-Fehler: move(${GameLog.pile(action.from)} -> ${GameLog.pile(action.to)}) abgelehnt – Grund: ${game.moveRejectionReason(action.from, action.to)}")
                }
                ok
            }
            is AiAction.PlaySequence -> {
                if (BuildConfig.DEBUG) GameLog.add("KI executeNext: game.moveSequence starten")
                val ok = game.moveSequence(action.from, action.startIndex, action.to)
                logExecutionResult(game, action, ok, movedCard)
                if (ok) {
                    onPlannedActionDone(action)
                    visitedTurnStates.add(boardKey(game))
                } else {
                    // Geplante Aktion nicht mehr ausführbar -> Folge verwerfen
                    clearTurnPlan()
                }
                if (!ok && BuildConfig.DEBUG) {
                    GameLog.add("KI-Fehler: moveSequence(${GameLog.pile(action.from)} ab Index " +
                        "${action.startIndex} -> ${GameLog.pile(action.to)}) abgelehnt – Grund: " +
                        game.moveSequenceRejectionReason(action.from, action.startIndex, action.to))
                }
                ok
            }
            is AiAction.TapHand -> {
                if (BuildConfig.DEBUG) GameLog.add("KI executeNext: tapHand starten")
                game.tapHand(game.hands[player])
                onPlannedActionDone(action)
                visitedTurnStates.add(boardKey(game))
                logExecutionResult(game, action, true, movedCard)
                true
            }
            is AiAction.TapReserve -> {
                if (BuildConfig.DEBUG) GameLog.add("KI executeNext: tapReserve starten")
                val ok = game.tapReserve(game.reserves[player])
                logExecutionResult(game, action, ok, movedCard)
                if (ok) {
                    onPlannedActionDone(action)
                    visitedTurnStates.add(boardKey(game))
                } else {
                    clearTurnPlan()
                }
                ok
            }
            AiAction.None -> {
                if (BuildConfig.DEBUG) GameLog.add("KI executeNext: None -> false")
                false
            }
        }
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

    /** Legale Einzelkarten, die durch einen Tableau-Zug eine Freistelle erzeugen. */
    private fun freistellenCandidates(game: Game): List<AiAction.Play> {
        val moves = mutableListOf<AiAction.Play>()
        for (from in game.tableau) {
            if (from.cards.size != 1 || !game.isSource(from)) continue
            for (to in game.tableau) {
                if (from !== to && to.top != null && game.canMove(from, to)) {
                    moves.add(AiAction.Play(from, to))
                }
            }
        }
        return moves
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
        val sim = Game.emptyState()
        sim.deserialize(snapshot)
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
            val clone = Game.emptyState()
            clone.deserialize(state.serialize())
            clone.tapReserve(clone.reserves[player])
            best = maxOf(best, followUpScoreAfterReveals(clone, revealsLeft - 1))
        }

        val hand = state.hands[player]
        val canTurnWaste = hand.cards.isEmpty() && state.wastes[player].cards.isNotEmpty()
        if (hand.top?.faceUp == false || canTurnWaste) {
            val clone = Game.emptyState()
            clone.deserialize(state.serialize())
            clone.tapHand(clone.hands[player])
            best = maxOf(best, followUpScoreAfterReveals(clone, revealsLeft - 1))
        }
        return best
    }

    /**
     * Bester vorhandener Zug über der Mindestpunktzahl, sonst null.
     * Die Auswahl unter den bewerteten Kandidaten richtet sich nach dem
     * Schwierigkeitsgrad (Issue #17): HARD = bester Zug, diesmal mit
     * 1-Ply-Gegenzug-Bewertung (Issue #31), MEDIUM = zur Hälfte bester /
     * zur Hälfte Zufallszug, EASY = Zufallszug. Issue #36 befüllt die Stufen
     * mit den Heuristiken: MEDIUM bewertet Gegenzüge abgeschwächt (#31-light)
     * und nutzt weite Phasen-Schwellwerte (#35), EASY bleibt auf der Basis-
     * Bewertung ohne Phasen-Modi. Bei Score-Gleichstand der 99er-Klasse
     * geht die Reserve vor der Hand (99er-Tiebreak, siehe bestCandidate).
     */
    private fun bestMove(game: Game): AiAction.CardMove? {
        if (BuildConfig.DEBUG) GameLog.add("KI bestMove: allPiles=${game.allPiles.size} scanne... (Schwierigkeit=$difficulty)")
        val candidates = mutableListOf<Pair<AiAction.CardMove, Int>>()
        for (from in game.allPiles) {
            if (!game.isSource(from)) continue
            for (to in game.allPiles) {
                if (from === to) continue
                val score = scoreMove(game, from, to)
                // Issue #40 (Ausgrab-Kette): Bleibt die Basis-Bewertung unter
                // der Mindestpunktzahl, bekommt ein Vorbereitungs-Zug im
                // Tableau (Quellstapel hält danach noch Karten) stattdessen
                // einen Kettenwert aus der Zug-Simulation (EASY: keine Kette).
                val effectiveScore =
                    if (score > MIN_MOVE_SCORE) score else digChainScore(game, from, to)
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
                        val score = scoreSequenceMove(game, from, startIndex, to)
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
        // Issue #31 (Minimax-lite) + Issue #36 (Stufen-Mapping): HARD bewertet
        // zusätzlich, welchen stärksten Zug der Kandidat dem Gegner schenkt
        // (voll: Top-4, Faktor 0.5); MEDIUM bewertet dieselbe Gegenzug-Logik
        // nur abgeschwächt (#31-light: Top-2, Faktor 0.25). EASY bleibt
        // bewusst auf der Basis-Bewertung. Die Kandidatenliste selbst bleibt
        // jeweils unverändert.
        val ranked = when (difficulty) {
            AiDifficulty.HARD ->
                rankByOpponentReply(game, candidates, OPPONENT_REPLY_TOP_N, OPPONENT_REPLY_FACTOR)
            AiDifficulty.MEDIUM ->
                rankByOpponentReply(
                    game, candidates,
                    OPPONENT_REPLY_TOP_N_MEDIUM, OPPONENT_REPLY_FACTOR_MEDIUM
                )
            AiDifficulty.EASY -> candidates
        }
        // Loop-Schutz: Kandidaten, deren Folgezustand im laufenden KI-Zug schon
        // einmal besucht wurde (Rücksprung/Oszillation), werden gemieden –
        // solange mindestens eine frische Alternative existiert. Sind alle
        // Kandidaten betroffen, greift der ungefilterte Pool, damit die KI
        // nicht stehen bleibt. Issue #49: Während der Planung läuft der Schutz
        // über die Simulations-Zustände (loopGuardStates), bei der echten
        // Zugausführung nur über Zustände, die wirklich erreicht wurden.
        val pool = if (loopGuardStates.size > 1) {
            val fresh = ranked.filter { boardKeyAfterMove(game, it.first) !in loopGuardStates }
            if (fresh.isNotEmpty()) fresh else ranked
        } else ranked
        // Bester Kandidat mit Issue #36 (99er-Tiebreak): Bei gleichem Score
        // gewinnt weiterhin der zuerst gesammelte Kandidat – außer bei der
        // 99er-Klasse (eigene Karte von Hand oder Dreizehner auf den
        // Ass-Stapel), wo die Reserve vor der Hand geht (siehe bestCandidate).
        val best = bestCandidate(game, pool)
        val move = when (difficulty) {
            AiDifficulty.HARD -> best
            AiDifficulty.MEDIUM ->
                if (random.nextBoolean()) best
                else pool[random.nextInt(pool.size)].first
            AiDifficulty.EASY -> pool[random.nextInt(pool.size)].first
        }
        if (BuildConfig.DEBUG) {
            GameLog.add("KI bestMove: fertig, ${candidates.size} Kandidaten, " +
                "gewählt: ${GameLog.pile(move.from)} -> ${GameLog.pile(move.to)} (Score ${candidateScore(game, move)})")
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

    /**
     * Issue #36: True, wenn die aufgedeckte Reserve-Karte des Zugs [move]
     * sofort spielbar ist – offen liegt und der Zug im aktuellen Zustand
     * gültig bleibt (bei Kandidaten aus scoreMove() stets erfüllt; die
     * Prüfung macht die Bedingung des 99er-Tiebreaks explizit testbar).
     */
    private fun reserveTopImmediatelyPlayable(game: Game, move: AiAction.CardMove): Boolean {
        val top = move.from.top ?: return false
        return top.faceUp && game.canMove(move.from, move.to)
    }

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
    private fun rankByOpponentReply(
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
    private fun bestReplyScore(state: Game, mover: Int): Int {
        val previousPlayer = state.currentPlayer
        state.currentPlayer = mover
        var best = 0
        try {
            for (from in state.allPiles) {
                if (!state.isSource(from)) continue
                for (to in state.allPiles) {
                    if (from === to) continue
                    val score = scoreMove(state, from, to, mover)
                    if (score > best) best = score
                }
            }
            if (state.rules.sequenceMovesEnabled) {
                for (from in state.tableau) {
                    for (startIndex in 0 until from.cards.lastIndex) {
                        for (to in state.tableau) {
                            if (to === from) continue
                            if (!state.canMoveSequence(from, startIndex, to)) continue
                            val score = scoreSequenceMove(state, from, startIndex, to)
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
     * Stufen (Issue #36-Modell): Nur HARD bewertet Ausgrab-Ketten (voller
     * Faktor – ein 100er-Folgezug hebt den Vorbereitungs-Zug auf 85, zwischen
     * Freistelle 80 und Streit 89). EASY und MEDIUM sind rein greedy und
     * bewerten keine Kette: Eine freigelegte Karte mit "irgendeinem" Ziel
     * gibt keinen Kettenwert, sonst füttert MEDIUM Shuffle-Oszillationen.
     *
     * Auf-0-abgewertete Züge aus #30/#32/#34 können durch den Kettenwert
     * nicht wiederbelebt werden, mit einer HARD-Ausnahme für Reserve →
     * Freistelle mit nachweisbarer Freistellen-Folge (#30). Die übrigen
     * Abwertungen bleiben unverändert (eigene Karte auf gegnerischen
     * Dreizehner, Freistelle ohne Folgekarte).
     *
     * @return Effektiver Score des Zugs oder 0 (kein Kettenwert)
     */
    private fun digChainScore(game: Game, from: Pile, to: Pile): Int {
        // Nur HARD plant Ketten (Ausgrab-Folgen). EASY und MEDIUM sind rein
        // greedy: kein Kettenwert, damit MEDIUM eine freigelegte Karte nicht als
        // "hat ja ein Ziel" belohnt und dadurch Shuffle-Oszillationen füttert.
        if (difficulty != AiDifficulty.HARD) return 0
        if (from.type == PileType.RESERVE && to.type == PileType.TABLEAU && to.top == null) {
            return reserveSetupChainScore(game, from, to)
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
        if (!exposedCardHasImmediateTarget(game, from)) return 0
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
        val followUp = bestReplyScore(sim, player)
        if (followUp <= 0) return 0
        val factor =
            if (difficulty == AiDifficulty.HARD) DIG_CHAIN_FACTOR else DIG_CHAIN_FACTOR_MEDIUM
        val score = (DIG_CHAIN_BASE + followUp * factor).roundToInt()
        if (BuildConfig.DEBUG) {
            GameLog.add("KI #40: Vorbereitung ${GameLog.pile(from)} -> ${GameLog.pile(to)} " +
                "freilegt Folgezug Score=$followUp (Kettenwert $score)")
        }
        return score
    }

    /**
     * HARD-Look-ahead für Reserve → leere Freistelle. Die Issue-#30-Abwertung
     * verhindert sonst genau den Vorbereitungszug, der eine produktive
     * Freistellen-Folge ermöglicht. Belohnt wird nur die vollständige Folge:
     * Eine einzelne Tableau-Karte muss auf die bewegte Reserve-Karte passen
     * (dadurch entsteht eine neue Freistelle), und danach muss noch ein
     * bewerteter Zug möglich sein. Ohne diese Fortsetzung bleibt der Zug 0.
     */
    private fun reserveSetupChainScore(game: Game, from: Pile, to: Pile): Int {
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
                bestFollowUp = maxOf(bestFollowUp, bestReplyScore(followSim, player))
            }
            if (bestFollowUp <= 0) return 0
            return (DIG_CHAIN_BASE + bestFollowUp * DIG_CHAIN_FACTOR).roundToInt()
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
        if (!hasProductiveTarget(game, bottom, from)) return 0
        var freeSlots = game.tableau.count { it !== from && it.top == null }
        for (i in from.cards.lastIndex downTo 1) {
            if (!hasProductiveTarget(game, from.cards[i], from)) {
                if (freeSlots > 0) freeSlots-- else return 0
            }
        }
        val k = from.cards.size
        return DIG_FREE_SLOT_BASE - (k - 1) * DIG_CHAIN_STEP_PENALTY
    }

    /** True, wenn [card] ein produktives Ziel hat (leere Freistelle zählt nicht). */
    private fun hasProductiveTarget(game: Game, card: Card, except: Pile): Boolean {
        if (!card.faceUp) return false
        val source = Pile(PileType.TABLEAU).apply { cards.add(card) }
        return game.foundations.any { game.baseCanMove(source, it) } ||
            game.tableau.any { it !== except && it.top != null && game.baseCanMove(source, it) } ||
            game.baseCanMove(source, game.wastes[1 - player]) ||
            game.baseCanMove(source, game.reserves[1 - player])
    }

    /**
     * Issue #40 (Prefilter): True, wenn die Karte, die der Kandidatenzug im
     * Tableau-Stapel [from] neu aufdeckt, schon jetzt ein sofortiges Ziel
     * hat – foundation-fertig ist (Ass bzw. laut baseCanMove auf einen
     * Ass-Stapel spielbar, Logik wie isFoundationReady()), als Streit auf
     * einen Gegnerstapel passt (fitsOpponent-Logik: gleiche Farbe, Rang
     * ±1, über baseCanMove gegen gegnerische Ablage/Dreizehner geprüft)
     * oder auf ein BELEGTES Tableau-Feld darf (wie hasImmediateTableau-
     * Target()). Nur dann wird der Zug simuliert, sonst bleibt er 0 Punkte.
     *
     * Geprüft wird ohne Zustandskopie: Der Kandidatenzug ändert weder
     * Ass-Stapel noch Gegnerstapel noch andere Tableau-Felder, und der
     * eigene Quell-Stapel scheidet als Ziel der freigelegten Karte aus.
     * Die freigelegte Karte selbst muss offen liegen, sonst hätte der
     * Folgezug keine gültige Quelle.
     */
    private fun exposedCardHasImmediateTarget(game: Game, from: Pile): Boolean {
        val exposed = from.cards[from.cards.size - 2]
        if (!exposed.faceUp) return false
        // Pile ist ein reiner Wert ohne Spielzustand; baseCanMove() wertet
        // nur die offene oberste Karte der Quelle und das Ziel aus (wie in
        // hasFollowUpCardForEmptyTableau()).
        val source = Pile(PileType.TABLEAU).apply { cards.add(exposed) }
        val foundationReady = exposed.rank == 1 ||
            game.foundations.any { game.baseCanMove(source, it) }
        val streitTarget = game.baseCanMove(source, game.wastes[1 - player]) ||
            game.baseCanMove(source, game.reserves[1 - player])
        val tableauTarget = game.tableau.any {
            it !== from && it.top != null && game.baseCanMove(source, it)
        }
        return foundationReady || streitTarget || tableauTarget
    }

    /**
     * Basis-Score eines Kandidaten (Issue #33: Einzelzug oder Folge) – für
     * die Debug-Logzeilen in chooseAction()/bestMove(), damit dort für
     * Folgen-Züge nicht irrtümlich der Einzelkarten-Score mitgedruckt wird.
     */
    private fun candidateScore(game: Game, move: AiAction.CardMove): Int = when (move) {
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

    /** Restkarten eines Spielers: Hand + Ablage + Dreizehner (Issue #35). */
    private fun remainingCards(game: Game, playerIdx: Int): Int =
        game.hands[playerIdx].cards.size +
            game.wastes[playerIdx].cards.size +
            game.reserves[playerIdx].cards.size

    /**
     * Heuristische Bewertung des Zugs from -> to für den Spieler [movingPlayer]
     * (Issue #31: Standard die KI selbst; für die Gegenzug-Simulation wird
     * dieselbe Heuristik aus der Perspektive des Gegners bewertet).
     */
    private fun scoreMove(game: Game, from: Pile, to: Pile, movingPlayer: Int = player): Int {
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
            // Issue #53: Der Streit mit einer Tableau-Karte bleibt nur dann
            // 89 Punkte wert, wenn er der bekannten nächsten Handkarte des
            // ziehenden Spielers nicht deren EINZIGEN Ass-Stapel-/Tableau-
            // Landeplatz wegnimmt. Sonst stirbt die Handkarte nach dem Streit
            // auf der eigenen Ablage (Zugende mit Tempo-Verlust) und der Zug
            // wird auf 0 abgewertet – Basis 0 liegt VOR der Phasen-Gewichtung,
            // die Abschaltung greift damit auch im Rückstand (89+15=104
            // überholt sonst den Hand→Tableau-Zug mit 70 Punkten).
            fromTableau && toOpponent ->
                if (streitBuriesSoleHandCardTarget(game, from, movingPlayer)) 0 else 89
            // Zusätzliche Freistelle auf dem Tableau erschaffen: Ziel ist leer,
            // Quelle hat nur die eine Karte und ist danach ebenfalls leer.
            // Issue #34: Die Freistelle ist nur etwas wert, wenn die KI im
            // selben Zug eine eigene Folgekarte (aufgedeckte Hand-Top oder
            // Reserve-Top) dorthin legen kann – sonst nützte sie nur dem
            // Gegner, und der Zug wird auf 0 abgewertet (konsistent zu
            // #30/#32).
            // Tableau→Tableau: Konsolidierung auf einen belegten Stapel
            // (from.size > 1). Nur HARD bewertet das – EASY/MEDIUM sind rein
            // greedy und sollen keine Tableau-Umsortierung spielen (sonst
            // Oszillationen: zwei sich aufhebende Konsolidierungen bekämen
            // denselben Score). Für EASY/MEDIUM fällt der Zug auf else=0.
            fromTableau && to.type == PileType.TABLEAU && to.top != null && from.cards.size > 1 &&
                difficulty == AiDifficulty.HARD ->
                if (exposedCardHasImmediateTarget(game, from)) TABLEAU_CONSOLIDATE_SCORE
                else TABLEAU_CONSOLIDATE_LOW_SCORE
            fromTableau && to.type == PileType.TABLEAU && to.top != null && from.cards.size == 1 ->
                if (hasFollowUpCardForEmptyTableau(game, movingPlayer)) 80 else 0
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
                val card = from.top
                if (from.type == PileType.RESERVE && card != null && card.owner != player &&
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
        return when (phaseOf(game, movingPlayer)) {
            AiPhase.FUEHRUNG ->
                base + (if (tempoMove) FUEHRUNG_TEMPO_BONUS else 0) -
                    (if (blockingMove) FUEHRUNG_BLOCK_ABZUG else 0)
            AiPhase.RUECKSTAND ->
                base + (if (blockingMove) RUECKSTAND_BLOCK_BONUS else 0)
            AiPhase.STATUS_QUO -> base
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
    private fun scoreSequenceMove(game: Game, from: Pile, startIndex: Int, to: Pile): Int {
        if (!game.canMoveSequence(from, startIndex, to)) return 0
        var score = SEQUENCE_MOVE_SCORE
        if (startIndex == 0) score += SEQUENCE_FREES_COLUMN_BONUS
        if (to.top == null) score -= SEQUENCE_EMPTY_TARGET_PENALTY
        return score
    }

    /**
     * Feste Befüll-Reihenfolge der Ass-Stapel: von oben nach unten (pro Reihe
     * beide Spalten, also Slot-Index i -> Farbe order[i % 4]) Herz, Karo,
     * Kreuz, Pik. Die KI legt ein Ass also immer auf den leeren Stapel seiner
     * Reihe – unabhängig davon, welcher Stapel zuerst leer war.
     *
     * [foundationSlotOk] true, wenn [card] auf den Ass-Stapel [to] gespielt
     * werden darf: Belegte Stapel folgen der normalen Regel (gleiche Farbe,
     * Rang +1 – kannMove() hat das bereits geprüft). Ein LEERER Stapel nimmt
     * nur das Ass seiner Reihe; ist keiner der leeren Stapel für diese Farbe
     * vorgesehen (z. B. hat der Gegner einen Slot fremdbelegt), greift die
     * Notfallregel und jeder leere Stapel ist erlaubt.
     */
    private fun foundationSlotOk(game: Game, card: Card?, to: Pile): Boolean {
        if (card == null || to.type != PileType.FOUNDATION || to.top != null) return true
        val idx = game.foundations.indexOf(to)
        if (idx < 0) return true
        if (card.suit == FOUNDATION_SUIT_ORDER[idx % FOUNDATION_SUIT_ORDER.size]) return true
        return game.foundations.none {
            it.top == null &&
                FOUNDATION_SUIT_ORDER[game.foundations.indexOf(it) % FOUNDATION_SUIT_ORDER.size] == card.suit
        }
    }

    /**
     * Issue #30: True, wenn [card] im 13er-Stapel [reserve] direkt auf ihrem
     * Vorgänger aufsetzt – die Karte direkt darunter hat die gleiche Farbe und
     * einen Rang von genau ±1 (gleiche Passung wie die Streit-Regel fitsOpponent
     * in GameRules.kt). Der Gegner kann die Karte nach dem Zug sofort auf den
     * Stapel zurückstapeln. Die faceUp-Bedingung von fitsOpponent entfällt hier,
     * weil move() die neue oberste Reserve-Karte ohnehin aufdeckt.
     */
    private fun sitsOnFittingPredecessor(reserve: Pile, card: Card): Boolean {
        if (reserve.cards.size < 2) return false
        val below = reserve.cards[reserve.cards.lastIndex - 1]
        return below.suit == card.suit && abs(below.rank - card.rank) == 1
    }

    /**
     * Issue #32: True, wenn die oberste Karte von [from] "foundation-fertig"
     * ist – ein Ass (Rang 1, passt laut baseCanMove auf jeden leeren
     * Ass-Stapel und ist auch ohne freien Ass-Stapel zu wertvoll für einen
     * Streit) oder laut baseCanMove direkt auf einen Ass-Stapel spielbar
     * (gleiche Farbe, Rang genau +1 über der obersten Karte).
     */
    private fun isFoundationReady(game: Game, from: Pile): Boolean {
        val card = from.top ?: return false
        return card.rank == 1 || game.foundations.any { game.baseCanMove(from, it) }
    }

    /**
     * Issue #32: True, wenn die oberste Karte von [from] sofort auf ein
     * BELEGTES Tableau-Feld darf (baseCanMove, Farbe wechselnd, Rang genau
     * -1 unter der obersten Karte – analog zum 70-Punkte-Zweig in
     * scoreMove()). Belegte Tableau-Felder sind sinnvolle Ziele für die
     * Karte; leere Felder nehmen jede Karte an (69er-Zweig, Issue #34) und
     * gelten deshalb nicht als "sofort tableau-fähig".
     */
    private fun hasImmediateTableauTarget(game: Game, from: Pile): Boolean =
        game.tableau.any { it.top != null && game.baseCanMove(from, it) }

    /**
     * Issue #53: True, wenn der Streit-Zug mit der Tableau-Karte auf dem
     * Quell-Stapel [from] die bekannte nächste Handkarte des ziehenden
     * Spielers [movingPlayer] ihres einzigen Landeplatzes beraubt: Die
     * bewegte Karte ist der EINZIGE Ass-Stapel-/Tableau-Zielplatz der
     * nächsten Handkarte (Tableau-Karte, auf die sie passt, bzw. Ass-Stapel,
     * auf den sie darf). Nach dem Streit wäre die Handkarte nirgendwo mehr
     * spielbar und stürbe auf der eigenen Ablage – Zugende mit Tempo-Verlust.
     *
     * Die nächste Handkarte wird auf einer Zustandskopie per tapHand
     * aufgedeckt (analog followUpScoreAfterReveals(), Issue #34) – das echte
     * Spiel bleibt unverändert. Landeplätze sind alle Ass-Stapel und Tableau-
     * Felder, die baseCanMove() akzeptiert (belegte Felder mit passender
     * Karte sowie leere Felder, die jede Karte annehmen).
     *
     * Ausnahmen (Streit bleibt erlaubt, Rückgabe false):
     * - Die Handkarte hat einen ZWEITEN Landeplatz (anderes Tableau-Feld
     *   oder Ass-Stapel) – der Streit zerstört dann nichts Unersetzliches.
     * - Der ziehende Spieler hat keine Handkarten mehr.
     * - Die Handkarte liegt bereits offen: Bei MUST_PLAY wäre der Streit
     *   gar nicht legal (scoreMove() hat canMove() schon geprüft), bei FREE
     *   darf die Handkarte offen liegen bleiben.
     */
    private fun streitBuriesSoleHandCardTarget(game: Game, from: Pile, movingPlayer: Int): Boolean {
        val hand = game.hands[movingPlayer]
        if (hand.cards.isEmpty()) return false
        if (hand.top?.faceUp == true) return false
        val fromIndex = game.allPiles.indexOf(from)
        if (fromIndex < 0) return false
        // Zustandskopie + tapHand in der Simulation: nächste Handkarte
        // aufdecken, ohne das echte Spiel zu verändern. Sim-Zug nicht loggen.
        val previousMuted = GameLog.muted
        GameLog.muted = true
        try {
            val sim = Game.emptyState()
            sim.deserialize(game.serialize())
            val simHand = sim.hands[movingPlayer]
            sim.tapHand(simHand)
            var targets = 0
            var fromIsTarget = false
            for (to in sim.foundations) {
                if (sim.baseCanMove(simHand, to)) targets++
            }
            for (to in sim.tableau) {
                if (sim.baseCanMove(simHand, to)) {
                    targets++
                    if (sim.allPiles.indexOf(to) == fromIndex) fromIsTarget = true
                }
            }
            return fromIsTarget && targets == 1
        } finally {
            GameLog.muted = previousMuted
        }
    }

    /**
     * Issue #34: True, wenn [movingPlayer] nach dem Kandidatenzug im selben
     * Zug eine eigene spielbare Karte auf das neu entstandene leere
     * Tableau-Feld legen kann: die aufgedeckte Hand-Top oder die Reserve-Top.
     * Geprüft wird baseCanMove() gegen ein leeres Tableau-Feld (wie es nach
     * dem Zug entsteht) – ein leeres Tableau nimmt jede Karte an, entschei-
     * dend ist also die gültige Quelle (isSource: eigene, offene Karte des
     * Spielers am Zug; scoreMove läuft nur für den ziehenden Spieler).
     *
     * Bug-Report 18.12. (Freistellen übersehen): Auch VERDECKTE Hand- und
     * 13er-Spitzen sind Folgekarten – tapHand()/tapReserve() decken sie als
     * freie Aktion im selben Zug auf, und ein leeres Tableau nimmt danach
     * jede Karte an (MUST_PLAY erfüllt der Handzug gleich mit). Ohne diese
     * Wertung wurde der Freistellen-Zug (z. B. ♣7 allein → ♥8) auf 0
     * abgewertet, obwohl die KI direkt danach ihre aufgedeckte Handkarte
     * dorthin spielen kann.
     */
    private fun hasFollowUpCardForEmptyTableau(game: Game, movingPlayer: Int): Boolean {
        // Leeres Tableau-Feld, wie es der Kandidatenzug hinterlässt; Pile ist
        // ein reiner Wert ohne Spielzustand, baseCanMove() wertet nur Quelle
        // und Ziel-Karte aus.
        val emptySpot = Pile(PileType.TABLEAU)
        if (game.baseCanMove(game.hands[movingPlayer], emptySpot) ||
            game.baseCanMove(game.reserves[movingPlayer], emptySpot)
        ) return true
        // Verdeckte Spitzen: im selben Zug kostenlos aufdeckbar und damit
        // als Folgekarte nutzbar (Quelle gehört per Konstruktion movingPlayer,
        // das Aufdecken läuft über den Spieler am Zug – scoreMove bewertet
        // nur Züge des Spielers am Zug).
        return game.hands[movingPlayer].top?.faceUp == false ||
            game.reserves[movingPlayer].top?.faceUp == false
    }

    /**
     * Loop-Schutz: Kompakter Schlüssel des Brettzustands – alle Stapel in
     * fester Reihenfolge mit allen Karten (Farbe, Rang, Besitzer, Offenheit).
     */
    private fun boardKey(game: Game): String =
        game.allPiles.joinToString(";") { pileKey(it.type, it.owner, it.cards) }

    /**
     * Schlüssel für die Zugreihenfolge-Planung: Brettzustand plus Hausregeln –
     * ändert sich eines von beiden (z. B. Regelwechsel in den Einstellungen),
     * wird die geplante Folge verworfen und neu geplant.
     */
    private fun planStateKey(game: Game): String =
        boardKey(game) + "|" + game.rules.toJson().toString()

    /**
     * Loop-Schutz: Schlüssel des Brettzustands nach dem Kandidatenzug [move],
     * ohne den Spielzustand zu verändern – die bewegten Karten werden aus dem
     * Quell-Schlüssel entfernt und an den Ziel-Schlüssel angehängt.
     */
    private fun boardKeyAfterMove(game: Game, move: AiAction.CardMove): String {
        val fromIndex = game.allPiles.indexOf(move.from)
        val toIndex = game.allPiles.indexOf(move.to)
        if (fromIndex < 0 || toIndex < 0) return boardKey(game)
        val from = game.allPiles[fromIndex]
        val to = game.allPiles[toIndex]
        val keepCount = when (move) {
            is AiAction.Play -> from.cards.size - 1
            is AiAction.PlaySequence -> move.startIndex
        }
        val fromKey = pileKey(from.type, from.owner, from.cards.subList(0, keepCount))
        val toKey = pileKey(
            to.type, to.owner,
            to.cards + from.cards.subList(keepCount, from.cards.size)
        )
        return game.allPiles.mapIndexed { i, pile ->
            when (i) {
                fromIndex -> fromKey
                toIndex -> toKey
                else -> pileKey(pile.type, pile.owner, pile.cards)
            }
        }.joinToString(";")
    }

    private fun pileKey(type: PileType, owner: Int, cards: List<Card>): String =
        type.ordinal.toString() + ":" + owner + "[" +
            cards.joinToString(",") {
                "${it.suit.ordinal}.${it.rank}.${it.owner}.${if (it.faceUp) '1' else '0'}"
            } + "]"

    companion object {
        /** Nur Züge ab dieser Punktzahl werden ausgeführt; alles darunter
         * (z. B. Tableau-Umsortierungen) lohnt sich nicht. */
        private const val MIN_MOVE_SCORE = 30

        /**
         * Feste Befüll-Reihenfolge der Ass-Stapel von oben nach unten:
         * Herz, Karo, Kreuz, Pik (jede Reihe umfasst beide Spalten,
         * Slot-Index i -> FOUNDATION_SUIT_ORDER[i % 4]).
         */
        private val FOUNDATION_SUIT_ORDER = listOf(Suit.HERZ, Suit.KARO, Suit.KREUZ, Suit.PIK)

        /**
         * Issue #31 (Minimax-lite): Nur die Top-N-Kandidaten der Basis-Bewertung
         * werden auf einer Zustandskopie simuliert (N klein halten: bestMove()
         * läuft im KI-Zug auf dem UI-Thread-Pfad, aiStep).
         */
        private const val OPPONENT_REPLY_TOP_N = 4

        /**
         * Issue #31: Der Score des besten Gegenzugs wird mit diesem Faktor vom
         * Kandidaten-Score abgezogen (0.5: Ein geschenkter 100er-Zug kostet
         * 50 Punkte und stürzt damit jeden nicht-Founder-Zug unter die
         * nächstschwächere Kandidatenklasse; Founder-Züge bleiben unbestraft).
         */
        private const val OPPONENT_REPLY_FACTOR = 0.5

        /**
         * Issue #36 (#31-light): MEDIUM simuliert nur die zwei besten
         * Kandidaten auf der Zustandskopie – die Stufe soll die Gegenzug-
         * Logik andeutungsweise nutzen, aber deutlich schwächer bleiben.
         */
        private const val OPPONENT_REPLY_TOP_N_MEDIUM = 2

        /**
         * Issue #36 (#31-light): MEDIUM zieht nur ein Viertel des geschenkten
         * Gegenzugs ab – ein typischer 89-Punkte-Streit, der dem Gegner einen
         * 100er schenkt, bleibt mit 89 - 25 = 64 unter einem ruhigen 70er-
         * Zug, aber die Abstufung ist deutlich weicher als bei HARD.
         */
        private const val OPPONENT_REPLY_FACTOR_MEDIUM = 0.25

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
         * Issue #40 (#36-Stufen): MEDIUM wichtet den Folgezug nur zu einem
         * Viertel – die Ausgrab-Kette ist angedeutet, bleibt aber deutlich
         * schwächer bewertet als bei HARD.
         */
        private const val DIG_CHAIN_FACTOR_MEDIUM = 0.25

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

        /** Standard-Seed der Zufallsauswahl (reproduzierbar; Tests nutzen eigene Seeds). */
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

// ========== Zugpriorisierung (aus Game.kt ausgelagert) ==========

/**
 * Priorisierung von Zügen: DREIZEHNER → ASS_STAPEL → TABLEAU → WASTE.
 * Ein Zug mit niedrigerem [order] muss bevorzugt werden.
 * DREIZEHNER: Zug mit einer Dreizehner-Karte (König, Rang 13).
 * ASS_STAPEL: Zug auf einen Ass-Stapel (Foundation).
 * TABLEAU: Zug auf ein Tableau-Feld.
 * WASTE: Ablage auf den eigenen Waste sowie alle übrigen Ziele
 * (z. B. Gegner-Waste und Gegner-Reserve).
 */
enum class MovePriority(val order: Int) {
    DREIZEHNER(0),
    ASS_STAPEL(1),
    TABLEAU(2),
    WASTE(3)
}

/**
 * Zugpriorisierungs-Heuristiken (aus Game.kt ausgelagert): Bestimmt für den
 * aktuellen Spieler die Priorität einzelner Züge, alle gültigen Züge in
 * Prioritätsordnung (Dreizehner → Ass-Stapel → Tableau → Waste) sowie den
 * besten Zug. Grundlage für die "Stopp!"-Regel, Zug-Hinweise und die KI.
 *
 * Reine Kotlin-Logik ohne Android-Abhängigkeiten; Game behält dünne
 * Delegaten auf diese Funktionen, damit die öffentliche Spiel-API stabil
 * bleibt (Views, Unit-Tests).
 */
object MovePrioritizer {

    /**
     * Klassifiziert die Zugpriorität ohne Gültigkeitsprüfung (reine
     * Heuristik; ohne Karte null).
     */
    fun priorityOf(from: Pile, to: Pile): MovePriority? {
        val card = from.top ?: return null
        return when {
            card.rank == 13 -> MovePriority.DREIZEHNER
            to.type == PileType.FOUNDATION -> MovePriority.ASS_STAPEL
            to.type == PileType.TABLEAU -> MovePriority.TABLEAU
            else -> MovePriority.WASTE
        }
    }

    /**
     * Bestimmt die Priorität eines möglichen Zugs des aktuellen Spielers.
     * Reihenfolge: Dreizehner (König, Rang 13) → Ass-Stapel → Tableau → Waste.
     *
     * @return Priorität des Zugs oder null, wenn der Zug aktuell nicht zulässig ist.
     */
    fun movePriority(game: Game, from: Pile, to: Pile): MovePriority? {
        if (!game.canMove(from, to)) return null
        return priorityOf(from, to)
    }

    /**
     * Alle aktuell gültigen Züge des aktuellen Spielers, nach Priorität
     * sortiert (Dreizehner → Ass-Stapel → Tableau → Waste).
     */
    fun prioritizedMoves(game: Game): List<Pair<Pile, Pile>> {
        val moves = mutableListOf<Pair<Pile, Pile>>()
        for (from in game.allPiles) {
            if (!game.isSource(from)) continue
            for (to in game.allPiles) {
                if (to !== from && movePriority(game, from, to) != null) moves.add(from to to)
            }
        }
        return moves.sortedBy { movePriority(game, it.first, it.second)!!.order }
    }

    /**
     * Der aktuell gültige Zug des aktuellen Spielers mit der höchsten
     * Priorität, oder null, wenn kein Zug möglich ist.
     */
    fun bestMove(game: Game): Pair<Pile, Pile>? = prioritizedMoves(game).firstOrNull()

    /**
     * Prüft, ob der aktuelle Spieler neben dem Kandidatenzug (from → to)
     * einen gültigen Zug mit höherer Priorität hat.
     * Grundlage für die "Stopp!"-Regel und Zug-Hinweise.
     */
    fun hasHigherPriorityMove(game: Game, from: Pile, to: Pile): Boolean {
        val candidate = movePriority(game, from, to) ?: return false
        for (source in game.allPiles) {
            if (!game.isSource(source)) continue
            for (target in game.allPiles) {
                if (target === source) continue
                val priority = movePriority(game, source, target) ?: continue
                if (priority.order < candidate.order) return true
            }
        }
        return false
    }

}
