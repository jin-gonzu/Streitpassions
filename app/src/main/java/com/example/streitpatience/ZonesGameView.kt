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
 * Zonen-Layout (zweites Layout, über LayoutMode.ZONES wählbar).
 *
 * Design siehe Mockup-SVG (Referenzgröße 320 x 448): Alle Maße werden proportional
 * aus der View-Größe skaliert (u = width / 320, v = height / 448).
 *
 * Aufbau von oben nach unten (Mockup-y-Koordinaten):
 * 1. HUD-Leiste (0..38): ☰ links, Timer mittig, Zugstatus rechts, Trennlinie unten
 * 2. Computer-Zone (58..182, blau #2A9AF0): oben am Rand Talon (Badge), Ablage,
 *    Dreizehner (Reserve); unten am Rand 4 Auslagereihen (Fächer nach oben)
 * 3. Ass-Stapel (190..298, orange #FA500F): 8 Slots 2x4 (Slot = Kartengröße 40x46),
 *    belegt = Karte, leer = gestrichelt
 * 4. Spieler-Zone (304..416, grün #3AA475, aktiv = Rahmen 2.5 statt 1.5):
 *    gespiegelt – 4 Auslagereihen oben, unten am Rand Reserve, Ablage, Talon (Badge)
 * 5. Aktionsleiste (416..464): FAB (↺) unten rechts (cx = w-28u, cy = top+22v, r = 15u),
 *    „Stopp!“-Ruf links (analog GameView)
 *
 * Alle Karten sind überall gleich groß (CARD_W x CARD_H).
 *
 * Perspektive: Unten liegt immer die Zone des lokalen Spielers (bottomPlayer) –
 * im Multiplayer als Gast (localPlayer == 1) also die eigene Zone unten, die des
 * Gegners oben, der HUD-Zugstatus aus eigener Sicht (analog GameView.mirrorLayout).
 */
class ZonesGameView(context: Context) : View(context) {

    init {
        // Accessibility (Issue #13): View selbst beschreiben – Interaktionselemente
        // (HUD-Symbole, FAB, „Stopp!“-Ruf) sind Teil der Zeichnung und werden
        // ausschließlich über den Touch-Pfad in onTouchEvent() bedient.
        contentDescription = "Streitpatience-Spielfeld im Zonen-Layout"
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Referenz auf das laufende Spiel (wird von MainActivity gesetzt). */
    var game: Game? = null

    /** Callback für das Zurück-Symbol (←) in der HUD-Leiste – von MainActivity gesetzt. */
    var onBackClick: (() -> Unit)? = null

    /** Callback für das Settings-Symbol (⚙) in der HUD-Leiste – öffnet direkt die Einstellungen. */
    var onSettingsClick: (() -> Unit)? = null

    /** Callback für das Rückgängig-FAB (wird von MainActivity an Game.undo() gebunden). */
    var onUndoClick: (() -> Unit)? = null

    /** Berührungsfläche des Zurück-Symbols (←) in der HUD-Leiste. */
    private val backRect = RectF()

    /** Berührungsfläche des Settings-Symbols (⚙) in der HUD-Leiste. */
    private val settingsRect = RectF()

    /** Berührungsfläche des Rückgängig-FAB in der Aktionsleiste. */
    private val undoFabRect = RectF()

    /** Berührungsfläche des „Stopp!“-Rufs in der Aktionsleiste (links). */
    private val stoppRect = RectF()

    /** Startzeitpunkt (elapsedRealtime) für die Spielzeit-Anzeige in der HUD-Leiste. */
    private var timerStartMs = 0L

    /** startedAtMs der Partie, die zuletzt für den HUD-Timer maßgeblich war. */
    private var lastGameStartMs = 0L

    // ========== Touch-/Drag-State ==========

    /** Zuletzt berechnetes Layout (für Hit-Tests im Touch-Handling). */
    private var scaleU = 1f
    private var scaleV = 1f
    private val hudRect = RectF()
    private val computerRect = RectF()
    private val acesRect = RectF()
    private val playerRect = RectF()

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

    // ========== Vergrößerte Handkarte (Issue #1) ==========

    /** Einstellungen (Anzeige-Modus der vergrößerten Handkarte). */
    private val settings = GameSettings(context)

    /** Im Modus TAP: Der Spieler hat die Vergrößerung per Tipp eingeschaltet. */
    private var handZoomedByTap = false

    /** Der laufende Drag startete auf der vergrößerten Handkarte. */
    private var downOnOverlay = false

    /** Größe der gezogenen Karte: normal oder vergrößert (Griff auf der Handkarte). */
    private var dragW = 0f
    private var dragH = 0f

    /** Nur der lokale Spieler darf ziehen (Multiplayer/KI), wie in GameView. */
    var localPlayer: Int? = null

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

    /** Wird nach jedem lokalen Zug ausgeführt (Multiplayer-Sync) – von MainActivity gesetzt. */
    var onLocalAction: (() -> Unit)? = null
    /** Wird bei Partieende mit dem Gewinner gerufen – von MainActivity gesetzt. */
    var onGameEnd: ((winner: Int?) -> Unit)? = null
    /** Neustart-Anfrage des Multiplayer-Gasts – von MainActivity gesetzt. */
    var onRestartRequest: (() -> Unit)? = null
    /** Wird nach jedem lokalen Zug/Zugwechsel ausgeführt (z. B. KI starten) – von MainActivity gesetzt. */
    var onAfterAction: (() -> Unit)? = null

    /** Anzeigenamen der Spieler (0 = Rot, 1 = Schwarz) für den End-Screen. */
    private val playerNames = arrayOf("Rot", "Schwarz")

    /** Liefert optionale Punktestand-Zeilen für den End-Screen – von MainActivity gesetzt. */
    var endScreenScores: (() -> String?)? = null

    /** Feuert, wenn im End-Screen "Zum Menü" gewählt wird – von MainActivity gesetzt. */
    var onEndToMenu: (() -> Unit)? = null

    /** End-Screen-Overlay bei Partieende (Issue #4). */
    private val endScreen = EndScreen(context)

    /** Setzt die Spielernamen für den End-Screen (wie GameView.setPlayerNames). */
    fun setPlayerNames(nameRed: String, nameBlack: String) {
        playerNames[0] = nameRed
        playerNames[1] = nameBlack
        invalidate()
    }

    companion object {
        // Farben aus dem Design-Mockup
        private val INK = Color.parseColor("#171717")
        private val BLUE = Color.parseColor("#2A9AF0")    // Computer-Zone
        private val ORANGE = Color.parseColor("#FA500F")  // Ass-Stapel Mitte
        private val GREEN = Color.parseColor("#3AA475")   // Spieler-Zone
        private val GOLD = Color.parseColor("#FFC107")  // Hervorhebung oberste Karte

        // Referenz-Mockup 320 x 448
        private const val REF_W = 320f
        private const val REF_H = 448f

        // Vertikale Abschnitte (Mockup-Einheiten)
        private const val HUD_H = 38f
        private const val GAP_AFTER_HUD = 4f
        private const val COMPUTER_H = 124f
        private const val GAP_AFTER_COMPUTER = 8f
        private const val ACES_H = 108f
        private const val GAP_AFTER_ACES = 6f
        private const val PLAYER_H = 112f

        // Zonen-Rahmen
        private const val ZONE_MARGIN = 4f
        private const val ZONE_RADIUS = 8f
        private const val ZONE_PAD = 4f

        // Karten: überall gleich groß (40 x 46 Mockup-Einheiten), Lücke 4u
        private const val CARD_W = 40f
        private const val CARD_H = 46f
        private const val CARD_GAP = 4f
        private const val FAN_STEP = 14f
        private const val CARD_RADIUS = 4f
        private const val TABLEAU_COLUMNS = 4

        /** y-Position der Stapel in der Spieler-Zone: am unteren Rand der Zone. */
        private const val PLAYER_STACK_RELY = PLAYER_H - CARD_H - ZONE_PAD
        /** y-Position der Auslagereihen in der Computer-Zone: am unteren Rand der Zone
         *  (die 4 Spalten fächern von dort nach oben, die Stapel sitzen am oberen Rand). */
        private const val COMPUTER_TABLEAU_RELY = COMPUTER_H - CARD_H - ZONE_PAD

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
        drawActionsBar(canvas, actions, u, v)

        // „Stopp!“-Ruf analog GameView: nur sichtbar, wenn der Gegner einen
        // Pflichtzug übersehen hat und der lokale Spieler ihn rufen darf
        if (isStoppClaimable() && stoppClaimAllowed()) drawStoppButton(canvas, u)

        // Vergrößerte Handkarte des Spielers am Zug (Issue #1): über den Zonen,
        // unter dem Drag-Geist; sie bleibt der Anker zum Greifen und Spielen.
        val overlayG = game
        if (overlayG != null) {
            val overlayRect = enlargedHandRect()
            val overlayCard = overlayG.hands[overlayG.currentPlayer].top
            if (overlayRect != null && overlayCard != null) {
                drawZoneCard(canvas, overlayCard, overlayRect, highlighted = true, u,
                    upsideDown = overlayG.currentPlayer == topPlayer)
            }
        }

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
                drawZoneCard(canvas, from.cards[idx], r, highlighted = k == dragCount - 1, u, upsideDown = isTopZonePile(from))
            }
        }

        // End-Screen-Overlay (Issue #4): Ergebnis, Statistik und Buttons über allem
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

    /**
     * Tap im End-Screen (Issue #4): "Neues Spiel" meldet das Ergebnis und startet
     * die nächste Partie (Multiplayer: Der Host startet neu und sendet den Zustand,
     * der Gast fordert den Neustart beim Host an). "Zum Menü" meldet das Ergebnis
     * ebenfalls und öffnet das Startmenü.
     */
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

    // ========== HUD-Leiste (oben) ==========

    /**
     * HUD-Leiste: links Zurück-Pfeil (←) und Settings-Zahnrad (⚙), Timer mittig
     * (m:ss), Zugstatus rechts (75 % Alpha), Trennlinie unten (30 % Alpha).
     * Tippen auf ← meldet [onBackClick], auf ⚙ [onSettingsClick].
     */
    private fun drawHud(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        val density = resources.displayMetrics.density
        val centerY = rect.centerY()

        // Links: Zurück (←) und Settings (⚙) – je mind. 48 dp Touchfläche
        val touchW = maxOf(48f * density, 36f * u)
        backRect.set(0f, 0f, touchW, rect.height())
        settingsRect.set(touchW, 0f, touchW + touchW, rect.height())
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 2f * u
        paint.color = INK

        // Zurück-Pfeil: horizontale Linie + Pfeilspitze nach links
        val bx = backRect.centerX()
        val arm = 6f * u
        canvas.drawLine(bx - arm, centerY, bx + arm, centerY, paint)
        canvas.drawLine(bx - arm, centerY, bx - arm + arm * 0.7f, centerY - arm * 0.7f, paint)
        canvas.drawLine(bx - arm, centerY, bx - arm + arm * 0.7f, centerY + arm * 0.7f, paint)

        // Settings-Zahnrad: Kreis + 8 radiale Zacken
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

        // Mitte: Timer – bei neuer Partie neu starten (Issue #16): newGame()
        // setzt game.startedAtMs zurück; die HUD-Uhr darf nicht über Partien
        // hinweg weiterlaufen.
        game?.let { g ->
            if (g.startedAtMs != lastGameStartMs) {
                lastGameStartMs = g.startedAtMs
                timerStartMs = SystemClock.elapsedRealtime()
            }
        }
        val elapsedSec = ((SystemClock.elapsedRealtime() - timerStartMs) / 1000L).coerceAtLeast(0)
        val timerText = context.getString(R.string.zone_timer_format, elapsedSec / 60, elapsedSec % 60)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 14f * u
        paint.color = INK
        canvas.drawText(timerText, rect.centerX(), rect.top + 26f * v, paint)

        // Rechts: Zugstatus (aus Sicht des lokalen Spielers)
        val g = game
        if (g != null) {
            val playerTurn = g.currentPlayer == bottomPlayer
            val statusRes = when {
                playerTurn -> R.string.zone_turn_player
                g.vsAi -> R.string.zone_turn_computer
                else -> R.string.zone_turn_opponent
            }
            val statusText = if (g.stoppHint)
                "Stopp! ${playerNames[g.currentPlayer]} muss den Pflichtzug ausführen"
            else context.getString(statusRes)
            paint.textAlign = Paint.Align.RIGHT
            paint.textSize = 11f * u
            paint.color = if (g.stoppHint) Color.rgb(165, 32, 40) else withAlpha(INK, 191) // Stopp / 75 %
            canvas.drawText(statusText, rect.right - 22f * u, rect.top + 25f * v, paint)
        }

        // Trennlinie nach unten
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = 1f
        paint.color = withAlpha(INK, 77) // 30 %
        canvas.drawLine(2f * u, rect.bottom, rect.right - 2f * u, rect.bottom, paint)

        // Nächste Timer-Aktualisierung nur anstoßen, solange eine Partie läuft
        // (Issue #16) – keine Dauerninvalidierung im End-Screen oder ohne Spiel;
        // dort friert die Anzeige bzw. aktualisieren allein die Touch-Events.
        if (g != null && !g.isGameOver() && !g.isBlocked()) postInvalidateDelayed(1000)
    }

    // ========== Zonen-Rahmen ==========

    /**
     * Zonen-Rahmen wie im Mockup: Füllung 7 % der Zonenfarbe, Strich 1.5u (inaktiv)
     * bzw. 2.5u (aktiv, 90 % Deckkraft), Eckenradius 8u.
     */
    private fun drawZoneFrame(canvas: Canvas, rect: RectF, color: Int, active: Boolean, u: Float) {
        val r = ZONE_RADIUS * u
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(color, 18) // 7 %
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (active) 2.5f else 1.5f) * u
        paint.color = withAlpha(color, if (active) 230 else 204) // 90 % / 80 %
        canvas.drawRoundRect(rect, r, r, paint)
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

    // ========== Aktionsleiste (unten) ==========

    /**
     * Aktionsleiste unten: dezenter FAB (↺) unten rechts – Kreis r=15u im Abstand
     * 28u vom rechten Rand, zentriert 22v innerhalb der Leiste. Links liegt der
     * „Stopp!“-Ruf (stoppRect, analog GameView nur sichtbar, wenn der Gegner einen
     * Pflichtzug übersehen hat). Der FAB ist dezent entsättigt, solange kein Zug
     * rückgängig gemacht werden kann (game.canUndo() == false).
     */
    private fun drawActionsBar(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        val density = resources.displayMetrics.density
        val cx = width - 28f * u
        val cy = rect.top + 22f * v
        val r = 15f * u

        // „Stopp!“-Ruf links (Spiegel des Rückgängig-FAB): Pille in gleicher Höhe,
        // gezeichnet in onDraw, solange der Ruf zulässig ist
        stoppRect.set(8f * u, cy - r, 8f * u + 64f * u, cy + r)

        undoFabRect.set(cx - r, cy - r, cx + r, cy + r)
        // Touchfläche mind. 48 dp
        val minTouch = 48f * density
        if (undoFabRect.width() < minTouch) {
            undoFabRect.inset(
                -(minTouch - undoFabRect.width()) / 2f,
                -(minTouch - undoFabRect.height()) / 2f
            )
        }

        val enabled = game?.canUndo() == true
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(GREEN, if (enabled) 64 else 38) // ~25 % / 15 %
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = GREEN
        canvas.drawCircle(cx, cy, r, paint)

        // ↺-Pfeil: Kreisbogen (40°..320°) mit Pfeilspitze am Bogenende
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

    // ========== „Stopp!“-Ruf (analog GameView) ==========

    /** Der Gegner darf „Stopp!“ rufen, wenn der aktuelle Spieler einen Pflichtzug übersehen hat. */
    private fun isStoppClaimable(): Boolean {
        val g = game ?: return false
        return g.winner == null && g.stoppClaimableFor != null &&
            g.stoppClaimableFor != g.currentPlayer
    }

    /** „Stopp!“ ruft im Multiplayer nur der lokale Spieler, wenn er am Zug ist. */
    private fun stoppClaimAllowed(): Boolean = inputAllowed()

    /** „Stopp!“-Button wie in GameView: rote Fläche mit weißem „STOPP!“-Text. */
    private fun drawStoppButton(canvas: Canvas, u: Float) {
        val rr = stoppRect.height() / 2f
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(165, 32, 40)
        canvas.drawRoundRect(stoppRect, rr, rr, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f * u
        paint.color = Color.WHITE
        canvas.drawRoundRect(stoppRect, rr, rr, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = CARD_W * 0.34f * u
        paint.color = Color.WHITE
        val baseline = stoppRect.centerY() - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText("STOPP!", stoppRect.centerX(), baseline, paint)
    }

    // ========== Stapel & Karten ==========

    /** Talon: 2 versetzte Rückseiten (Offset 4u/4v) + Zähler-Badge mittig darunter
     *  (bzw. darüber, wenn der Stapel am unteren Zonenrand steht). */
    private fun drawTalon(canvas: Canvas, pile: Pile, rect: RectF, zoneColor: Int, u: Float, v: Float, badgeAbove: Boolean = false, upsideDown: Boolean = false) {
        // Während des Drags werden die obersten dragCount Karten als Geist gezeichnet
        val visible = if (pile === dragFrom) pile.cards.dropLast(minOf(dragCount, pile.cards.size)) else pile.cards
        if (visible.isEmpty()) {
            drawDashedPlaceholder(canvas, rect, zoneColor, u)
            return
        }
        drawCardBack(
            canvas,
            RectF(rect.left + 4f * u, rect.top + 4f * v, rect.right + 4f * u, rect.bottom + 4f * v),
            highlighted = false, u, upsideDown
        )
        // Aufgedeckte oberste Karte sichtbar zeigen (Issue #1), sonst Rückseite
        val topCard = visible.lastOrNull()
        if (topCard != null && topCard.faceUp) {
            drawZoneCard(canvas, topCard, rect, highlighted = true, u, upsideDown)
        } else {
            drawCardBack(canvas, rect, highlighted = true, u, upsideDown)
        }
        drawCountBadge(canvas, pile.cards.size, rect, zoneColor, u, v, badgeAbove)
    }

    /** Ablagestapel: oberste Karte vorn (hervorgehoben), darunter versetzte Karte; leer gestrichelt. */
    private fun drawWaste(canvas: Canvas, pile: Pile, rect: RectF, zoneColor: Int, u: Float, v: Float, upsideDown: Boolean = false) {
        val visible = if (pile === dragFrom) pile.cards.dropLast(minOf(dragCount, pile.cards.size)) else pile.cards
        if (visible.isEmpty()) {
            drawDashedPlaceholder(canvas, rect, zoneColor, u)
            return
        }
        if (visible.size > 1) {
            val back = visible[visible.size - 2]
            drawZoneCard(
                canvas, back,
                RectF(rect.left + 4f * u, rect.top + 4f * v, rect.right + 4f * u, rect.bottom + 4f * v),
                highlighted = false, u, upsideDown
            )
        }
        drawZoneCard(canvas, visible.last(), rect, highlighted = true, u, upsideDown)
    }

    /**
     * Dreizehner-Stapel (Reserve): verdeckte Karten als versetzte Rückseiten,
     * oberste Karte offen (faceUp), darunter Badge mit Restanzahl in Orange
     * (wie im Mockup: „13“ unter dem offenen Dreizehner).
     */
    private fun drawReserve(canvas: Canvas, pile: Pile, rect: RectF, u: Float, v: Float, badgeAbove: Boolean = false, upsideDown: Boolean = false) {
        val visible = if (pile === dragFrom) pile.cards.dropLast(minOf(dragCount, pile.cards.size)) else pile.cards
        if (visible.isEmpty()) {
            drawDashedPlaceholder(canvas, rect, ORANGE, u)
            return
        }
        drawCardBack(
            canvas,
            RectF(rect.left + 4f * u, rect.top + 4f * v, rect.right + 4f * u, rect.bottom + 4f * v),
            highlighted = false, u, upsideDown
        )
        drawZoneCard(canvas, visible.last(), rect, highlighted = true, u, upsideDown)
        drawCountBadge(canvas, pile.cards.size, rect, ORANGE, u, v, badgeAbove)
    }

    /**
     * Eine Auslagereihe: Karten fächern mit konstantem Schritt (14 Mockup-Einheiten
     * in v, ~30 % der Kartenhöhe) nach unten; die oberste Karte liegt unten und
     * ist hervorgehoben. In beiden Zonen identisch (vgl. Mockup).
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

    /** Zeichnet eine einzelne Karte. [upsideDown] dreht sie um 180° um ihren
     *  Mittelpunkt (Computer-Zone oben: Karten stehen kopfüber). */
    private fun drawZoneCard(canvas: Canvas, card: Card, rect: RectF, highlighted: Boolean, u: Float, upsideDown: Boolean = false) {
        paint.alpha = if (highlighted) 255 else 160
        if (card.faceUp) drawCardFace(canvas, card, rect, highlighted, u, upsideDown) else drawCardBack(canvas, rect, highlighted, u, upsideDown)
        paint.alpha = 255
    }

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

    /** Dezenter Schatten hinter der hervorgehobenen (obersten) Karte. */
    private fun drawCardShadow(canvas: Canvas, rect: RectF, u: Float) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(60, 0, 0, 0)
        canvas.drawRoundRect(
            RectF(rect.left + 2f * u, rect.top + 3f * u, rect.right + 2f * u, rect.bottom + 3f * u),
            CARD_RADIUS * u, CARD_RADIUS * u, paint
        )
    }

    /** Kartenrückseite (verdeckt): dunkle Füllung. [highlighted] = goldener Rand.
     *  [upsideDown] dreht die Karte um 180° um ihren Mittelpunkt. */
    private fun drawCardBack(canvas: Canvas, rect: RectF, highlighted: Boolean, u: Float, upsideDown: Boolean = false) {
        val r = CARD_RADIUS * u
        if (upsideDown) {
            canvas.save()
            canvas.rotate(180f, rect.centerX(), rect.centerY())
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

    /** Karten Vorderseite: weiß mit Rang und Farbe. [highlighted] = Schatten + goldener Rand.
     *  [upsideDown] dreht die Karte um 180° (Rang/Symbol stehen dann unten rechts). */
    private fun drawCardFace(canvas: Canvas, card: Card, rect: RectF, highlighted: Boolean, u: Float, upsideDown: Boolean = false) {
        val r = CARD_RADIUS * u
        if (upsideDown) {
            canvas.save()
            canvas.rotate(180f, rect.centerX(), rect.centerY())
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

    /** Zähler-Badge (Kreis mit Anzahl) mittig unter dem Stapel – oder darüber,
     *  wenn der Stapel am unteren Zonenrand steht ([badgeAbove]). */
    private fun drawCountBadge(canvas: Canvas, count: Int, talonRect: RectF, zoneColor: Int, u: Float, v: Float, badgeAbove: Boolean = false) {
        val r = 10f * u
        val cx = talonRect.centerX()
        val cy = if (badgeAbove) talonRect.top - 2f * v - r else talonRect.bottom + 2f * v + r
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
        paint.textSize = 11f * u
        val baseline = cy - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(count.toString(), cx, baseline, paint)
    }

    /** Leerer Stapel/Slot als gestrichelter Platzhalter in Zonenfarbe (70 %). */
    private fun drawDashedPlaceholder(canvas: Canvas, rect: RectF, color: Int, u: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = withAlpha(color, 179) // 70 %
        paint.pathEffect = DashPathEffect(floatArrayOf(4f * u, 3f * u), 0f)
        canvas.drawRoundRect(rect, CARD_RADIUS * u, CARD_RADIUS * u, paint)
        paint.pathEffect = null
    }

    // ========== Touch ==========

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (timerStartMs == 0L) timerStartMs = SystemClock.elapsedRealtime()
    }

    /** Im Multiplayer und gegen die KI darf nur der Spieler am Zug Eingaben tätigen. */
    private fun inputAllowed(): Boolean {
        val g = game ?: return false
        return (localPlayer == null || g.currentPlayer == localPlayer) &&
            !(g.vsAi && g.currentPlayer == 1)
    }

    /** True, solange der Computergegner (Spieler 1) am Zug ist. */
    private fun isAiTurn(): Boolean {
        val g = game ?: return false
        return g.vsAi && g.currentPlayer == 1 && !g.isGameOver()
    }

    /** Basis-Rechteck (oberste Karte / Slot) eines Stapels im aktuellen Layout
     *  (oben = Zone des Gegners des lokalen Spielers, unten = eigene Zone). */
    private fun baseRectOf(pile: Pile): RectF? {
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

    /**
     * Rechteck der vergrößerten Handkarte (Talon) des Spielers am Zug (Issue #1),
     * oder null, wenn sie gerade nicht angezeigt wird. Die Karte wächst vom
     * Talon-Slot in Richtung Bildschirmmitte (obere Zone: nach unten, untere:
     * nach oben) und bleibt dort greif- und spielbar.
     */
    private fun enlargedHandRect(): RectF? {
        val g = game ?: return null
        if (g.isGameOver() || g.isBlocked()) return null
        val hand = g.hands[g.currentPlayer]
        val top = hand.top ?: return null
        if (dragFrom === hand) return null
        if (!HandCardZoom.showEnlarged(
                settings.loadHandCardZoomMode(), handZoomedByTap, top.faceUp)
        ) return null
        val base = baseRectOf(hand) ?: return null
        val w = CARD_W * scaleU * HandCardZoom.SCALE
        val h = CARD_H * scaleV * HandCardZoom.SCALE
        val left = minOf(base.left, width - w)
        return if (g.currentPlayer == topPlayer) {
            RectF(left, base.top, left + w, base.top + h)
        } else {
            RectF(left, base.bottom - h, left + w, base.bottom)
        }
    }

    /**
     * Gesamtes belegtes Gebiet eines Stapels (inkl. Fächer-Überhang), für das
     * Drop-Hit-Testing: Bei gefächerten Reihen liegt die Mitte der abgelegten
     * Karte oft auf einer unteren Karte, nicht auf dem Basis-Rechteck.
     */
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

    /** Rechteck der Karte [index] in einer Auslagereihe (mit Fächer-Offset).
     *  Reihen der oberen Zone fächern nach oben, Reihen der unteren nach unten. */
    private fun tableauCardRect(pile: Pile, index: Int): RectF? {
        val base = baseRectOf(pile) ?: return null
        val ti = game?.tableau?.indexOf(pile) ?: return null
        val owner = if (ti < TABLEAU_COLUMNS) 1 else 0
        val fanUp = owner == topPlayer
        val cardH = base.height()
        val step = FAN_STEP * scaleV
        val y = if (fanUp) base.bottom - cardH - index * step else base.top + index * step
        return RectF(base.left, y, base.right, y + cardH)
    }

    /**
     * Index der in Reihe [pile] an Position (x, y) getroffenen Karte, sonst -1.
     * Durchläuft die Karten von oben (oberste zuletzt gezeichnete) nach unten,
     * damit immer die sichtbarste Karte gewinnt.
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

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchStart.set(x, y)
                moved = false
                // End-Screen offen (Issue #4): HUD-Buttons und Zonen reagieren nicht
                val gOver = game?.let { it.isGameOver() || it.isBlocked() } == true
                downOnBack = !gOver && backRect.contains(x, y)
                downOnSettings = !gOver && !downOnBack && settingsRect.contains(x, y)
                downOnUndo = !gOver && !downOnBack && !downOnSettings && undoFabRect.contains(x, y)
                downOnOverlay = false
                if (!downOnBack && !downOnSettings && !downOnUndo) {
                    val g = game
                    if (g != null && !gOver && inputAllowed() && !g.isBlocked() && g.winner == null) {
                        // Vergrößerte Handkarte zuerst prüfen: Sie liegt über der Zone
                        // und bleibt direkt greif- und spielbar (Issue #1).
                        val overlay = enlargedHandRect()
                        val handPile = g.hands[g.currentPlayer]
                        if (overlay != null && overlay.contains(x, y) && g.isSource(handPile)) {
                            downOnOverlay = true
                            grabOffset.set(x - overlay.left, y - overlay.top)
                            dragPos.set(overlay.left, overlay.top)
                            dragFrom = handPile
                            dragCount = 1
                            dragW = overlay.width()
                            dragH = overlay.height()
                        } else {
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
                    // End-Screen offen (Issue #4): nur seine beiden Buttons reagieren
                    game?.let { it.isGameOver() || it.isBlocked() } == true -> handleEndScreenTap(x, y)
                    downOnBack && backRect.contains(x, y) -> onBackClick?.invoke()
                    downOnSettings && settingsRect.contains(x, y) -> onSettingsClick?.invoke()
                    downOnUndo && undoFabRect.contains(x, y) &&
                        undoFabRect.contains(touchStart.x, touchStart.y) -> onUndoClick?.invoke()
                    // „Stopp!“ rufen: nur der Spieler am Zug, wenn der Gegner einen
                    // Pflichtzug übersehen hat (analog GameView)
                    dragFrom == null && isStoppClaimable() && stoppClaimAllowed() &&
                        stoppRect.contains(x, y) && stoppRect.contains(touchStart.x, touchStart.y)
                    -> {
                        val g = game
                        if (g != null && g.claimStopp(g.currentPlayer)) onLocalAction?.invoke()
                    }
                    // Tap auf die vergrößerte Handkarte: im Tipp-Modus verkleinern
                    downOnOverlay && dragFrom != null && !moved ->
                        if (settings.loadHandCardZoomMode() == HandCardZoomMode.TAP) {
                            handZoomedByTap = false
                        }
                    else -> {
                        val g = game
                        val from = dragFrom
                        if (g != null && from != null) {
                            if (!moved && from.type == PileType.HAND &&
                                settings.loadHandCardZoomMode() == HandCardZoomMode.TAP
                            ) {
                                // Tipp auf die aufgedeckte Handkarte: vergrößern (Issue #1)
                                handZoomedByTap = !handZoomedByTap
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
                            if (inputAllowed() && !isAiTurn()) {
                                // Tap auf den Talon: oberste Karte aufdecken / Ablage auffüllen
                                val hand = g.hands[g.currentPlayer]
                                val rect = baseRectOf(hand)
                                if (rect != null && rect.contains(x, y) &&
                                    rect.contains(touchStart.x, touchStart.y)
                                ) {
                                    if (hand.top?.faceUp == true &&
                                        settings.loadHandCardZoomMode() == HandCardZoomMode.TAP
                                    ) {
                                        // Tipp auf die aufgedeckte Handkarte: vergrößern (Issue #1)
                                        handZoomedByTap = !handZoomedByTap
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
                downOnOverlay = false
            }
            MotionEvent.ACTION_CANCEL -> {
                dragFrom = null
                dragCount = 1
                downOnBack = false
                downOnSettings = false
                downOnUndo = false
                downOnOverlay = false
            }
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean {
        // Accessibility-Klick (z. B. TalkBack-Fokus-Aktivierung): bewusst ohne
        // Seiteneffekt (Issue #13). Alle Aktionen laufen über den Touch-Pfad
        // in onTouchEvent(); das Settings-Symbol wird dort über settingsRect
        // getroffen und ruft onSettingsClick.
        return super.performClick()
    }
}
