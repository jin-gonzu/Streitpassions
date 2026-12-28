package com.example.streitpatience

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/**
 * Gemeinsame Hausregel-Auswahl (Issue #39): baut die konfigurierbaren
 * Hausregeln als einheitliche Switch-Zeilen auf – einmal für den
 * Hausregeln-Dialog im Spiel ([MainActivity.showHouseRulesDialog]) und
 * einmal für den Onboarding-Dialog beim ersten App-Start
 * ([OnboardingDialogController]). (Die SettingsActivity zeigt seit dem
 * Menü-Umbau keine Hausregeln mehr.)
 *
 * Zeilen-Design (Compose-Vorlage des Users, auf das klassische View-System
 * portiert, Layout `house_rule_row`): Regel-Name fett, darunter eine
 * umbrechende Beschreibung, rechts der Switch (grüner Track an,
 * warmgrauer Track aus); zwischen den Zeilen feine Trennlinien.
 *
 * Vorbelegt mit [initial] (im Onboarding: dokumentierte Standardregeln
 * [GameRules]); [selected] liest die aktuelle Auswahl wieder als
 * [GameRules] aus, [apply] setzt alle Regeln auf einen Stand (z. B.
 * „Standardregeln“-Button im Onboarding). Über [onChanged] kann jede
 * Änderung sofort gemeldet werden (Hausregeln-Dialog im Spiel speichert
 * direkt mit; null = keine automatische Weitergabe, z. B. Onboarding).
 */
internal class HouseRulesControls(
    context: Context,
    initial: GameRules,
    private val onChanged: ((GameRules) -> Unit)? = null
) {
    private val stoppSwitch: Switch
    private val handSwitch: Switch
    private val sequenceSwitch: Switch
    private val wasteSwitch: Switch
    private val autoRevealSwitch: Switch

    /** Fertig aufgebaute View-Hierarchie aller Hausregel-Zeilen. */
    val root: LinearLayout

    init {
        val inflater = LayoutInflater.from(context)
        root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        /**
         * Baut eine Regel-Zeile aus dem gemeinsamen Layout: Name,
         * umbrechende Beschreibung und Switch.
         */
        fun row(nameRes: Int, descriptionRes: Int, checked: Boolean): Switch {
            val row = inflater.inflate(R.layout.house_rule_row, root, false) as LinearLayout
            row.findViewById<TextView>(R.id.rule_name).text = context.getString(nameRes)
            row.findViewById<TextView>(R.id.rule_desc).text = context.getString(descriptionRes)
            val switch = row.findViewById<Switch>(R.id.rule_switch)
            switch.isChecked = checked
            // Ganze Zeile klickbar: Tap auf Name/Beschreibung/Freiraum toggelt
            // den Switch. Ein direkter Tap auf den Switch wird von diesem
            // konsumiert und löst den Zeilen-Listener nicht zusätzlich aus.
            row.setOnClickListener { switch.toggle() }
            // Der Switch trägt keinen eigenen Text mehr – Name als Label nachreichen
            switch.contentDescription = context.getString(nameRes)
            // Änderung sofort melden (z. B. Hausregeln-Dialog: direkt speichern)
            switch.setOnCheckedChangeListener { _, _ -> onChanged?.invoke(selected()) }
            root.addView(row)
            return switch
        }

        /** Feine Trennlinie zwischen zwei Regel-Zeilen. */
        fun divider() {
            root.addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1
                )
                setBackgroundResource(R.color.onboarding_divider)
            })
        }

        // Stopp-Regel und Kartenfolgen sind im AN-Zustand die klassischen
        // Vollregeln; Waste-Spielen im AN-Zustand die Hausregel des PO.
        stoppSwitch = row(
            R.string.settings_stopp_rule, R.string.settings_stopp_desc,
            checked = initial.stoppRuleEnabled
        )
        divider()
        handSwitch = row(
            R.string.settings_hand_title, R.string.settings_hand_must_play,
            checked = initial.handCardRule == HandCardRuleOption.MUST_PLAY
        )
        divider()
        sequenceSwitch = row(
            R.string.settings_sequence_moves, R.string.settings_sequence_desc,
            checked = initial.sequenceMovesEnabled
        )
        divider()
        wasteSwitch = row(
            R.string.settings_waste_cards, R.string.settings_waste_desc,
            checked = initial.wasteCardsPlayable
        )
        divider()
        // Auto-Aufdeckung im AN-Zustand = bisheriges Verhalten (Vollregeln:
        // die nächste 13er-Karte wird nach jedem Zug vom Stapel aufgedeckt)
        autoRevealSwitch = row(
            R.string.settings_auto_reveal_reserve, R.string.settings_auto_reveal_desc,
            checked = initial.autoRevealReserveTop
        )
    }

    /** Aktuell gewählte Hausregeln. */
    fun selected(): GameRules = GameRules(
        stoppRuleEnabled = stoppSwitch.isChecked,
        handCardRule = if (handSwitch.isChecked) HandCardRuleOption.MUST_PLAY
        else HandCardRuleOption.FREE,
        sequenceMovesEnabled = sequenceSwitch.isChecked,
        wasteCardsPlayable = wasteSwitch.isChecked,
        autoRevealReserveTop = autoRevealSwitch.isChecked
    )

    /** Setzt alle Regeln auf [rules] (z. B. dokumentierte Standardregeln). */
    fun apply(rules: GameRules) {
        stoppSwitch.isChecked = rules.stoppRuleEnabled
        handSwitch.isChecked = rules.handCardRule == HandCardRuleOption.MUST_PLAY
        sequenceSwitch.isChecked = rules.sequenceMovesEnabled
        wasteSwitch.isChecked = rules.wasteCardsPlayable
        autoRevealSwitch.isChecked = rules.autoRevealReserveTop
    }
}
