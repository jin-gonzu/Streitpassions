package com.example.streitpatience

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView

/**
 * Startmenü-Controller (aus MainActivity ausgelagert): inflatet das
 * XML-Layout [R.layout.start_menu] und verwaltet seine Views – Titel,
 * Spielernamen-Eingaben, Einzelspieler-Umschalter (Computergegner),
 * Punkte-/Highscore-Anzeige und die Menü-Buttons (Spiel starten,
 * Bluetooth-Host/-Gast, nur Debug). Die Spiel-Logik hinter den Buttons
 * bleibt über Callbacks in der MainActivity.
 */
internal class StartMenuController(
    private val context: Context,
    private val scoreStore: ScoreStore,
    /** Zuletzt gespeicherte Spielernamen für die initialen Eingaben. */
    private val initialNameRed: String,
    private val initialNameBlack: String,
    /** Gespeicherte Einzelspieler-Einstellung (KEY_VS_AI) für den Anfangszustand der Checkbox. */
    private val initialVsAi: Boolean,
    /** Gespeicherte Schwierigkeit des Computergegners (Issue #17) für die Radio-Gruppe. */
    private val initialAiDifficulty: AiDifficulty,
    private val onStartGame: () -> Unit,
    private val onBluetoothHost: () -> Unit,
    private val onBluetoothJoin: () -> Unit
) {
    lateinit var startMenu: LinearLayout
        internal set
    lateinit var nameRedInput: EditText
        internal set
    lateinit var nameBlackInput: EditText
        internal set
    lateinit var vsAiToggle: CheckBox
        internal set
    /** Radio-Gruppe der KI-Schwierigkeit (Issue #17); nur im Einzelspieler-Modus sichtbar. */
    lateinit var aiDifficultyGroup: RadioGroup
        internal set
    private lateinit var aiDifficultyTitle: TextView
    private lateinit var scoreSummary: TextView
    private lateinit var highscoresView: TextView

    /** Zuletzt eigetippter Name von Schwarz (wird beim Umschalten auf KI gemerkt). */
    var lastBlackName = ScoreStore.DEFAULT_BLACK

    init {
        build()
    }

    /** Inflatet das Startmenü aus dem XML-Layout und verdrahtet die Handler. */
    private fun build(): View {
        startMenu = LayoutInflater.from(context).inflate(R.layout.start_menu, null) as LinearLayout

        scoreSummary = startMenu.findViewById(R.id.menu_score_summary)
        highscoresView = startMenu.findViewById(R.id.menu_highscores)

        nameRedInput = startMenu.findViewById(R.id.menu_name_red)
        nameBlackInput = startMenu.findViewById(R.id.menu_name_black)
        vsAiToggle = startMenu.findViewById(R.id.menu_vs_ai)

        // Schwierigkeit des Computergegners (Issue #17)
        aiDifficultyTitle = startMenu.findViewById(R.id.menu_ai_difficulty_title)
        aiDifficultyGroup = startMenu.findViewById(R.id.menu_ai_difficulty_group)
        aiDifficultyGroup.check(
            when (initialAiDifficulty) {
                AiDifficulty.EASY -> R.id.menu_ai_difficulty_easy
                AiDifficulty.HARD -> R.id.menu_ai_difficulty_hard
                AiDifficulty.MEDIUM -> R.id.menu_ai_difficulty_medium
            }
        )

        // Gespeicherte Namen vorbelegen (vor dem Anbringen der Listener, wie bisher).
        nameRedInput.setText(initialNameRed)
        nameBlackInput.setText(initialNameBlack)

        val nameWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = refreshScores()
        }
        nameRedInput.addTextChangedListener(nameWatcher)
        nameBlackInput.addTextChangedListener(nameWatcher)

        // Einzelspieler-Modus: Schwarz wird vom Computergegner gespielt;
        // die Schwierigkeitswahl (Issue #17) ist nur dann sichtbar.
        vsAiToggle.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                lastBlackName = nameBlackInput.text.toString()
                nameBlackInput.setText(AI_OPPONENT_NAME)
            } else {
                nameBlackInput.setText(lastBlackName)
            }
            nameBlackInput.isEnabled = !checked
            val difficultyVisibility = if (checked) View.VISIBLE else View.GONE
            aiDifficultyTitle.visibility = difficultyVisibility
            aiDifficultyGroup.visibility = difficultyVisibility
            refreshScores()
        }
        // Gespeicherte Einstellung anwenden (löst den Listener aus)
        vsAiToggle.isChecked = initialVsAi

        startMenu.findViewById<Button>(R.id.menu_start_game).setOnClickListener { onStartGame() }

        // Bluetooth-Multiplayer: Host wartet, Gast verbindet sich.
        // Im Release aus dem Menü entfernt (nur Debug/testbar), Code bleibt erhalten.
        val hostButton = startMenu.findViewById<Button>(R.id.menu_bt_host)
        val joinButton = startMenu.findViewById<Button>(R.id.menu_bt_join)
        if (BuildConfig.DEBUG) {
            hostButton.setOnClickListener { onBluetoothHost() }
            joinButton.setOnClickListener { onBluetoothJoin() }
        } else {
            startMenu.removeView(hostButton)
            startMenu.removeView(joinButton)
        }

        return startMenu
    }

    /** Aktualisiert Punkte-Anzeige und Highscores anhand der aktuellen Eingaben. */
    fun refreshScores() {
        val red = ScoreStore.normalize(nameRedInput.text.toString(), ScoreStore.DEFAULT_RED)
        val black = ScoreStore.normalize(nameBlackInput.text.toString(), ScoreStore.DEFAULT_BLACK)
        val redStats = scoreStore.statsFor(red)
        val blackStats = scoreStore.statsFor(black)
        scoreSummary.text = listOf(red to redStats, black to blackStats).joinToString("\n") {
            context.getString(R.string.menu_score_format, it.first, it.second.wins, it.second.losses, it.second.draws)
        }
        val entries = scoreStore.leaderboard().take(5)
        highscoresView.text = if (entries.isEmpty()) {
            context.getString(R.string.menu_no_highscores)
        } else {
            entries.mapIndexed { index, stats ->
                context.getString(R.string.menu_highscore_format, index + 1, stats.name, stats.wins)
            }.joinToString("\n")
        }
    }

    /** Aktuell gewählte Schwierigkeit des Computergegners (Issue #17). */
    fun selectedAiDifficulty(): AiDifficulty = when (aiDifficultyGroup.checkedRadioButtonId) {
        R.id.menu_ai_difficulty_easy -> AiDifficulty.EASY
        R.id.menu_ai_difficulty_hard -> AiDifficulty.HARD
        else -> AiDifficulty.MEDIUM
    }

    companion object {
        /** Anzeigename des Computergegners im Einzelspieler-Modus. */
        const val AI_OPPONENT_NAME = "Computer"
    }
}
