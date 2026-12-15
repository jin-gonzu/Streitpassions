package com.example.streitpatience

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock

/**
 * Zonen-Layout (zweites Layout, über LayoutMode.ZONES wählbar).
 *
 * Design siehe Mockup-SVG (Referenzgröße 320 x 448): Alle Maße werden proportional
 * aus der View-Größe skaliert (u = width / 320, v = height / 448).
 *
 * Aufbau von oben nach unten (Mockup-y-Koordinaten):
 * 1. HUD-Leiste (0..38): Zurück-Pfeil (←) und Settings-Zahnrad (⚙) links
 *    (wie in der EXTRA-Referenz, Issue #29), Timer mittig, Zugstatus rechts, Trennlinie unten
 * 2. Computer-Zone (58..182, blau #2A9AF0): oben am Rand Talon (Badge), Ablage,
 *    Dreizehner (Reserve); unten am Rand 4 Auslagereihen (Fächer nach oben)
 * 3. Ass-Stapel (190..298, orange #FA500F): 8 Slots 2x4 (Slot = Kartengröße 40x46),
 *    belegt = Karte, leer = gestrichelt
 * 4. Spieler-Zone (304..416, grün #3AA475, aktiv = Rahmen 2.5 statt 1.5):
 *    gespiegelt – 4 Auslagereihen oben, unten am Rand Reserve, Ablage, Talon (Badge)
 * 5. Aktionsleiste (416..464, Issue #29b): transparent mit leichter Schattierung,
 *    einziger Button „Klopfen“ („Stopp!“-Ruf, Issue #22/#23) über die volle
 *    Breite – sichtbar, solange ein Stopp-Anspruch offen ist. Der Rückgängig-FAB
 *    ist entfallen (Owner-Vorgabe „nur ein Button“; die Undo-Funktionalität in
 *    Game.undo() bleibt erhalten).
 *
 * Alle Karten sind überall gleich groß (CARD_W x CARD_H).
 *
 * Perspektive: Unten liegt immer die Zone des lokalen Spielers (bottomPlayer) –
 * im Multiplayer als Gast (localPlayer == 1) also die eigene Zone unten, die des
 * Gegners oben, der HUD-Zugstatus aus eigener Sicht (analog GameView.mirrorLayout).
 *
 * HUD, Karten-Zeichnung, Touch-/Drop-Logik, „Stopp!“-Ruf und End-Screen liegen
 * in der gemeinsamen Basis [BaseGameView]; diese Klasse liefert die Zonen-Geometrie
 * und die Zonen-spezifischen HUD-Hooks.
 */
class ZonesGameView(context: Context) : BaseGameView(context) {

    init {
        // Accessibility (Issue #13): View selbst beschreiben – Interaktionselemente
        // (HUD-Symbole, FAB, „Stopp!“-Ruf) sind Teil der Zeichnung und werden
        // ausschließlich über den Touch-Pfad in onTouchEvent() bedient.
        contentDescription = "Streitpatience-Spielfeld im Zonen-Layout"
    }

    // ========== Zonen-Rechtecke (Mockup-Abschnitte) ==========

    private val hudRect = RectF()
    private val computerRect = RectF()
    private val acesRect = RectF()
    private val playerRect = RectF()

    /** startedAtMs der Partie, die zuletzt für den HUD-Timer maßgeblich war. */
    private var lastGameStartMs = 0L

    /** Referenz auf das laufende Spiel (wird von MainActivity gesetzt). */
    public override var game: Game? = null

    /** Spieler, dessen Zone unten (grün) liegt: im Multiplayer der lokale
     *  Spieler, sonst Spieler 0 (Hotseat / gegen die KI). */
    private val bottomPlayer: Int
        get() = if (localPlayer == 1) 1 else 0

    /** Spieler der oberen (blauen) Zone – im Multiplayer der Gegner. */
    private val topPlayer: Int
        get() = 1 - bottomPlayer

