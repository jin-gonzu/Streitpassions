package com.example.streitpatience

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextPaint
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper

/**
 * Gemeinsame Basis der Spielfeld-View ([GameView], klassisches Layout – die
 * früheren Zusatz-Layouts Zonen/Extra sind seit Issue #73 entfernt):
 * HUD-Leiste ([drawTopBar]), Aktionsleisten-Geometrie ([layoutActionButtons]),
 * Eingabe-Berechtigung, Stopp-Logik, die gemeinsamen Aktionspfade für Touch
 * und TalkBack sowie die Geometrie-Verträge ([baseRectOf], [tableauCardRect],
 * [hitCardIndex]) existieren hier nur noch einmal (Issue: Duplikate der
 * Custom Views). Karten-Zeichnung und Touch-/Drag-Handling des klassischen
 * Layouts liegen im [GameViewRenderer] bzw. [GameDragController].
 *
 * Das [game] ist hier ein val (null = kein Spiel gesetzt); das klassische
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

    /** Sichtbare Icon-/Anker-Mitte der HUD-Leiste ([RectF.centerY] des TopBar-
     *  Rechtecks aus [drawTopBar]); bleibt unversetzt, auch wenn die Touch-
     *  Flächen [backRect]/[menuRect] auf mind. 48 dp Höhe erweitert werden. */
    internal var topBarCenterY = 0f

    /** Berührungsfläche des Klopfen-Buttons der unteren Interaktionszeile. */
    internal val knockRect = RectF()

    /** Berührungsfläche des Undo-Buttons der unteren Interaktionszeile
     *  (Issue #80: nur im Spiel gegen die KI sichtbar, sonst leer). */
    internal val undoRect = RectF()

    /** Startzeitpunkt (elapsedRealtime) für die Spielzeit-Anzeige in der HUD-Leiste;
     *  0L, solange die Uhr pausiert ist (App im Hintergrund). */
    protected var timerStartMs = 0L

    /** Bereits akkumulierte Spielzeit in ms: pausierte Hintergrund-Phasen
     *  plus die aus früheren App-Sessions über den Checkpoint-Neustart hinweg
     *  persistierte Zeit. Zusammen mit dem laufenden Session-Anker
     *  [timerStartMs] ergibt das die angezeigte Spielzeit ([hudElapsedMs]). */
    protected var hudAccumulatedMs = 0L

    /** True, solange die HUD-Uhr pausiert ist (App im Hintergrund): Die Zeit
     *  läuft dann nicht weiter und [timerStartMs] ist 0. */
    private var hudTimerPaused = false

    /** startedAtMs der Partie, die zuletzt für den HUD-Timer maßgeblich war
     *  (Neustart der Uhr bei newGame, Issue #16; gemeinsame Logik für alle
     *  Layouts in [drawTopBar], ersetzt die früheren onHudTimer-Overrides). */
    private var lastHudGameStartMs = 0L

    // ========== Touch-State (von GameView.onTouchEvent genutzt) ==========

    /** Touch-Startposition: GameView.onTouchEvent setzt sie, [handleEndScreenTap]
     *  und die Undo-Guards prüfen gegen sie. */
    protected val touchStart = PointF()
    protected var downOnBack = false
    protected var downOnMenu = false
    protected var downOnUndo = false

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
     *  erneut on demand. Das klassische [GameView] implementiert dies für den
     *  Cache seines Renderers. */
    abstract fun clearCardArtCache()

    companion object {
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
         * Richtung Mindestgröße). Ein alleinstehendes „·“ als Trenner wird
         * beim Umbruch weggelassen, damit es nicht allein am Zeilenende oder
         * -anfang steht („Computer · Schwer“ → „Computer“ / „Schwer“).
         * Passt der komplette Text in [availTop],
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
            val words = text.split(' ').filter { it != "·" }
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
     * Index der in Reihe [pile] an Position (x, y) getroffenen Karte, sonst -1
     * (Hit-Test-Vertrag; das klassische [GameView] implementiert ihn über seine
     * eigenen Karten-Rechtecke).
     */
    protected abstract fun hitCardIndex(pile: Pile, x: Float, y: Float): Int

    // ========== HUD-Hooks ==========

    /**
     * Zugstatus der TopBar (TopBar-Design-Skizze des Users): Text der
     * Status-Pille, ob der lokale Spieler am Zug ist (Punkt-Farbe: eigene
     * Farbe im eigenen Zug, Bernstein #FFD166 im Gegnerzug) und ob es sich
     * um einen Warn-Hinweis handelt (Stopp-Pflichtzug, roter Text).
     * Default: Sicht von Spieler 0 (bzw. localPlayer im Online-Modus).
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

    // ========== 13er-Stapel-Inspektion (Issue #84) ==========

    /**
     * Issue #84: Feuert, wenn ein Tap die Inspektion eines 13er-Stapels
     * (Reserve) öffnen soll – für beide Spieler-Slots, rein lesend und auch
     * während des KI-Zugs. Die Anzeige liegt NICHT in der View: MainActivity
     * zeigt den CardWhite-Dialog ([ReserveInspectDialogController],
     * `dialog_reserve_inspect.xml`). Solange der modale Dialog offen ist,
     * erreicht kein Touch diese View – die früheren inspectReserve-Touch-
     * Guards entfallen damit ersatzlos. Inhaltliche Regeln (aufgedeckte
     * Karten mit Identität, oberste zuerst; verdeckte Karten nur als Anzahl,
     * verdeckte Gegner-Karten niemals mit Identität) siehe [ReserveInspection].
     */
    var onReserveInspectClick: ((Pile) -> Unit)? = null

    // ========== Gemeinsame Aktionspfade (Touch & TalkBack) ==========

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
        // Pausierte Uhr (App im Hintergrund) nicht versehentlich neu starten;
        // das übernimmt resumeHudTimer() in MainActivity.onResume.
        if (timerStartMs == 0L && !hudTimerPaused) timerStartMs = SystemClock.elapsedRealtime()
    }

    // ========== HUD-Spielzeit: Pause und Restore ==========

    /**
     * Pausiert die HUD-Uhr (App in den Hintergrund): Die bisher in dieser
     * Session abgelaufene Zeit wird in [hudAccumulatedMs] übernommen und der
     * Session-Anker [timerStartMs] gelöscht – die Uhr steht, bis
     * [resumeHudTimer] aufgerufen wird. Mehrfaches Aufrufen ist harmlos.
     */
    fun pauseHudTimer() {
        if (hudTimerPaused || timerStartMs == 0L) return
        hudAccumulatedMs += SystemClock.elapsedRealtime() - timerStartMs
        timerStartMs = 0L
        hudTimerPaused = true
    }

    /** Setzt die pausierte HUD-Uhr mit neuem Session-Anker fort. */
    fun resumeHudTimer() {
        if (!hudTimerPaused) return
        timerStartMs = SystemClock.elapsedRealtime()
        hudTimerPaused = false
    }

    /** Aktuell angezeigte Spielzeit in ms; im pausierten Zustand stabil. */
    fun hudElapsedMs(): Long =
        hudAccumulatedMs +
            (if (timerStartMs != 0L) SystemClock.elapsedRealtime() - timerStartMs else 0L)

    /**
     * Übernimmt eine über den App-Neustart hinweg persistierte Spielzeit nach
     * dem Restore eines Checkpoints: [elapsedMs] ist die bis zum letzten
     * onPause akkumulierte Zeit; [gameStartMs] (game.startedAtMs) verhindert,
     * dass [drawTopBar] die Uhr als "neue Partie" auf 0 zurücksetzt.
     */
    fun restoreHudTimer(elapsedMs: Long, gameStartMs: Long) {
        lastHudGameStartMs = gameStartMs
        hudAccumulatedMs = elapsedMs.coerceAtLeast(0L)
        hudTimerPaused = false
        if (timerStartMs == 0L) timerStartMs = SystemClock.elapsedRealtime()
    }

    override fun performClick(): Boolean {
        // Accessibility-Klick (z. B. TalkBack-Fokus-Aktivierung): bewusst ohne
        // Seiteneffekt (Issue #13). Alle Aktionen laufen über den Touch-Pfad
        // in GameView.onTouchEvent() bzw. über die TalkBack-Knoten-Aktionen
        // (CanvasButtonA11yHelper).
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
     * Aufgerufen aus [drawTopBar] und [layoutActionButtons] – beide laufen
     * bei jedem Frame.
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
                        // (topBarCenterY statt menuRect.centerY(), da die Touch-
                        // Fläche zur 48-dp-Mindesthöhe nach unten erweitert ist)
                        performTopBarMenu(menuRect.centerX(), topBarCenterY)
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
     * TopBar-Inhalt (TopBar-Design-Skizze des Users, portiert von Compose auf
     * Canvas; KEIN Compose, AGENTS.md): links Zurück-Pfeil (mind. 48 dp
     * Touchfläche) – tippen meldet [onBackClick] (Sicherheits-Dialog in
     * MainActivity) –, danach die Zug-Status-Pille (halbtransparent in der
     * Icon-Farbe, Alpha 0.18, voll gerundet) mit farbigem Punkt (10 dp:
     * Icon-Farbe im eigenen Zug, #FFD166 im Gegnerzug) und Text (semibold),
     * Timer mittig in Monospace (Ziffern springen nicht; im Gegnerzug leicht
     * transparenter; skaliert mit der System-Schriftgröße, max. 1.3×) und
     * rechts das Überlauf-Menü (⋮) – tippen meldet [onMenuClick] mit der
     * Tipp-Position. Die Touch-Flächen von Zurück und Menü sind mind. 48 dp
     * breit und hoch und reichen dafür nötigenfalls unter die sichtbare
     * Leiste; Icon- und Popup-Anker-Mitte bleibt [topBarCenterY].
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
     * [fg] ist die Icon-/Textfarbe: Weiß im klassischen Layout (Renderer,
     * dunkler Tisch) – Geometrie und Touch-Rechtecke sind damit in allen
     * Render-Pfaden identisch.
     */
    internal fun drawTopBar(canvas: Canvas, rect: RectF, u: Float, fg: Int) {
        val density = resources.displayMetrics.density
        val centerY = rect.centerY()
        val g = game

        // Touchflächen: Zurück links, Überlauf-Menü (⋮) rechts – je mind.
        // 48 dp breit UND hoch; dafür darf die Fläche unter die sichtbare
        // Leiste reichen. Icons und Popup-Anker bleiben an topBarCenterY.
        val touchW = maxOf(48f * density, 36f * u)
        val touchH = maxOf(48f * density, rect.height())
        topBarCenterY = rect.centerY()
        backRect.set(0f, 0f, touchW, touchH)
        menuRect.set(rect.right - touchW, 0f, rect.right, touchH)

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
            hudAccumulatedMs = 0L
            hudTimerPaused = false
        }
        val elapsedSec = (hudElapsedMs() / 1000L).coerceAtLeast(0L)
        val timerText = context.getString(R.string.zone_timer_format, elapsedSec / 60, elapsedSec % 60)
        paint.textAlign = Paint.Align.CENTER
        // Timer-Schrift folgt der System-Schriftgröße (font_scale), moderat
        // geclampt: 1.0 behält 14u exakt bei, große Schrift wächst max. 1.3×.
        // Muster wie beim Status-Text: scaledDensity ist ab compileSdk 37
        // deprecated, der direkte Zugriff bildet die tatsächliche System-
        // schriftgröße inkl. OEM-Anpassungen ab.
        @Suppress("DEPRECATION")
        val timerFontScale =
            (resources.displayMetrics.scaledDensity / density).coerceIn(1f, 1.3f)
        paint.textSize = 14f * u * timerFontScale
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
     * Zentrale Layout-Berechnung der unteren Aktionsleiste (Issue #80): setzt
     * [knockRect] und [undoRect], damit der Zeichen-Pfad
     * (GameViewRenderer.drawKnockButton) dieselbe Geometrie verwendet.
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
     * Weiß 55 % – analog zum deaktivierten Klopfen-Stil. Der Text skaliert wie
     * der Timer in der TopBar mit der System-Schriftgröße (Clamp [1.0, 1.3])
     * und wird bei Bedarf auf die verfügbare Breite der Pille angepasst
     * (Ellipsize als letztes Netz). Zeichnet nichts,
     * solange [undoRect] leer ist (alle Modi außer „gegen KI“). Genutzt von
     * GameViewRenderer.drawKnockButton.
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
        // Undo-Text folgt der System-Schriftgröße wie der Timer in der TopBar:
        // Faktor scaledDensity/density, moderat geclampt auf [1.0, 1.3] – bei
        // font_scale 1.0 bleibt exakt 13u erhalten.
        // scaledDensity ist ab compileSdk 37 deprecated; der direkte Zugriff
        // bildet die tatsächliche System-Schriftgröße inkl. OEM-Anpassungen ab
        // (Muster wie beim Timer in drawTopBar).
        val density = resources.displayMetrics.density
        @Suppress("DEPRECATION")
        val undoFontScale =
            (resources.displayMetrics.scaledDensity / density).coerceIn(1f, 1.3f)
        // Label auf die verfügbare Breite der Pille anpassen: kleiner
        // horizontaler Innenabstand; passt der skalierte Text nicht, wird
        // zunächst Richtung Basisgröße (13u, das font_scale 1.0-Aussehen)
        // verkleinert – Ellipsize bleibt das letzte Sicherheitsnetz.
        val padH = 6f * u
        val availW = (undoRect.width() - 2f * padH).coerceAtLeast(2f * u)
        val label = context.getString(R.string.undo_button_label)
        val baseSize = 13f * u
        var textSize = baseSize * undoFontScale
        paint.textSize = textSize
        while (textSize > baseSize && paint.measureText(label) > availW) {
            textSize = maxOf(textSize - 0.5f * u, baseSize)
            paint.textSize = textSize
        }
        paint.color = if (enabled) Color.rgb(24, 92, 60)
        else Color.argb(140, 255, 255, 255)
        if (paint.measureText(label) > availW) {
            // Letztes Sicherheitsnetz (sollte praktisch nie greifen):
            // ellipsisieren – TextUtils.ellipsize verlangt ein TextPaint,
            // deshalb das getrennte Exemplar der TopBar (der Zustand des
            // gemeinsamen paint bleibt unberührt).
            hudTextPaint.isFakeBoldText = false
            hudTextPaint.textSize = textSize
            canvas.drawText(
                TextUtils.ellipsize(
                    label, hudTextPaint, availW, TextUtils.TruncateAt.END
                ).toString(),
                undoRect.centerX(),
                undoRect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
            )
        } else {
            canvas.drawText(
                label, undoRect.centerX(),
                undoRect.centerY() - (paint.descent() + paint.ascent()) / 2f, paint
            )
        }
    }
}
