package com.example.streitpatience

import android.app.Activity
import android.graphics.Color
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
 * Einstellungen (Issue #39: in logische Abschnitte gruppiert):
 * Hausregeln (Stopp-Regel, Zugpriorisierung, Handkarten-Regel, Kartenfolgen,
 * Waste-Spielen), Anzeige & Darstellung (Layout, Kartenstil) und Sonstiges
 * (nur Debug: Log-Export). Die Auswahl wird über GameSettings in
 * SharedPreferences gespeichert und in MainActivity.onResume() auf das
 * laufende Spiel angewendet.
 */
class SettingsActivity : Activity() {

    private lateinit var settings: GameSettings
    private lateinit var layoutSettings: LayoutSettings
    private lateinit var houseRules: HouseRulesControls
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

        // Hausregeln: gemeinsame Controls (Issue #39, auch im Onboarding-Dialog)
        houseRules = HouseRulesControls(this, rules)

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

        /** Abschnitts-Überschrift (Issue #39): deutlich über den Optionen. */
        fun sectionHeading(textRes: Int) = TextView(this).apply {
            text = getString(textRes)
            textSize = 18f
            setTextColor(Color.rgb(24, 92, 60))
            setPadding(0, padding(24), 0, padding(8))
        }

        /** Feine Trennlinie zwischen zwei Abschnitten (Issue #39). */
        fun divider() = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, padding(1)
            )
            setBackgroundColor(Color.rgb(200, 200, 200))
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
            // Abschnitt: Hausregeln (Issue #39)
            addView(sectionHeading(R.string.settings_section_house_rules))
            addView(divider())
            addView(houseRules.root)
            // Abschnitt: Anzeige & Darstellung (Issue #39)
            addView(sectionHeading(R.string.settings_section_display))
            addView(divider())
            addView(heading(R.string.settings_layout_title))
            addView(description(R.string.settings_layout_subtitle))
            addView(layoutGroup)
            addView(heading(R.string.settings_card_style_title))
            addView(cardStyleSwitch)
            addView(description(R.string.card_style_modern))
            addView(buttonRow)
            // Abschnitt: Sonstiges (Issue #39; nur Debug sichtbar)
            if (BuildConfig.DEBUG) {
                addView(sectionHeading(R.string.settings_section_misc))
                addView(divider())
                addView(debugSection)
            }
        }

        setContentView(ScrollView(this).apply { addView(content) })
    }

    private fun saveAndFinish() {
        settings.save(houseRules.selected())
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