    /** Erster Tableau-Index der vier Auslagereihen von Spieler [player]. */
    private fun tableauBase(player: Int): Int =
        if (player == 1) 0 else TABLEAU_COLUMNS

    companion object {
        // Farben aus dem Design-Mockup
        private val BLUE = Color.parseColor("#2A9AF0")    // Computer-Zone
        private val ORANGE = Color.parseColor("#FA500F")  // Ass-Stapel Mitte
        private val GREEN = Color.parseColor("#3AA475")   // Spieler-Zone

        // Vertikale Abschnitte (Mockup-Einheiten)
        private const val COMPUTER_H = 124f
        private const val GAP_AFTER_COMPUTER = 8f
        private const val ACES_H = 108f
        private const val GAP_AFTER_ACES = 6f
        private const val PLAYER_H = 112f

        private const val TABLEAU_COLUMNS = 4

        /** y-Position der Stapel in der Spieler-Zone: am unteren Rand der Zone. */
        private const val PLAYER_STACK_RELY = PLAYER_H - CARD_H - ZONE_PAD
        /** y-Position der Auslagereihen in der Computer-Zone: am unteren Rand der Zone
         *  (die 4 Spalten fächern von dort nach oben, die Stapel sitzen am oberen Rand). */
        private const val COMPUTER_TABLEAU_RELY = COMPUTER_H - CARD_H - ZONE_PAD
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

        // Heller Hintergrund wie im Mockup
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawRect(0f, 0f, w, h, paint)

        val m = ZONE_MARGIN * u
        hudRect.set(0f, 0f, w, HUD_H * v)
        computerRect.set(
            m, hudRect.bottom + GAP_AFTER_HUD * v, w - m,
            hudRect.bottom + (GAP_AFTER_HUD + COMPUTER_H) * v
        )
        acesRect.set(
            m, computerRect.bottom + GAP_AFTER_COMPUTER * v, w - m,
            computerRect.bottom + (GAP_AFTER_COMPUTER + ACES_H) * v
        )
        playerRect.set(
            m, acesRect.bottom + GAP_AFTER_ACES * v, w - m,
            acesRect.bottom + (GAP_AFTER_ACES + PLAYER_H) * v
        )
        val hud = hudRect
        val computer = computerRect
        val aces = acesRect
        val player = playerRect
        val actions = RectF(0f, player.bottom, w, h)

        drawHud(canvas, hud, u, v)

        // Aktive Zone = Zone des Spielers am Zug (unten = lokaler Spieler)
        val g = game
        val computerActive = g?.currentPlayer == topPlayer
        val playerActive = g?.currentPlayer == bottomPlayer

        drawZoneFrame(canvas, computer, BLUE, computerActive, u)
        drawComputerZone(canvas, computer, u, v)
        drawZoneFrame(canvas, aces, ORANGE, active = false, u)
        drawAcesZone(canvas, aces, u, v)
        drawZoneFrame(canvas, player, GREEN, playerActive, u)
        drawPlayerZone(canvas, player, u, v)
        // Gegnerzug-Hervorhebung: Start-/Zielfeld des letzten gegnerischen Zuges
        drawOpponentMoveHighlight(canvas, u)
        drawActionsBar(canvas, actions, u, v)

        // Gezogene Karte(n) als Geist oben aufzeichnen (Computer-Zone kopfüber)
        drawDraggedCards(canvas, u, v) { isTopZonePile(it) }

        // 13er-Stapel-Inspektion (Issue #41): über allem außer dem End-Screen
        drawReserveInspectOverlay(canvas)

        // End-Screen-Overlay (Issue #4): Ergebnis, Statistik und Buttons über allem.
        // Issue #25: isGameOver() deckt das Blockade-Ende (isDraw) ab – die teure
        // Live-Prüfung isBlocked() ist redundant: Eine Blockade entsteht nur durch
        // Züge selbst, und deren checkWinner() setzt isDraw; im laufenden Spiel
        // (winner == null && !isDraw) ist isBlocked() folglich immer falsch.
        drawEndScreenOverlay(canvas)
    }

