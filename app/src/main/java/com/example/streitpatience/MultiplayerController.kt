package com.example.streitpatience

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import com.example.streitpatience.multiplayer.MultiplayerManager

/**
 * Bluetooth-Koordination der MainActivity (ausgelagert): klärt die
 * Voraussetzungen (BLUETOOTH_CONNECT-Berechtigung, eingeschaltetes
 * Bluetooth), behandelt die Ergebnisse der Berechtigungs- und
 * Aktivierungs-Anfragen, zeigt die Geräteauswahl sowie die
 * Verbindungs-/Fehler-Dialoge und beendet Sitzungen sauber.
 *
 * Die Verdrahtung zwischen Verbindung und Spielzustand (Synchronisation,
 * Neustart, localPlayer auf den Layout-Views) bleibt über den
 * MultiplayerManager und die beiden Callbacks in der MainActivity.
 */
internal class MultiplayerController(
    private val activity: Activity,
    private val manager: MultiplayerManager,
    /** Verbindungsfehler: localPlayer auf den primären Layout-Views zurücksetzen (wie bisher). */
    private val onError: () -> Unit,
    /** Sitzung beendet: localPlayer auf allen Layout-Views zurücksetzen. */
    private val onSessionEnd: () -> Unit
) {
    private var mpDialog: AlertDialog? = null

    // Ausstehende Aktion nach Berechtigungs-/Bluetooth-Anfrage
    private var pendingBtAction = BT_ACTION_NONE

    /** Als Host auf einen Gast warten (Menü-Button "Host"). */
    fun startHosting() {
        if (bluetoothPreconditionsOk(BT_ACTION_HOST)) manager.startHosting()
    }

    /** Als Gast mit einem gekoppelten Gerät verbinden (Menü-Button "Beitreten"). */
    fun startJoin() {
        if (bluetoothPreconditionsOk(BT_ACTION_JOIN)) showDevicePicker()
    }

    fun onRequestPermissionsResult(requestCode: Int, grantResults: IntArray) {
        if (requestCode != REQUEST_BT_PERMISSION) return
        val action = pendingBtAction
        pendingBtAction = BT_ACTION_NONE
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            when (action) {
                BT_ACTION_HOST -> startHosting()
                BT_ACTION_JOIN -> startJoin()
            }
        } else {
            showMpErrorDialog(activity.getString(R.string.mp_error_permission))
        }
    }

    /**
     * Behandelt das Ergebnis der "Bluetooth aktivieren"-Anfrage.
     * @return true, wenn das Ergebnis hier verarbeitet wurde (sonst super.onActivityResult aufrufen)
     */
    fun onActivityResult(requestCode: Int, resultCode: Int): Boolean {
        if (requestCode != REQUEST_ENABLE_BT) return false
        val action = pendingBtAction
        pendingBtAction = BT_ACTION_NONE
        if (resultCode == Activity.RESULT_OK) {
            when (action) {
                BT_ACTION_HOST -> startHosting()
                BT_ACTION_JOIN -> startJoin()
            }
        } else {
            showMpErrorDialog(activity.getString(R.string.mp_error_bt_off))
        }
        return true
    }

    /** Beendet eine laufende Bluetooth-Partie und kehrt in den lokalen Modus zurück. */
    fun endSession() {
        manager.stop()
        onSessionEnd()
    }

    /** Stoppt die Verbindung und räumt den Dialog ab (onDestroy). */
    fun destroy() {
        manager.stop()
        mpDialog?.dismiss()
        mpDialog = null
    }

    /** Prüft Bluetooth-Voraussetzungen; fragt Berechtigung/Einschalten bei Bedarf nach. */
    @SuppressLint("MissingPermission")
    private fun bluetoothPreconditionsOk(action: Int): Boolean {
        if (!manager.hasBluetooth) {
            showMpErrorDialog(activity.getString(R.string.mp_error_no_bluetooth))
            return false
        }
        if (!manager.hasConnectPermission()) {
            pendingBtAction = action
            activity.requestPermissions(
                arrayOf(manager.connectPermission()),
                REQUEST_BT_PERMISSION
            )
            return false
        }
        if (!manager.isBluetoothEnabled) {
            pendingBtAction = action
            activity.startActivityForResult(
                Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),
                REQUEST_ENABLE_BT
            )
            return false
        }
        return true
    }

    /** Auswahl eines gekoppelten Geräts für den Gast-Modus. */
    @SuppressLint("MissingPermission")
    private fun showDevicePicker() {
        val devices = manager.bondedDevices()
        if (devices.isEmpty()) {
            showMpErrorDialog(activity.getString(R.string.mp_error_no_devices))
            return
        }
        val names = devices.map { it.name?.ifBlank { null } ?: it.address }.toTypedArray()
        mpDialog?.dismiss()
        mpDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.mp_pick_device)
            .setItems(names) { _, which -> manager.join(devices[which]) }
            .setNegativeButton(R.string.update_close, null)
            .create()
        mpDialog?.show()
    }

    /** Dialoge zum Verbindungsfortschritt; Spiel läuft ohne Dialog weiter. */
    fun handleState(state: MultiplayerManager.UiState) {
        mpDialog?.dismiss()
        mpDialog = null
        when (state) {
            is MultiplayerManager.UiState.Idle -> Unit
            is MultiplayerManager.UiState.Hosting -> {
                mpDialog = AlertDialog.Builder(activity)
                    .setTitle(R.string.mp_title)
                    .setMessage(activity.getString(R.string.mp_hosting))
                    .setPositiveButton(R.string.update_close) { dialog, _ ->
                        manager.stop()
                        dialog.dismiss()
                    }
                    .setCancelable(false)
                    .create()
                mpDialog?.show()
            }
            is MultiplayerManager.UiState.Connecting -> {
                mpDialog = AlertDialog.Builder(activity)
                    .setTitle(R.string.mp_title)
                    .setMessage(activity.getString(R.string.mp_connecting, state.deviceName))
                    .setPositiveButton(R.string.update_close) { dialog, _ ->
                        manager.stop()
                        dialog.dismiss()
                    }
                    .setCancelable(false)
                    .create()
                mpDialog?.show()
            }
            is MultiplayerManager.UiState.Playing -> {
                Toast.makeText(
                    activity,
                    activity.getString(R.string.mp_connected_toast, state.peerName),
                    Toast.LENGTH_SHORT
                ).show()
            }
            is MultiplayerManager.UiState.Error -> {
                onError()
                mpDialog = AlertDialog.Builder(activity)
                    .setTitle(R.string.mp_title)
                    .setMessage(state.message)
                    .setPositiveButton(R.string.update_close) { dialog, _ ->
                        manager.stop()
                        dialog.dismiss()
                    }
                    .setCancelable(false)
                    .create()
                mpDialog?.show()
            }
        }
    }

    /** Fehlerdialog für Bluetooth (unabhängig von den Update-Dialogen). */
    private fun showMpErrorDialog(message: String) {
        mpDialog?.dismiss()
        mpDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.mp_title)
            .setMessage(message)
            .setPositiveButton(R.string.update_close) { dialog, _ -> dialog.dismiss() }
            .setCancelable(false)
            .create()
        mpDialog?.show()
    }

    companion object {
        private const val BT_ACTION_NONE = 0
        private const val BT_ACTION_HOST = 1
        private const val BT_ACTION_JOIN = 2
        private const val REQUEST_BT_PERMISSION = 4001
        private const val REQUEST_ENABLE_BT = 4002
    }
}
