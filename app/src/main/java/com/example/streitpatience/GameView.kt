package com.example.streitpatience

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent

/** Tag für Fehler-Logs des Computergegners (Issue #36). */
private const val TAG = "GameView"

/**
 * Klassisches Spielfeld-Layout (Custom View). Das Canvas-Rendering liegt im
 * [GameViewRenderer], das Drag-/Touch- und Animations-Handling im
 * [GameDragController]; diese View behält Layout/Positionen, die
 * Touch-Verarbeitung und den Computergegner. Gemeinsame Logik mit den anderen
 * Layouts (HUD-/Klopfen-Rects, Stopp-Logik, End-Screen-Tap, Spielernamen,
 * Eingabe-Berechtigung) liegt in der Basis [BaseGameView].
 */
class GameView(context: Context) : BaseGameView(context) {

    /** Eigenes Spiel dieser View. */
    public override val game = Game()

    internal var cardW = 0f
    internal var cardH = 0f
    internal var boardLayout: BoardLayout? = null
    internal val positions = HashMap<Pile, PointF>()

    /**
     * Untere Interaktionszeile (Issue #29b): transparenter Hintergrund mit
     * leichter Schattierung, Buttons „Klopfen“ („Stopp!“-Ruf, Logik Issue
     * #22/#23) und – nur gegen die KI (Issue #80) – „Undo“.
     */
    internal val actionsRect = RectF()

    /** Oberkante des Spielfelds = Unterkante der HUD-Leiste (+ Lücke). */
    internal var boardTop = 0f

    internal companion object {
        /** Zusatzpuffer zwischen Header-Trennlinie und oberer Spielerzone. */
        const val TOP_ZONE_GAP = 6f
        /** Dauer der KI-Fliganimation in Millisekunden. */
        const val AI_ANIM_DURATION_MS = 300L
    }

    /** Rendering (Zeichnen) und Drag/Touch/Animationen: spezialisierte Helfer. */
    internal val renderer = GameViewRenderer(this)
    internal val drag = GameDragController(this)

    /** Angezapfte Reihe, die gerade im Detail-Overlay vergrößert gezeigt wird. */
    internal var inspectPile: Pile? = null

    /** Feuert nach erfolgreichem "Stopp!"-Ruf (Tap oder KI) mit den Fehler-Details für den Dialog. */
    var onStoppClaimed: ((StoppInfo) -> Unit)? = null

    // ========== Computergegner (Einzelspieler-Modus) ==========

    private var ai = AiPlayer(1)

    /** Debug-Modus KI vs KI: zweite KI für Spieler 0 (Rot). */
    private var ai0 = AiPlayer(0)

    private var aiSteps = 0
    private val aiRunnable = Runnable { aiStep() }

    /**
     * TODO „KI baut in einem Zug eine Folge auf eine Spalte auf“: Zeitstempel
     * (SystemClock.elapsedRealtime) des letzten KI-Kartenzugs im laufenden
     * KI-Zug oder null. [AiMovePacing.nextStepDelayMs] leitet daraus die
     * Mindest-Sichtzeit ab: Jeder KI-Kartenzug bleibt mindestens
     * [AiMovePacing.MOVE_MIN_VISIBLE_MS] sichtbar, bevor der nächste KI-Schritt
     * folgt – so verschmelzen zwei Einzelzüge auf derselben Spalte nie zu
     * einem scheinbaren Sequenz-Zug (Hausregel bleibt AUS).
     */
    private var lastAiMoveAtMs: Long? = null

    /**
     * Zielfeld und Zeitstempel des kurzen Ziel-Pulses nach dem letzten
     * KI-Kartenzug (TODO „KI baut in einem Zug eine Folge auf eine Spalte
     * auf“): ein abklingendes Highlight des Zielfelds über
     * [AiMovePacing.MOVE_MIN_VISIBLE_MS], gezeichnet im
     * [GameViewRenderer.drawAiMoveFlash]. null, wenn kein Kartenzug vorliegt
     * oder das Fenster abgelaufen ist.
     */
    internal var aiMoveFlashTarget: Pile? = null
    internal var aiMoveFlashAtMs: Long? = null

    // ========== KI-Zug-Fliganimation ==========

    /**
     * Fliganimation für KI-Kartenzüge: Die bewegte Karte gleitet sichtbar
     * von der Quelle zum Ziel, statt instantan zu erscheinen. Gespeichert
     * werden Quelle, Karte und Startzeitpunkt; der Fortschritt wird in
     * [GameViewRenderer.drawAiMoveAnimation] aus der verstrichenen Zeit
     * berechnet (Muster wie [aiMoveFlashAtMs]).
     */
    internal var aiAnimFrom: Pile? = null
    internal var aiAnimCard: Card? = null
    internal var aiAnimTo: Pile? = null
    internal var aiAnimAtMs: Long? = null