    // ========== HUD-Hooks der Basis ==========

    /** Mitte: Timer – bei neuer Partie neu starten (Issue #16): newGame()
     *  setzt game.startedAtMs zurück; die HUD-Uhr darf nicht über Partien
     *  hinweg weiterlaufen. */
    override fun onHudTimer() {
        game?.let { g ->
            if (g.startedAtMs != lastGameStartMs) {
                lastGameStartMs = g.startedAtMs
                timerStartMs = SystemClock.elapsedRealtime()
            }
        }
    }

    /** Rechts: Zugstatus (aus Sicht des lokalen Spielers). Nach claimStopp()
     *  ist currentPlayer der Rufende – der Hinweis nennt den Säumigen, der den
     *  Pflichtzug übersehen hat (Issue #27). */
    override fun drawHudStatus(canvas: Canvas, rect: RectF, g: Game, u: Float) {
        val playerTurn = g.currentPlayer == bottomPlayer
        // Issue #17: Im KI-Zug zeigt der Status die gewählte Schwierigkeit
        val statusText = when {
            g.stoppHint ->
                "Stopp! ${playerNames[g.stoppOffender ?: g.currentPlayer]} muss den Pflichtzug ausführen"
            playerTurn -> context.getString(R.string.zone_turn_player)
            g.vsAi -> context.getString(R.string.zone_turn_computer_difficulty, aiDifficultyLabel())
            else -> context.getString(R.string.zone_turn_opponent)
        }
        paint.textAlign = Paint.Align.RIGHT
        paint.textSize = 11f * u
        paint.color = if (g.stoppHint) Color.rgb(165, 32, 40) else withAlpha(INK, 191) // Stopp / 75 %
        canvas.drawText(
            statusText, rect.right - 22f * u,
            rect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
        )
    }

    /** Nächste Timer-Aktualisierung nur anstoßen, solange eine Partie läuft
     *  (Issue #16) – keine Dauerninvalidierung im End-Screen oder ohne Spiel;
     *  dort friert die Anzeige bzw. aktualisieren allein die Touch-Events. */
    override fun scheduleHudInvalidation(g: Game?) {
        if (g != null && !g.isGameOver()) postInvalidateDelayed(1000)
    }

    // ========== Computer-Zone (oben, blau) ==========

    /**
     * Obere Zone (blau): 7 Kartenspalten (40u + 4u Lücke) von links nach rechts:
     * Talon (mit Badge), Ablage, Dreizehner-Stapel (Reserve, offene Karte + Badge),
     * dann 4 Auslagereihen (Fächer nach unten) – im Multiplayer die des Gegners.
     */
    private fun drawComputerZone(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        val g = game ?: return
        val p = topPlayer
        drawTalon(canvas, g.hands[p], cardRect(rect, 0, ZONE_PAD, u, v), BLUE, u, v, upsideDown = true)
        drawWaste(canvas, g.wastes[p], cardRect(rect, 1, ZONE_PAD, u, v), BLUE, u, v, upsideDown = true)
        drawReserve(canvas, g.reserves[p], cardRect(rect, 2, ZONE_PAD, u, v), u, v, upsideDown = true)
        for (i in 0 until TABLEAU_COLUMNS) {
            drawTableauColumn(canvas, g.tableau[tableauBase(p) + i], cardRect(rect, 3 + i, COMPUTER_TABLEAU_RELY, u, v), BLUE, u, v, fanUp = true, upsideDown = true)
        }
    }

    // ========== Ass-Stapel (Mitte, orange) ==========

