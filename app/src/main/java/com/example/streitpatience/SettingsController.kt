package com.example.streitpatience

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * Inhalt der Einstellungs-Karte (`settings_content.xml`, eingesetzt in die
 * gemeinsame Dialog-Karte dialog_card.xml, geöffnet über dem Spiel wie der
 * Hausregeln-Dialog). XML-View-basiert, Zugriff per findViewById (AGENTS.md).
 *
 * - Kopf (Zurück-Pfeil, Titel, Herz-Icon) liefert die Dialog-Karte.
 * - Layout: 2x2-Kacheln mit Mini-Skizze; Antippen speichert sofort
 *   ([LayoutSettings.save]) und meldet [onLayoutChanged] (sofortiges
 *   Umschalten des Spielfelds), aktive Kachel weiß + Terrakotta-Rand + ✓.
 * - Kartenstil: Modern|Klassisch-Segment; Antippen speichert sofort und
 *   meldet [onCardStyleChanged].
 * - KI-Tempo: Schnell|Normal|Langsam-Segment; Antippen speichert sofort
 *   und meldet [onAiSpeedChanged].
 * - Hilfe-Switch: speichert sofort und meldet [onMoveHintsChanged].
 * - Debug-Log als Text-Link (nur Debug sichtbar).
 */
internal class SettingsController(
    private val context: Context,
    root: View,
    private val onLayoutChanged: (LayoutMode) -> Unit,
    private val onCardStyleChanged: (CardStyle) -> Unit,
    private val onMoveHintsChanged: (Boolean) -> Unit,
    private val onAiSpeedChanged: (AiSpeed) -> Unit
) {

    private val layoutSettings = LayoutSettings(context)
    private var selectedLayout: LayoutMode = layoutSettings.load()
    private var selectedCardStyle: CardStyle = layoutSettings.loadCardStyle()

    /** Kachel, Name-TextView, Unterzeilen-TextView, Modus, Name-String-Res. */
    private data class LayoutTile(
        val root: View,
        val name: TextView,
        val sub: TextView,
        val mode: LayoutMode,
        val nameRes: Int
    )

    private val layoutTiles: List<LayoutTile>
    private val cardStyleOptions: List<Pair<TextView, CardStyle>>
    private val aiSpeedOptions: List<Pair<TextView, AiSpeed>>
    private var selectedAiSpeed: AiSpeed = layoutSettings.loadAiSpeed()

    init {
        layoutTiles = listOf(
            tile(root, R.id.settings_layout_classic, R.id.settings_layout_classic_name, LayoutMode.CLASSIC, R.string.settings_layout_classic),
            tile(root, R.id.settings_layout_zones, R.id.settings_layout_zones_name, LayoutMode.ZONES, R.string.settings_layout_zones),
            tile(root, R.id.settings_layout_extra, R.id.settings_layout_extra_name, LayoutMode.EXTRA, R.string.settings_layout_extra),
            tile(root, R.id.settings_layout_extra_vertical, R.id.settings_layout_extra_vertical_name, LayoutMode.EXTRA_VERTICAL, R.string.settings_layout_extra_vertical)
        )
        for (tile in layoutTiles) {
            tile.root.setOnClickListener {
                selectedLayout = tile.mode
                layoutSettings.save(tile.mode)   // sofort übernehmen
                applyLayoutSelection()
                onLayoutChanged(tile.mode)
            }
        }
        applyLayoutSelection()

        cardStyleOptions = listOf(
            root.findViewById<TextView>(R.id.settings_card_modern) to CardStyle.MODERN,
            root.findViewById<TextView>(R.id.settings_card_classic) to CardStyle.CLASSIC
        )
        for ((view, style) in cardStyleOptions) {
            view.setOnClickListener {
                selectedCardStyle = style
                layoutSettings.saveCardStyle(style)   // sofort übernehmen
                applyCardStyleSelection()
                onCardStyleChanged(style)
            }
        }
        applyCardStyleSelection()

        aiSpeedOptions = listOf(
            root.findViewById<TextView>(R.id.settings_ai_speed_fast) to AiSpeed.FAST,
            root.findViewById<TextView>(R.id.settings_ai_speed_normal) to AiSpeed.NORMAL,
            root.findViewById<TextView>(R.id.settings_ai_speed_slow) to AiSpeed.SLOW
        )
        for ((view, speed) in aiSpeedOptions) {
            view.setOnClickListener {
                selectedAiSpeed = speed
                layoutSettings.saveAiSpeed(speed)   // sofort übernehmen
                applyAiSpeedSelection()
                onAiSpeedChanged(speed)
            }
        }
        applyAiSpeedSelection()

        val hintSwitch = root.findViewById<android.widget.Switch>(R.id.settings_hint_switch)
        hintSwitch.isChecked = layoutSettings.loadMoveHints()
        // Label nachreichen wie bei den Hausregel-Switches (HouseRulesControls)
        hintSwitch.contentDescription = context.getString(R.string.settings_hint_title)
        hintSwitch.setOnCheckedChangeListener { _, checked ->
            layoutSettings.saveMoveHints(checked)   // sofort übernehmen
            onMoveHintsChanged(checked)
        }

        if (BuildConfig.DEBUG) {
            root.findViewById<View>(R.id.settings_misc_section).visibility = View.VISIBLE
            val debugLink = root.findViewById<TextView>(R.id.settings_debug_log)
            debugLink.paintFlags = debugLink.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            debugLink.setOnClickListener { exportLog() }
        }
    }

    private fun tile(root: View, id: Int, nameId: Int, mode: LayoutMode, nameRes: Int): LayoutTile {
        val kachel = root.findViewById<View>(id) as ViewGroup
        return LayoutTile(
            kachel,
            root.findViewById(nameId),
            kachel.getChildAt(2) as TextView,
            mode, nameRes
        )
    }

    /** Aktive Kachel: weiß + Terrakotta-Rand + Elevation + ✓ (Terrakotta); Rest heller Kasten. */
    private fun applyLayoutSelection() {
        val ink = ContextCompat.getColor(context, R.color.onboarding_ink)
        val inkSoft = ContextCompat.getColor(context, R.color.onboarding_ink_soft)
        val terracotta = ContextCompat.getColor(context, R.color.onboarding_terracotta)
        for (tile in layoutTiles) {
            val active = tile.mode == selectedLayout
            tile.root.background = ContextCompat.getDrawable(
                context, if (active) R.drawable.bg_settings_tile_active else R.drawable.bg_settings_tile
            )
            tile.root.elevation = if (active) 4f * context.resources.displayMetrics.density else 0f
            tile.name.text = if (active) labelWithCheck(tile.nameRes, terracotta) else context.getString(tile.nameRes)
            tile.name.setTextColor(ink)
            tile.sub.setTextColor(inkSoft)
        }
    }

    /** Name + " ✓" mit Terrakotta-Haken (aktive Layout-Kachel). */
    private fun labelWithCheck(nameRes: Int, terracotta: Int): CharSequence {
        val label = context.getString(nameRes)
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
        val inkSoft = ContextCompat.getColor(context, R.color.onboarding_ink_soft)
        for ((view, style) in cardStyleOptions) {
            val active = style == selectedCardStyle
            view.background = if (active) ContextCompat.getDrawable(context, R.drawable.bg_cardstyle_pill_active) else null
            view.setTextColor(if (active) 0xFFFFFFFF.toInt() else inkSoft)
            view.paint.isFakeBoldText = active
        }
    }

    /** Aktive KI-Speed-Pille: Terrakotta mit weißem Text; inaktiv transparent. */
    private fun applyAiSpeedSelection() {
        val inkSoft = ContextCompat.getColor(context, R.color.onboarding_ink_soft)
        for ((view, speed) in aiSpeedOptions) {
            val active = speed == selectedAiSpeed
            view.background = if (active) ContextCompat.getDrawable(context, R.drawable.bg_cardstyle_pill_active) else null
            view.setTextColor(if (active) 0xFFFFFFFF.toInt() else inkSoft)
            view.paint.isFakeBoldText = active
        }
    }

    private fun exportLog() {
        val logText = GameLog.dump()
        if (logText.isEmpty()) {
            Toast.makeText(context, "Log ist leer", Toast.LENGTH_SHORT).show()
            return
        }
        val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, "Streitpatience Debug-Log")
            putExtra(android.content.Intent.EXTRA_TEXT, logText)
        }
        context.startActivity(android.content.Intent.createChooser(sendIntent, "Log exportieren")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
