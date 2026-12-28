package com.example.streitpatience

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import com.example.streitpatience.update.ReleaseInfo
import com.example.streitpatience.update.UpdateManager
import java.io.File

/**
 * Update-Dialog-Handling der MainActivity (ausgelagert): beobachtete
 * UpdateManager-Zustände werden in die passenden Dialoge übersetzt
 * (Verfügbar, Download-Fortschritt, Installationsbereit, Fehler).
 * Seit dem CardWhite-/Onboarding-Redesign sind das eigene
 * [Dialog]-Instanzen mit dialog_update.xml (runde Karte, Titel,
 * scrollbare Nachricht, Primary-/Secondary-Buttons) statt Stock-
 * AlertDialogs mit generischem app_name-Titel.
 * Beim Prüfen (Checking/Idle) wird kein Dialog geöffnet und nur der
 * eigene veraltete einfache Update-Dialog geschlossen; fremde Dialoge
 * (z. B. der Stopp- oder Klopfen-Dialog) bleiben dabei offen.
 * Der von Nutzer geschlossene Download-Dialog bleibt zu,
 * solange der Download läuft (kein Flackern/Wiederaufploppen).
 *
 * Dialoge außerhalb dieses Controllers (z. B. der Stopp-Dialog) werden
 * über [dismissOtherDialogs] mit geschlossen, wenn alle Update-Dialoge
 * weggeräumt werden (wie bisher über die gemeinsame currentDialog-Referenz).
 */
