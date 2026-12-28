package com.example.streitpatience

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import java.util.Locale
import kotlin.math.max

/**
 * End-Screen-Overlay (Issue #4): Ergebnis, Statistik (Züge, Spieldauer,
 * Punktestand) und die Buttons "Neues Spiel" und "Zum Menü" über dem
 * Spielfeld. Wird vom GameView (klassisches Layout) verwendet.
 *
 * Die Button-Rechtecke ([newGameRect], [menuRect]) werden beim Zeichnen
 * aktualisiert und stehen den Views für Touch-Tests bereit.
 */
class EndScreen(private val context: Context) {

    /** Touch-Fläche des Buttons "Neues Spiel" (nach dem letzten draw gültig). */
    val newGameRect = RectF()

    /** Touch-Fläche des Buttons "Zum Menü" (nach dem letzten draw gültig). */
    val menuRect = RectF()

    /** Rechteck des Ergebnistextes inkl. Farb-Chip (nach dem letzten draw
     *  gültig) – Bounds für den TalkBack-Knoten, der den VOLLEN Ergebnistext
     *  ansagt (Issue #77/#70). */
    val resultRect = RectF()

    // TextPaint statt Paint, damit TextUtils.ellipsize (Issue #77) direkt
    // damit arbeiten kann; TextPaint ist eine Paint-Unterklasse.
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    /**
     * Zeichnet das Overlay über die ganze View-Fläche.
     * [winner] 0/1 bei Sieg (null = Unentschieden), [winnerName] Anzeigename
     * des Gewinners, [moves] Zugzahl, [durationSec] Spieldauer in Sekunden,
     * [scores] optionale Punktestand-Zeilen (durch Zeilenumbrüche getrennt).
     */
    fun draw(
        canvas: Canvas,
        winner: Int?,
        winnerName: String,
        moves: Int,
        durationSec: Long,
        scores: String?
    ) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        if (w <= 0f || h <= 0f) return
        val density = context.resources.displayMetrics.density
        // scaledDensity ist ab compileSdk 37 deprecated; der direkte Zugriff
        // bleibt hier bewusst (Issue #70), da er die tatsächliche System-
        // schriftgroße inkl. OEM-Anpassungen abbildet.
        @Suppress("DEPRECATION")
        val scaledDensity = context.resources.displayMetrics.scaledDensity

        // Abdunkelung über dem Spielfeld
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(170, 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, paint)

        val title = context.getString(R.string.end_title)
        val result = if (winner == null) context.getString(R.string.end_draw)
        else context.getString(R.string.end_wins, winnerName)
        // Sieg immer in Gold, Unentschieden in Weiss (Issue #69)
        val resultColor = if (winner == null) Color.WHITE else Color.rgb(255, 209, 102)
        val movesText = context.getString(R.string.end_moves, moves)
        val durationText =
            context.getString(R.string.end_duration, formatDuration(durationSec))
        val scoreLines = scores?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: emptyList()

        // Panel-Höhe aus dem Inhalt ableiten, damit nichts abgeschnitten wird.
        // Textgrößen skalieren mit der Systemschriftgröße (Issue #70) –
        // Berechnung und Clamping siehe computeTextSizes.
        val gap = h * 0.014f
        val pad = h * 0.030f
        val sizes = computeTextSizes(h, density, scaledDensity, scoreLines.size)
        val titleSize = sizes.titleSize
        val resultSize = sizes.resultSize
        val lineSize = sizes.lineSize
        val btnH = sizes.btnH

