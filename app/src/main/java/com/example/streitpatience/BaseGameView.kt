package com.example.streitpatience

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

/**
 * Gemeinsame Basis aller vier Spielfeld-Layouts ([GameView], [ZonesGameView],
 * [ExtraGameView], [ExtraVerticalGameView]): HUD-Leiste, Karten-/Stapel-Zeichnung,
 * das komplette Touch-/Drop-Skelett, der "Stopp!"-Ruf (Klopfen-Button) und der
 * End-Screen existieren hier nur noch einmal (Issue: Duplikate der Custom Views).
 *
 * Die Unterklassen liefern die layout-spezifische Geometrie ([baseRectOf],
 * [tableauCardRect]) und überschreiben bei Bedarf die offenen Hooks
 * [hitCardIndex], [pileAreaRect], [hudStatus] u. a.). Das klassische
 * [GameView] nutzt das Touch-Skelett nicht (eigener onTouchEvent mit
 * Drag-Controller, Snap-/Drop-Animationen und KI) und implementiert die
 * Geometrie-Verträge über seine eigenen Rechteck-Helfer.
 *
 * Das [game] ist hier ein val (null = kein Spiel gesetzt); [ZonesGameView] und
 * [ExtraBaseGameView] überschreiben es mit einem setzbaren var, das klassische
 * [GameView] mit einem Nicht-Null-val, das sein Spiel selbst besitzt.
 */
/**
 * Zugstatus der TopBar ([BaseGameView.hudStatus]): Text der Status-Pille,
 * ob der lokale Spieler am Zug ist (Punkt-Farbe) und ob es sich um einen
 * Warn-Hinweis (Stopp-Pflichtzug, roter Text) handelt.
 */
data class HudStatus(
    val text: String,
    val ownTurn: Boolean,
    val alert: Boolean,
)

/** Ergebnis von [BaseGameView.selectStatusTextLayout] (Issue #76): gewählte
 *  Schriftgröße, Zeilen und ob der Ellipsize-Fallback greift (dann ist
 *  [lines] leer und der Aufrufer ellipsisiert bei [size]). */
internal data class StatusTextLayout(
    val size: Float,
    val lines: List<String>,
    val ellipsizeFallback: Boolean
)

abstract class BaseGameView(context: Context) : View(context) {

    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Text-Paint der TopBar-Status-Pille ([drawTopBar]); [TextUtils.ellipsize]
     *  verlangt ein TextPaint, das getrennte Exemplar haelt den Zustand des
     *  gemeinsamen [paint] unberuehrt. */
    private val hudTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    /** Text-Paint fuer Ellipsize-Messungen in Overlays (Issue #77: Titel der
     *  Reserve-Inspektion) – wie [hudTextPaint] ein eigenes Exemplar, damit
     *  [TextUtils.ellipsize] den Zustand des gemeinsamen [paint] nicht
     *  veraendert. */
    private val overlayTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    /** Referenz auf das laufende Spiel (wird von MainActivity gesetzt; null = keins). */
    protected open val game: Game? = null

    /** Callbacks für HUD und Aktionen – von MainActivity gesetzt.
     *  Zurück-Pfeil links (TopBar-Design-Skizze des Users) öffnet NICHT
     *  direkt das Menü, sondern den Sicherheits-Dialog „Spiel beenden?“
     *  (XML-Layout, MainActivity). */
    var onBackClick: (() -> Unit)? = null

    /** Überlauf-Menü (⋮) rechts: feuert mit der Tipp-Position (View-Koordinaten),
     *  damit MainActivity ein PopupMenu dort verankern kann (Einträge:
     *  „Neues Spiel“, „Einstellungen“ – das alte Zahnrad entfällt). */
    var onMenuClick: ((x: Float, y: Float) -> Unit)? = null

    /** Callback für den Klopfen-Button („Stopp!“-Ruf) der unteren
     *  Interaktionszeile (Issue #29b) – die Claim-Logik (caller = Nicht-Säumiger,
     *  claimStopp, Stopp-Dialog, Sync) liegt in MainActivity (Logik Issue #23). */
    var onKnockClick: (() -> Unit)? = null

    /** Wird nach jedem lokalen Zug ausgeführt (Multiplayer-Sync). */
    var onLocalAction: (() -> Unit)? = null

    /** Wird nach jedem Zug/Zugwechsel ausgeführt (z. B. KI starten). */
    var onAfterAction: (() -> Unit)? = null

    /** Wird bei Partieende mit dem Gewinner gerufen (null = Unentschieden). */
    var onGameEnd: ((winner: Int?) -> Unit)? = null

    /** Neustart-Anfrage des Multiplayer-Gasts. */
    var onRestartRequest: (() -> Unit)? = null

    /** Feuert, wenn im End-Screen "Zum Menü" gewählt wird. */
    var onEndToMenu: (() -> Unit)? = null

    /** Liefert optionale Punktestand-Zeilen für den End-Screen. */
    var endScreenScores: (() -> String?)? = null

    /** Berührungsfläche des Zurück-Symbols (←) in der HUD-Leiste. */
    internal val backRect = RectF()

    /** Berührungsfläche des Überlauf-Menüs (⋮) in der HUD-Leiste. */
    internal val menuRect = RectF()

    /** Berührungsfläche des Klopfen-Buttons der unteren Interaktionszeile. */
    internal val knockRect = RectF()

    /** Berührungsfläche des Undo-Buttons der unteren Interaktionszeile
     *  (Issue #80: nur im Spiel gegen die KI sichtbar, sonst leer). */
    internal val undoRect = RectF()

    /** Startzeitpunkt (elapsedRealtime) für die Spielzeit-Anzeige in der HUD-Leiste. */
    protected var timerStartMs = 0L

    /** startedAtMs der Partie, die zuletzt für den HUD-Timer maßgeblich war
     *  (Neustart der Uhr bei newGame, Issue #16; gemeinsame Logik für alle
     *  Layouts in [drawTopBar], ersetzt die früheren onHudTimer-Overrides). */
    private var lastHudGameStartMs = 0L

    // ========== Touch-/Drag-State ==========

    /** Zuletzt berechnete Layout-Skalierung (für Hit-Tests im Touch-Handling). */
    protected var scaleU = 1f
    protected var scaleV = 1f

    protected var dragFrom: Pile? = null
    protected var dragCount = 1
    protected val dragPos = PointF()
    private val grabOffset = PointF()
    protected val touchStart = PointF()
    private var moved = false
    protected var downOnBack = false
    protected var downOnMenu = false
    protected var downOnKnock = false
    protected var downOnUndo = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    /** Größe der gezogenen Karte. */
    protected var dragW = 0f
    protected var dragH = 0f

    // ========== Multiplayer/KI ==========

    /** Nur der lokale Spieler darf ziehen (Multiplayer/KI); das klassische
     *  GameView löst setter-seitig ein Neu-Layout aus. */
    open var localPlayer: Int? = null

    /** Darstellungsstil der Karten (das klassische GameView delegiert an seinen Renderer). */
    open var cardStyle: CardStyle = CardStyle.MODERN

    /** Hilfe: gültige Ziele beim Ziehen grün markieren (Einstellung „Hilfe“, Default aus). */
    open var moveHintsEnabled: Boolean = false

    /** Debug: Drop-Zonen-Overlay beim Ziehen anzeigen (Issue #82, Default aus). */
    open var debugDropZonesEnabled: Boolean = false

    /**
     * Schwierigkeit des Computergegners (Issue #17) für die HUD-Anzeige
     * („Computer (Mittel) ist am Zug“). Das klassische [GameView] überschreibt
     * den Setter und setzt damit zusätzlich seine Zugauswahl ([AiPlayer]) neu.
     */
    open var aiDifficulty: AiDifficulty = AiDifficulty.MEDIUM
        set(value) {
            field = value
            invalidate()
        }

    /** Anzeigename der Schwierigkeit des Computergegners (HUD, Issue #17). */
    internal fun aiDifficultyLabel(): String = context.getString(
        when (aiDifficulty) {
            AiDifficulty.EASY -> R.string.ai_difficulty_easy
            AiDifficulty.MEDIUM -> R.string.ai_difficulty_medium
            AiDifficulty.HARD -> R.string.ai_difficulty_hard
        }
    )

    protected val cardArt by lazy { CardArt(context) }

    /** Anzeigenamen der Spieler (0 = Rot, 1 = Schwarz) für HUD und End-Screen. */
    protected val playerNames = arrayOf("Rot", "Schwarz")

    /** End-Screen-Overlay bei Partieende (Issue #4). */
    internal val endScreen = EndScreen(context)

    /** Setzt die im Startmenü eingegebenen Spielernamen. */
    fun setPlayerNames(nameRed: String, nameBlack: String) {
        playerNames[0] = nameRed
        playerNames[1] = nameBlack
        invalidate()
    }

    internal fun name(player: Int) = playerNames[player]

    /** Gibt den Bitmap-Cache der Kartenbilder frei (aufgerufen aus
     *  MainActivity.onLowMemory); der Cache füllt sich beim nächsten Zeichnen
     *  erneut on demand. Das klassische GameView überschreibt dies für den
     *  Cache seines Renderers. */
    open fun clearCardArtCache() {
        cardArt.clearCache()
    }