internal class UpdateDialogController(
    private val activity: Activity,
    private val updateManager: UpdateManager,
    /** Schließt Dialoge außerhalb dieses Controllers (z. B. den Stopp-Dialog). */
    private val dismissOtherDialogs: () -> Unit
) {
    private var currentDialog: Dialog? = null
    private var downloadDialog: Dialog? = null
    private var downloadProgressBar: ProgressBar? = null
    private var downloadDismissed = false

    /** Reagiert auf einen UpdateManager-Zustand (aus dem StateFlow-Kollektor). */
    fun handle(state: UpdateManager.UiState) {
        when (state) {
            is UpdateManager.UiState.Idle -> {
                // Nur eigene veraltete Update-Dialoge aufräumen,
                // fremde Dialoge (z. B. Klopfen) offen lassen.
                dismissCurrent()
            }
            is UpdateManager.UiState.Checking -> {
                // Kein Checking-Dialog: nur veraltete einfache
                // Update-Dialoge schließen (z. B. einen stehen
                // gebliebenen Available-Dialog nach erneuter Prüfung).
                dismissCurrent()
            }
            is UpdateManager.UiState.Available -> {
                dismissAll()
                showUpdateAvailableDialog(state.info)
            }
            is UpdateManager.UiState.Downloading -> {
                showDownloadProgressDialog(state.progress)
            }
            is UpdateManager.UiState.ReadyToInstall -> {
                dismissAll()
                showInstallDialog(state.file)
            }
            is UpdateManager.UiState.Error -> {
                dismissAll()
                showErrorDialog(state.message)
            }
        }
    }

    /** Entfernt alle Update-Dialoge, setzt den Download-Status zurück und
     *  schließt die fremden Dialoge (z. B. Stopp-Dialog). */
    fun dismissAll() {
        dismissCurrent()
        downloadDialog?.dismiss()
        downloadDialog = null
        downloadProgressBar = null
        downloadDismissed = false
        dismissOtherDialogs()
    }

    /** Schließt nur den aktuellen einfachen Update-Dialog (z. B. vor dem Stopp-Dialog). */
    fun dismissCurrent() {
        currentDialog?.dismiss()
        currentDialog = null
    }

    private fun showUpdateAvailableDialog(info: ReleaseInfo) {
        val message = activity.getString(R.string.update_available, info.versionName) +
            "\n\n" + activity.getString(R.string.update_source_hint)
        currentDialog = createUpdateDialog(
            titleRes = R.string.update_title_available,
            message = message,
            primaryTextRes = R.string.update_install,
            secondaryTextRes = R.string.update_later,
            onPrimary = { updateManager.startDownload(info) },
            onSecondary = { updateManager.dismiss() },
            onCancel = { updateManager.dismiss() }
        ).also { present(it) }
    }

    private fun showDownloadProgressDialog(progress: Int) {
        // Vom Nutzer geschlossener Dialog bleibt zu, solange der Download läuft
        if (downloadDismissed) return
        // Bestehenden Dialog aktualisieren statt neu erzeugen (kein Flackern)
        val existing = downloadDialog
        if (existing?.isShowing == true) {
            existing.findViewById<TextView>(R.id.update_message)?.text =
                activity.getString(R.string.update_download, progress)
            downloadProgressBar?.progress = progress
            return
        }
        val dialog = createUpdateDialog(
            titleRes = R.string.update_title_download,
            message = activity.getString(R.string.update_download, progress),
            // Primary-Button hat im Download-Dialog keine Aktion: outlined
            // „Schließen“ (wie bisher der Negative-Button des AlertDialogs).
            secondaryTextRes = R.string.update_close,
            withProgress = true,
            onSecondary = { downloadDismissed = true },
            onCancel = { downloadDismissed = true }
        )
        downloadProgressBar = dialog.findViewById(R.id.update_progress)
        downloadProgressBar?.progress = progress
        downloadDialog = dialog
        present(dialog)
    }

    private fun showInstallDialog(file: File) {
        currentDialog = createUpdateDialog(
            titleRes = R.string.update_title_ready,
            message = activity.getString(R.string.update_ready) +
                "\n\n" + activity.getString(R.string.update_source_hint),
            primaryTextRes = R.string.update_install,
            secondaryTextRes = R.string.update_later,
            onPrimary = { updateManager.install(file) },
            onSecondary = { updateManager.dismiss() },
            onCancel = { updateManager.dismiss() }
        ).also { present(it) }
    }

    private fun showErrorDialog(message: String) {
        currentDialog = createUpdateDialog(
            titleRes = R.string.update_title_error,
            message = message,
            primaryTextRes = R.string.update_close,
            onPrimary = { updateManager.dismiss() },
            onCancel = { updateManager.dismiss() }
        ).also { present(it) }
    }

    /**
     * Baut einen Update-Dialog im Onboarding-Design aus dialog_update.xml:
     * transparentes Fenster (runde Ecken macht das Layout), zustandsspezif-
     * ischer Titel, scrollbare Nachricht und Primary-/Secondary-Buttons.
     * Buttons ohne Text werden ausgeblendet (Error/Download haben nur einen).
     */
    private fun createUpdateDialog(
        titleRes: Int,
        message: String,
        primaryTextRes: Int? = null,
        secondaryTextRes: Int? = null,
        withProgress: Boolean = false,
        onPrimary: () -> Unit = {},
        onSecondary: () -> Unit = {},
        onCancel: () -> Unit = {}
    ): Dialog {
        val dialog = Dialog(activity)
        dialog.setContentView(R.layout.dialog_update)
        dialog.setCancelable(true)
        // Runde Karte: Dialog-Fenster transparent, Ecken macht das Layout
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setOnCancelListener { onCancel() }

        dialog.findViewById<TextView>(R.id.update_title).setText(titleRes)
        dialog.findViewById<TextView>(R.id.update_message).text = message

        // Horizontaler Fortschrittsbalken nur beim Download sichtbar
        val progressBar = dialog.findViewById<ProgressBar>(R.id.update_progress)
        progressBar.visibility = if (withProgress) View.VISIBLE else View.GONE

        configureButton(dialog, R.id.update_btn_primary, primaryTextRes, onPrimary)
        configureButton(dialog, R.id.update_btn_secondary, secondaryTextRes, onSecondary)
        return dialog
    }

    /** Setzt Text und Klick-Callback eines Dialog-Buttons; ohne Text
     *  wird der Button ausgeblendet. Wie bisher: Aktion zuerst,
     *  danach dialog.dismiss(). */
    private fun configureButton(
        dialog: Dialog,
        buttonId: Int,
        textRes: Int?,
        onClick: () -> Unit
    ) {
        val button = dialog.findViewById<Button>(buttonId)
        if (textRes == null) {
            button.visibility = View.GONE
            return
        }
        button.visibility = View.VISIBLE
        button.setText(textRes)
        button.setOnClickListener {
            onClick()
            dialog.dismiss()
        }
    }

    /** Zeigt den Dialog, setzt die Kartenbreite (92 %, wie Onboarding-Dialog)
     *  und deckelt die Höhe (Issue #43: Nachricht scrollt in update_scroll). */
    private fun present(dialog: Dialog) {
        dialog.show()
        val width = (activity.resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        DialogScrollFix.apply(dialog, R.id.update_scroll)
    }
}
