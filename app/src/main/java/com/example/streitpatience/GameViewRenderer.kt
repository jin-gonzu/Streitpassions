package com.example.streitpatience

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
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
    var cardStyle: CardStyle = CardStyle.MODERN

    private val cardArt by lazy { CardArt(view.context) }

    /** Karten-Skalierung (Styling-Paket Punkt 4): Strichstärken folgen der
     *  Kartenbreite statt fixer Pixel. */
    private val cardU: Float get() = view.cardW / CARD_W

    /** Ecken-Radius der Karten (Styling-Paket Punkt 4): cardW * 0.09 statt
     *  fixer 10f – passend zu CARD_RADIUS*u der übrigen Layouts. */
    private val cardRadius: Float get() = view.cardW * 0.09f

    /** Gibt den Bitmap-Cache der Kartenbilder frei (Speicherdruck); der Cache
     *  füllt sich beim nächsten Zeichnen erneut on demand. */
    fun clearCardArtCache() {
        cardArt.clearCache()
    }

    // ========== Board ==========

    /** Zeichnet die Slot-Umrandungen aller Stapel und die Spaltenlabels. */
    fun drawPileSlots(canvas: Canvas) {
        for (pile in view.game.allPiles) {
            val pos = view.positions.getValue(pile)
            drawSlot(canvas, pile, pos)
        }
        drawColumnLabels(canvas)
    }

    /** Dezente Beschriftung der vier Spalten über der ersten Tableau-Reihe. */
    private fun drawColumnLabels(canvas: Canvas) {
        val y = view.positions.getValue(view.game.tableau[0]).y - 6f * cardU
        val size = 6.5f * cardU
        val color = Color.argb(150, 255, 255, 255)
        fun label(pile: Pile, text: String) {
            val pos = view.positions.getValue(pile)
            drawText(canvas, text.uppercase(), pos.x + view.cardW / 2f, y, size, color)
        }
        label(view.game.tableau[0], view.context.getString(R.string.pile_label_tableau))
        label(view.game.foundations[0], view.context.getString(R.string.pile_label_foundation))
        label(view.game.foundations[4], view.context.getString(R.string.pile_label_foundation))
        label(view.game.tableau[4], view.context.getString(R.string.pile_label_tableau))
    }

    /** Zeichnet die Karten aller Stapel; gezogene/snappende Karten werden ausgelassen. */
    fun drawPileCards(canvas: Canvas) {
        for (pile in view.game.allPiles) {
            val pos = view.positions.getValue(pile)
            val hasCountLabel = pile.type == PileType.HAND ||
                pile.type == PileType.WASTE || pile.type == PileType.RESERVE
            val count = pile.cards.size -
                (if (pile === view.drag.dragFrom) view.drag.dragCount else 0) -
                (if (pile === view.drag.snapPile) 1 else 0)
            if (count <= 0) {
                // Auch leere Spieler-Stapel bleiben durch Beschriftung und Zähler erkennbar.
                if (pile.cards.isEmpty() && hasCountLabel) {
                    val u = view.cardW / CARD_W
                    drawCountChip(canvas, pile, pos.x + view.cardW / 2,
                        pos.y + view.cardH + 9f * u)
                }
                continue
            }
            if (pile.type == PileType.TABLEAU) {
                val s = view.step(pile, pile.cards.size)
                for (i in 0 until count) {
                    // alignRight: der sichtbare Kartenrand bleibt lesbar
                    drawCard(canvas, pile.cards[i], pos.x + i * s, pos.y,
                        alignRight = s < 0)
                }
            } else {
                drawCard(canvas, pile.cards[count - 1], pos.x, pos.y)
                if (hasCountLabel) {
                    // Chip UNTER dem Stapel (nicht überlappend): y = Unterkante + halbe Chip-Höhe + Gap
                    val u = view.cardW / CARD_W
                    drawCountChip(canvas, pile, pos.x + view.cardW / 2,
                        pos.y + view.cardH + 9f * u)
                }
            }
        }
    }

    /** Count-Chip mit Kartenzahl und Stapelname, auch für leere Spieler-Stapel. */
    private fun drawCountChip(canvas: Canvas, pile: Pile, centerX: Float, y: Float) {
        val label = when (pile.type) {
            PileType.HAND -> view.context.getString(R.string.pile_label_hand)
            PileType.WASTE -> view.context.getString(R.string.pile_label_waste)
            PileType.RESERVE -> view.context.getString(R.string.pile_label_reserve)
            else -> return
        }
        val u = view.cardW / CARD_W
        val text = view.context.getString(R.string.pile_count_label, pile.cards.size, label)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.MONOSPACE
        paint.textSize = 8f * u
        val pad = 4f * u
        val chipH = paint.textSize * 1.5f
        val rect = RectF(
            centerX - paint.measureText(text) / 2f - pad, y - chipH / 2f,
            centerX + paint.measureText(text) / 2f + pad, y + chipH / 2f
        )
        paint.color = view.context.getColor(R.color.board_count_chip_bg)
        canvas.drawRoundRect(rect, 999f, 999f, paint)
        paint.color = Color.argb(230, 255, 255, 255)
        canvas.drawText(text, centerX, y - (paint.descent() + paint.ascent()) / 2f, paint)
        paint.typeface = null
    }

    /** Zeichnet die zwei dauerhaften Zonen-Panels (Gegner oben, Spieler unten)
     *  statt der früheren Trennlinien und Ein-Zonen-Markierung: Geometrie wie
     *  bisher über [BoardLayout.zoneRect] plus boardTop-Versatz, Rand 4u nach
     *  innen, Ecken 14u, Füllung board_zone_panel (Spielfeld-Redesign Punkt 1).
     *  Zentriertes Label = Spielername (view.name wie im End-Screen), 12u,
     *  Weiß mit 75 % Alpha, Uppercase, Letterspacing – ohne Punkte/Statistik.
     *  Die Zone des Spielers am Zug bekommt zusätzlich einen 1.5u-Rand in
     *  board_zone_active_stroke; die inaktive Zone bleibt ohne Rand. */
    fun drawZonePanels(canvas: Canvas) {
        val layout = view.boardLayout ?: return
        val u = view.width / REF_W
        val inset = 4f * u
        val radius = 14f * u
        for (player in 0..1) {
            val zr = layout.zoneRect(player)
            val rect = RectF(
                zr.left + inset, zr.top + view.boardTop + inset,
                zr.right - inset, zr.bottom + view.boardTop - inset
            )
            paint.style = Paint.Style.FILL
            paint.color = view.context.getColor(R.color.board_zone_panel)
            canvas.drawRoundRect(rect, radius, radius, paint)
            if (player == view.game.currentPlayer) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.5f * u
                paint.color = view.context.getColor(R.color.board_zone_active_stroke)
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 12f * u
            paint.letterSpacing = 0.1f
            paint.color = Color.argb(191, 255, 255, 255)
            canvas.drawText(
                view.name(player).uppercase(), rect.centerX(),
                rect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
            )
            paint.letterSpacing = 0f
        }
    }

    /** Gültige Ziel-Stapel während des Ziehens hervorheben. */
    fun drawValidTargets(canvas: Canvas) {
        if (!view.moveHintsEnabled) return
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
     *  eine von der vergrößerten Handkarte gegriffene Karte zieht in ihrer Größe.
     *  Die gezogene Karte ist ~6 % größer (GameDragController.DRAG_SCALE) und
     *  liegt mit Schatten über dem Brett – den zeichnet drawCardContents seit
     *  dem Spielfeld-Redesign (Punkt 5) für beide Stile einheitlich. */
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
     * der anderen drei Layouts – und gegen die KI rechts daneben der
     * „Undo“-Button (Issue #80). Solange kein Anspruch offen ist, liegt in der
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

    /** Klopfen-Pille („Stopp!“-Ruf) der unteren Interaktionszeile (Spielfeld-
     *  Redesign Punkt 6): Füllung knock_terracotta. Aktiviert: satt gefüllt,
     *  Text Weiß 100 %. Deaktiviert: nur Umriss (Weiß Alpha 28, 1.5u) plus
     *  schwache Füllung (Alpha 20), Text Weiß 55 % – identisch zur
     *  Klopfen-Pille in BaseGameView.drawKnockPill. Geometrie (und die
     *  Undo-Pille rechts daneben, Issue #80) kommt aus der zentralen
     *  BaseGameView.layoutActionButtons, damit beide Layouts identisch
     *  bleiben. */
    private fun drawKnockButton(canvas: Canvas, enabled: Boolean) {
        val u = view.width / REF_W
        // Zentrale Layout-Berechnung für Klopfen/Undo (Issue #80)
        view.layoutActionButtons(view.actionsRect, u)
        val knockR = 8f * u
        val knockColor = view.context.getColor(R.color.knock_terracotta)
        paint.style = Paint.Style.FILL
        paint.color = if (enabled) knockColor else BaseGameView.withAlpha(knockColor, 20)
        canvas.drawRoundRect(view.knockRect, knockR, knockR, paint)
        if (!enabled) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f * u
            paint.color = Color.argb(28, 255, 255, 255)
            canvas.drawRoundRect(view.knockRect, knockR, knockR, paint)
        }
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 13f * u
        paint.color = if (enabled) Color.WHITE else Color.argb(140, 255, 255, 255)
        canvas.drawText(
            view.context.getString(R.string.klopfen_button_label), view.knockRect.centerX(),
            view.knockRect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
        )
        // Undo-Pille rechts neben Klopfen (Issue #80: nur gegen die KI) –
        // gemeinsamer Zeichen-Pfad mit der Basis für identisches Layout.
        view.drawUndoPill(canvas, u, view.undoAvailable())
    }

    // ========== HUD-Leiste oben (Issue #29, TopBar-Design-Skizze des Users) ==========

    /**
     * HUD-Leiste oben: Der komplette TopBar-Inhalt (Zurück-Pfeil, Zug-Status-
     * Pille, Timer, Überlauf-Menü) zeichnet die gemeinsame Funktion
     * [BaseGameView.drawTopBar] – mit Weiß als Icon-/Textfarbe (passt sich dem
     * dunklen Tisch des klassischen Layouts an). Geometrie und Touch-Rechtecke
     * (view.backRect/view.menuRect) sind damit identisch zu den übrigen drei
     * Layouts. Tippen auf ← meldet [GameView.onBackClick] (Sicherheits-Dialog),
     * auf ⋮ [GameView.onMenuClick].
     */
    fun drawHud(canvas: Canvas) {
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val u = w / REF_W
        val v = h / REF_H
        val rect = RectF(0f, 0f, w, HUD_H * v)

        // Kein Balken-Hintergrund: transparent, der grüne Tisch scheint durch.
        view.drawTopBar(canvas, rect, u, Color.WHITE)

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
        // Nur Sieg oder angenommenes Remis zeigen den End-Screen;
        // ein offenes Remis-Angebot pausiert die Partie ohne End-Screen.
        if (!view.game.isGameOver() || view.game.drawOfferPending) return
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

    /** Slot (Spielfeld-Redesign Punkte 2/3): Foundation-Stapel bekommen einen
     *  Sockel (Füllung board_socket, Ecken cardW * 0.09) mit zentriertem
     *  Suit-Wasserzeichen statt des normalen Umrisses – HERZ/KARO in
     *  card_text_red (Alpha 110), KREUZ/PIK in Weiß (Alpha 80). Alle übrigen
     *  Slots nur ein einzelner dezenter Rahmen (Weiß Alpha 60, 1.5u). Das
     *  ungültige Ziel während des Snap-Hinweises bleibt rot (drawRoundRect
     *  mit Karten-Eckenradius). */
    fun drawSlot(canvas: Canvas, pile: Pile, pos: PointF) {
        if (pile.type == PileType.FOUNDATION) {
            // Sockel mit Suit-Wasserzeichen (Symbol-Index wie bisher über die
            // Position im Foundations-Array)
            paint.style = Paint.Style.FILL
            paint.color = view.context.getColor(R.color.board_socket)
            canvas.drawRoundRect(
                pos.x, pos.y, pos.x + view.cardW, pos.y + view.cardH,
                cardRadius, cardRadius, paint
            )
            val suit = Suit.values()[view.game.foundations.indexOf(pile) % 4]
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = view.cardW * 0.5f
            paint.color = if (suit.isRed)
                BaseGameView.withAlpha(view.context.getColor(R.color.card_text_red), 110)
            else Color.argb(80, 255, 255, 255)
            // Vertikal zentrieren: Text wird von der Baseline gezeichnet
            val yOffset = (view.cardH - paint.textSize) / 2f + paint.textSize * 0.25f
            canvas.drawText(suit.symbol, pos.x + view.cardW / 2f, pos.y + yOffset, paint)
        }

        // Umriss: Foundation nur als roten Snap-Hinweis, sonst ein Strich
        if (pile.type != PileType.FOUNDATION || pile === view.drag.snapHint) {
            paint.style = Paint.Style.STROKE
            if (pile === view.drag.snapHint) {
                paint.strokeWidth = 5f * cardU
                paint.color = BaseGameView.withAlpha(view.context.getColor(R.color.card_invalid), 220)
            } else {
                paint.strokeWidth = 1.5f * cardU
                paint.color = Color.argb(60, 255, 255, 255)
            }
            canvas.drawRoundRect(
                pos.x, pos.y, pos.x + view.cardW, pos.y + view.cardH,
                cardRadius, cardRadius, paint
            )
        }
    }

    fun drawHighlight(canvas: Canvas, pos: PointF) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f * cardU
        paint.color = highlightColor
        val inset = 3f * cardU
        canvas.drawRoundRect(
            pos.x - inset, pos.y - inset,
            pos.x + view.cardW + inset, pos.y + view.cardH + inset,
            cardRadius, cardRadius, paint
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
            canvas.drawRoundRect(rect, cardRadius, cardRadius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f * u
            paint.color = BaseGameView.withAlpha(color, 230)
            canvas.drawRoundRect(rect, cardRadius, cardRadius, paint)
        }
    }

    /**
     * Kurzer, abklingender Puls auf dem Zielfeld des letzten KI-Kartenzugs
     * (TODO „KI baut in einem Zug eine Folge auf eine Spalte auf“): Das
     * Fenster entspricht der Mindest-Sichtzeit
     * [AiMovePacing.MOVE_MIN_VISIBLE_MS], in der der nächste KI-Schritt
     * wartet. Bei einem Folgeaufbau auf derselben Spalte landen so zwei
     * deutlich getrennte Pulse, und die Einzelzüge verschmelzen nicht zu
     * einem scheinbaren Sequenz-Zug (Hausregel bleibt AUS). Solange der Puls
     * läuft, wird der nächste Frame angefordert, damit er abklingt.
     */
    fun drawAiMoveFlash(canvas: Canvas) {
        val target = view.aiMoveFlashTarget ?: return
        val progress = AiMovePacing.flashProgress(
            SystemClock.elapsedRealtime(), view.aiMoveFlashAtMs
        ) ?: return
        val rect = view.opponentMoveRect(target) ?: return
        val color = view.context.getColor(R.color.highlight_opponent_move)
        paint.style = Paint.Style.FILL
        paint.color = BaseGameView.withAlpha(color, (110 * progress).toInt())
        canvas.drawRoundRect(rect, cardRadius, cardRadius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (2.5f + 3.5f * progress) * cardU
        paint.color = BaseGameView.withAlpha(color, (230 * progress).toInt())
        canvas.drawRoundRect(rect, cardRadius, cardRadius, paint)
        view.postInvalidateOnAnimation()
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

    // ========== Lernhinweis „Klopfen möglich“ ==========

    /** Vorheriger stoppClaimableFor-Wert für die Flanken-Erkennung im GameLog. */
    private var prevStoppClaimable: Int? = null

    /**
     * Lernhinweis in Debug und Release: Badge, sobald gegen den menschlichen
     * Spieler (Spieler 0) ein offener Stopp-Anspruch besteht – die KI also
     * „Stopp!“ rufen könnte (game.stoppClaimableFor == 0). Das Badge liegt
     * zentriert direkt über der unteren Interaktionszeile und nennt den
     * übersehenen Pflichtzug (game.stoppClaimableMove). Nur die technische
     * Flanken-Protokollierung bleibt auf Debug-Builds begrenzt.
     */
    fun drawStoppIndicator(canvas: Canvas) {
        val g = view.game
        val claimable = g.stoppClaimableFor
        if (BuildConfig.DEBUG && g.vsAi && !g.isGameOver() &&
            claimable == 0 && prevStoppClaimable != 0
        ) {
            val m = g.stoppClaimableMove
            GameLog.add(
                "DEBUG Stopp-Anspruch gegen Spieler 0 (ich) offen – KI könnte klopfen" +
                    (m?.let { " – Pflichtzug: ${GameLog.card(it.second)} ${it.first.type} -> ${it.third.type}" } ?: "")
            )
        }
        prevStoppClaimable = claimable
        if (!g.vsAi || g.isGameOver() || claimable != 0) return

        val u = (view.width / REF_W).coerceAtLeast(1f)
        val move = g.stoppClaimableMove
        val detail = move?.let { "${it.second.rankText}${it.second.suit.symbol} ${it.first.type}->${it.third.type}" }
        val lines = listOf(
            view.context.getString(R.string.hint_klopfen_moeglich),
            view.context.getString(R.string.hint_ki_could_knock) + (detail?.let { " ($it)" } ?: "")
        )

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.MONOSPACE
        paint.textSize = 11f * u
        val padX = 10f * u
        val padY = 5f * u
        val lineHeight = paint.textSize * 1.2f
        val tw = lines.maxOf { paint.measureText(it) }
        val cx = view.width / 2f
        val bottom = view.actionsRect.top - 6f * u
        val rect = RectF(
            cx - tw / 2f - padX, bottom - lineHeight * lines.size - 2 * padY,
            cx + tw / 2f + padX, bottom
        )
        // halbtransparente rote Pille mit weißem Rand
        paint.color = Color.argb(210, 178, 34, 34)
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = Color.WHITE
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, paint)
        // Zwei Textzeilen mittig in der Pille
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        val firstLineY = rect.centerY() - (lines.size - 1) * lineHeight / 2f
        lines.forEachIndexed { index, line ->
            canvas.drawText(
                line, cx,
                firstLineY + index * lineHeight - (paint.ascent() + paint.descent()) / 2f,
                paint
            )
        }
        paint.typeface = null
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
        val u = w / CARD_W
        val cardR = w * 0.09f
        // Kartentiefe (Spielfeld-Redesign Punkt 5): Schatten vor JEDER Karte
        // (beide Stile), um 1.5u/2u versetzt, Schwarz Alpha 70, gleicher
        // Eckenradius cardR = w * 0.09.
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(70, 0, 0, 0)
        canvas.drawRoundRect(
            RectF(x + 1.5f * u, y + 2f * u, x + w + 1.5f * u, y + h + 2f * u),
            cardR, cardR, paint
        )
        if (cardStyle == CardStyle.CLASSIC) {
            val bitmap = cardArt.bitmap(card, w, h)
            // Klassik-PNGs immer voll deckend zeichnen (Issue #18): kein Alpha
            // aus vorherigen Zeichenoperationen (z. B. Schatten) auf die Bitmap übertragen
            paint.alpha = 255
            canvas.drawBitmap(bitmap, x, y, paint)
            // Weißer Inset-Rand über der Bitmap (Spielfeld-Redesign Punkt 5)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f
            paint.color = Color.argb(90, 255, 255, 255)
            canvas.drawRoundRect(
                RectF(x + 1f, y + 1f, x + w - 1f, y + h - 1f), cardR, cardR, paint
            )
        } else {
            drawFaceCanvas(canvas, card, x, y, w, h, alignRight)
        }

        if (invalid) {
            // Roter Rahmen für ungültige Züge – gerundet mit cardR
            // (Spielfeld-Redesign Punkt 5), Farbe aus colors.xml
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f * u
            paint.color = view.context.getColor(R.color.card_invalid)
            canvas.drawRoundRect(RectF(x, y, x + w, y + h), cardR, cardR, paint)
        }
    }

    /** MODERN-Stil: Karte per Canvas zeichnen (Rang + Symbol). Rand #E0D8CB
     *  (card_border), Text mit Fake-Bold, Rückseiten-/Textfarben aus
     *  colors.xml, Radius cardW * 0.09 – der Schatten liegt einheitlich in
     *  drawCardContents (Spielfeld-Redesign Punkt 5). */
    private fun drawFaceCanvas(canvas: Canvas, card: Card, x: Float, y: Float, w: Float, h: Float, alignRight: Boolean) {
        val u = w / CARD_W
        val r = w * 0.09f
        val rect = RectF(x + 2f * u, y, x + w - 2f * u, y + h)
        paint.style = Paint.Style.FILL
        paint.color = when {
            card.faceUp -> view.context.getColor(R.color.card_face_up)
            card.owner == 0 -> view.context.getColor(R.color.card_background_red)
            else -> view.context.getColor(R.color.card_background_black)
        }
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * u
        paint.color = if (card.faceUp) view.context.getColor(R.color.card_border)
                      else Color.WHITE
        canvas.drawRoundRect(rect, r, r, paint)
        if (!card.faceUp) return
        val color = view.context.getColor(
            if (card.suit.isRed) R.color.card_text_red else R.color.card_text_black
        )
        val cx = if (alignRight) x + w * 0.72f else x + w * 0.28f
        paint.isFakeBoldText = true
        drawText(canvas, card.rankText, cx, y + h * 0.28f, w * 0.4f, color)
        drawText(canvas, card.suit.symbol, cx, y + h * 0.58f, w * 0.42f, color)
        paint.isFakeBoldText = false
    }

    private fun drawText(canvas: Canvas, text: String, x: Float, y: Float, size: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        paint.color = color
        canvas.drawText(text, x, y, paint)
    }
}
