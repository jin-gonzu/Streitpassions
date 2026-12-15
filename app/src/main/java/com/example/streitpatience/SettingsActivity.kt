package com.example.streitpatience

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * Einstellungen (Redesign): direkt auf dem Filz, XML-Layout
 * activity_settings.xml, Zugriff per findViewById (AGENTS.md).
 *
 * - Kopf: Zurück-Pfeil (finish()) + Titel + Herz-Icon.
 * - Layout: 2x2-Kacheln mit Mini-Skizze; Antippen speichert sofort
 *   ([LayoutSettings.save]) und setzt die aktive Kachel (weiß + Terrakotta-Rand + ✓).
 * - Kartenstil: Modern|Klassisch-Segment; Antippen speichert sofort
 *   ([LayoutSettings.saveCardStyle]). In Release und Debug wählbar.
 * - Debug-Log als Text-Link (nur Debug sichtbar).
 * Hausregeln sind seit dem TopBar-Menü-Umbau nicht mehr hier, sondern im
 * Spiel über das Überlauf-Menü (⋮) erreichbar.
 */
class SettingsActivity : Activity() {

    private lateinit var layoutSettings: LayoutSettings
    private var selectedLayout: LayoutMode = LayoutMode.CLASSIC

    /** Kachel, Name-TextView, Unterzeilen-TextView, Modus, Name-String-Res. */
    private data class LayoutTile(
        val root: View,
        val name: TextView,
        val sub: TextView,
        val mode: LayoutMode,
        val nameRes: Int
    )

    private lateinit var layoutTiles: List<LayoutTile>
    private lateinit var cardStyleOptions: List<Pair<TextView, CardStyle>>
    private var selectedCardStyle: CardStyle = CardStyle.MODERN

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        layoutSettings = LayoutSettings(this)
        selectedLayout = layoutSettings.load()
        selectedCardStyle = layoutSettings.loadCardStyle()

        layoutTiles = listOf(
            LayoutTile(
                findViewById(R.id.settings_layout_classic),
                findViewById(R.id.settings_layout_classic_name),
                (findViewById<View>(R.id.settings_layout_classic) as android.view.ViewGroup).getChildAt(2) as TextView,
                LayoutMode.CLASSIC, R.string.settings_layout_classic
            ),
            LayoutTile(
                findViewById(R.id.settings_layout_zones),
                findViewById(R.id.settings_layout_zones_name),
                (findViewById<View>(R.id.settings_layout_zones) as android.view.ViewGroup).getChildAt(2) as TextView,
                LayoutMode.ZONES, R.string.settings_layout_zones
            ),
            LayoutTile(
                findViewById(R.id.settings_layout_extra),
                findViewById(R.id.settings_layout_extra_name),
                (findViewById<View>(R.id.settings_layout_extra) as android.view.ViewGroup).getChildAt(2) as TextView,
                LayoutMode.EXTRA, R.string.settings_layout_extra
            ),
            LayoutTile(
                findViewById(R.id.settings_layout_extra_vertical),
                findViewById(R.id.settings_layout_extra_vertical_name),
                (findViewById<View>(R.id.settings_layout_extra_vertical) as android.view.ViewGroup).getChildAt(2) as TextView,
                LayoutMode.EXTRA_VERTICAL, R.string.settings_layout_extra_vertical
            )
        )
        for (tile in layoutTiles) {
            tile.root.setOnClickListener {
                selectedLayout = tile.mode
                layoutSettings.save(tile.mode)   // sofort übernehmen
                applyLayoutSelection()
            }
        }
        applyLayoutSelection()

        cardStyleOptions = listOf(
            findViewById<TextView>(R.id.settings_card_modern) to CardStyle.MODERN,
            findViewById<TextView>(R.id.settings_card_classic) to CardStyle.CLASSIC
        )
        for ((view, style) in cardStyleOptions) {
            view.setOnClickListener {
                selectedCardStyle = style
                layoutSettings.saveCardStyle(style)   // sofort übernehmen
                applyCardStyleSelection()
            }
        }
        applyCardStyleSelection()

        findViewById<View>(R.id.settings_back).setOnClickListener { finish() }

        if (BuildConfig.DEBUG) {
            findViewById<View>(R.id.settings_misc_section).visibility = View.VISIBLE
            val debugLink = findViewById<TextView>(R.id.settings_debug_log)
            debugLink.paintFlags = debugLink.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            debugLink.setOnClickListener { exportLog() }
        }
    }

    /** Aktive Kachel: weiß + Terrakotta-Rand + Elevation + ✓ (Terrakotta); Rest heller Kasten. */
    private fun applyLayoutSelection() {
        val ink = ContextCompat.getColor(this, R.color.onboarding_ink)
        val inkSoft = ContextCompat.getColor(this, R.color.onboarding_ink_soft)
        val terracotta = ContextCompat.getColor(this, R.color.onboarding_terracotta)
        for (tile in layoutTiles) {
            val active = tile.mode == selectedLayout
            tile.root.background = ContextCompat.getDrawable(
                this, if (active) R.drawable.bg_settings_tile_active else R.drawable.bg_settings_tile
            )
            tile.root.elevation = if (active) 4f * resources.displayMetrics.density else 0f
            tile.name.text = if (active) labelWithCheck(tile.nameRes, terracotta) else getString(tile.nameRes)
            tile.name.setTextColor(
                if (active) ContextCompat.getColor(this, R.color.onboarding_ink) else 0xE6FFFFFF.toInt()
            )
            tile.sub.setTextColor(
                if (active) ContextCompat.getColor(this, R.color.onboarding_ink_soft) else 0x8CFFFFFF.toInt()
            )
        }
    }


    /** Name + " ✓" mit Terrakotta-Haken (aktive Layout-Kachel). */
    private fun labelWithCheck(nameRes: Int, terracotta: Int): CharSequence {
        val label = getString(nameRes)
        val spanned = android.text.SpannableStringBuilder(label + " ✓")
        spanned.setSpan(
            android.text.style.ForegroundColorSpan(terracotta),
            label.length, spanned.length,
            android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return spanned
    }

    /** Aktive Kartenstil-Pille: Terrakotta mit weißem Text; inaktiv transparent. */
    private fun applyCardStyleSelection() {
        for ((view, style) in cardStyleOptions) {
            val active = style == selectedCardStyle
            view.background = if (active) ContextCompat.getDrawable(this, R.drawable.bg_menu_segment_active) else null
            view.setTextColor(
                if (active) ContextCompat.getColor(this, R.color.onboarding_ink) else 0xCCFFFFFF.toInt()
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
}
