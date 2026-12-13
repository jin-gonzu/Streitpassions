package com.example.streitpatience

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

class GameView(context: Context) : View(context) {
    val game = Game()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Namen der beiden Spieler (0 = Rot/unten, 1 = Schwarz/oben). */
    private val playerNames = arrayOf("Rot", "Schwarz")

    /**
     * Wird einmal pro beendeter Partie ausgelöst, bevor das neue Spiel startet.
     * winner: 0/1 bei Sieg, null bei Unentschieden (Blockade).
     */
    var onGameEnd: ((winner: Int?) -> Unit)? = null

    private var cardW = 0f
    private var cardH = 0f
    private var boardLayout: BoardLayout? = null
    private val positions = HashMap<Pile, PointF>()

    /**
     * Untere Interaktionszeile (Issue #29b): transparenter Hintergrund mit
     * leichter Schattierung, einziger Button „Klopfen“ („Stopp!“-Ruf,
     * Logik Issue #22/#23) – identisch zur unteren Zeile der anderen Layouts.
     */
    private val actionsRect = RectF()
    private val knockRect = RectF()

    /** HUD-Leiste oben (Issue #29, 1:1 aus ExtraBaseGameView): Zurück-Pfeil,
     *  Settings-Zahnrad, Timer, Zugstatus – Callbacks wie in Zones/Extra. */
    var onBackClick: (() -> Unit)? = null
    var onSettingsClick: (() -> Unit)? = null
    private val backRect = RectF()
    private val settingsRect = RectF()
    private var downOnBack = false
    private var downOnSettings = false

    /** Startzeitpunkt für die Timer-Anzeige der HUD-Leiste. */
    private var timerStartMs = 0L

    /** startedAtMs der Partie, die zuletzt für den HUD-Timer maßgeblich war
     *  (Reset bei newGame, wie ZonesGameView). */
    private var lastGameStartMs = 0L

    /** Oberkante des Spielfelds = Unterkante der HUD-Leiste (+ Lücke). */
    private var boardTop = 0f

    private val highlightColor = context.getColor(R.color.highlight_valid)

    private var dragFrom: Pile? = null
    private var touchStart = PointF()
    private var grabOffset = PointF()
    private var dragPos = PointF()

    /**
     * Kartenfolgen verschieben (Hausregel): Anzahl der Karten, die beim
     * laufenden Drag gemeinsam gezogen werden (1 = einzelne Karte).
     */
    private var dragCount = 1

    /** Animation für das Ablegen von Karten auf ein Ziel. */
    private var dropAnimator: ValueAnimator? = null
    private var dropTargetPile: Pile? = null
    private var dropTargetRect: RectF? = null
    private var dropFromPile: Pile? = null
    private var dropStartCount = 0

    /** Kartengröße bei Start der Drop-Animation (vergrößert -> normal, Issue #1). */
    private var dropStartW = 0f
    private var dropStartH = 0f

    /** Debug-only: Button, um einen KI-Schritt rückgängig zu machen
     *  (knapp über der unteren Interaktionszeile, rechts). */
    private val kiUndoBtn = RectF()
    private var downOnKiUndo = false

    /** Zeitpunkt (elapsedRealtime), an dem der zweite Finger aufgesetzt wurde. */
    private var twoFingerTapTime = 0L

    /** Animation, mit der eine ungültig abgelegte Karte zurückspringt. */
    private var snapAnimator: ValueAnimator? = null
    private var snapPile: Pile? = null
    private var snapCard: Card? = null
    private var snapHint: Pile? = null
    private val snapPos = PointF()

    /** Letzte bekannte Fingerposition für glatteres Drag-Verhalten. */
    private val lastTouchPos = PointF()
    /** Zielposition für die Drag-Animation (folgt dem Finger). */
    private val targetDragPos = PointF()
    /** Animation für glattes Ziehen von Karten. */
    private var dragAnimator: ValueAnimator? = null
    /** Letzter Zeitstempel für Touch-Events (für Drag-Optimierung). */
    private var lastTouchTime = 0L

    /** Angezapfte Reihe, die gerade im Detail-Overlay vergrößert gezeigt wird. */
    private var inspectPile: Pile? = null
    private var moved = false
    private val touchSlop by lazy { ViewConfiguration.get(context).scaledTouchSlop.toFloat() }

    // ========== Vergrößerte Handkarte (Issue #1) ==========

    /** Einstellungen (Anzeige-Modus der vergrößerten Handkarte). */

    /** Im Modus TAP: Der Spieler hat die Vergrößerung per Tipp eingeschaltet. */

    /** Der laufende Drag startete auf der vergrößerten Handkarte. */

    /** Größe der gezogenen Karte(n): normal oder vergrößert (Griff auf der Handkarte). */
    private var dragW = 0f
    private var dragH = 0f

    /** Zeichenbreite der zurück springenden Karte (Issue #1). */
    private var snapCardW = 0f

    /** Zeichnen-Helper: Zeitfenster, innerhalb dessen ein Zwei-Finger-Tap als Geste gilt. */
    private companion object {
        private const val TWO_FINGER_TAP_MS = 350L

        /** Anteil (0..1) der gezogenen Karte, der über einem Stapel liegen muss,
         *  damit der Drop zählt – statt nur des exakten Mittelpunkts. */
        private const val DROP_OVERLAP_FRACTION = 0.2f

        // HUD-Leiste oben (Issue #29): identische Maße wie in der Vorlage
        // ExtraBaseGameView – Referenz 320 x 448, Höhe 38 (+ 4 Lücke darunter)
        private const val REF_W = 320f
        private const val REF_H = 448f
        private const val HUD_H = 38f
        private const val GAP_AFTER_HUD = 4f

        // Untere Interaktionszeile (Issue #29b): gleiche Referenz 320 x 448,
        // Höhe 48 wie die Aktionsleiste der Extra-/Zonen-Layouts
        private const val ACTIONS_H = 48f
        private val INK = Color.parseColor("#171717")
    }

    /** Feuert nach jeder lokalen Aktion, die den Spielzustand geändert hat. */
    var onLocalAction: (() -> Unit)? = null

    /** Feuert nach erfolgreichem "Stopp!"-Ruf (Tap oder KI) mit den Fehler-Details für den Dialog. */
    var onStoppClaimed: ((StoppInfo) -> Unit)? = null

    /** Feuert bei Tap auf den Klopfen-Button der unteren Interaktionszeile
     *  (Issue #29b) – die Claim-Logik (caller = Nicht-Säumiger, claimStopp,
     *  Stopp-Dialog, Sync) liegt in MainActivity (Verdrahtung aus Issue #23). */
    var onKnockClick: (() -> Unit)? = null

    /** Feuert, wenn der Gast nach Spielende per Tipp einen Neustart anfordert. */
    var onRestartRequest: (() -> Unit)? = null

    /** Feuert, wenn im End-Screen "Zum Menü" gewählt wird – von MainActivity gesetzt. */
    var onEndToMenu: (() -> Unit)? = null