    /**
     * Issue #36: Zählt aufeinanderfolgende Exceptions der KI-Schritte –
     * nach dem Schwellwert wird der Endlos-Retry abgebrochen und der
     * KI-Zug als 'passen' behandelt (siehe [passAiTurn]).
     */
    private val aiRetryGuard = AiStepRetryGuard()

    /**
     * Schwierigkeit des Computergegners (Issue #17): überschreibt den Setter
     * der Basis, damit neben der HUD-Anzeige auch die Zugauswahl der KI
     * ([AiPlayer]) mit der neuen Stufe neu aufgesetzt wird – mit frischem
     * Seed, damit EASY/MEDIUM nicht in jeder Partie gleich spielen.
     */
    override var aiDifficulty: AiDifficulty = AiDifficulty.HARD
        set(value) {
            field = value
            ai = AiPlayer(1, value, seed = SystemClock.elapsedRealtime())
            ai0 = AiPlayer(0, value, seed = SystemClock.elapsedRealtime() + 1)
            invalidate()
        }

    /**
     * Verzögerung zwischen zwei KI-Aktionen in Millisekunden – aus den
     * Einstellungen (KI-Geschwindigkeit: schnell 500 / normal 2000 / langsam
     * 5000). MainActivity setzt den Wert bei Einstellungsänderung.
     */
    var aiStepDelayMs: Long = LayoutSettings(context).loadAiSpeed().delayMs

    /** Sicherheitsnetz: maximale KI-Aktionen pro Zug. */
    private val maxAiStepsPerTurn = 400

    /**
     * Multiplayer: 0 oder 1 = lokaler Spieler (sitzt unten), null = lokaler
     * 2-Spieler-Modus am selben Gerät. Berechnet das Layout sofort neu –
     * requestLayout() allein löst onSizeChanged nur bei echter Größenänderung
     * aus, wodurch eine geänderte Perspektive (Zonen-Tausch) nie sichtbar würde.
     */
    override var localPlayer: Int? = null
        set(value) {
            field = value
            if (width > 0 && height > 0) onSizeChanged(width, height, width, height)
            invalidate()
        }

    /**
     * Darstellungsstil der Karten in diesem Layout (aus den Einstellungen pro Layout).
     * Issue #28: Default im Release MODERN – CLASSIC ist nur im Debug wählbar
     * (Fallback, bis applyCardStyles() den gespeicherten Stil geladen hat);
     * der Renderer hält den tatsächlichen Stil.
     */
    override var cardStyle: CardStyle
        get() = renderer.cardStyle
        set(value) { renderer.cardStyle = value }

    /** Startet die KI, wenn der Einzelspieler-Modus aktiv und die KI am Zug ist. */
    fun kickAi() {
        aiSteps = 0
        aiRetryGuard.reset()
        // Neuer KI-Zug: Mindest-Sichtzeit des vorherigen Zugs zurücksetzen.
        lastAiMoveAtMs = null
        // Fliganimation zurücksetzen
        aiAnimFrom = null
        aiAnimCard = null
        aiAnimTo = null
        aiAnimAtMs = null
        // KI klopft sofort, wenn der menschliche Spieler nach seinem Ablegen noch
        // einen Pflichtzug (Ass-Stapel) hat – auch mitten im Zug des Menschen.
        // Debug-Modus KI vs KI: Die KI des Nicht-Säumigen klopft (claimStopp
        // verweigert den Selbst-Ruf über offender == byPlayer ohnehin).
        if ((game.vsAi || game.aiVsAi) && game.winner == null && game.stoppClaimableFor != null) {
            // Alle Stufen: KI klopft sofort – claimStoppIfClaimable
            // verweigert den Selbst-Ruf ohnehin (offender == player).
            val claimerAi = if (game.aiVsAi && game.stoppClaimableFor == ai.player) ai0 else ai
            val ok = claimerAi.claimStoppIfClaimable(game)
            if (!ok) {
                // Diagnose für Bug-Reports (logcat): warum wurde der Stopp verweigert?
                Log.w(TAG, "KI-Stopp gegen Spieler ${claimerAi.player} verweigert: " +
                    "isDraw=${game.isDraw} stoppRuleEnabled=${game.rules.stoppRuleEnabled} " +
                    "stoppClaimableMove=${game.stoppClaimableMove != null}")
            } else {
                if (BuildConfig.DEBUG) GameLog.add("kickAi: KI ruft Stopp (claimStopp durch Spieler ${claimerAi.player})")
                game.lastStopp?.let { onStoppClaimed?.invoke(it) }
            }
        }
        scheduleAiIfTurn()
        invalidate()
    }

    /** Stoppt eine laufende KI-Steuerung (z. B. beim Öffnen des Startmenüs). */
    fun pauseAi() {
        removeCallbacks(aiRunnable)
    }

