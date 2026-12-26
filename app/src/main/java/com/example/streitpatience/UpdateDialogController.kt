package com.example.streitpatience

import android.app.Activity
import android.app.AlertDialog
import android.widget.ProgressBar
import com.example.streitpatience.update.ReleaseInfo
import com.example.streitpatience.update.UpdateManager
import java.io.File

/**
 * Update-Dialog-Handling der MainActivity (ausgelagert): beobachtete
 * UpdateManager-Zustände werden in die passenden Dialoge übersetzt
 * (Prüfen, Verfügbar, Download-Fortschritt, Installationsbereit,
 * Fehler). Der von Nutzer geschlossene Download-Dialog bleibt zu,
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
    private var currentDialog: AlertDialog? = null
    private var downloadDialog: AlertDialog? = null
    private var downloadProgressBar: ProgressBar? = null
    private var downloadDismissed = false

    /** Reagiert auf einen UpdateManager-Zustand (aus dem StateFlow-Kollektor). */
    fun handle(state: UpdateManager.UiState) {
        if (state !is UpdateManager.UiState.Downloading) {
            dismissAll()
        }

        when (state) {
            is UpdateManager.UiState.Idle -> {
                // Nichts zu tun
            }
            is UpdateManager.UiState.Checking -> {
                showCheckingDialog()
            }
            is UpdateManager.UiState.Available -> {
                showUpdateAvailableDialog(state.info)
            }
            is UpdateManager.UiState.Downloading -> {
                showDownloadProgressDialog(state.progress)
            }
            is UpdateManager.UiState.ReadyToInstall -> {
                showInstallDialog(state.file)
            }
            is UpdateManager.UiState.Error -> {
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

    private fun showCheckingDialog() {
        currentDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.app_name)
            .setMessage(activity.getString(R.string.update_checking))
            .setCancelable(true)
            .setOnCancelListener { updateManager.dismiss() }
            .setNegativeButton(R.string.update_close) { dialog, _ ->
                updateManager.dismiss()
                dialog.dismiss()
            }
            .create()
        currentDialog?.show()
    }

    private fun showUpdateAvailableDialog(info: ReleaseInfo) {
        val message = activity.getString(R.string.update_available, info.versionName) +
            "\n\n" + activity.getString(R.string.update_source_hint)
        currentDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.app_name)
            .setMessage(message)
            .setPositiveButton(R.string.update_install) { dialog, _ ->
                updateManager.startDownload(info)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.update_later) { dialog, _ ->
                updateManager.dismiss()
                dialog.dismiss()
            }
            .setCancelable(true)
            .setOnCancelListener { updateManager.dismiss() }
            .create()
        currentDialog?.show()
    }

    private fun showDownloadProgressDialog(progress: Int) {
        // Vom Nutzer geschlossener Dialog bleibt zu, solange der Download läuft
        if (downloadDismissed) return
        // Bestehenden Dialog aktualisieren statt neu erzeugen (kein Flackern)
        val existing = downloadDialog
        if (existing?.isShowing == true) {
            existing.setMessage(activity.getString(R.string.update_download, progress))
            downloadProgressBar?.progress = progress
            return
        }
        downloadProgressBar = ProgressBar(activity).apply {
            max = 100
            this.progress = progress
        }
        downloadDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.app_name)
            .setMessage(activity.getString(R.string.update_download, progress))
            .setView(downloadProgressBar)
            .setCancelable(true)
            .setOnCancelListener { downloadDismissed = true }
            .setNegativeButton(R.string.update_close) { dialog, _ ->
                downloadDismissed = true
                dialog.dismiss()
            }
            .create()
        downloadDialog?.show()
    }

    private fun showInstallDialog(file: File) {
        currentDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.app_name)
            .setMessage(activity.getString(R.string.update_ready) +
                "\n\n" + activity.getString(R.string.update_source_hint))
            .setPositiveButton(R.string.update_install) { dialog, _ ->
                updateManager.install(file)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.update_later) { dialog, _ ->
                updateManager.dismiss()
                dialog.dismiss()
            }
            .setCancelable(true)
            .setOnCancelListener { updateManager.dismiss() }
            .create()
        currentDialog?.show()
    }

    private fun showErrorDialog(message: String) {
        currentDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.app_name)
            .setMessage(message)
            .setPositiveButton(R.string.update_close) { dialog, _ ->
                updateManager.dismiss()
                dialog.dismiss()
            }
            .setCancelable(false)
            .create()
        currentDialog?.show()
    }
}