    companion object {
        /** Text-/Linienfarbe der hellen Layouts (Zonen/Extra). */
        internal val INK = Color.parseColor("#171717")

        /** Rand der hervorgehobenen (obersten) Karte. */
        internal val GOLD = Color.parseColor("#FFC107")

        /** Fächer-Schritt der Karten in Auslagereihen (Mockup-Einheiten). */
        internal const val FAN_STEP = 14f

        internal fun withAlpha(color: Int, alpha: Int): Int =
            Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

        /**
         * Issue #76: Bricht den Zugstatus-Text der TopBar auf höchstens zwei
         * Zeilen um, statt ihn zu verkleinern oder zu ellipsisieren (kritische
         * Statusinformation darf nicht abgeschnitten werden). Zeile 1 darf
         * höchstens [availTop] breit sein (sie sitzt neben dem Timer), Zeile 2
         * höchstens [availBottom] (sie darf unter dem Timer bis kurz vors
         * Menü-Recht reichen). Der Umbruch erfolgt greedy an Leerzeichen:
         * Zeile 1 wird so voll wie möglich gefüllt, dadurch ist Zeile 2 so
         * kurz wie möglich – passt selbst das nicht, gibt die Funktion eine
         * leere Liste zurück (der Aufrufer senkt dann die Schriftgröße
         * Richtung Mindestgröße). Passt der komplette Text in [availTop],
         * bleibt es bei einer Zeile. Reine Funktion (Breitenmessung als
         * Lambda), damit sie in Unit-Tests prüfbar ist.
         */
        internal fun wrapStatusText(
            text: String,
            size: Float,
            availTop: Float,
            availBottom: Float,
            measure: (String, Float) -> Float
        ): List<String> {
            if (measure(text, size) <= availTop) return listOf(text)
            val words = text.split(' ')
            var line1 = ""
            var i = 0
            while (i < words.size) {
                val candidate = if (line1.isEmpty()) words[i] else "$line1 ${words[i]}"
                if (measure(candidate, size) <= availTop) {
                    line1 = candidate
                    i++
                } else break
            }
            if (line1.isEmpty()) return emptyList()
            val line2 = words.subList(i, words.size).joinToString(" ")
            if (line2.isEmpty()) return listOf(line1)
            return if (measure(line2, size) <= availBottom) {
                listOf(line1, line2)
            } else emptyList()
        }

        /**
         * Issue #76 (PO-Hybrid): Wählt Schriftgröße und Zeilen für den
         * Zugstatus der TopBar – reine Funktion (Breitenmessung [measure] und
         * Pillenhöhe [pillHeight] als Lambdas injiziert), damit sie in
         * Unit-Tests prüfbar ist. Ablauf:
         * 1. Initialer Aufruf von [wrapStatusText] bei [baseSize].
         * 2. Nur bei ZWEIZEILIGEM Ergebnis: zuerst EINZEILIG mit maximal
         *    ~10 % Verkleinerung versuchen (Schritte um [shrinkStep],
         *    Untergrenze baseSize * 0.9) – sobald der komplette Text in
         *    [availTop] passt, wird er einzeilig bei dieser Größe verwendet.
         *    Bei font_scale 1.0 reproduziert das exakt das alte Aussehen
         *    (alter Code: ein 0.5u-Schritt, einzeilig).
         * 3. Gelingt das nicht, bleibt die zweizeilige Variante bei VOLLER
         *    [baseSize] erhalten (bei großer Systemschrift bleibt der Text
         *    so groß und bricht um).
         * 4. Nur bei initial leerem Ergebnis (und als vertikaler Guard,
         *    solange die Pille höher als [maxPillHeight] ist) wird Richtung
         *    [minSize] verkleinert und dabei neu umgebrochen – das kann
         *    dann auch einzeilig liefern (vom PO ausdrücklich so freigegeben).
         * 5. Passt selbst bei [minSize] nichts, meldet das Ergebnis
         *    [StatusTextLayout.ellipsizeFallback] (letztes Sicherheitsnetz).
         */
        internal fun selectStatusTextLayout(
            text: String,
            baseSize: Float,
            minSize: Float,
            shrinkStep: Float,
            availTop: Float,
            availBottom: Float,
            maxPillHeight: Float,
            measure: (String, Float) -> Float,
            pillHeight: (lineCount: Int, size: Float) -> Float
        ): StatusTextLayout {
            var size = baseSize
            var lines = wrapStatusText(text, size, availTop, availBottom, measure)
            if (lines.size > 1) {
                val shrinkFloor = baseSize * 0.9f
                var s = baseSize
                var fitted = false
                while (s > shrinkFloor && !fitted) {
                    s = maxOf(s - shrinkStep, shrinkFloor)
                    fitted = measure(text, s) <= availTop
                }
                if (fitted) {
                    size = s
                    lines = listOf(text)
                } else {
                    size = baseSize
                }
            }
            while (size > minSize &&
                (lines.isEmpty() || pillHeight(lines.size, size) > maxPillHeight)
            ) {
                size = (size - shrinkStep).coerceAtLeast(minSize)
                lines = wrapStatusText(text, size, availTop, availBottom, measure)
            }
            return if (lines.isEmpty() || pillHeight(lines.size, size) > maxPillHeight) {
                StatusTextLayout(minSize, emptyList(), ellipsizeFallback = true)
            } else {
                StatusTextLayout(size, lines, ellipsizeFallback = false)
            }
        }

        // Issue #70: virtuelle Knoten-IDs des TalkBack-Providers
        private const val A11Y_NEW_GAME = 1
        private const val A11Y_TO_MENU = 2
        private const val A11Y_BACK = 3
        private const val A11Y_OPEN_MENU = 4
        private const val A11Y_UNDO = 5
        private const val A11Y_RESULT = 6
        private const val A11Y_STATUS = 7

        // Issue #70: sichtbarer Knoten-Satz des TalkBack-Providers
        private const val A11Y_SET_NONE = 0
        private const val A11Y_SET_TOPBAR = 1
        private const val A11Y_SET_END_SCREEN = 2
    }

    // ========== Layout-spezifische Erweiterungspunkte ==========

    /**
     * Basis-Rechteck (oberste Karte / Slot) eines Stapels im jeweiligen Layout.
     * Die Unterklassen nutzen dieselben Slot-Helfer wie das Zeichnen, damit
     * Trefferflächen und Darstellung immer identisch sind.
     */
    protected abstract fun baseRectOf(pile: Pile): RectF?

    /**
     * Rechteck der Karte [index] in einer Auslagereihe (mit Fächer-Offset);
     * die Fächer-Richtung ist layout-spezifisch.
     */
    protected abstract fun tableauCardRect(pile: Pile, index: Int): RectF?

