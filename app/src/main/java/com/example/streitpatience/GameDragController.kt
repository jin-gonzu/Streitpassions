package com.example.streitpatience

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.PointF
import android.graphics.RectF
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

/**
 * Touch-/Drag- und Animations-Handling des klassischen GameView
 * (aus GameView.kt ausgelagert): verwaltet den Zustand des Karten-Ziehens
 * (eine Karte oder eine Kartenfolge, Hausregel), die Ziel-Suche beim
 * Loslassen sowie die Drag-, Drop- und Snap-Animationen. (Die frühere
 * Zwei-Finger-Tap-Geste für Undo ist mit Issue #80 entfallen – Undo läuft
 * nur noch über den Button in der Aktionsleiste, siehe GameView.)
 *
 * Das GameView behält die Touch-Verarbeitung (onTouchEvent) und delegiert
 * die Drag-/Animationszustände an diesen Helper; Zeichen-Code liegt im
 * GameViewRenderer.
 */
internal class GameDragController(private val view: GameView) {

    /** Stapel, von dem aktuell gezogen wird (null = kein Drag). */
    var dragFrom: Pile? = null
        internal set

    /**
     * Kartenfolgen verschieben (Hausregel): Anzahl der Karten, die beim
     * laufenden Drag gemeinsam gezogen werden (1 = einzelne Karte).
     */
    var dragCount = 1
        internal set

    /** Aktuelle Position der gezogenen Karte (folgt direkt dem Finger). */
    val dragPos = PointF()

    /** Größe der gezogenen Karte(n): normal oder vergrößert (Griff auf der Handkarte). */
    var dragW = 0f
        internal set
    var dragH = 0f
        internal set

    /** Abstand Finger-Karte beim Greifen. */
    private val grabOffset = PointF()

    /** Position des anfänglichen Touch-Downs (auch für Tap-Erkennung). */
    val touchStart = PointF()
    /** True, sobald der Finger den Touch-Slop überschritten hat (Drag vs. Tap). */
    var moved = false
        internal set

    val touchSlop by lazy { ViewConfiguration.get(view.context).scaledTouchSlop.toFloat() }

    /** Animation für das Ablegen von Karten auf ein Ziel. */
    private var dropAnimator: ValueAnimator? = null
    private var dropTargetPile: Pile? = null
    private var dropTargetRect: RectF? = null
    private var dropFromPile: Pile? = null
    private var dropStartCount = 0

    /** Animation, mit der eine ungültig abgelegte Karte zurückspringt. */
    private var snapAnimator: ValueAnimator? = null
    /** Stapel der zurück springenden Karte. */
    var snapPile: Pile? = null
        private set
    var snapCard: Card? = null
        private set
    /** Ungültiges Ziel (roter Rahmen-Hinweis) während des Zurückspringens. */
    var snapHint: Pile? = null
        private set
    val snapPos = PointF()
    /** Zeichenbreite der zurück springenden Karte (Issue #1). */
    var snapCardW = 0f
        private set

    /** True, solange eine Drop-Animation läuft (dragFrom wird erst danach freigegeben). */
    val dropAnimationRunning: Boolean get() = dropAnimator != null

    // ========== Touch-Zustand ==========

    /** Bereitet einen neuen Touch vor (ACTION_DOWN): Snap zurücksetzen, Startposition merken. */
    fun beginTouch(x: Float, y: Float) {
        cancelSnapBack()
        touchStart.set(x, y)
        moved = false
    }

    // ========== Drag ==========

    /** Setzt einen laufenden Drag zurück (ohne laufende Animationen abzubrechen). */
    fun resetDrag() {
        dragFrom = null
        dragCount = 1
    }

    /** Greift [count] Karten ab Karte [rect] des Stapels [from] an der Fingerposition (x, y). */
    fun beginDrag(from: Pile, count: Int, rect: RectF, x: Float, y: Float) {
        grabOffset.set(x - rect.left, y - rect.top)
        dragPos.set(rect.left, rect.top)
        dragFrom = from
        dragCount = count
        // Gezogene Karte ~6 % größer zeichnen (Styling-Paket Punkt 9)
        dragW = view.cardW * DRAG_SCALE
        dragH = view.cardH * DRAG_SCALE
    }

    /** Zieht die gegriffene Karte(n) direkt zur neuen Fingerposition (ACTION_MOVE). */
    fun onMove(x: Float, y: Float) {
        if (!moved &&
            (abs(x - touchStart.x) > touchSlop || abs(y - touchStart.y) > touchSlop)
        ) moved = true
        if (dragFrom != null) {
            // Issue #37: Die Karte folgt dem Finger direkt. Ein nachlaufender
            // Animator, der bei jedem MOVE-Event abgebrochen und neu gestartet
            // wurde, ließ die Karte spürbar hinter der Fingerbewegung zurückhängen.
            dragPos.set(x - grabOffset.x, y - grabOffset.y)
            view.invalidate()
        }
    }

    /** Rechteck der gerade gezogenen (untersten) Karte. */
    fun dragRect(): RectF =
        RectF(dragPos.x, dragPos.y, dragPos.x + dragW, dragPos.y + dragH)

