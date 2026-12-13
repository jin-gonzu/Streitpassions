package com.example.streitpatience

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

/**
 * Touch-/Drag- und Animations-Handling des klassischen GameView
 * (aus GameView.kt ausgelagert): verwaltet den Zustand des Karten-Ziehens
 * (eine Karte oder eine Kartenfolge, Hausregel), die Ziel-Suche beim
 * Loslassen sowie die Drag-, Drop- und Snap-Animationen und die
 * Zwei-Finger-Tap-Geste (Rückgängig).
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

    /** Aktuelle Position der gezogenen Karte (folgt animiert dem Finger). */
    val dragPos = PointF()

    /** Größe der gezogenen Karte(n): normal oder vergrößert (Griff auf der Handkarte). */
    var dragW = 0f
        internal set
    var dragH = 0f
        internal set

    /** Letzte bekannte Fingerposition für glatteres Drag-Verhalten. */
    private val lastTouchPos = PointF()
    /** Zielposition für die Drag-Animation (folgt dem Finger). */
    private val targetDragPos = PointF()
    /** Abstand Finger-Karte beim Greifen. */
    private val grabOffset = PointF()

    /** Position des anfänglichen Touch-Downs (auch für Tap-Erkennung). */
    val touchStart = PointF()
    /** True, sobald der Finger den Touch-Slop überschritten hat (Drag vs. Tap). */
    var moved = false
        internal set
    /** Zeitpunkt (elapsedRealtime), an dem der zweite Finger aufgesetzt wurde. */
    private var twoFingerTapTime = 0L

    /** Letzter Zeitstempel für Touch-Events (für Drag-Optimierung). */
    private var lastTouchTime = 0L

    val touchSlop by lazy { ViewConfiguration.get(view.context).scaledTouchSlop.toFloat() }

    /** Animation für das Ablegen von Karten auf ein Ziel. */
    private var dropAnimator: ValueAnimator? = null
    private var dropTargetPile: Pile? = null
    private var dropTargetRect: RectF? = null
    private var dropFromPile: Pile? = null
    private var dropStartCount = 0

    /** Kartengröße bei Start der Drop-Animation (vergrößert -> normal, Issue #1). */
    private var dropStartW = 0f
    private var dropStartH = 0f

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

    /** Animation für glattes Ziehen von Karten. */
    private var dragAnimator: ValueAnimator? = null

    /** True, solange eine Drop-Animation läuft (dragFrom wird erst danach freigegeben). */
    val dropAnimationRunning: Boolean get() = dropAnimator != null

    // ========== Touch-Zustand ==========

    /** Bereitet einen neuen Touch vor (ACTION_DOWN): Snap zurücksetzen, Startposition merken. */
    fun beginTouch(x: Float, y: Float) {
        cancelSnapBack()
        touchStart.set(x, y)
        moved = false
        resetTwoFingerTap()
    }

    /** Zwei-Finger-Tap ohne laufenden Drag: Rückgängig-Geste einleiten. */
    fun onPointerDown(pointerCount: Int) {
        // Ein laufender Karten-Drag mit versehentlichem Zweittipp löst kein Undo aus.
        if (pointerCount == 2 && dragFrom == null && !moved) {
            twoFingerTapTime = SystemClock.elapsedRealtime()
        }
    }

    /** Wertet den Zwei-Finger-Tap aus und verbraucht den Zeitstempel (ACTION_UP). */
    fun consumeTwoFingerTap(): Boolean {
        val tapTime = twoFingerTapTime
        twoFingerTapTime = 0L
        return tapTime > 0 && SystemClock.elapsedRealtime() - tapTime < TWO_FINGER_TAP_MS
    }

    fun resetTwoFingerTap() {
        twoFingerTapTime = 0L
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
        dragW = view.cardW
        dragH = view.cardH
    }

    /** Zieht die gegriffene Karte(n) zur neuen Fingerposition (ACTION_MOVE). */
    fun onMove(x: Float, y: Float) {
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
     * Sucht den Ziel-Stapel exakt wie beim Drop in ACTION_UP: der erste Stapel
     * (außer dem Ursprung), bei dem mindestens [DROP_OVERLAP_FRACTION] der
     * gezogenen Karte über seinem belegten Gebiet liegt UND der den Zug annimmt
     * (canMove / canMoveSequence). Als Gebiet gilt alles, was aktuell auf dem
     * Stapel liegt: bei Tableau-Reihen die komplette Fächerung (pileRect),
     * sonst die oberste Karte (topRect).
     */
    fun findDropTarget(from: Pile): Pile? {
        val start = from.cards.size - dragCount
        return view.game.allPiles
            .filter { it !== from }
            .filter { dropOverlap(view.pileRect(it)) >= DROP_OVERLAP_FRACTION }
            .firstOrNull { p ->
                if (dragCount > 1) view.game.canMoveSequence(from, start, p) else view.game.canMove(from, p)
            }
    }

    // ========== Snap-Animation (ungültiger Zug) ==========

    /** Lässt die oberste Karte von [from] animiert zu ihrer Ursprungsposition zurückspringen. */
    fun startSnapBack(from: Pile, hint: Pile?) {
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
            view.invalidate()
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
                view.invalidate()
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
    fun cancelDragAnimation() {
        dragAnimator?.cancel()
        dragAnimator = null
    }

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
                dragW = dropStartW + (view.cardW - dropStartW) * t
                dragH = dropStartH + (view.cardH - dropStartH) * t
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
        cancelDragAnimation()
        dragFrom = null
        dragCount = 1
    }

    /** Bricht eine laufende Drop-Animation ab. */
    fun cancelDropAnimation() {
        dropAnimator?.cancel()
        cleanupDropAnimation()
    }

    companion object {
        /** Zeitfenster, innerhalb dessen ein Zwei-Finger-Tap als Geste gilt. */
        private const val TWO_FINGER_TAP_MS = 350L

        /** Anteil (0..1) der gezogenen Karte, der über einem Stapel liegen muss,
         *  damit der Drop zählt – statt nur des exakten Mittelpunkts. */
        const val DROP_OVERLAP_FRACTION = 0.2f
    }
}