    /**
     * Index der in Reihe [pile] an Position (x, y) getroffenen Karte, sonst -1.
     * Default: x-Bereich des Basis-Rechtecks, Durchlauf der Karten von oben
     * (oberste zuletzt gezeichnete) nach unten, damit die sichtbarste gewinnt.
     */
    protected open fun hitCardIndex(pile: Pile, x: Float, y: Float): Int {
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
     * Gesamtes belegtes Gebiet eines Stapels (inkl. Fächer-Überhang), für das
     * Drop-Hit-Testing: Bei gefächerten Reihen liegt die Mitte der abgelegten
     * Karte oft auf einer unteren Karte, nicht auf dem Basis-Rechteck.
     * Default: senkrecht gefächerte Reihen (Zonen- und Extra-Layout).
     */
    protected open fun pileAreaRect(pile: Pile): RectF? {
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

    // ========== HUD-Hooks ==========

    /**
     * Zugstatus der TopBar (TopBar-Design-Skizze des Users): Text der
     * Status-Pille, ob der lokale Spieler am Zug ist (Punkt-Farbe: eigene
     * Farbe im eigenen Zug, Bernstein #FFD166 im Gegnerzug) und ob es sich
     * um einen Warn-Hinweis handelt (Stopp-Pflichtzug, roter Text).
     * Default: Sicht von Spieler 0 wie in der Extra-Vorlage;
     * ZonesGameView überschreibt für lokale Sicht + Stopp-Hinweis.
     */
    protected open fun hudStatus(g: Game): HudStatus {
        // Online-Multiplayer: eigene Sicht (localPlayer), sonst Spieler 0
        // (Hotseat/KI). Issue #17: Im KI-Zug zeigt der Status die Schwierigkeit.
        val ownTurn = g.currentPlayer == (localPlayer ?: 0)
        val text = when {
            g.stoppHint -> context.getString(R.string.hint_klopfen_pflichtzug, playerNames[g.stoppOffender ?: g.currentPlayer])
            ownTurn -> context.getString(R.string.zone_turn_player)
            g.vsAi -> context.getString(R.string.zone_turn_computer_difficulty, aiDifficultyLabel())
            else -> context.getString(R.string.zone_turn_opponent)
        }
        return HudStatus(text, ownTurn, alert = g.stoppHint)
    }

    /**
     * Stößt die nächste Timer-Aktualisierung an (Default: immer; ZonesGameView
     * überschreibt: nur solange eine Partie läuft, Issue #16).
     */
    protected open fun scheduleHudInvalidation(g: Game?) {
        postInvalidateDelayed(1000)
    }

    /**
     * True, wenn der Klopfen-Button nur mit offenem, einlösbarem Stopp-Anspruch
     * feuert (Default). Das Extra-Senkrecht-Layout überschreibt mit false und
     * überlässt die Claim-Prüfung MainActivity.
     */
    protected open val stoppRequiredForKnock: Boolean = true

    // ========== Eingabe-Berechtigung ==========

    /** Im Multiplayer und gegen die KI darf nur der Spieler am Zug Eingaben tätigen.
     *  Im Debug-Modus KI vs KI (aiVsAi) sind alle Eingaben gesperrt. */
    protected fun inputAllowed(): Boolean {
        val g = game ?: return false
        return !g.aiVsAi && !g.drawOfferPending &&
            (localPlayer == null || g.currentPlayer == localPlayer) &&
            !(g.vsAi && g.currentPlayer == 1)
    }

    /** True, solange der Computergegner am Zug ist (Spieler 1 im Einzelspieler-Modus,
     *  beide Spieler im Debug-Modus KI vs KI). */
    protected fun isAiTurn(): Boolean {
        val g = game ?: return false
        return (g.aiVsAi || (g.vsAi && g.currentPlayer == 1)) && !g.isGameOver()
    }

    /** True, wenn der Undo-Button in der Aktionsleiste gezeigt wird (Issue #80):
     *  nur im Spiel gegen die KI (vsAi, nicht im KI-vs-KI-Debugmodus aiVsAi)
     *  und sobald die Aktionsleiste layoutet wurde (undoRect nicht leer). */
    internal fun undoButtonShown(): Boolean {
        val g = game ?: return false
        return g.vsAi && !g.aiVsAi && !undoRect.isEmpty
    }

    /**
     * Undo ist verfügbar, wenn Züge in der Historie liegen, Eingaben erlaubt
     * sind und nicht die KI am Zug ist – seit Issue #80 nur im Spiel gegen
     * die KI (vsAi, nicht aiVsAi): nicht in 2-Spieler-lokal, nicht online,
     * nicht im KI-vs-KI-Debugmodus. Issue #48: Im Einzelspieler-Modus
     * verweigert Game.canUndo() zusätzlich, sobald der oberste Historien-
     * Eintrag der KI gehört – die KI lässt sich so nicht neu würfeln.
     */
    internal open fun undoAvailable(): Boolean {
        val g = game ?: return false
        return g.vsAi && !g.aiVsAi && g.canUndo() && inputAllowed() && !isAiTurn()
    }

    /** Macht den letzten Zug rückgängig und meldet die Änderung (Issue #80:
     *  gemeinsamer Aktions-Pfad für Touch und den TalkBack-Knoten, der die
     *  aktuelle Guard-Prüfung über [undoAvailable] vornimmt). */
    protected open fun performUndo() {
        if (undoAvailable() && game?.undo() == true) onLocalAction?.invoke()
    }

    // ========== Gegnerzug-Hervorhebung ==========

    /**
     * Letzter Zug des Gegners (KI im Einzelspieler-Modus, Multiplayer-Gegner im
     * Multiplayer) als Start-/Zielfeld-Paar – Grundlage für die farbige
     * Markierung in allen vier Layouts. Null, wenn kein Spiel gesetzt ist, im
     * lokalen 2-Spieler-Modus am selben Gerät gespielt wird oder der letzte
     * Zug vom lokalen Spieler kam: Ein eigener Folgezug blendet die
     * Markierung damit automatisch aus, ein neues Spiel ebenso
     * ([Game.lastMove] folgt der Zug-Historie).
     */
    internal fun opponentMove(): Pair<Pile, Pile>? {
        val g = game ?: return null
        val opponent = localPlayer?.let { 1 - it } ?: if (g.vsAi) 1 else return null
        val last = g.lastMove ?: return null
        if (last.player != opponent) return null
        return last.from to last.to
    }

    /**
     * Slot-Rechteck eines Stapels für die Hervorhebung: oberste Karte (bei
     * gefächerten Tableau-Reihen inkl. Fächer-Offset über den Geometrie-Vertrag
     * [tableauCardRect]), sonst Basis-Slot ([baseRectOf]).
     */
    internal fun opponentMoveRect(pile: Pile): RectF? {
        val topIndex = pile.cards.lastIndex
        if (pile.type == PileType.TABLEAU && topIndex >= 0) {
            return tableauCardRect(pile, topIndex) ?: baseRectOf(pile)
        }
        return baseRectOf(pile)
    }

    /**
     * Zeichnet die Gegnerzug-Hervorhebung in allen Layouts mit derselben
     * Farbe (colors.xml, highlight_opponent_move): halbtransparente Füllung
     * plus kräftiger Rand auf Start- und Zielfeld des letzten gegnerischen
     * Zuges. Nach den Karten aufrufen, damit die Färbung auch die bewegte
     * Karte überdeckt. Das Blau ist auf beiden Brett-Hintergründen (dunkler
     * Filz des klassischen Layouts, heller Grund der übrigen Layouts) vom
     * grünen validTarget-Highlight und den goldene Karten-Rändern getrennt
     * erkennbar.
     */
    protected fun drawOpponentMoveHighlight(canvas: Canvas, u: Float) {
        val move = opponentMove() ?: return
        val color = context.getColor(R.color.highlight_opponent_move)
        val radius = CARD_RADIUS * u
        for (pile in listOf(move.first, move.second)) {
            val rect = opponentMoveRect(pile) ?: continue
            paint.style = Paint.Style.FILL
            paint.color = withAlpha(color, 70)
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f * u
            paint.color = withAlpha(color, 230)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
    }

    // ========== „Stopp!“-Ruf (Issues #22/#23) ==========

    /** „Stopp!“ ist möglich, sobald ein Pflichtzug übersehen wurde – auch
     *  mitten im Zug des Säumigen (Issue #22). Gegen den Menschen klopft die
     *  KI selbst (kickAi). */
    protected fun isStoppClaimable(): Boolean {
        val g = game ?: return false
        return !g.aiVsAi && !g.isGameOver() && g.stoppClaimableFor != null &&
            !(g.vsAi && g.stoppClaimableFor == 0)
    }

    /** „Stopp!“ ist vom Zug-Input entkoppelt (Issue #22): Der lokale Spieler
     *  darf rufen, sobald er der Gegner des Säumigen ist – unabhängig davon,
     *  wer gerade am Zug ist (gemeinsame, getestete Bedingung in
     *  Game.stoppClaimAllowedFor). */
    protected fun stoppClaimAllowed(): Boolean =
        game?.stoppClaimAllowedFor(localPlayer) ?: false

    // ========== 13er-Stapel-Inspektion (Issue #41) ==========

    /**
     * Gerade inspizierter 13er-Stapel (Reserve) oder null. Tap auf einen der
     * beiden 13er-Stapel (beide Spieler-Slots) öffnet die zentrale Ansicht
     * ([drawReserveInspectOverlay]); ein beliebiger Tap schließt sie wieder.
     * Rein lesend: Der Spielzustand bleibt unverändert, und Drag/Undo/Stopp
     * werden nicht gestört – solange die Ansicht offen ist, startet kein Drag,
     * Klopfen und Einstellungen feuern nicht.
     */
    internal var inspectReserve: Pile? = null

    /**
     * Issue #41: Ansicht eines 13er-Stapels (Reserve) über dem Brett – zentral
     * in der Basis, damit alle Layouts dieselbe Ansicht zeigen. Inhalt (siehe
     * [ReserveInspection] zur Regelfrage-Entscheidung):
     * - Titel mit Besitzer und Gesamtanzahl der Karten,
     * - alle aufgedeckten Karten, oberste zuerst, mit vollständiger Identität
     *   (öffentlich, da offen auf dem Tisch) – aufgedeckte Gegner-Karten
     *   zusätzlich klar als „Gegner“ gekennzeichnet,
     * - verdeckte Karten NUR als Anzahl (nie Identität, auch nicht bei
     *   Gegner-Karten: Die Identität einer verdeckten Karte ist regulär keine
     *   zulässige Information – im Multiplayer könnte der Gegner
     *   sonst bluffen bzw. Information von der Anzeige des anderen Geräts
     *   mitnehmen; konservative Entscheidung, dokumentiert in README und
     *   ReserveInspection).
     * Ein beliebiger Tap schließt die Ansicht; der Spielzustand ändert sich
     * dabei nicht.
     */
    protected fun drawReserveInspectOverlay(canvas: Canvas) {
        val pile = inspectReserve ?: return
        val g = game ?: return
        // Partieende oder neues Spiel (anderes Game-Objekt) unter offener
        // Ansicht: still schließen statt veraltete Daten zu zeigen.
        if (g.isGameOver() || g.reserves.none { it === pile }) {
            inspectReserve = null
            return
        }
        val inspection = pile.reserveInspection()
        val w = width.toFloat()
        val h = height.toFloat()
        val u = w / REF_W
        val accentOrange = context.getColor(R.color.accent_orange)

        // Abdunkelung wie im Detail-Overlay des klassischen Layouts
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(170, 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, paint)

        fun centerText(text: String, centerY: Float, size: Float, color: Int) {
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = size
            paint.color = color
            canvas.drawText(text, w / 2f, centerY - (paint.descent() + paint.ascent()) / 2f, paint)
        }

        // Titel: Besitzer + Gesamtanzahl (Akzeptanzkriterium „Anzahl der Karten“)
        // Issue #77: auf die View-Breite ellipsisieren (Sicherheitsnetz für
        // lange Spielernamen) – gemessen mit derselben Schriftgröße und
        // Typeface, die centerText gleich zum Zeichnen setzt.
        val titleFull = "13er-Stapel ${playerNames[inspection.owner]} – ${inspection.totalCount} Karten"
        overlayTextPaint.textSize = 14f * u
        overlayTextPaint.typeface = paint.typeface
        val titleShown = TextUtils.ellipsize(
            titleFull, overlayTextPaint, w * 0.94f, TextUtils.TruncateAt.END
        ).toString()
        centerText(titleShown, h * 0.08f, 14f * u, Color.WHITE)

        // Nur aufgedeckte Karten, oberste zuerst – verdeckte Karten nur als
        // Anzahl im Footer (nie als Grid, Regelfrage-Entscheidung siehe
        // ReserveInspection).
        val cards = inspection.faceUpCards
        if (cards.isNotEmpty()) {
            val cols = min(4, cards.size)
            val rows = ceil(cards.size / cols.toFloat()).toInt()
            // Platz für die „Gegner“-Kennzeichnung unter aufgedeckten
            // Gegner-Karten, falls vorhanden
            val labelH = if (inspection.opponentFaceUpCount > 0) 0.24f else 0.08f
            val gridTop = h * 0.13f
            val gridH = h * 0.64f
            val availW = w * 0.94f
            val cw = min(availW / cols, gridH / (rows * (1f + labelH) * 1.45f))
            val ch = cw * 1.45f
            val gap = cw * 0.08f
            val rowStep = ch * (1f + labelH)
            val totalW = cols * cw + (cols - 1) * gap
            val totalH = (rows - 1) * rowStep + ch
            val left = (w - totalW) / 2f
            val top = gridTop + (gridH - totalH) / 2f
            cards.forEachIndexed { i, card ->
                val col = i % cols
                val row = i / cols
                val rect = RectF(
                    left + col * (cw + gap), top + row * rowStep,
                    left + col * (cw + gap) + cw, top + row * rowStep + ch
                )
                drawCardFace(canvas, card, rect, highlighted = i == 0, u)
                // Aufgedeckte Gegner-Karten klar kennzeichnen
                if (card.owner != inspection.owner) {
                    paint.style = Paint.Style.FILL
                    paint.textAlign = Paint.Align.CENTER
                    paint.textSize = 10f * u
                    paint.color = accentOrange
                    canvas.drawText("Gegner", rect.centerX(), rect.bottom + ch * 0.18f, paint)
                }
            }
        }

        // Verdeckte Karten: NUR Anzahl, nie Identität (Regelfrage-Entscheidung)
        val footerY = h * 0.85f
        val opponentTotal = inspection.opponentFaceUpCount + inspection.faceDownOpponentCount
        centerText(
            "Gegner-Karten: $opponentTotal " +
                "(aufgedeckt ${inspection.opponentFaceUpCount}, verdeckt ${inspection.faceDownOpponentCount})",
            footerY, 12f * u, accentOrange
        )
        centerText(
            if (inspection.faceDownCount > 0) "Verdeckt: ${inspection.faceDownCount} Karten"
            else "Alle Karten aufgedeckt",
            footerY + 16f * u, 12f * u, Color.WHITE
        )
        centerText("Tippen zum Schließen", footerY + 32f * u, 11f * u, withAlpha(Color.WHITE, 180))
    }

    // ========== Touch-/Drop-Skelett ==========

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchStart.set(x, y)
                moved = false
                // isGameOver() deckt Sieg, Remis und das pausierende Remis-Angebot ab;
                // die Zählung läuft bereits in Game nach jeder Aktion.
                val gOver = game?.let { it.isGameOver() } == true
                downOnBack = !gOver && backRect.contains(x, y)
                downOnMenu = !gOver && !downOnBack && inspectReserve == null &&
                    menuRect.contains(x, y)
                downOnKnock = !gOver && !downOnBack && !downOnMenu &&
                    inspectReserve == null && knockRect.contains(x, y)
                downOnUndo = !gOver && !downOnBack && !downOnMenu && !downOnKnock &&
                    inspectReserve == null && undoButtonShown() && undoRect.contains(x, y)
                if (!downOnBack && !downOnMenu && !downOnKnock && !downOnUndo && !gOver &&
                    inspectReserve == null && inputAllowed()
                ) {
                    val g = game ?: return true
                    // Karten greifen: im Tableau jede Karte, sonst nur die oberste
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
                            // Gezogene Karte ~6 % größer (Styling-Paket Punkt 9,
                            // identisch zum klassischen Layout/GameDragController)
                            dragW = CARD_W * scaleU * GameDragController.DRAG_SCALE
                            dragH = CARD_H * scaleV * GameDragController.DRAG_SCALE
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
                    // isGameOver() deckt Sieg, Remis und das pausierende Remis-Angebot ab.
                    game?.let { it.isGameOver() } == true ->
                        handleEndScreenTap(x, y)
                    downOnBack && backRect.contains(x, y) -> performTopBarBack()
                    downOnMenu && menuRect.contains(x, y) -> performTopBarMenu(x, y)
                    // Issue #41: Offene 13er-Stapel-Ansicht schließt ein
                    // beliebiger Tap; Drag (dragFrom == null, siehe ACTION_DOWN)
                    // und Klopfen feuern dabei nicht.
                    inspectReserve != null -> inspectReserve = null
                    // Undo-Button in der Aktionsleiste (Issue #80): nur gegen die
                    // KI sichtbar; performUndo prüft die aktuelle Berechtigung.
                    downOnUndo && undoRect.contains(x, y) &&
                        undoRect.contains(touchStart.x, touchStart.y)
                    -> performUndo()
                    // „Stopp!“ rufen: der lokale Spieler als Gegner des Säumigen –
                    // auch mitten in dessen Zug (Issue #22); die Claim-Logik
                    // (caller = Nicht-Säumiger, claimStopp, Stopp-Dialog, Sync)
                    // liegt in MainActivity (Issue #29b/#23)
                    dragFrom == null && downOnKnock &&
                        (!stoppRequiredForKnock || (isStoppClaimable() && stoppClaimAllowed())) &&
                        knockRect.contains(x, y) &&
                        knockRect.contains(touchStart.x, touchStart.y)
                    -> onKnockClick?.invoke()
                    else -> {
                        val g = game
                        val from = dragFrom
                        if (g != null && from != null && !moved && from.type == PileType.RESERVE) {
                            // Issue #42: Tap ohne Drag-Bewegung auf einen 13er-Stapel.
                            // Verdeckte oberste Karte: manuell umdrehen (freie
                            // Aktion ohne Zugwechsel; der Stapel war als Quelle
                            // greifbar, also sind Eingaben erlaubt). Offene
                            // oberste Karte: Inspektions-Ansicht öffnen.
                            // Issue #46 (Defense in Depth): Umdrehen nur auf dem
                            // eigenen Slot des Spielers am Zug – ein Tap auf die
                            // verdeckte Gegner-Karte bleibt wirkungslos
                            // (Game.tapReserve prüft den Besitzer zusätzlich).
                            val top = from.top
                            if (top != null && !top.faceUp) {
                                if (from.owner == g.currentPlayer && g.tapReserve(from)) {
                                    onLocalAction?.invoke()
                                    onAfterAction?.invoke()
                                }
                            } else {
                                inspectReserve = from
                            }
                        } else if (g != null && from != null) {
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
                        } else if (g != null) {
                            if (inputAllowed()) {
                                // Tap auf den Talon: oberste Karte aufdecken / Ablage auffüllen
                                val hand = g.hands[g.currentPlayer]
                                val rect = baseRectOf(hand)
                                if (rect != null && rect.contains(x, y) &&
                                    rect.contains(touchStart.x, touchStart.y)
                                ) {
                                    val before = g.currentPlayer to (hand.cards.size to hand.top?.faceUp)
                                    g.tapHand(hand)
                                    val after = g.currentPlayer to (hand.cards.size to hand.top?.faceUp)
                                    if (before != after) {
                                        onLocalAction?.invoke()
                                        onAfterAction?.invoke()
                                    }
                                }
                            }
                            // Issue #41/#42: Tap auf einen 13er-Stapel (Reserve):
                            // Ist die oberste Karte verdeckt, dreht der Tap sie
                            // manuell um (freie Aktion, nur auf dem eigenen Slot
                            // des Spielers am Zug – Issue #46, Defense in
                            // Depth –, nur wenn Eingaben erlaubt). Ist sie
                            // offen, öffnet sich die Inspektions-Ansicht (rein
                            // lesend, unabhängig vom Zug).
                            g.reserves.firstOrNull { p ->
                                val r = baseRectOf(p)
                                r != null && r.contains(x, y) && r.contains(touchStart.x, touchStart.y)
                            }?.let { pile ->
                                val top = pile.top
                                if (top != null && !top.faceUp &&
                                    pile.owner == g.currentPlayer && inputAllowed()
                                ) {
                                    if (g.tapReserve(pile)) {
                                        onLocalAction?.invoke()
                                        onAfterAction?.invoke()
                                    }
                                } else {
                                    inspectReserve = pile
                                }
                            }
                        }
                    }
                }
                dragFrom = null
                dragCount = 1
                downOnBack = false
                downOnMenu = false
                downOnKnock = false
                downOnUndo = false
            }
            MotionEvent.ACTION_CANCEL -> {
                dragFrom = null
                dragCount = 1
                downOnBack = false
                downOnMenu = false
                downOnKnock = false
                downOnUndo = false
            }
        }
        invalidate()
        return true
    }

