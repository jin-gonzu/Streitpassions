package com.example.streitpatience

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF

/**
 * Extra-Layout (drittes Layout, über LayoutMode.EXTRA wählbar).
 *
 * Aufbau von oben nach unten:
 * 1. HUD-Leiste (oben): Zurück-Pfeil links, Settings-Zahnrad rechts, Timer mittig, Zugstatus
 * 2. Obere Reihe: Block 4 (links: 35er, Ablage, 13er des Gegners), Block 3 (rechts: 4 Familien)
 * 3. Mitte: Alle 8 Häuser gemeinsam in einem zentralen Kasten – hier als Spalten
 *    nebeneinander, Karten fächern nach unten
 * 4. Untere Reihe: Block 1 (links: 4 Familien), Block 2 (rechts: 35er, Ablage, 13er des Spielers)
 * 5. Aktionsleiste (unten): Klopfen-Button („Stopp!“-Ruf, Issue #23) links,
 *    Rückgängig-FAB (↺) unten rechts
 *
 * Punktsymmetrie: Stapel-Blöcke (4 ↔ 2) und Familien-Blöcke (3 ↔ 1) sind diagonal gespiegelt,
 * sodass jeder Spieler seine eigenen Blöcke in der Reihenfolge 35er · Ablage · 13er sieht.
 *
 * Alle Karten sind überall gleich groß (CARD_W x CARD_H). HUD, Karten-Zeichnung,
 * Touch-/Drop-Logik und End-Screen liegen in der gemeinsamen Basisklasse
 * [ExtraBaseGameView] (Issue #27).
 */
class ExtraGameView(context: Context) : ExtraBaseGameView(context) {

    /** Callback für den Rückgängig-FAB in der Aktionsleiste – von MainActivity gesetzt. */
    var onUndoClick: (() -> Unit)? = null

    /** Berührungsfläche des Rückgängig-FABs in der Aktionsleiste. */
    private val undoFabRect = RectF()
    private var downOnUndo = false

    /** Basis-Slot der Häuser-Spalte [index] (0..7) im zentralen Häuser-Bereich. */
    override fun houseSlotRect(index: Int): RectF {
        val u = scaleU
        val gap = CARD_GAP * u
        val padding = 8f * u
        val cardW = (housesRect.width() - 2 * padding - 7 * gap) / 8f
        houseCardW = cardW
        houseCardH = cardW * (CARD_H / CARD_W)
        val startX = housesRect.left + (housesRect.width() - (8 * cardW + 7 * gap)) / 2f
        val x = startX + index * (cardW + gap)
        return RectF(x, housesRect.top + padding, x + cardW, housesRect.top + padding + houseCardH)
    }

    // ========== Mitte: alle 8 Häuser ==========

    override fun drawHousesArea(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        drawBlockFrame(canvas, rect, Color.GRAY, active = false, u)
        val g = game ?: return
        val fanStep = houseCardH * 0.3f  // ~30 % Überlappung, proportional zur Kartenhöhe
        for (i in 0..7) {
            val slotRect = houseSlotRect(i)
            val pile = g.tableau[i]
            if (pile.cards.isEmpty()) {
                drawDashedPlaceholder(canvas, slotRect, Color.GRAY, u)
            } else {
                // Fächer: Karten nach unten, oberste Karte unten hervorgehoben
                for (k in 0 until pile.cards.size) {
                    val isTop = k == pile.cards.size - 1
                    val y = slotRect.top + k * fanStep
                    drawZoneCard(canvas, pile.cards[k], RectF(slotRect.left, y, slotRect.right, y + houseCardH), isTop, u)
                }
            }
        }
    }

    // ========== Aktionsleiste ==========

    override fun drawActionsBar(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        val density = resources.displayMetrics.density
        val cx = width - 28f * u
        val cy = rect.top + 22f * v
        val r = 15f * u

        // Klopfen-Button („Stopp!“-Ruf, Issue #23): nur sichtbar, solange der
        // lokale Spieler den offenen Stopp-Anspruch als Gegner des Säumigen
        // einlösen darf (auch mitten im Zug des Säumigen)
        if (isStoppClaimable() && stoppClaimAllowed()) {
            drawKnockButton(canvas, rect, u)
        } else {
            knockRect.setEmpty()
        }

        undoFabRect.set(cx - r, cy - r, cx + r, cy + r)
        val minTouch = 48f * density
        if (undoFabRect.width() < minTouch) {
            undoFabRect.inset(
                -(minTouch - undoFabRect.width()) / 2f,
                -(minTouch - undoFabRect.height()) / 2f
            )
        }

        val enabled = game?.canUndo() == true
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(GREEN, if (enabled) 64 else 38)
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = GREEN
        canvas.drawCircle(cx, cy, r, paint)

        // ↺ Pfeil
        val arrowR = r * 0.58f
        paint.strokeWidth = 2f * u
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = INK
        val arc = RectF(cx - arrowR, cy - arrowR, cx + arrowR, cy + arrowR)
        val startAngle = 40f
        val sweep = 280f
        canvas.drawArc(arc, startAngle, sweep, false, paint)

        val endRad = Math.toRadians((startAngle + sweep).toDouble())
        val ex = (cx + arrowR * Math.cos(endRad)).toFloat()
        val ey = (cy + arrowR * Math.sin(endRad)).toFloat()
        val w1 = Math.toRadians((startAngle + sweep + 180 - 35).toDouble())
        val w2 = Math.toRadians((startAngle + sweep + 180 + 35).toDouble())
        val head = android.graphics.Path()
        head.moveTo((cx + arrowR * Math.cos(w1)).toFloat(), (cy + arrowR * Math.sin(w1)).toFloat())
        head.lineTo(ex, ey)
        head.lineTo((cx + arrowR * Math.cos(w2)).toFloat(), (cy + arrowR * Math.sin(w2)).toFloat())
        head.close()
        paint.style = Paint.Style.FILL
        paint.strokeCap = Paint.Cap.BUTT
        canvas.drawPath(head, paint)
    }