    /**
     * Ass-Stapel: 8 Slots als 2x4, zentriert. Slot = Kartengröße (40x46), Lücke 32u/10v.
     * Belegt = Karte offen, leer = gestrichelt.
     */
    private fun drawAcesZone(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        val g = game
        for (i in 0 until 8) {
            val slot = acesSlotRect(i) ?: continue
            val pile = g?.foundations?.getOrNull(i)
            if (pile != null && pile.cards.isNotEmpty()) {
                drawZoneCard(canvas, pile.top!!, slot, highlighted = true, u)
            } else {
                drawDashedPlaceholder(canvas, slot, ORANGE, u)
            }
        }
    }

    /** Slot-Rechteck des Ass-Stapels (Index 0..7) im aktuellen Layout. */
    private fun acesSlotRect(i: Int): RectF? {
        val u = scaleU
        val v = scaleV
        val gapX = 32f * u
        val gapY = 10f * v
        val blockW = (4 * CARD_W + 3 * 32f) * u
        val blockH = 2 * CARD_H * v + gapY
        if (blockW > acesRect.width() || blockH > acesRect.height()) return null
        val startX = acesRect.left + (acesRect.width() - blockW) / 2f
        val startY = acesRect.top + (acesRect.height() - blockH) / 2f
        val col = i % 4
        val row = i / 4
        val x = startX + col * (CARD_W * u + gapX)
        val y = startY + row * (CARD_H * v + gapY)
        return RectF(x, y, x + CARD_W * u, y + CARD_H * v)
    }

    // ========== Spieler-Zone (unten, grün) ==========

    /**
     * Untere Zone (grün, gespiegelt zur oberen): links 4 Auslagereihen
     * (Fächer nach unten, oberste Karte unten hervorgehoben), rechts am unteren
     * Zonenrand Dreizehner-Stapel (Reserve), Ablage und Talon (mit Badge) –
     * im Multiplayer die Stapel des lokalen Spielers.
     */
    private fun drawPlayerZone(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        val g = game ?: return
        val p = bottomPlayer
        for (i in 0 until TABLEAU_COLUMNS) {
            drawTableauColumn(canvas, g.tableau[tableauBase(p) + i], cardRect(rect, i, 8f, u, v), GREEN, u, v, fanUp = false)
        }
        drawReserve(canvas, g.reserves[p], cardRect(rect, 4, PLAYER_STACK_RELY, u, v), u, v, badgeAbove = true)
        drawWaste(canvas, g.wastes[p], cardRect(rect, 5, PLAYER_STACK_RELY, u, v), GREEN, u, v)
        drawTalon(canvas, g.hands[p], cardRect(rect, 6, PLAYER_STACK_RELY, u, v), GREEN, u, v, badgeAbove = true)
    }

    /**
     * Karte/Slot an Spaltenindex [index] (0..6) innerhalb der Zone:
     * x = ZONE_PAD + index*(CARD_W+CARD_GAP), y = [relY], Größe CARD_W x CARD_H.
     */
    private fun cardRect(rect: RectF, index: Int, relY: Float, u: Float, v: Float): RectF {
        val x = rect.left + (ZONE_PAD + index * (CARD_W + CARD_GAP)) * u
        val y = rect.top + relY * v
        return RectF(x, y, x + CARD_W * u, y + CARD_H * v)
    }

    /**
     * Eine Auslagereihe: Karten fächern mit konstantem Schritt (FAN_STEP in v,
     * ~30 % der Kartenhöhe); die oberste Karte liegt unten und ist hervorgehoben.
     * In beiden Zonen identisch (vgl. Mockup); Reihen der oberen Zone fächern
     * nach oben und stehen kopfüber.
     */
    private fun drawTableauColumn(canvas: Canvas, pile: Pile, rect: RectF, zoneColor: Int, u: Float, v: Float, fanUp: Boolean = false, upsideDown: Boolean = false) {
        if (pile.cards.isEmpty()) {
            drawDashedPlaceholder(canvas, rect, zoneColor, u)
            return
        }
        val cardH = rect.height()
        val step = FAN_STEP * v
        // Während des Drags werden die obersten dragCount Karten als Geist gezeichnet
        val visibleCount = if (pile === dragFrom) pile.cards.size - dragCount else pile.cards.size
        for (i in 0 until visibleCount.coerceAtLeast(0)) {
            val isTop = i == visibleCount - 1
            val y = if (fanUp) rect.bottom - cardH - i * step else rect.top + i * step
            drawZoneCard(canvas, pile.cards[i], RectF(rect.left, y, rect.right, y + cardH), isTop, u, upsideDown)
        }
    }

