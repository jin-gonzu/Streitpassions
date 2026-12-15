package com.example.streitpatience

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import kotlin.math.min

/**
 * Gemeinsame Basis der beiden Extra-Layouts (Issue #27, Aufraeumarbeiten):
 * [ExtraGameView] (Haeuser als Spalten nebeneinander in der Mitte) und
 * [ExtraVerticalGameView] (Haeuser als Zeilen untereinander, engere Karten-
 * Luecken in den Bloecken).
 *
 * Beide Views teilen sich ueber die gemeinsame Basis [BaseGameView] die
 * HUD-Leiste, die Karten-Zeichnung, das komplette Touch-/Drop-Skelett, den
 * „Stopp!“-Ruf und den End-Screen; diese Klasse ergänzt die Block-Geometrie
 * und -Zeichnung. Die Unterklassen liefern nur noch die layout-spezifische
 * Geometrie ([houseSlotRect], [tableauCardRect], [drawHousesArea]) bzw.
 * eigene Hooks ([hitCardIndex], [pileAreaRect]).
 */
abstract class ExtraBaseGameView(context: Context) : BaseGameView(context) {

    /** Referenz auf das laufende Spiel (wird von MainActivity gesetzt). */
    public override var game: Game? = null

    /** startedAtMs der Partie, die zuletzt für den HUD-Timer maßgeblich war. */
    private var lastGameStartMs = 0L

    // ========== Layout-Rechtecke ==========

    private val hudRect = RectF()
    private val topRowRect = RectF()  // Obere Reihe mit Block 3 und 4
    protected val housesRect = RectF()   // Häuser-Mitte
    private val bottomRowRect = RectF() // Untere Reihe mit Block 1 und 2
    protected val actionsRect = RectF()  // Aktionsleiste

    // Block-Rechtecke (Rahmen umschließen die Karten nur mit kleinem Rand)
    protected val block4Rect = RectF()  // oben links: Gegner-Stapel (35er, Ablage, 13er)
    protected val block3Rect = RectF()  // oben rechts: Familien 4-7
    protected val block1Rect = RectF()  // unten links: Familien 0-3
    protected val block2Rect = RectF()  // unten rechts: eigene Stapel

    /** Einheitliche Kartengröße in den Blöcken (aus der Zeilenbreite berechnet). */
    protected var blockCardW = 0f
    protected var blockCardH = 0f

    /** Kartengröße der Häuser-Karten (aus der Häuser-Fläche berechnet). */
    protected var houseCardW = 0f
    protected var houseCardH = 0f

    companion object {
        // Farben: BLUE = Block 4, GREEN = Block 2, ORANGE = Block 3, PURPLE = Block 1
        private val BLUE = Color.parseColor("#2A9AF0")   // Gegner-Stapel (Block 4)
        private val GREEN = Color.parseColor("#3AA475")   // Eigene Stapel (Block 2)
        private val ORANGE = Color.parseColor("#FA500F")  // Familien Block 3
        private val PURPLE = Color.parseColor("#9B59B6")  // Familien Block 1

        // Vertikale Abschnitte (Block-Reihen und Häuser werden dynamisch berechnet)
        private const val GAP_AFTER_TOP = 8f
        private const val GAP_AFTER_HOUSES = 8f

        /** Anteil (0..1) der gezogenen Karte, der über einem Stapel liegen muss,
         *  damit der Drop zählt – statt nur des exakten Mittelpunkts. */
        private const val DROP_OVERLAP_FRACTION = 0.2f
    }

    // ========== Layout-spezifische Erweiterungspunkte ==========

    /** Mitte: Timer – bei neuer Partie neu starten (Issue #16, wie in
     *  ZonesGameView und GameView; Issue #29: konsistent in allen vier
     *  Layouts): newGame() setzt game.startedAtMs zurück; die HUD-Uhr darf
     *  nicht über Partien hinweg weiterlaufen. */
    override fun onHudTimer() {
        game?.let { g ->
            if (g.startedAtMs != lastGameStartMs) {
                lastGameStartMs = g.startedAtMs
                timerStartMs = SystemClock.elapsedRealtime()
            }
        }
    }

    /** Faktor der Karten-Lücken in den Blöcken: Das Senkrecht-Layout nutzt
     *  engere Lücken (0.75) für größere Karten. */
    protected open val blockCardGapFactor: Float = 1f

    /** Basis-Slot des Häuser-Stapels [index] (0..7) – Spalten- oder Zeilen-Anordnung. */
    protected abstract fun houseSlotRect(index: Int): RectF

