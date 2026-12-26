package com.example.streitpatience

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout

/**
 * Onboarding-Dialog (Issue #39, Ablauf seit Issue #66 geändert): einmalige
 * Abfrage der Hausregeln – im neuen Design (Compose-Vorlage des Users, portiert auf
 * das klassische View-System, Layout `dialog_onboarding`): runde Karte auf
 * CardWhite, Kopf mit Terracotta-Icon-Kasten + Titel, die gemeinsamen
 * Hausregel-Zeilen ([HouseRulesControls]) sowie Button-Row und Fußzeile.
 *
 * Erscheint nicht mehr beim allerersten App-Start, sondern nach der ersten
 * Partie bei der Rückkehr ins Startmenü (Issue #66): Vorher zeigt
 * MainActivity.showRulesHintDialog() einen Hinweis, dessen Primaerbutton
 * diesen Dialog öffnet. Der Dialog ist abbrechbar: Abbrechen (Tippen neben
 * den Dialog/Zurück-Taste) behält die Standardregeln und markiert das
 * Onboarding als erledigt – es gibt nie wieder eine Abfrage.
 *
 * - „Standardregeln“: setzt alle Regeln im Dialog auf die dokumentierten
 *   Standardwerte ([GameRules]-Defaults) zurück, ohne zu schließen.
 * - „Loslegen“: die gewählten Regeln werden über [GameSettings] gespeichert
 *   und gelten als Standard für neue Partien (Startmenü-Start und Neustart).
 *
 * Mit „Loslegen“ (oder Abbrechen/Überspringen) wird das Prefs-Flag
 * `onboardingDone` ([GameStateStore]) gesetzt, damit der Dialog nie wieder
 * erscheint. Laufende oder gespeicherte Partien werden nicht berührt: Deren
 * Regeln sind Teil des serialisierten Spielzustands (Game.serialize,
 * Issue #24), und der Dialog erscheint nur im Startmenü ohne wiederhergestellte
 * Partie.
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

        val dialog = Dialog(activity)
        dialog.setContentView(R.layout.dialog_onboarding)
        dialog.setCancelable(true)
        // Abbrechen behält die Standardregeln und fragt nie wieder (Issue #66)
        dialog.setOnCancelListener { persistence.markOnboardingDone() }
        // Runde Karte: Dialog-Fenster transparent, Ecken macht das Layout
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        dialog.findViewById<LinearLayout>(R.id.onboarding_rules).addView(controls.root)
        dialog.findViewById<Button>(R.id.onboarding_btn_defaults).setOnClickListener {
            // Alle Regeln auf die dokumentierten Standardwerte zurücksetzen
            controls.apply(GameRules())
        }
        dialog.findViewById<Button>(R.id.onboarding_btn_start).setOnClickListener {
            // Gewählte Regeln als Standard für neue Partien sichern
            settings.save(controls.selected())
            persistence.markOnboardingDone()
            dialog.dismiss()
        }
        dialog.show()

        // Karte fast über die volle Breite; Höhe passt sich dem Inhalt an
        val width = (activity.resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Issue #43: Regelliste im ScrollView deckeln, Buttons sichtbar halten
        DialogScrollFix.apply(dialog, R.id.onboarding_scroll)
    }
}
