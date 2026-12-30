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
import android.text.TextUtils
import android.text.TextPaint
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

    /** Größen der Karten-Texte (Rang + Suit-Symbol) in px – Ergebnis von
     *  [computeCardTextSizes] (Issue #76), als reine Datenklasse damit die
     *  Berechnung in Unit-Tests prüfbar ist. */
    internal data class CardTextSizes(val rankSize: Float, val suitSize: Float)

    /** Ergebnis der Namens-Layoutberechnung: höchstens zwei Zeilen und die dabei
     *  verwendete Schriftgröße. */
    internal data class PlayerNameLayout(val lines: List<String>, val textSize: Float)

    companion object {
        /** Maximaler Wachstumsfaktor der Karten-Texte bei großer Systemschrift
         *  (Begründung siehe [computeCardTextSizes]). */
        private const val MAX_FONT_FACTOR = 1.3f

        /** Maximale Textbreite als Anteil der Kartenbreite: Der Text ist um
         *  0.28w (bzw. 0.72w bei alignRight) zentriert – bei 52 % bleiben
         *  links/rechts je ~2 % Kartenbreite Rand, der Text verlässt die
         *  Karte also horizontal nie. */
        private const val MAX_TEXT_W = 0.52f

        /**
         * Issue #76: Größen der Karten-Texte (Rang + Suit) in px – reine
         * Funktion (Breitenmessung als Lambda), damit sie in Unit-Tests
         * prüfbar ist. [fontScale] ist der System-Schriftfaktor
         * (scaledDensity / density), bewusst geräteunabhängig statt absoluter
         * sp-Werte, damit kleine Displays nicht brechen:
         * - font_scale 1.0 = Faktor 1.0 = exakt heutiges Aussehen
         *   (Rang w*0.40, Suit w*0.42).
         * - Kleinere Systemschrift verkleinert die Karten-Texte NIE unter das
         *   heutige Maß (Faktor nach unten auf 1.0 geclampt).
         * - Wachsen ist bis [MAX_FONT_FACTOR] erlaubt. Die Grenze ist vertikal
         *   begründet: Rang- und Suit-Grundlinie bleiben fest bei 0.28h/0.58h
         *   (h = 1.45w) – mit den echten Glyphenhöhen (Roboto-Ziffern 0.72em,
         *   Kreuz-Symbol 0.75em) lägen Rang-Oberkante bzw. die Vertikal-Lücke
         *   zwischen Rang und Suit ab Faktor ~1.4 am Kartenrand/überlappend;
         *   1.3 hält beides sicher auf der Karte.
         * - Zusätzlich fit-clampt die Breitenmessung [measure] auf
         *   [MAX_TEXT_W] der Kartenbreite, damit der zentrierte Text die
         *   Karte horizontal nie verlässt – das betrifft vor allem den
         *   zweistelligen Rank „10" bei großer Systemschrift. Die heutigen
         *   Größen (Faktor 1.0) liegen deutlich unter der Grenze und werden
         *   daher nie angetastet.
         */
        internal fun computeCardTextSizes(
            cardW: Float,
            rankText: String,
            suitSymbol: String,
            fontScale: Float,
            measure: (String, Float) -> Float
        ): CardTextSizes {
            val factor = fontScale.coerceIn(1f, MAX_FONT_FACTOR)
            var rankSize = cardW * 0.40f * factor
            var suitSize = cardW * 0.42f * factor
            val maxW = cardW * MAX_TEXT_W
            // Breitenverhältnisse skalieren linear mit der Schriftgröße –
            // ein proportionaler Clamp-Schritt genügt daher exakt.
            val rankW = measure(rankText, rankSize)
            if (rankW > maxW) rankSize *= maxW / rankW
            val suitW = measure(suitSymbol, suitSize)
            if (suitW > maxW) suitSize *= maxW / suitW
            return CardTextSizes(rankSize, suitSize)
        }

        /** Foundation-Platzhalter: Schwarze Suits mit Text-Variation-Selector,
         *  damit Android sie nicht als dunkle Color-Emoji statt einfärbbarem
         *  Text rendert. Rote Suits bleiben unverändert. */
        internal fun foundationSymbol(suit: Suit): String =
            if (suit.isRed) suit.symbol else suit.symbol + "\uFE0E"

        /**
         * Layoutet einen Spielernamen für den freien Zonenbereich. Passt der Name
         * nicht in eine Zeile, werden höchstens zwei Zeilen verwendet. Erst wenn
         * auch die Mindestschriftgröße nicht reicht, wird der Text gekürzt.
         * Die Breitenmessung und das Ellipsize werden injiziert, damit die Logik
         * ohne Android in Unit-Tests prüfbar bleibt.
         */
        internal fun layoutPlayerName(
            name: String,
            baseSize: Float,
            minSize: Float,
            maxWidth: Float,
            measure: (String, Float) -> Float,
            ellipsize: (String, Float, Float) -> String
        ): PlayerNameLayout {
            val text = name.trim()
            if (text.isEmpty() || maxWidth <= 0f) {
                return PlayerNameLayout(emptyList(), baseSize)
            }
            val minimum = minSize.coerceIn(0.1f, baseSize)

            fun wrap(size: Float): List<String> =
                wrapPlayerName(text, maxWidth, size, measure)

            fun fits(lines: List<String>, size: Float): Boolean =
                lines.size <= 2 && lines.all { measure(it, size) <= maxWidth + 0.01f }

            val baseLines = wrap(baseSize)
            if (fits(baseLines, baseSize)) {
                return PlayerNameLayout(baseLines, baseSize)
            }

            val minLines = wrap(minimum)
            if (fits(minLines, minimum)) {
                // Größte Schrift suchen, bei der der Name noch auf zwei Zeilen passt.
                var low = minimum
                var high = baseSize
                repeat(8) {
                    val middle = (low + high) / 2f
                    if (fits(wrap(middle), middle)) low = middle else high = middle
                }
                return PlayerNameLayout(wrap(low), low)
            }

            // Letztes Netz für extrem schmale Views: zwei Zeilen, Rest ellipsisiert.
            val fallback = listOf(
                minLines.first(),
                minLines.drop(1).joinToString(" ")
            )
            return PlayerNameLayout(
                fallback.map { ellipsize(it, minimum, maxWidth) },
                minimum
            )
        }

        /** Bricht Text an Leerzeichen um und teilt überbreite einzelne Wörter. */
        private fun wrapPlayerName(
            text: String,
            maxWidth: Float,
            size: Float,
            measure: (String, Float) -> Float
        ): List<String> {
            if (measure(text, size) <= maxWidth + 0.01f) return listOf(text)
            val lines = mutableListOf<String>()
            var current = ""

            fun flush() {
                if (current.isNotEmpty()) {
                    lines += current
                    current = ""
                }
            }

            for (word in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (measure(candidate, size) <= maxWidth + 0.01f) {
                    current = candidate
                    continue
                }
                flush()
                var remaining = word
                while (remaining.length > 1 && measure(remaining, size) > maxWidth + 0.01f) {
                    val prefixLength = fittingPrefixLength(remaining, maxWidth, size, measure)
                    if (prefixLength == 0) break
                    lines += remaining.substring(0, prefixLength)
                    remaining = remaining.substring(prefixLength)
                }
                current = remaining
            }
            flush()
            return lines.ifEmpty { listOf(text) }
        }

        private fun fittingPrefixLength(
            text: String,
            maxWidth: Float,
            size: Float,
            measure: (String, Float) -> Float
        ): Int {
            var low = 0
            var high = text.length
            while (low < high) {
                val middle = (low + high + 1) / 2
                if (measure(text.substring(0, middle), size) <= maxWidth + 0.01f) {
                    low = middle
                } else {
                    high = middle - 1
                }
            }
            return low
        }
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val highlightColor = view.context.getColor(R.color.highlight_valid)

    /** Darstellungsstil der Karten in diesem Layout (aus den Einstellungen pro Layout). */
    var cardStyle: CardStyle = CardStyle.MODERN

    private val cardArt by lazy { CardArt(view.context) }

    /** Karten-Skalierung (Styling-Paket Punkt 4): Strichstärken folgen der
     *  Kartenbreite statt fixer Pixel. */
    private val cardU: Float get() = view.cardW / CARD_W

    /** Ecken-Radius der Karten (Styling-Paket Punkt 4): cardW * 0.09 statt
     *  fixer 10f. */
    private val cardRadius: Float get() = view.cardW * 0.09f

    /** Gemeinsamer Skalierungsfaktor der Board-Beschriftungen (Issue #76,
     *  Muster wie [computeCardTextSizes]): scaledDensity/density = System-
     *  Schriftfaktor, geräteunabhängig – font_scale 1.0 = Faktor 1.0 = exakt
     *  heutiges Aussehen; kleinere Systemschrift verkleinert die
     *  Beschriftungen nie unter das heutige Maß (Clamp bei 1.0), Wachstum
     *  bis [MAX_FONT_FACTOR] (1.3). scaledDensity ist ab compileSdk 37
     *  deprecated; der direkte Zugriff bleibt hier bewusst (Muster wie
     *  drawFaceCanvas/EndScreen), da er die tatsächliche System-
     *  Schriftgröße inkl. OEM-Anpassungen abbildet. */
    private val uiFontScale: Float
        @Suppress("DEPRECATION") get() {
            val metrics = view.context.resources.displayMetrics
            return (metrics.scaledDensity / metrics.density).coerceIn(1f, MAX_FONT_FACTOR)
        }

    /**
     * Issue #76 (Board-Beschriftungen): Skaliert [baseSize] mit der System-
     * Schriftgröße ([uiFontScale]) und passt den Text anschließend an das
     * Breitenbudget [availW] an: Überbreite Texte werden zuerst proportional
     * verkleinert, aber nie unter die unskalierte Basisgröße; reicht auch
     * das nicht (sehr schmale Views), wird mit TextUtils.ellipsize gekürzt.
     * Bei font_scale <= 1.0 wird nichts angepasst – Rückgabe ist dann exakt
     * Basisgröße und unveränderter Text (heutiges Aussehen). Gemessen wird
     * mit der aktuellen Paint; der Aufrufer zeichnet mit derselben
     * Konfiguration (dieselbe Paint-Instanz), damit Messung und Ausgabe
     * zusammenpassen.
     */
    private fun scaledFittedText(text: String, baseSize: Float, availW: Float): Pair<Float, String> {
        val factor = uiFontScale
        if (factor <= 1f) return baseSize to text
        var size = baseSize * factor
        paint.textSize = size
        val width = paint.measureText(text)
        if (width > availW) {
            size = (size * availW / width).coerceAtLeast(baseSize)
            paint.textSize = size
        }
        var fitted = text
        if (paint.measureText(fitted) > availW) {
            fitted = TextUtils.ellipsize(
                fitted, TextPaint(paint), availW, TextUtils.TruncateAt.END
            ).toString()
        }
        return size to fitted
    }

    /** Gibt den Bitmap-Cache der Kartenbilder frei (Speicherdruck); der Cache
     *  füllt sich beim nächsten Zeichnen erneut on demand. */
    fun clearCardArtCache() {
        cardArt.clearCache()
    }

    // ========== Board ==========

    /** Zeichnet die Slot-Umrandungen aller Stapel. Die Stapel-Erklärung steht
     *  mit einer Grafik im Regeln-Dialog, nicht dauerhaft auf dem Spielfeld. */
    fun drawPileSlots(canvas: Canvas) {
        for (pile in view.game.allPiles) {
            val pos = view.positions.getValue(pile)
            drawSlot(canvas, pile, pos)
        }
    }

    /** Zeichnet die Karten aller Stapel; gezogene/snappende/animierte Karten werden ausgelassen. */
    fun drawPileCards(canvas: Canvas) {
        // Count-Chips werden gesammelt und erst NACH allen Karten über
        // drawCountChips gezeichnet: Dort werden sie gemeinsam pro Spielerzone
        // layoutet, damit kein Chip über das Zonen-Panel hinausragt und sich
        // keine Chips überlappen (Bugfix, Details siehe drawCountChips).
        val chipRequests = mutableListOf<CountChipRequest>()
        // Während der KI-Fliganimation wird die animierende Karte am Zielstapel
        // ausgelassen – sie wird stattdessen von drawAiMoveAnimation an der
        // interpolierten Position gezeichnet.
        val aiAnimating = view.aiAnimCard != null && view.aiAnimAtMs != null &&
            (SystemClock.elapsedRealtime() - (view.aiAnimAtMs ?: 0L)) < GameView.AI_ANIM_DURATION_MS
        for (pile in view.game.allPiles) {
            val pos = view.positions.getValue(pile)
            val hasCountLabel = pile.type == PileType.HAND ||
                pile.type == PileType.WASTE || pile.type == PileType.RESERVE
            val count = pile.cards.size -
                (if (pile === view.drag.dragFrom) view.drag.dragCount else 0) -
                (if (pile === view.drag.snapPile) 1 else 0) -
                (if (aiAnimating && pile === view.aiAnimTo) 1 else 0)
            if (count <= 0) {
                // Auch leere Spieler-Stapel bleiben durch Beschriftung und Zähler erkennbar.
                if (pile.cards.isEmpty() && hasCountLabel) {
                    chipRequests += CountChipRequest(pile, pos.x + view.cardW / 2, pos.y + view.cardH)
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
                val topCard = pile.cards[count - 1]
                if (count == pile.cards.size && view.game.isFoundationComplete(pile)) {
                    // Vollendeter Ass-Stapel: wie im realen Spiel umgedreht –
                    // statt des Königs liegt der Kartenrücken oben. Beim
                    // Umdrehen kommt das Ass (unterste Karte) zu oberst, seine
                    // Rückenfarbe (Owner) wird gezeigt. Der count-Gleichstand
                    // sorgt dafür, dass während einer Snap-/KI-Animation auf
                    // den Stapel noch die darunterliegende Karte gezeichnet
                    // wird und der Rücken erst mit dem König erscheint.
                    drawCard(
                        canvas,
                        Card(topCard.suit, topCard.rank, pile.cards.first().owner, faceUp = false),
                        pos.x, pos.y
                    )
                } else {
                    drawCard(canvas, topCard, pos.x, pos.y)
                }
                if (hasCountLabel) {
                    chipRequests += CountChipRequest(pile, pos.x + view.cardW / 2, pos.y + view.cardH)
                }
            }
        }
        drawCountChips(canvas, chipRequests)
    }

    // Count-Chip-Metriken in Karten-Einheiten (cardU = cardW / CARD_W) – zentral,
    // damit die Breitenmessung in drawCountChips und das Zeichnen in
    // drawCountChip nicht auseinanderlaufen. Die Schrift ist bewusst einen Tick
    // kleiner (7u statt 8u), damit der Chip zwischen Kartenunterkante und
    // Panelrand Platz hat (Bugfix: vorher ragte er über die Panel-Kante).
    // Issue #76 (Board-Beschriftungen): chipTextSize skaliert mit der System-
    // Schriftgröße ([uiFontScale], Clamp [1.0, 1.3]; font_scale 1.0 = exakt
    // unverändert); chipHeight und die Breitenmessung leiten sich direkt
    // mit ab, das Zonen-Layout (Panel-Clamping, Fallback auf die nackte
    // Anzahl) bleibt unverändert.
    private val chipTextSize: Float get() = 7f * cardU * uiFontScale
    private val chipPad: Float get() = 3f * cardU
    private val chipHeight: Float get() = chipTextSize * 1.5f

    /** Auftrag für einen Count-Chip: Stapel, gewünschte Chip-Mitte (x) und
    *  Unterkante des Stapels – der Chip soll zentriert darunter sitzen. */
    private data class CountChipRequest(val pile: Pile, val centerX: Float, val cardBottomY: Float)

    /** Ein Count-Chip im Zonen-Layout: Text, gewünschte Stapelmitte, halbe
    *  Breite (gemessen) und die vom Layout gesetzte Position. */
    private data class CountChip(
        val text: String,
        val desiredCenterX: Float,
        val cardBottomY: Float,
        val halfWidth: Float,
        var centerX: Float = desiredCenterX,
        var centerY: Float = cardBottomY
    )

    /** Text des Count-Chips: Anzahl + Stapelname (z. B. „35 Hand“), auch für
    *  leere Stapel – das Design aus ui-first-slice bleibt erhalten. */
    private fun countChipText(pile: Pile): String {
        val label = when (pile.type) {
            PileType.HAND -> view.context.getString(R.string.pile_label_hand)
            PileType.WASTE -> view.context.getString(R.string.pile_label_waste)
            PileType.RESERVE -> view.context.getString(R.string.pile_label_reserve)
            else -> return pile.cards.size.toString()
        }
        return view.context.getString(R.string.pile_count_label, pile.cards.size, label)
    }

    /** Spielerzone (0/1), zu der [pile] gehört, oder null. */
    private fun zonePlayerOf(pile: Pile): Int? {
        val g = view.game
        for (p in 0..1) {
            if (pile === g.hands[p] || pile === g.wastes[p] || pile === g.reserves[p]) return p
        }
        return null
    }

    /** Panel-Rechteck einer Spielerzone – exakt dieselbe Geometrie wie in
    *  [drawZonePanels] (zoneRect + boardTop, 4u-Inset bezogen auf die
    *  View-Breite), damit die Count-Chips garantiert innerhalb des sichtbaren
    *  Panels bleiben. */
    private fun zonePanelRect(player: Int): RectF? {
        val layout = view.boardLayout ?: return null
        val inset = 4f * (view.width / REF_W)
        val zr = layout.zoneRect(player)
        return RectF(
            zr.left + inset, zr.top + view.boardTop + inset,
            zr.right - inset, zr.bottom + view.boardTop - inset
        )
    }

    /**
    * Zeichnet die Count-Chips (Anzahl + Stapelname, auch für leere Stapel)
    * aller Spieler-Stapel – gemeinsam PRO SPIELERZONE layoutet (Bugfix: vorher
    * wurde jeder Chip einzeln unter seinem Stapel gezeichnet; die Chips
    * hingen über die Kante des Zonen-Panels, und die von Ablage und Hand
    * überlappten einander, weil ihre Stapel-Zentren nur etwa eine Kartenbreite
    * auseinander liegen, die Chips aber breiter sind).
    *
    * Lösung pro Zone (Details in [layoutZoneChips]):
    * - Panel-Geometrie exakt wie [drawZonePanels] ([zonePanelRect]); jeder
    *   Chip wird komplett INNERHALB des Panels positioniert (vertikal und
    *   horizontal geclampt, mit Abstand zum Rand).
    * - Benachbarte Chips halten einen Mindestabstand; reicht der Platz an den
    *   Stapel-Zentren nicht, werden die Chips innerhalb des Panels
    *   auseinander geschoben (erst nach rechts, bei Überlauf am rechten Rand
    *   zurück nach links).
    * - Reicht selbst das nicht (sehr schmale Views), wird als Fallback nur
    *   die Anzahl ohne Stapelname gezeigt.
    */
    private fun drawCountChips(canvas: Canvas, requests: List<CountChipRequest>) {
        if (requests.isEmpty()) return
        val margin = 1.5f * (view.width / REF_W) // Abstand Chip -> Panelrand
        val minGap = 3f * cardU                  // Mindestabstand benachbarter Chips

        // Paint für die Breitenmessung wie in [drawCountChip] konfigurieren
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.MONOSPACE
        paint.textSize = chipTextSize

        for ((player, zoneRequests) in requests.groupBy { zonePlayerOf(it.pile) }) {
            val panel = player?.let { zonePanelRect(it) }
            if (panel == null) {
                // Defensive: ohne Zone/Panel wie bisher ungeclampt zeichnen
                for (req in zoneRequests) {
                    drawCountChip(canvas, countChipText(req.pile), req.centerX,
                        req.cardBottomY + 7.5f * cardU)
                }
                continue
            }
            var chips = zoneRequests.map { req ->
                val text = countChipText(req.pile)
                CountChip(text, req.centerX, req.cardBottomY, paint.measureText(text) / 2f + chipPad)
            }.sortedBy { it.desiredCenterX }
            if (!layoutZoneChips(chips, panel, margin, minGap)) {
                // Fallback (sehr schmale Views): nur die Anzahl ohne Stapelname
                chips = zoneRequests.map { req ->
                    val text = req.pile.cards.size.toString()
                    CountChip(text, req.centerX, req.cardBottomY, paint.measureText(text) / 2f + chipPad)
                }.sortedBy { it.desiredCenterX }
                layoutZoneChips(chips, panel, margin, minGap)
            }
            for (chip in chips) drawCountChip(canvas, chip.text, chip.centerX, chip.centerY)
        }
        paint.typeface = null
    }

    /**
    * Layoutet die Chips EINER Spielerzone innerhalb [panel] (Bugfix, siehe
    * [drawCountChips]): vertikal wie bisher unter den Karten, aber komplett
    * im Panel geclampt; horizontal mit Mindestabstand [minGap] – werden die
    * Chips an ihren Stapel-Zentren zu eng, schiebt ein Vorwärts-Pass sie nach
    * rechts auseinander und bei Überlauf am rechten Panelrand ein
    * Rückwärts-Pass sie nach links zurück. Gibt false zurück, wenn auch das
    * Auseinanderschieben nicht reicht (dann kürzt der Aufrufer den Text).
    */
    private fun layoutZoneChips(
        chips: List<CountChip>, panel: RectF, margin: Float, minGap: Float
    ): Boolean {
        if (chips.isEmpty()) return true
        val halfH = chipHeight / 2f
        // Vertikal: gewünschte Position unter dem Stapel, ins Panel geclampt
        val minY = panel.top + margin + halfH
        val maxY = panel.bottom - margin - halfH
        for (chip in chips) {
            val desiredY = chip.cardBottomY + 7.5f * cardU
            chip.centerY = if (minY <= maxY) desiredY.coerceIn(minY, maxY) else panel.centerY()
        }
        // Horizontal erst einzeln ins Panel clampen
        for (chip in chips) {
            val minX = panel.left + margin + chip.halfWidth
            val maxX = panel.right - margin - chip.halfWidth
            chip.centerX = if (minX <= maxX) chip.desiredCenterX.coerceIn(minX, maxX) else panel.centerX()
        }
        // Mindestabstand: vorwärts nach rechts schieben
        for (i in 1 until chips.size) {
            val prev = chips[i - 1]
            val minX = prev.centerX + prev.halfWidth + minGap + chips[i].halfWidth
            if (chips[i].centerX < minX) chips[i].centerX = minX
        }
        // Überlauf am rechten Rand: rückwärts nach links zurückschieben
        val last = chips.last()
        if (last.centerX + last.halfWidth > panel.right - margin) {
            last.centerX = panel.right - margin - last.halfWidth
            for (i in chips.size - 2 downTo 0) {
                val next = chips[i + 1]
                val maxX = next.centerX - next.halfWidth - minGap - chips[i].halfWidth
                if (chips[i].centerX > maxX) chips[i].centerX = maxX
            }
        }
        // Passt alles mit Mindestabstand ins Panel?
        if (chips.first().centerX - chips.first().halfWidth < panel.left + margin) return false
        for (i in 1 until chips.size) {
            val gap = chips[i].centerX - chips[i].halfWidth -
                (chips[i - 1].centerX + chips[i - 1].halfWidth)
            if (gap < minGap - 0.5f) return false
        }
        return true
    }

    /** Count-Chip mit Kartenzahl und Stapelname, auch für leere Spieler-Stapel.
    *  [centerX]/[centerY] kommen aus dem Zonen-Layout ([drawCountChips]). */
    private fun drawCountChip(canvas: Canvas, text: String, centerX: Float, centerY: Float) {
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.MONOSPACE
        paint.textSize = chipTextSize
        val halfW = paint.measureText(text) / 2f + chipPad
        val rect = RectF(
            centerX - halfW, centerY - chipHeight / 2f,
            centerX + halfW, centerY + chipHeight / 2f
        )
        paint.color = view.context.getColor(R.color.board_count_chip_bg)
        canvas.drawRoundRect(rect, 999f, 999f, paint)
        paint.color = Color.WHITE // Issue #79: 100 % Weiß auf dunklem Chip (Kontrast >10:1)
        canvas.drawText(text, centerX, centerY - (paint.descent() + paint.ascent()) / 2f, paint)
        paint.typeface = null
    }

    /** Zeichnet die zwei dauerhaften Zonen-Panels (Gegner oben, Spieler unten).
     *  Der Spielername steht rechtsbündig im freien Bereich zwischen Reserve
     *  und Ablage/Hand. Statt ihn symmetrisch zur Panel-Mitte zu begrenzen und
     *  früh zu kürzen, nutzt er die gesamte freie Breite und bricht bei Bedarf
     *  auf höchstens zwei Zeilen um. Erst im extremen Fall wird ellipsisiert.
     *  Die Zone des Spielers am Zug bekommt einen 1.5u-Rand in
     *  board_zone_active_stroke; die inaktive Zone bleibt ohne Rand. */
    fun drawZonePanels(canvas: Canvas) {
        val u = view.width / REF_W
        val radius = 14f * u
        for (player in 0..1) {
            // Dieselbe Panel-Geometrie wie für die Count-Chips ([zonePanelRect])
            val rect = zonePanelRect(player) ?: return
            paint.style = Paint.Style.FILL
            paint.color = view.context.getColor(R.color.board_zone_panel)
            canvas.drawRoundRect(rect, radius, radius, paint)
            if (player == view.game.currentPlayer) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.5f * u
                paint.color = view.context.getColor(R.color.board_zone_active_stroke)
                canvas.drawRoundRect(rect, radius, radius, paint)
            }

            val reserveRight =
                view.positions.getValue(view.game.reserves[player]).x + view.cardW + 2f * u
            val nameRight = min(
                view.positions.getValue(view.game.wastes[player]).x,
                view.positions.getValue(view.game.hands[player]).x
            ) - 2f * u
            val maxWidth = (nameRight - reserveRight).coerceAtLeast(0f)

            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.RIGHT
            paint.letterSpacing = 0.1f
            val nameLayout = layoutPlayerName(
                view.name(player).uppercase(),
                baseSize = 12f * u * uiFontScale,
                minSize = 9f * u,
                maxWidth = maxWidth,
                measure = { text, size ->
                    paint.textSize = size
                    paint.measureText(text)
                },
                ellipsize = { text, size, width ->
                    paint.textSize = size
                    TextUtils.ellipsize(
                        text, TextPaint(paint), width, TextUtils.TruncateAt.END
                    ).toString()
                }
            )
            paint.textSize = nameLayout.textSize
            paint.color = Color.argb(191, 255, 255, 255)
            if (nameLayout.lines.isNotEmpty()) {
                val lineHeight = nameLayout.textSize * 1.15f
                val firstLineY = rect.centerY() -
                    (nameLayout.lines.size - 1) * lineHeight / 2f -
                    (paint.ascent() + paint.descent()) / 2f
                nameLayout.lines.forEachIndexed { index, line ->
                    canvas.drawText(line, nameRight, firstLineY + index * lineHeight, paint)
                }
            }
            paint.letterSpacing = 0f
            paint.textAlign = Paint.Align.CENTER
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
                if (valid) drawHighlight(canvas, view.pileRect(pile))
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
     * als flache Pille – und gegen die KI rechts daneben der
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
     *  schwache Füllung (Alpha 20), Text Weiß 55 %. Geometrie (und die
     *  Undo-Pille rechts daneben, Issue #80) kommt aus der zentralen
     *  BaseGameView.layoutActionButtons, damit Renderer und Basis-View identisch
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
        // Issue #76 (Board-Beschriftungen): Schriftgröße skaliert mit der
        // System-Schriftgröße ([uiFontScale], Clamp [1.0, 1.3]; font_scale
        // 1.0 = exakt unverändert) und wird auf die Pillen-Breite minus
        // kleinem Innenabstand (4u je Seite) gefittet bzw. bei Bedarf
        // ellipsisiert; Geometrie und Farben bleiben unverändert.
        val (labelSize, labelText) = scaledFittedText(
            view.context.getString(R.string.klopfen_button_label), 13f * u,
            view.knockRect.width() - 8f * u
        )
        paint.textSize = labelSize
        paint.color = if (enabled) Color.WHITE else Color.argb(140, 255, 255, 255)
        canvas.drawText(
            labelText, view.knockRect.centerX(),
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
     * (view.backRect/view.menuRect) werden von der Basis-View gestellt.
     * Tippen auf ← meldet [GameView.onBackClick] (Sicherheits-Dialog),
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
     *  card_text_red (Alpha 110), KREUZ/PIK mit Text-Variation-Selector in
     *  Weiß (Alpha 160), damit sie nicht als dunkle Color-Emoji erscheinen. Alle übrigen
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
            else Color.argb(160, 255, 255, 255)
            // Vertikal zentrieren: Text wird von der Baseline gezeichnet
            val yOffset = (view.cardH - paint.textSize) / 2f + paint.textSize * 0.25f
            canvas.drawText(foundationSymbol(suit), pos.x + view.cardW / 2f, pos.y + yOffset, paint)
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

    /** Highlight-Rahmen um die Ziel-Geometrie [rect] (inset 3u nach außen) –
     *  dieselbe Rechteck-Geometrie, die auch die Drop-Erkennung testet
     *  (view.pileRect), damit Highlight und Drop-Fläche bei gefächerten
     *  Tableau-Reihen übereinstimmen. */
    fun drawHighlight(canvas: Canvas, rect: RectF) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f * cardU
        paint.color = highlightColor
        val inset = 3f * cardU
        canvas.drawRoundRect(
            rect.left - inset, rect.top - inset,
            rect.right + inset, rect.bottom + inset,
            cardRadius, cardRadius, paint
        )
    }

    /**
     * Gegnerzug-Hervorhebung (Issue #85): Start- und Ziel-Stapel des letzten
     * gegnerischen Zuges werden mit zwei Farben unterschieden.
     * - Start-Stapel (move.first): Gold (highlight_opponent_move_start), nur
     *   dezente Füllung (Alpha 30) plus dünner gestrichelter Rand (2f*u) –
     *   der Form-Unterschied (gestrichelt/dünn vs. durchgezogen/kräftig)
     *   dient als nicht-farblicher Hinweis.
     * - Ziel-Stapel (move.second): Hellblau (highlight_opponent_move),
     *   Füllung Alpha 50 wie bisher plus kräftiger
     *   durchgezogener Rand (3.5f*u).
     * Nach den Karten zeichnen, damit die Färbung auch die bewegte Karte
     * überdeckt.
     */
    fun drawOpponentMoveHighlight(canvas: Canvas) {
        val move = view.opponentMove() ?: return
        val u = view.cardW / CARD_W
        val startColor = view.context.getColor(R.color.highlight_opponent_move_start)
        val targetColor = view.context.getColor(R.color.highlight_opponent_move)

        // Start-Stapel: Gold, dezente Füllung, dünner gestrichelter Rand
        view.opponentMoveRect(move.first)?.let { rect ->
            paint.style = Paint.Style.FILL
            paint.color = BaseGameView.withAlpha(startColor, 30)
            canvas.drawRoundRect(rect, cardRadius, cardRadius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f * u
            paint.pathEffect = DashPathEffect(floatArrayOf(6f * u, 4f * u), 0f)
            paint.color = BaseGameView.withAlpha(startColor, 255)
            canvas.drawRoundRect(rect, cardRadius, cardRadius, paint)
            paint.pathEffect = null
        }

        // Ziel-Stapel: Hellblau, Füllung wie bisher, kräftiger durchgezogener Rand
        view.opponentMoveRect(move.second)?.let { rect ->
            paint.style = Paint.Style.FILL
            paint.color = BaseGameView.withAlpha(targetColor, 50) // Issue #79: Füllung dezenter
            canvas.drawRoundRect(rect, cardRadius, cardRadius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.5f * u
            paint.color = BaseGameView.withAlpha(targetColor, 255) // Issue #79: Rand voll deckend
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
     * Fliganimation für KI-Kartenzüge: Die bewegte Karte gleitet sichtbar
     * von der Quelle zum Ziel (300ms, Decelerate-Easing), statt instantan
     * an der Zielposition zu erscheinen. Die Karte wird an ihrer interpolierten
     * Position gezeichnet; am Zielstapel wird sie während der Animation
     * ausgelassen (siehe [drawPileCards]), damit sie nicht doppelt erscheint.
     * Nach Ablauf der Animation wird der Zustand zurückgesetzt.
     */
    fun drawAiMoveAnimation(canvas: Canvas) {
        val card = view.aiAnimCard ?: return
        val from = view.aiAnimFrom ?: return
        val to = view.aiAnimTo ?: return
        val startMs = view.aiAnimAtMs ?: return

        val elapsed = SystemClock.elapsedRealtime() - startMs
        if (elapsed >= GameView.AI_ANIM_DURATION_MS) {
            // Animation abgelaufen – Zustand zurücksetzen
            view.aiAnimFrom = null
            view.aiAnimCard = null
            view.aiAnimTo = null
            view.aiAnimAtMs = null
            return
        }

        // Fortschritt 0..1 mit Decelerate-Easing (schnell starten, weich auslaufen)
        val rawProgress = elapsed.toFloat() / GameView.AI_ANIM_DURATION_MS
        val progress = 1f - (1f - rawProgress) * (1f - rawProgress) // Quad-Ease-Out

        // Quellposition: Wo die Karte VOR dem Zug lag. Da der Zug bereits
        // ausgeführt ist, ist die Karte nicht mehr auf dem Quellstapel.
        // Bei nicht-leerem Stapel: Position der neuen obersten Karte.
        // Bei leerem Stapel: Basis-Slot-Position aus der Positions-Map.
        val fromPos = view.positions[from]
        val fromRect = if (fromPos != null) {
            if (from.cards.isNotEmpty()) {
                view.topRect(from)
            } else {
                RectF(fromPos.x, fromPos.y, fromPos.x + view.cardW, fromPos.y + view.cardH)
            }
        } else {
            null
        }

        // Zielposition: Wo die Karte JETZT liegt (oberste Karte des Zielstapels)
        val toRect = if (to.cards.isNotEmpty()) view.topRect(to) else null

        if (fromRect == null || toRect == null) return

        // Interpolierte Position
        val x = fromRect.left + (toRect.left - fromRect.left) * progress
        val y = fromRect.top + (toRect.top - fromRect.top) * progress

        // Karte an interpolierter Position zeichnen (leicht angehoben mit Schatten)
        drawCardAt(canvas, card, x, y, view.cardW)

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
        // Pflichtzug lesbar statt roher Enum-Namen (TABLEAU->FOUNDATION):
        // Rang + Symbol und lokalisierte Stapel-Kurznamen (siehe [pileLabel]).
        val detail = move?.let {
            "${it.second.rankText}${it.second.suit.symbol} ${pileLabel(it.first.type)} → ${pileLabel(it.third.type)}"
        }

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.MONOSPACE
        // Issue #76 (Board-Beschriftungen): 11u-Basisgröße skaliert mit der
        // System-Schriftgröße ([uiFontScale], Clamp [1.0, 1.3]; font_scale
        // 1.0 = exakt heutiges Aussehen).
        paint.textSize = 11f * u * uiFontScale
        val padX = 10f * u
        val padY = 5f * u
        val lineHeight = paint.textSize * 1.2f
        // Pille auf View-Breite minus kleinem Rand (6u je Seite) begrenzen;
        // der Detailtext bricht auf höchstens zwei Zeilen um, Ellipsize
        // greift nur als letztes Netz für einzelne überbreite Zeilen.
        val availW = (view.width - 2f * 6f * u - 2f * padX).coerceAtLeast(0f)
        val title = view.context.getString(R.string.hint_klopfen_moeglich)
        val detailText =
            view.context.getString(R.string.hint_ki_could_knock) + (detail?.let { " ($it)" } ?: "")
        var detailLines = wrapLines(detailText, availW)
        if (detailLines.size > 2) {
            detailLines = listOf(detailLines[0], detailLines.drop(1).joinToString(" "))
        }
        val lines = ArrayList<String>(detailLines.size + 1)
        lines.add(fitLine(title, availW))
        detailLines.forEach { lines.add(fitLine(it, availW)) }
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
        // Textzeilen mittig in der Pille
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

    /** Lokalisierter Kurzname eines Stapeltyps für den Stopp-Lernhinweis,
     *  damit im Detailtext keine rohen Enum-Namen erscheinen. */
    private fun pileLabel(type: PileType): String = view.context.getString(
        when (type) {
            PileType.HAND -> R.string.pile_label_hand
            PileType.WASTE -> R.string.pile_label_waste
            PileType.RESERVE -> R.string.pile_label_reserve
            PileType.TABLEAU -> R.string.pile_label_tableau
            PileType.FOUNDATION -> R.string.pile_label_foundation
        }
    )

    /** Bricht [text] gierig an Leerzeichen auf Zeilen der Breite [availW]
     *  um (gemessen mit der aktuellen Paint). Passt alles in eine Zeile,
     *  bleibt der Text unverändert. */
    private fun wrapLines(text: String, availW: Float): List<String> {
        if (text.isEmpty() || availW <= 0f || paint.measureText(text) <= availW) {
            return listOf(text)
        }
        val wrapped = mutableListOf<String>()
        var current = ""
        for (word in text.split(' ').filter { it.isNotEmpty() }) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (current.isEmpty() || paint.measureText(candidate) <= availW) {
                current = candidate
            } else {
                wrapped.add(current)
                current = word
            }
        }
        if (current.isNotEmpty()) wrapped.add(current)
        return wrapped
    }

    /** Kürzt [text] nur dann per Ellipsize, wenn er trotz Umbruchs breiter
     *  als [availW] ist – letztes Netz, damit die Pille nie über den
     *  Bildschirmrand läuft. */
    private fun fitLine(text: String, availW: Float): String {
        if (availW <= 0f || paint.measureText(text) <= availW) return text
        return TextUtils.ellipsize(
            text, TextPaint(paint), availW, TextUtils.TruncateAt.END
        ).toString()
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
        // Issue #76: Karten-Texte skalieren mit der System-Schriftgröße.
        // scaledDensity ist ab compileSdk 37 deprecated; der direkte Zugriff
        // bleibt hier bewusst (Muster wie EndScreen), da er die tatsächliche
        // System-Schriftgröße inkl. OEM-Anpassungen abbildet. Der Faktor
        // scaledDensity/density ist geräteunabhängig (1.0 = heutiges
        // Aussehen); Clamping und Fit-Grenzen siehe computeCardTextSizes.
        @Suppress("DEPRECATION")
        val scaledDensity = view.context.resources.displayMetrics.scaledDensity
        val density = view.context.resources.displayMetrics.density
        paint.isFakeBoldText = true
        val sizes = computeCardTextSizes(
            w, card.rankText, card.suit.symbol, scaledDensity / density
        ) { s, sz ->
            paint.textSize = sz
            paint.measureText(s)
        }
        drawText(canvas, card.rankText, cx, y + h * 0.28f, sizes.rankSize, color)
        drawText(canvas, card.suit.symbol, cx, y + h * 0.58f, sizes.suitSize, color)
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
