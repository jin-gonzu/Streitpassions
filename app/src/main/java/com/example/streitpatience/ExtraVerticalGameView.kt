package com.example.streitpatience

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF

/**
 * Extra-Senkrecht-Layout (viertes Layout, über LayoutMode.EXTRA_VERTICAL wählbar).
 *
 * Wie das Extra-Layout ([ExtraGameView]), aber die 8 Häuser der Mitte liegen als
 * zwei Gruppen in Zeilen untereinander: 4 Stapel (0-3) ganz links, 4 Stapel (4-7)
 * ganz rechts, jeweils 4 Zeilen übereinander – linke Spalte baut nach rechts,
 * rechte nach links. Karten sind bewusst kleiner als die Zeilenhöhe, damit lange
 * Stapel Platz haben; die Block-Karten nutzen engere Lücken (0.75-faches CARD_GAP)
 * und werden dadurch etwas größer.
 *
 * Aktionsleiste (unten): Klopfen-Button („Stopp!“-Ruf) über die volle Breite,
 * dezent entsättigt gezeichnet, solange kein Stopp-Anspruch offen ist (der
 * Callback prüft den Anspruch erneut).
 *
 * HUD, Karten-Zeichnung, Touch-/Drop-Logik und End-Screen liegen in der
 * gemeinsamen Basisklasse [ExtraBaseGameView] (Issue #27).
 */
class ExtraVerticalGameView(context: Context) : ExtraBaseGameView(context) {

    /** Engere Karten-Lücken in den Blöcken = größere Karten. */
    override val blockCardGapFactor: Float = 0.75f

    /** Basis-Slot der Häuser-Zeile [index] (0..7) im zentralen Häuser-Bereich.
     *  Im Extra-Senkrecht-Layout: 4 Stapel (0-3) ganz links, 4 Stapel (4-7) ganz rechts,
     *  jeweils als 4 Zeilen untereinander. Linke Spalte baut nach rechts, rechte Spalte nach links.
     *  Karten sind bewusst kleiner als die Zeilenhöhe, damit lange Stapel Platz haben. */
    override fun houseSlotRect(index: Int): RectF {
        val u = scaleU
        val gap = CARD_GAP * u
        val padding = 2f * u
        val isLeft = index < 4
        val rowIndex = if (isLeft) index else index - 4
        val rowH = (housesRect.height() - 2 * padding - 3 * gap) / 4f
        val cardH = rowH * 0.6f  // kleinere Karten = mehr Platz für lange Stapel
        houseCardH = cardH
        houseCardW = cardH * (CARD_W / CARD_H)
        val startY = housesRect.top + padding + rowIndex * (rowH + gap) + (rowH - cardH) / 2f
        val baseX = if (isLeft) housesRect.left + padding else housesRect.right - padding - houseCardW
        return RectF(baseX, startY, baseX + houseCardW, startY + cardH)
    }

    // ========== Mitte: alle 8 Häuser ==========

    override fun drawHousesArea(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        drawBlockFrame(canvas, rect, Color.GRAY, active = false, u)
        val g = game ?: return
        val fanStep = houseCardW * 0.3f  // ~30 % Überlappung, proportional zur Kartenbreite
        for (i in 0..7) {
            val slotRect = houseSlotRect(i)
            val isLeft = i < 4
            val pile = g.tableau[i]
            // Während des Drags die aufgenommenen Karten am Stapel ausblenden
            val visibleCount = if (pile === dragFrom)
                (pile.cards.size - dragCount).coerceAtLeast(0) else pile.cards.size
            if (visibleCount == 0) {
                drawDashedPlaceholder(canvas, slotRect, Color.GRAY, u)
            } else {
                // Fächer: linke Spalte nach rechts (Text links), rechte Spalte nach links (Text rechts)
                for (k in 0 until visibleCount) {
                    val isTop = k == visibleCount - 1
                    val x = if (isLeft) slotRect.left + k * fanStep
                            else slotRect.right - houseCardW - k * fanStep
                    drawZoneCard(canvas, pile.cards[k], RectF(x, slotRect.top, x + houseCardW, slotRect.bottom), isTop, u, textRight = !isLeft)
                }
            }
        }
    }

    // ========== Aktionsleiste ==========

    override fun drawActionsBar(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        // Klopfen-Button (Stopp): volle Breite, flach in der Aktionsleiste;
        // dezent, solange kein Stopp-Anspruch offen ist (der Klick-Callback
        // prüft den Anspruch in MainActivity erneut)
        val knockEnabled = game?.let {
            it.rules.stoppRuleEnabled && it.stoppClaimableFor != null && it.stoppClaimableFor != localPlayer
        } == true
        val knockH = rect.height() * 0.6f
        knockRect.set(6f * u, rect.top + (rect.height() - knockH) / 2f, width - 6f * u, rect.top + (rect.height() + knockH) / 2f)
        val knockR = 8f * u
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(ORANGE, if (knockEnabled) 90 else 30)
        canvas.drawRoundRect(knockRect, knockR, knockR, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = if (knockEnabled) ORANGE else withAlpha(INK, 120)
        canvas.drawRoundRect(knockRect, knockR, knockR, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 13f * u
        paint.color = if (knockEnabled) Color.WHITE else withAlpha(INK, 140)
        canvas.drawText("Klopfen", knockRect.centerX(), knockRect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint)
    }

    // ========== Layout-Geometrie ==========

    /**
     * Rechteck der Karte [index] in einer Auslagereihe (mit Fächer-Offset).
     * Linke Häuser-Zeilen fächern nach rechts, rechte nach links.
     */
    override fun tableauCardRect(pile: Pile, index: Int): RectF? {
        val base = baseRectOf(pile) ?: return null
        val g = game ?: return null
        val ti = g.tableau.indexOf(pile)
        val isLeft = ti < 4
        val cardW = base.width()
        val step = cardW * 0.3f  // ~30 % Überlappung, proportional zur Kartenbreite
        val x = if (isLeft) base.left + index * step
                else base.right - cardW - index * step
        return RectF(x, base.top, x + cardW, base.bottom)
    }

    /**
     * Index der in Reihe [pile] an Position (x, y) getroffenen Karte, sonst -1.
     * Durchläuft die Karten von oben (oberste zuletzt gezeichnete) nach unten.
     */
    override fun hitCardIndex(pile: Pile, x: Float, y: Float): Int {
        val base = baseRectOf(pile) ?: return -1
        if (y < base.top || y > base.bottom) return -1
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
                minOf(base.left, last.left),
                base.top,
                maxOf(base.right, last.right),
                base.bottom
            )
        }
        // Stapel mit versetzter Unterkarte (Talon/Waste/Reserve): leicht vergrößert
        return RectF(base.left, base.top, base.right + 4f * scaleU, base.bottom + 4f * scaleV)
    }

    // ========== Extra-Buttons der Basisklasse (Klopfen) ==========

    override fun onExtraButtonsUp(x: Float, y: Float): Boolean {
        if (downOnKnock && knockRect.contains(x, y) &&
            knockRect.contains(touchStart.x, touchStart.y)
        ) {
            onKnockClick?.invoke()
            return true
        }
        return false
    }
}
