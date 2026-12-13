package com.example.streitpatience

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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
 * 5. Aktionsleiste (unten, Issue #29b): einziger Button „Klopfen“ („Stopp!“-Ruf,
 *    Issue #23) über die volle Breite – sichtbar, solange ein Stopp-Anspruch
 *    offen ist. Der Rückgängig-FAB ist entfallen (Owner-Vorgabe „nur ein Button“;
 *    die Undo-Funktionalität in Game.undo() bleibt erhalten).
 *
 * Punktsymmetrie: Stapel-Blöcke (4 ↔ 2) und Familien-Blöcke (3 ↔ 1) sind diagonal gespiegelt,
 * sodass jeder Spieler seine eigenen Blöcke in der Reihenfolge 35er · Ablage · 13er sieht.
 *
 * Alle Karten sind überall gleich groß (CARD_W x CARD_H). HUD, Karten-Zeichnung,
 * Touch-/Drop-Logik und End-Screen liegen in der gemeinsamen Basis
 * ([ExtraBaseGameView] auf [BaseGameView], Issue #27).
 */
class ExtraGameView(context: Context) : ExtraBaseGameView(context) {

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
        drawZoneFrame(canvas, rect, Color.GRAY, active = false, u)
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
}