    /**
     * Tap im End-Screen (Issue #4): "Neues Spiel" meldet das Ergebnis und startet
     * die nächste Partie (Multiplayer: Der Raum-Host startet neu und sendet den
     * Zustand, alle anderen fordern den Neustart beim Host an – die
     * MainActivity entscheidet über onRestartRequest anhand der Host-Rolle,
     * nicht anhand des Spieler-Index). "Zum Menü" meldet das Ergebnis
     * ebenfalls und öffnet das Startmenü.
     */
    protected fun handleEndScreenTap(x: Float, y: Float) {
        val g = game ?: return
        if (g.drawOfferPending) return
        fun inside(rect: RectF) =
            rect.contains(x, y) && rect.contains(touchStart.x, touchStart.y)
        when {
            inside(endScreen.newGameRect) -> performEndScreenNewGame()
            inside(endScreen.menuRect) -> performEndScreenToMenu()
        }
    }

    /**
     * "Neues Spiel" im End-Screen (Issue #70): gemeinsamer Aktions-Pfad für
     * Touch ([handleEndScreenTap]) und die TalkBack-Knoten-Aktion. Meldet das
     * Ergebnis und startet die nächste Partie (Multiplayer: Der Raum-Host
     * startet neu und sendet den Zustand, alle anderen fordern den Neustart
     * beim Host an – die MainActivity entscheidet über [onRestartRequest]
     * anhand der Host-Rolle, nicht anhand des Spieler-Index).
     */
    protected fun performEndScreenNewGame() {
        val g = game ?: return
        onGameEnd?.invoke(g.winner)
        if (localPlayer == null) {
            g.newGame()
        } else {
            onRestartRequest?.invoke()
        }
        onAfterAction?.invoke()
    }

    /** "Zum Menü" im End-Screen (Issue #70): gemeinsamer Aktions-Pfad für
     *  Touch ([handleEndScreenTap]) und die TalkBack-Knoten-Aktion. */
    protected fun performEndScreenToMenu() {
        val g = game ?: return
        onGameEnd?.invoke(g.winner)
        onEndToMenu?.invoke()
    }

    /** Zurück-Pfeil der TopBar (Issue #70): gemeinsamer Aktions-Pfad für
     *  Touch und die TalkBack-Knoten-Aktion. */
    protected fun performTopBarBack() {
        onBackClick?.invoke()
    }

    /** Überlauf-Menü (⋮) der TopBar (Issue #70): gemeinsamer Aktions-Pfad für
     *  Touch und die TalkBack-Knoten-Aktion; [x]/[y] (View-Koordinaten)
     *  verankern das Popup-Menü in der MainActivity. */
    protected fun performTopBarMenu(x: Float, y: Float) {
        onMenuClick?.invoke(x, y)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (timerStartMs == 0L) timerStartMs = SystemClock.elapsedRealtime()
    }

    override fun performClick(): Boolean {
        // Accessibility-Klick (z. B. TalkBack-Fokus-Aktivierung): bewusst ohne
        // Seiteneffekt (Issue #13). Alle Aktionen laufen über den Touch-Pfad
        // in onTouchEvent(); das Überlauf-Menü wird dort über menuRect
        // getroffen und ruft onMenuClick. (Das Extra-Layout überschreibt
        // performClick für den Accessibility-Zugriff auf das Menü.)
        return super.performClick()
    }

    // ========== TalkBack für die Canvas-Buttons (Issue #70) ==========

    /** Accessibility-Provider mit den virtuellen Knoten für die Canvas-Buttons
     *  (Issue #70): End-Screen ("Neues Spiel"/"Zum Menü") bzw. TopBar
     *  ("Zurück"/"Menü öffnen") – je nach Spielzustand. */
    private val a11yHelper = CanvasButtonA11yHelper(this)

    init {
        ViewCompat.setAccessibilityDelegate(this, a11yHelper)
    }

    /** Reicht Hover-Events (TalkBack „Exploration per Berührung") an den
     *  Accessibility-Provider durch (Issue #70). */
    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        a11yHelper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    /**
     * Welcher Knoten-Satz der TalkBack-Provider aktuell anbietet (Issue #70):
     * [A11Y_SET_END_SCREEN] bei Partieende ohne offenes Remis-Angebot,
     * [A11Y_SET_TOPBAR], solange keine Partie beendet ist, sonst
     * [A11Y_SET_NONE] (pausierendes Remis-Angebot).
     */
    private fun a11yVisibleSet(): Int {
        val g = game ?: return A11Y_SET_TOPBAR
        return when {
            g.isGameOver() && !g.drawOfferPending -> A11Y_SET_END_SCREEN
            g.isGameOver() -> A11Y_SET_NONE
            else -> A11Y_SET_TOPBAR
        }
    }