    /** Liefert optionale Punktestand-Zeilen für den End-Screen – von MainActivity gesetzt. */
    var endScreenScores: (() -> String?)? = null

    /** End-Screen-Overlay bei Partieende (Issue #4). */
    private val endScreen = EndScreen(context)

    // ========== Computergegner (Einzelspieler-Modus) ==========

    private val ai = AiPlayer(1)
    private var aiSteps = 0
    private val aiRunnable = Runnable { aiStep() }

    /** Verzögerung zwischen zwei KI-Aktionen in Millisekunden (im Debug länger, damit man mitverfolgen kann). */
    private val aiStepDelayMs = if (BuildConfig.DEBUG) 1500L else 500L

    /** Sicherheitsnetz: maximale KI-Aktionen pro Zug. */
    private val maxAiStepsPerTurn = 400

    /**
     * Multiplayer: 0 oder 1 = lokaler Spieler (sitzt unten), null = lokaler
     * 2-Spieler-Modus am selben Gerät. Löst ein Neu-Layout aus.
     */
    var localPlayer: Int? = null
        set(value) {
            field = value
            requestLayout()
        }

    /**
     * Darstellungsstil der Karten in diesem Layout (aus den Einstellungen pro Layout).
     * Issue #28: Default im Release MODERN – CLASSIC ist nur im Debug wählbar
     * (Fallback, bis applyCardStyles() den gespeicherten Stil geladen hat).
     */
    var cardStyle: CardStyle = if (BuildConfig.DEBUG) CardStyle.CLASSIC else CardStyle.MODERN

    private val cardArt by lazy { CardArt(context) }

    /** Im Multiplayer und gegen die KI darf nur der Spieler am Zug Eingaben tätigen. */
    private fun inputAllowed(): Boolean =
        (localPlayer == null || game.currentPlayer == localPlayer) &&
            !(game.vsAi && game.currentPlayer == 1)

    /** True, solange der Computergegner (Spieler 1) gerade am Zug ist. */
    private fun isAiTurn(): Boolean =
        game.vsAi && game.currentPlayer == 1 && !game.isGameOver()

    /** Startet die KI, wenn der Einzelspieler-Modus aktiv und die KI am Zug ist. */
    fun kickAi() {
        aiSteps = 0
        // KI klopft sofort, wenn der menschliche Spieler nach seinem Ablegen noch
        // einen Pflichtzug (Ass-Stapel) hat – auch mitten im Zug des Menschen.
        if (game.vsAi && game.winner == null && game.stoppClaimableFor == 0 && game.claimStopp(1)) {
            if (BuildConfig.DEBUG) GameLog.add("kickAi: KI ruft Stopp (claimStopp)")
            game.lastStopp?.let { onStoppClaimed?.invoke(it) }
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
        if (game.currentPlayer == 0) aiSteps = 0
        if (isAiTurn()) postDelayed(aiRunnable, aiStepDelayMs)
    }

    /** Führt eine Aktion der KI aus und plant die nächste. */
    private fun aiStep() {
        if (BuildConfig.DEBUG) GameLog.add("aiStep: betreten (aiSteps=$aiSteps, isAiTurn=${isAiTurn()}, currentPlayer=${game.currentPlayer})")
        if (!isAiTurn()) {
            if (BuildConfig.DEBUG) GameLog.add("aiStep: kein KI-Zug mehr, return")
            return
        }
        if (BuildConfig.DEBUG) GameLog.add("--- KI-Zug beginnt (Schritt $aiSteps) ---")
        if (aiSteps < maxAiStepsPerTurn) {
            aiSteps++
            // Hat der Mensch beim Zugwechsel einen Pflichtzug übersehen,
            // ruft die KI "Stopp!" und ist danach selbst am Zug.
            if (game.stoppClaimableFor == 0 && game.claimStopp(1)) {
                if (BuildConfig.DEBUG) GameLog.add("aiStep: KI ruft Stopp (claimStopp)")
            } else {
                if (BuildConfig.DEBUG) GameLog.add("KI Schritt $aiSteps: executeNext starten")
                try {
                    val ok = ai.executeNext(game)
                    if (BuildConfig.DEBUG) GameLog.add("KI Schritt $aiSteps: ${if (ok) "ok" else "keine Aktion"}")
                } catch (e: Exception) {
                    if (BuildConfig.DEBUG) GameLog.add("KI-Fehler nach Zugbeginn (Schritt $aiSteps): ${e.message ?: e.javaClass.simpleName}")
                }
            }
        } else {
            if (BuildConfig.DEBUG) GameLog.add("aiStep: maxAiStepsPerTurn erreicht, Sicherheitsnetz")
            // Sicherheitsnetz: Zug der KI notfalls erzwingen (ablegen oder abgeben).
            // Die oberste Handkarte wird NICHT direkt per faceUp aufgedeckt: Ohne
            // Historien-Eintrag ließe undo() sie aufgedeckt (Issue #27). tapHand()
            // deckt sie beim folgenden Schritt regulär auf (Issue #14); erst dann
            // nimmt move() sie auf die Ablage an.
            val hand = game.hands[1]
            if (!game.move(hand, game.wastes[1])) game.tapHand(hand)
        }
        invalidate()
        scheduleAiIfTurn()
        if (BuildConfig.DEBUG) GameLog.add("aiStep: fertig, scheduleAiIfTurn aufgerufen")
        // Damit auch alternative Layouts (Zones, Extra) den Zug sehen:
        // onLocalAction löst in MainActivity die Invalidierung aller aktiven Layout-Views aus
        onLocalAction?.invoke()
    }

    /**
     * "Stopp!" ist vom Zug-Input entkoppelt (Issue #22): Der Anspruch entsteht
     * direkt nach dem Ablegen des Gegners, also mitten in dessen Zug – der lokale
     * Spieler darf ihn sofort einlösen, solange er nicht selbst der Säumige ist.
     */
    private fun stoppClaimAllowed(): Boolean = game.stoppClaimAllowedFor(localPlayer)

    private fun mirrorLayout(): Boolean = localPlayer == 1

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Layout neu berechnen; ein laufender Drag hat nach dem
        // Größen-/Orientierungswechsel keine gültigen Positionen mehr.
        dragFrom = null
        dragCount = 1
        positions.clear()
        // HUD-Leiste oben (Issue #29): Das Spielfeld beginnt unterhalb der Leiste
        // (Höhe wie in der Vorlage ExtraBaseGameView: 38 von 448 Referenz-Einheiten)
        boardTop = (HUD_H + GAP_AFTER_HUD) * (h / REF_H)
        // Untere Interaktionszeile (Issue #29b): Spielfeld endet oberhalb der
        // Zeile (48 Referenz-Einheiten, analog hudRect/GAP_AFTER_HUD oben) –
        // die Zeile verdeckt keine Stapel, der grüne Tisch scheint durch.
        val actionsH = ACTIONS_H * (h / REF_H)
        actionsRect.set(0f, h - actionsH, w.toFloat(), h.toFloat())
        relayout(w, (h - boardTop - actionsH).toInt())
        // Debug: KI-Zurück-Button unten rechts, knapp über der Interaktionszeile
        kiUndoBtn.set(
            w - cardW * 2.4f, actionsRect.top - cardW * 1.15f,
            w - cardW * 0.2f, actionsRect.top - cardW * 0.25f
        )
    }

