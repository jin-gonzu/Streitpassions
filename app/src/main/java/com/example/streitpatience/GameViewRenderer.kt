package com.example.streitpatience

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import kotlin.math.ceil
import kotlin.math.min

/**
 * Canvas-Rendering des klassischen GameView (aus GameView.kt ausgelagert):
 * zeichnet HUD-Leiste, Spielfeld (Slots, Karten, Trennlinien), Drag- und
 * Snap-Karten, gültige Ziele, untere Interaktionszeile mit Klopfen-Pille,
 * Detail-Overlay und End-Screen. Das GameView liefert Layout/Positionen
 * ([view]) und den Drag-Zustand (GameDragController); reines Zeichnen liegt
 * hier.
 */
internal class GameViewRenderer(private val view: GameView) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val highlightColor = view.context.getColor(R.color.highlight_valid)

    /** Darstellungsstil der Karten in diesem Layout (aus den Einstellungen pro Layout). */
    var cardStyle: CardStyle = if (BuildConfig.DEBUG) CardStyle.CLASSIC else CardStyle.MODERN

    private val cardArt by lazy { CardArt(view.context) }

    /** Startzeitpunkt für die Timer-Anzeige der HUD-Leiste. */
    private var timerStartMs = 0L

    /** startedAtMs der Partie, die zuletzt für den HUD-Timer maßgeblich war
     *  (Reset bei newGame, wie ZonesGameView). */
    private var lastGameStartMs = 0L

    /** Gibt den Bitmap-Cache der Kartenbilder frei (Speicherdruck); der Cache
     *  füllt sich beim nächsten Zeichnen erneut on demand. */
    fun clearCardArtCache() {
        cardArt.clearCache()
    }

    /** Startzeitpunkt für den HUD-Timer setzen (onAttachedToWindow, wie ExtraBaseGameView). */
    fun onAttached() {
        if (timerStartMs == 0L) timerStartMs = SystemClock.elapsedRealtime()
    }

    // ========== Board ==========

    /** Zeichnet die Slot-Umrandungen aller Stapel. */
    fun drawPileSlots(canvas: Canvas) {
        for (pile in view.game.allPiles) {
            val pos = view.positions.getValue(pile)
            drawSlot(canvas, pile, pos)
        }
    }

    /** Zeichnet die Karten aller Stapel; gezogene/snappende Karten werden ausgelassen. */
    fun drawPileCards(canvas: Canvas) {
        for (pile in view.game.allPiles) {
            val pos = view.positions.getValue(pile)
            val count = pile.cards.size -
                (if (pile === view.drag.dragFrom) view.drag.dragCount else 0) -
                (if (pile === view.drag.snapPile) 1 else 0)
            if (count <= 0) continue
            if (pile.type == PileType.TABLEAU) {
                val s = view.step(pile, pile.cards.size)
                for (i in 0 until count) {
                    // alignRight: der sichtbare Kartenrand bleibt lesbar
                    drawCard(canvas, pile.cards[i], pos.x + i * s, pos.y,
                        alignRight = s < 0)
                }
            } else {
                drawCard(canvas, pile.cards[count - 1], pos.x, pos.y)
                if (pile.type == PileType.HAND || pile.type == PileType.RESERVE) {
                    drawText(canvas, "${pile.cards.size}", pos.x + view.cardW / 2,
                        pos.y + view.cardH * 0.95f, view.cardW * 0.28f, Color.GRAY)
                }
            }
        }
    }

    /** Zone des Spielers am Zug dezent hervorheben. */
    fun drawActivePlayerZone(canvas: Canvas) {
        if (view.game.isGameOver()) return
        view.boardLayout?.let { layout ->
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(28, 255, 255, 255)
            // Spielfeld beginnt unterhalb der HUD-Leiste (boardTop)
            val zr = layout.zoneRect(view.game.currentPlayer)
            canvas.drawRoundRect(
                RectF(zr.left, zr.top + view.boardTop, zr.right, zr.bottom + view.boardTop),
                12f, 12f, paint
            )
        }
    }

    /** Zeichnet visuelle Trennlinien zwischen mittlerer Gruppe und seitlichen Stapeln. */
    fun drawSeparationLines(canvas: Canvas) {
        val game = view.game
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = Color.BLACK
        paint.alpha = 180

        // Horizontale Linien zwischen oberer Zone/mittleren Reihen und unterer Zone
        val topY = (view.positions[game.reserves[1]]?.y ?: return) + view.cardH
        val bottomY = view.positions[game.reserves[0]]?.y ?: return
        val middleTop = view.positions[game.tableau[0]]?.y ?: return
        val middleBottom = (view.positions[game.tableau[3]]?.y ?: return) + view.cardH

        // Linie zwischen oberer Zone und mittlerer Gruppe
        val topLineY = (topY + middleTop) / 2f
        canvas.drawLine(0f, topLineY, view.width.toFloat(), topLineY, paint)

        // Linie zwischen mittlerer Gruppe und unterer Zone
        val bottomLineY = (middleBottom + bottomY) / 2f
        canvas.drawLine(0f, bottomLineY, view.width.toFloat(), bottomLineY, paint)
    }

    /** Gültige Ziel-Stapel während des Ziehens hervorheben. */
    fun drawValidTargets(canvas: Canvas) {
        view.drag.dragFrom?.let { from ->
            val start = from.cards.size - view.drag.dragCount
            for (pile in view.game.allPiles) {
                if (pile === from) continue
                val valid = if (view.drag.dragCount > 1) view.game.canMoveSequence(from, start, pile)
                else view.game.canMove(from, pile)
                if (valid) drawHighlight(canvas, view.positions.getValue(pile))
            }
        }
    }

    /** Gezogene Karte(n) behält die Ausrichtung ihres Ursprungsstapels;
     *  eine von der vergrößerten Handkarte gegriffene Karte zieht in ihrer Größe. */
    fun drawDraggedCards(canvas: Canvas) {
        view.drag.dragFrom?.let { from ->
            val n = from.cards.size
            for (k in 0 until view.drag.dragCount) {
                drawCardAt(canvas, from.cards[n - view.drag.dragCount + k],
                    view.drag.dragPos.x, view.drag.dragPos.y + k * view.drag.dragH * 0.3f, view.drag.dragW)
            }
        }
    }

    /** Zurückspringende Karte mit rotem Rahmen als Hinweis auf den ungültigen Zug. */
    fun drawSnapCard(canvas: Canvas) {
        if (view.drag.dragFrom == null) {
            view.drag.snapCard?.let { card ->
                drawCardAt(canvas, card, view.drag.snapPos.x, view.drag.snapPos.y, view.drag.snapCardW, invalid = true)
            }
        }
    }

    // ========== Untere Interaktionszeile (Issue #29b) ==========

    /**
     * Untere Interaktionszeile: dezenter transluzenter Schwarz-Verlauf über
     * dem grünen Tisch (transparenter Hintergrund, passt sich wie die HUD-
     * Leiste oben an). Darin der „Klopfen“-Button („Stopp!“-Ruf, Issue #22/#23)
     * als flache Pille im Stil der Extra-Vorlage – identisch zur unteren Zeile
     * der anderen drei Layouts. Solange kein Anspruch offen ist, liegt in der
     * Zeile stattdessen die Statuszeile (der Zugstatus steht zusätzlich in der
     * HUD oben); die Pille verdeckt sie nur vorübergehend.
     */
    fun drawActionsBar(canvas: Canvas, stoppEnabled: Boolean) {
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            view.actionsRect.left, view.actionsRect.top, view.actionsRect.left, view.actionsRect.bottom,
            Color.argb(0, 0, 0, 0), Color.argb(60, 0, 0, 0), Shader.TileMode.CLAMP
        )
        canvas.drawRect(view.actionsRect, paint)
        paint.shader = null

        // Klopfen-Pille immer sichtbar; desaturiert, solange kein Stopp-Anspruch
        // offen ist (Zugstatus steht in der HUD-Leiste oben, Stopp-Hinweis als Dialog)
        drawKnockButton(canvas, stoppEnabled)
    }

    /** Klopfen-Pille („Stopp!“-Ruf) der unteren Interaktionszeile: flacher
     *  Pill-Stil der Extra-Vorlage – identisch in allen vier Layouts. Immer
     *  sichtbar; [enabled] steuert nur die Sättigung. */
    private fun drawKnockButton(canvas: Canvas, enabled: Boolean) {
        val u = view.width / REF_W
        val knockH = view.actionsRect.height() * 0.6f
        view.knockRect.set(
            6f * u, view.actionsRect.top + (view.actionsRect.height() - knockH) / 2f,
            view.width - 6f * u, view.actionsRect.top + (view.actionsRect.height() + knockH) / 2f
        )
        val knockR = 8f * u
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(if (enabled) 90 else 35, 250, 80, 15) // ORANGE #FA500F wie Extra-Vorlage
        canvas.drawRoundRect(view.knockRect, knockR, knockR, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = Color.argb(if (enabled) 220 else 100, 0, 0, 0)
        canvas.drawRoundRect(view.knockRect, knockR, knockR, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 13f * u
        paint.color = if (enabled) Color.WHITE else Color.argb(140, 255, 255, 255)
        canvas.drawText(
            "Klopfen", view.knockRect.centerX(),
            view.knockRect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
        )
    }

    // ========== HUD-Leiste oben (Issue #29, 1:1 aus ExtraBaseGameView.drawHud) ==========

    /**
     * HUD-Leiste oben: transparent (passt sich dem Hintergrund an – im
     * klassischen Layout grüner Tisch), mit Zurück-Pfeil (←) und
     * Settings-Zahnrad (⚙) links, Timer mittig, Zugstatus rechts,
     * Trennlinie unten – Maße und Icons identisch zur Vorlage
     * ExtraBaseGameView. Tippen auf ← meldet [GameView.onBackClick], auf ⚙
     * [GameView.onSettingsClick].
     */
    fun drawHud(canvas: Canvas) {
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val u = w / REF_W
        val v = h / REF_H
        val rect = RectF(0f, 0f, w, HUD_H * v)
        val density = view.resources.displayMetrics.density
        val centerY = rect.centerY()

        // Kein Balken-Hintergrund: transparent, der grüne Tisch scheint durch.
        // Icons/Text wie uebrige GameView-UI in Weiß.

        // Links: Zurück (←) und Settings (⚙) – je mind. 48 dp Touchfläche
        val touchW = kotlin.math.max(48f * density, 36f * u)
        view.backRect.set(0f, 0f, touchW, rect.height())
        view.settingsRect.set(touchW, 0f, touchW + touchW, rect.height())

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 2f * u
        paint.color = Color.WHITE

        // Zurück-Pfeil
        val bx = view.backRect.centerX()
        val arm = 6f * u
        canvas.drawLine(bx - arm, centerY, bx + arm, centerY, paint)
        canvas.drawLine(bx - arm, centerY, bx - arm + arm * 0.7f, centerY - arm * 0.7f, paint)
        canvas.drawLine(bx - arm, centerY, bx - arm + arm * 0.7f, centerY + arm * 0.7f, paint)

        // Settings-Zahnrad
        val sx = view.settingsRect.centerX()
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

        // Mitte: Timer – bei neuer Partie neu starten (wie ZonesGameView, Issue #16):
        // newGame() setzt game.startedAtMs zurück; die Uhr darf nicht über Partien
        // hinweg weiterlaufen.
        if (view.game.startedAtMs != lastGameStartMs) {
            lastGameStartMs = view.game.startedAtMs
            timerStartMs = SystemClock.elapsedRealtime()
        }
        val elapsedSec = ((SystemClock.elapsedRealtime() - timerStartMs) / 1000L).coerceAtLeast(0)
        val timerText = view.context.getString(R.string.zone_timer_format, elapsedSec / 60, elapsedSec % 60)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 14f * u
        paint.color = Color.WHITE
        canvas.drawText(
            timerText, rect.centerX(),
            rect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
        )

        // Rechts: Zugstatus (wie in der Vorlage); im KI-Zug mit der gewählten
        // Schwierigkeit (Issue #17, z. B. „Computer (Mittel) ist am Zug“)
        val statusText = when {
            view.game.currentPlayer == 0 -> view.context.getString(R.string.zone_turn_player)
            view.game.vsAi -> view.context.getString(
                R.string.zone_turn_computer_difficulty, view.aiDifficultyLabel()
            )
            else -> view.context.getString(R.string.zone_turn_opponent)
        }
        paint.textAlign = Paint.Align.RIGHT
        paint.textSize = 11f * u
        paint.color = Color.argb(191, 255, 255, 255)
        canvas.drawText(
            statusText, rect.right - 22f * u,
            rect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
        )

        // Trennlinie
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = 1f
        paint.color = Color.argb(77, 255, 255, 255)
        canvas.drawLine(2f * u, rect.bottom, rect.right - 2f * u, rect.bottom, paint)

        view.postInvalidateDelayed(1000)
    }

    // ========== End-Screen (Issue #4) ==========

    /**
     * End-Screen-Overlay (Issue #4): Ergebnis, Statistik (Züge, Dauer,
     * Punktestand) und die Buttons "Neues Spiel" / "Zum Menü" über dem Brett.
     */
    fun drawEndScreen(canvas: Canvas) {
        // Issue #25: isGameOver() (winner != null || isDraw) deckt das Blockade-Ende
        // ab. Die zusätzliche Live-Prüfung isBlocked() ist redundant und teuer: Eine
        // Blockade entsteht nur durch Züge selbst, und deren checkWinner() setzt
        // isDraw – im laufenden Spiel (winner == null && !isDraw) ist isBlocked()
        // folglich immer falsch.
        if (!view.game.isGameOver()) return
        // Derselbe End-Screen wie im gemeinsamen End-Screen-Tap der Basis
        // (BaseGameView.handleEndScreenTap) – gezeichnet und getroffen wird
        // dieselbe Instanz.
        view.endScreen.draw(
            canvas,
            view.game.winner,
            view.game.winner?.let { view.name(it) } ?: "",
            view.game.getMoveCount(),
            view.game.elapsedSeconds(),
            view.endScreenScores?.invoke()
        )
    }

    // ========== Detail-Overlay ==========

    /** Vergrößerte Ansicht einer angetippten Reihe; ein weiterer Tap schließt sie. */
    fun drawInspectOverlay(canvas: Canvas) {
        val pile = view.inspectPile ?: return

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(170, 0, 0, 0)
        canvas.drawRect(0f, 0f, view.width.toFloat(), view.height.toFloat(), paint)

        val cards = pile.cards
        val n = cards.size
        if (n == 0) return
        val cols = min(4, n)
        val rows = ceil(n / cols.toFloat()).toInt()
        val availW = view.width * 0.94f
        val availH = view.height * 0.78f
        val w = min(availW / cols, availH / (rows * 1.45f))
        val h = w * 1.45f
        val gap = w * 0.08f
        val totalW = cols * w + (cols - 1) * gap
        val totalH = rows * h + (rows - 1) * gap
        val left = (view.width - totalW) / 2
        val top = (view.height - totalH) / 2 - h * 0.1f

        cards.forEachIndexed { i, card ->
            val col = i % cols
            val row = i / cols
            drawCardAt(canvas, card, left + col * (w + gap), top + row * (h + gap), w)
        }

        val hintX = view.width / 2f
        val hintY = top + totalH + h * 0.25f
        drawText(canvas, "${cards.size} Karten - Tippen zum Schließen",
            hintX, hintY, view.cardW * 0.35f, Color.WHITE)
    }

    // ========== Karten & Slots ==========

    fun drawSlot(canvas: Canvas, pile: Pile, pos: PointF) {
        // Schwarze Kante für bessere visuelle Trennung
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = Color.BLACK
        paint.alpha = 150
        canvas.drawRoundRect(pos.x, pos.y, pos.x + view.cardW, pos.y + view.cardH, 10f, 10f, paint)

        // Hintergrund-Symbol für mittlere Stapel (Tableau und Foundation)
        if (pile.type == PileType.TABLEAU || pile.type == PileType.FOUNDATION) {
            // Bestimme den Symbol-Index basierend auf der Position im jeweiligen Array
            val indexInType = when (pile.type) {
                PileType.TABLEAU -> view.game.tableau.indexOf(pile)
                PileType.FOUNDATION -> view.game.foundations.indexOf(pile)
                else -> 0
            }
            val suit = Suit.values()[indexInType % 4]
            val symbol = suit.symbol
            val symbolColor = if (suit.isRed) view.context.getColor(R.color.card_text_red)
                            else view.context.getColor(R.color.card_text_black)

            // Zeichne das Symbol in der Mitte des Slots
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = view.cardW * 0.5f
            paint.color = symbolColor
            paint.alpha = 120
            // Vertikal zentrieren: Text wird von der Baseline gezeichnet
            val yOffset = (view.cardH - paint.textSize) / 2f + paint.textSize * 0.25f
            canvas.drawText(symbol, pos.x + view.cardW / 2f, pos.y + yOffset, paint)
        }

        // Ursprünglicher Rahmen (weiß/rot)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.alpha = 255
        if (pile === view.drag.snapHint) {
            // Ungültiges Ziel kurz rot markieren
            paint.strokeWidth = 5f
            paint.color = Color.argb(220, 220, 40, 40)
            paint.alpha = 220
        } else {
            paint.strokeWidth = 2f
            paint.color = Color.argb(90, 255, 255, 255)
        }
        canvas.drawRoundRect(pos.x, pos.y, pos.x + view.cardW, pos.y + view.cardH, 10f, 10f, paint)
    }

    fun drawHighlight(canvas: Canvas, pos: PointF) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.color = highlightColor
        canvas.drawRoundRect(
            pos.x - 3, pos.y - 3, pos.x + view.cardW + 3, pos.y + view.cardH + 3, 10f, 10f, paint
        )
    }

    /**
     * Gegnerzug-Hervorhebung: halbtransparente Füllung plus kräftiger Rand
     * auf Start- und Zielfeld des letzten gegnerischen Zuges – dieselbe Farbe
     * wie in den anderen drei Layouts (colors.xml, highlight_opponent_move).
     * Nach den Karten zeichnen, damit die Färbung auch die bewegte Karte
     * überdeckt.
     */
    fun drawOpponentMoveHighlight(canvas: Canvas) {
        val move = view.opponentMove() ?: return
        val color = view.context.getColor(R.color.highlight_opponent_move)
        val u = view.cardW / CARD_W
        for (pile in listOf(move.first, move.second)) {
            val rect = view.opponentMoveRect(pile) ?: continue
            paint.style = Paint.Style.FILL
            paint.color = BaseGameView.withAlpha(color, 70)
            canvas.drawRoundRect(rect, 10f, 10f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f * u
            paint.color = BaseGameView.withAlpha(color, 230)
            canvas.drawRoundRect(rect, 10f, 10f, paint)
        }
    }

    /**
     * Nur Debug-Builds: Zeichnet während eines Drags für jeden Ziel-Stapel das
     * exakte Rechteck, das beim Loslassen getestet wird (bei Tableau-Reihen
     * die komplette Fächerung via pileRect, sonst topRect). Grün = Stapel,
     * der den Zug aktuell annimmt (mind.
     * GameDragController.DROP_OVERLAP_FRACTION Überlappung + gültiger Zug,
     * exakt wie im ACTION_UP-Drop), Rot = genug Überlappung, aber ungültiger
     * Zug, Gelb = etwas Überlappung, unter dem Schwellwert, Cyan = keine
     * Überlappung. Dazu das Rechteck der gezogenen Karte und die maximale
     * Überlappung in Prozent.
     */
    fun drawDebugDropZones(canvas: Canvas) {
        val from = view.drag.dragFrom ?: return
        val target = view.drag.findDropTarget(from)
        val overlaps = view.game.allPiles.filter { it !== from }.map { it to view.pileRect(it) }
        val best = overlaps.maxOfOrNull { (_, r) -> view.drag.dropOverlap(r) } ?: 0f
        for ((p, r) in overlaps) {
            val ov = view.drag.dropOverlap(r)
            val isTarget = p === target
            val color = when {
                isTarget -> Color.GREEN
                ov >= GameDragController.DROP_OVERLAP_FRACTION -> Color.RED
                ov > 0f -> Color.YELLOW
                else -> Color.CYAN
            }
            // Halbtransparente Füllung, damit die Zone auch über Karten sichtbar bleibt
            paint.style = Paint.Style.FILL
            paint.color = color
            paint.alpha = if (isTarget) 80 else 40
            canvas.drawRect(r, paint)
            paint.alpha = 255
            // Kräftiger Rand: Ziel-Stapel durchgezogen und extra dick, Rest gestrichelt
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (isTarget) 6f else 4f
            paint.pathEffect = if (isTarget) null else DashPathEffect(floatArrayOf(8f, 5f), 0f)
            canvas.drawRect(r, paint)
            paint.pathEffect = null
        }
        // Rechteck der gezogenen Karte (weiß gestrichelt)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.WHITE
        paint.pathEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f)
        canvas.drawRect(view.drag.dragRect(), paint)
        paint.pathEffect = null
        // Maximale Überlappung in Prozent über der gezogenen Karte anzeigen
        if (best > 0f) {
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.LEFT
            paint.textSize = 13f * (view.cardW / 40f).coerceAtLeast(1f)
            canvas.drawText("${(best * 100).toInt()} %", view.drag.dragPos.x, view.drag.dragPos.y - 6f, paint)
        }
    }

    fun drawCard(
        canvas: Canvas,
        card: Card,
        x: Float,
        y: Float,
        alignRight: Boolean = false,
        invalid: Boolean = false
    ) = drawCardAt(canvas, card, x, y, view.cardW, alignRight, invalid)

    /** Zeichnet eine Karte mit expliziter Breite (z. B. vergrößert im Detail-Overlay). */
    fun drawCardAt(
        canvas: Canvas,
        card: Card,
        x: Float,
        y: Float,
        w: Float,
        alignRight: Boolean = false,
        invalid: Boolean = false
    ) {
        drawCardContents(canvas, card, x, y, w, alignRight, invalid)
    }

    private fun drawCardContents(
        canvas: Canvas,
        card: Card,
        x: Float,
        y: Float,
        w: Float,
        alignRight: Boolean,
        invalid: Boolean
    ) {
        val h = w * 1.45f
        if (cardStyle == CardStyle.CLASSIC) {
            val bitmap = cardArt.bitmap(card, w, h)
            // Klassik-PNGs immer voll deckend zeichnen (Issue #18): kein Alpha
            // aus vorherigen Zeichenoperationen (z. B. Trennlinien) auf die Bitmap übertragen
            paint.alpha = 255
            canvas.drawBitmap(bitmap, x, y, paint)
        } else {
            drawFaceCanvas(canvas, card, x, y, w, h, alignRight)
        }

        if (invalid) {
            // Roter Rahmen für ungültige Züge
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f
            paint.color = Color.rgb(220, 30, 30)
            canvas.drawRect(RectF(x, y, x + w, y + h), paint)
        }
    }

    /** MODERN-Stil: Karte per Canvas zeichnen (Rang + Symbol). */
    private fun drawFaceCanvas(canvas: Canvas, card: Card, x: Float, y: Float, w: Float, h: Float, alignRight: Boolean) {
        val rect = RectF(x + 2, y, x + w - 2, y + h)
        paint.style = Paint.Style.FILL
        paint.color = when {
            card.faceUp -> Color.WHITE
            card.owner == 0 -> Color.rgb(165, 32, 40)
            else -> Color.rgb(28, 28, 34)
        }
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = if (card.faceUp) Color.DKGRAY else Color.WHITE
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        if (!card.faceUp) return
        val color = if (card.suit.isRed) Color.rgb(200, 20, 30) else Color.BLACK
        val cx = if (alignRight) x + w * 0.72f else x + w * 0.28f
        drawText(canvas, card.rankText, cx, y + h * 0.28f, w * 0.4f, color)
        drawText(canvas, card.suit.symbol, cx, y + h * 0.58f, w * 0.42f, color)
    }

    private fun drawText(canvas: Canvas, text: String, x: Float, y: Float, size: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        paint.color = color
        canvas.drawText(text, x, y, paint)
    }

    private companion object {
        private val INK = Color.parseColor("#171717")
    }
}