    /** Zuletzt an den Provider gemeldeter Zustand (Issue #70). */
    private var a11yLastSet = -1
    private val a11yLastBackRect = RectF()
    private val a11yLastMenuRect = RectF()
    private val a11yLastNewGameRect = RectF()
    private val a11yLastEndMenuRect = RectF()
    private val a11yLastUndoRect = RectF()
    private val a11yLastResultRect = RectF()
    private var a11yLastResultText = ""
    private val a11yLastStatusRect = RectF()
    private var a11yLastStatusText = ""

    /** Aktuell gezeichneter Pillen-Bereich des Zugstatus (Issue #76) – gesetzt
     *  in [drawTopBar]; leer, solange keine Status-Pille gezeichnet wird. */
    private val statusPillRect = RectF()

    /** VOLLSTÄNDIGER Zugstatus-Text zur zuletzt gezeichneten Pille (Issue #76) –
     *  Inhalt des TalkBack-Knotens [A11Y_STATUS], damit die ggf. zweizeilig
     *  umgebrochene (oder im Fallback ellipsisierte) Anzeige die volle
     *  Information behält. */
    private var statusPillText = ""

    /** Voller Ergebnistext des End-Screens (Issue #77): „… gewinnt!“ bzw.
     *  „Unentschieden!“ mit VOLLEM Spielernamen – Inhalt des nicht-klickbaren
     *  TalkBack-Knotens [A11Y_RESULT], damit die durch Ellipsize gekürzte
     *  Anzeige die volle Information behält. */
    private fun endScreenResultText(): String {
        val g = game ?: return ""
        val winner = g.winner ?: return context.getString(R.string.end_draw)
        return context.getString(R.string.end_wins, playerNames[winner])
    }

    /**
     * Invalidiert den TalkBack-Provider, wenn sich der sichtbare Knoten-Satz
     * oder eine Button-Fläche seit dem letzten Aufruf geändert hat (Issue #70).
     * Aufgerufen aus [drawTopBar] und [drawEndScreenOverlay] – beide laufen in
     * allen vier Layouts bei jedem Frame.
     */
    private fun invalidateA11yNodesIfChanged() {
        val set = a11yVisibleSet()
        val resultText = if (set == A11Y_SET_END_SCREEN) endScreenResultText() else ""
        if (set == a11yLastSet &&
            backRect.sameRect(a11yLastBackRect) &&
            menuRect.sameRect(a11yLastMenuRect) &&
            endScreen.newGameRect.sameRect(a11yLastNewGameRect) &&
            endScreen.menuRect.sameRect(a11yLastEndMenuRect) &&
            undoRect.sameRect(a11yLastUndoRect) &&
            endScreen.resultRect.sameRect(a11yLastResultRect) &&
            resultText == a11yLastResultText &&
            statusPillRect.sameRect(a11yLastStatusRect) &&
            statusPillText == a11yLastStatusText
        ) return
        a11yLastSet = set
        a11yLastBackRect.set(backRect)
        a11yLastMenuRect.set(menuRect)
        a11yLastNewGameRect.set(endScreen.newGameRect)
        a11yLastEndMenuRect.set(endScreen.menuRect)
        a11yLastUndoRect.set(undoRect)
        a11yLastResultRect.set(endScreen.resultRect)
        a11yLastResultText = resultText
        a11yLastStatusRect.set(statusPillRect)
        a11yLastStatusText = statusPillText
        a11yHelper.invalidateRoot()
    }

    /** RectF-Vergleich über die Kanten (RectF.equals vergleicht nur Referenzen). */
    private fun RectF.sameRect(other: RectF): Boolean =
        left == other.left && top == other.top &&
            right == other.right && bottom == other.bottom

    /**
     * Virtuelle TalkBack-Knoten für die Canvas-Buttons (Issue #70/#80): End-Screen
     * ("Neues Spiel"/"Zum Menü") plus – nicht klickbar – der volle Ergebnistext
     * (Issue #77, [A11Y_RESULT]), TopBar ("Zurück"/"Menü öffnen") plus – nicht
     * klickbar – der volle Zugstatus-Text (Issue #76, [A11Y_STATUS]) und – nur
     * gegen die KI – der Undo-Button der Aktionsleiste. ACTION_CLICK
     * führt exakt dieselbe Logik wie der Touch-Pfad aus
     * ([performEndScreenNewGame], [performEndScreenToMenu], [performTopBarBack],
     * [performTopBarMenu], [performUndo]); performClick() der View bleibt bewusst ohne
     * Seiteneffekt (Issue #13).
     */
    private inner class CanvasButtonA11yHelper(host: BaseGameView) : ExploreByTouchHelper(host) {

        override fun getVirtualViewAt(x: Float, y: Float): Int =
            when (a11yVisibleSet()) {
                A11Y_SET_END_SCREEN -> when {
                    endScreen.newGameRect.contains(x, y) -> A11Y_NEW_GAME
                    endScreen.menuRect.contains(x, y) -> A11Y_TO_MENU
                    endScreen.resultRect.contains(x, y) -> A11Y_RESULT
                    else -> INVALID_ID
                }
                A11Y_SET_TOPBAR -> when {
                    backRect.contains(x, y) -> A11Y_BACK
                    menuRect.contains(x, y) -> A11Y_OPEN_MENU
                    undoButtonShown() && undoRect.contains(x, y) -> A11Y_UNDO
                    statusPillRect.contains(x, y) -> A11Y_STATUS
                    else -> INVALID_ID
                }
                else -> INVALID_ID
            }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            when (a11yVisibleSet()) {
                A11Y_SET_END_SCREEN -> {
                    virtualViewIds.add(A11Y_NEW_GAME)
                    virtualViewIds.add(A11Y_TO_MENU)
                    // Issue #77: voller Ergebnistext (Anzeige ist per Ellipsize
                    // ggf. gekuerzt) – Knoten erst, wenn der End-Screen gezeichnet
                    // wurde und seine Bounds kennt
                    if (!endScreen.resultRect.isEmpty) virtualViewIds.add(A11Y_RESULT)
                }
                A11Y_SET_TOPBAR -> {
                    virtualViewIds.add(A11Y_BACK)
                    virtualViewIds.add(A11Y_OPEN_MENU)
                    // Issue #80: Undo-Knoten nur gegen die KI (vsAi, nicht aiVsAi)
                    if (undoButtonShown()) virtualViewIds.add(A11Y_UNDO)
                    // Issue #76: Zugstatus-Knoten nur, solange die Status-Pille
                    // gezeichnet wurde (Bounds bekannt)
                    if (!statusPillRect.isEmpty) virtualViewIds.add(A11Y_STATUS)
                }
            }
        }

        // setBoundsInParent ist in androidx.core deprecated („Accessibility
        // Services sollen die Bounds nicht kennen") – ExploreByTouchHelper
        // verlangt die Parent-Bounds aber zwingend (sonst RuntimeException)
        // und leitet daraus die Bildschirm-Koordinaten ab.
        @Suppress("DEPRECATION")
        override fun onPopulateNodeForVirtualView(
            virtualViewId: Int,
            node: AccessibilityNodeInfoCompat
        ) {
            if (virtualViewId == A11Y_RESULT) {
                // Issue #77: NICHT-klickbarer Knoten, der bei sichtbarem
                // EndScreen den VOLLEN Ergebnistext ansagt (die Anzeige ist
                // per Ellipsize auf die Panel-Breite gekuerzt).
                node.contentDescription = endScreenResultText()
                node.className = "android.widget.TextView"
                node.isClickable = false
                val bounds = Rect()
                endScreen.resultRect.round(bounds)
                node.setBoundsInParent(bounds)
                return
            }
            if (virtualViewId == A11Y_STATUS) {
                // Issue #76: NICHT-klickbarer Knoten, der den VOLLSTÄNDIGEN
                // Zugstatus ansagt – die Anzeige kann zweizeilig umgebrochen
                // (oder im Sicherheitsnetz-Fallback ellipsisiert) sein.
                node.contentDescription = statusPillText
                node.className = "android.widget.TextView"
                node.isClickable = false
                val bounds = Rect()
                statusPillRect.round(bounds)
                node.setBoundsInParent(bounds)
                return
            }
            val (label, rect) = when (virtualViewId) {
                A11Y_NEW_GAME ->
                    context.getString(R.string.a11y_new_game) to endScreen.newGameRect
                A11Y_TO_MENU ->
                    context.getString(R.string.a11y_to_menu) to endScreen.menuRect
                A11Y_BACK ->
                    context.getString(R.string.a11y_back) to backRect
                A11Y_OPEN_MENU ->
                    context.getString(R.string.a11y_open_menu) to menuRect
                A11Y_UNDO ->
                    context.getString(R.string.a11y_undo) to undoRect
                else -> return
            }
            node.contentDescription = label
            node.className = "android.widget.Button"
            node.isClickable = true
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            val bounds = Rect()
            rect.round(bounds)
            node.setBoundsInParent(bounds)
        }

