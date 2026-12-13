package com.example.streitpatience

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.LinearLayout

/**
 * Einstellungen für Hausregeln: "Stopp!"-Regel, Zugpriorisierung und Handkarten-Regel.
 * Die Auswahl wird über GameSettings in SharedPreferences gespeichert und in
 * MainActivity.onResume() auf das laufende Spiel angewendet.
 */
class SettingsActivity : Activity() {

    private lateinit var settings: GameSettings
    private lateinit var layoutSettings: LayoutSettings
    private lateinit var stoppSwitch: Switch
    private lateinit var priorityFree: RadioButton
    private lateinit var priorityEnforced: RadioButton
    private lateinit var handFree: RadioButton
    private lateinit var handMustPlay: RadioButton
    private lateinit var sequenceSwitch: Switch
    private lateinit var wasteSwitch: Switch
    private lateinit var layoutClassic: RadioButton
    private lateinit var layoutZones: RadioButton
    private lateinit var layoutExtra: RadioButton
    private lateinit var layoutExtraVertical: RadioButton
    private lateinit var cardStyleSwitch: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = GameSettings(this)
        layoutSettings = LayoutSettings(this)
        val rules = settings.load()
        val layoutMode = layoutSettings.load()

        val density = resources.displayMetrics.density
        fun padding(dp: Int) = (dp * density).toInt()

        stoppSwitch = Switch(this).apply {
            text = getString(R.string.settings_stopp_rule)
            isChecked = rules.stoppRuleEnabled
        }
        priorityFree = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.settings_priority_free)
            isChecked = !rules.movePriorityEnforced
        }
        priorityEnforced = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.settings_priority_enforced)
            isChecked = rules.movePriorityEnforced
        }
        handFree = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.settings_hand_free)
            isChecked = rules.handCardRule == HandCardRuleOption.FREE
        }
        handMustPlay = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.settings_hand_must_play)
            isChecked = rules.handCardRule == HandCardRuleOption.MUST_PLAY
        }
        sequenceSwitch = Switch(this).apply {
            text = getString(R.string.settings_sequence_moves)
            isChecked = rules.sequenceMovesEnabled
        }
        wasteSwitch = Switch(this).apply {
            text = getString(R.string.settings_waste_cards)
            isChecked = rules.wasteCardsPlayable
        }
        layoutClassic = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.settings_layout_classic)
            isChecked = layoutMode == LayoutMode.CLASSIC
        }
        layoutZones = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.settings_layout_zones)
            isChecked = layoutMode == LayoutMode.ZONES
        }
        layoutExtra = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.settings_layout_extra)
            isChecked = layoutMode == LayoutMode.EXTRA
        }
        layoutExtraVertical = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.settings_layout_extra_vertical)
            isChecked = layoutMode == LayoutMode.EXTRA_VERTICAL
        }

        fun heading(textRes: Int) = TextView(this).apply {
            text = getString(textRes)
            textSize = 16f
            setPadding(0, padding(16), 0, padding(4))
        }

        fun description(textRes: Int) = TextView(this).apply {
            text = getString(textRes)
            textSize = 13f
            setPadding(padding(4), 0, 0, padding(8))
        }

        val priorityGroup = RadioGroup(this).apply {
            addView(priorityFree)
            addView(priorityEnforced)
        }
        val handGroup = RadioGroup(this).apply {
            addView(handFree)
            addView(handMustPlay)
        }
        val layoutGroup = RadioGroup(this).apply {
            addView(layoutClassic)
            addView(layoutZones)
            addView(layoutExtra)
            addView(layoutExtraVertical)
        }
        // Globaler Kartenstil-Switch; Issue #28: Klassische PNG-Karten sind
        // nur im Debug-Build wählbar, der Release bietet ausschließlich Modern an.
        cardStyleSwitch = Switch(this).apply {
            text = getString(R.string.card_style_classic)
            isChecked = BuildConfig.DEBUG && layoutSettings.loadCardStyle() == CardStyle.CLASSIC
            isEnabled = BuildConfig.DEBUG
        }

        val saveButton = Button(this).apply {
            text = getString(R.string.settings_save)
            setOnClickListener { saveAndFinish() }
        }
        val cancelButton = Button(this).apply {
            text = getString(R.string.settings_cancel)
            setOnClickListener { finish() }
        }
        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, padding(16), 0, 0)
            addView(saveButton)
            addView(cancelButton)
        }

        // Debug: Log-Export (nur in Debug-Builds sichtbar)
        val debugSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (BuildConfig.DEBUG) View.VISIBLE else View.GONE
            setPadding(0, padding(24), 0, 0)
            addView(Button(this@SettingsActivity).apply {
                text = "Debug-Log exportieren"
                setOnClickListener {
                    val logText = GameLog.dump()
                    if (logText.isEmpty()) {
                        android.widget.Toast.makeText(
                            this@SettingsActivity, "Log ist leer", android.widget.Toast.LENGTH_SHORT
                        ).show()
                        return@setOnClickListener
                    }
                    val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, "Streitpatience Debug-Log")
                        putExtra(android.content.Intent.EXTRA_TEXT, logText)
                    }
                    startActivity(android.content.Intent.createChooser(sendIntent, "Log exportieren"))
                }
            })
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding(20), padding(20), padding(20), padding(20))
            addView(TextView(this@SettingsActivity).apply {
                text = getString(R.string.settings_title)
                textSize = 22f
                setPadding(0, 0, 0, padding(12))
            })
            addView(heading(R.string.settings_layout_title))
            addView(layoutGroup)
            addView(heading(R.string.settings_card_style_title))
            addView(cardStyleSwitch)
            addView(description(R.string.card_style_modern))
            addView(stoppSwitch)
            addView(description(R.string.settings_stopp_desc))
            addView(heading(R.string.settings_priority_title))
            addView(priorityGroup)
            addView(heading(R.string.settings_hand_title))
            addView(handGroup)
            addView(sequenceSwitch)
            addView(description(R.string.settings_sequence_desc))
            addView(wasteSwitch)
            addView(description(R.string.settings_waste_desc))
            addView(buttonRow)
            addView(debugSection)
        }

        setContentView(ScrollView(this).apply { addView(content) })
    }

    private fun saveAndFinish() {
        settings.save(
            GameRules(
                stoppRuleEnabled = stoppSwitch.isChecked,
                movePriorityEnforced = priorityEnforced.isChecked,
                handCardRule = if (handMustPlay.isChecked) HandCardRuleOption.MUST_PLAY
                else HandCardRuleOption.FREE,
                sequenceMovesEnabled = sequenceSwitch.isChecked,
                wasteCardsPlayable = wasteSwitch.isChecked
            )
        )
        layoutSettings.save(
            when {
                layoutExtraVertical.isChecked -> LayoutMode.EXTRA_VERTICAL
                layoutExtra.isChecked -> LayoutMode.EXTRA
                layoutZones.isChecked -> LayoutMode.ZONES
                else -> LayoutMode.CLASSIC
            }
        )
        layoutSettings.saveCardStyle(
            if (BuildConfig.DEBUG && cardStyleSwitch.isChecked) CardStyle.CLASSIC
            else CardStyle.MODERN
        )
        finish()
    }
}