    private fun scheduleAiIfTurn() {
        removeCallbacks(aiRunnable)
        if (game.currentPlayer == 0) {
            aiSteps = 0
            aiRetryGuard.reset()
            lastAiMoveAtMs = null
            aiAnimFrom = null
            aiAnimCard = null
            aiAnimTo = null
            aiAnimAtMs = null
        }
        // Mindest-Sichtzeit pro KI-Kartenzug (AiMovePacing): Der nächste
        // Schritt wartet mindestens so lange, dass der letzten Kartenzug
        // sichtbar bleibt – auch bei Tempo „schnell“.
        if (isAiTurn()) postDelayed(
            aiRunnable,
            AiMovePacing.nextStepDelayMs(
                aiStepDelayMs, SystemClock.elapsedRealtime(), lastAiMoveAtMs
            )
        )
    }

    /** Oberster echter Kartenzug der Historie (Identität für die Änderungserkennung in [aiStep]). */
    private fun lastMoveEntry(): MoveHistory? =
        game.moveHistory.lastOrNull { it.kind == MoveKind.MOVE }

    /** Führt eine Aktion der KI aus und plant die nächste. */
    private fun aiStep() {
        if (BuildConfig.DEBUG) GameLog.add("aiStep: betreten (aiSteps=$aiSteps, isAiTurn=${isAiTurn()}, currentPlayer=${game.currentPlayer})")
        if (!isAiTurn()) {
            if (BuildConfig.DEBUG) GameLog.add("aiStep: kein KI-Zug mehr, return")
            return
        }
        if (BuildConfig.DEBUG) GameLog.add("--- KI-Zug beginnt (Schritt ${aiSteps + 1}) ---")
        // TODO „KI baut in einem Zug eine Folge auf eine Spalte auf“:
        // Obersten Kartenzug vor dem Schritt merken (Identität), um danach
        // zu erkennen, ob dieser Schritt einen Kartenzug ausgeführt hat.
        val moveBefore = lastMoveEntry()
        // Debug-Modus KI vs KI: AiPlayer passend zum Spieler am Zug wählen.
        val currentAi = if (game.aiVsAi && game.currentPlayer == 0) ai0 else ai
        if (aiSteps < maxAiStepsPerTurn) {
            aiSteps++
            // Hat der Gegner beim Zugwechsel einen Pflichtzug übersehen,
            // ruft die KI "Stopp!" und ist danach selbst am Zug.
            // claimStoppIfClaimable verweigert den Selbst-Ruf (offender == player).
            if (currentAi.claimStoppIfClaimable(game)) {
                if (BuildConfig.DEBUG) GameLog.add("aiStep: KI ruft Stopp (claimStopp durch Spieler ${game.currentPlayer})")
            } else {
                if (BuildConfig.DEBUG) GameLog.add("KI Schritt $aiSteps: executeNext starten")
                try {
                    val ok = currentAi.executeNext(game)
                    aiRetryGuard.onSuccess()
                    if (BuildConfig.DEBUG) GameLog.add("KI Schritt $aiSteps: ${if (ok) "ok" else "keine Aktion"}")
                } catch (e: Exception) {
                    // Issue #36: Wiederholte Exceptions nach Schwellwert
                    // abbrechen statt Endlos-Retry – jeder Fehlversuch würde
                    // über scheduleAiIfTurn() sonst erneut geplant.
                    val abort = aiRetryGuard.onFailure()
                    Log.e(
                        TAG,
                        "KI-Schritt $aiSteps fehlgeschlagen " +
                            "(Fehler ${aiRetryGuard.errors}/${AiStepRetryGuard.MAX_CONSECUTIVE_ERRORS} hintereinander)",
                        e
                    )
                    if (BuildConfig.DEBUG) {
                        GameLog.add("KI-Fehler nach Zugbeginn (Schritt $aiSteps, " +
                            "${aiRetryGuard.errors}/${AiStepRetryGuard.MAX_CONSECUTIVE_ERRORS}): " +
                            "${e.message ?: e.javaClass.simpleName}")
                    }
                    if (abort) {
                        Log.e(TAG, "KI nach ${AiStepRetryGuard.MAX_CONSECUTIVE_ERRORS} Fehlversuchen abgebrochen – Zug wird abgegeben")
                        if (BuildConfig.DEBUG) GameLog.add("KI: wiederholt fehlgeschlagen, Zug wird abgegeben (passen)")
                        passAiTurn()
                        // Issue #50 (Circuit-Breaker): Hat auch die Zugabgabe
                        // den KI-Zug nicht beendet, darf der nächste Schritt
                        // nicht erneut geplant werden – aiStep() würde sonst
                        // in dieselbe Fehlerschleife laufen (KI-Freeze).
                        if (isAiTurn()) {
                            Log.e(TAG, "Auch die Zugabgabe beendete den KI-Zug nicht – KI pausiert (Circuit-Breaker Issue #50)")
                            if (BuildConfig.DEBUG) GameLog.add("KI: Zug nicht beendet, KI pausiert (Circuit-Breaker Issue #50)")
                            invalidate()
                            pauseAi()
                            return
                        }
                    }
                }
            }
        } else {
            if (BuildConfig.DEBUG) GameLog.add("aiStep: maxAiStepsPerTurn erreicht, Sicherheitsnetz")
            // Sicherheitsnetz (Issue #45): Reguläre KI-Aktion ausführen statt
            // rohem move/tapHand – bei MUST_PLAY + Freistelle löst chooseAction()
            // den Zug regelkonform auf (Handkarte → Freistelle), statt in eine
            // Endlosschleife zu geraten oder den Zug regelwidrig zu beenden.
            try {
                currentAi.executeNext(game)
            } catch (e: Exception) {
                Log.e(TAG, "KI-Sicherheitsnetz (maxAiStepsPerTurn) fehlgeschlagen", e)
            }
        }
        // TODO „KI baut in einem Zug eine Folge auf eine Spalte auf“: Hat
        // dieser Schritt einen Kartenzug ausgeführt (neuer oberster
        // MOVE-Eintrag in der Historie), Zeitstempel und Ziel-Puls setzen –
        // der nächste KI-Schritt wartet dann die Mindest-Sichtzeit und der
        // kurze Puls auf dem Zielfeld macht den Einzelzug sichtbar. Zwei
        // Züge auf dieselbe Spalte erscheinen damit nie als Sequenz-Zug.
        if (lastMoveEntry() !== moveBefore) {
            lastAiMoveAtMs = SystemClock.elapsedRealtime()
            aiMoveFlashAtMs = lastAiMoveAtMs
            aiMoveFlashTarget = game.lastMove?.to
            // Fliganimation: Quelle, Karte und Ziel des neuen Zugs merken,
            // damit der Renderer die Karte von A nach B gleiten lassen kann.
            val newEntry = lastMoveEntry()
            if (newEntry != null && newEntry.kind == MoveKind.MOVE && newEntry.card != null) {
                aiAnimFrom = newEntry.from
                aiAnimCard = newEntry.card
                aiAnimTo = newEntry.to
                aiAnimAtMs = lastAiMoveAtMs
            }
        }
        invalidate()
        scheduleAiIfTurn()
        if (BuildConfig.DEBUG) GameLog.add("aiStep: fertig, scheduleAiIfTurn aufgerufen")

        // Debug-Modus KI vs KI: Nach Spielende automatisch neue Partie starten,
        // damit man viele Spiele hintereinander beobachten kann (z. B. Freeze-Repro #50).
        if (game.aiVsAi && game.isGameOver()) {
            if (BuildConfig.DEBUG) GameLog.add("KI vs KI: Partie beendet (winner=${game.winner}, isDraw=${game.isDraw}) – starte in 3s neue Partie")
            postDelayed({
                if (game.aiVsAi) {
                    game.newGame()
                    aiSteps = 0
                    aiRetryGuard.reset()
                    lastAiMoveAtMs = null
                    aiAnimFrom = null
                    aiAnimCard = null
                    aiAnimTo = null
                    aiAnimAtMs = null
                    invalidate()
                    scheduleAiIfTurn()
                    if (BuildConfig.DEBUG) GameLog.add("KI vs KI: neue Partie gestartet, currentPlayer=${game.currentPlayer}")
                }
            }, 3000)
        }
        // Damit auch alternative Layouts (Zones, Extra) den Zug sehen:
        // onLocalAction löst in MainActivity die Invalidierung aller aktiven Layout-Views aus
        onLocalAction?.invoke()
    }

