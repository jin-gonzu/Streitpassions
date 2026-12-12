package com.example.streitpatience

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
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
    private val stoppRect = RectF()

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

    /** Gegenübersitzen: obere Spielhälfte wird um 180° gedreht gezeichnet. */
    private var faceToFace = false
    private val flipBtn = RectF()
    private var downOnButton = false

    /** Einstellungen-Button (Hausregeln) in der oberen rechten Ecke. */
    private val settingsBtn = RectF()
    private var downOnSettings = false

    /** Rückgängig-Button in der unteren rechten Ecke. */
    private val undoBtn = RectF()
    private var downOnUndo = false

    /** Debug-only: Button, um einen KI-Schritt rückgängig zu machen (links neben dem Undo-Button). */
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
    }

    /** Feuert nach jeder lokalen Aktion, die den Spielzustand geändert hat. */
    var onLocalAction: (() -> Unit)? = null

    /** Feuert nach erfolgreichem "Stopp!"-Ruf (Tap oder KI) mit den Fehler-Details für den Dialog. */
    var onStoppClaimed: ((StoppInfo) -> Unit)? = null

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
            // Sicherheitsnetz: Zug der KI notfalls erzwingen (ablegen oder abgeben)
            val hand = game.hands[1]
            hand.top?.faceUp = true
            if (!game.move(hand, game.wastes[1])) game.tapHand(hand)
        }
        invalidate()
        scheduleAiIfTurn()
        if (BuildConfig.DEBUG) GameLog.add("aiStep: fertig, scheduleAiIfTurn aufgerufen")
        // Damit auch alternative Layouts (Zones, Extra) den Zug sehen:
        // onLocalAction löst in MainActivity die Invalidierung aller aktiven Layout-Views aus
        onLocalAction?.invoke()
    }

    /** "Stopp!" ruft im Multiplayer nur der lokale Spieler, wenn er am Zug ist. */
    private fun stoppClaimAllowed(): Boolean = inputAllowed()

    private fun mirrorLayout(): Boolean = localPlayer == 1

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Layout neu berechnen; ein laufender Drag hat nach dem
        // Größen-/Orientierungswechsel keine gültigen Positionen mehr.
        dragFrom = null
        dragCount = 1
        positions.clear()
        relayout(w, h)
        // "Stopp!"-Button für den Gegner, unten links neben der Statuszeile
        stoppRect.set(cardW * 0.2f, h - cardW * 1.25f, cardW * 2.4f, h - cardW * 0.35f)

        // Umschalt-Button "Gegenübersitzen" in der oberen linken Ecke;
        // links daneben liegt nichts (Reserve-Stapel erst bei Spalte 0,6)
        val flipMargin = cardW * 0.1f
        flipBtn.set(flipMargin, flipMargin, flipMargin + cardW, flipMargin + cardW)
        // Einstellungen-Button (Hausregeln) in der oberen rechten Ecke
        settingsBtn.set(
            w - flipMargin - cardW * 2.4f, flipMargin,
            w - flipMargin, flipMargin + cardW * 0.7f
        )
        // Rückgängig-Button in der unteren rechten Ecke (Spiegel des Stopp-Buttons)
        undoBtn.set(w - cardW * 2.4f, h - cardW * 1.25f, w - cardW * 0.2f, h - cardW * 0.35f)
        // Debug: KI-Zurück-Button links neben dem Rückgängig-Button
        kiUndoBtn.set(w - cardW * 4.8f, h - cardW * 1.25f, w - cardW * 2.6f, h - cardW * 0.35f)
    }

    /** Unterkante des Einstellungs-Buttons oben rechts; MainActivity platziert seinen Menü-Button darunter. */
    fun settingsButtonBottom(): Float = settingsBtn.bottom

    /** Berechnet alle Stapelpositionen über BoardLayout (ggf. an der Mittelachse gespiegelt). */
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
    }

    /**
     * Wahr, wenn ein Stapel an dieser Position zur Schwarz-Seite gehört:
     * obere Hälfte des Hochformats.
     */
    private fun isTopHalf(pos: PointF): Boolean =
        pos.y + cardH / 2f < height / 2f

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

        // Zone des Spielers am Zug dezent hervorheben
        if (!game.isGameOver()) {
            boardLayout?.let { layout ->
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(28, 255, 255, 255)
                canvas.drawRoundRect(layout.zoneRect(game.currentPlayer), 12f, 12f, paint)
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
            // Gegenübersitzen: obere Spielhälfte um 180° gedreht zeichnen
            val flip = faceToFace && isTopHalf(pos)
            if (pile.type == PileType.TABLEAU) {
                val s = step(pile, pile.cards.size)
                for (i in 0 until count) {
                    // alignRight invertieren: der sichtbare Kartenrand bleibt lesbar
                    drawCard(canvas, pile.cards[i], pos.x + i * s, pos.y,
                        alignRight = (s < 0) != flip, upsideDown = flip)
                }
            } else {
                drawCard(canvas, pile.cards[count - 1], pos.x, pos.y, upsideDown = flip)
                if (pile.type == PileType.HAND || pile.type == PileType.RESERVE) {
                    if (flip) {
                        canvas.save()
                        canvas.rotate(180f, pos.x + cardW / 2f, pos.y + cardH / 2f)
                    }
                    drawText(canvas, "${pile.cards.size}", pos.x + cardW / 2,
                        pos.y + cardH * 0.95f, cardW * 0.28f, Color.GRAY)
                    if (flip) canvas.restore()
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
            val flip = faceToFace && isTopHalf(positions.getValue(from))
            val n = from.cards.size
            for (k in 0 until dragCount) {
                drawCardAt(canvas, from.cards[n - dragCount + k],
                    dragPos.x, dragPos.y + k * dragH * 0.3f, dragW, upsideDown = flip)
            }
        }

        // Zurückspringende Karte mit rotem Rahmen als Hinweis auf den ungültigen Zug
        if (dragFrom == null) {
            snapCard?.let { card ->
                val snapFlip = faceToFace && snapPile != null &&
                    isTopHalf(positions.getValue(snapPile!!))
                drawCardAt(canvas, card, snapPos.x, snapPos.y, snapCardW,
                    invalid = true, upsideDown = snapFlip)
            }
        }
        if (isStoppClaimable() && stoppClaimAllowed()) drawStoppButton(canvas)

        val status = when {
            game.winner != null -> context.getString(R.string.end_wins, name(game.winner!!))
            game.stoppHint -> "Stopp! ${name(game.currentPlayer)} muss den Pflichtzug ausführen"
            game.isBlocked() -> context.getString(R.string.end_draw)
            else -> "${name(game.currentPlayer)} ist am Zug"
        }
        drawText(canvas, status, width / 2f, height - cardW * 0.3f, cardW * 0.4f, Color.WHITE)

        // Statuszeile zusätzlich gespiegelt am oberen Rand, damit der Spieler
        // gegenüber sie aufrecht liest
        if (faceToFace) {
            canvas.save()
            canvas.rotate(180f, width / 2f, height / 2f)
            drawText(canvas, status, width / 2f, height - cardW * 0.3f, cardW * 0.4f, Color.WHITE)
            canvas.restore()
        }

        drawFlipButton(canvas)
        drawSettingsButton(canvas)
        drawUndoButton(canvas)
        if (BuildConfig.DEBUG && game.vsAi) drawKiUndoButton(canvas)
        drawInspectOverlay(canvas)
        drawEndScreen(canvas)
    }

    /**
     * End-Screen-Overlay (Issue #4): Ergebnis, Statistik (Züge, Dauer,
     * Punktestand) und die Buttons "Neues Spiel" / "Zum Menü" über dem Brett.
     */
    private fun drawEndScreen(canvas: Canvas) {
        if (!game.isGameOver() && !game.isBlocked()) return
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

    /** Rückgängig-Button (letzten Zug zurücknehmen) in der unteren rechten Ecke. */
    private fun drawUndoButton(canvas: Canvas) {
        val enabled = undoAvailable()
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(if (enabled) 60 else 25, 0, 0, 0)
        canvas.drawRoundRect(undoBtn, 10f, 10f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = if (enabled) Color.argb(200, 255, 255, 255)
        else Color.argb(80, 255, 255, 255)
        canvas.drawRoundRect(undoBtn, 10f, 10f, paint)
        drawText(canvas, context.getString(R.string.undo_label), undoBtn.centerX(),
            undoBtn.centerY() + cardW * 0.11f, cardW * 0.26f,
            if (enabled) Color.WHITE else Color.argb(100, 255, 255, 255))
    }

    /** Umschalt-Button "Gegenübersitzen" in der oberen linken Ecke. */
    private fun drawFlipButton(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = if (faceToFace) Color.argb(80, 255, 255, 255) else Color.argb(40, 0, 0, 0)
        canvas.drawRoundRect(flipBtn, 10f, 10f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(160, 255, 255, 255)
        canvas.drawRoundRect(flipBtn, 10f, 10f, paint)
        // Aktiviert: gedreht zeichnen, damit der Spieler oben ihn lesen und zurückstellen kann
        if (faceToFace) {
            canvas.save()
            canvas.rotate(180f, flipBtn.centerX(), flipBtn.centerY())
        }
        drawText(canvas, "180°", flipBtn.centerX(), flipBtn.centerY() + cardW * 0.11f,
            cardW * 0.32f, Color.WHITE)
        if (faceToFace) canvas.restore()
    }

    /** Einstellungen-Button (Hausregeln) in der oberen rechten Ecke. */
    private fun drawSettingsButton(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(40, 0, 0, 0)
        canvas.drawRoundRect(settingsBtn, 10f, 10f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(160, 255, 255, 255)
        canvas.drawRoundRect(settingsBtn, 10f, 10f, paint)
        drawText(canvas, context.getString(R.string.settings_open), settingsBtn.centerX(),
            settingsBtn.centerY() + cardW * 0.11f, cardW * 0.26f, Color.WHITE)
    }

    /** Öffnet die Einstellungen (Hausregeln). */
    private fun openSettings() {
        context.startActivity(
            Intent(context, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Der Gegner darf "Stopp!" rufen, sobald ein Pflichtzug übersehen wurde (auch mitten im Zug des Säumigen). */
    private fun isStoppClaimable(): Boolean =
        game.winner == null && game.stoppClaimableFor != null &&
            !(game.vsAi && game.stoppClaimableFor == 0) // gegen den Menschen klopft die KI selbst (kickAi)

    private fun drawStoppButton(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(165, 32, 40)
        canvas.drawRoundRect(stoppRect, 12f, 12f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = Color.WHITE
        canvas.drawRoundRect(stoppRect, 12f, 12f, paint)
        drawText(canvas, "STOPP!", stoppRect.centerX(),
            stoppRect.centerY() + cardW * 0.13f, cardW * 0.34f, Color.WHITE)
    }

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

        // Gegenübersitzen: Karten des Oberen aufrecht für ihn zeigen
        val flip = faceToFace && isTopHalf(positions.getValue(pile))

        cards.forEachIndexed { i, card ->
            val col = i % cols
            val row = i / cols
            drawCardAt(canvas, card, left + col * (w + gap), top + row * (h + gap), w,
                upsideDown = flip)
        }

        val hintX = width / 2f
        val hintY = top + totalH + h * 0.25f
        if (flip) {
            canvas.save()
            canvas.rotate(180f, hintX, hintY)
        }
        drawText(canvas, "${cards.size} Karten - Tippen zum Schließen",
            hintX, hintY, cardW * 0.35f, Color.WHITE)
        if (flip) canvas.restore()
    }

    /** Setzt die im Startmenü eingegebenen Spielernamen. */
    fun setPlayerNames(nameRed: String, nameBlack: String) {
        playerNames[0] = nameRed
        playerNames[1] = nameBlack
        invalidate()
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
        invalid: Boolean = false,
        upsideDown: Boolean = false
    ) = drawCardAt(canvas, card, x, y, cardW, alignRight, invalid, upsideDown)

    /** Zeichnet eine Karte mit expliziter Breite (z. B. vergrößert im Detail-Overlay). */
    private fun drawCardAt(
        canvas: Canvas,
        card: Card,
        x: Float,
        y: Float,
        w: Float,
        alignRight: Boolean = false,
        invalid: Boolean = false,
        upsideDown: Boolean = false
    ) {
        if (upsideDown) {
            canvas.save()
            canvas.rotate(180f, x + w / 2f, y + w * 1.45f / 2f)
            drawCardContents(canvas, card, x, y, w, alignRight, invalid)
            canvas.restore()
        } else {
            drawCardContents(canvas, card, x, y, w, alignRight, invalid)
        }
    }

    /** Cache für geladene Bitmaps */
    private val bitmapCache = mutableMapOf<String, Bitmap>()

    /**
     * Statische Zuordnung der Karten-Ressourcen-Namen zu Drawable-IDs – statt
     * resources.getIdentifier (Reflection, Lint DiscouragedApi, Issue #16).
     * Die Schlüssel entsprechen resourceKey in getCardBitmap().
     */
    private val cardDrawableIds: Map<String, Int> = mapOf(
        "back_black" to R.drawable.back_black,
        "back_red" to R.drawable.back_red,
        "card_1_hearts" to R.drawable.card_1_hearts,
        "card_1_diamonds" to R.drawable.card_1_diamonds,
        "card_1_clubs" to R.drawable.card_1_clubs,
        "card_1_spades" to R.drawable.card_1_spades,
        "card_2_hearts" to R.drawable.card_2_hearts,
        "card_2_diamonds" to R.drawable.card_2_diamonds,
        "card_2_clubs" to R.drawable.card_2_clubs,
        "card_2_spades" to R.drawable.card_2_spades,
        "card_3_hearts" to R.drawable.card_3_hearts,
        "card_3_diamonds" to R.drawable.card_3_diamonds,
        "card_3_clubs" to R.drawable.card_3_clubs,
        "card_3_spades" to R.drawable.card_3_spades,
        "card_4_hearts" to R.drawable.card_4_hearts,
        "card_4_diamonds" to R.drawable.card_4_diamonds,
        "card_4_clubs" to R.drawable.card_4_clubs,
        "card_4_spades" to R.drawable.card_4_spades,
        "card_5_hearts" to R.drawable.card_5_hearts,
        "card_5_diamonds" to R.drawable.card_5_diamonds,
        "card_5_clubs" to R.drawable.card_5_clubs,
        "card_5_spades" to R.drawable.card_5_spades,
        "card_6_hearts" to R.drawable.card_6_hearts,
        "card_6_diamonds" to R.drawable.card_6_diamonds,
        "card_6_clubs" to R.drawable.card_6_clubs,
        "card_6_spades" to R.drawable.card_6_spades,
        "card_7_hearts" to R.drawable.card_7_hearts,
        "card_7_diamonds" to R.drawable.card_7_diamonds,
        "card_7_clubs" to R.drawable.card_7_clubs,
        "card_7_spades" to R.drawable.card_7_spades,
        "card_8_hearts" to R.drawable.card_8_hearts,
        "card_8_diamonds" to R.drawable.card_8_diamonds,
        "card_8_clubs" to R.drawable.card_8_clubs,
        "card_8_spades" to R.drawable.card_8_spades,
        "card_9_hearts" to R.drawable.card_9_hearts,
        "card_9_diamonds" to R.drawable.card_9_diamonds,
        "card_9_clubs" to R.drawable.card_9_clubs,
        "card_9_spades" to R.drawable.card_9_spades,
        "card_10_hearts" to R.drawable.card_10_hearts,
        "card_10_diamonds" to R.drawable.card_10_diamonds,
        "card_10_clubs" to R.drawable.card_10_clubs,
        "card_10_spades" to R.drawable.card_10_spades,
        "card_11_hearts" to R.drawable.card_11_hearts,
        "card_11_diamonds" to R.drawable.card_11_diamonds,
        "card_11_clubs" to R.drawable.card_11_clubs,
        "card_11_spades" to R.drawable.card_11_spades,
        "card_12_hearts" to R.drawable.card_12_hearts,
        "card_12_diamonds" to R.drawable.card_12_diamonds,
        "card_12_clubs" to R.drawable.card_12_clubs,
        "card_12_spades" to R.drawable.card_12_spades,
        "card_13_hearts" to R.drawable.card_13_hearts,
        "card_13_diamonds" to R.drawable.card_13_diamonds,
        "card_13_clubs" to R.drawable.card_13_clubs,
        "card_13_spades" to R.drawable.card_13_spades
    )

    private fun getCardBitmap(card: Card, w: Float, h: Float): Bitmap {
        val resourceKey = if (card.faceUp) "card_${card.rank}_${suitToSymbol(card.suit)}" else "back_${if (card.owner == 0) "red" else "black"}"
        // Cache-Key um Zielgroesse ergaenzen, damit Overlay- und Board-Groesse getrennt gecacht werden
        val key = "${resourceKey}_${w.toInt()}"

        if (bitmapCache[key] != null) return bitmapCache[key]!!

        val resourceId = cardDrawableIds[resourceKey] ?: 0
        if (resourceId == 0) {
            // Fallback: leere Bitmap – einmalig pro Key cachen statt bei jedem Aufruf neu zu allokieren
            return Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
                .also { bitmapCache[key] = it }
        }
        
        val options = BitmapFactory.Options().apply {
            inMutable = true
            inScaled = true
        }
        val sourceBitmap = BitmapFactory.decodeResource(resources, resourceId, options)
        if (sourceBitmap == null) {
            // Fallback: leere Bitmap – einmalig pro Key cachen statt bei jedem Aufruf neu zu allokieren
            return Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
                .also { bitmapCache[key] = it }
        }
        
        // Skalieren auf die gewünschte Größe
        val scaledBitmap = Bitmap.createScaledBitmap(sourceBitmap, w.toInt(), h.toInt(), true)
        bitmapCache[key] = scaledBitmap
        return scaledBitmap
    }

    private fun suitToSymbol(suit: Suit): String = when (suit) {
        Suit.HERZ -> "hearts"
        Suit.KARO -> "diamonds"
        Suit.KREUZ -> "clubs"
        Suit.PIK -> "spades"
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
        val bitmap = getCardBitmap(card, w, h)
        
        if (bitmap.width > 0 && bitmap.height > 0) {
            canvas.drawBitmap(bitmap, x, y, paint)
        } else {
            // Fallback: alte Zeichnmethode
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

            if (invalid) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 6f
                paint.color = Color.rgb(220, 30, 30)
                canvas.drawRoundRect(rect, 10f, 10f, paint)
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(60, 220, 30, 30)
                canvas.drawRoundRect(rect, 10f, 10f, paint)
            }

            if (!card.faceUp) return
            val color = if (card.suit.isRed) Color.rgb(200, 20, 30) else Color.BLACK
            val cx = if (alignRight) x + w * 0.72f else x + w * 0.28f
            drawText(canvas, card.rankText, cx, y + h * 0.28f, w * 0.4f, color)
            drawText(canvas, card.suit.symbol, cx, y + h * 0.58f, w * 0.42f, color)
        }
        
        if (invalid) {
            // Roter Rahmen für ungültige Züge
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f
            paint.color = Color.rgb(220, 30, 30)
            canvas.drawRect(RectF(x, y, x + w, y + h), paint)
        }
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
                // Umschalt-Button "Gegenübersitzen". Die Rotation beim Zeichnen erfolgt
                // pro Karte um deren Mittelpunkt, sodass alle Trefferrechtecke
                // (topRect/pileRect) erhalten bleiben und die Touch-Koordinaten
                // unverändert direkt gegen die Rechtecke geprüft werden können.
                downOnSettings = inspectPile == null && settingsBtn.contains(x, y)
                downOnButton = !downOnSettings && inspectPile == null && flipBtn.contains(x, y)
                downOnUndo = !downOnSettings && !downOnButton &&
                    inspectPile == null && undoBtn.contains(x, y)
                downOnKiUndo = BuildConfig.DEBUG && game.vsAi && !downOnSettings &&
                    !downOnButton && !downOnUndo &&
                    inspectPile == null && kiUndoBtn.contains(x, y)
                twoFingerTapTime = 0L
                if (downOnSettings) {
                    // Aktion folgt bei ACTION_UP
                } else if (downOnButton) {
                    faceToFace = !faceToFace
                } else if (downOnUndo) {
                    // Aktion folgt bei ACTION_UP
                } else {
                    // Kartenfolge: im Tableau lässt sich jede Karte greifen; gezogen
                    // wird die gültige Folge ab der gegriffenen Karte (Hausregel),
                    // ansonsten nur die oberste Karte.
                    val pile = game.allPiles
                        .takeIf { inspectPile == null && !game.isBlocked() && !game.isGameOver() && inputAllowed() }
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
                    // End-Screen (Issue #4): nur seine beiden Buttons reagieren
                    game.isGameOver() || game.isBlocked() -> handleEndScreenTap(x, y)
                    // Zwei-Finger-Tap: letzten Zug zurücknehmen (Rückgängig-Geste)
                    twoFingerTap && undoAvailable() -> performUndo()
                    // Tap auf den Einstellungen-Button: Hausregeln öffnen
                    downOnSettings -> openSettings()
                    // Tap auf den Umschalt-Button: nur Modus wechseln, kein Spielzug
                    downOnButton -> {}
                    // Tap auf den Debug-KI-Zurück-Button: KI pausieren, Schritt rückgängig
                    downOnKiUndo && kiUndoBtn.contains(x, y) &&
                        kiUndoBtn.contains(touchStart.x, touchStart.y) -> performKiUndo()
                    // Tap auf den Rückgängig-Button: letzten Zug zurücknehmen
                    downOnUndo && undoBtn.contains(x, y) &&
                        undoBtn.contains(touchStart.x, touchStart.y) -> performUndo()
                    // Detail-Overlay offen: beliebiger Tap schließt es
                    inspectPile != null -> inspectPile = null
                    from == null && isStoppClaimable() && stoppClaimAllowed() &&
                        stoppRect.contains(x, y) && stoppRect.contains(touchStart.x, touchStart.y)
                    -> {
                        val offender = game.stoppClaimableFor
                        if (offender != null && game.claimStopp(1 - offender)) {
                            game.lastStopp?.let { onStoppClaimed?.invoke(it) }
                            onLocalAction?.invoke()
                        }
                    }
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
                downOnButton = false
                downOnSettings = false
                downOnUndo = false
                // Übergang an die KI, wenn der Mensch seinen Zug beendet hat
                scheduleAiIfTurn()
            }
            MotionEvent.ACTION_CANCEL -> {
                dragFrom = null
                dragCount = 1
                downOnButton = false
                downOnSettings = false
                downOnUndo = false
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

    override fun onDetachedFromWindow() {
        cancelSnapBack()
        cancelDropAnimation()
        cancelDragAnimation()
        removeCallbacks(aiRunnable)
        super.onDetachedFromWindow()
    }
}
