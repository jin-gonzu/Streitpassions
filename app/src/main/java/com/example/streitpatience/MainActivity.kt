package com.example.streitpatience

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import com.example.streitpatience.multiplayer.MultiplayerManager
import com.example.streitpatience.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Einstiegspunkt der App: verdrahtet die Spielfeld-View ([GameView],
 * klassisches Layout) mit Spiel-Logik, Multiplayer und
 * Selbst-Update. Menü-Aufbau ([StartMenuController]), Multiplayer-Koordination
 * ([MultiplayerController]) und Update-Dialoge ([UpdateDialogController]) sind
 * in eigene Controller ausgelagert; Persistenz (Punktestand, Spielernamen,
 * Spielstand) liegt in [GameStateStore] – diese Activity verdrahtet nur noch.
 */
class MainActivity : Activity() {
    private lateinit var updateManager: UpdateManager
    private lateinit var updateDialogs: UpdateDialogController
    private lateinit var reserveInspectDialogs: ReserveInspectDialogController
    private lateinit var gameView: GameView
    private var stoppDialog: Dialog? = null
    /** Inhaltsschlüssel des zuletzt angezeigten Stopp-Dialogs (Dedup beim State-Sync). */
    private var lastShownStoppKey: String? = null
    private var drawDialog: Dialog? = null

    // Multiplayer (Online über Relay-Server)
    private lateinit var multiplayerManager: MultiplayerManager
    private lateinit var multiplayerController: MultiplayerController

    // Eigener CoroutineScope für die Activity
    private val activityScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    // Persistenz (Punkte, Spielernamen, vsAi, Spielstand-Checkpoint) und Startmenü
    private lateinit var persistence: GameStateStore
    private lateinit var startMenuController: StartMenuController
    private var playerRed = ScoreStore.DEFAULT_RED
    private var playerBlack = ScoreStore.DEFAULT_BLACK

    // Issue #8: Explizites Flag für eine laufende Partie, statt sie aus der
    // Menü-Sichtbarkeit oder einem evtl. vorhandenen alten Spielstand abzuleiten
    private var gameStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // UpdateManager mit activityScope initialisieren
        updateManager = UpdateManager(this, activityScope)

        // Persistenz-Schicht: Punkte, Spielernamen, vsAi und Spielstand
        persistence = GameStateStore(this)

        // Multiplayer aufbauen
        multiplayerManager = MultiplayerManager(this)
        gameView = GameView(this)
        gameView.game.onDrawOffer = { showDrawOfferDialog() }

        // Controller: Update-Dialoge und Multiplayer-Koordination
        updateDialogs = UpdateDialogController(this, updateManager) {
            stoppDialog?.dismiss()
            stoppDialog = null
            // Den Remis-Dialog hier nicht schließen: Solange drawOfferPending besteht,
            // wäre die Partie ohne sichtbaren Dialog sonst vollständig gesperrt.
        }
        multiplayerController = MultiplayerController(
            activity = this,
            manager = multiplayerManager,
            onError = {
                gameView.localPlayer = null
            },
            onSessionEnd = {
                gameView.localPlayer = null
            }
        )

        // Issue #84: Reserve-Inspektion als CardWhite-Dialog (ersetzt das
        // Canvas-Overlay der Views; siehe ReserveInspectDialogController)
        reserveInspectDialogs = ReserveInspectDialogController(this)

        wireMultiplayerCallbacks()
        gameView.onGameEnd = { recordFinishedGame() }
        // TopBar des klassischen Layouts (Issue #29, Design-Skizze des Users):
        // Zurück-Pfeil öffnet den Sicherheits-Dialog, Überlauf-Menü das Popup
        gameView.onBackClick = { showExitConfirmDialog() }
        gameView.onMenuClick = { x, y -> showGameMenu(gameView, x, y) }
        // End-Screen (Issue #4): Punktestand-Zeilen und Menü-Rückkehr
        gameView.endScreenScores = ::endScreenScoreSummary
        gameView.onEndToMenu = { showStartMenu() }

        // Klopfen-Button (Stopp-Ruf) der unteren Interaktionszeile (Issue #29b):
        // Verdrahtung mit der Logik aus Issue #23 – ruft Stopp für den
        // Nicht-Säumigen, sobald ein Pflichtzug übersehen wurde (auch mitten
        // im Zug des Säumigen), zeigt den Stopp-Dialog, aktualisiert die View
        // und synchronisiert den Multiplayer-Gast.
        gameView.onKnockClick = { claimStoppFromKnock(gameView.localPlayer) }

        // Issue #84: 13er-Stapel-Inspektion – die Views melden nur den
        // öffnenden Tap, gezeigt wird der Dialog hier in der Activity
        // (nicht aus der View heraus).
        gameView.onReserveInspectClick = { pile ->
            reserveInspectDialogs.show(pile, gameView.name(pile.owner))
        }

        // Gespeicherte Punkte, letzte Spielernamen und
        // KI-Schwierigkeit (Issue #17) laden
        persistence.loadScores()
        val savedNames = persistence.loadPlayerNames()
        playerRed = savedNames.red
        playerBlack = savedNames.black
        applyCardStyles()
        applyMoveHints()
        applyDebugDropZones()
        val savedAiDifficulty = persistence.loadAiDifficulty()
        // Bestandsschutz „Unfair“: wer EXPERT bereits gespeichert hat, bleibt freigeschaltet.
        persistence.grandfatherUnfairIfExpertSaved()
        applyAiDifficulty(savedAiDifficulty)

        // Startmenü aufbauen (Controller; inflatet das XML-Layout start_menu.xml)
        startMenuController = StartMenuController(
            context = this,
            scoreStore = persistence.scores,
            initialNameRed = playerRed,
            initialNameBlack = playerBlack,
            initialVsAi = persistence.loadVsAi(),
            initialAiDifficulty = savedAiDifficulty,
            isUnfairUnlocked = { persistence.isUnfairUnlocked() },
            onStartGame = { startGame() },
            onOnlineHost = { multiplayerController.startOnlineHost() },
            onOnlineJoin = { multiplayerController.startOnlineJoin() },
            onHouseRules = { showHouseRulesDialog() },
            onSettings = { showSettingsDialog() },
            onRules = { showRulesDialog() },
            onAiVsAi = { startAiVsAi() }
        )
        val startMenuView = startMenuController.startMenu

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
                startMenuView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        setContentView(root)