    /**
     * Issue #36/#45: Not-Ausgang nach wiederholt fehlgeschlagenen KI-Schritten
     * (siehe [aiRetryGuard]): Statt eines Endlos-Retrys wird versucht, den
     * KI-Zug regelkonform zu beenden. Nur bei leerer Hand UND leerer Ablage
     * ist der PASS über tapHand() ein legales Zugende; in jedem anderen Fall
     * wird eine reguläre KI-Aktion ausgeführt ([AiPlayer.executeNext]) –
     * chooseAction() findet z. B. bei MUST_PLAY + Freistelle den legalen
     * Hand→Freistelle-Zug, sonst das Ablegen auf die eigene Ablage.
     * Ein erzwungener `currentPlayer`-Wechsel aus der View entfällt (Issue #45):
     * Er umging die Zugende-Regel in Game.kt – die Ablage wanderte zurück auf
     * den 35er-Stapel bzw. die offene Handkarte blieb liegen.
     */
    private fun passAiTurn() {
        // Debug-Modus KI vs KI: Spieler am Zug statt fest Spieler 1.
        val player = if (game.aiVsAi) game.currentPlayer else 1
        val currentAi = if (game.aiVsAi && player == 0) ai0 else ai
        val hand = game.hands[player]
        try {
            if (hand.cards.isEmpty() && game.wastes[player].cards.isEmpty()) {
                // Fall A: Leere Hand + leere Ablage → legaler PASS via tapHand.
                game.tapHand(hand)
            } else {
                // Fall B/C (Issue #45): Reguläre KI-Aktion ausführen statt
                // erzwungenem Zugwechsel – so endet der Zug nur über ein
                // legales Ablegen/Passen oder die KI macht regulären Fortschritt.
                currentAi.executeNext(game)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Auch die Abgabe des KI-Zugs schlug fehl", e)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Layout neu berechnen; ein laufender Drag hat nach dem
        // Größen-/Orientierungswechsel keine gültigen Positionen mehr.
        drag.resetDrag()
        positions.clear()
        // HUD-Leiste oben (Issue #29): Das Spielfeld beginnt unterhalb der Leiste
        // (Höhe: 38 von 448 Referenz-Einheiten)
        // + TOP_ZONE_GAP: obere Spielerzone rutscht sichtbar unter die weiße
        // Trennlinie des Headers (Überlappung in der klassischen Ansicht)
        boardTop = (HUD_H + GAP_AFTER_HUD + TOP_ZONE_GAP) * (h / REF_H)
        // Untere Interaktionszeile (Issue #29b): Spielfeld endet oberhalb der
        // Zeile (48 Referenz-Einheiten, analog hudRect/GAP_AFTER_HUD oben) –
        // die Zeile verdeckt keine Stapel, der grüne Tisch scheint durch.
        val actionsH = ACTIONS_H * (h / REF_H)
        actionsRect.set(0f, h - actionsH, w.toFloat(), h.toFloat())
        relayout(w, (h - boardTop - actionsH).toInt())
    }

    /** Berechnet alle Stapelpositionen über BoardLayout; im Multiplayer liegt
     *  beim Gast (localPlayer == 1) die eigene Zone unten (Zonen vertikal
     *  getauscht, keine Links-rechts-Spiegelung). Die Y-Positionen beginnen
     *  unterhalb der HUD-Leiste ([boardTop]). */
    private fun relayout(w: Int, h: Int) {
        val layout = BoardLayout(w.toFloat(), h.toFloat(), bottomPlayer = if (localPlayer == 1) 1 else 0)
        boardLayout = layout
        cardW = layout.cardW
        cardH = layout.cardH
        positions.clear()
        positions.putAll(layout.place(game))
        // HUD-Leiste oben: Spielfeld unterhalb der Leiste beginnen lassen
        for (p in positions.values) p.y += boardTop
    }

    /** Horizontaler Versatz der Karten in den seitlichen Reihen. */
    internal fun step(pile: Pile, count: Int): Float {
        if (pile.type != PileType.TABLEAU || count < 2) return 0f
        return boardLayout?.fanStep(game.tableau.indexOf(pile), count) ?: 0f
    }

    internal fun topRect(pile: Pile): RectF = cardRect(pile, pile.cards.lastIndex)

    /** Rechteck der Karte [index] eines Stapels (Tableau: Karten liegen versetzt). */
    internal fun cardRect(pile: Pile, index: Int): RectF {
        val pos = positions.getValue(pile)
        val s = step(pile, pile.cards.size)
        return RectF(pos.x + index * s, pos.y, pos.x + index * s + cardW, pos.y + cardH)
    }

    /**
     * Index der obersten (zuletzt gezeichneten) Tableau-Karte unter (x, y)
     * oder -1. Nur Tableau-Stapel lassen Kartenfolgen greifen. Das klassische
     * Layout prüft jedes Karten-Rechteck direkt statt über Basis-Rechteck +
     * Fächerung – fächernde Reihen können über das Basis-Rechteck hinausreichen.
     */
    override fun hitCardIndex(pile: Pile, x: Float, y: Float): Int {
        if (pile.type != PileType.TABLEAU) return -1
        var hit = -1
        for (i in pile.cards.indices) {
            if (cardRect(pile, i).contains(x, y)) hit = i
        }
        return hit
    }

    /** Geometrie-Vertrag der Basis; das klassische Layout greift über eigene
     *  Wege (Drag-Controller/Renderer) zu. */
    override fun baseRectOf(pile: Pile): RectF = topRect(pile)

    override fun tableauCardRect(pile: Pile, index: Int): RectF = cardRect(pile, index)

    /** Rechteck über die komplette Tableau-Reihe (nicht nur die oberste Karte). */
    internal fun pileRect(pile: Pile): RectF {
        val pos = positions.getValue(pile)
        val n = pile.cards.size
        if (pile.type != PileType.TABLEAU || n < 2) return topRect(pile)
        val s = step(pile, n)
        val lastX = pos.x + s * (n - 1)
        val x0 = kotlin.math.min(pos.x, lastX)
        val x1 = kotlin.math.max(pos.x, lastX) + cardW
        return RectF(x0, pos.y, x1, pos.y + cardH)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(android.graphics.Color.rgb(24, 92, 60))

        // HUD-Leiste oben (Issue #29)
        renderer.drawHud(canvas)

        // Dauerhafte Zonen-Panels (Gegner oben, Spieler unten); die Zone des
        // Spielers am Zug bekommt zusätzlich einen Rand
        renderer.drawZonePanels(canvas)

        renderer.drawPileSlots(canvas)

        renderer.drawPileCards(canvas)

        // Gegnerzug-Hervorhebung: Start-/Zielfeld des letzten gegnerischen Zuges
        renderer.drawOpponentMoveHighlight(canvas)

        // Fliganimation: KI-Karte gleitet von Quelle zu Ziel
        renderer.drawAiMoveAnimation(canvas)

        // Kurzer Ziel-Puls nach jedem KI-Kartenzug (Mindest-Sichtzeit, s. AiMovePacing)
        renderer.drawAiMoveFlash(canvas)

        // Gültige Ziel-Stapel während des Ziehens hervorheben
        renderer.drawValidTargets(canvas)

        // Debug-Builds mit aktiviertem Debug-Schalter (Issue #82): während
        // des Drags die exakten Drop-Zonen einblenden
        if (BuildConfig.DEBUG && debugDropZonesEnabled) renderer.drawDebugDropZones(canvas)

        renderer.drawDraggedCards(canvas)

        renderer.drawSnapCard(canvas)

        // Untere Interaktionszeile (Issue #29b): transparent mit leichter
        // Schattierung, Buttons „Klopfen“ (und gegen die KI „Undo“, Issue #80),
        // solange ein Stopp-Anspruch offen ist; sonst zeigt die Zeile die Statuszeile.
        renderer.drawActionsBar(canvas, isStoppClaimable() && stoppClaimAllowed())

        // Lernhinweis in Debug und Release: offener Stopp-Anspruch gegen den
        // menschlichen Spieler – die KI könnte klopfen.
        renderer.drawStoppIndicator(canvas)
        renderer.drawInspectOverlay(canvas)
        // 13er-Stapel-Inspektion (Issue #84): jetzt CardWhite-Dialog aus
        // MainActivity (onReserveInspectClick), kein Canvas-Overlay mehr.
        renderer.drawEndScreen(canvas)
    }

    /**
     * Gegen die KI: Undo nimmt den letzten menschlichen Zug zurück – inklusive
     * aller KI-Züge danach (Game.undoToLastHumanMove). Funktioniert auch
     * während des KI-Zugs. Nur gegen die KI (vsAi, nicht aiVsAi) – nicht in
     * 2-Spieler-lokal, nicht online, nicht im KI-vs-KI-Debugmodus.
     */
    internal override fun undoAvailable(): Boolean =
        game.vsAi && !game.aiVsAi && game.canUndoToLastHumanMove() && !game.drawOfferPending

    /** Macht den letzten menschlichen Zug rückgängig (inkl. KI-Züge danach). */
    override fun performUndo() {
        if (undoAvailable() && game.undoToLastHumanMove()) {
            // KI-Steuerung neu starten: Nach dem Undo ist der Mensch wieder am Zug,
            // eine ggf. laufende KI-Sequenz muss gestoppt werden.
            pauseAi()
            //Animationszustand zurücksetzen
            aiAnimFrom = null
            aiAnimCard = null
            aiAnimTo = null
            aiAnimAtMs = null
            aiMoveFlashTarget = null
            aiMoveFlashAtMs = null
            onLocalAction?.invoke()
            kickAi()
        }
    }

    /** Gibt den Bitmap-Cache der Kartenbilder frei (aufgerufen aus
     *  MainActivity.onLowMemory); der Cache füllt sich beim nächsten Zeichnen
     *  erneut on demand. Das klassische Layout zeichnet über seinen Renderer,
     *  daher hier dessen Cache. */
    override fun clearCardArtCache() {
        renderer.clearCardArtCache()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                drag.beginTouch(x, y)
                // Touch-Start zusätzlich in der Basis merken: Der gemeinsame
                // End-Screen-Tap (BaseGameView.handleEndScreenTap) prüft ihn.
                touchStart.set(x, y)
                // TopBar oben (Issue #29, TopBar-Design-Skizze): Zurück-Pfeil
                // und Überlauf-Menü (⋮); im End-Screen
                // reagieren sie nicht.
                val gOver = game.isGameOver()
                downOnBack = !gOver && inspectPile == null && backRect.contains(x, y)
                downOnMenu = !gOver && !downOnBack &&
                    inspectPile == null && menuRect.contains(x, y)
                // Undo-Button in der Aktionsleiste (Issue #80): nur gegen die KI
                downOnUndo = !gOver && !downOnBack && !downOnMenu &&
                    inspectPile == null &&
                    undoButtonShown() && undoRect.contains(x, y)
                if (downOnBack || downOnMenu || downOnUndo) {
                    // Aktion folgt bei ACTION_UP
                } else {
                    // Kartenfolge: im Tableau lässt sich jede Karte greifen; gezogen
                    // wird die gültige Folge ab der gegriffenen Karte (Hausregel),
                    // ansonsten nur die oberste Karte.
                    // !game.isGameOver() schließt Sieg, Remis und das offene
                    // Remis-Angebot ein; die Zählung läuft in Game nach jeder Aktion.
                    val pile = game.allPiles
                        .takeIf { inspectPile == null && !game.isGameOver() && inputAllowed() }
                        ?.firstOrNull { p ->
                            game.isSource(p) &&
                                (if (p.type == PileType.TABLEAU) hitCardIndex(p, x, y) >= 0
                                else topRect(p).contains(x, y))
                        }
                    if (pile != null) {
                        val index = if (pile.type == PileType.TABLEAU) hitCardIndex(pile, x, y)
                        else pile.cards.lastIndex
                        val count = when {
                            pile.type != PileType.TABLEAU -> 1
                            !game.rules.sequenceMovesEnabled ->
                                if (index == pile.cards.lastIndex) 1 else 0
                            game.isRun(pile, index) -> pile.cards.size - index
                            index == pile.cards.lastIndex -> 1
                            else -> 0
                        }
                        if (count > 0) {
                            drag.beginDrag(pile, count, cardRect(pile, index), x, y)
                        }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                drag.onMove(x, y)
            }
            MotionEvent.ACTION_UP -> {
                val from = drag.dragFrom
                when {
                    // End-Screen (Issue #4): nur seine beiden Buttons reagieren.
                    // isGameOver() deckt Sieg, Remis und das pausierende Remis-Angebot ab.
                    game.isGameOver() -> handleEndScreenTap(x, y)
                    // Detail-Overlay offen: beliebiger Tap schließt es – hat Vorrang
                    // vor allen anderen Aktionen (Zurück, Menü, Undo, Klopfen, Karten).
                    // UX-Fix: vorher stand dieser Zweig erst nach den downOn*-Checks,
                    // sodass z. B. der Zurück-Pfeil das Spiel verließ statt das
                    // Overlay zu schließen.
                    inspectPile != null -> inspectPile = null
                    // Tap auf den Zurück-Pfeil: zum Startmenü
                    downOnBack && backRect.contains(x, y) -> performTopBarBack()
                    // Tap auf das Überlauf-Menü (⋮): Popup-Menü (Neues Spiel,
                    // Einstellungen) an der Tipp-Position öffnen
                    downOnMenu && menuRect.contains(x, y) -> performTopBarMenu(x, y)
                    // Undo-Button in der Aktionsleiste (Issue #80): letzten Zug
                    // zurücknehmen – nur gegen die KI sichtbar; performUndo
                    // prüft die aktuelle Berechtigung.
                    downOnUndo && undoRect.contains(x, y) &&
                        undoRect.contains(drag.touchStart.x, drag.touchStart.y)
                    -> performUndo()
                    // Klopfen („Stopp!“-Ruf) in der unteren Interaktionszeile:
                    // die Claim-Logik (caller = Nicht-Säumiger, claimStopp,
                    // Stopp-Dialog, Sync) liegt in MainActivity (Issue #29b/#23)
                    from == null && isStoppClaimable() && stoppClaimAllowed() &&
                        knockRect.contains(x, y) && knockRect.contains(drag.touchStart.x, drag.touchStart.y)
                    -> onKnockClick?.invoke()
                    from != null -> {
                        // Tap ohne Drag-Bewegung auf einer Reihe: Detailansicht öffnen
                        if (!drag.moved && from.type == PileType.TABLEAU && from.cards.size >= 2) {
                            inspectPile = from
                        } else if (!drag.moved && from.type == PileType.RESERVE) {
                            // Issue #42: Tap ohne Drag-Bewegung auf den 13er-Stapel.
                            // Verdeckte oberste Karte: manuell umdrehen (freie Aktion
                            // ohne Zugwechsel; Issue #46 Defense in Depth: nur auf
                            // dem eigenen Slot des Spielers am Zug). Offene
                            // oberste Karte: Inspektions-Dialog (Issue #84).
                            val top = from.top
                            if (top != null && !top.faceUp) {
                                if (from.owner == game.currentPlayer && game.tapReserve(from)) onLocalAction?.invoke()
                            } else {
                                onReserveInspectClick?.invoke(from)
                            }
                        } else {
                            // Ziel = erster Stapel, über dem mind. DROP_OVERLAP_FRACTION
                            // der gezogenen Karte liegt und der den Zug annimmt
                            val target = drag.findDropTarget(from)
                            if (target != null) {
                                // Starte glatte Animation zum Ziel
                                drag.startDropAnimation(from, target, drag.dragCount)
                            } else if (drag.dragCount == 1) {
                                // Ungültiger Zug: Karte springt animiert zurück
                                val hint = game.allPiles.firstOrNull { p ->
                                    p !== from &&
                                        drag.dropOverlap(pileRect(p)) >= GameDragController.DROP_OVERLAP_FRACTION
                                }
                                drag.startSnapBack(from, hint)
                            } else {
                                // Ungültige Kartenfolge: zurücksetzen
                                drag.resetDrag()
                            }
                        }
                    }
                    // Während des KI-Zugs sind keine Züge möglich; die rein
                    // lesende 13er-Stapel-Inspektion (Issue #41/#84) bleibt auch
                    // dann erlaubt – für beide Spieler-Slots.
                    else -> {
                        if (!drag.moved) {
                            game.reserves.firstOrNull {
                                topRect(it).contains(x, y) &&
                                    topRect(it).contains(drag.touchStart.x, drag.touchStart.y)
                            }?.let { pile ->
                                // Issue #42: Einzelklick auf 13er-Stapel. Verdeckte
                                // oberste Karte: umdrehen (soweit Eingaben erlaubt,
                                // nur auf dem eigenen Slot des Spielers am Zug –
                                // Issue #46, Defense in Depth). Offene oberste
                                // Karte: Inspektions-Dialog öffnen (rein lesend,
                                // Issue #84).
                                val top = pile.top
                                if (top != null && !top.faceUp &&
                                    pile.owner == game.currentPlayer && inputAllowed()
                                ) {
                                    if (game.tapReserve(pile)) {
                                        onLocalAction?.invoke()
                                    }
                                } else {
                                    onReserveInspectClick?.invoke(pile)
                                }
                            }
                        }
                        if (!isAiTurn()) {
                            val hand = game.hands[game.currentPlayer]
                            val rect = topRect(hand)
                            if (rect.contains(x, y) && rect.contains(drag.touchStart.x, drag.touchStart.y)) {
                                val before = game.currentPlayer to
                                    (hand.cards.size to hand.top?.faceUp)
                                game.tapHand(hand)
                                val after = game.currentPlayer to
                                    (hand.cards.size to hand.top?.faceUp)
                                if (before != after) onLocalAction?.invoke()
                            } else if (!drag.moved) {
                                // Tap auf eine lange Reihe (auch abseits der obersten Karte)
                                val tapped = game.tableau.firstOrNull {
                                    it.cards.size >= 2 &&
                                        pileRect(it).contains(x, y) &&
                                        pileRect(it).contains(drag.touchStart.x, drag.touchStart.y)
                                }
                                if (tapped != null) inspectPile = tapped
                            }
                        }
                    }
                }
                // Drop-Animation (Issue #16): dragFrom erst in cleanupDropAnimation()
                // nullen, sonst verschwindet der Geist der gezogenen Karte während
                // der 150-ms-Animation und springt visuell auf den Ursprungsstapel.
                if (!drag.dropAnimationRunning) {
                    drag.resetDrag()
                }
                downOnBack = false
                downOnMenu = false
                downOnUndo = false
                // Nach jeder Tap-Aktion: kickAi() prüft, ob die KI bei offenem
                // Stopp-Anspruch gegen den Menschen sofort klopft – auch mitten
                // im Zug des Menschen (z. B. Reveal/Wenden trotz Pflichtzug,
                // Issue: KI klopft nicht bei Mid-turn-Fehler), und startet
                // ihren Zug, wenn sie am Zug ist (scheduleAiIfTurn innen).
                kickAi()
            }
            MotionEvent.ACTION_CANCEL -> {
                drag.resetDrag()
                downOnBack = false
                downOnMenu = false
                downOnUndo = false
                drag.cancelSnapBack()
                drag.cancelDropAnimation()
            }
        }
        invalidate()
        return true
    }

    override fun onDetachedFromWindow() {
        drag.cancelSnapBack()
        drag.cancelDropAnimation()
        removeCallbacks(aiRunnable)
        aiAnimFrom = null
        aiAnimCard = null
        aiAnimTo = null
        aiAnimAtMs = null
        super.onDetachedFromWindow()
    }
}
