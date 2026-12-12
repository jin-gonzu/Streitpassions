package com.example.streitpatience

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Extra-Layout (drittes Layout, über LayoutMode.EXTRA wählbar).
 *
 * Aufbau von oben nach unten:
 * 1. HUD-Leiste (oben): Zurück-Pfeil links, Settings-Zahnrad rechts, Timer mittig, Zugstatus
 * 2. Obere Reihe: Block 4 (links: 35er, Ablage, 13er des Gegners), Block 3 (rechts: 4 Familien)
 * 3. Mitte: Alle 8 Häuser gemeinsam in einem zentralen Kasten
 * 4. Untere Reihe: Block 1 (links: 4 Familien), Block 2 (rechts: 35er, Ablage, 13er des Spielers)
 * 5. Aktionsleiste (unten): Rückgängig-FAB (↺) unten rechts
 *
 * Punktsymmetrie: Stapel-Blöcke (4 ↔ 2) und Familien-Blöcke (3 ↔ 1) sind diagonal gespiegelt,
 * sodass jeder Spieler seine eigenen Blöcke in der Reihenfolge 35er · Ablage · 13er sieht.
 *
 * Alle Karten sind überall gleich groß (CARD_W x CARD_H).
 */
class ExtraGameView(context: Context) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Referenz auf das laufende Spiel (wird von MainActivity gesetzt). */
    var game: Game? = null

    /** Callbacks für HUD und Aktionen – von MainActivity gesetzt. */
    var onBackClick: (() -> Unit)? = null
    var onSettingsClick: (() -> Unit)? = null
    var onUndoClick: (() -> Unit)? = null

    /** Berührungsflächen */
    private val backRect = RectF()
    private val settingsRect = RectF()
    private val undoFabRect = RectF()

    /** Startzeitpunkt für die Spielzeit-Anzeige */
    private var timerStartMs = 0L

    // ========== Touch-/Drag-State ==========

    private var scaleU = 1f
    private var scaleV = 1f
    private val hudRect = RectF()
    private val topRowRect = RectF()  // Obere Reihe mit Block 3 und 4
    private val housesRect = RectF()   // Häuser-Mitte
    private val bottomRowRect = RectF() // Untere Reihe mit Block 1 und 2
    private val actionsRect = RectF()  // Aktionsleiste

    // Block-Rechtecke (Rahmen umschließen die Karten nur mit kleinem Rand)
    private val block4Rect = RectF()  // oben links: Gegner-Stapel (35er, Ablage, 13er)
    private val block3Rect = RectF()  // oben rechts: Familien 4-7
    private val block1Rect = RectF()  // unten links: Familien 0-3
    private val block2Rect = RectF()  // unten rechts: eigene Stapel

    /** Einheitliche Kartengröße in den Blöcken (aus der Zeilenbreite berechnet). */
    private var blockCardW = 0f
    private var blockCardH = 0f

    /** Kartengröße der Häuser-Spalten (aus der Häuser-Breite berechnet). */
    private var houseCardW = 0f
    private var houseCardH = 0f

    private var dragFrom: Pile? = null
    private var dragCount = 1
    private val dragPos = PointF()
    private val grabOffset = PointF()
    private val touchStart = PointF()
    private var moved = false
    private var downOnBack = false
    private var downOnSettings = false
    private var downOnUndo = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var dragW = 0f
    private var dragH = 0f

    // ========== Multiplayer/KI ==========

    var localPlayer: Int? = null

    /** Darstellungsstil der Karten in diesem Layout (aus den Einstellungen pro Layout). */
    var cardStyle: CardStyle = CardStyle.MODERN

    private val cardArt by lazy { CardArt(context) }
    var onLocalAction: (() -> Unit)? = null
    var onAfterAction: (() -> Unit)? = null
    var onGameEnd: ((winner: Int?) -> Unit)? = null
    var onRestartRequest: (() -> Unit)? = null
    var onEndToMenu: (() -> Unit)? = null
    var endScreenScores: (() -> String?)? = null

    private val playerNames = arrayOf("Rot", "Schwarz")

    private val endScreen = EndScreen(context)

    fun setPlayerNames(nameRed: String, nameBlack: String) {
        playerNames[0] = nameRed
        playerNames[1] = nameBlack
        invalidate()
    }

    companion object {
        // Farben: INK = Text, BLUE = Block 4, GREEN = Block 2, ORANGE = Block 3, PURPLE = Block 1, GOLD = Hervorhebung
        private val INK = Color.parseColor("#171717")
        private val BLUE = Color.parseColor("#2A9AF0")   // Gegner-Stapel (Block 4)
        private val GREEN = Color.parseColor("#3AA475")   // Eigene Stapel (Block 2)
        private val ORANGE = Color.parseColor("#FA500F")  // Familien Block 3
        private val PURPLE = Color.parseColor("#9B59B6")  // Familien Block 1
        private val GOLD = Color.parseColor("#FFC107")

        // Referenz: 320 x 448 (wie ZonesGameView)
        private const val REF_W = 320f
        private const val REF_H = 448f

        // Vertikale Abschnitte (Block-Reihen und Häuser werden dynamisch berechnet)
        private const val HUD_H = 38f
        private const val GAP_AFTER_HUD = 4f
        private const val GAP_AFTER_TOP = 8f
        private const val GAP_AFTER_HOUSES = 8f
        private const val ACTIONS_H = 48f   // Aktionsleiste

        // Zonen
        private const val ZONE_MARGIN = 4f
        private const val ZONE_RADIUS = 8f
        private const val ZONE_PAD = 4f

        // Karten
        private const val CARD_W = 40f
        private const val CARD_H = 46f
        private const val CARD_GAP = 4f
        private const val FAN_STEP = 14f
        private const val CARD_RADIUS = 4f

        /** Anteil (0..1) der gezogenen Karte, der über einem Stapel liegen muss,
         *  damit der Drop zählt – statt nur des exakten Mittelpunkts. */
        private const val DROP_OVERLAP_FRACTION = 0.2f
        private fun withAlpha(color: Int, alpha: Int): Int =
            Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val u = w / REF_W
        val v = h / REF_H
        scaleU = u
        scaleV = v

        // Heller Hintergrund
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawRect(0f, 0f, w, h, paint)

        // Rechtecke der Bereiche berechnen: Die Block-Karten sind überall gleich groß
        // (3er-Stapelblock + 4er-Familienblock müssen nebeneinander in die Zeile passen:
        //  7 Karten + 5 Lücken + 4*Rahmenrand + Zeilenabstand = verfügbare Breite)
        val m = ZONE_MARGIN * u
        val pad = ZONE_PAD * u
        val cardGap = CARD_GAP * u
        val rowGap = CARD_GAP * u
        val avail = w - 2 * m - rowGap
        val c = (avail - 5 * cardGap - 4 * pad) / 7f
        blockCardW = c
        blockCardH = c * (CARD_H / CARD_W)
        val blockH = blockCardH + 2 * pad
        val stacksW = 3 * c + 2 * cardGap + 2 * pad     // Rahmen des Stapel-Blocks
        val familiesW = 4 * c + 3 * cardGap + 2 * pad   // Rahmen des Familien-Blocks

        hudRect.set(0f, 0f, w, HUD_H * v)

        // Obere Reihe: Block 4 (Stapel, links) + Block 3 (Familien, rechts)
        val topY = hudRect.bottom + GAP_AFTER_HUD * v
        block4Rect.set(m, topY, m + stacksW, topY + blockH)
        block3Rect.set(w - m - familiesW, topY, w - m, topY + blockH)
        topRowRect.set(m, topY, w - m, topY + blockH)

        // Aktionsleiste unten, darunter nichts; untere Reihe direkt darüber
        actionsRect.set(0f, h - ACTIONS_H * v, w, h)
        val bottomY = actionsRect.top - blockH
        // Untere Reihe punktsymmetrisch: Block 1 (Familien, links) + Block 2 (Stapel, rechts)
        block1Rect.set(m, bottomY, m + familiesW, bottomY + blockH)
        block2Rect.set(w - m - stacksW, bottomY, w - m, bottomY + blockH)
        bottomRowRect.set(m, bottomY, w - m, bottomY + blockH)

        // Häuser füllen den verbleibenden Platz in der Mitte
        housesRect.set(
            m, topRowRect.bottom + GAP_AFTER_TOP * v, w - m,
            bottomRowRect.top - GAP_AFTER_HOUSES * v
        )

        // Zeiche alle Bereiche
        drawHud(canvas, hudRect, u, v)

        val g = game
        val current = g?.currentPlayer ?: -1

        // Obere Reihe: Block 4 (links) und Block 3 (rechts)
        drawTopRow(canvas, u, v, current)

        // Mitte: alle 8 Häuser
        drawHousesArea(canvas, housesRect, u, v)

        // Untere Reihe: Block 1 (links) und Block 2 (rechts)
        drawBottomRow(canvas, u, v, current)

        // Aktionsleiste
        drawActionsBar(canvas, actionsRect, u, v)

        // Debug-Builds: während des Drags die exakten Drop-Zonen einblenden
        if (BuildConfig.DEBUG) drawDebugDropZones(canvas)

        // Gezogene Karte(n) als Geist oben aufzeichnen
        val from = dragFrom
        if (from != null && from.cards.isNotEmpty()) {
            val start = (from.cards.size - dragCount).coerceAtLeast(0)
            for (k in 0 until dragCount) {
                val idx = start + k
                if (idx >= from.cards.size) break
                val r = RectF(
                    dragPos.x, dragPos.y + k * FAN_STEP * v,
                    dragPos.x + dragW, dragPos.y + k * FAN_STEP * v + dragH
                )
                drawZoneCard(canvas, from.cards[idx], r, highlighted = k == dragCount - 1, u)
            }
        }

        // End-Screen-Overlay
        val endG = game
        if (endG != null && (endG.isGameOver() || endG.isBlocked())) {
            endScreen.draw(
                canvas,
                endG.winner,
                endG.winner?.let { playerNames[it] } ?: "",
                endG.getMoveCount(),
                endG.elapsedSeconds(),
                endScreenScores?.invoke()
            )
        }
    }

    // ========== HUD-Leiste ==========

    private fun drawHud(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        val density = resources.displayMetrics.density
        val centerY = rect.centerY()

        // Links: Zurück (←) und Settings (⚙) – je mind. 48 dp Touchfläche
        val touchW = kotlin.math.max(48f * density, 36f * u)
        backRect.set(0f, 0f, touchW, rect.height())
        settingsRect.set(touchW, 0f, touchW + touchW, rect.height())

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 2f * u
        paint.color = INK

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

        // Mitte: Timer
        val elapsedSec = ((SystemClock.elapsedRealtime() - timerStartMs) / 1000L).coerceAtLeast(0)
        val timerText = context.getString(R.string.zone_timer_format, elapsedSec / 60, elapsedSec % 60)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 14f * u
        paint.color = INK
        canvas.drawText(timerText, rect.centerX(), rect.top + 26f * v, paint)

        // Rechts: Zugstatus
        val g = game
        if (g != null) {
            val current = g.currentPlayer
            val statusRes = when {
                current == 0 -> R.string.zone_turn_player
                g.vsAi -> R.string.zone_turn_computer
                else -> R.string.zone_turn_opponent
            }
            paint.textAlign = Paint.Align.RIGHT
            paint.textSize = 11f * u
            paint.color = withAlpha(INK, 191)
            canvas.drawText(context.getString(statusRes), rect.right - 22f * u, rect.top + 25f * v, paint)
        }

        // Trennlinie
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = 1f
        paint.color = withAlpha(INK, 77)
        canvas.drawLine(2f * u, rect.bottom, rect.right - 2f * u, rect.bottom, paint)

        postInvalidateDelayed(1000)
    }

    // ========== Obere Reihe: Block 4 + Block 3 ==========

    private fun drawTopRow(canvas: Canvas, u: Float, v: Float, currentPlayer: Int) {
        // Block 4: Gegner-Stapel (BLUE)
        drawBlockFrame(canvas, block4Rect, BLUE, currentPlayer == 1, u)
        drawStacksBlock(canvas, block4Rect, u, v, isOpponent = true)

        // Block 3: Familien (ORANGE)
        drawBlockFrame(canvas, block3Rect, ORANGE, active = false, u)
        drawFamiliesBlock(canvas, block3Rect, u, v, blockIndex = 3)
    }

    // ========== Untere Reihe: Block 1 + Block 2 ==========

    private fun drawBottomRow(canvas: Canvas, u: Float, v: Float, currentPlayer: Int) {
        // Block 1: Familien (PURPLE)
        drawBlockFrame(canvas, block1Rect, PURPLE, active = false, u)
        drawFamiliesBlock(canvas, block1Rect, u, v, blockIndex = 1)

        // Block 2: Eigene Stapel (GREEN)
        drawBlockFrame(canvas, block2Rect, GREEN, currentPlayer == 0, u)
        drawStacksBlock(canvas, block2Rect, u, v, isOpponent = false)
    }

    // ========== Slot-Geometrie (Zeichnen + Touch teilen sich dieselben Rechtecke) ==========

    /** Slot [index] (0..2: 35er, Ablage, 13er) innerhalb eines Stapel-Blocks. */
    private fun stacksSlotRect(blockRect: RectF, index: Int): RectF {
        val pad = ZONE_PAD * scaleU
        val gap = CARD_GAP * scaleU
        val x = blockRect.left + pad + index * (blockCardW + gap)
        val y = blockRect.top + pad
        return RectF(x, y, x + blockCardW, y + blockCardH)
    }

    /** Slot [index] (0..3) innerhalb eines Familien-Blocks. */
    private fun familiesSlotRect(blockRect: RectF, index: Int): RectF {
        val pad = ZONE_PAD * scaleU
        val gap = CARD_GAP * scaleU
        val x = blockRect.left + pad + index * (blockCardW + gap)
        val y = blockRect.top + pad
        return RectF(x, y, x + blockCardW, y + blockCardH)
    }

    /** Basis-Slot der Häuser-Spalte [index] (0..7) im zentralen Häuser-Bereich. */
    private fun houseColumnRect(index: Int): RectF {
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

    private fun drawHousesArea(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        drawBlockFrame(canvas, rect, Color.GRAY, active = false, u)
        val g = game ?: return
        val fanStep = houseCardH * 0.3f  // ~30 % Überlappung, proportional zur Kartenhöhe
        for (i in 0..7) {
            val slotRect = houseColumnRect(i)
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

    // ========== Stapel-Block (35er, Ablage, 13er) ==========

    private fun drawStacksBlock(canvas: Canvas, rect: RectF, u: Float, v: Float, isOpponent: Boolean) {
        val g = game ?: return
        val player = if (isOpponent) 1 else 0
        val color = if (isOpponent) BLUE else GREEN
        drawTalon(canvas, g.hands[player], stacksSlotRect(rect, 0), color, u, v)
        drawWaste(canvas, g.wastes[player], stacksSlotRect(rect, 1), color, u, v)
        drawReserve(canvas, g.reserves[player], stacksSlotRect(rect, 2), u, v)
    }

    // ========== Familien-Block (4 Slots, 4x1) ==========

    private fun drawFamiliesBlock(canvas: Canvas, rect: RectF, u: Float, v: Float, blockIndex: Int) {
        val g = game ?: return
        val startFoundation = if (blockIndex == 1) 0 else 4  // Block 1: 0-3, Block 3: 4-7
        for (i in 0..3) {
            val slotRect = familiesSlotRect(rect, i)
            val foundation = g.foundations[startFoundation + i]
            if (foundation.cards.isNotEmpty()) {
                drawZoneCard(canvas, foundation.top!!, slotRect, highlighted = true, u)
            } else {
                drawDashedPlaceholder(canvas, slotRect, if (blockIndex == 1) PURPLE else ORANGE, u)
            }
        }
    }

    // ========== Aktionsleiste ==========

    private fun drawActionsBar(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        val density = resources.displayMetrics.density
        val cx = width - 28f * u
        val cy = rect.top + 22f * v
        val r = 15f * u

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

    // ========== Block-Rahmen ==========

    private fun drawBlockFrame(canvas: Canvas, rect: RectF, color: Int, active: Boolean, u: Float) {
        val r = ZONE_RADIUS * u
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(color, 18) // 7%
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (active) 2.5f else 1.5f) * u
        paint.color = withAlpha(color, if (active) 230 else 204)
        canvas.drawRoundRect(rect, r, r, paint)
    }

    // ========== Stapel & Karten ==========

    private fun drawTalon(canvas: Canvas, pile: Pile, rect: RectF, zoneColor: Int, u: Float, v: Float) {
        val visible = if (pile === dragFrom) pile.cards.dropLast(kotlin.math.min(dragCount, pile.cards.size)) else pile.cards
        if (visible.isEmpty()) {
            drawDashedPlaceholder(canvas, rect, zoneColor, u)
            return
        }
        // 2 versetzte Rückseiten (Talon-Effekt wie in ZonesGameView)
        drawCardBack(
            canvas,
            RectF(rect.left + 4f * u, rect.top + 4f * v, rect.right + 4f * u, rect.bottom + 4f * v),
            highlighted = false, u, owner = pile.owner
        )
        val topCard = visible.lastOrNull()
        if (topCard != null && topCard.faceUp) {
            drawZoneCard(canvas, topCard, rect, highlighted = true, u)
        } else {
            drawCardBack(canvas, rect, highlighted = true, u, owner = pile.owner)
        }
        drawCountBadge(canvas, pile.cards.size, rect, zoneColor, u, v)
    }

    private fun drawWaste(canvas: Canvas, pile: Pile, rect: RectF, zoneColor: Int, u: Float, v: Float) {
        val visible = if (pile === dragFrom) pile.cards.dropLast(kotlin.math.min(dragCount, pile.cards.size)) else pile.cards
        if (visible.isEmpty()) {
            drawDashedPlaceholder(canvas, rect, zoneColor, u)
            return
        }
        if (visible.size > 1) {
            val back = visible[visible.size - 2]
            drawZoneCard(
                canvas, back,
                RectF(rect.left + 4f * u, rect.top + 4f * v, rect.right + 4f * u, rect.bottom + 4f * v),
                highlighted = false, u
            )
        }
        drawZoneCard(canvas, visible.last(), rect, highlighted = true, u)
    }

    private fun drawReserve(canvas: Canvas, pile: Pile, rect: RectF, u: Float, v: Float) {
        val visible = if (pile === dragFrom) pile.cards.dropLast(kotlin.math.min(dragCount, pile.cards.size)) else pile.cards
        if (visible.isEmpty()) {
            drawDashedPlaceholder(canvas, rect, ORANGE, u)
            return
        }
        drawCardBack(
            canvas,
            RectF(rect.left + 4f * u, rect.top + 4f * v, rect.right + 4f * u, rect.bottom + 4f * v),
            highlighted = false, u, owner = pile.owner
        )
        drawZoneCard(canvas, visible.last(), rect, highlighted = true, u)
        drawCountBadge(canvas, pile.cards.size, rect, ORANGE, u, v)
    }

    private fun drawZoneCard(canvas: Canvas, card: Card, rect: RectF, highlighted: Boolean, u: Float, upsideDown: Boolean = false) {
        paint.alpha = if (highlighted) 255 else 160
        if (card.faceUp) drawCardFace(canvas, card, rect, highlighted, u, upsideDown) else drawCardBack(canvas, rect, highlighted, u, upsideDown, card.owner)
        paint.alpha = 255
    }

    private fun drawCardBack(canvas: Canvas, rect: RectF, highlighted: Boolean, u: Float, upsideDown: Boolean = false, owner: Int = -1) {
        val r = CARD_RADIUS * u
        if (upsideDown) {
            canvas.save()
            canvas.rotate(180f, rect.centerX(), rect.centerY())
        }
        if (cardStyle == CardStyle.CLASSIC && owner >= 0) {
            val bmp = cardArt.bitmap(cardArt.backResourceKey(owner), rect.width(), rect.height())
            canvas.drawBitmap(bmp, null, rect, paint)
            if (upsideDown) canvas.restore()
            return
        }
        if (highlighted) drawCardShadow(canvas, rect, u)
        paint.style = Paint.Style.FILL
        paint.color = context.getColor(R.color.card_background_black)
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (highlighted) 2.5f else 1.5f) * u
        paint.color = if (highlighted) GOLD else Color.WHITE
        canvas.drawRoundRect(rect, r, r, paint)
        if (upsideDown) canvas.restore()
    }

    private fun drawCardFace(canvas: Canvas, card: Card, rect: RectF, highlighted: Boolean, u: Float, upsideDown: Boolean = false) {
        val r = CARD_RADIUS * u
        if (upsideDown) {
            canvas.save()
            canvas.rotate(180f, rect.centerX(), rect.centerY())
        }
        if (cardStyle == CardStyle.CLASSIC) {
            val bmp = cardArt.bitmap(card, rect.width(), rect.height())
            canvas.drawBitmap(bmp, null, rect, paint)
            if (highlighted) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.5f * u
                paint.color = GOLD
                canvas.drawRoundRect(rect, r, r, paint)
            }
            if (upsideDown) canvas.restore()
            return
        }
        if (highlighted) drawCardShadow(canvas, rect, u)
        paint.style = Paint.Style.FILL
        paint.color = context.getColor(R.color.card_face_up)
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (highlighted) 2.5f else 1.5f) * u
        paint.color = if (highlighted) GOLD else withAlpha(INK, 140)
        canvas.drawRoundRect(rect, r, r, paint)

        val textColor = context.getColor(
            if (card.suit.isRed) R.color.card_text_red else R.color.card_text_black
        )
        val w = rect.width()
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.LEFT
        paint.color = textColor
        paint.textSize = w * 0.38f
        val padX = w * 0.08f
        val baselineRank = rect.top + w * 0.38f - paint.descent()
        canvas.drawText(card.rankText, rect.left + padX, baselineRank, paint)
        paint.textSize = w * 0.40f
        val baselineSuit = rect.top + w * 0.38f + w * 0.42f
        canvas.drawText(card.suit.symbol, rect.left + padX, baselineSuit, paint)
        if (upsideDown) canvas.restore()
    }

    private fun drawCardShadow(canvas: Canvas, rect: RectF, u: Float) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(60, 0, 0, 0)
        canvas.drawRoundRect(
            RectF(rect.left + 2f * u, rect.top + 3f * u, rect.right + 2f * u, rect.bottom + 3f * u),
            CARD_RADIUS * u, CARD_RADIUS * u, paint
        )
    }

    /** Zähler-Badge in der unteren rechten Ecke der Karte (innen), damit der
     *  knapp umrahmte Block nicht verlassen wird. */
    private fun drawCountBadge(canvas: Canvas, count: Int, cardRect: RectF, zoneColor: Int, u: Float, v: Float) {
        val r = kotlin.math.min(10f * u, blockCardW * 0.28f)
        val cx = cardRect.right - r
        val cy = cardRect.bottom - r
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = zoneColor
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.FILL
        paint.color = zoneColor
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = r * 1.2f
        val baseline = cy - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(count.toString(), cx, baseline, paint)
    }

    private fun drawDashedPlaceholder(canvas: Canvas, rect: RectF, color: Int, u: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = withAlpha(color, 179)
        paint.pathEffect = DashPathEffect(floatArrayOf(4f * u, 3f * u), 0f)
        canvas.drawRoundRect(rect, CARD_RADIUS * u, CARD_RADIUS * u, paint)
        paint.pathEffect = null
    }

    // ========== Touch ==========

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (timerStartMs == 0L) timerStartMs = SystemClock.elapsedRealtime()
    }

    private fun inputAllowed(): Boolean {
        val g = game ?: return false
        return (localPlayer == null || g.currentPlayer == localPlayer) &&
            !(g.vsAi && g.currentPlayer == 1)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchStart.set(x, y)
                moved = false
                val gOver = game?.let { it.isGameOver() || it.isBlocked() } == true
                downOnBack = !gOver && backRect.contains(x, y)
                downOnSettings = !gOver && !downOnBack && settingsRect.contains(x, y)
                downOnUndo = !gOver && !downOnBack && !downOnSettings && undoFabRect.contains(x, y)
                if (!downOnBack && !downOnSettings && !downOnUndo && !gOver && inputAllowed()) {
                    val g = game ?: return true
                    // Karten greifen: im Tableau jede Karte, sonst nur die oberste
                    run {
                        // Kartenfolge greifen: im Tableau jede Karte, sonst nur die oberste
                        val pile = g.allPiles.firstOrNull { p ->
                            g.isSource(p) &&
                                (if (p.type == PileType.TABLEAU) hitCardIndex(p, x, y) >= 0
                                else baseRectOf(p)?.contains(x, y) == true)
                        }
                        if (pile != null) {
                            val index = if (pile.type == PileType.TABLEAU) hitCardIndex(pile, x, y)
                                else pile.cards.lastIndex
                            val count = when {
                                pile.type != PileType.TABLEAU -> 1
                                !g.rules.sequenceMovesEnabled ->
                                    if (index == pile.cards.lastIndex) 1 else 0
                                g.isRun(pile, index) -> pile.cards.size - index
                                index == pile.cards.lastIndex -> 1
                                else -> 0
                            }
                            if (count > 0) {
                                val rect = if (pile.type == PileType.TABLEAU) tableauCardRect(pile, index)!!
                                    else baseRectOf(pile)!!
                                grabOffset.set(x - rect.left, y - rect.top)
                                dragPos.set(rect.left, rect.top)
                                dragFrom = pile
                                dragCount = count
                                dragW = CARD_W * scaleU
                                dragH = CARD_H * scaleV
                            }
                        }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!moved &&
                    (abs(x - touchStart.x) > touchSlop || abs(y - touchStart.y) > touchSlop)
                ) moved = true
                if (dragFrom != null) {
                    dragPos.set(x - grabOffset.x, y - grabOffset.y)
                }
            }
            MotionEvent.ACTION_UP -> {
                when {
                    game?.let { it.isGameOver() || it.isBlocked() } == true ->
                        handleEndScreenTap(x, y)
                    downOnBack && backRect.contains(x, y) -> onBackClick?.invoke()
                    downOnSettings && settingsRect.contains(x, y) -> onSettingsClick?.invoke()
                    downOnUndo && undoFabRect.contains(x, y) &&
                        undoFabRect.contains(touchStart.x, touchStart.y) -> onUndoClick?.invoke()
                    else -> {
                        val g = game
                        val from = dragFrom
                        if (g != null && from != null) {
                            if (false) {
                            } else {
                                // Drop: Ziel = Stapel, in dessen belegtem Gebiet die Mitte der gezogenen Karte liegt
                                val cx = dragPos.x + dragW / 2f
                                val cy = dragPos.y + dragH / 2f
                                val start = from.cards.size - dragCount
                                val target = g.allPiles
                                    .filter { it !== from && pileAreaRect(it)?.contains(cx, cy) == true }
                                    .firstOrNull {
                                        if (dragCount > 1) g.canMoveSequence(from, start, it)
                                        else g.canMove(from, it)
                                    }
                                if (target != null) {
                                    val ok = if (dragCount > 1) g.moveSequence(from, start, target)
                                    else g.move(from, target)
                                    if (ok) {
                                        onLocalAction?.invoke()
                                        onAfterAction?.invoke()
                                    }
                                }
                            }
                        } else if (g != null) {
                            if (inputAllowed()) {
                                // Tap auf den Talon: oberste Karte aufdecken / Ablage auffüllen
                                val hand = g.hands[g.currentPlayer]
                                val rect = baseRectOf(hand)
                                if (rect != null && rect.contains(x, y) &&
                                    rect.contains(touchStart.x, touchStart.y)
                                ) {
                                    if (false) {
                                    } else {
                                        val before = g.currentPlayer to (hand.cards.size to hand.top?.faceUp)
                                        g.tapHand(hand)
                                        val after = g.currentPlayer to (hand.cards.size to hand.top?.faceUp)
                                        if (before != after) {
                                            onLocalAction?.invoke()
                                            onAfterAction?.invoke()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                dragFrom = null
                dragCount = 1
                downOnBack = false
                downOnSettings = false
                downOnUndo = false
            }
            MotionEvent.ACTION_CANCEL -> {
                dragFrom = null
                dragCount = 1
                downOnBack = false
                downOnSettings = false
                downOnUndo = false
            }
        }
        invalidate()
        return true
    }

    private fun handleEndScreenTap(x: Float, y: Float) {
        val g = game ?: return
        fun inside(rect: RectF) =
            rect.contains(x, y) && rect.contains(touchStart.x, touchStart.y)
        when {
            inside(endScreen.newGameRect) -> {
                onGameEnd?.invoke(g.winner)
                when (localPlayer) {
                    null -> g.newGame()
                    0 -> {
                        g.newGame()
                        onLocalAction?.invoke()
                    }
                    else -> onRestartRequest?.invoke()
                }
                onAfterAction?.invoke()
            }
            inside(endScreen.menuRect) -> {
                onGameEnd?.invoke(g.winner)
                onEndToMenu?.invoke()
            }
        }
    }

    override fun performClick(): Boolean {
        onSettingsClick?.invoke()
        return super.performClick()
    }

    // ========== Layout-Helper ==========

    /** Basis-Rechteck (oberste Karte / Slot) eines Stapels im Extra-Layout.
     *  Nutzt dieselben Slot-Helfer wie das Zeichnen, damit Trefferflächen
     *  und Darstellung immer identisch sind. */
    private fun baseRectOf(pile: Pile): RectF? {
        val g = game ?: return null
        return when {
            // Block 4 (oben links): Gegner-Stapel
            pile === g.hands[1] -> stacksSlotRect(block4Rect, 0)
            pile === g.wastes[1] -> stacksSlotRect(block4Rect, 1)
            pile === g.reserves[1] -> stacksSlotRect(block4Rect, 2)
            // Block 2 (unten rechts): eigene Stapel
            pile === g.hands[0] -> stacksSlotRect(block2Rect, 0)
            pile === g.wastes[0] -> stacksSlotRect(block2Rect, 1)
            pile === g.reserves[0] -> stacksSlotRect(block2Rect, 2)
            else -> {
                val fi = g.foundations.indexOf(pile)
                when {
                    // Block 1 (unten links): Familien 0-3
                    fi in 0..3 -> familiesSlotRect(block1Rect, fi)
                    // Block 3 (oben rechts): Familien 4-7
                    fi in 4..7 -> familiesSlotRect(block3Rect, fi - 4)
                    else -> {
                        // Häuser (Mitte)
                        val ti = g.tableau.indexOf(pile)
                        if (ti in 0..7) houseColumnRect(ti) else null
                    }
                }
            }
        }
    }

    /**
     * Rechteck der Karte [index] in einer Auslagereihe (mit Fächer-Offset).
     * In der Extra-Layout-Mitte fächern alle 8 Häuser nach unten.
     */
    private fun tableauCardRect(pile: Pile, index: Int): RectF? {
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
    private fun hitCardIndex(pile: Pile, x: Float, y: Float): Int {
        val base = baseRectOf(pile) ?: return -1
        if (x < base.left || x > base.right) return -1
        if (pile.cards.isEmpty()) return -1
        for (i in pile.cards.lastIndex downTo 0) {
            val r = tableauCardRect(pile, i) ?: continue
            if (r.contains(x, y)) return i
        }
        return -1
    }

    /**
     * Gesamtes belegtes Gebiet eines Stapels (inkl. Fächer-Überhang), für Drop-Hit-Testing.
     */


    /**

     * Nur Debug-Builds: Zeichnet während eines Drags für jeden Ziel-Stapel das

     * exakte Rechteck, das beim Loslassen getestet wird ([pileAreaRect]).

     * Grün = Stapel, der den Zug aktuell annimmt, Rot = genug Überlappung, aber

     * ungültiger Zug, Gelb = etwas Überlappung, unter dem Schwellwert, Cyan = keine

     * Überlappung. Dazu das Rechteck der gezogenen Karte und die maximale

     * Überlappung in Prozent.

     */

    private fun drawDebugDropZones(canvas: Canvas) {

        val g = game ?: return

        val from = dragFrom ?: return

        val start = from.cards.size - dragCount

        val target = g.allPiles

            .filter { it !== from }

            .filter { p -> (pileAreaRect(p)?.let { dropOverlap(it) } ?: 0f) >= DROP_OVERLAP_FRACTION }

            .firstOrNull { p ->

                if (dragCount > 1) g.canMoveSequence(from, start, p) else g.canMove(from, p)

            }

        val overlaps = g.allPiles.filter { it !== from }.mapNotNull { p ->

            pileAreaRect(p)?.let { p to it }

        }

        val best = overlaps.map { (_, area) -> dropOverlap(area) }.maxOrNull() ?: 0f

        for ((p, r) in overlaps) {

            val ov = dropOverlap(r)

            val isTarget = p === target

            val color = when {

                isTarget -> Color.GREEN

                ov >= DROP_OVERLAP_FRACTION -> Color.RED

                ov > 0f -> Color.YELLOW

                else -> Color.CYAN

            }

            paint.style = Paint.Style.FILL

            paint.color = color

            paint.alpha = if (isTarget) 80 else 40

            canvas.drawRect(r, paint)

            paint.alpha = 255

            paint.style = Paint.Style.STROKE

            paint.strokeWidth = if (isTarget) 6f else 4f

            paint.pathEffect = if (isTarget) null else DashPathEffect(floatArrayOf(8f, 5f), 0f)

            canvas.drawRect(r, paint)

            paint.pathEffect = null

        }

        paint.style = Paint.Style.STROKE

        paint.strokeWidth = 2f

        paint.color = Color.WHITE

        paint.pathEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f)

        canvas.drawRect(dragRect(), paint)

        paint.pathEffect = null

        if (best > 0f) {

            paint.style = Paint.Style.FILL

            paint.color = INK

            paint.textAlign = Paint.Align.LEFT

            paint.textSize = 13f * scaleU

            canvas.drawText("${(best * 100).toInt()} %", dragPos.x, dragPos.y - 6f, paint)

        }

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

    private fun pileAreaRect(pile: Pile): RectF? {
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

    /** True, wenn der Stapel zur Gegner-Zone (Block 4) gehört. */
    private fun isOpponentPile(pile: Pile?): Boolean {
        val g = game ?: return false
        if (pile == null) return false
        return pile === g.hands[1] || pile === g.wastes[1] || pile === g.reserves[1] ||
            (pile.type == PileType.TABLEAU && false) // Tableau ist gemeinsam in der Mitte
    }

    /** True, wenn der Stapel zur Spieler-Zone (Block 2) gehört. */
    private fun isPlayerPile(pile: Pile?): Boolean {
        val g = game ?: return false
        if (pile == null) return false
        return pile === g.hands[0] || pile === g.wastes[0] || pile === g.reserves[0]
    }
}