    /** Anteil (0..1) der gezogenen Karte, der das Gebiet [area] überlappt. */
    fun dropOverlap(area: RectF): Float {
        val dr = dragRect()
        val ix = minOf(area.right, dr.right) - maxOf(area.left, dr.left)
        val iy = minOf(area.bottom, dr.bottom) - maxOf(area.top, dr.top)
        if (ix <= 0f || iy <= 0f) return 0f
        return (ix * iy) / (dr.width() * dr.height())
    }

    /**
     * Sucht den Ziel-Stapel exakt wie beim Drop in ACTION_UP: unter allen
     * Stapeln (außer dem Ursprung), über deren belegtem Gebiet mindestens
     * [DROP_OVERLAP_FRACTION] der gezogenen Karte liegt UND die den Zug
     * annehmen (canMove / canMoveSequence), gewinnt der Stapel mit der
     * GRÖSSTEN Überlappung – nicht mehr der erste in allPiles-Reihenfolge.
     * Bei Gleichstand behält die allPiles-Reihenfolge als deterministische
     * Tie-Break-Regel den bisherigen Kandidaten bei (maxByOrNull nimmt den
     * ersten Treffer). Als Gebiet gilt alles, was aktuell auf dem Stapel
     * liegt: bei Tableau-Reihen die komplette Fächerung (pileRect),
     * sonst die oberste Karte (topRect).
     */
    fun findDropTarget(from: Pile): Pile? {
        val start = from.cards.size - dragCount
        return view.game.allPiles
            .filter { it !== from }
            .mapNotNull { p ->
                val overlap = dropOverlap(view.pileRect(p))
                if (overlap < DROP_OVERLAP_FRACTION) null
                else if (dragCount > 1) {
                    if (view.game.canMoveSequence(from, start, p)) p to overlap else null
                } else {
                    if (view.game.canMove(from, p)) p to overlap else null
                }
            }
            .maxByOrNull { it.second }?.first
    }

    // ========== Snap-Animation (ungültiger Zug) ==========

    /** Lässt die oberste Karte von [from] animiert zu ihrer Ursprungsposition zurückspringen. */
    fun startSnapBack(from: Pile, hint: Pile?) {
        val card = from.top ?: return
        snapPile = from
        snapCard = card
        snapHint = hint
        snapCardW = dragW
        val startX = dragPos.x
        val startY = dragPos.y
        snapPos.set(startX, startY)
        // Zurück zum Ursprungs-Slot springen
        val target = view.topRect(from)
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
                view.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    snapPile = null
                    snapCard = null
                    snapHint = null
                    view.invalidate()
                }
            })
            start()
        }
    }

    /** Bricht eine laufende Rückkehr-Animation sofort ab. */
    fun cancelSnapBack() {
        snapAnimator?.cancel()
        snapAnimator = null
        snapPile = null
        snapCard = null
        snapHint = null
    }

    // ========== Drag-Animation (glattes Ziehen) ==========

    // ========== Drop-Animation ==========

    /**
     * Startet eine glatte Animation für das Ablegen der gezogene(n) Karte(n) auf das Ziel.
     * Die Karte(n) bewegen sich animiert von der aktuellen dragPos zum Ziel-Stapel.
     */
    fun startDropAnimation(from: Pile, target: Pile, startCount: Int) {
        cancelDropAnimation()

        dropFromPile = from
        dropTargetPile = target
        dropTargetRect = view.topRect(target)
        dropStartCount = startCount
        // Issue #37: Kartengröße nicht pro Animationsframe interpolieren – im
        // Klassik-Stil (PNG-Bitmaps) wechselt sonst bei jedem Frame der Bitmap-
        // Cache-Key und das Karten-PNG wird neu dekodiert/skaliert (spürbarer Lag).
        // Größe direkt auf die Zielgröße setzen, nur die Position animieren.
        dragW = view.cardW
        dragH = view.cardH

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
                view.invalidate()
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
        val done = if (dropStartCount > 1) view.game.moveSequence(from, start, target)
        else view.game.move(from, target)

        if (done) {
            view.onLocalAction?.invoke()
            // KI-Timer starten, sobald der Zug tatsächlich ausgeführt wurde
            // (currentPlayer ggf. auf KI gewechselt) – sonst startet die KI
            // erst beim nächsten Tap (scheduleAiIfTurn in ACTION_UP lief zu früh).
            view.kickAi()
        }

        cleanupDropAnimation()
    }

    /** Räumt die Drop-Animation auf. */
    private fun cleanupDropAnimation() {
        dropAnimator = null
        dropFromPile = null
        dropTargetPile = null
        dropTargetRect = null
        dropStartCount = 0
        dragFrom = null
        dragCount = 1
    }

    /** Bricht eine laufende Drop-Animation ab. */
    fun cancelDropAnimation() {
        dropAnimator?.cancel()
        cleanupDropAnimation()
    }

    companion object {
        /** Anteil (0..1) der gezogenen Karte, der über einem Stapel liegen muss,
         *  damit der Drop zählt – statt nur des exakten Mittelpunkts. */
        const val DROP_OVERLAP_FRACTION = 0.2f

        /** Größe der gezogenen Karte beim Drag (Styling-Paket Punkt 9):
         *  ~6 % größer als die liegenden Karten, inklusive Schatten im Renderer. */
        const val DRAG_SCALE = 1.06f
    }
}
