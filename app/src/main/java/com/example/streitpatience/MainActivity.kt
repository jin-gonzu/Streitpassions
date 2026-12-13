package com.example.streitpatience

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.example.streitpatience.multiplayer.MultiplayerManager
import com.example.streitpatience.update.ReleaseInfo
import com.example.streitpatience.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : Activity() {
    private lateinit var updateManager: UpdateManager
    private lateinit var gameView: GameView
    private lateinit var zonesGameView: ZonesGameView
    private lateinit var extraGameView: ExtraGameView
    private lateinit var extraVerticalGameView: ExtraVerticalGameView
    private var currentDialog: AlertDialog? = null
    private var downloadDialog: AlertDialog? = null
    private var downloadProgressBar: ProgressBar? = null
    private var downloadDismissed = false

    // Bluetooth-Multiplayer
    private lateinit var multiplayerManager: MultiplayerManager
    private var mpDialog: AlertDialog? = null
    private var pendingBtAction = BT_ACTION_NONE

    // Eigener CoroutineScope für die Activity
    private val activityScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    // Startmenü & Punktestand
    private val scoreStore = ScoreStore()
    private lateinit var startMenu: LinearLayout
    private lateinit var menuButton: Button
    private lateinit var nameRedInput: EditText
    private lateinit var nameBlackInput: EditText
    private lateinit var scoreSummary: TextView
    private lateinit var highscoresView: TextView
    private lateinit var vsAiToggle: CheckBox
    private var lastBlackName = ScoreStore.DEFAULT_BLACK
    private var playerRed = ScoreStore.DEFAULT_RED
    private var playerBlack = ScoreStore.DEFAULT_BLACK

    // Issue #8: Explizites Flag für eine laufende Partie, statt sie aus der
    // Menü-Sichtbarkeit oder einem evtl. vorhandenen alten Spielstand abzuleiten
    private var gameStarted = false

    // Layout-Auswahl (klassisch / Zonen); das Zonen-Layout selbst folgt später
    private var layoutMode: LayoutMode = LayoutMode.CLASSIC

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // UpdateManager mit activityScope initialisieren
        updateManager = UpdateManager(this, activityScope)

        // Bluetooth-Multiplayer aufbauen
        multiplayerManager = MultiplayerManager(this)
        gameView = GameView(this)
        zonesGameView = ZonesGameView(this)
        extraGameView = ExtraGameView(this)
        extraVerticalGameView = ExtraVerticalGameView(this)
        // Beide alternative Layouts zeigen dasselbe Spiel-Objekt wie das klassische Layout
        zonesGameView.game = gameView.game
        extraGameView.game = gameView.game
        extraVerticalGameView.game = gameView.game
        // HUD-Icons des Zonen-Layouts: Zahnrad oeffnet direkt die Einstellungen,
        // Zurueck-Pfeil geht zum Startmenue
        zonesGameView.onSettingsClick = { startActivity(Intent(this, SettingsActivity::class.java)) }
        zonesGameView.onBackClick = { showStartMenu() }
        // Rückgängig-FAB der Aktionsleiste: an die bestehende Undo-Funktion (Game.undo) binden
        zonesGameView.onUndoClick = {
            val g = gameView.game
            if (g.canUndo() && g.undo()) {
                gameView.invalidate()
                zonesGameView.invalidate()
                // Multiplayer-Gast über den zurückgenommenen Zug informieren (wie GameView.performUndo)
                gameView.onLocalAction?.invoke()
            }
        }
        // Touch-Callbacks des Zonen-Layouts: lokaler Zug, Partieende, Neustart, KI-Kick
        zonesGameView.onLocalAction = { gameView.onLocalAction?.invoke() }
        zonesGameView.onGameEnd = { winner -> gameView.onGameEnd?.invoke(winner) }
        zonesGameView.onRestartRequest = { gameView.onRestartRequest?.invoke() }
        zonesGameView.onAfterAction = {
            zonesGameView.invalidate()
            if (startMenu.visibility != View.VISIBLE) gameView.kickAi()
        }
        wireMultiplayerCallbacks()
        gameView.onGameEnd = { winner -> recordResult(winner) }
        // End-Screen (Issue #4): Punktestand-Zeilen und Menü-Rückkehr in beiden Layouts
        gameView.endScreenScores = ::endScreenScoreSummary
        gameView.onEndToMenu = { showStartMenu() }
        zonesGameView.endScreenScores = ::endScreenScoreSummary
        zonesGameView.onEndToMenu = { showStartMenu() }
        // ExtraGameView-Callbacks: HUD + Aktionsleiste (gleiche Logik wie ZonesGameView)
        extraGameView.onSettingsClick = { startActivity(Intent(this, SettingsActivity::class.java)) }
        extraGameView.onBackClick = { showStartMenu() }
        extraGameView.onUndoClick = {
            val g = gameView.game
            if (g.canUndo() && g.undo()) {
                gameView.invalidate()
                zonesGameView.invalidate()
                extraGameView.invalidate()
                gameView.onLocalAction?.invoke()
            }
        }
        extraGameView.onLocalAction = { gameView.onLocalAction?.invoke() }
        extraGameView.onGameEnd = { winner -> gameView.onGameEnd?.invoke(winner) }
        extraGameView.onRestartRequest = { gameView.onRestartRequest?.invoke() }
        extraGameView.onAfterAction = {
            extraGameView.invalidate()
            if (startMenu.visibility != View.VISIBLE) gameView.kickAi()
        }
        extraGameView.endScreenScores = ::endScreenScoreSummary
        extraGameView.onEndToMenu = { showStartMenu() }
        // Klopfen-Button (Stopp) im Extra-Layout (Issue #23): gleiche Logik wie
        // ExtraVerticalGameView – ruft Stopp für den Nicht-Offender, sobald ein
        // übersehener Pflichtzug vorliegt (auch mitten im Zug des Säumigen)
        extraGameView.onKnockClick = {
            val g = gameView.game
            val offender = g.stoppClaimableFor
            if (offender != null) {
                val caller = extraGameView.localPlayer?.takeIf { it != offender } ?: (1 - offender)
                if (g.claimStopp(caller)) {
                    g.lastStopp?.let { showStoppDialog(it) }
                    gameView.invalidate()
                    zonesGameView.invalidate()
                    extraGameView.invalidate()
                    extraVerticalGameView.invalidate()
                    gameView.onLocalAction?.invoke()
                }
            }
        }
        // ExtraVerticalGameView-Callbacks: gleiche Logik wie ExtraGameView (ohne Rückgängig-Button)
        extraVerticalGameView.onSettingsClick = { startActivity(Intent(this, SettingsActivity::class.java)) }
        extraVerticalGameView.onBackClick = { showStartMenu() }
        extraVerticalGameView.onLocalAction = { gameView.onLocalAction?.invoke() }
        extraVerticalGameView.onGameEnd = { winner -> gameView.onGameEnd?.invoke(winner) }
        extraVerticalGameView.onRestartRequest = { gameView.onRestartRequest?.invoke() }
        extraVerticalGameView.onAfterAction = {
            extraVerticalGameView.invalidate()
            if (startMenu.visibility != View.VISIBLE) gameView.kickAi()
        }
        extraVerticalGameView.endScreenScores = ::endScreenScoreSummary
        extraVerticalGameView.onEndToMenu = { showStartMenu() }
        // Klopfen-Button (Stopp): ruft Stopp für den Nicht-Offender, sobald ein
        // übersehener Pflichtzug vorliegt (auch mitten im Zug des Säumigen)
        extraVerticalGameView.onKnockClick = {
            val g = gameView.game
            val offender = g.stoppClaimableFor
            if (offender != null) {
                val caller = extraVerticalGameView.localPlayer?.takeIf { it != offender } ?: (1 - offender)
                if (g.claimStopp(caller)) {
                    g.lastStopp?.let { showStoppDialog(it) }
                    gameView.invalidate()
                    zonesGameView.invalidate()
                    extraGameView.invalidate()
                    extraVerticalGameView.invalidate()
                    gameView.onLocalAction?.invoke()
                }
            }
        }

        // Gespeicherte Punkte, letzte Spielernamen und Layout-Auswahl laden
        loadScores()
        loadPlayerNames()
        layoutMode = LayoutSettings(this).load()
        applyCardStyles()

        // MenuButton und Startmenü vorab initialisieren, da loadSavedGame() diese (via updateMenuButtonVisibility, vsAiToggle etc.) benötigt
        menuButton = Button(this).apply {
            text = getString(R.string.menu_button)
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(140, 0, 0, 0))
            setOnClickListener { showStartMenu() }
        }

        val startMenuView = buildStartMenu()

        // Gespeicherten Spielstand wiederherstellen (falls eine Partie läuft)
        val gameRestored = loadSavedGame()

        val root = FrameLayout(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(Color.rgb(24, 92, 60))
            addView(
                gameView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                zonesGameView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                extraGameView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                extraVerticalGameView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                menuButton,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply { setMargins(0, 16, 16, 0) }
            )
            addView(
                startMenuView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        setContentView(root)

        // Layout-Umschaltung: klassisch (GameView), Zonen (ZonesGameView) oder Extra (ExtraGameView)
        applyLayoutMode()

        // Menü-Button direkt unter den Einstellungs-Button oben rechts platzieren,
        // damit sich die beiden Buttons nicht überschneiden
        root.viewTreeObserver.addOnGlobalLayoutListener {
            val lp = menuButton.layoutParams as? FrameLayout.LayoutParams
                ?: return@addOnGlobalLayoutListener
            val top = (gameView.settingsButtonBottom() + 8 * resources.displayMetrics.density).toInt()
            if (lp.topMargin != top) {
                lp.topMargin = top
                menuButton.layoutParams = lp
            }
        }

        // Startmenü zeigen; Partie beginnt erst nach "Spiel starten"
        // (ein wiederhergestellter Spielstand überspringt das Menü)
        if (!gameRestored) showStartMenu()

        // Update-Prüfung beim App-Start
        updateManager.checkForUpdate()

        // StateFlow beobachten
        activityScope.launch {
            updateManager.state.collectLatest { state ->
                handleUpdateState(state)
            }
        }

        // Bluetooth-Verbindungsstatus beobachten
        activityScope.launch {
            multiplayerManager.state.collectLatest { state ->
                handleMultiplayerState(state)
            }
        }
    }

    /**
     * Lädt den gespeicherten Kartenstil pro Layout in die Views.
     * Issue #28: Release-Builds erzwingen MODERN – ein gespeicherter
     * CLASSIC-Wert (z. B. aus einer älteren Installation) greift dort nicht.
     */
    private fun applyCardStyles() {
        val ls = LayoutSettings(this)
        fun styleFor(mode: LayoutMode): CardStyle =
            if (BuildConfig.DEBUG) ls.loadCardStyle(mode) else CardStyle.MODERN
        gameView.cardStyle = styleFor(LayoutMode.CLASSIC)
        zonesGameView.cardStyle = styleFor(LayoutMode.ZONES)
        extraGameView.cardStyle = styleFor(LayoutMode.EXTRA)
        extraVerticalGameView.cardStyle = styleFor(LayoutMode.EXTRA_VERTICAL)
    }

    /** Blendet abhängig vom LayoutMode GameView (klassisch), ZonesGameView (Zonen), ExtraGameView (Extra) oder ExtraVerticalGameView (Extra - Senkrecht) ein. */
    private fun applyLayoutMode() {
        val zones = layoutMode == LayoutMode.ZONES
        val extra = layoutMode == LayoutMode.EXTRA
        val extraVertical = layoutMode == LayoutMode.EXTRA_VERTICAL
        zonesGameView.visibility = if (zones) View.VISIBLE else View.GONE
        extraGameView.visibility = if (extra) View.VISIBLE else View.GONE
        extraVerticalGameView.visibility = if (extraVertical) View.VISIBLE else View.GONE
        gameView.visibility = if (zones || extra || extraVertical) View.GONE else View.VISIBLE
        updateMenuButtonVisibility()
    }

    /** Menü-Button nur im klassischen Layout zeigen (im Zonen-/Extra-/Extra-Senkrecht-Layout: Zurück-Pfeil in der HUD). */
    private fun updateMenuButtonVisibility() {
        menuButton.visibility =
            if (startMenu.visibility == View.VISIBLE ||
                layoutMode == LayoutMode.ZONES || layoutMode == LayoutMode.EXTRA ||
                layoutMode == LayoutMode.EXTRA_VERTICAL) View.GONE
            else View.VISIBLE
    }

    // ========== Startmenü ==========

    private fun buildStartMenu(): View {
        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()
        // Eigene Instanz pro View: geteilte LayoutParams überschreiben sich gegenseitig
        fun wrapLP() = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )

        // scoreSummary und highscoresView vorab initialisieren, da Text-/Checked-Listener
        // (z. B. durch setChecked beim vsAiToggle oder setText) sofort refreshMenuScores() triggern können.
        scoreSummary = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
        }
        highscoresView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
        }

        startMenu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(24, 92, 60))
            setPadding(pad, pad * 2, pad, pad * 2)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        startMenu.addView(TextView(this).apply {
            text = getString(R.string.menu_title)
            textSize = 36f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        }, wrapLP().apply { bottomMargin = pad * 2 })

        val nameWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = refreshMenuScores()
        }

        nameRedInput = EditText(this).apply {
            hint = getString(R.string.menu_player_red_hint)
            setText(playerRed)
            setSingleLine()
            addTextChangedListener(nameWatcher)
        }
        startMenu.addView(nameRedInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        nameBlackInput = EditText(this).apply {
            hint = getString(R.string.menu_player_black_hint)
            setText(playerBlack)
            setSingleLine()
            addTextChangedListener(nameWatcher)
        }
        startMenu.addView(nameBlackInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad })

        // Einzelspieler-Modus: Schwarz wird vom Computergegner gespielt
        vsAiToggle = CheckBox(this).apply {
            text = getString(R.string.menu_vs_ai)
            setTextColor(Color.WHITE)
            setOnCheckedChangeListener { _, checked ->
                if (checked) {
                    lastBlackName = nameBlackInput.text.toString()
                    nameBlackInput.setText(AI_OPPONENT_NAME)
                } else {
                    nameBlackInput.setText(lastBlackName)
                }
                nameBlackInput.isEnabled = !checked
                refreshMenuScores()
            }
            // Gespeicherte Einstellung anwenden (löst den Listener aus)
            isChecked = prefs().getBoolean(KEY_VS_AI, false)
        }
        startMenu.addView(vsAiToggle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad })

        startMenu.addView(scoreSummary, wrapLP().apply {
            topMargin = pad * 2
            bottomMargin = pad * 2
        })

        startMenu.addView(Button(this).apply {
            text = getString(R.string.menu_start_game)
            setOnClickListener { startGame() }
        }, wrapLP())

        // Bluetooth-Multiplayer: Host wartet, Gast verbindet sich.
        // Im Release ausgeblendet (nur Debug/testbar), Code bleibt erhalten.
        if (BuildConfig.DEBUG) {
            startMenu.addView(Button(this).apply {
                text = getString(R.string.mp_menu_host)
                setOnClickListener { startBluetoothHosting() }
            }, wrapLP().apply { topMargin = pad })

            startMenu.addView(Button(this).apply {
                text = getString(R.string.mp_menu_join)
                setOnClickListener { startBluetoothJoin() }
            }, wrapLP().apply { topMargin = pad / 2 })
        }

        startMenu.addView(TextView(this).apply {
            text = getString(R.string.menu_highscores)
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        }, wrapLP().apply { topMargin = pad * 3 })

        startMenu.addView(highscoresView, wrapLP().apply { topMargin = pad / 2 })

        return startMenu
    }

    private fun showStartMenu() {
        endMultiplayerSession()
        // Laufende KI anhalten, solange das Menü offen ist
        gameView.pauseAi()
        refreshMenuScores()
        startMenu.visibility = View.VISIBLE
        updateMenuButtonVisibility()
    }

    private fun startGame() {
        val vsAi = vsAiToggle.isChecked
        playerRed = ScoreStore.normalize(nameRedInput.text.toString(), ScoreStore.DEFAULT_RED)
        playerBlack = if (vsAi) AI_OPPONENT_NAME
            else ScoreStore.normalize(nameBlackInput.text.toString(), ScoreStore.DEFAULT_BLACK)
        nameRedInput.setText(playerRed)
        nameBlackInput.setText(playerBlack)
        savePlayerNames(vsAi)
        gameView.game.vsAi = vsAi
        gameView.setPlayerNames(playerRed, playerBlack)
        zonesGameView.setPlayerNames(playerRed, playerBlack)
        extraGameView.setPlayerNames(playerRed, playerBlack)
        extraVerticalGameView.setPlayerNames(playerRed, playerBlack)
        gameView.game.newGame()
        gameStarted = true
        startMenu.visibility = View.GONE
        updateMenuButtonVisibility()
        // KI starten, falls sie den ersten Zug hat
        gameView.kickAi()
    }

    /** Aktualisiert Punkte-Anzeige und Highscores anhand der aktuellen Eingaben. */
    private fun refreshMenuScores() {
        val red = ScoreStore.normalize(nameRedInput.text.toString(), ScoreStore.DEFAULT_RED)
        val black = ScoreStore.normalize(nameBlackInput.text.toString(), ScoreStore.DEFAULT_BLACK)
        val redStats = scoreStore.statsFor(red)
        val blackStats = scoreStore.statsFor(black)
        scoreSummary.text = listOf(red to redStats, black to blackStats).joinToString("\n") {
            getString(R.string.menu_score_format, it.first, it.second.wins, it.second.losses, it.second.draws)
        }
        val entries = scoreStore.leaderboard().take(5)
        highscoresView.text = if (entries.isEmpty()) {
            getString(R.string.menu_no_highscores)
        } else {
            entries.mapIndexed { index, stats ->
                getString(R.string.menu_highscore_format, index + 1, stats.name, stats.wins)
            }.joinToString("\n")
        }
    }

    // ========== Punktestand-Persistenz ==========

    /** Speichert das Ergebnis einer beendeten Partie dauerhaft. */
    private fun recordResult(winner: Int?) {
        gameStarted = false // Partie beendet: laufenden Spielstand nicht mehr sichern
        scoreStore.recordGame(playerRed, playerBlack, winner)
        saveScores()
    }

    /**
     * Punktestand beider Spieler als Zeilen für den End-Screen (Issue #4).
     * Ist die Partie auf dem Bildschirm gerade beendet (Ergebnis noch nicht
     * gespeichert), wird es vorbeugend mitgezählt. Null, wenn noch keine
     * Partie gespielt wurde.
     */
    private fun endScreenScoreSummary(): String? {
        val g = gameView.game
        val pending = g.isGameOver()
        val winner = g.winner
        fun statsFor(name: String, index: Int): ScoreStore.PlayerStats {
            val stats = scoreStore.statsFor(name)
            if (!pending) return stats
            return when {
                winner == index -> stats.copy(wins = stats.wins + 1)
                winner == null -> stats.copy(draws = stats.draws + 1)
                else -> stats.copy(losses = stats.losses + 1)
            }
        }
        val red = statsFor(playerRed, 0)
        val black = statsFor(playerBlack, 1)
        if (red.games == 0 && black.games == 0) return null
        return listOf(
            getString(R.string.menu_score_format, red.name, red.wins, red.losses, red.draws),
            getString(R.string.menu_score_format, black.name, black.wins, black.losses, black.draws)
        ).joinToString("\n")
    }

    private fun prefs() = getPreferences(Context.MODE_PRIVATE)

    private fun loadScores() {
        val json = prefs().getString(KEY_SCORES, null) ?: return
        try {
            scoreStore.parse(json)
        } catch (e: Exception) {
            // Defekte Daten: leerer Punktestand statt Absturz
        }
    }

    private fun saveScores() {
        prefs().edit().putString(KEY_SCORES, scoreStore.serialize()).apply()
    }

    private fun loadPlayerNames() {
        playerRed = prefs().getString(KEY_NAME_RED, null) ?: ScoreStore.DEFAULT_RED
        playerBlack = prefs().getString(KEY_NAME_BLACK, null) ?: ScoreStore.DEFAULT_BLACK
    }

    /** Zeigt nach einem "Stopp!"-Ruf den gemachten Fehler (abgelegter Zug + übersehener Pflichtzug). */
    private fun showStoppDialog(info: StoppInfo) {
        currentDialog?.dismiss()
        val offenderName = if (info.offender == 0) playerRed else playerBlack
        val callerName = if (info.caller == 0) playerRed else playerBlack
        fun cardText(c: Card?) = c?.let { "${it.suit.symbol}${it.rankText}" } ?: "?"
        val message = buildString {
            append("$callerName ruft „Stopp!“ gegen $offenderName.\n\n")
            append("Gemachter Fehler: $offenderName hat ${cardText(info.playedCard)} von ${pileName(info.playedFrom)} auf ${pileName(info.playedTo)} gelegt – der Zug wurde rückgängig gemacht.\n\n")
            append("Übersehener Pflichtzug: ${cardText(info.missedCard)} von ${pileName(info.missedFrom)} hätte auf den Ass-Stapel gelegt werden müssen.")
        }
        currentDialog = AlertDialog.Builder(this)
            .setTitle("Stopp!")
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun pileName(p: Pile?): String = when (p?.type) {
        PileType.TABLEAU -> "dem Tableau"
        PileType.RESERVE -> "dem Dreizehner-Stapel"
        PileType.HAND -> "der Hand"
        PileType.WASTE -> "der Ablage"
        PileType.FOUNDATION -> "dem Ass-Stapel"
        null -> "?"
    }

    private fun savePlayerNames(vsAi: Boolean = vsAiToggle.isChecked) {
        prefs().edit()
            .putString(KEY_NAME_RED, playerRed)
            .putString(KEY_NAME_BLACK, playerBlack)
            .putBoolean(KEY_VS_AI, vsAi)
            .apply()
    }

    // ========== Spielstand-Persistenz ==========

    /**
     * Stellt einen gespeicherten Spielstand aus den SharedPreferences wieder her.
     * @return true, wenn ein laufender Spielstand geladen wurde (Menü wird übersprungen)
     */
    private fun loadSavedGame(): Boolean {
        val json = prefs().getString(KEY_SAVED_GAME, null) ?: return false
        val g = gameView.game
        try {
            g.deserialize(json)
        } catch (e: Exception) {
            // Defekte Daten: verwerfen, Menü mit neuem Spiel starten
            prefs().edit().remove(KEY_SAVED_GAME).apply()
            return false
        }
        if (g.winner != null || g.isDraw) {
            // Beendete Partie wird nicht wiederhergestellt
            prefs().edit().remove(KEY_SAVED_GAME).apply()
            return false
        }
        // Laufende Partie direkt wieder aufnehmen (ohne Startmenü)
        startMenu.visibility = View.GONE
        updateMenuButtonVisibility()
        if (vsAiToggle.isChecked != g.vsAi) vsAiToggle.isChecked = g.vsAi
        gameView.setPlayerNames(playerRed, playerBlack)
        zonesGameView.setPlayerNames(playerRed, playerBlack)
        extraGameView.setPlayerNames(playerRed, playerBlack)
        extraVerticalGameView.setPlayerNames(playerRed, playerBlack)
        gameView.invalidate()
        zonesGameView.invalidate()
        extraGameView.invalidate()
        extraVerticalGameView.invalidate()
        gameStarted = true
        // Nach Prozess-Tod muss die KI wieder anziehen, wenn sie am Zug ist
        // (kickAi wird sonst nur bei Konfigurationswechseln/Rotation aufgerufen)
        if (g.vsAi) gameView.kickAi()
        return true
    }

    /** Speichert den laufenden Spielstand; beendet Partien werden gelöscht. */
    private fun saveGameState() {
        val g = gameView.game
        val editor = prefs().edit()
        when {
            g.winner != null || g.isDraw ->
                // Beendete Partie wird nicht wiederhergestellt
                editor.remove(KEY_SAVED_GAME)
            gameStarted ->
                // Partie läuft (auch wenn sie nur ins Menü zurückgelegt wurde): Stand sichern
                editor.putString(KEY_SAVED_GAME, g.serialize())
            else -> return // frisches Startmenü, noch keine Partie begonnen
        }
        editor.apply()
    }

    override fun onPause() {
        super.onPause()
        saveGameState()
    }

    /**
     * Speicherdruck (Issue #27): Bitmap-Caches der Kartenbilder in allen
     * Layout-Views freigeben – gemeinsam mehrere MB an ARGB-Bitmaps; sie
     * werden beim nächsten Zeichnen on demand neu dekodiert.
     */
    override fun onLowMemory() {
        super.onLowMemory()
        gameView.clearCardArtCache()
        zonesGameView.clearCardArtCache()
        extraGameView.clearCardArtCache()
        extraVerticalGameView.clearCardArtCache()
    }

    // ========== Bluetooth-Multiplayer ==========

    /** Verbindet Manager- und GameView-Callbacks. */
    private fun wireMultiplayerCallbacks() {
        multiplayerManager.onSessionStarted = { localPlayer ->
            gameView.localPlayer = localPlayer
            zonesGameView.localPlayer = localPlayer
            extraGameView.localPlayer = localPlayer
            extraVerticalGameView.localPlayer = localPlayer
            startMenu.visibility = View.GONE
            gameStarted = true
            updateMenuButtonVisibility()
            if (localPlayer == 0) {
                // Host erzeugt das Spiel und sendet es an den Gast
                gameView.game.newGame()
                gameView.invalidate()
                zonesGameView.invalidate()
                extraGameView.invalidate()
                extraVerticalGameView.invalidate()
                multiplayerManager.sendNewGame(gameView.game.serialize())
            }
        }
        multiplayerManager.onRemoteState = { gameJson ->
            try {
                gameView.game.deserialize(gameJson)
                gameView.invalidate()
                zonesGameView.invalidate()
                extraGameView.invalidate()
                extraVerticalGameView.invalidate()
            } catch (e: Exception) {
                // Ungültiger Zustand: ignorieren, nächster Zug synchronisiert erneut
            }
        }
        multiplayerManager.onRestartRequested = {
            gameView.game.newGame()
            gameStarted = true
            gameView.invalidate()
            zonesGameView.invalidate()
            extraGameView.invalidate()
            extraVerticalGameView.invalidate()
            multiplayerManager.sendNewGame(gameView.game.serialize())
        }
        gameView.onLocalAction = {
            multiplayerManager.sendState(gameView.game.serialize())
            saveGameState() // Spielstand sofort persistieren
        }
        gameView.onStoppClaimed = { showStoppDialog(it) }
        gameView.onRestartRequest = {
            multiplayerManager.requestNewGame()
        }
    }

    /** Beendet eine laufende Bluetooth-Partie und kehrt in den lokalen Modus zurück. */
    private fun endMultiplayerSession() {
        multiplayerManager.stop()
        gameView.localPlayer = null
        zonesGameView.localPlayer = null
        extraGameView.localPlayer = null
        extraVerticalGameView.localPlayer = null
    }

    /** Prüft Bluetooth-Voraussetzungen; fragt Berechtigung/Einschalten bei Bedarf nach. */
    @SuppressLint("MissingPermission")
    private fun bluetoothPreconditionsOk(action: Int): Boolean {
        if (!multiplayerManager.hasBluetooth) {
            showMpErrorDialog(getString(R.string.mp_error_no_bluetooth))
            return false
        }
        if (!multiplayerManager.hasConnectPermission()) {
            pendingBtAction = action
            requestPermissions(
                arrayOf(multiplayerManager.connectPermission()),
                REQUEST_BT_PERMISSION
            )
            return false
        }
        if (!multiplayerManager.isBluetoothEnabled) {
            pendingBtAction = action
            startActivityForResult(
                Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),
                REQUEST_ENABLE_BT
            )
            return false
        }
        return true
    }

    private fun startBluetoothHosting() {
        if (bluetoothPreconditionsOk(BT_ACTION_HOST)) multiplayerManager.startHosting()
    }

    private fun startBluetoothJoin() {
        if (bluetoothPreconditionsOk(BT_ACTION_JOIN)) showDevicePicker()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_BT_PERMISSION) return
        val action = pendingBtAction
        pendingBtAction = BT_ACTION_NONE
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            when (action) {
                BT_ACTION_HOST -> startBluetoothHosting()
                BT_ACTION_JOIN -> startBluetoothJoin()
            }
        } else {
            showMpErrorDialog(getString(R.string.mp_error_permission))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_ENABLE_BT) {
            val action = pendingBtAction
            pendingBtAction = BT_ACTION_NONE
            if (resultCode == RESULT_OK) {
                when (action) {
                    BT_ACTION_HOST -> startBluetoothHosting()
                    BT_ACTION_JOIN -> startBluetoothJoin()
                }
            } else {
                showMpErrorDialog(getString(R.string.mp_error_bt_off))
            }
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    /** Auswahl eines gekoppelten Geräts für den Gast-Modus. */
    @SuppressLint("MissingPermission")
    private fun showDevicePicker() {
        val devices = multiplayerManager.bondedDevices()
        if (devices.isEmpty()) {
            showMpErrorDialog(getString(R.string.mp_error_no_devices))
            return
        }
        val names = devices.map { it.name?.ifBlank { null } ?: it.address }.toTypedArray()
        mpDialog?.dismiss()
        mpDialog = AlertDialog.Builder(this)
            .setTitle(R.string.mp_pick_device)
            .setItems(names) { _, which -> multiplayerManager.join(devices[which]) }
            .setNegativeButton(R.string.update_close, null)
            .create()
        mpDialog?.show()
    }

    /** Dialoge zum Verbindungsfortschritt; Spiel läuft ohne Dialog weiter. */
    private fun handleMultiplayerState(state: MultiplayerManager.UiState) {
        mpDialog?.dismiss()
        mpDialog = null
        when (state) {
            is MultiplayerManager.UiState.Idle -> Unit
            is MultiplayerManager.UiState.Hosting -> {
                mpDialog = AlertDialog.Builder(this)
                    .setTitle(R.string.mp_title)
                    .setMessage(getString(R.string.mp_hosting))
                    .setPositiveButton(R.string.update_close) { dialog, _ ->
                        multiplayerManager.stop()
                        dialog.dismiss()
                    }
                    .setCancelable(false)
                    .create()
                mpDialog?.show()
            }
            is MultiplayerManager.UiState.Connecting -> {
                mpDialog = AlertDialog.Builder(this)
                    .setTitle(R.string.mp_title)
                    .setMessage(getString(R.string.mp_connecting, state.deviceName))
                    .setPositiveButton(R.string.update_close) { dialog, _ ->
                        multiplayerManager.stop()
                        dialog.dismiss()
                    }
                    .setCancelable(false)
                    .create()
                mpDialog?.show()
            }
            is MultiplayerManager.UiState.Playing -> {
                Toast.makeText(
                    this,
                    getString(R.string.mp_connected_toast, state.peerName),
                    Toast.LENGTH_SHORT
                ).show()
            }
            is MultiplayerManager.UiState.Error -> {
                gameView.localPlayer = null
                zonesGameView.localPlayer = null
                mpDialog = AlertDialog.Builder(this)
                    .setTitle(R.string.mp_title)
                    .setMessage(state.message)
                    .setPositiveButton(R.string.update_close) { dialog, _ ->
                        multiplayerManager.stop()
                        dialog.dismiss()
                    }
                    .setCancelable(false)
                    .create()
                mpDialog?.show()
            }
        }
    }

    /** Fehlerdialog für Bluetooth (unabhängig von den Update-Dialogen). */
    private fun showMpErrorDialog(message: String) {
        mpDialog?.dismiss()
        mpDialog = AlertDialog.Builder(this)
            .setTitle(R.string.mp_title)
            .setMessage(message)
            .setPositiveButton(R.string.update_close) { dialog, _ -> dialog.dismiss() }
            .setCancelable(false)
            .create()
        mpDialog?.show()
    }

    // ========== Lifecycle ==========

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Parcelable sichert zusätzlich Zug-Historie (Rückgängig) und Stopp-Status
        outState.putParcelable(KEY_GAME_STATE, gameView.game)
        outState.putString(KEY_NAME_RED, playerRed)
        outState.putString(KEY_NAME_BLACK, playerBlack)
        outState.putBoolean(KEY_IN_MENU, startMenu.visibility == View.VISIBLE)
        outState.putBoolean(KEY_GAME_STARTED, gameStarted)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        playerRed = savedInstanceState.getString(KEY_NAME_RED) ?: ScoreStore.DEFAULT_RED
        playerBlack = savedInstanceState.getString(KEY_NAME_BLACK) ?: ScoreStore.DEFAULT_BLACK
        gameView.setPlayerNames(playerRed, playerBlack)
        zonesGameView.setPlayerNames(playerRed, playerBlack)
        extraGameView.setPlayerNames(playerRed, playerBlack)
        extraVerticalGameView.setPlayerNames(playerRed, playerBlack)
        nameRedInput.setText(playerRed)
        nameBlackInput.setText(playerBlack)
        val inMenu = savedInstanceState.getBoolean(KEY_IN_MENU, true)
        gameStarted = savedInstanceState.getBoolean(KEY_GAME_STARTED, false)
        startMenu.visibility = if (inMenu) View.VISIBLE else View.GONE
        updateMenuButtonVisibility()
        @Suppress("DEPRECATION")
        val saved = savedInstanceState.getParcelable<Game>(KEY_GAME_STATE) ?: return
        try {
            gameView.game.restoreFrom(saved)
        } catch (e: Exception) {
            // Defekter Zustand: neues Spiel statt Absturz
            gameView.game.newGame()
        }
        // Menü-Checkbox mit wiederhergestelltem Spielmodus abgleichen
        if (vsAiToggle.isChecked != gameView.game.vsAi) {
            vsAiToggle.isChecked = gameView.game.vsAi
        }
        gameView.invalidate()
        zonesGameView.invalidate()
        extraGameView.invalidate()
        extraVerticalGameView.invalidate()
        if (startMenu.visibility != View.VISIBLE) gameView.kickAi()
    }

    override fun onResume() {
        super.onResume()
        // Hausregeln aus den Einstellungen auf das laufende Spiel anwenden
        // (auch nach Rückkehr aus der SettingsActivity) – aber nicht in einer
        // laufenden Bluetooth-Partie: Dort ist das Regelwerk des Hosts Teil des
        // synchronisierten Spielzustands (Game.serialize, Issue #24). Lokales
        // Überschreiben ließe beide Geräte nach abweichenden Regeln
        // validieren -> Desync.
        if (multiplayerManager.state.value !is MultiplayerManager.UiState.Playing) {
            gameView.game.rules = GameSettings(this).load()
        }
        // Layout-Auswahl übernehmen (Umschaltung zwischen Klassisch, Zonen und Extra)
        layoutMode = LayoutSettings(this).load()
        applyCardStyles()
        applyLayoutMode()
        gameView.invalidate()
        zonesGameView.invalidate()
        extraGameView.invalidate()
        extraVerticalGameView.invalidate()
        // Versucht, eine ausstehende Installation abzuschließen
        updateManager.tryInstallPending()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Bluetooth-Sitzung sauber beenden, Dialoge und CoroutineScope bereinigen
        multiplayerManager.stop()
        mpDialog?.dismiss()
        mpDialog = null
        dismissUpdateDialogs()
        // Download-Receiver und Polling des UpdateManagers freigeben
        updateManager.destroy()
        activityScope.cancel()
    }

    // ========== Update-Dialoge ==========

    private fun handleUpdateState(state: UpdateManager.UiState) {
        if (state !is UpdateManager.UiState.Downloading) {
            dismissUpdateDialogs()
        }

        when (state) {
            is UpdateManager.UiState.Idle -> {
                // Nichts zu tun
            }
            is UpdateManager.UiState.Checking -> {
                showCheckingDialog()
            }
            is UpdateManager.UiState.Available -> {
                showUpdateAvailableDialog(state.info)
            }
            is UpdateManager.UiState.Downloading -> {
                showDownloadProgressDialog(state.progress)
            }
            is UpdateManager.UiState.ReadyToInstall -> {
                showInstallDialog(state.file)
            }
            is UpdateManager.UiState.Error -> {
                showErrorDialog(state.message)
            }
        }
    }

    /** Entfernt alle Update-Dialoge und setzt den Download-Status zurück. */
    private fun dismissUpdateDialogs() {
        currentDialog?.dismiss()
        currentDialog = null
        downloadDialog?.dismiss()
        downloadDialog = null
        downloadProgressBar = null
        downloadDismissed = false
    }

    private fun showCheckingDialog() {
        currentDialog = AlertDialog.Builder(this)
            .setTitle(R.string.app_name)
            .setMessage(getString(R.string.update_checking))
            .setCancelable(true)
            .setOnCancelListener { updateManager.dismiss() }
            .setNegativeButton(R.string.update_close) { dialog, _ ->
                updateManager.dismiss()
                dialog.dismiss()
            }
            .create()
        currentDialog?.show()
    }

    private fun showUpdateAvailableDialog(info: ReleaseInfo) {
        val message = getString(R.string.update_available, info.versionName)
        currentDialog = AlertDialog.Builder(this)
            .setTitle(R.string.app_name)
            .setMessage(message)
            .setPositiveButton(R.string.update_install) { dialog, _ ->
                updateManager.startDownload(info)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.update_later) { dialog, _ ->
                updateManager.dismiss()
                dialog.dismiss()
            }
            .setCancelable(true)
            .setOnCancelListener { updateManager.dismiss() }
            .create()
        currentDialog?.show()
    }

    private fun showDownloadProgressDialog(progress: Int) {
        // Vom Nutzer geschlossener Dialog bleibt zu, solange der Download läuft
        if (downloadDismissed) return
        // Bestehenden Dialog aktualisieren statt neu erzeugen (kein Flackern)
        val existing = downloadDialog
        if (existing?.isShowing == true) {
            existing.setMessage(getString(R.string.update_download, progress))
            downloadProgressBar?.progress = progress
            return
        }
        downloadProgressBar = ProgressBar(this).apply {
            max = 100
            this.progress = progress
        }
        downloadDialog = AlertDialog.Builder(this)
            .setTitle(R.string.app_name)
            .setMessage(getString(R.string.update_download, progress))
            .setView(downloadProgressBar)
            .setCancelable(true)
            .setOnCancelListener { downloadDismissed = true }
            .setNegativeButton(R.string.update_close) { dialog, _ ->
                downloadDismissed = true
                dialog.dismiss()
            }
            .create()
        downloadDialog?.show()
    }

    private fun showInstallDialog(file: java.io.File) {
        currentDialog = AlertDialog.Builder(this)
            .setTitle(R.string.app_name)
            .setMessage(getString(R.string.update_ready))
            .setPositiveButton(R.string.update_install) { dialog, _ ->
                updateManager.install(file)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.update_later) { dialog, _ ->
                updateManager.dismiss()
                dialog.dismiss()
            }
            .setCancelable(true)
            .setOnCancelListener { updateManager.dismiss() }
            .create()
        currentDialog?.show()
    }

    private fun showErrorDialog(message: String) {
        currentDialog = AlertDialog.Builder(this)
            .setTitle(R.string.app_name)
            .setMessage(message)
            .setPositiveButton(R.string.update_close) { dialog, _ ->
                updateManager.dismiss()
                dialog.dismiss()
            }
            .setCancelable(false)
            .create()
        currentDialog?.show()
    }

    companion object {
        private const val KEY_GAME_STATE = "gameState"
        private const val KEY_SAVED_GAME = "savedGame"
        private const val KEY_SCORES = "scores"
        private const val KEY_NAME_RED = "nameRed"
        private const val KEY_NAME_BLACK = "nameBlack"
        private const val KEY_IN_MENU = "inMenu"
        private const val KEY_GAME_STARTED = "gameStarted"
        private const val KEY_VS_AI = "vsAi"

        /** Anzeigename des Computergegners im Einzelspieler-Modus. */
        private const val AI_OPPONENT_NAME = "Computer"

        // Bluetooth-Multiplayer: ausstehende Aktion nach Berechtigungs-/Bluetooth-Anfrage
        private const val BT_ACTION_NONE = 0
        private const val BT_ACTION_HOST = 1
        private const val BT_ACTION_JOIN = 2
        private const val REQUEST_BT_PERMISSION = 4001
        private const val REQUEST_ENABLE_BT = 4002
    }
}
