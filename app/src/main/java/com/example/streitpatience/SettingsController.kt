package com.example.streitpatience

import android.content.Context
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * Inhalt der Einstellungs-Karte (`settings_content.xml`, eingesetzt in die
 * gemeinsame Dialog-Karte dialog_card.xml, geöffnet über dem Spiel wie der
 * Hausregeln-Dialog). XML-View-basiert, Zugriff per findViewById (AGENTS.md).
 *
 * - Kopf (Zurück-Pfeil, Titel, Herz-Icon) liefert die Dialog-Karte.
 * - Kartenstil: Modern|Klassisch-Segment; Antippen speichert sofort und
 *   meldet [onCardStyleChanged].
 * - KI-Tempo: Schnell|Normal|Langsam-Segment; Antippen speichert sofort
 *   und meldet [onAiSpeedChanged].
 * - Hilfe-Switch: speichert sofort und meldet [onMoveHintsChanged].
 * - Debug-Log als Text-Link (nur Debug sichtbar).
 * - Debug-Switch „Drop-Zonen beim Ziehen“ (Issue #82, nur Debug sichtbar,
 *   Sichtbarkeit wie der Debug-Log über die Sektion settings_misc_section):
 *   speichert sofort und meldet [onDebugDropZonesChanged].
 *
 * Issue #71: Die Layout-Auswahl (2x2-Kacheln) ist vorerst aus dem UI
 * entfernt – es gilt nur noch das klassische Layout. Die Layout-Klassen
 * bleiben im Code, die komplette Entfernung folgt in einem gesonderten Issue.
 */
internal class SettingsController(
    private val context: Context,
    root: View,
    private val onCardStyleChanged: (CardStyle) -> Unit,
    private val onMoveHintsChanged: (Boolean) -> Unit,
    private val onDebugDropZonesChanged: (Boolean) -> Unit,
    private val onAiSpeedChanged: (AiSpeed) -> Unit
) {

    private val layoutSettings = LayoutSettings(context)
    private var selectedCardStyle: CardStyle = layoutSettings.loadCardStyle()

    private val cardStyleOptions: List<Pair<TextView, CardStyle>>
    private val aiSpeedOptions: List<Pair<TextView, AiSpeed>>
    private var selectedAiSpeed: AiSpeed = layoutSettings.loadAiSpeed()

    init {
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

            // Issue #82: Debug-Switch für das Drop-Zonen-Overlay (Sichtbarkeit
            // über die Sektion settings_misc_section wie der Debug-Log-Link)
            val debugDropZonesSwitch =
                root.findViewById<android.widget.Switch>(R.id.settings_debug_dropzones_switch)
            debugDropZonesSwitch.isChecked = layoutSettings.loadDebugDropZones()
            debugDropZonesSwitch.contentDescription =
                context.getString(R.string.settings_debug_dropzones_title)
            debugDropZonesSwitch.setOnCheckedChangeListener { _, checked ->
                layoutSettings.saveDebugDropZones(checked)   // sofort übernehmen
                onDebugDropZonesChanged(checked)
            }
        }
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