    // ========== „Stopp!“-Ruf (Klopfen-Button, Issue #23) ==========

    /** „Stopp!“ ist möglich, sobald ein Pflichtzug übersehen wurde – auch
     *  mitten im Zug des Säumigen (analog GameView/ZonesGameView nach Issue #22). */
    private fun isStoppClaimable(): Boolean {
        val g = game ?: return false
        return g.winner == null && g.stoppClaimableFor != null &&
            !(g.vsAi && g.stoppClaimableFor == 0) // gegen den Menschen klopft die KI selbst (kickAi)
    }

    /** „Stopp!“ ist vom Zug-Input entkoppelt (Issue #22): Der lokale Spieler
     *  darf rufen, sobald der Gegner der Säumige ist – gemeinsame, getestete
     *  Bedingung in Game.stoppClaimAllowedFor statt eigener Logik. */
    private fun stoppClaimAllowed(): Boolean =
        game?.stoppClaimAllowedFor(localPlayer) ?: false

    /** Klopfen-Button in der Aktionsleiste, links neben dem Rückgängig-FAB:
     *  flache Pille im Stil des ExtraVerticalGameView-Klopfen-Buttons. */
    private fun drawKnockButton(canvas: Canvas, rect: RectF, u: Float) {
        val knockH = rect.height() * 0.6f
        // Rechte Kante endet vor dem Rückgängig-FAB (FAB-Mitte: width - 28u, Radius 15u)
        knockRect.set(
            6f * u, rect.top + (rect.height() - knockH) / 2f,
            width - 49f * u, rect.top + (rect.height() + knockH) / 2f
        )
        val knockR = 8f * u
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(ORANGE, 90)
        canvas.drawRoundRect(knockRect, knockR, knockR, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = ORANGE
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

    // ========== Layout-Geometrie ==========

    /**
     * Rechteck der Karte [index] in einer Auslagereihe (mit Fächer-Offset).
     * In der Extra-Layout-Mitte fächern alle 8 Häuser nach unten.
     */
    override fun tableauCardRect(pile: Pile, index: Int): RectF? {
        val base = baseRectOf(pile) ?: return null
        val cardH = base.height()
        val step = cardH * 0.3f  // ~30 % Überlappung, proportional zur Kartenhöhe
        val y = base.top + index * step
        return RectF(base.left, y, base.right, y + cardH)
    }

    /**
     * Index der in Reihe [pile] an Position (x, y) getroffenen Karte, sonst -1.
     * Durchläuft die Karten von oben (oberste zuletzt gezeichnete) nach unten.
     */
    override fun hitCardIndex(pile: Pile, x: Float, y: Float): Int {
        val base = baseRectOf(pile) ?: return -1
        if (x < base.left || x > base.right) return -1
        if (pile.cards.isEmpty()) return -1
        for (i in pile.cards.lastIndex downTo 0) {
            val r = tableauCardRect(pile, i) ?: continue
            if (r.contains(x, y)) return i
        }
        return -1
    }

    override fun pileAreaRect(pile: Pile): RectF? {
        val base = baseRectOf(pile) ?: return null
        if (pile.type == PileType.TABLEAU && pile.cards.isNotEmpty()) {
            val last = tableauCardRect(pile, pile.cards.lastIndex) ?: return base
            return RectF(
                base.left,
                minOf(base.top, last.top),
                base.right,
                maxOf(base.bottom, last.bottom)
            )
        }
        // Stapel mit versetzter Unterkarte (Talon/Waste/Reserve): leicht vergrößert
        return RectF(base.left, base.top, base.right + 4f * scaleU, base.bottom + 4f * scaleV)
    }

    // ========== Extra-Buttons der Basisklasse (Rückgängig, Klopfen) ==========

    override fun onExtraButtonsDown(x: Float, y: Float): Boolean {
        downOnUndo = undoFabRect.contains(x, y)
        return downOnUndo
    }

    override fun onExtraButtonsUp(x: Float, y: Float): Boolean = when {
        downOnUndo && undoFabRect.contains(x, y) &&
            undoFabRect.contains(touchStart.x, touchStart.y) -> {
            onUndoClick?.invoke()
            true
        }
        downOnKnock && isStoppClaimable() && stoppClaimAllowed() &&
            knockRect.contains(x, y) && knockRect.contains(touchStart.x, touchStart.y) -> {
            onKnockClick?.invoke()
            true
        }
        else -> false
    }

    override fun resetExtraButtons() {
        downOnUndo = false
    }
}