        override fun onPerformActionForVirtualView(
            virtualViewId: Int,
            action: Int,
            arguments: Bundle?
        ): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            // Nur ausführen, wenn der Knoten aktuell auch sichtbar wäre – der
            // Spielzustand kann sich seit dem Erzeugen des Knotens geändert haben.
            when (virtualViewId) {
                A11Y_NEW_GAME ->
                    if (a11yVisibleSet() == A11Y_SET_END_SCREEN) {
                        performEndScreenNewGame()
                        return true
                    }
                A11Y_TO_MENU ->
                    if (a11yVisibleSet() == A11Y_SET_END_SCREEN) {
                        performEndScreenToMenu()
                        return true
                    }
                A11Y_BACK ->
                    if (a11yVisibleSet() == A11Y_SET_TOPBAR) {
                        performTopBarBack()
                        return true
                    }
                A11Y_OPEN_MENU ->
                    if (a11yVisibleSet() == A11Y_SET_TOPBAR) {
                        // Wie der Touch-Pfad: Popup-Menü am Menü-Symbol verankern
                        performTopBarMenu(menuRect.centerX(), menuRect.centerY())
                        return true
                    }
                A11Y_UNDO ->
                    if (a11yVisibleSet() == A11Y_SET_TOPBAR && undoButtonShown()) {
                        // Wie der Touch-Pfad: performUndo prüft die aktuelle Guard
                        performUndo()
                        return true
                    }
            }
            return false
        }
    }

    // ========== HUD-Leiste (oben) ==========

    /**
     * HUD-Leiste der hellen Layouts (Zonen/Extra): Der Inhalt der TopBar
     * (TopBar-Design-Skizze des Users) zeichnet [drawTopBar] mit Text-/Icon-
     * Farbe INK; das klassische GameView ruft dieselbe Funktion über seinen
     * Renderer mit Weiß (dunkler Tisch). Die Trennlinie unten und der
     * Invalidierungs-Rhythmus ([scheduleHudInvalidation]) bleiben hier.
     */
    protected fun drawHud(canvas: Canvas, rect: RectF, u: Float, v: Float) {
        val g = game
        drawTopBar(canvas, rect, u, INK)

        // Trennlinie nach unten
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = 1f
        paint.color = withAlpha(INK, 77) // 30 %
        canvas.drawLine(2f * u, rect.bottom, rect.right - 2f * u, rect.bottom, paint)

        // Nächste Timer-Aktualisierung anstoßen (layout-spezifischer Hook)
        scheduleHudInvalidation(g)
    }

    /**
     * TopBar-Inhalt (TopBar-Design-Skizze des Users, portiert von Compose auf
     * Canvas; KEIN Compose, AGENTS.md): links Zurück-Pfeil (mind. 48 dp
     * Touchfläche) – tippen meldet [onBackClick] (Sicherheits-Dialog in
     * MainActivity) –, danach die Zug-Status-Pille (halbtransparent in der
     * Icon-Farbe, Alpha 0.18, voll gerundet) mit farbigem Punkt (10 dp:
     * Icon-Farbe im eigenen Zug, #FFD166 im Gegnerzug) und Text (semibold),
     * Timer mittig in Monospace (Ziffern springen nicht; im Gegnerzug leicht
     * transparenter) und rechts das Überlauf-Menü (⋮) – tippen meldet
     * [onMenuClick] mit der Tipp-Position.
     *
     * Issue #76 (PO-Hybrid): Der Status-Text skaliert mit der System-
     *  schriftgröße (Basis 14sp über scaledDensity, Untergrenze 11.5u für
     *  exakt heutiges Aussehen bei font_scale 1.0). Passt er nicht auf eine
     *  Zeile, wird zunächst EINZEILIG mit maximal ~10 % Verkleinerung
     *  versucht (Schritte um 0.5u, Untergrenze 90 % der Basisgröße) – bei
     *  font_scale 1.0 reproduziert das exakt das alte Aussehen. Gelingt das
     *  nicht, wird über [wrapStatusText] auf ZWEI Zeilen bei VOLLER Größe
     *  umgebrochen (Zeile 2 darf unter dem Timer bis kurz vors Menü-Recht
     *  reichen); die Pille wird dann entsprechend höher (vertikal zentriert,
     *  auf die TopBar-Höhe begrenzt). Erst wenn auch das nicht passt, senkt
     *  [selectStatusTextLayout] die Größe Richtung Mindestgröße, und
     *  Ellipsize bleibt das letzte Sicherheitsnetz. Timer und übrige
     *  Elemente bleiben unverändert.
     *
     * [fg] ist die Icon-/Textfarbe: INK auf den hellen Layouts (Basis),
     * Weiß im klassischen Layout (Renderer, dunkler Tisch) – Geometrie und
     * Touch-Rechtecke sind damit in beiden Render-Pfaden identisch.
     */
    internal fun drawTopBar(canvas: Canvas, rect: RectF, u: Float, fg: Int) {
        val density = resources.displayMetrics.density
        val centerY = rect.centerY()
        val g = game

        // Touchflächen: Zurück links, Überlauf-Menü (⋮) rechts – je mind. 48 dp
        val touchW = maxOf(48f * density, 36f * u)
        backRect.set(0f, 0f, touchW, rect.height())
        menuRect.set(rect.right - touchW, 0f, rect.right, rect.height())

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 2f * u
        paint.color = fg

        // Links: Zurück-Pfeil (horizontale Linie + Pfeilspitze nach links)
        val bx = backRect.centerX()
        val arm = 6f * u
        canvas.drawLine(bx - arm, centerY, bx + arm, centerY, paint)
        canvas.drawLine(bx - arm, centerY, bx - arm + arm * 0.7f, centerY - arm * 0.7f, paint)
        canvas.drawLine(bx - arm, centerY, bx - arm + arm * 0.7f, centerY + arm * 0.7f, paint)

        // Rechts: Überlauf-Menü (⋮) – drei Punkte
        paint.style = Paint.Style.FILL
        val mx = menuRect.centerX()
        for (k in intArrayOf(-1, 0, 1)) {
            canvas.drawCircle(mx, centerY + k * 4.5f * u, 1.6f * u, paint)
        }

        // Mitte: Timer – bei neuer Partie neu starten (Issue #16: newGame()
        // setzt game.startedAtMs zurück; die Uhr darf nicht über Partien
        // hinweg weiterlaufen). Monospace, damit die Ziffern nicht springen.
        if (g != null && g.startedAtMs != lastHudGameStartMs) {
            lastHudGameStartMs = g.startedAtMs
            timerStartMs = SystemClock.elapsedRealtime()
        }
        val elapsedSec = ((SystemClock.elapsedRealtime() - timerStartMs) / 1000L).coerceAtLeast(0)
        val timerText = context.getString(R.string.zone_timer_format, elapsedSec / 60, elapsedSec % 60)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 14f * u
        paint.typeface = Typeface.MONOSPACE
        val status = g?.let { hudStatus(it) }
        // Skizze: Timer im Gegnerzug leicht transparenter
        paint.color = if (status?.ownTurn == false) withAlpha(fg, 179) else fg
        val timerTop = centerY - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(timerText, rect.centerX(), timerTop, paint)
        val timerW = paint.measureText(timerText)
        paint.typeface = null

        // Zug-Status-Pille zwischen Zurück-Pfeil und Timer (Issue #76,
        // PO-Hybrid: Der Text skaliert mit der System-Schriftgröße; passt er
        // nicht auf eine Zeile, wird zuerst EINZEILIG mit max. ~10 % Shrink
        // versucht – bei font_scale 1.0 exakt das alte Aussehen –, sonst
        // ZWEIZEILIG bei voller Größe umgebrochen. Die kritische Statusinfo
        // darf nicht verloren gehen; ellipsisiert wird nur noch als letztes
        // Sicherheitsnetz. Details: selectStatusTextLayout.)
        if (g != null && status != null) {
            // scaledDensity ist ab compileSdk 37 deprecated; der direkte Zugriff
            // bleibt hier bewusst (Issue #76), da er die tatsächliche System-
            // schriftgröße inkl. OEM-Anpassungen abbildet (Muster wie EndScreen).
            @Suppress("DEPRECATION")
            val scaledDensity = resources.displayMetrics.scaledDensity
            val dotR = 4.2f * u          // ~10 dp Punkt
            val dotGap = 4.5f * u       // Punkt → Text
            val padH = 7f * u           // Innenrand der Pille (horizontal)
            val padV = 1.5f * u         // Innenrand der Pille (vertikal)
            val lineGap = 1f * u        // Abstand zwischen zwei Textzeilen
            val pillLeft = touchW + 2f * u
            val textX = pillLeft + padH + 2 * dotR + dotGap
            // Zeile 1 sitzt wie bisher neben dem Timer (Pillen-Rechtskante
            // bleibt 6u links vom Timer); Zeile 2 darf unter dem Timer bis
            // kurz vors Menü-Recht reichen (Pillen-Rechtskante bleibt dabei
            // 2u links vom Menü – der Timer bleibt durch die nur halb-
            // transparente Pillenfüllung gut lesbar).
            val availTop = (
                (rect.centerX() - timerW / 2f - 6f * u) - pillLeft -
                    2 * padH - 2 * dotR - dotGap
                ).coerceAtLeast(2f * u)
            val availBottom = (menuRect.left - 2f * u - padH - textX).coerceAtLeast(2f * u)
            // Basis 14sp über scaledDensity; die 11.5u-Untergrenze sichert, dass
            // font_scale 1.0 auf JEDEM Gerät exakt das bisherige Aussehen
            // reproduziert (auf dem Referenzgerät gilt 11.5u ≈ 14sp).
            val baseSize = maxOf(14f * scaledDensity, 11.5f * u)
            // Mindestgröße: Darunter wird der Status unleserlich – erst dann
            // greift der Ellipsize-Fallback (sollte praktisch nie nötig sein,
            // da vorher zweizeilig umgebrochen und ggf. vertikal eingepasst wird).
            val minSize = maxOf(10f * scaledDensity, 9f * u)
            // Fake-Bold VOR dem Messen setzen, damit Messung und Zeichnung
            // übereinstimmen (der alte Code maß faktisch ebenfalls mit Fake-Bold,
            // da das Flag frameübergreifend gesetzt blieb).
            hudTextPaint.isFakeBoldText = true
            hudTextPaint.textAlign = Paint.Align.LEFT
            val measure: (String, Float) -> Float = { s, sz ->
                hudTextPaint.textSize = sz
                hudTextPaint.measureText(s)
            }
            fun lineHeight(sz: Float): Float {
                hudTextPaint.textSize = sz
                return hudTextPaint.descent() - hudTextPaint.ascent()
            }
            fun pillHeight(lineCount: Int, sz: Float): Float {
                val lh = lineHeight(sz)
                // Einzeilig bleibt die Pille mindestens so hoch wie bisher
                // (17u) – bei font_scale 1.0 exakt das heutige Aussehen.
                return if (lineCount <= 1) maxOf(17f * u, lh + 2 * padV)
                else lineCount * lh + (lineCount - 1) * lineGap + 2 * padV
            }
            // Größen-/Zeilen-Auswahl als reine Funktion (Issue #76, PO-Hybrid:
            // zweizeiliges Ergebnis zuerst einzeilig mit max. ~10 % Shrink
            // versuchen, sonst Umbruch bei voller Größe behalten; Details und
            // vertikaler Guard siehe selectStatusTextLayout).
            val selection = selectStatusTextLayout(
                status.text, baseSize, minSize, 0.5f * u,
                availTop, availBottom, rect.height(),
                measure
            ) { count, sz -> pillHeight(count, sz) }
            val size = selection.size
            var lines = selection.lines
            if (selection.ellipsizeFallback) {
                // Letztes Sicherheitsnetz (sollte praktisch nie greifen): bei
                // Mindestgröße auf eine Zeile neben dem Timer ellipsisieren.
                hudTextPaint.textSize = size
                lines = listOf(
                    TextUtils.ellipsize(
                        status.text, hudTextPaint, availTop, TextUtils.TruncateAt.END
                    ).toString()
                )
            }
            hudTextPaint.textSize = size
            val textW = lines.maxOf { hudTextPaint.measureText(it) }
            // Pille: bei zwei Zeilen entsprechend höher, vertikal zentriert und
            // auf die TopBar-Höhe begrenzt; ragt weder in den Zurück-Pfeil noch
            // ins Menü (Zeile 1 bleibt außerdem links vom Timer).
            val pillH = minOf(pillHeight(lines.size, size), rect.height())
            val pillR = pillH / 2f
            val pill = RectF(
                pillLeft, centerY - pillH / 2f,
                textX + textW + padH, centerY + pillH / 2f
            )
            // Halbtransparente Pille (Skizze: Weiß mit Alpha 0.18 ≈ 46/255)
            paint.style = Paint.Style.FILL
            paint.color = withAlpha(fg, 46)
            canvas.drawRoundRect(pill, pillR, pillR, paint)
            // Farbiger Punkt: eigene Farbe im eigenen Zug, Bernstein im Gegnerzug
            // (vertikal zentriert in der Pille, also auch bei zwei Zeilen mittig)
            val dotCx = pill.left + padH + dotR
            paint.color = if (status.ownTurn) fg
            else context.getColor(R.color.hud_turn_dot_opponent)
            canvas.drawCircle(dotCx, centerY, dotR, paint)
            // Text (semibold; Stopp-Pflichtzug-Hinweis rot, Issue #27) –
            // zeilenweise, der Textblock ist vertikal in der Pille zentriert.
            hudTextPaint.color = if (status.alert) Color.rgb(165, 32, 40) else fg
            val lh = lineHeight(size)
            val blockH = lines.size * lh + (lines.size - 1) * lineGap
            val blockTop = centerY - blockH / 2f
            lines.forEachIndexed { i, line ->
                val lineCenterY = blockTop + i * (lh + lineGap) + lh / 2f
                val baseline = lineCenterY - (hudTextPaint.descent() + hudTextPaint.ascent()) / 2f
                canvas.drawText(line, textX, baseline, hudTextPaint)
            }
            hudTextPaint.isFakeBoldText = false
            // TalkBack-Knoten (Issue #76): der Knoten meldet den VOLLSTÄNDIGEN
            // status.text, nicht die umgebrochenen (oder ellipsisierten) Zeilen.
            statusPillRect.set(pill)
            statusPillText = status.text
        } else {
            statusPillRect.setEmpty()
            statusPillText = ""
        }

        // TalkBack-Knoten bei Zustands-/Geometrie-Änderung invalidieren (Issue #70)
        invalidateA11yNodesIfChanged()
    }

    // ========== Aktionsleiste (unten) ==========

    /**
     * Untere Interaktionszeile (Issue #29b): transparenter Hintergrund mit
     * leichter Schattierung – dezenter transluzenter Schwarz-Verlauf, der
     * helle Hintergrund scheint durch (analog HUD oben ohne Balken).
     */
    protected fun drawActionsShading(canvas: Canvas, rect: RectF) {
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            Color.argb(0, 0, 0, 0), Color.argb(60, 0, 0, 0), Shader.TileMode.CLAMP
        )
        canvas.drawRect(rect, paint)
        paint.shader = null
    }

    /**
     * Zentrale Layout-Berechnung der unteren Aktionsleiste (Issue #80): setzt
     * [knockRect] und [undoRect], damit alle Zeichen-Pfade ([drawKnockPill]
     * und GameViewRenderer.drawKnockButton) dieselbe Geometrie verwenden.
     * Im Spiel gegen die KI (vsAi, nicht aiVsAi) bekommt Klopfen den linken
     * ca. 2/3-Bereich und Undo den rechten ca. 1/3-Bereich (6u Außenrand,
     * 4u Zwischenabstand, gleiche Höhe); in allen anderen Modi nimmt Klopfen
     * wieder die volle Breite ein und [undoRect] ist leer.
     */
    internal fun layoutActionButtons(rect: RectF, u: Float) {
        val pillH = rect.height() * 0.6f
        val top = rect.top + (rect.height() - pillH) / 2f
        val bottom = rect.top + (rect.height() + pillH) / 2f
        val margin = 6f * u
        val g = game
        if (g != null && g.vsAi && !g.aiVsAi) {
            val gap = 4f * u
            val knockW = (rect.width() - 2f * margin - gap) * 2f / 3f
            knockRect.set(rect.left + margin, top, rect.left + margin + knockW, bottom)
            undoRect.set(knockRect.right + gap, top, rect.right - margin, bottom)
        } else {
            knockRect.set(rect.left + margin, top, rect.right - margin, bottom)
            undoRect.setEmpty()
        }
        // TalkBack-Knoten bei Zustands-/Geometrie-Änderung invalidieren (Issue #70/#80)
        invalidateA11yNodesIfChanged()
    }

    /**
     * Undo-Pille der unteren Interaktionszeile (Issue #80): neutraler Stil –
     * aktiviert helle Füllung (Weiß Alpha 235 wie die EndScreen-Buttons) mit
     * dunklem Text (Tischgrün 24,92,60) und weißer Kontur; deaktiviert nur
     * Umriss (Weiß Alpha 28, 1.5u) plus schwache Füllung (Alpha 20) und Text
     * Weiß 55 % – analog zum deaktivierten Klopfen-Stil. Zeichnet nichts,
     * solange [undoRect] leer ist (alle Modi außer „gegen KI“). Gemeinsam
     * genutzt von [drawKnockPill] und GameViewRenderer.drawKnockButton,
     * damit beide Layouts identisch bleiben.
     */
    internal fun drawUndoPill(canvas: Canvas, u: Float, enabled: Boolean) {
        if (undoRect.isEmpty) return
        val undoR = 8f * u
        paint.style = Paint.Style.FILL
        paint.color = if (enabled) Color.argb(235, 245, 245, 245)
        else Color.argb(20, 255, 255, 255)
        canvas.drawRoundRect(undoRect, undoR, undoR, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = if (enabled) Color.argb(200, 255, 255, 255)
        else Color.argb(28, 255, 255, 255)
        canvas.drawRoundRect(undoRect, undoR, undoR, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 13f * u
        paint.color = if (enabled) Color.rgb(24, 92, 60)
        else Color.argb(140, 255, 255, 255)
        canvas.drawText(
            context.getString(R.string.undo_button_label), undoRect.centerX(),
            undoRect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
        )
    }

    /**
     * Klopfen-Pille („Stopp!“-Ruf) der unteren Interaktionszeile (Issue #29b):
     * Geometrie über [layoutActionButtons] (Issue #80: gegen die KI ca. 2/3
     * Breite neben der Undo-Pille, sonst volle Breite mit 6u Rand), flacher
     * Pill-Stil der Extra-Vorlage – in allen
     * Layouts identisch (gleiche Höhe: 60 % der Zeilenhöhe, gleiche Form,
     * gleicher Text). Immer sichtbar. Füllung knock_terracotta (Spielfeld-
     * Redesign Punkt 6): aktiviert satt gefüllt mit Text Weiß 100 %,
     * deaktiviert nur Umriss (Weiß Alpha 28, 1.5u) plus schwache Füllung
     * (Alpha 20) und Text Weiß 55 % – identisch zur Pille des klassischen
     * GameViewRenderer.drawKnockButton.
     */
    protected fun drawKnockPill(canvas: Canvas, rect: RectF, u: Float, enabled: Boolean) {
        // Zentrale Layout-Berechnung für Klopfen/Undo (Issue #80)
        layoutActionButtons(rect, u)
        val knockR = 8f * u
        val knockColor = context.getColor(R.color.knock_terracotta)
        paint.style = Paint.Style.FILL
        paint.color = if (enabled) knockColor else withAlpha(knockColor, 20)
        canvas.drawRoundRect(knockRect, knockR, knockR, paint)
        if (!enabled) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f * u
            paint.color = Color.argb(28, 255, 255, 255)
            canvas.drawRoundRect(knockRect, knockR, knockR, paint)
        }
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 13f * u
        paint.color = if (enabled) Color.WHITE else Color.argb(140, 255, 255, 255)
        canvas.drawText(
            context.getString(R.string.klopfen_button_label), knockRect.centerX(),
            knockRect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
        )
        // Undo-Pille rechts neben Klopfen (Issue #80: nur gegen die KI sichtbar)
        drawUndoPill(canvas, u, undoAvailable())
    }

    // ========== Zonen-/Block-Rahmen ==========

    /**
     * Zonen-/Block-Rahmen wie im Mockup: Füllung 7 % der Zonenfarbe, Strich
     * 1.5u (inaktiv) bzw. 2.5u (aktiv, 90 % Deckkraft), Eckenradius 8u.
     */
    protected fun drawZoneFrame(canvas: Canvas, rect: RectF, color: Int, active: Boolean, u: Float) {
        val r = ZONE_RADIUS * u
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(color, 18) // 7 %
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (active) 2.5f else 1.5f) * u
        paint.color = withAlpha(color, if (active) 230 else 204) // 90 % / 80 %
        canvas.drawRoundRect(rect, r, r, paint)
    }

    // ========== Stapel & Karten ==========

    /** Talon: 2 versetzte Rückseiten (Offset 4u/4v) + Zähler-Badge mittig
     *  darunter (bzw. darüber, wenn der Stapel am unteren Zonenrand steht).
     *  Während des Drags werden die obersten dragCount Karten als Geist gezeichnet. */
    protected fun drawTalon(
        canvas: Canvas, pile: Pile, rect: RectF, zoneColor: Int, u: Float, v: Float,
        badgeAbove: Boolean = false, upsideDown: Boolean = false
    ) {
        val visible = if (pile === dragFrom) pile.cards.dropLast(minOf(dragCount, pile.cards.size)) else pile.cards
        if (visible.isEmpty()) {
            drawDashedPlaceholder(canvas, rect, zoneColor, u)
            return
        }
        drawCardBack(
            canvas,
            RectF(rect.left + 4f * u, rect.top + 4f * v, rect.right + 4f * u, rect.bottom + 4f * v),
            highlighted = false, u, upsideDown, owner = pile.owner
        )
        // Aufgedeckte oberste Karte sichtbar zeigen (Issue #1), sonst Rückseite
        val topCard = visible.lastOrNull()
        if (topCard != null && topCard.faceUp) {
            drawZoneCard(canvas, topCard, rect, highlighted = true, u, upsideDown)
        } else {
            drawCardBack(canvas, rect, highlighted = true, u, upsideDown, owner = pile.owner)
        }
        drawCountBadge(canvas, pile.cards.size, rect, zoneColor, u, v, badgeAbove)
    }

    /** Ablagestapel: oberste Karte vorn (hervorgehoben), darunter versetzte Karte; leer gestrichelt. */
    protected fun drawWaste(
        canvas: Canvas, pile: Pile, rect: RectF, zoneColor: Int, u: Float, v: Float,
        upsideDown: Boolean = false
    ) {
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
    protected fun drawReserve(
        canvas: Canvas, pile: Pile, rect: RectF, u: Float, v: Float,
        badgeAbove: Boolean = false, upsideDown: Boolean = false
    ) {
        val accentOrange = context.getColor(R.color.accent_orange)
        val visible = if (pile === dragFrom) pile.cards.dropLast(minOf(dragCount, pile.cards.size)) else pile.cards
        if (visible.isEmpty()) {
            drawDashedPlaceholder(canvas, rect, accentOrange, u)
            return
        }
        drawCardBack(
            canvas,
            RectF(rect.left + 4f * u, rect.top + 4f * v, rect.right + 4f * u, rect.bottom + 4f * v),
            highlighted = false, u, upsideDown, owner = pile.owner
        )
        drawZoneCard(canvas, visible.last(), rect, highlighted = true, u, upsideDown)
        drawCountBadge(canvas, pile.cards.size, rect, accentOrange, u, v, badgeAbove)
    }

    /**
     * Zähler-Badge (Kreis mit Anzahl) mittig unter dem Stapel – oder darüber,
     * wenn der Stapel am unteren Zonenrand steht ([badgeAbove]). Das Extra-
     * Layout überschreibt den Badge für seine knapp umrahmten Blöcke.
     */
    protected open fun drawCountBadge(
        canvas: Canvas, count: Int, talonRect: RectF, zoneColor: Int, u: Float, v: Float,
        badgeAbove: Boolean = false
    ) {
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

    /** Zeichnet eine einzelne Karte. [upsideDown] dreht sie um 180° um ihren
     *  Mittelpunkt (Computer-Zone oben: Karten stehen kopfüber); [textRight]
     *  spiegelte Textausrichtung (Extra-Senkrecht-Layout). */
    protected fun drawZoneCard(
        canvas: Canvas, card: Card, rect: RectF, highlighted: Boolean, u: Float,
        upsideDown: Boolean = false, textRight: Boolean = false
    ) {
        paint.alpha = if (highlighted) 255 else 160
        if (card.faceUp) drawCardFace(canvas, card, rect, highlighted, u, upsideDown, textRight)
        else drawCardBack(canvas, rect, highlighted, u, upsideDown, card.owner)
        paint.alpha = 255
    }

    /** Kartenrückseite (verdeckt): dunkle Füllung. [highlighted] = goldener Rand.
     *  [upsideDown] dreht die Karte um 180° um ihren Mittelpunkt.
     *  MODERN-Stil (Styling-Paket Punkt 8): Schatten und Rand #E0D8CB. */
    protected fun drawCardBack(
        canvas: Canvas, rect: RectF, highlighted: Boolean, u: Float,
        upsideDown: Boolean = false, owner: Int = -1
    ) {
        val r = CARD_RADIUS * u
        if (upsideDown) {
            canvas.save()
            canvas.rotate(180f, rect.centerX(), rect.centerY())
        }
        if (cardStyle == CardStyle.CLASSIC && owner >= 0) {
            val bmp = cardArt.bitmap(cardArt.backResourceKey(owner), rect.width(), rect.height())
            // Klassik-PNGs immer voll deckend zeichnen (Issue #18): kein Alpha
            // aus vorherigen Zeichenoperationen (z. B. Karten-Fading) auf die Bitmap übertragen
            paint.alpha = 255
            canvas.drawBitmap(bmp, null, rect, paint)
            if (upsideDown) canvas.restore()
            return
        }
        drawCardShadow(canvas, rect, u)
        paint.style = Paint.Style.FILL
        paint.color = context.getColor(R.color.card_background_black)
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (highlighted) 2.5f else 1.5f) * u
        paint.color = if (highlighted) GOLD else context.getColor(R.color.card_border)
        canvas.drawRoundRect(rect, r, r, paint)
        if (upsideDown) canvas.restore()
    }

    /** Karten Vorderseite: weiß mit Rang und Farbe. [highlighted] = goldener Rand.
     *  [upsideDown] dreht die Karte um 180° (Rang/Symbol stehen dann unten rechts),
     *  [textRight] spiegelte Textausrichtung. MODERN-Stil (Styling-Paket Punkt 8):
     *  Schatten, Rand #E0D8CB, Text mit Fake-Bold. */
    protected fun drawCardFace(
        canvas: Canvas, card: Card, rect: RectF, highlighted: Boolean, u: Float,
        upsideDown: Boolean = false, textRight: Boolean = false
    ) {
        val r = CARD_RADIUS * u
        if (upsideDown) {
            canvas.save()
            canvas.rotate(180f, rect.centerX(), rect.centerY())
        }
        if (cardStyle == CardStyle.CLASSIC) {
            val bmp = cardArt.bitmap(card, rect.width(), rect.height())
            // Klassik-PNGs immer voll deckend zeichnen (Issue #18): kein Alpha
            // aus vorherigen Zeichenoperationen (z. B. Karten-Fading) auf die Bitmap übertragen
            paint.alpha = 255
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
        drawCardShadow(canvas, rect, u)
        paint.style = Paint.Style.FILL
        paint.color = context.getColor(R.color.card_face_up)
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (highlighted) 2.5f else 1.5f) * u
        paint.color = if (highlighted) GOLD else context.getColor(R.color.card_border)
        canvas.drawRoundRect(rect, r, r, paint)

        val textColor = context.getColor(
            if (card.suit.isRed) R.color.card_text_red else R.color.card_text_black
        )
        val w = rect.width()
        paint.style = Paint.Style.FILL
        paint.color = textColor
        val padX = w * 0.08f
        val textX = if (textRight) rect.right - padX else rect.left + padX
        paint.textAlign = if (textRight) Paint.Align.RIGHT else Paint.Align.LEFT
        paint.textSize = w * 0.38f
        // Fake-Bold (Styling-Paket Punkt 8), statt zusätzlichem Typeface-Gewicht
        paint.isFakeBoldText = true
        val baselineRank = rect.top + w * 0.38f - paint.descent()
        canvas.drawText(card.rankText, textX, baselineRank, paint)
        paint.textSize = w * 0.40f
        val baselineSuit = rect.top + w * 0.38f + w * 0.42f
        canvas.drawText(card.suit.symbol, textX, baselineSuit, paint)
        paint.isFakeBoldText = false
        if (upsideDown) canvas.restore()
    }

    /** Weicher, versetzter Schatten hinter einer Karte (Alpha 70, Styling-Paket
     *  Punkt 8) – gemeinsame Implementierung in [CardArt] für beide Render-Pfade. */
    protected fun drawCardShadow(canvas: Canvas, rect: RectF, u: Float) {
        cardArt.drawCardShadow(canvas, paint, rect, u)
    }

    /** Leerer Stapel/Slot als gestrichelter Platzhalter in Zonenfarbe (70 %). */
    protected fun drawDashedPlaceholder(canvas: Canvas, rect: RectF, color: Int, u: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * u
        paint.color = withAlpha(color, 179) // 70 %
        paint.pathEffect = DashPathEffect(floatArrayOf(4f * u, 3f * u), 0f)
        canvas.drawRoundRect(rect, CARD_RADIUS * u, CARD_RADIUS * u, paint)
        paint.pathEffect = null
    }

    // ========== Drag-Geist & End-Screen ==========

    /** Gezogene Karte(n) als Geist oben aufzeichnen (Fächer mit [FAN_STEP]);
     *  [upsideDownOf] meldet die Ausrichtung des Ursprungsstapels. */
    protected fun drawDraggedCards(
        canvas: Canvas, u: Float, v: Float,
        upsideDownOf: (Pile) -> Boolean = { false }
    ) {
        val from = dragFrom ?: return
        if (from.cards.isEmpty()) return
        val start = (from.cards.size - dragCount).coerceAtLeast(0)
        for (k in 0 until dragCount) {
            val idx = start + k
            if (idx >= from.cards.size) break
            val r = RectF(
                dragPos.x, dragPos.y + k * FAN_STEP * v,
                dragPos.x + dragW, dragPos.y + k * FAN_STEP * v + dragH
            )
            // Schatten unter der gezogenen Karte (Styling-Paket Punkt 9) – der
            // MODERN-Stil zeichnet ihn selbst (CardArt.drawCardShadow), die
            // Klassik-PNGs brauchen ihn explizit.
            if (cardStyle == CardStyle.CLASSIC) drawCardShadow(canvas, r, u)
            drawZoneCard(canvas, from.cards[idx], r, highlighted = k == dragCount - 1, u, upsideDown = upsideDownOf(from))
        }
    }

    /**
     * End-Screen-Overlay (Issue #4): Ergebnis, Statistik und die Buttons
     * "Neues Spiel" / "Zum Menü" über dem Brett. Ein offenes Remis-Angebot
     * pausiert die Partie, zeigt aber noch keinen End-Screen.
     */
    protected fun drawEndScreenOverlay(canvas: Canvas) {
        val g = game ?: return
        if (!g.isGameOver() || g.drawOfferPending) return
        endScreen.draw(
            canvas,
            g.winner,
            g.winner?.let { playerNames[it] } ?: "",
            g.getMoveCount(),
            g.elapsedSeconds(),
            endScreenScores?.invoke()
        )
        // TalkBack-Knoten bei Zustands-/Geometrie-Änderung invalidieren (Issue #70)
        invalidateA11yNodesIfChanged()
    }
}
