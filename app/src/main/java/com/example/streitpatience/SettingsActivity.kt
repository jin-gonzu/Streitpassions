package com.example.streitpatience

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Einstellungen: Anzeige & Darstellung (Layout, Kartenstil) und Sonstiges
 * (nur Debug: Log-Export). Hausregeln sind seit dem TopBar-Menü-Umbau nicht
 * mehr hier, sondern im Spiel über das Überlauf-Menü (⋮) erreichbar.
 *
 * Design: XML-Layout activity_settings.xml im Onboarding/Hausregeln-Stil
 * (CardWhite-Karte auf Filz, Segment-Pills fürs Layout, Switch-Zeile fürs
 * Kartenstil, Terrakotta-Buttonrow) – Zugriff per findViewById (AGENTS.md).
 */
class SettingsActivity : Activity() {

    private lateinit var layoutSettings: LayoutSettings
    private lateinit var cardStyleSwitch: Switch
    private lateinit var layoutOptions: List<Pair<TextView, LayoutMode>>
    private var selectedLayout: LayoutMode = LayoutMode.CLASSIC

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        layoutSettings = LayoutSettings(this)
        selectedLayout = layoutSettings.load()

        layoutOptions = listOf(
            findViewById<TextView>(R.id.settings_layout_classic) to LayoutMode.CLASSIC,
            findViewById<TextView>(R.id.settings_layout_zones) to LayoutMode.ZONES,
            findViewById<TextView>(R.id.settings_layout_extra) to LayoutMode.EXTRA,
            findViewById<TextView>(R.id.settings_layout_extra_vertical) to LayoutMode.EXTRA_VERTICAL
        )
        for ((view, mode) in layoutOptions) {
            view.setOnClickListener {
                selectedLayout = mode
                applyLayoutSelection()
            }
        }
        applyLayoutSelection()

        // Kartenstil-Zeile (house_rule_row wiederverwendet); nur Debug wählbar
        val cardStyleRow = findViewById<View>(R.id.settings_card_style_row)
        findViewById<TextView>(R.id.rule_name).setText(R.string.card_style_classic)
        findViewById<TextView>(R.id.rule_desc).setText(R.string.card_style_modern)
        cardStyleSwitch = findViewById(R.id.rule_switch)
        cardStyleSwitch.isChecked = BuildConfig.DEBUG && layoutSettings.loadCardStyle() == CardStyle.CLASSIC
        cardStyleSwitch.isEnabled = BuildConfig.DEBUG
        if (!BuildConfig.DEBUG) cardStyleRow.visibility = View.GONE

        if (BuildConfig.DEBUG) {
            findViewById<View>(R.id.settings_misc_section).visibility = View.VISIBLE
            findViewById<Button>(R.id.settings_debug_log).setOnClickListener { exportLog() }
        }

        findViewById<Button>(R.id.settings_save).setOnClickListener { saveAndFinish() }
        findViewById<Button>(R.id.settings_cancel).setOnClickListener { finish() }
    }

    /** Aktive Layout-Pille weiß (wie Startmenü-Segment), Rest transparent. */
    private fun applyLayoutSelection() {
        for ((view, mode) in layoutOptions) {
            val active = mode == selectedLayout
            view.background = if (active) {
                view.context.getDrawable(R.drawable.bg_menu_segment_active)
            } else null
            view.setTextColor(
                view.context.getColor(
                    if (active) R.color.onboarding_ink else R.color.onboarding_ink_soft
                )
            )
            view.paint.isFakeBoldText = active
        }
    }

    private fun exportLog() {
        val logText = GameLog.dump()
        if (logText.isEmpty()) {
            Toast.makeText(this, "Log ist leer", Toast.LENGTH_SHORT).show()
            return
        }
        val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, "Streitpatience Debug-Log")
            putExtra(android.content.Intent.EXTRA_TEXT, logText)
        }
        startActivity(android.content.Intent.createChooser(sendIntent, "Log exportieren"))
    }

    private fun saveAndFinish() {
        layoutSettings.save(selectedLayout)
        layoutSettings.saveCardStyle(
            if (BuildConfig.DEBUG && cardStyleSwitch.isChecked) CardStyle.CLASSIC
            else CardStyle.MODERN
        )
        finish()
    }
}
