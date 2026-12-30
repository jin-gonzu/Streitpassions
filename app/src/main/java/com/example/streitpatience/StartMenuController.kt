package com.example.streitpatience

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Startmenü-Controller (aus MainActivity ausgelagert): inflatet das
 * XML-Layout [R.layout.start_menu] und verwaltet seine Views – Titel,
 * Spielerkarten mit Namens-Eingaben, Modus-Umschalter (Segment-Control,
 * Computergegner oder 2 Spieler), Schwierigkeits-Pillen, Punkte-/
 * Highscore-Anzeige und die Menü-Buttons (Spiel starten, Online-Host/-beitreten,
 * Hausregeln, Einstellungen, KI vs KI nur Debug). Die Spiel-Logik hinter den Buttons bleibt
 * über Callbacks in der MainActivity.
 */
internal class StartMenuController(
    private val context: Context,
    private val scoreStore: ScoreStore,
    /** Zuletzt gespeicherte Spielernamen für die initialen Eingaben. */
    private val initialNameRed: String,
    private val initialNameBlack: String,
    /** Gespeicherte Einzelspieler-Einstellung (KEY_VS_AI) für den Anfangszustand des Modus-Umschalters. */
    private val initialVsAi: Boolean,
    /** Gespeicherte Schwierigkeit des Computergegners (Issue #17) für die Pillen. */
    private val initialAiDifficulty: AiDifficulty,
    /** Freischalt-Status der Stufe EXPERT („Unfair“); als Lambda, damit ein
     *  frisch errungener Sieg gegen HARD sofort beim Rückkehr ins Menü greift. */
    private val isUnfairUnlocked: () -> Boolean,
    private val onStartGame: () -> Unit,
    private val onOnlineHost: () -> Unit,
    private val onOnlineJoin: () -> Unit,
    private val onHouseRules: () -> Unit,
    private val onSettings: () -> Unit,
    private val onRules: () -> Unit,
    private val onAiVsAi: () -> Unit
) {
    lateinit var startMenu: LinearLayout
        internal set
    lateinit var nameRedInput: EditText
        internal set
    lateinit var nameBlackInput: EditText
        internal set
    /** Debug-only: Seed-Eingabe für reproduzierbare Partien (leer = Zufall). */
    lateinit var seedInput: EditText
        internal set
    /** Statistik-Zeilen in den Spielerkarten ("0 S · 4 N · 0 U"). */
    private lateinit var scoreRedView: TextView
    private lateinit var scoreBlackView: TextView
    /** Segment-Control des Modus ("Gegen Computer" / "2 Spieler"). */
    private lateinit var modeAiButton: TextView
    private lateinit var mode2pButton: TextView
    /** Schwierigkeits-Pillen (Issue #17); nur im Einzelspieler-Modus sichtbar. */
    private lateinit var aiDifficultyTitle: TextView
    private lateinit var aiDifficultyGroup: LinearLayout
    private lateinit var difficultyButtons: Map<AiDifficulty, TextView>
    /** Bilanz-Zeile gegen die gewählte KI-Stufe (unter den Pillen). */
    private lateinit var aiDifficultyStatsView: TextView
    /** Freischalt-Hinweis für „Unfair“ (nur solange die Stufe gesperrt ist). */
    private lateinit var aiDifficultyLockHint: TextView
    private lateinit var highscoresList: LinearLayout

    /** Zuletzt eigetippter Name von Schwarz (wird beim Umschalten auf KI gemerkt).
     *  Im initialen KI-Modus ist der gespeicherte Name "Computer" noch kein
     *  menschlicher Name – dann gilt der normale Schwarz-Standard. */
    var lastBlackName = if (initialVsAi) ScoreStore.DEFAULT_BLACK else initialNameBlack

    /** Aktueller Modus: true = Einzelspieler gegen Computer (innerer Zustand statt CheckBox). */
    private var vsAi = false

    /** Aktuell gewählte Schwierigkeit des Computergegners (statt RadioGroup). */
    private var selectedDifficulty = initialAiDifficulty

    /** Aktueller Einzelspieler-Modus (Nachfolger von vsAiToggle.isChecked). */
    fun isVsAi(): Boolean = vsAi

    /**
     * Setzt den Einzelspieler-Modus von außen (z. B. beim Wiederherstellen
     * eines Spielstands); entspricht dem früheren vsAiToggle.isChecked = x.
     */
    fun setVsAi(ai: Boolean) {
        if (ai != vsAi) applyVsAi(ai)
    }

    init {
        build()
    }

    /** Inflatet das Startmenü aus dem XML-Layout und verdrahtet die Handler. */
    private fun build(): View {
        startMenu = LayoutInflater.from(context).inflate(R.layout.start_menu, null) as LinearLayout

        scoreRedView = startMenu.findViewById(R.id.menu_score_red)
        scoreBlackView = startMenu.findViewById(R.id.menu_score_black)
        highscoresList = startMenu.findViewById(R.id.menu_highscores)

        nameRedInput = startMenu.findViewById(R.id.menu_name_red)
        nameBlackInput = startMenu.findViewById(R.id.menu_name_black)

        // Modus-Umschalter (Segment-Control statt CheckBox menu_vs_ai)
        modeAiButton = startMenu.findViewById(R.id.menu_mode_ai)
        mode2pButton = startMenu.findViewById(R.id.menu_mode_2p)
        modeAiButton.setOnClickListener { setVsAi(true) }
        mode2pButton.setOnClickListener { setVsAi(false) }

        // Schwierigkeit des Computergegners (Issue #17): vier Pillen
        aiDifficultyTitle = startMenu.findViewById(R.id.menu_ai_difficulty_title)
        aiDifficultyGroup = startMenu.findViewById(R.id.menu_ai_difficulty_group)
        aiDifficultyStatsView = startMenu.findViewById(R.id.menu_ai_difficulty_stats)
        aiDifficultyLockHint = startMenu.findViewById(R.id.menu_ai_difficulty_lock_hint)
        difficultyButtons = mapOf(
            AiDifficulty.EASY to startMenu.findViewById(R.id.menu_ai_difficulty_easy),
            AiDifficulty.MEDIUM to startMenu.findViewById(R.id.menu_ai_difficulty_medium),
            AiDifficulty.HARD to startMenu.findViewById(R.id.menu_ai_difficulty_hard),
            AiDifficulty.EXPERT to startMenu.findViewById(R.id.menu_ai_difficulty_expert)
        )
        difficultyButtons.forEach { (difficulty, button) ->
            button.setOnClickListener { selectDifficulty(difficulty) }
        }
        updateDifficultyButtons()

        // Gespeicherte Namen vorbelegen (vor dem Anbringen der Listener, wie bisher).
        nameRedInput.setText(initialNameRed)
        nameBlackInput.setText(initialNameBlack)

        val nameWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = refreshPlayerStats()
        }
        nameRedInput.addTextChangedListener(nameWatcher)
        nameBlackInput.addTextChangedListener(nameWatcher)
        finishNameInputOnDone(nameRedInput)
        finishNameInputOnDone(nameBlackInput)

        // Gespeicherte Einstellung anwenden, ohne den Initialzustand als
        // Moduswechsel zu werten (sonst würde "Computer" als Menschenname gemerkt).
        vsAi = initialVsAi
        applyVsAi(initialVsAi)

        startMenu.findViewById<View>(R.id.menu_start_game).setOnClickListener { onStartGame() }

        // Online-Multiplayer (Relay-Server): immer sichtbar, kein Debug-Gate.
        startMenu.findViewById<View>(R.id.menu_online_host).setOnClickListener { onOnlineHost() }
        startMenu.findViewById<View>(R.id.menu_online_join).setOnClickListener { onOnlineJoin() }

        // Hausregeln (Issue #66): öffnet den Hausregeln-Dialog im Startmenü.
        startMenu.findViewById<Button>(R.id.menu_house_rules).setOnClickListener { onHouseRules() }

        // Einstellungen (Issue #71): öffnet den Einstellungs-Dialog im Startmenü.
        startMenu.findViewById<Button>(R.id.menu_settings).setOnClickListener { onSettings() }

        // Spielregeln (Issue #67): öffnet den Regeln-Dialog im Startmenü.
        // Wie die anderen Sekundär-Buttons immer sichtbar (kein Debug-Gate).
        startMenu.findViewById<Button>(R.id.menu_rules_button).setOnClickListener { onRules() }

        // Debug-only: KI vs KI – beide Seiten vom Computer spielen lassen.
        // Im Release ausgeblendet.
        val aiVsAiButton = startMenu.findViewById<Button>(R.id.menu_ai_vs_ai)
        if (BuildConfig.DEBUG) {
            aiVsAiButton.setOnClickListener { onAiVsAi() }
        } else {
            aiVsAiButton.visibility = View.GONE
        }

        // Debug-only: Seed-Eingabe für reproduzierbare Partien.
        // Default-Seed voreintragen; leeres Feld = neuer Zufalls-Seed.
        // Im Release ausgeblendet.
        seedInput = startMenu.findViewById(R.id.menu_seed_input)
        if (BuildConfig.DEBUG) {
            seedInput.setText(DEFAULT_SEED.toString())
            finishNameInputOnDone(seedInput)
        } else {
            seedInput.visibility = View.GONE
        }

        return startMenu
    }

    /**
     * Liest den eingegebenen Seed aus dem Debug-Feld.
     * @return der geparste Seed oder null, wenn das Feld leer/ungültig ist
     *         (dann soll ein neuer Zufalls-Seed erzeugt werden)
     */
    fun parseSeedInput(): Long? {
        if (!BuildConfig.DEBUG) return null
        val text = seedInput.text.toString().trim()
        if (text.isEmpty()) return null
        return text.toLongOrNull()
    }

    /** Schließt die Namens-Eingabe bei Done/Enter, ohne den automatischen
     *  Zweizeiler langer Namen zu verhindern. */
    private fun finishNameInputOnDone(input: EditText) {
        input.setOnEditorActionListener { view, actionId, event ->
            val done = isNameInputDone(
                actionId,
                event?.keyCode ?: KeyEvent.KEYCODE_UNKNOWN,
                event?.action ?: KeyEvent.ACTION_UP
            )
            if (!done) return@setOnEditorActionListener false
            view.clearFocus()
            val keyboard = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            keyboard.hideSoftInputFromWindow(view.windowToken, 0)
            true
        }
    }

    /**
     * Wendet den Einzelspieler-Modus an (früher der Checked-Change-Listener
     * der Checkbox): Beim tatsächlichen Moduswechsel menschlichen Namen merken
     * bzw. wiederherstellen, Computer eintragen, Eingabe sperren, Schwierigkeit
     * ein-/ausblenden und die Anzeige aktualisieren.
     */
    private fun applyVsAi(ai: Boolean) {
        val modeChanged = ai != vsAi
        if (modeChanged && ai) {
            // Nur beim tatsächlichen Wechsel von 2 Spielern zur KI den
            // aktuellen menschlichen Namen merken.
            lastBlackName = nameBlackInput.text.toString()
        }
        if (ai) {
            nameBlackInput.setText(AI_OPPONENT_NAME)
        } else if (modeChanged) {
            nameBlackInput.setText(lastBlackName)
        }
        vsAi = ai
        nameBlackInput.isEnabled = !ai
        nameBlackInput.alpha = if (ai) 0.85f else 1f
        val difficultyVisibility = if (ai) View.VISIBLE else View.GONE
        aiDifficultyTitle.visibility = difficultyVisibility
        aiDifficultyGroup.visibility = difficultyVisibility
        aiDifficultyStatsView.visibility = difficultyVisibility
        updateModeButtons()
        refreshScores()
    }

    /** Hebt den aktiven Modus im Segment-Umschalter hervor. */
    private fun updateModeButtons() {
        styleSegment(modeAiButton, active = vsAi)
        styleSegment(mode2pButton, active = !vsAi)
    }

    /** Hebt die aktive Schwierigkeits-Pille hervor; die Stufe EXPERT
     *  („Unfair“) ist bis zur Freischaltung (mind. 1 Sieg gegen HARD)
     *  ausgegraut und nicht wählbar. */
    private fun updateDifficultyButtons() {
        val unfairLocked = !isUnfairUnlocked()
        // Fallback: eine gesperrte Stufe darf nicht ausgewählt bleiben.
        if (selectedDifficulty == AiDifficulty.EXPERT && unfairLocked) {
            selectedDifficulty = AiDifficulty.HARD
        }
        difficultyButtons.forEach { (difficulty, button) ->
            val locked = difficulty == AiDifficulty.EXPERT && unfairLocked
            button.isEnabled = !locked
            button.alpha = if (locked) 0.38f else 1f
            val active = difficulty == selectedDifficulty
            button.setBackgroundResource(
                if (active) R.drawable.bg_menu_difficulty_active else R.drawable.bg_menu_pill
            )
            button.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
            button.setTextColor(
                if (active) context.getColor(R.color.onboarding_ink)
                else context.getColor(R.color.menu_white_85)
            )
        }
        // Freischalt-Hinweis: nur im KI-Modus und nur solange „Unfair“ gesperrt
        // ist – damit der Spieler versteht, warum die Pille ausgegraut ist.
        aiDifficultyLockHint.visibility = if (vsAi && unfairLocked) View.VISIBLE else View.GONE
        if (unfairLocked) {
            aiDifficultyLockHint.text = context.getString(
                R.string.ai_difficulty_locked_hint,
                difficultyLabel(AiDifficulty.EXPERT),
                difficultyLabel(AiDifficulty.HARD)
            )
        }
        refreshAiStatsLine()
    }

    /** Lokalisierter Name einer KI-Stufe (Spiegelung zu BaseGameView.aiDifficultyLabel). */
    private fun difficultyLabel(difficulty: AiDifficulty): String = context.getString(
        when (difficulty) {
            AiDifficulty.EASY -> R.string.ai_difficulty_easy
            AiDifficulty.MEDIUM -> R.string.ai_difficulty_medium
            AiDifficulty.HARD -> R.string.ai_difficulty_hard
            AiDifficulty.EXPERT -> R.string.ai_difficulty_expert
        }
    )

    /** Bilanz-Zeile unter den Pillen: Ergebnis des Menschen gegen die
     *  aktuell gewählte KI-Stufe. */
    private fun refreshAiStatsLine() {
        val label = difficultyLabel(selectedDifficulty)
        val stats = scoreStore.aiStatsFor(selectedDifficulty)
        aiDifficultyStatsView.text = if (stats.games == 0) {
            context.getString(R.string.ai_stats_empty, label)
        } else {
            context.getString(
                R.string.ai_stats_line, label, stats.wins, stats.losses, stats.draws
            )
        }
    }

    /** Wählt eine Schwierigkeits-Pille (statt RadioGroup.check). */
    private fun selectDifficulty(difficulty: AiDifficulty) {
        if (difficulty == AiDifficulty.EXPERT && !isUnfairUnlocked()) return
        selectedDifficulty = difficulty
        updateDifficultyButtons()
    }

    /** Aktiv/inaktiv-Stil eines Segments im Modus-Umschalter. */
    private fun styleSegment(button: TextView, active: Boolean) {
        button.setBackgroundResource(
            if (active) R.drawable.bg_menu_segment_active else 0
        )
        button.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        button.setTextColor(
            if (active) context.getColor(R.color.onboarding_ink)
            else context.getColor(R.color.menu_white_85)
        )
    }

    /** Aktualisiert Punkte-Anzeige und Highscores anhand der aktuellen Eingaben. */
    fun refreshScores() {
        refreshPlayerStats()
        // Freischalt-Status und Stufen-Bilanz können sich seit dem letzten
        // Menü-Besuch geändert haben (z. B. frisch gewonnene Partie gegen HARD).
        updateDifficultyButtons()

        // Highscores als Liste: Rang in Gold, Name weiß, Siege rechtsbündig
        highscoresList.removeAllViews()
        val entries = scoreStore.leaderboard().take(5)
        if (entries.isEmpty()) {
            highscoresList.addView(emptyHighscoresRow())
        } else {
            entries.forEachIndexed { index, stats ->
                highscoresList.addView(highscoreRow(index + 1, stats))
            }
        }
    }

    /** Aktualisiert nur die beiden Spieler-Statistiken (günstig, bei Tipp-Events). */
    private fun refreshPlayerStats() {
        val red = ScoreStore.normalize(nameRedInput.text.toString(), ScoreStore.DEFAULT_RED)
        val black = ScoreStore.normalize(nameBlackInput.text.toString(), ScoreStore.DEFAULT_BLACK)
        val redStats = scoreStore.statsFor(red)
        val blackStats = scoreStore.statsFor(black)
        scoreRedView.text = context.getString(
            R.string.menu_score_stat_format, redStats.wins, redStats.losses, redStats.draws
        )
        scoreBlackView.text = context.getString(
            R.string.menu_score_stat_format, blackStats.wins, blackStats.losses, blackStats.draws
        )
    }

    /** Platzhalter, wenn noch keine Partien gespielt wurden. */
    private fun emptyHighscoresRow(): TextView =
        TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            text = context.getString(R.string.menu_no_highscores)
            setTextColor(Color.argb((0.7 * 255).toInt(), 0xFF, 0xFF, 0xFF))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }

    /** Eine Zeile der Highscore-Liste: Rang (Gold) | Name | Siege (rechtsbündig). */
    private fun highscoreRow(rank: Int, stats: ScoreStore.PlayerStats): LinearLayout {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
            // Für Screenreader: vollständige Zeile in einem Text
            contentDescription = context.getString(
                R.string.menu_highscore_format, rank, stats.name, stats.wins
            )
            addView(TextView(context).apply {
                text = context.getString(R.string.menu_highscore_rank, rank)
                setTextColor(context.getColor(R.color.menu_gold))
                setTypeface(null, Typeface.BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            })
            addView(TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply { marginStart = dp(6) }
                text = stats.name
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                // Lange Namen einzeilig halten, damit alle Zeilen gleich hoch bleiben.
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(6) }
                text = context.getString(R.string.menu_highscore_wins, stats.wins)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            })
        }
    }

    /** Aktuell gewählte Schwierigkeit des Computergegners (Issue #17). */
    fun selectedAiDifficulty(): AiDifficulty = selectedDifficulty

    companion object {
        /** True, wenn die Editor-Aktion oder Tastatureingabe die Namens-Eingabe
         *  abschließen soll. Enter wird nur beim Drücken consumed, nicht zusätzlich
         *  beim Loslassen. */
        internal fun isNameInputDone(actionId: Int, keyCode: Int, keyAction: Int): Boolean =
            actionId == EditorInfo.IME_ACTION_DONE ||
                (keyAction == KeyEvent.ACTION_DOWN &&
                    (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER))

        /** Anzeigename des Computergegners im Einzelspieler-Modus. */
        const val AI_OPPONENT_NAME = "Computer"

        /** Default-Seed für das Debug-Eingabefeld (reproduzierbare Partie). */
        const val DEFAULT_SEED = 1850650686109623150L
    }
}