        // Startmenü zeigen; Partie beginnt erst nach "Spiel starten"
        // (ein wiederhergestellter Spielstand überspringt das Menü)
        if (!gameRestored) {
            showStartMenu()
        }

        // Update-Prüfung beim App-Start
        updateManager.checkForUpdate()

        // StateFlow beobachten
        activityScope.launch {
            updateManager.state.collectLatest { state ->
                updateDialogs.handle(state)
            }
        }

        // Multiplayer-Verbindungsstatus beobachten
        activityScope.launch {
            multiplayerManager.state.collectLatest { state ->
                multiplayerController.handleState(state)
            }
        }

        // Join-Link (App Link), falls die App über „Partie teilen“ geöffnet wurde
        handleJoinLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleJoinLink(intent)
    }

    /**
     * Behandelt einen Join-Link aus [SplashActivity] (App Link „Partie
     * teilen“): validiert ihn und öffnet den Online-Dialog im Gast-Modus mit
     * vorbefüllten Server-Daten und Raumcode – der Nutzer bestätigt nur noch
     * mit seinem Namen. Ungültige Links werden mit einem Hinweis abgelehnt.
     */
    private fun handleJoinLink(intent: Intent?) {
        val link = intent?.getStringExtra(EXTRA_JOIN_LINK) ?: return
        intent.removeExtra(EXTRA_JOIN_LINK) // jeden Link nur einmal behandeln
        val data = JoinLink.parse(link)
        if (data == null) {
            Toast.makeText(this, getString(R.string.mp_join_link_invalid), Toast.LENGTH_LONG).show()
            return
        }
        multiplayerController.startOnlineJoin(data)
    }

    /** True, solange das Startmenü nicht sichtbar ist (Partie im Vordergrund). */
    private fun isMenuHidden(): Boolean = startMenuController.startMenu.visibility != View.VISIBLE

    /** Hilfe-Einstellung (Zug-Hinweise) in die View laden. */
    private fun applyMoveHints() {
        val enabled = LayoutSettings(this).loadMoveHints()
        gameView.moveHintsEnabled = enabled
    }

    /** Debug-Einstellung (Drop-Zonen-Overlay, Issue #82) in die View laden. */
    private fun applyDebugDropZones() {
        val enabled = LayoutSettings(this).loadDebugDropZones()
        gameView.debugDropZonesEnabled = enabled
    }

    /** Lädt den gespeicherten globalen Kartenstil in die View. */
    private fun applyCardStyles() {
        val style = LayoutSettings(this).loadCardStyle()
        gameView.cardStyle = style
    }

    /** Verteilt die KI-Schwierigkeit (Issue #17) an die View
     *  (HUD-Anzeige; Zugauswahl der KI im GameView). */
    private fun applyAiDifficulty(difficulty: AiDifficulty) {
        gameView.aiDifficulty = difficulty
    }

    // ========== Startmenü ==========

    private fun showStartMenu() {
        multiplayerController.endSession()
        gameStarted = false
        // Debug-Modus KI vs KI beenden, wenn ins Menü gewechselt wird
        gameView.game.aiVsAi = false
        // Laufende KI anhalten, solange das Menü offen ist
        gameView.pauseAi()
        startMenuController.refreshScores()
        startMenuController.startMenu.visibility = View.VISIBLE
        // Issue #66: Hausregeln-Abfrage erst nach der ersten Partie – bei
        // der Rückkehr ins Startmenü einmalig einen Hinweis zeigen, der zum
        // Onboarding-Dialog führt (oder übersprungen werden kann).
        if (!persistence.isOnboardingDone() && persistence.hasPlayedGame()) {
            showRulesHintDialog()
        }
    }

    private fun startGame() {
        dismissReserveInspect() // Issue #84: neues Spiel
        // Issue #66: Erste Partie gestartet – ab jetzt darf der
        // Hausregeln-Hinweis bei der Rückkehr ins Startmenü erscheinen.
        persistence.markGamePlayed()
        val vsAi = startMenuController.isVsAi()
        playerRed = ScoreStore.normalize(
            startMenuController.nameRedInput.text.toString(), ScoreStore.DEFAULT_RED
        )
        playerBlack = if (vsAi) StartMenuController.AI_OPPONENT_NAME
            else ScoreStore.normalize(
                startMenuController.nameBlackInput.text.toString(), ScoreStore.DEFAULT_BLACK
            )
        startMenuController.nameRedInput.setText(playerRed)
        startMenuController.nameBlackInput.setText(playerBlack)
        persistence.savePlayerNames(playerRed, playerBlack, vsAi)
        // Gewählte KI-Schwierigkeit (Issue #17) übernehmen und dauerhaft sichern
        val aiDifficulty = startMenuController.selectedAiDifficulty()
        persistence.saveAiDifficulty(aiDifficulty)
        applyAiDifficulty(aiDifficulty)
        gameView.game.vsAi = vsAi
        gameView.setPlayerNames(playerRed, playerBlack)
        // Hausregeln aus den Einstellungen laden, damit die neue Partie mit
        // den zuletzt gewählten Regeln startet (Issue #66, z. B. nach Änderung
        // über den Hausregeln-Button im Startmenü). Das Game-Objekt liegt in
        // gameView (siehe onCreate).
        // Multiplayer-Partien starten nicht über startGame().
        gameView.game.rules = GameSettings(this).load()
        // Debug-only: Eingegebenen Seed verwenden (leer = neuer Zufalls-Seed)
        val debugSeed = startMenuController.parseSeedInput()
        if (debugSeed != null) {
            gameView.game.newGame(debugSeed)
        } else {
            gameView.game.newGame()
        }
        gameStarted = true
        startMenuController.startMenu.visibility = View.GONE
        // KI starten, falls sie den ersten Zug hat
        gameView.kickAi()
    }

    /**
     * Debug-only (BuildConfig.DEBUG): Startet eine Partie KI vs KI – beide
     * Spieler werden vom Computer gespielt, Eingaben sind gesperrt, nach
     * Spielende startet automatisch eine neue Partie (Auto-Restart in GameView).
     * Gedacht zum Beobachten vieler Partien (z. B. Freeze-Repro Issue #50).
     */
    private fun startAiVsAi() {
        if (!BuildConfig.DEBUG) return
        dismissReserveInspect() // Issue #84: neues Spiel
        playerRed = ScoreStore.normalize(
            startMenuController.nameRedInput.text.toString(), ScoreStore.DEFAULT_RED
        )
        playerBlack = "KI Schwarz"
        val aiDifficulty = startMenuController.selectedAiDifficulty()
        persistence.saveAiDifficulty(aiDifficulty)
        applyAiDifficulty(aiDifficulty)
        gameView.game.vsAi = false
        gameView.game.aiVsAi = true
        gameView.setPlayerNames(playerRed, playerBlack)
        // Debug-only: Eingegebenen Seed verwenden (leer = neuer Zufalls-Seed)
        val debugSeed = startMenuController.parseSeedInput()
        if (debugSeed != null) {
            gameView.game.newGame(debugSeed)
        } else {
            gameView.game.newGame()
        }
        gameStarted = true
        startMenuController.startMenu.visibility = View.GONE
        gameView.kickAi()
    }

    // ========== TopBar: Exit-Dialog + Überlauf-Menü (Design-Skizze des Users) ==========

    /**
     * Sicherheits-Dialog „Spiel beenden?“ des Zurück-Pfeils in der TopBar
     * (Design-Skizze des Users): runde CardWhite-Karte (28dp), Titel bold in
     * Ink, Hinweis in InkSoft. Issue #81: Die sichere Aktion „Weiterspielen“
     * ist der Terracotta-Primary-Button, das destruktive „Beenden“ (verlässt
     * die Partie OHNE sie zu sichern, gameStarted = false, Checkpoint sofort
     * verworfen, siehe Dialog-Text) ist outlined mit destruktiver Textfarbe.
     */
    private fun showExitConfirmDialog() {
        showConfirmDialog(
            titleRes = R.string.exit_confirm_title,
            messageRes = R.string.exit_confirm_message,
            confirmRes = R.string.exit_confirm_quit,
            destructiveConfirm = true,
            onConfirm = {
                // Laufende Partie nicht weiter sichern (Meldung im Dialog):
                // Checkpoint sofort verwerfen, damit die beendete Partie bei
                // einem App-Neustart nicht wiederhergestellt wird
                gameStarted = false
                persistence.clearSavedGame()
                showStartMenu()
            }
        )
    }

    /** „Neues Spiel“ aus dem Überlauf-Menü: gleicher Dialog wie „Spiel beenden?“. */
    private fun showNewGameConfirmDialog() {
        showConfirmDialog(
            titleRes = R.string.new_game_confirm_title,
            messageRes = R.string.new_game_confirm_message,
            confirmRes = R.string.new_game_confirm_start,
            onConfirm = {
                startNewGameFromMenu()
            }
        )
    }

    private fun showConfirmDialog(
        titleRes: Int,
        messageRes: Int,
        confirmRes: Int,
        destructiveConfirm: Boolean = false,
        onConfirm: () -> Unit
    ) {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_exit_confirm)
        dialog.setCancelable(true)
        // Runde Karte: Dialog-Fenster transparent, Ecken macht das Layout
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        dialog.findViewById<TextView>(R.id.exit_confirm_title).setText(titleRes)
        dialog.findViewById<TextView>(R.id.exit_confirm_message).setText(messageRes)
        val quitButton = dialog.findViewById<Button>(R.id.exit_confirm_quit)
        val stayButton = dialog.findViewById<Button>(R.id.exit_confirm_stay)
        quitButton.setText(confirmRes)
        if (destructiveConfirm) {
            // Issue #81: Nur der Exit-Dialog tauscht die Styles – die sichere
            // Aktion wird Primary, die destruktive bleibt outlined mit
            // destruktiver Textfarbe. Andere Nutzer des Layouts (Remis,
            // Hinweis, „Neues Spiel“) behalten die XML-Styles.
            stayButton.background = getDrawable(R.drawable.bg_onboarding_btn_primary)
            stayButton.setTextColor(getColor(R.color.onboarding_card_white))
            quitButton.background = getDrawable(R.drawable.bg_onboarding_btn_outlined)
            quitButton.setTextColor(getColor(R.color.onboarding_destructive))
        }
        quitButton.setOnClickListener {
            dialog.dismiss()
            onConfirm()
        }
        stayButton.setOnClickListener {
            dialog.dismiss()
        }
        dialog.show()

        // Karte fast über die volle Breite (wie Onboarding-Dialog)
        val width = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Issue #43: Dialog-Höhe deckeln, damit die Buttons nie abgeschnitten werden
        // (Titel/Button-Row fix, die Nachricht scrollt im exit_confirm_scroll)
        DialogScrollFix.apply(dialog, R.id.exit_confirm_scroll)
    }

    /**
     * Überlauf-Menü (⋮) der TopBar an der Tipp-Position ([x], [y] in
     * View-Koordinaten von [anchorView]): CardWhite-Karte (menu_popup.xml) als
     * PopupWindow mit „Regeln“, „Neues Spiel“, „Hausregeln“ und „Einstellungen“.
     *
     * Issue #67: „Regeln“ öffnet die Regeln-Ansicht ([showRulesDialog]).
     */
    private fun showGameMenu(anchorView: View, x: Float, y: Float) {
        val content = layoutInflater.inflate(R.layout.menu_popup, null)
        val popup = PopupWindow(
            content,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        )
        popup.isOutsideTouchable = true
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.elevation = 12f * resources.displayMetrics.density

        content.findViewById<View>(R.id.menu_item_rules).setOnClickListener {
            popup.dismiss(); showRulesDialog()
        }
        content.findViewById<View>(R.id.menu_item_new_game).setOnClickListener {
            popup.dismiss(); showNewGameConfirmDialog()
        }
        content.findViewById<View>(R.id.menu_item_house_rules).setOnClickListener {
            popup.dismiss(); showHouseRulesDialog()
        }
        content.findViewById<View>(R.id.menu_item_settings).setOnClickListener {
            popup.dismiss(); showSettingsDialog()
        }

        // Menü messen und an der ⋮-Tipp-Position ausrichten (rechte Kante nahe
        // am ⋮-Punkt), innerhalb des Bildschirms clampen
        val density = resources.displayMetrics.density
        content.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val menuW = content.measuredWidth
        val menuH = content.measuredHeight
        val loc = IntArray(2)
        anchorView.getLocationOnScreen(loc)
        val margin = (8 * density).toInt()
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val px = (loc[0] + x.toInt() - menuW + (24 * density).toInt())
            .coerceIn(margin, (screenW - menuW - margin).coerceAtLeast(margin))
        val py = (loc[1] + y.toInt() + margin)
            .coerceIn(margin, (screenH - menuH - margin).coerceAtLeast(margin))
        popup.showAtLocation(anchorView, Gravity.TOP or Gravity.START, px, py)
    }

    /**
     * Gemeinsame Dialog-Karte für Hausregeln und Einstellungen (Struktur des
     * Hausregeln-Dialogs, Layout `dialog_card.xml`): CardWhite-Karte mit
     * fixem Kopf (Zurück-Pfeil, Icon [iconRes], Titel [titleRes]), Hinweistext
     * [hintRes] und ScrollView – nur der von [buildContent] in card_content
     * eingesetzte Inhalt scrollt, der Kopf bleibt fix. Der Zurück-Pfeil
     * schließt den Dialog.
     */
    private fun showCardDialog(
        titleRes: Int,
        iconRes: Int,
        hintRes: Int,
        buildContent: (LinearLayout) -> Unit
    ): Dialog {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_card)
        dialog.setCancelable(true)
        // Runde Karte: Dialog-Fenster transparent, Ecken macht das Layout
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        dialog.findViewById<TextView>(R.id.card_title).setText(titleRes)
        dialog.findViewById<TextView>(R.id.card_icon).setText(iconRes)
        dialog.findViewById<TextView>(R.id.card_hint).setText(hintRes)
        dialog.findViewById<View>(R.id.card_back).setOnClickListener {
            dialog.dismiss()
        }
        buildContent(dialog.findViewById(R.id.card_content))

        dialog.show()

        // Karte fast über die volle Breite (wie Onboarding-Dialog)
        val width = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Issue #43: Inhalt deckeln, damit der fixe Kopf sichtbar bleibt
        DialogScrollFix.apply(dialog, R.id.card_scroll)
        return dialog
    }

    /**
     * Einstellungs-Karte über dem laufenden Spiel: gemeinsame Dialog-Karte,
     * Inhalt aus `settings_content.xml` ([SettingsController]). Änderungen
     * (Kartenstil, Hilfe, KI-Tempo) werden sofort gespeichert und
     * live auf die Views angewendet. Issue #71: auch aus dem Startmenü
     * erreichbar (dort ohne laufende Partie).
     */
    private fun showSettingsDialog() {
        showCardDialog(
            R.string.settings_title,
            R.string.settings_icon,
            R.string.settings_changes_instant
        ) { content ->
            val settingsRoot = layoutInflater.inflate(R.layout.settings_content, content, false)
            content.addView(settingsRoot)
            SettingsController(
                this,
                settingsRoot,
                onCardStyleChanged = {
                    applyCardStyles()
                    gameView.invalidate()
                },
                onMoveHintsChanged = {
                    applyMoveHints()
                    gameView.invalidate()
                },
                onDebugDropZonesChanged = {
                    applyDebugDropZones()
                    gameView.invalidate()
                },
                onAiSpeedChanged = { speed ->
                    gameView.aiStepDelayMs = speed.delayMs
                }
            )
        }
    }

    /**
     * Dialog „Spielregeln“ (Issue #67) aus dem Überlauf-Menü (⋮) und dem
     * Startmenü: gemeinsame Dialog-Karte, Inhalt aus `rules_content.xml`
     * (Regel-Sektionen und beschriftete Tisch-Grafik). Der Zurück-Pfeil der
     * Karte schließt den Dialog.
     */
    private fun showRulesDialog() {
        showCardDialog(
            R.string.rules_dialog_title,
            R.string.rules_dialog_icon,
            R.string.rules_dialog_hint
        ) { content ->
            content.addView(layoutInflater.inflate(R.layout.rules_content, content, false))
        }
    }

    /**
     * Dialog „Hausregeln“ aus dem Überlauf-Menü (⋮): zeigt die konfigurierbaren
     * Hausregeln in den gemeinsamen Controls ([HouseRulesControls], dieselben
     * Zeilen wie im Onboarding).
     *
     * Jede Switch-Änderung wird sofort über [GameSettings] gespeichert und
     * auf das laufende Spiel angewendet – außer in einer laufenden
     * Multiplayer-Partie (Desync-Schutz, gleiche Guard wie in onResume).
     * Der Zurück-Pfeil der Karte schließt den Dialog.
     */
    private fun showHouseRulesDialog() {
        val settings = GameSettings(this)
        val controls = HouseRulesControls(this, settings.load()) { rules ->
            settings.save(rules)
            // Laufendes Spiel sofort auf die neuen Regeln umstellen (wie
            // onResume nach Rückkehr aus den Einstellungen) – außer im
            // Multiplayer (Desync-Schutz, siehe onResume). Das gilt auch
            // während des Wartens auf einen Ersatzspieler (ReconnectWaiting):
            // Dort ist das Regelwerk Teil des synchronisierten Spielzustands.
            val mpState = multiplayerManager.state.value
            if (mpState !is MultiplayerManager.UiState.Playing &&
                mpState !is MultiplayerManager.UiState.ReconnectWaiting
            ) {
                gameView.game.rules = rules
                gameView.invalidate()
            }
        }
        showCardDialog(
            R.string.house_rules_dialog_title,
            R.string.onboarding_icon,
            R.string.house_rules_dialog_message
        ) { content ->
            content.addView(controls.root)
        }
    }

    /**
     * Einmaliger Hinweis-Dialog (Issue #66) vor der Hausregeln-Abfrage:
     * erscheint bei der Rückkehr ins Startmenü nach der ersten Partie,
     * solange das Onboarding noch nicht erledigt ist. „Hausregeln
     * einstellen“ öffnet den Onboarding-Dialog, „Überspringen“ (und
     * Abbrechen) markiert das Onboarding als erledigt – die Standardregeln
     * bleiben dann bestehen und es gibt nie wieder eine Abfrage.
     */
    private fun showRulesHintDialog() {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_exit_confirm)
        dialog.setCancelable(true)
        // Runde Karte: Dialog-Fenster transparent, Ecken macht das Layout
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        dialog.findViewById<TextView>(R.id.exit_confirm_title).setText(R.string.rules_hint_title)
        dialog.findViewById<TextView>(R.id.exit_confirm_message).setText(R.string.rules_hint_message)
        dialog.findViewById<Button>(R.id.exit_confirm_quit).setText(R.string.rules_hint_open)
        dialog.findViewById<Button>(R.id.exit_confirm_quit).setOnClickListener {
            dialog.dismiss()
            OnboardingDialogController(this, persistence, GameSettings(this)).showIfNeeded()
        }
        dialog.findViewById<Button>(R.id.exit_confirm_stay).setText(R.string.rules_hint_skip)
        dialog.findViewById<Button>(R.id.exit_confirm_stay).setOnClickListener {
            persistence.markOnboardingDone()
            dialog.dismiss()
        }
        // Abbrechen (Tippen neben den Dialog/Zurück-Taste) = überspringen
        dialog.setOnCancelListener { persistence.markOnboardingDone() }
        dialog.show()

        // Karte fast über die volle Breite (wie Onboarding-Dialog)
        val width = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Issue #43: Dialog-Höhe deckeln, damit die Buttons nie abgeschnitten werden
        // (Titel/Button-Row fix, die Nachricht scrollt im exit_confirm_scroll)
        DialogScrollFix.apply(dialog, R.id.exit_confirm_scroll)
    }

    /**
     * „Neues Spiel“ aus dem Überlauf-Menü: aktuelle Partie neu starten
     * (gleiche Namen/Regeln). Im Multiplayer startet der Raum-Host neu
     * und sendet den Zustand, alle anderen bitten den Raum-Host um den
     * Neustart (multiplayerManager.requestNewGame). Das gilt auch während
     * des Wartens auf einen Ersatzspieler (ReconnectWaiting).
     */
    private fun startNewGameFromMenu() {
        dismissReserveInspect() // Issue #84: neues Spiel
        val onlineSession = isOnlineSession()
        if (onlineSession && !multiplayerManager.isRoomHost) {
            multiplayerManager.requestNewGame()
            return
        }
        val g = gameView.game
        g.newGame()
        gameStarted = true
        gameView.invalidate()
        if (onlineSession) multiplayerManager.sendNewGame(g.serialize())
        gameView.kickAi()
    }

    // ========== Punktestand-Persistenz ==========

    /** Stabile ID über JSON, Parcel und Prozess-Neustarts hinweg. */
    private fun resultId(game: Game): String = "${game.gameSeed}:${game.startedAtMs}"

    /** Online-Namen kommen aus dem Handshake, lokale Namen aus dem Startmenü. */
    private fun displayName(player: Int): String =
        if (isOnlineSession()) gameView.name(player)
        else if (player == 0) playerRed else playerBlack

    /** Verbucht einen Endstand genau einmal und entfernt seinen Recovery-Checkpoint. */
    private fun recordFinishedGame() {
        val game = gameView.game
        if (game.aiVsAi || (game.winner == null && !game.isDraw)) return
        dismissReserveInspect()
        // Nur lokale Einzelspieler-Partien (Mensch = Spieler 0) fließen in die
        // KI-Stufen-Bilanz ein; Hotseat und Online bleiben außen vor.
        persistence.recordResult(
            resultId(game),
            displayName(0),
            displayName(1),
            game.winner,
            if (game.vsAi) gameView.aiDifficulty else null
        )
        persistence.clearSavedGame()
    }

    /**
     * Punktestand beider Spieler als Zeilen für den End-Screen (Issue #4).
     * Ist die Partie auf dem Bildschirm gerade beendet (Ergebnis noch nicht
     * gespeichert), wird es vorbeugend mitgezählt. Null, wenn noch keine
     * Partie gespielt wurde.
     */
    private fun endScreenScoreSummary(): String? {
        val g = gameView.game
        val pending = (g.winner != null || g.isDraw) &&
            resultId(g) != persistence.lastRecordedResultId()
        val winner = g.winner
        fun statsFor(name: String, index: Int): ScoreStore.PlayerStats {
            val stats = persistence.statsFor(name)
            if (!pending) return stats
            return when {
                winner == index -> stats.copy(wins = stats.wins + 1)
                winner == null -> stats.copy(draws = stats.draws + 1)
                else -> stats.copy(losses = stats.losses + 1)
            }
        }
        val red = statsFor(displayName(0), 0)
        val black = statsFor(displayName(1), 1)
        if (red.games == 0 && black.games == 0) return null
        return listOf(
            getString(R.string.menu_score_format, red.name, red.wins, red.losses, red.draws),
            getString(R.string.menu_score_format, black.name, black.wins, black.losses, black.draws)
        ).joinToString("\n")
    }

    /**
     * Klopfen-Button der unteren Interaktionszeile (Issue #29b): Claim-Logik
     * (übernommen aus der Extra-Verdrahtung von Issue #23). Ruft Stopp für den
     * Nicht-Säumigen – im Multiplayer der lokale Spieler, sonst der Gegner des
     * Säumigen –, sobald ein Pflichtzug übersehen wurde (auch mitten im Zug des
     * Säumigen), zeigt den Stopp-Dialog, aktualisiert die View und meldet die
     * Änderung (Multiplayer-Sync, Persistenz).
     */
    private fun claimStoppFromKnock(localPlayer: Int?) {
        val g = gameView.game
        val offender = g.stoppClaimableFor
        if (offender != null) {
            val caller = localPlayer?.takeIf { it != offender } ?: (1 - offender)
            if (localPlayer != null && multiplayerManager.isConnected) {
                // Online: Der Ruf geht als Nachricht an den Gegner – ausgeführt
                // wird er auf dessen Gerät (dort existiert die Zug-Historie für
                // das Rückgängigmachen). Der korrigierte Zustand kommt per
                // state-Nachricht zurück (siehe onStoppReceived/onRemoteState).
                multiplayerManager.sendStopp(caller)
                return
            }
            if (g.claimStopp(caller)) {
                showStoppDialogIfNew(g.lastStopp)
                gameView.invalidate()
                gameView.onLocalAction?.invoke()
            }
        }
    }

    /** Zeigt den Stopp-Dialog nur, wenn dieser Ruf noch nicht angezeigt wurde
     *  (online kommt lastStopp mit jeder state-Nachricht erneut an). */
    private fun showStoppDialogIfNew(info: StoppInfo?) {
        if (info == null) return
        val key = stoppKey(info)
        if (key == lastShownStoppKey) return
        lastShownStoppKey = key
        showStoppDialog(info)
    }

    /** Stabiler Inhaltsschlüssel eines Stopp-Rufs für die Dialog-Deduplizierung. */
    private fun stoppKey(info: StoppInfo): String {
        val g = gameView.game
        fun cardKey(c: Card?) = c?.let { "${it.suit.name}${it.rank}/${it.owner}" } ?: "-"
        fun pileKey(p: Pile?) = p?.let { g.allPiles.indexOf(it) } ?: -1
        return "${info.offender}|${info.caller}|${cardKey(info.playedCard)}|${pileKey(info.playedFrom)}|" +
            "${pileKey(info.playedTo)}|${cardKey(info.missedCard)}|${pileKey(info.missedFrom)}|${pileKey(info.missedTo)}"
    }

    /** Zeigt nach einem "Stopp!"-Ruf den gemachten Fehler (abgelegter Zug + übersehener Pflichtzug). */
    private fun showStoppDialog(info: StoppInfo) {
        // Aktuellen Update-Dialog und vorherigen Stopp-Dialog schließen (wie bisher currentDialog)
        updateDialogs.dismissCurrent()
        stoppDialog?.dismiss()
        // Namen aus den Views (dort stehen im Online-Modus die Namen aus dem
        // hello-Handshake) – nicht aus den Aktivitäts-Feldern, die im Online-Modus
        // veraltete lokale Namen tragen können.
        val offenderName = gameView.name(info.offender)
        val callerName = gameView.name(info.caller)
        fun cardText(c: Card?) = c?.let { "${it.suit.symbol}${it.rankText}" } ?: "?"

        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_stopp)
        dialog.setCancelable(true)
        // Runde Karte: Dialog-Fenster transparent, Ecken macht das Layout
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        dialog.findViewById<TextView>(R.id.stopp_title).setText(R.string.stopp_title)
        dialog.findViewById<TextView>(R.id.stopp_caller).text =
            getString(R.string.stopp_caller, callerName, offenderName)
        dialog.findViewById<TextView>(R.id.stopp_mistake_label).setText(R.string.stopp_mistake_label)
        dialog.findViewById<TextView>(R.id.stopp_mistake_text).text =
            getString(
                R.string.stopp_mistake_text,
                offenderName,
                cardText(info.playedCard),
                pileName(info.playedFrom),
                pileName(info.playedTo)
            )
        dialog.findViewById<TextView>(R.id.stopp_missed_label).setText(R.string.stopp_missed_label)
        dialog.findViewById<TextView>(R.id.stopp_missed_text).text =
            getString(
                R.string.stopp_missed_text,
                cardText(info.missedCard),
                pileName(info.missedFrom)
            )
        dialog.findViewById<Button>(R.id.stopp_ok).setText(R.string.stopp_ok)
        dialog.findViewById<Button>(R.id.stopp_ok).setOnClickListener {
            dialog.dismiss()
        }
        dialog.show()

        // Karte fast über die volle Breite (wie Onboarding-Dialog)
        val width = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Issue #43: Dialog-Höhe deckeln, damit der Button nie abgeschnitten wird
        // (Titel/Button fix, Aufrufer + Fehler-Sektionen scrollen im stopp_scroll)
        DialogScrollFix.apply(dialog, R.id.stopp_scroll)

        stoppDialog = dialog
    }

    private fun pileName(p: Pile?): String = when (p?.type) {
        PileType.TABLEAU -> getString(R.string.pile_name_tableau)
        PileType.RESERVE -> getString(R.string.pile_name_reserve)
        PileType.HAND -> getString(R.string.pile_name_hand)
        PileType.WASTE -> getString(R.string.pile_name_waste)
        PileType.FOUNDATION -> getString(R.string.pile_name_foundation)
        null -> getString(R.string.pile_name_unknown)
    }

    private fun showDrawOfferDialogIfNeeded() {
        if (gameView.game.drawOfferPending) showDrawOfferDialog()
    }

    /** Fragt nach der dritten Wiederholung explizit nach, bevor ein Remis gezählt wird. */
    private fun showDrawOfferDialog() {
        val game = gameView.game
        if (!game.drawOfferPending || drawDialog?.isShowing == true) return
        updateDialogs.dismissCurrent()
        stoppDialog?.dismiss()
        stoppDialog = null
        drawDialog?.dismiss()

        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_exit_confirm)
        dialog.setCancelable(false)
        // Runde Karte: Dialog-Fenster transparent, Ecken macht das Layout
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        dialog.findViewById<TextView>(R.id.exit_confirm_title).setText(R.string.draw_title)
        dialog.findViewById<TextView>(R.id.exit_confirm_message).setText(R.string.draw_message)
        dialog.findViewById<Button>(R.id.exit_confirm_quit).setText(R.string.draw_accept)
        dialog.findViewById<Button>(R.id.exit_confirm_quit).setOnClickListener {
            game.acceptDrawOffer()
            drawDialog = null
            invalidateGameViews()
            gameView.onLocalAction?.invoke()
            dialog.dismiss()
        }
        dialog.findViewById<Button>(R.id.exit_confirm_stay).setText(R.string.draw_decline)
        dialog.findViewById<Button>(R.id.exit_confirm_stay).setOnClickListener {
            game.declineDrawOffer()
            drawDialog = null
            invalidateGameViews()
            gameView.onLocalAction?.invoke()
            if (game.vsAi) gameView.kickAi()
            dialog.dismiss()
        }
        dialog.show()

        // Karte fast über die volle Breite (wie Onboarding-Dialog)
        val width = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Issue #43: Dialog-Höhe deckeln, damit die Buttons nie abgeschnitten werden
        // (Titel/Button-Row fix, die Nachricht scrollt im exit_confirm_scroll)
        DialogScrollFix.apply(dialog, R.id.exit_confirm_scroll)

        drawDialog = dialog
    }

    /** Issue #84: Schließt eine offene Reserve-Inspektion bei
     *  Spielzustands-Änderung, damit der Dialog (Snapshot zum Öffnungs-
     *  zeitpunkt) nie veraltete Inhalte zeigt – das frühere Canvas-Overlay
     *  las bei jedem Frame live aus dem Spielzustand. */
    private fun dismissReserveInspect() {
        reserveInspectDialogs.dismiss()
    }

    private fun invalidateGameViews() {
        gameView.invalidate()
    }

    // ========== Spielstand-Persistenz ==========

    /**
     * Stellt einen gespeicherten Spielstand (via [GameStateStore]) wieder her.
     * @return true, wenn ein laufender Spielstand geladen wurde (Menü wird übersprungen)
     */
    private fun loadSavedGame(): Boolean {
        val g = gameView.game
        if (!persistence.restoreSavedGame(g)) return false
        if (g.winner != null || g.isDraw) {
            // Recovery nach Prozess-Tod: Ergebnis nachbuchen, nicht als neue Partie laden.
            recordFinishedGame()
            return false
        }
        // Laufende Partie direkt wieder aufnehmen (ohne Startmenü)
        startMenuController.startMenu.visibility = View.GONE
        // Modus-Umschalter mit wiederhergestelltem Spielmodus abgleichen
        startMenuController.setVsAi(g.vsAi)
        gameView.setPlayerNames(playerRed, playerBlack)
        // HUD-Uhr nach App-Neustart fortführen statt bei 0 neu zu starten:
        // Die bis zum letzten Hintergrundwechsel akkumulierte Spielzeit ist
        // mit der Partie-ID (Seed + startedAtMs) in den Prefs persistiert.
        gameView.restoreHudTimer(persistence.savedHudElapsedMs(resultId(g)), g.startedAtMs)
        gameView.invalidate()
        gameStarted = true
        // Offenes Remis-Angebot hat Vorrang; sonst muss die KI nach Prozess-Tod wieder anziehen.
        if (g.drawOfferPending) {
            showDrawOfferDialog()
        } else if (g.vsAi) {
            gameView.kickAi()
        }
        return true
    }

    /** True während einer Online-Partie einschließlich Reconnect-Warten. */
    private fun isOnlineSession(): Boolean {
        val state = multiplayerManager.state.value
        return state is MultiplayerManager.UiState.Playing ||
            state is MultiplayerManager.UiState.ReconnectWaiting
    }

    /** Speichert nur lokale Partien als restaurierbaren Checkpoint. */
    private fun saveGameState() {
        persistence.saveGameState(
            gameView.game,
            gameStarted,
            localRestoreAllowed = !isOnlineSession()
        )
    }

    override fun onPause() {
        super.onPause()
        // HUD-Uhr anhalten, bevor gesichert wird: Hintergrund-Zeit (App
        // minimiert, anderer Screen, Bildschirm aus) darf nicht auf die
        // angezeigte Spielzeit wirken.
        gameView.pauseHudTimer()
        saveGameState()
        if (gameStarted) {
            // Spielzeit der laufenden Partie persistieren, damit die Uhr nach
            // einem App-Neustart (Prozess-Tod im Hintergrund) weiterläuft.
            persistence.saveHudElapsedMs(resultId(gameView.game), gameView.hudElapsedMs())
        }
    }

    /**
     * Speicherdruck (Issue #27): Bitmap-Cache der Kartenbilder freigeben
     * (mehrere MB an ARGB-Bitmaps); er wird beim nächsten Zeichnen on demand
     * neu dekodiert.
     */
    override fun onLowMemory() {
        super.onLowMemory()
        gameView.clearCardArtCache()
    }

    // ========== Multiplayer ==========

    /** Verbindet Manager- und GameView-Callbacks. */
    private fun wireMultiplayerCallbacks() {
        multiplayerManager.onSessionStarted = { localPlayer, resume ->
            dismissReserveInspect() // Issue #84: neue Partie/Session
            persistence.clearSavedGame() // Online-Stände nicht als Hot-Seat restaurieren
            gameView.localPlayer = localPlayer
            // Online ist nie eine KI-Partie: Modus-Flags zurücksetzen, sonst
            // gilt ein vsAi=true aus einer vorherigen Lokalpartie im geteilten
            // Game-Objekt weiter – die lokale KI zöge dann für Spieler 1 und
            // die eigene Eingabe wäre gesperrt (Host spielt gegen den Computer).
            gameView.game.clearAiModes()
            // Online-Namen aus dem hello-Handshake auf die Views anwenden:
            // eigener Name auf den eigenen Spieler-Index, Gegnername auf den anderen.
            val myName = multiplayerManager.localDisplayName
            val otherName = multiplayerManager.peerDisplayName
            if (myName != null && otherName != null) {
                val redName = if (localPlayer == 0) myName else otherName
                val blackName = if (localPlayer == 0) otherName else myName
                gameView.setPlayerNames(redName, blackName)
            }
            startMenuController.startMenu.visibility = View.GONE
            gameStarted = true
            if (resume) {
                // Rejoin nach Verbindungsverlust: Der Verbleibende (Raum-Host)
                // sendet seinen AKTUELLEN Stand an den Neuankömmling – die
                // Partie wird an der aktuellen Stellung fortgesetzt. Der
                // Beitretende wartet auf den Zustand (onRemoteState).
                if (multiplayerManager.isRoomHost) {
                    multiplayerManager.sendState(gameView.game.serialize())
                }
            } else if (multiplayerManager.isRoomHost) {
                // Frische Partie: Der Raum-Host erzeugt das Spiel und sendet
                // es an den Gegner (Neustart-Recht hängt an der Host-Rolle,
                // nicht am Spieler-Index).
                gameView.game.newGame()
                gameView.invalidate()
                multiplayerManager.sendNewGame(gameView.game.serialize())
            }
        }
        multiplayerManager.onStoppReceived = { caller ->
            // Gegner hat „Stopp!“ gerufen: auf DIESEM Gerät ausführen – hier
            // existiert die Zug-Historie des Säumigen für das Rückgängigmachen.
            val g = gameView.game
            if (g.claimStopp(caller)) {
                dismissReserveInspect() // Issue #84: Zustandsänderung
                showStoppDialogIfNew(g.lastStopp)
                gameView.invalidate()
                // Korrigierten Zustand inkl. lastStopp an den Rufenden zurücksenden
                multiplayerManager.sendState(g.serialize())
            }
        }
        multiplayerManager.onRemoteState = { gameJson ->
            try {
                // Remote-Zustand vom Gegner: strikter Modus (zusätzlich
                // Karten-Eindeutigkeit), damit kein präparierter Stand
                // eingeschmuggelt werden kann.
                gameView.game.deserialize(gameJson, strict = true)
                // Der Remote-Zustand trägt vsAi mit – online ist nie eine
                // KI-Partie, also die Flags nach dem Deserialisieren
                // zurücksetzen (schützt auch vor einem präparierten
                // vsAi=true-Zustand des Gegenparts).
                gameView.game.clearAiModes()
                // Issue #84: Remote-Zustandsänderung schließt eine offene
                // Reserve-Inspektion (kein veralteter Inhalt).
                dismissReserveInspect()
                gameView.invalidate()
                showStoppDialogIfNew(gameView.game.lastStopp)
                if (gameView.game.drawOfferPending) {
                    showDrawOfferDialog()
                } else {
                    drawDialog?.dismiss()
                    drawDialog = null
                }
                recordFinishedGame()
            } catch (e: Exception) {
                // Ungültiger Zustand: ignorieren, nächster Zug synchronisiert erneut
                Log.w("MainActivity", "Ungültiger Remote-Spielzustand verworfen", e)
            }
        }
        multiplayerManager.onRestartRequested = {
            dismissReserveInspect() // Issue #84: neues Spiel
            gameView.game.newGame()
            gameStarted = true
            gameView.invalidate()
            multiplayerManager.sendNewGame(gameView.game.serialize())
        }
        gameView.onLocalAction = {
            // Issue #84: Bei jeder Spielzustands-Änderung eine offene
            // Reserve-Inspektion schließen (kein veralteter Inhalt) – das
            // feuert nach jedem lokalen Zug und nach jedem KI-Schritt.
            dismissReserveInspect()
            multiplayerManager.sendState(gameView.game.serialize())
            saveGameState() // Spielstand sofort persistieren
        }
        gameView.onStoppClaimed = { showStoppDialogIfNew(it) }
        gameView.onRestartRequest = {
            // Neustart-Recht hängt an der Raum-Host-Rolle, nicht am
            // Spieler-Index: Der Raum-Host startet lokal und sendet den
            // Zustand, alle anderen fordern den Neustart beim Host an.
            if (multiplayerManager.isRoomHost) startNewGameFromMenu()
            else multiplayerManager.requestNewGame()
        }
    }

    // ========== Lifecycle ==========

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val onlineSession = isOnlineSession()
        outState.putInt(KEY_STATE_VERSION, STATE_VERSION)
        outState.putBoolean(KEY_ONLINE_SESSION, onlineSession)
        // Parcelable sichert zusätzlich Zug-Historie (Rückgängig) und Stopp-Status.
        // Online-Stände dürfen nicht ohne Sitzungsmodus restauriert werden.
        if (!onlineSession) outState.putParcelable(KEY_GAME_STATE, gameView.game)
        outState.putString(KEY_NAME_RED, playerRed)
        outState.putString(KEY_NAME_BLACK, playerBlack)
        outState.putBoolean(KEY_IN_MENU, startMenuController.startMenu.visibility == View.VISIBLE)
        outState.putBoolean(KEY_GAME_STARTED, gameStarted)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        playerRed = savedInstanceState.getString(KEY_NAME_RED) ?: ScoreStore.DEFAULT_RED
        playerBlack = savedInstanceState.getString(KEY_NAME_BLACK) ?: ScoreStore.DEFAULT_BLACK
        gameView.setPlayerNames(playerRed, playerBlack)
        startMenuController.nameRedInput.setText(playerRed)
        startMenuController.nameBlackInput.setText(playerBlack)
        if (savedInstanceState.getInt(KEY_STATE_VERSION, 0) != STATE_VERSION ||
            savedInstanceState.getBoolean(KEY_ONLINE_SESSION, false)
        ) {
            // Alt-Stände haben kein Modus-Flag; Online-Stände haben keine
            // lokale Restore-Berechtigung. In beiden Fällen sicher ins Menü.
            persistence.clearSavedGame()
            gameStarted = false
            gameView.localPlayer = null
            startMenuController.startMenu.visibility = View.VISIBLE
            return
        }
        val inMenu = savedInstanceState.getBoolean(KEY_IN_MENU, true)
        gameStarted = savedInstanceState.getBoolean(KEY_GAME_STARTED, false)
        startMenuController.startMenu.visibility = if (inMenu) View.VISIBLE else View.GONE
        @Suppress("DEPRECATION")
        val saved = savedInstanceState.getParcelable<Game>(KEY_GAME_STATE) ?: return
        try {
            gameView.game.restoreFrom(saved)
        } catch (e: Exception) {
            // Defekter Zustand: neues Spiel statt Absturz
            gameView.game.newGame()
        }
        if (gameView.game.winner != null || gameView.game.isDraw) {
            // Endstand nach Prozess-Tod nur noch idempotent verbuchen.
            recordFinishedGame()
            gameStarted = false
            startMenuController.startMenu.visibility = View.VISIBLE
            return
        }
        // Modus-Umschalter mit wiederhergestelltem Spielmodus abgleichen
        startMenuController.setVsAi(gameView.game.vsAi)
        gameView.invalidate()
        if (startMenuController.startMenu.visibility != View.VISIBLE) gameView.kickAi()
    }

    override fun onResume() {
        super.onResume()
        // In onPause angehaltene HUD-Uhr mit neuem Session-Anker fortsetzen
        gameView.resumeHudTimer()
        // Hausregeln aus den Einstellungen auf das laufende Spiel anwenden
        // (auch nach Rückkehr aus der SettingsActivity) – aber nicht in einer
        // laufenden Multiplayer-Partie: Dort ist das Regelwerk des Hosts Teil des
        // synchronisierten Spielzustands (Game.serialize, Issue #24). Lokales
        // Überschreiben ließe beide Geräte nach abweichenden Regeln
        // validieren -> Desync. Gleiches gilt während des Wartens auf einen
        // Ersatzspieler (ReconnectWaiting) – die Partie ist dann noch aktiv.
        val mpState = multiplayerManager.state.value
        if (mpState !is MultiplayerManager.UiState.Playing &&
            mpState !is MultiplayerManager.UiState.ReconnectWaiting
        ) {
            gameView.game.rules = GameSettings(this).load()
        }
        applyCardStyles()
        applyDebugDropZones()
        gameView.invalidate()
        showDrawOfferDialogIfNeeded()
        // Versucht, eine ausstehende Installation abzuschließen
        updateManager.tryInstallPending()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Multiplayer-Sitzung sauber beenden, Dialoge und CoroutineScope bereinigen
        multiplayerController.destroy()
        reserveInspectDialogs.dismiss()
        drawDialog?.dismiss()
        drawDialog = null
        updateDialogs.dismissAll()
        // Download-Receiver und Polling des UpdateManagers freigeben
        updateManager.destroy()
        activityScope.cancel()
    }

    companion object {
        // Extra für den Join-Link (App Link „Partie teilen“), den
        // SplashActivity an diese Activity durchreicht
        const val EXTRA_JOIN_LINK = "joinLink"
        private const val STATE_VERSION = 2
        private const val KEY_STATE_VERSION = "stateVersion"
        private const val KEY_ONLINE_SESSION = "onlineSession"

        // Keys des savedInstanceState-Bundles (nicht SharedPreferences;
        // persistente Prefs-Keys liegen in GameStateStore)
        private const val KEY_GAME_STATE = "gameState"
        private const val KEY_NAME_RED = "nameRed"
        private const val KEY_NAME_BLACK = "nameBlack"
        private const val KEY_IN_MENU = "inMenu"
        private const val KEY_GAME_STARTED = "gameStarted"
    }
}