    /** Berechnet alle Stapelpositionen über BoardLayout (ggf. an der Mittelachse gespiegelt);
     *  die Y-Positionen beginnen unterhalb der HUD-Leiste ([boardTop]). */
    private fun relayout(w: Int, h: Int) {
        val layout = BoardLayout(w.toFloat(), h.toFloat())
        boardLayout = layout
        cardW = layout.cardW
        cardH = layout.cardH
        positions.clear()
        positions.putAll(layout.place(game))
        // Bluetooth-Modus: Spieler 1 sieht das Brett an der Mittelachse gespiegelt
        if (mirrorLayout()) {
            for (p in positions.values) p.x = w - p.x - cardW
        }
        // HUD-Leiste oben: Spielfeld unterhalb der Leiste beginnen lassen
        for (p in positions.values) p.y += boardTop
    }

    /** Horizontaler Versatz der Karten in den seitlichen Reihen. */
    private fun step(pile: Pile, count: Int): Float {
        if (pile.type != PileType.TABLEAU || count < 2) return 0f
        val s = boardLayout?.fanStep(game.tableau.indexOf(pile), count) ?: 0f
        // Gespiegeltes Brett: Fächerung seitenverkehrt, damit sie nach außen zeigt
        return if (mirrorLayout()) -s else s
    }

    private fun topRect(pile: Pile): RectF = cardRect(pile, pile.cards.lastIndex)

    /** Rechteck der Karte [index] eines Stapels (Tableau: Karten liegen versetzt). */
    private fun cardRect(pile: Pile, index: Int): RectF {
        val pos = positions.getValue(pile)
        val s = step(pile, pile.cards.size)
        return RectF(pos.x + index * s, pos.y, pos.x + index * s + cardW, pos.y + cardH)
    }

    /**
     * Index der obersten (zuletzt gezeichneten) Tableau-Karte unter (x, y)
     * oder -1. Nur Tableau-Stapel lassen Kartenfolgen greifen.
     */
    private fun hitCardIndex(pile: Pile, x: Float, y: Float): Int {
        if (pile.type != PileType.TABLEAU) return -1
        var hit = -1
        for (i in pile.cards.indices) {
            if (cardRect(pile, i).contains(x, y)) hit = i
        }
        return hit
    }

    /** Rechteck über die komplette Tableau-Reihe (nicht nur die oberste Karte). */
    private fun pileRect(pile: Pile): RectF {
        val pos = positions.getValue(pile)
        val n = pile.cards.size
        if (pile.type != PileType.TABLEAU || n < 2) return topRect(pile)
        val s = step(pile, n)
        val lastX = pos.x + s * (n - 1)
        val x0 = min(pos.x, lastX)
        val x1 = max(pos.x, lastX) + cardW
        return RectF(x0, pos.y, x1, pos.y + cardH)
    }

    /** Rechteck der gerade gezogenen (untersten) Karte. */
    private fun dragRect(): RectF =
        RectF(dragPos.x, dragPos.y, dragPos.x + dragW, dragPos.y + dragH)

    /** Anteil (0..1) der gezogenen Karte, der das Gebiet [area] überlappt. */
    private fun dropOverlap(area: RectF): Float {
        val dr = dragRect()
        val ix = minOf(area.right, dr.right) - maxOf(area.left, dr.left)
        val iy = minOf(area.bottom, dr.bottom) - maxOf(area.top, dr.top)
        if (ix <= 0f || iy <= 0f) return 0f
        return (ix * iy) / (dr.width() * dr.height())
    }

    /**
     * Sucht den Ziel-Stapel exakt wie beim Drop in ACTION_UP: der erste Stapel
     * (außer dem Ursprung), bei dem mindestens [DROP_OVERLAP_FRACTION] der
     * gezogenen Karte über seinem belegten Gebiet liegt UND der den Zug annimmt
     * (canMove / canMoveSequence). Als Gebiet gilt alles, was aktuell auf dem
     * Stapel liegt: bei Tableau-Reihen die komplette Fächerung ([pileRect]),
     * sonst die oberste Karte ([topRect]).
     */
    private fun findDropTarget(from: Pile): Pile? {
        val start = from.cards.size - dragCount
        return game.allPiles
            .filter { it !== from }
            .filter { dropOverlap(pileRect(it)) >= DROP_OVERLAP_FRACTION }
            .firstOrNull { p ->
                if (dragCount > 1) game.canMoveSequence(from, start, p) else game.canMove(from, p)
            }
    }


    /** Zeichnet visuelle Trennlinien zwischen mittlerer Gruppe und seitlichen Stapeln. */
    private fun drawSeparationLines(canvas: Canvas) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = Color.BLACK
        paint.alpha = 180

        // Horizontale Linien zwischen oberer Zone/mittleren Reihen und unterer Zone
        val topY = (positions[game.reserves[1]]?.y ?: return) + cardH
        val bottomY = positions[game.reserves[0]]?.y ?: return
        val middleTop = positions[game.tableau[0]]?.y ?: return
        val middleBottom = (positions[game.tableau[3]]?.y ?: return) + cardH

        // Linie zwischen oberer Zone und mittlerer Gruppe
        val topLineY = (topY + middleTop) / 2f
        canvas.drawLine(0f, topLineY, width.toFloat(), topLineY, paint)