        val panelW = minOf(w * 0.88f, 460f * density)
        val panelH = sizes.panelH
        val left = (w - panelW) / 2f
        val top = (h - panelH) / 2f
        val panel = RectF(left, top, left + panelW, top + panelH)

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(245, 24, 92, 60)
        canvas.drawRoundRect(panel, 16f, 16f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(200, 255, 255, 255)
        canvas.drawRoundRect(panel, 16f, 16f, paint)

        val cx = w / 2f
        var y = top + pad
        y = drawTextLine(canvas, title, cx, y, titleSize, Color.WHITE, bold = true)
        y += gap
        val resultTopY = y
        // Issue #77: Ergebnistext (mit Gewinnername) auf die verfügbare
        // Panel-Breite ellipsisieren – Sicherheitsnetz für lange Spielernamen.
        // Bei Sieg muss links noch Platz für den Farb-Chip aus #69 bleiben,
        // damit auch er im Panel bleibt; der Chip positioniert sich über
        // measureText des GEKÜRZTEN Textes und folgt so automatisch.
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = resultSize
        paint.isFakeBoldText = true
        val chipRadius = resultSize * 0.30f
        val chipSpace = if (winner != null) chipRadius * 2f + 12f * density else 0f
        val resultShown = TextUtils.ellipsize(
            result, paint, panelW - 2f * pad - chipSpace, TextUtils.TruncateAt.END
        ).toString()
        val textWidth = paint.measureText(resultShown)
        paint.isFakeBoldText = false
        y = drawTextLine(canvas, resultShown, cx, y, resultSize, resultColor, bold = true)
        // Bounds des Ergebnistextes inkl. Chip für den TalkBack-Knoten (#77)
        resultRect.set(
            cx - textWidth / 2f - chipSpace, resultTopY,
            cx + textWidth / 2f, resultTopY + resultSize * 1.4f
        )
        if (winner != null) {
            // Farb-Chip links neben dem Gewinner-Text (Issue #69)
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = resultSize
            val chipCx = cx - textWidth / 2f - chipRadius - 8f * density
            val chipCy = resultTopY + resultSize * 0.65f
            paint.style = Paint.Style.FILL
            paint.color = if (winner == 0) Color.rgb(255, 120, 110) else Color.rgb(23, 23, 23)
            canvas.drawCircle(chipCx, chipCy, chipRadius, paint)
            if (winner == 1) {
                // Helle Kontur, damit der schwarze Punkt auf dem dunklen Panel sichtbar bleibt
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f
                paint.color = Color.argb(200, 255, 255, 255)
                canvas.drawCircle(chipCx, chipCy, chipRadius, paint)
            }
        }
        y += gap
        y = drawTextLine(canvas, movesText, cx, y, lineSize, Color.WHITE)
        y = drawTextLine(canvas, durationText, cx, y, lineSize, Color.WHITE)
        for (line in scoreLines) {
            y = drawTextLine(canvas, line, cx, y, lineSize, Color.WHITE)
        }

        // Buttons unten im Panel: "Neues Spiel" (hervorgehoben), "Zum Menü"
        val btnGap = 12f * density
        val btnW = (panelW - pad * 2 - btnGap) / 2f
        val btnTop = panel.bottom - pad - btnH
        newGameRect.set(left + pad, btnTop, left + pad + btnW, btnTop + btnH)
        menuRect.set(newGameRect.right + btnGap, btnTop, newGameRect.right + btnGap + btnW, btnTop + btnH)
        drawButton(canvas, newGameRect, context.getString(R.string.end_new_game), accent = true, textPx = sizes.btnTextSize)
        drawButton(canvas, menuRect, context.getString(R.string.end_to_menu), accent = false, textPx = sizes.btnTextSize)
    }

    /** Zeichnet eine Textzeile ab [topY] und gibt die nächste Zeilen-Oberkante zurück. */
    private fun drawTextLine(
        canvas: Canvas,
        text: String,
        cx: Float,
        topY: Float,
        size: Float,
        color: Int,
        bold: Boolean = false
    ): Float {
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        paint.isFakeBoldText = bold
        paint.color = color
        canvas.drawText(text, cx, topY + size, paint)
        paint.isFakeBoldText = false
        return topY + size * 1.4f
    }

    /** Zeichnet einen Button; hervorgehobene Variante mit heller Füllung.
     *  [textPx] ist die von computeTextSizes berechnete Beschriftungsgröße,
     *  damit der Panel-Guard (Issue #70) auch auf die Buttons wirkt. */
    private fun drawButton(
        canvas: Canvas,
        rect: RectF,
        label: String,
        accent: Boolean,
        textPx: Float
    ) {
        paint.style = Paint.Style.FILL
        paint.color = if (accent) Color.argb(235, 245, 245, 245) else Color.argb(60, 255, 255, 255)
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(200, 255, 255, 255)
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        // Kleiner horizontaler Innenabstand; die Schrift wird begrenzt
        // verkleinert, ellipsize ist das letzte Netz (Issue #70).
        val available = rect.width() * 0.90f
        val minSize = textPx * 0.6f
        val fitted = fitButtonTextSize(label, textPx, available, minSize) { text, size ->
            paint.textSize = size
            paint.measureText(text)
        }
        paint.textSize = fitted
        paint.color = if (accent) Color.rgb(24, 92, 60) else Color.WHITE
        val shown = if (paint.measureText(label) > available) {
            TextUtils.ellipsize(label, paint, available, TextUtils.TruncateAt.END).toString()
        } else {
            label
        }
        val baseline = rect.centerY() - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(shown, rect.centerX(), baseline, paint)
    }

    /** Textgrößen und Panel-Höhe des End-Screens – Ergebnis von
     *  [computeTextSizes] (Issue #70), als reine Datenklasse damit die
     *  Berechnung in Unit-Tests prüfbar ist. */
    internal data class TextSizes(
        val titleSize: Float,
        val resultSize: Float,
        val lineSize: Float,
        val btnTextSize: Float,
        val btnH: Float,
        val panelH: Float
    )