    /** Zeichnet die Häuser-Mitte; die Fächer-Richtung ist layout-spezifisch. */
    protected abstract fun drawHousesArea(canvas: Canvas, rect: RectF, u: Float, v: Float)

    /** Zeichnet die Aktionsleiste (Issue #29b: nur noch der Klopfen-Button der
     *  unteren Interaktionszeile; das Shading zeichnet die Basis davor). */
    protected open fun drawActionsBar(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        // Untere Interaktionszeile (Issue #29b): einziger Button „Klopfen“
        // („Stopp!“-Ruf, Issue #23) – immer sichtbar; desaturiert, solange der
        // lokale Spieler keinen offenen Stopp-Anspruch einlösen darf.
        drawKnockPill(canvas, rect, u, isStoppClaimable() && stoppClaimAllowed())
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
        val cardGap = CARD_GAP * blockCardGapFactor * u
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

        // Zeichne alle Bereiche
        drawHud(canvas, hudRect, u, v)

        val current = game?.currentPlayer ?: -1

        // Obere Reihe: Block 4 (links) und Block 3 (rechts)
        drawTopRow(canvas, u, v, current)

        // Mitte: alle 8 Häuser
        drawHousesArea(canvas, housesRect, u, v)

        // Untere Reihe: Block 1 (links) und Block 2 (rechts)
        drawBottomRow(canvas, u, v, current)

        // Gegnerzug-Hervorhebung: Start-/Zielfeld des letzten gegnerischen Zuges
        drawOpponentMoveHighlight(canvas, u)

        // Untere Interaktionszeile (Issue #29b): transparenter Hintergrund mit
        // leichter Schattierung (Basis-Helfer), darin die Aktionsleiste.
        drawActionsShading(canvas, actionsRect)

        // Aktionsleiste
        drawActionsBar(canvas, actionsRect, u, v)

        // Debug-Builds: während des Drags die exakten Drop-Zonen einblenden
        if (BuildConfig.DEBUG) drawDebugDropZones(canvas)

        // Gezogene Karte(n) als Geist oben aufzeichnen
        drawDraggedCards(canvas, u, v)

        // 13er-Stapel-Inspektion (Issue #41): über allem außer dem End-Screen
        drawReserveInspectOverlay(canvas)

        // End-Screen-Overlay (Issue #25: isGameOver() deckt das Blockade-Ende
        // isDraw ab; eine Blockade kann im laufenden Spiel nicht bestehen).
        drawEndScreenOverlay(canvas)
    }

    // ========== Obere Reihe: Block 4 + Block 3 ==========

    private fun drawTopRow(canvas: Canvas, u: Float, v: Float, currentPlayer: Int) {
        // Block 4: Gegner-Stapel (BLUE)
        drawZoneFrame(canvas, block4Rect, BLUE, currentPlayer == 1, u)
        drawStacksBlock(canvas, block4Rect, u, v, isOpponent = true)

        // Block 3: Familien (ORANGE)
        drawZoneFrame(canvas, block3Rect, ORANGE, active = false, u)
        drawFamiliesBlock(canvas, block3Rect, u, v, blockIndex = 3)
    }

    // ========== Untere Reihe: Block 1 + Block 2 ==========

    private fun drawBottomRow(canvas: Canvas, u: Float, v: Float, currentPlayer: Int) {
        // Block 1: Familien (PURPLE)
        drawZoneFrame(canvas, block1Rect, PURPLE, active = false, u)
        drawFamiliesBlock(canvas, block1Rect, u, v, blockIndex = 1)

        // Block 2: Eigene Stapel (GREEN)
        drawZoneFrame(canvas, block2Rect, GREEN, currentPlayer == 0, u)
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

    /** Zähler-Badge in der unteren rechten Ecke der Karte (innen), damit der
     *  knapp umrahmte Block nicht verlassen wird. */
    override fun drawCountBadge(
        canvas: Canvas, count: Int, cardRect: RectF, zoneColor: Int, u: Float, v: Float,
        badgeAbove: Boolean
    ) {
        val r = min(10f * u, blockCardW * 0.28f)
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

    // ========== Debug: Drop-Zonen ==========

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

    override fun performClick(): Boolean {
        onSettingsClick?.invoke()
        return super.performClick()
    }

    // ========== Layout-Helper ==========

    /** Basis-Rechteck (oberste Karte / Slot) eines Stapels im Extra-Layout.
     *  Nutzt dieselben Slot-Helfer wie das Zeichnen, damit Trefferflächen
     *  und Darstellung immer identisch sind. */
    override fun baseRectOf(pile: Pile): RectF? {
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
                        if (ti in 0..7) houseSlotRect(ti) else null
                    }
                }
            }
        }
    }
}
