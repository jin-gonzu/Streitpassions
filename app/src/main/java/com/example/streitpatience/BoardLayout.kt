package com.example.streitpatience

import android.graphics.PointF
import android.graphics.RectF
import kotlin.math.min

// Shared layout dimensions and reference constants
const val REF_W = 320f
const val REF_H = 448f
const val HUD_H = 25f
const val GAP_AFTER_HUD = 4f
const val ACTIONS_H = 48f
const val ZONE_MARGIN = 4f
const val ZONE_RADIUS = 8f
const val ZONE_PAD = 4f
const val CARD_W = 40f
const val CARD_H = 46f
const val CARD_GAP = 4f
const val CARD_RADIUS = 4f

/**
 * Berechnet alle Positionen des Spielfelds.
 * width/height = Größe des GameView (Buttons liegen NICHT darin, sondern in eigenen Leisten).
 *
 *  Zone oben:      Dreizehner   Ablage   Hand     (Gegner von [bottomPlayer])
 *  4 Reihen:       Reihe ←  Ass Ass  → Reihe
 *  Zone unten:     Dreizehner   Ablage   Hand     ([bottomPlayer], Default 0 = Rot)
 *
 * [bottomPlayer] bestimmt, wessen Zone unten liegt: Default 0 (Hotseat/KI:
 * Spieler 0 unten, Spieler 1 oben). Im Online-Multiplayer bekommt der Gast
 * (localPlayer == 1) bottomPlayer = 1 und sieht so die eigene Zone unten –
 * die Zonen werden vertikal getauscht, es gibt keine Links-rechts-Spiegelung.
 */
class BoardLayout(val width: Float, val height: Float, val bottomPlayer: Int = 0) {
    val cardH = min(width / 7.2f * 1.45f, height / 7.8f)
    val cardW = cardH / 1.45f

    private val pitch = cardH * 1.2f
    // Restliche Höhe wird zu Abstand zwischen Spielerzonen und Mitte
    private val gap = ((height - 6 * pitch) / 2).coerceIn(cardH * 0.3f, cardH * 0.8f)
    private val top = (height - (6 * pitch + 2 * gap)) / 2

    private val midGap = cardW * 0.1f
    private val foundX = floatArrayOf(width / 2 - cardW - midGap / 2, width / 2 + midGap / 2)
    private val leftBase = foundX[0] - cardW * 1.1f
    private val rightBase = foundX[1] + cardW * 1.1f
    private val fanRoom = leftBase - cardW * 0.05f

    private fun rowY(i: Int) = top + pitch + gap + i * pitch
    private fun zoneY(player: Int) =
        if (player == bottomPlayer) top + pitch + gap + 4 * pitch + gap else top

    /** Heller Hintergrund einer Spielerzone (für die Markierung "am Zug").
     *  Großzügig um die Zone gelegt (0.28/1.28 Kartenhöhen), damit der goldene
     *  Rand der aktiven Zone klar sichtbar ist. */
    fun zoneRect(player: Int): RectF {
        val y = zoneY(player)
        return RectF(cardW * 0.1f, y - cardH * 0.28f, width - cardW * 0.1f, y + cardH * 1.28f)
    }

    /** Versatz zwischen Karten einer seitlichen Reihe (negativ = nach links).
     *  Spielfeld-Redesign Punkt 8 (optionale Stellschraube, am Gerät getestet
     *  werden): kompaktere Fächerung 0.30 statt 0.42 Kartenbreiten; Budget
     *  (7.2 → 6.9) und leftBase/rightBase (1.1 → 0.95) bleiben unverändert,
     *  bis die Lesbarkeit am Gerät geprüft ist. */
    fun fanStep(tableauIndex: Int, count: Int): Float {
        if (count < 2) return 0f
        val s = min(cardW * 0.30f, fanRoom / (count - 1))
        return if (tableauIndex < 4) -s else s
    }

    fun place(game: Game): Map<Pile, PointF> {
        val m = HashMap<Pile, PointF>()
        for (i in 0..3) {
            m[game.tableau[i]] = PointF(leftBase, rowY(i))
            m[game.tableau[i + 4]] = PointF(rightBase, rowY(i))
            m[game.foundations[i]] = PointF(foundX[0], rowY(i))
            m[game.foundations[i + 4]] = PointF(foundX[1], rowY(i))
        }
        for (p in 0..1) {
            val y = zoneY(p)
            // Zonen-Layout: 13er links, Hand + Ablage gemeinsam rechts (je 0,5 Kartenbreite Rand)
            val edge = cardW * 0.5f
            m[game.reserves[p]] = PointF(edge, y)
            m[game.hands[p]] = PointF(width - cardW - edge, y)
            m[game.wastes[p]] = PointF(width - cardW - edge - cardW - midGap, y)
        }
        return m
    }
}