        // Linie zwischen mittlerer Gruppe und unterer Zone
        val bottomLineY = (middleBottom + bottomY) / 2f
        canvas.drawLine(0f, bottomLineY, width.toFloat(), bottomLineY, paint)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.rgb(24, 92, 60))

        // HUD-Leiste oben (Issue #29): identisch zur Vorlage ExtraBaseGameView
        drawHud(canvas)

        // Zone des Spielers am Zug dezent hervorheben
        if (!game.isGameOver()) {
            boardLayout?.let { layout ->
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(28, 255, 255, 255)
                // Spielfeld beginnt unterhalb der HUD-Leiste (boardTop)
                val zr = layout.zoneRect(game.currentPlayer)
                canvas.drawRoundRect(
                    RectF(zr.left, zr.top + boardTop, zr.right, zr.bottom + boardTop),
                    12f, 12f, paint
                )
            }
        }

        for (pile in game.allPiles) {
            val pos = positions.getValue(pile)
            drawSlot(canvas, pile, pos)
        }

        // Visuelle Trennung: schwarze Linien zwischen mittlerer Gruppe und seitlichen Stapeln
        drawSeparationLines(canvas)

        for (pile in game.allPiles) {
            val pos = positions.getValue(pile)
            val count = pile.cards.size -
                (if (pile === dragFrom) dragCount else 0) -
                (if (pile === snapPile) 1 else 0)
            if (count <= 0) continue
            if (pile.type == PileType.TABLEAU) {
                val s = step(pile, pile.cards.size)
                for (i in 0 until count) {
                    // alignRight: der sichtbare Kartenrand bleibt lesbar
                    drawCard(canvas, pile.cards[i], pos.x + i * s, pos.y,
                        alignRight = s < 0)
                }
            } else {
                drawCard(canvas, pile.cards[count - 1], pos.x, pos.y)
                if (pile.type == PileType.HAND || pile.type == PileType.RESERVE) {
                    drawText(canvas, "${pile.cards.size}", pos.x + cardW / 2,
                        pos.y + cardH * 0.95f, cardW * 0.28f, Color.GRAY)
                }
            }
        }

        // Gültige Ziel-Stapel während des Ziehens hervorheben
        dragFrom?.let { from ->
            val start = from.cards.size - dragCount
            for (pile in game.allPiles) {
                if (pile === from) continue
                val valid = if (dragCount > 1) game.canMoveSequence(from, start, pile)
                else game.canMove(from, pile)
                if (valid) drawHighlight(canvas, positions.getValue(pile))
            }
        }

        // Debug-Builds: während des Drags die exakten Drop-Zonen einblenden
        if (BuildConfig.DEBUG) drawDebugDropZones(canvas)

        // Gezogene Karte(n) behält die Ausrichtung ihres Ursprungsstapels;
        // eine von der vergrößerten Handkarte gegriffene Karte zieht in ihrer Größe
        dragFrom?.let { from ->
            val n = from.cards.size
            for (k in 0 until dragCount) {
                drawCardAt(canvas, from.cards[n - dragCount + k],
                    dragPos.x, dragPos.y + k * dragH * 0.3f, dragW)
            }
        }

        // Zurückspringende Karte mit rotem Rahmen als Hinweis auf den ungültigen Zug
        if (dragFrom == null) {
            snapCard?.let { card ->
                drawCardAt(canvas, card, snapPos.x, snapPos.y, snapCardW, invalid = true)
            }
        }
        // Untere Interaktionszeile (Issue #29b): transparent mit leichter
        // Schattierung, einziger Button „Klopfen“, solange ein Stopp-Anspruch
        // offen ist; sonst zeigt die Zeile die Statuszeile.
        drawActionsBar(canvas)
        if (BuildConfig.DEBUG && game.vsAi) drawKiUndoButton(canvas)
        drawInspectOverlay(canvas)
        drawEndScreen(canvas)
    }

    // ========== Untere Interaktionszeile (Issue #29b) ==========

    /**
     * Untere Interaktionszeile: dezenter transluzenter Schwarz-Verlauf über
     * dem grünen Tisch (transparenter Hintergrund, passt sich wie die HUD-
     * Leiste oben an). Darin der „Klopfen“-Button („Stopp!“-Ruf, Issue #22/#23)
     * als flache Pille im Stil der Extra-Vorlage – identisch zur unteren Zeile
     * der anderen drei Layouts. Solange kein Anspruch offen ist, liegt in der
     * Zeile stattdessen die Statuszeile (der Zugstatus steht zusätzlich in der
     * HUD oben); die Pille verdeckt sie nur vorübergehend.
     */
    private fun drawActionsBar(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            actionsRect.left, actionsRect.top, actionsRect.left, actionsRect.bottom,
            Color.argb(0, 0, 0, 0), Color.argb(60, 0, 0, 0), Shader.TileMode.CLAMP
        )
        canvas.drawRect(actionsRect, paint)
        paint.shader = null

        if (isStoppClaimable() && stoppClaimAllowed()) {
            drawKnockButton(canvas)
        } else {
            knockRect.setEmpty()
            val status = when {
                game.winner != null -> context.getString(R.string.end_wins, name(game.winner!!))
                // Nach claimStopp() ist currentPlayer der Rufende – der Hinweis nennt
                // den Säumigen, der den Pflichtzug übersehen hat (Issue #27)
                game.stoppHint -> "Stopp! ${name(game.stoppOffender ?: game.currentPlayer)} muss den Pflichtzug ausführen"
                // Blockade-Ende (Issue #25): isDraw statt der teuren Live-Prüfung
                // isBlocked() (alle Stapelpaare beider Spieler je Frame) – checkWinner()
                // pflegt isDraw nach jedem Zug; ohne Gewinner und ohne isDraw kann
                // keine Blockade bestehen.
                game.isDraw -> context.getString(R.string.end_draw)
                else -> "${name(game.currentPlayer)} ist am Zug"
            }
            drawText(canvas, status, actionsRect.centerX(),
                actionsRect.centerY() + cardW * 0.14f, cardW * 0.4f, Color.WHITE)
        }
    }

    /** Klopfen-Pille („Stopp!“-Ruf) der unteren Interaktionszeile: flacher
     *  Pill-Stil der Extra-Vorlage (Füllung ORANGE mit 35 % Deckkraft,
     *  ORANGE-Strich, weißer Text) – identisch in allen vier Layouts. */
    private fun drawKnockButton(canvas: Canvas) {
        val u = width / REF_W
        val knockH = actionsRect.height() * 0.6f
        knockRect.set(
            6f * u, actionsRect.top + (actionsRect.height() - knockH) / 2f,
            width - 6f * u, actionsRect.top + (actionsRect.height() + knockH) / 2f
        )
        val knockR = 8f * u
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(90, 250, 80, 15) // ORANGE #FA500F wie Extra-Vorlage
        canvas.drawRoundRect(knockRect, knockR, knockR, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = Color.rgb(250, 80, 15)
        canvas.drawRoundRect(knockRect, knockR, knockR, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 13f * u
        paint.color = Color.WHITE
        canvas.drawText(
            "Klopfen", knockRect.centerX(),
            knockRect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
        )
    }

    // ========== HUD-Leiste oben (Issue #29, 1:1 aus ExtraBaseGameView.drawHud) ==========

    /**
     * HUD-Leiste oben: transparent (passt sich dem Hintergrund an – im
     * klassischen Layout grüner Tisch), mit Zurück-Pfeil (←) und
     * Settings-Zahnrad (⚙) links, Timer mittig, Zugstatus rechts,
     * Trennlinie unten – Maße und Icons identisch zur Vorlage
     * ExtraBaseGameView. Tippen auf ← meldet [onBackClick], auf ⚙
     * [onSettingsClick].
     */
    private fun drawHud(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val u = w / REF_W
        val v = h / REF_H
        val rect = RectF(0f, 0f, w, HUD_H * v)
        val density = resources.displayMetrics.density
        val centerY = rect.centerY()

        // Kein Balken-Hintergrund: transparent, der grüne Tisch scheint durch.
        // Icons/Text wie uebrige GameView-UI in Weiß.

        // Links: Zurück (←) und Settings (⚙) – je mind. 48 dp Touchfläche
        val touchW = kotlin.math.max(48f * density, 36f * u)
        backRect.set(0f, 0f, touchW, rect.height())
        settingsRect.set(touchW, 0f, touchW + touchW, rect.height())

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 2f * u
        paint.color = Color.WHITE

        // Zurück-Pfeil
        val bx = backRect.centerX()
        val arm = 6f * u
        canvas.drawLine(bx - arm, centerY, bx + arm, centerY, paint)
        canvas.drawLine(bx - arm, centerY, bx - arm + arm * 0.7f, centerY - arm * 0.7f, paint)
        canvas.drawLine(bx - arm, centerY, bx - arm + arm * 0.7f, centerY + arm * 0.7f, paint)

        // Settings-Zahnrad
        val sx = settingsRect.centerX()
        val gearR = 6.5f * u
        canvas.drawCircle(sx, centerY, gearR, paint)
        for (k in 0..7) {
            val a = Math.toRadians(k * 45.0)
            val c = Math.cos(a).toFloat()
            val s = Math.sin(a).toFloat()
            canvas.drawLine(
                sx + gearR * 0.85f * c, centerY + gearR * 0.85f * s,
                sx + gearR * 1.55f * c, centerY + gearR * 1.55f * s, paint
            )
        }

        // Mitte: Timer – bei neuer Partie neu starten (wie ZonesGameView, Issue #16):
        // newGame() setzt game.startedAtMs zurück; die Uhr darf nicht über Partien
        // hinweg weiterlaufen.
        if (game.startedAtMs != lastGameStartMs) {
            lastGameStartMs = game.startedAtMs
            timerStartMs = SystemClock.elapsedRealtime()
        }
        val elapsedSec = ((SystemClock.elapsedRealtime() - timerStartMs) / 1000L).coerceAtLeast(0)
        val timerText = context.getString(R.string.zone_timer_format, elapsedSec / 60, elapsedSec % 60)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 14f * u
        paint.color = Color.WHITE
        canvas.drawText(timerText, rect.centerX(), rect.top + 26f * v, paint)

        // Rechts: Zugstatus (wie in der Vorlage)
        val statusRes = when {
            game.currentPlayer == 0 -> R.string.zone_turn_player
            game.vsAi -> R.string.zone_turn_computer
            else -> R.string.zone_turn_opponent
        }
        paint.textAlign = Paint.Align.RIGHT
        paint.textSize = 11f * u
        paint.color = Color.argb(191, 255, 255, 255)
        canvas.drawText(context.getString(statusRes), rect.right - 22f * u, rect.top + 25f * v, paint)

        // Trennlinie
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = 1f
        paint.color = Color.argb(77, 255, 255, 255)
        canvas.drawLine(2f * u, rect.bottom, rect.right - 2f * u, rect.bottom, paint)

        postInvalidateDelayed(1000)
    }

    /**
     * End-Screen-Overlay (Issue #4): Ergebnis, Statistik (Züge, Dauer,
     * Punktestand) und die Buttons "Neues Spiel" / "Zum Menü" über dem Brett.
     */
    private fun drawEndScreen(canvas: Canvas) {
        // Issue #25: isGameOver() (winner != null || isDraw) deckt das Blockade-Ende
        // ab. Die zusätzliche Live-Prüfung isBlocked() ist redundant und teuer: Eine
        // Blockade entsteht nur durch Züge selbst, und deren checkWinner() setzt
        // isDraw – im laufenden Spiel (winner == null && !isDraw) ist isBlocked()
        // folglich immer falsch.
        if (!game.isGameOver()) return
        endScreen.draw(
            canvas,
            game.winner,
            game.winner?.let { name(it) } ?: "",
            game.getMoveCount(),
            game.elapsedSeconds(),
            endScreenScores?.invoke()
        )
    }

    /**
     * Tap im End-Screen (Issue #4): "Neues Spiel" meldet das Ergebnis und startet
     * die nächste Partie mit denselben Spielern (Multiplayer: Der Host startet neu
     * und sendet den Zustand, der Gast fordert den Neustart beim Host an).
     * "Zum Menü" meldet das Ergebnis ebenfalls und öffnet das Startmenü.
     */
    private fun handleEndScreenTap(x: Float, y: Float) {
        fun inside(rect: RectF) =
            rect.contains(x, y) && rect.contains(touchStart.x, touchStart.y)
        when {
            inside(endScreen.newGameRect) -> {
                onGameEnd?.invoke(game.winner)
                when (localPlayer) {
                    null -> game.newGame()
                    0 -> {
                        game.newGame()
                        onLocalAction?.invoke()
                    }
                    else -> onRestartRequest?.invoke()
                }
            }
            inside(endScreen.menuRect) -> {
                onGameEnd?.invoke(game.winner)
                onEndToMenu?.invoke()
            }
        }
    }

    /** Debug-only: KI-Zurück-Button – pausiert die KI und macht den letzten Zug rückgängig. */
    private fun drawKiUndoButton(canvas: Canvas) {
        val enabled = game.canUndo()
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(if (enabled) 60 else 25, 0, 0, 160)
        canvas.drawRoundRect(kiUndoBtn, 10f, 10f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = if (enabled) Color.argb(200, 255, 255, 255)
        else Color.argb(80, 255, 255, 255)
        canvas.drawRoundRect(kiUndoBtn, 10f, 10f, paint)
        drawText(canvas, "KI-Zurück", kiUndoBtn.centerX(),
            kiUndoBtn.centerY() + cardW * 0.11f, cardW * 0.22f,
            if (enabled) Color.WHITE else Color.argb(100, 255, 255, 255))
    }

    /** Debug: KI pausieren, einen Schritt zurücknehmen und die KI danach wieder anstoßen. */
    private fun performKiUndo() {
        removeCallbacks(aiRunnable)
        if (game.canUndo() && game.undo()) onLocalAction?.invoke()
        invalidate()
        scheduleAiIfTurn()
    }

    /** Rückgängig ist möglich, wenn Züge in der Historie liegen und Eingaben erlaubt sind. */
    private fun undoAvailable(): Boolean =
        game.canUndo() && inputAllowed() && !isAiTurn()

    /** Macht den letzten Zug rückgängig und meldet die Änderung (z. B. an den Multiplayer-Gast). */
    private fun performUndo() {
        if (undoAvailable() && game.undo()) onLocalAction?.invoke()
    }

    /** Der Gegner darf "Stopp!" rufen, sobald ein Pflichtzug übersehen wurde (auch mitten im Zug des Säumigen). */
    private fun isStoppClaimable(): Boolean =
        game.winner == null && game.stoppClaimableFor != null &&
            !(game.vsAi && game.stoppClaimableFor == 0) // gegen den Menschen klopft die KI selbst (kickAi)

    /** Vergrößerte Ansicht einer angetippten Reihe; ein weiterer Tap schließt sie. */
    private fun drawInspectOverlay(canvas: Canvas) {
        val pile = inspectPile ?: return

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(170, 0, 0, 0)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)

        val cards = pile.cards
        val n = cards.size
        if (n == 0) return
        val cols = min(4, n)
        val rows = ceil(n / cols.toFloat()).toInt()
        val availW = width * 0.94f
        val availH = height * 0.78f
        val w = min(availW / cols, availH / (rows * 1.45f))
        val h = w * 1.45f
        val gap = w * 0.08f
        val totalW = cols * w + (cols - 1) * gap
        val totalH = rows * h + (rows - 1) * gap
        val left = (width - totalW) / 2
        val top = (height - totalH) / 2 - h * 0.1f

        cards.forEachIndexed { i, card ->
            val col = i % cols
            val row = i / cols
            drawCardAt(canvas, card, left + col * (w + gap), top + row * (h + gap), w)
        }

        val hintX = width / 2f
        val hintY = top + totalH + h * 0.25f
        drawText(canvas, "${cards.size} Karten - Tippen zum Schließen",
            hintX, hintY, cardW * 0.35f, Color.WHITE)
    }

    /** Setzt die im Startmenü eingegebenen Spielernamen. */
    fun setPlayerNames(nameRed: String, nameBlack: String) {
        playerNames[0] = nameRed
        playerNames[1] = nameBlack
        invalidate()
    }

    /** Gibt den Bitmap-Cache der Kartenbilder frei (aufgerufen aus
     *  MainActivity.onLowMemory); der Cache füllt sich beim nächsten Zeichnen
     *  erneut on demand. */
    fun clearCardArtCache() {
        cardArt.clearCache()
    }

    private fun name(player: Int) = playerNames[player]

    private fun drawSlot(canvas: Canvas, pile: Pile, pos: PointF) {
        // Schwarze Kante für bessere visuelle Trennung
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = Color.BLACK
        paint.alpha = 150
        canvas.drawRoundRect(pos.x, pos.y, pos.x + cardW, pos.y + cardH, 10f, 10f, paint)
        
        // Hintergrund-Symbol für mittlere Stapel (Tableau und Foundation)
        if (pile.type == PileType.TABLEAU || pile.type == PileType.FOUNDATION) {
            // Bestimme den Symbol-Index basierend auf der Position im jeweiligen Array
            val indexInType = when (pile.type) {
                PileType.TABLEAU -> game.tableau.indexOf(pile)
                PileType.FOUNDATION -> game.foundations.indexOf(pile)
                else -> 0
            }
            val suit = Suit.values()[indexInType % 4]
            val symbol = suit.symbol
            val symbolColor = if (suit.isRed) context.getColor(R.color.card_text_red) 
                            else context.getColor(R.color.card_text_black)
            
            // Zeichne das Symbol in der Mitte des Slots
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = cardW * 0.5f
            paint.color = symbolColor
            paint.alpha = 120
            // Vertikal zentrieren: Text wird von der Baseline gezeichnet
            val yOffset = (cardH - paint.textSize) / 2f + paint.textSize * 0.25f
            canvas.drawText(symbol, pos.x + cardW / 2f, pos.y + yOffset, paint)
        }
        
        // Ursprünglicher Rahmen (weiß/rot)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.alpha = 255
        if (pile === snapHint) {
            // Ungültiges Ziel kurz rot markieren
            paint.strokeWidth = 5f
            paint.color = Color.argb(220, 220, 40, 40)
            paint.alpha = 220
        } else {
            paint.strokeWidth = 2f
            paint.color = Color.argb(90, 255, 255, 255)
        }
        canvas.drawRoundRect(pos.x, pos.y, pos.x + cardW, pos.y + cardH, 10f, 10f, paint)
    }

    private fun drawHighlight(canvas: Canvas, pos: PointF) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.color = highlightColor
        canvas.drawRoundRect(
            pos.x - 3, pos.y - 3, pos.x + cardW + 3, pos.y + cardH + 3, 10f, 10f, paint
        )
    }

    /**
     * Nur Debug-Builds: Zeichnet während eines Drags für jeden Ziel-Stapel das
     * exakte Rechteck, das beim Loslassen getestet wird (bei Tableau-Reihen
     * die komplette Fächerung via [pileRect], sonst [topRect]). Grün = Stapel,
     * der den Zug aktuell annimmt (mind.
     * DROP_OVERLAP_FRACTION Überlappung + gültiger Zug, exakt wie im
     * ACTION_UP-Drop), Rot = genug Überlappung, aber ungültiger Zug, Gelb =
     * etwas Überlappung, unter dem Schwellwert, Cyan = keine Überlappung.
     * Dazu das Rechteck der gezogenen Karte und die maximale Überlappung
     * in Prozent.
     */
    private fun drawDebugDropZones(canvas: Canvas) {
        val from = dragFrom ?: return
        val target = findDropTarget(from)
        val overlaps = game.allPiles.filter { it !== from }.map { it to pileRect(it) }
        val best = overlaps.maxOfOrNull { (_, r) -> dropOverlap(r) } ?: 0f
        for ((p, r) in overlaps) {
            val ov = dropOverlap(r)
            val isTarget = p === target
            val color = when {
                isTarget -> Color.GREEN
                ov >= DROP_OVERLAP_FRACTION -> Color.RED
                ov > 0f -> Color.YELLOW
                else -> Color.CYAN
            }
            // Halbtransparente Füllung, damit die Zone auch über Karten sichtbar bleibt
            paint.style = Paint.Style.FILL
            paint.color = color
            paint.alpha = if (isTarget) 80 else 40
            canvas.drawRect(r, paint)
            paint.alpha = 255
            // Kräftiger Rand: Ziel-Stapel durchgezogen und extra dick, Rest gestrichelt
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (isTarget) 6f else 4f
            paint.pathEffect = if (isTarget) null else DashPathEffect(floatArrayOf(8f, 5f), 0f)
            canvas.drawRect(r, paint)
            paint.pathEffect = null
        }
        // Rechteck der gezogenen Karte (weiß gestrichelt)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.WHITE
        paint.pathEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f)
        canvas.drawRect(dragRect(), paint)
        paint.pathEffect = null
        // Maximale Überlappung in Prozent über der gezogenen Karte anzeigen
        if (best > 0f) {
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.LEFT
            paint.textSize = 13f * (cardW / 40f).coerceAtLeast(1f)
            canvas.drawText("${(best * 100).toInt()} %", dragPos.x, dragPos.y - 6f, paint)
        }
    }

    private fun drawCard(
        canvas: Canvas,
        card: Card,
        x: Float,
        y: Float,
        alignRight: Boolean = false,
        invalid: Boolean = false
    ) = drawCardAt(canvas, card, x, y, cardW, alignRight, invalid)

    /** Zeichnet eine Karte mit expliziter Breite (z. B. vergrößert im Detail-Overlay). */
    private fun drawCardAt(
        canvas: Canvas,
        card: Card,
        x: Float,
        y: Float,
        w: Float,
        alignRight: Boolean = false,
        invalid: Boolean = false
    ) {
        drawCardContents(canvas, card, x, y, w, alignRight, invalid)
    }


    private fun drawCardContents(
        canvas: Canvas,
        card: Card,
        x: Float,
        y: Float,
        w: Float,
        alignRight: Boolean,
        invalid: Boolean
    ) {
        val h = w * 1.45f
        if (cardStyle == CardStyle.CLASSIC) {
            val bitmap = cardArt.bitmap(card, w, h)
            // Klassik-PNGs immer voll deckend zeichnen (Issue #18): kein Alpha
            // aus vorherigen Zeichenoperationen (z. B. Trennlinien) auf die Bitmap übertragen
            paint.alpha = 255
            canvas.drawBitmap(bitmap, x, y, paint)
        } else {
            drawFaceCanvas(canvas, card, x, y, w, h, alignRight)
        }

        if (invalid) {
            // Roter Rahmen für ungültige Züge
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f
            paint.color = Color.rgb(220, 30, 30)
            canvas.drawRect(RectF(x, y, x + w, y + h), paint)
        }
    }

    /** MODERN-Stil: Karte per Canvas zeichnen (Rang + Symbol). */
    private fun drawFaceCanvas(canvas: Canvas, card: Card, x: Float, y: Float, w: Float, h: Float, alignRight: Boolean) {
        val rect = RectF(x + 2, y, x + w - 2, y + h)
        paint.style = Paint.Style.FILL
        paint.color = when {
            card.faceUp -> Color.WHITE
            card.owner == 0 -> Color.rgb(165, 32, 40)
            else -> Color.rgb(28, 28, 34)
        }
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = if (card.faceUp) Color.DKGRAY else Color.WHITE
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        if (!card.faceUp) return
        val color = if (card.suit.isRed) Color.rgb(200, 20, 30) else Color.BLACK
        val cx = if (alignRight) x + w * 0.72f else x + w * 0.28f
        drawText(canvas, card.rankText, cx, y + h * 0.28f, w * 0.4f, color)
        drawText(canvas, card.suit.symbol, cx, y + h * 0.58f, w * 0.42f, color)
    }

    private fun drawText(canvas: Canvas, text: String, x: Float, y: Float, size: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        paint.color = color
        canvas.drawText(text, x, y, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelSnapBack()
                touchStart.set(x, y)
                moved = false
                // HUD-Buttons oben (Issue #29): Zurück-Pfeil und Settings-Zahnrad
                // wie in ExtraBaseGameView; im End-Screen reagieren sie nicht.
                val gOver = game.isGameOver()
                downOnBack = !gOver && backRect.contains(x, y)
                downOnSettings = !gOver && !downOnBack &&
                    inspectPile == null && settingsRect.contains(x, y)
                downOnKiUndo = BuildConfig.DEBUG && game.vsAi && !gOver && !downOnBack &&
                    !downOnSettings && inspectPile == null && kiUndoBtn.contains(x, y)
                twoFingerTapTime = 0L
                if (downOnBack || downOnSettings || downOnKiUndo) {
                    // Aktion folgt bei ACTION_UP
                } else {
                    // Kartenfolge: im Tableau lässt sich jede Karte greifen; gezogen
                    // wird die gültige Folge ab der gegriffenen Karte (Hausregel),
                    // ansonsten nur die oberste Karte.
                    // Issue #25: !game.isBlocked() entfällt – !game.isGameOver()
                    // schließt die Blockade mit ein: checkWinner() pflegt isDraw
                    // nach jedem Zug, eine frische Blockade ohne Spielende kann
                    // im laufenden Spiel nicht bestehen.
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
                            val rect = cardRect(pile, index)
                            grabOffset.set(x - rect.left, y - rect.top)
                            dragPos.set(rect.left, rect.top)
                            dragFrom = pile
                            dragCount = count
                            dragW = cardW
                            dragH = cardH
                        }
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN ->
                // Zwei-Finger-Tap ohne laufenden Drag: Rückgängig-Geste einleiten.
                // Ein laufender Karten-Drag mit versehentlichem Zweittipp löst kein Undo aus.
                if (event.pointerCount == 2 && dragFrom == null && !moved) {
                    twoFingerTapTime = SystemClock.elapsedRealtime()
                }
            MotionEvent.ACTION_MOVE -> {
                if (!moved &&
                    (abs(x - touchStart.x) > touchSlop || abs(y - touchStart.y) > touchSlop)
                ) moved = true
                if (dragFrom != null) {
                    // Zielposition für glatte Animation aktualisieren
                    targetDragPos.set(x - grabOffset.x, y - grabOffset.y)
                    lastTouchPos.set(x, y)
                    lastTouchTime = SystemClock.elapsedRealtime()
                    
                    // Starte oder aktualisiere die Drag-Animation
                    startOrUpdateDragAnimation()
                }
            }
            MotionEvent.ACTION_UP -> {
                val from = dragFrom
                // Zwei-Finger-Tap, wenn beide Finger schnell wieder losgelassen wurden
                val twoFingerTap = twoFingerTapTime > 0 &&
                    SystemClock.elapsedRealtime() - twoFingerTapTime < TWO_FINGER_TAP_MS
                twoFingerTapTime = 0L
                when {
                    // End-Screen (Issue #4): nur seine beiden Buttons reagieren.
                    // Issue #25: isGameOver() deckt das Blockade-Ende (isDraw)
                    // mit ab – checkWinner() pflegt isDraw nach jedem Zug.
                    game.isGameOver() -> handleEndScreenTap(x, y)
                    // Zwei-Finger-Tap: letzten Zug zurücknehmen (Rückgängig-Geste)
                    twoFingerTap && undoAvailable() -> performUndo()
                    // Tap auf den Zurück-Pfeil: zum Startmenü
                    downOnBack && backRect.contains(x, y) -> onBackClick?.invoke()
                    // Tap auf das Settings-Zahnrad: Hausregeln öffnen
                    downOnSettings && settingsRect.contains(x, y) -> onSettingsClick?.invoke()
                    // Tap auf den Debug-KI-Zurück-Button: KI pausieren, Schritt rückgängig
                    downOnKiUndo && kiUndoBtn.contains(x, y) &&
                        kiUndoBtn.contains(touchStart.x, touchStart.y) -> performKiUndo()
                    // Detail-Overlay offen: beliebiger Tap schließt es
                    inspectPile != null -> inspectPile = null
                    // Klopfen („Stopp!“-Ruf) in der unteren Interaktionszeile:
                    // die Claim-Logik (caller = Nicht-Säumiger, claimStopp,
                    // Stopp-Dialog, Sync) liegt in MainActivity (Issue #29b/#23)
                    from == null && isStoppClaimable() && stoppClaimAllowed() &&
                        knockRect.contains(x, y) && knockRect.contains(touchStart.x, touchStart.y)
                    -> onKnockClick?.invoke()
                    from != null -> {
                        // Tap ohne Drag-Bewegung auf einer Reihe: Detailansicht öffnen
                        if (!moved && from.type == PileType.TABLEAU && from.cards.size >= 2) {
                            inspectPile = from
                        } else {
                            // Ziel = erster Stapel, über dem mind. DROP_OVERLAP_FRACTION
                            // der gezogenen Karte liegt und der den Zug annimmt
                            val start = from.cards.size - dragCount
                            val target = findDropTarget(from)
                            if (target != null) {
                                // Starte glatte Animation zum Ziel
                                startDropAnimation(from, target, dragCount)
                            } else if (dragCount == 1) {
                                // Ungültiger Zug: Karte springt animiert zurück
                                val hint = game.allPiles.firstOrNull { p ->
                                    p !== from && dropOverlap(pileRect(p)) >= DROP_OVERLAP_FRACTION
                                }
                                startSnapBack(from, hint)
                            } else {
                                // Ungültige Kartenfolge: zurücksetzen
                                dragFrom = null
                                dragCount = 1
                            }
                        }
                    }
                    // Während des KI-Zugs sind keine Eingaben möglich
                    else -> if (!isAiTurn()) {
                        val hand = game.hands[game.currentPlayer]
                        val rect = topRect(hand)
                        if (rect.contains(x, y) && rect.contains(touchStart.x, touchStart.y)) {
                            val before = game.currentPlayer to
                                (hand.cards.size to hand.top?.faceUp)
                            game.tapHand(hand)
                            val after = game.currentPlayer to
                                (hand.cards.size to hand.top?.faceUp)
                            if (before != after) onLocalAction?.invoke()
                        } else if (!moved) {
                            // Tap auf eine lange Reihe (auch abseits der obersten Karte)
                            val tapped = game.tableau.firstOrNull {
                                it.cards.size >= 2 &&
                                    pileRect(it).contains(x, y) &&
                                    pileRect(it).contains(touchStart.x, touchStart.y)
                            }
                            if (tapped != null) inspectPile = tapped
                        }
                    }
                }
                // Drop-Animation (Issue #16): dragFrom erst in cleanupDropAnimation()
                // nullen, sonst verschwindet der Geist der gezogenen Karte während
                // der 150-ms-Animation und springt visuell auf den Ursprungsstapel.
                if (dropAnimator == null) {
                    dragFrom = null
                    dragCount = 1
                }
                downOnBack = false
                downOnSettings = false
                // Übergang an die KI, wenn der Mensch seinen Zug beendet hat
                scheduleAiIfTurn()
            }
            MotionEvent.ACTION_CANCEL -> {
                dragFrom = null
                dragCount = 1
                downOnBack = false
                downOnSettings = false
                twoFingerTapTime = 0L
                cancelSnapBack()
                cancelDropAnimation()
                cancelDragAnimation()
            }
        }
        invalidate()
        return true
    }

    /** Lässt die oberste Karte von [from] animiert zu ihrer Ursprungsposition zurückspringen. */
    private fun startSnapBack(from: Pile, hint: Pile?) {
        cancelDragAnimation()
        val card = from.top ?: return
        snapPile = from
        snapCard = card
        snapHint = hint
        snapCardW = dragW
        val startX = dragPos.x
        val startY = dragPos.y
        snapPos.set(startX, startY)
        // Zurück zum Ursprungs-Slot springen
        val target = topRect(from)
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                snapPos.set(
                    startX + (target.left - startX) * t,
                    startY + (target.top - startY) * t
                )
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    snapPile = null
                    snapCard = null
                    snapHint = null
                    invalidate()
                }
            })
            start()
        }
    }

    /**
     * Startet oder aktualisiert die Drag-Animation für glatteres Ziehen.
     * Verwendet eine kurze Animation (100ms), um die Karte glatt zur neuen Fingerposition zu bewegen.
     */
    private fun startOrUpdateDragAnimation() {
        // Wenn bereits eine Animation läuft, aktualisiere nur die Zielposition
        dragAnimator?.cancel()
        
        val startX = dragPos.x
        val startY = dragPos.y
        val targetX = targetDragPos.x
        val targetY = targetDragPos.y
        
        // Wenn der Abstand sehr klein ist, direkt setzen (Optimierung)
        val dx = targetX - startX
        val dy = targetY - startY
        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
        
        if (distance < 5f) {
            dragPos.set(targetDragPos)
            invalidate()
            return
        }
        
        dragAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 100
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                dragPos.set(
                    startX + (targetX - startX) * t,
                    startY + (targetY - startY) * t
                )
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    dragAnimator = null
                }
            })
            start()
        }
    }

    /** Bricht eine laufende Drag-Animation ab. */
    private fun cancelDragAnimation() {
        dragAnimator?.cancel()
        dragAnimator = null
    }

    /** Bricht eine laufende Rückkehr-Animation sofort ab. */
    private fun cancelSnapBack() {
        snapAnimator?.cancel()
        snapAnimator = null
        snapPile = null
        snapCard = null
        snapHint = null
    }

    /**
     * Startet eine glatte Animation für das Ablegen der gezogene(n) Karte(n) auf das Ziel.
     * Die Karte(n) bewegen sich animiert von der aktuellen dragPos zum Ziel-Stapel.
     */
    private fun startDropAnimation(from: Pile, target: Pile, startCount: Int) {
        cancelDropAnimation()
        
        dropFromPile = from
        dropTargetPile = target
        dropTargetRect = topRect(target)
        dropStartCount = startCount
        dropStartW = dragW
        dropStartH = dragH

        val startX = dragPos.x
        val startY = dragPos.y
        val targetX = dropTargetRect!!.left
        val targetY = dropTargetRect!!.top

        dropAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 150
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                dragPos.set(
                    startX + (targetX - startX) * t,
                    startY + (targetY - startY) * t
                )
                // Vergrößert gegriffene Karte schrumpft beim Ablegen auf Normalgröße
                dragW = dropStartW + (cardW - dropStartW) * t
                dragH = dropStartH + (cardH - dropStartH) * t
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    completeDropAnimation()
                }
                
                override fun onAnimationCancel(animation: Animator) {
                    cleanupDropAnimation()
                }
            })
            start()
        }
    }

    /** Wird aufgerufen, wenn die Drop-Animation erfolgreich abgeschlossen wurde. */
    private fun completeDropAnimation() {
        val from = dropFromPile ?: return
        val target = dropTargetPile ?: return
        val start = from.cards.size - dropStartCount
        
        // Führe den eigentlichen Spielzug aus
        val done = if (dropStartCount > 1) game.moveSequence(from, start, target)
        else game.move(from, target)
        
        if (done) onLocalAction?.invoke()
        
        cleanupDropAnimation()
    }

    /** Räumt die Drop-Animation auf. */
    private fun cleanupDropAnimation() {
        dropAnimator = null
        dropFromPile = null
        dropTargetPile = null
        dropTargetRect = null
        dropStartCount = 0
        cancelDragAnimation()
        dragFrom = null
        dragCount = 1
    }

    /** Bricht eine laufende Drop-Animation ab. */
    private fun cancelDropAnimation() {
        dropAnimator?.cancel()
        cleanupDropAnimation()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Startzeitpunkt für den HUD-Timer (wie ExtraBaseGameView)
        if (timerStartMs == 0L) timerStartMs = SystemClock.elapsedRealtime()
    }

    override fun onDetachedFromWindow() {
        cancelSnapBack()
        cancelDropAnimation()
        cancelDragAnimation()
        removeCallbacks(aiRunnable)
        super.onDetachedFromWindow()
    }
}
