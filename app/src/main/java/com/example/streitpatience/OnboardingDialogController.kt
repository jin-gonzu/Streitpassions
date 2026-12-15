package com.example.streitpatience

import android.app.Activity
import android.app.AlertDialog
import android.widget.ScrollView

/**
 * Onboarding-Dialog (Issue #39): beim allerersten App-Start einmalige Abfrage
 * der Hausregeln. Der Dialog zeigt alle fünf Hausregeln vorbelegt mit ihren
 * dokumentierten Standardwerten ([GameRules]).
 *
 * - „Übernehmen“: gewählte Regeln werden über [GameSettings] gespeichert und
 *   gelten als Standard für neue Partien (Startmenü-Start und Neustart).
 * - „Überspringen“: es bleibt bei den Standardregeln – [GameSettings.load]
 *   liefert ohne gespeicherte Werte genau diese Defaults.
 *
 * In beiden Fällen wird das Prefs-Flag `onboardingDone` ([GameStateStore])
 * gesetzt, damit der Dialog nie wieder erscheint. Laufende oder gespeicherte
 * Partien werden nicht berührt: Deren Regeln sind Teil des serialisierten
 * Spielzustands (Game.serialize, Issue #24), und der Dialog erscheint nur im
 * Startmenü ohne wiederhergestellte Partie.
 */
internal class OnboardingDialogController(
    private val activity: Activity,
    private val persistence: GameStateStore,
    private val settings: GameSettings
) {
    /**
     * Zeigt den Onboarding-Dialog, wenn das Onboarding noch nicht
     * durchgeführt wurde; sonst passiert nichts.
     */
    fun showIfNeeded() {
        if (persistence.isOnboardingDone()) return
        val controls = HouseRulesControls(activity, GameRules())
        AlertDialog.Builder(activity)
            .setTitle(R.string.onboarding_title)
            .setMessage(R.string.onboarding_message)
            .setView(ScrollView(activity).apply { addView(controls.root) })
            .setPositiveButton(R.string.onboarding_apply) { _, _ ->
                // Gewählte Regeln als Standard für neue Partien sichern
                settings.save(controls.selected())
                persistence.markOnboardingDone()
            }
            .setNegativeButton(R.string.onboarding_skip) { _, _ ->
                // Überspringen behält die dokumentierten Standardregeln
                persistence.markOnboardingDone()
            }
            // Nicht abbrechbar: Das Flag wird immer gesetzt, damit der
            // Dialog nicht versehentlich immer wieder erscheint.
            .setCancelable(false)
            .show()
    }
}
