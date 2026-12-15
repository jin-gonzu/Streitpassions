package com.example.streitpatience

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView

/**
 * Gemeinsame Hausregel-Auswahl (Issue #39): baut die fünf konfigurierbaren
 * Hausregeln als Steuerelemente auf – einmal für die Einstellungs-Seite
 * ([SettingsActivity]) und einmal für den Onboarding-Dialog beim ersten
 * App-Start ([OnboardingDialogController]). Vorbelegt mit [initial]
 * (im Onboarding: dokumentierte Standardregeln [GameRules]); [selected]
 * liest die aktuelle Auswahl wieder als [GameRules] aus.
 *
 * Die langen Regel-Beschreibungen unter jeder Option dienen dabei als
 * einzeilige Untertitel pro Option (Issue #39).
 */
internal class HouseRulesControls(
    context: Context,
    initial: GameRules
) {
    private val stoppSwitch: Switch
    private val priorityEnforced: RadioButton
    private val handMustPlay: RadioButton
    private val sequenceSwitch: Switch
    private val wasteSwitch: Switch

    /** Fertig aufgebaute View-Hierarchie aller Hausregel-Optionen. */
    val root: LinearLayout

    init {
        val density = context.resources.displayMetrics.density
        fun padding(dp: Int) = (dp * density).toInt()
        fun heading(textRes: Int) = TextView(context).apply {
            text = context.getString(textRes)
            textSize = 16f
            setPadding(0, padding(16), 0, padding(4))
        }
        fun description(textRes: Int) = TextView(context).apply {
            text = context.getString(textRes)
            textSize = 13f
            setPadding(padding(4), 0, 0, padding(8))
        }

        stoppSwitch = Switch(context).apply {
            text = context.getString(R.string.settings_stopp_rule)
            isChecked = initial.stoppRuleEnabled
        }
        val priorityFree = RadioButton(context).apply {
            id = View.generateViewId()
            text = context.getString(R.string.settings_priority_free)
            isChecked = !initial.movePriorityEnforced
        }
        priorityEnforced = RadioButton(context).apply {
            id = View.generateViewId()
            text = context.getString(R.string.settings_priority_enforced)
            isChecked = initial.movePriorityEnforced
        }
        val handFree = RadioButton(context).apply {
            id = View.generateViewId()
            text = context.getString(R.string.settings_hand_free)
            isChecked = initial.handCardRule == HandCardRuleOption.FREE
        }
        handMustPlay = RadioButton(context).apply {
            id = View.generateViewId()
            text = context.getString(R.string.settings_hand_must_play)
            isChecked = initial.handCardRule == HandCardRuleOption.MUST_PLAY
        }
        sequenceSwitch = Switch(context).apply {
            text = context.getString(R.string.settings_sequence_moves)
            isChecked = initial.sequenceMovesEnabled
        }
        wasteSwitch = Switch(context).apply {
            text = context.getString(R.string.settings_waste_cards)
            isChecked = initial.wasteCardsPlayable
        }

        val priorityGroup = RadioGroup(context).apply {
            addView(priorityFree)
            addView(priorityEnforced)
        }
        val handGroup = RadioGroup(context).apply {
            addView(handFree)
            addView(handMustPlay)
        }

        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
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
        }
    }

    /** Aktuell gewählte Hausregeln. */
    fun selected(): GameRules = GameRules(
        stoppRuleEnabled = stoppSwitch.isChecked,
        movePriorityEnforced = priorityEnforced.isChecked,
        handCardRule = if (handMustPlay.isChecked) HandCardRuleOption.MUST_PLAY
        else HandCardRuleOption.FREE,
        sequenceMovesEnabled = sequenceSwitch.isChecked,
        wasteCardsPlayable = wasteSwitch.isChecked
    )
}