    companion object {
        /** Spieldauer als m:ss – reine Funktion, damit sie in Unit-Tests prüfbar ist. */
        fun formatDuration(totalSec: Long): String {
            val s = totalSec.coerceAtLeast(0L)
            return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
        }

        /**
         * Passt die Button-Beschriftung an die verfügbare Breite an
         * (Issue #70) – reine Funktion mit Lambda-Messung, damit sie ohne
         * Android-Laufzeit in Unit-Tests prüfbar ist. Die Schrift wird
         * proportional verkleinert (Schrittweite = Restquotient, maximal
         * 6 Schritte) und nie unter [minSize] gesenkt. Passt der Text
         * danach immer noch nicht ([measureWidth] liefert weiterhin mehr
         * als [maxWidth]), bleibt die Größe auf [minSize] stehen und der
         * Aufrufer muss ellipsizen.
         */
        internal fun fitButtonTextSize(
            label: String,
            baseSize: Float,
            maxWidth: Float,
            minSize: Float,
            measureWidth: (text: String, size: Float) -> Float
        ): Float {
            var size = baseSize.coerceAtLeast(minSize)
            var width = measureWidth(label, size)
            var steps = 0
            while (width > maxWidth && size > minSize && steps < 6) {
                size = (size * maxWidth / width).coerceIn(minSize, baseSize)
                width = measureWidth(label, size)
                steps++
            }
            return size
        }

        /**
         * Textgrößen und Panel-Höhe des End-Screens in px (Issue #70) – reine
         * Funktion, damit sie in Unit-Tests prüfbar ist. Die Größen werden aus
         * [scaledDensity] abgeleitet (sp, skaliert mit der Systemschriftgröße);
         * die sp-Werte reproduzieren auf einem typischen Gerät (h ~2200 px,
         * density ~3) das bisherige h-basierte Aussehen bei gleichen
         * Proportionen. Jede Größe wird mit coerceIn geclampt: unten auf
         * 12 dp, oben auf das bisherige h-basierte Maß mal 1.5 – bei
         * Systemschrift "Sehr gross" darf der Text also wachsen. Reicht die
         * daraus abgeleitete Panel-Höhe über [h] * 0.92 hinaus (z. B. viele
         * Punktestand-Zeilen plus große Schrift), werden alle Textgrößen
         * proportional verkleinert, bis das Panel passt; Abstände (gap/pad)
         * und die 48-dp-Mindesthöhe der Buttons ([btnH]) bleiben dabei
         * unangetastet. [scoreLineCount] ist die Zahl der Punktestand-Zeilen.
         */
        internal fun computeTextSizes(
            h: Float,
            density: Float,
            scaledDensity: Float,
            scoreLineCount: Int
        ): TextSizes {
            val gap = h * 0.014f
            val pad = h * 0.030f
            val minTextPx = 12f * density
            // Obergrenzen: bisheriges h-basiertes Maß * 1.5, nie unter der
            // Untergrenze (sonst würde coerceIn auf sehr kleinen Views werfen).
            val titleMax = maxOf(h * 0.032f * 1.5f, minTextPx)
            val resultMax = maxOf(h * 0.042f * 1.5f, minTextPx)
            val lineMax = maxOf(h * 0.026f * 1.5f, minTextPx)
            val btnTextMax = maxOf(h * 0.028f * 1.5f, minTextPx)
            var titleSize = (22f * scaledDensity).coerceIn(minTextPx, titleMax)
            var resultSize = (29f * scaledDensity).coerceIn(minTextPx, resultMax)
            var lineSize = (18f * scaledDensity).coerceIn(minTextPx, lineMax)
            var btnTextSize = (19f * scaledDensity).coerceIn(minTextPx, btnTextMax)

            fun panelHeight(title: Float, result: Float, line: Float, btnText: Float): Float =
                pad + title * 1.4f + gap + result * 1.5f + gap +
                    line * 1.4f * (2 + scoreLineCount) + gap +
                    max(48f * density, btnText * 2.2f) + pad

            var panelH = panelHeight(titleSize, resultSize, lineSize, btnTextSize)
            // Guard (Issue #70): Das Panel darf nie mehr als 92 % der
            // View-Höhe einnehmen – sonst alle Textgrößen proportional
            // verkleinern (Schrittweite 10 %, die 4-px-Grenze sichert die
            // Terminierung auf extrem kleinen Views).
            while (panelH > h * 0.92f && titleSize > 4f) {
                titleSize *= 0.9f
                resultSize *= 0.9f
                lineSize *= 0.9f
                btnTextSize *= 0.9f
                panelH = panelHeight(titleSize, resultSize, lineSize, btnTextSize)
            }
            return TextSizes(
                titleSize,
                resultSize,
                lineSize,
                btnTextSize,
                max(48f * density, btnTextSize * 2.2f),
                panelH
            )
        }
    }
}