    // ========== Aktionsleiste (unten) ==========

    /** Untere Interaktionszeile (Issue #29b): Schattierung der Basis plus
     *  Klopfen-Pille; desaturiert, solange kein Stopp-Anspruch offen ist. */
    private fun drawActionsBar(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        drawActionsShading(canvas, rect)
        drawKnockPill(canvas, rect, u, isStoppClaimable() && stoppClaimAllowed())
    }

    // ========== Layout-Geometrie (Hooks der Basis) ==========

    /** True, wenn der Stapel zur oberen Zone gehört (im Multiplayer die des Gegners). */
    private fun isTopZonePile(pile: Pile?): Boolean {
        val g = game ?: return false
        if (pile == null) return false
        val top = topPlayer
        if (pile === g.hands[top] || pile === g.wastes[top] || pile === g.reserves[top]) return true
        if (pile.type == PileType.TABLEAU) {
            val ti = g.tableau.indexOf(pile)
            if (ti >= 0) return (if (ti < TABLEAU_COLUMNS) 1 else 0) == top
        }
        return false
    }

    /** Basis-Rechteck (oberste Karte / Slot) eines Stapels im aktuellen Layout
     *  (oben = Zone des Gegners des lokalen Spielers, unten = eigene Zone). */
    override fun baseRectOf(pile: Pile): RectF? {
        val g = game ?: return null
        val u = scaleU
        val v = scaleV
        val top = topPlayer
        val bottom = bottomPlayer
        return when {
            pile === g.hands[top] -> cardRect(computerRect, 0, ZONE_PAD, u, v)
            pile === g.wastes[top] -> cardRect(computerRect, 1, ZONE_PAD, u, v)
            pile === g.reserves[top] -> cardRect(computerRect, 2, ZONE_PAD, u, v)
            pile === g.hands[bottom] -> cardRect(playerRect, 6, PLAYER_STACK_RELY, u, v)
            pile === g.wastes[bottom] -> cardRect(playerRect, 5, PLAYER_STACK_RELY, u, v)
            pile === g.reserves[bottom] -> cardRect(playerRect, 4, PLAYER_STACK_RELY, u, v)
            else -> {
                val ti = g.tableau.indexOf(pile)
                if (ti >= 0) {
                    val owner = if (ti < TABLEAU_COLUMNS) 1 else 0
                    val pos = ti - tableauBase(owner)
                    if (owner == top) cardRect(computerRect, TABLEAU_COLUMNS + pos, COMPUTER_TABLEAU_RELY, u, v)
                    else cardRect(playerRect, pos, 8f, u, v)
                } else {
                    val fi = g.foundations.indexOf(pile)
                    if (fi >= 0) acesSlotRect(fi) else null
                }
            }
        }
    }

    /** Rechteck der Karte [index] in einer Auslagereihe (mit Fächer-Offset).
     *  Reihen der oberen Zone fächern nach oben, Reihen der unteren nach unten. */
    override fun tableauCardRect(pile: Pile, index: Int): RectF? {
        val base = baseRectOf(pile) ?: return null
        val ti = game?.tableau?.indexOf(pile) ?: return null
        val owner = if (ti < TABLEAU_COLUMNS) 1 else 0
        val fanUp = owner == topPlayer
        val cardH = base.height()
        val step = FAN_STEP * scaleV
        val y = if (fanUp) base.bottom - cardH - index * step else base.top + index * step
        return RectF(base.left, y, base.right, y + cardH)
    }
}
