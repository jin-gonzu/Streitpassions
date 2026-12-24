package com.example.streitpatience

import android.app.Activity
import android.app.AlertDialog
import android.view.LayoutInflater
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Toast
import com.example.streitpatience.multiplayer.MultiplayerManager
import com.example.streitpatience.multiplayer.MultiplayerProtocol

/**
 * Multiplayer-Koordination der MainActivity (ausgelagert): zeigt den
 * Online-Dialog (Server-Adresse, Name, Raumcode, TLS) über den
 * Relay-Server (server/-Modul) – [startOnlineHost]/[startOnlineJoin] –,
 * die Verbindungs-/Fehler-Dialoge und beendet Sitzungen sauber.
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

    /** Online-Dialog im Host-Modus: Raumcode wird vorbelegt/erzeugt. */
    fun startOnlineHost() = showOnlineDialog(hostMode = true)

    /** Online-Dialog im Gast-Modus: Raumcode wird abgefragt. */
    fun startOnlineJoin() = showOnlineDialog(hostMode = false)

    /**
     * Online-Dialog: Server-Adresse, Anzeigename, Raumcode, TLS.
     * Host-Modus: leerer Raumcode wird zufällig vorbelegt („Raum erstellen“).
     * Eingaben werden in [OnlineSettings] persistiert.
     */
    private fun showOnlineDialog(hostMode: Boolean) {
        val settings = OnlineSettings(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_online, null)
        val serverInput = view.findViewById<EditText>(R.id.online_server)
        val nameInput = view.findViewById<EditText>(R.id.online_name)
        val roomInput = view.findViewById<EditText>(R.id.online_room)
        val tlsBox = view.findViewById<CheckBox>(R.id.online_tls)
        serverInput.setText(settings.loadServer())
        nameInput.setText(settings.loadName())
        tlsBox.isChecked = settings.loadTls()
        if (hostMode) roomInput.setText(MultiplayerProtocol.randomRoomCode())

        mpDialog?.dismiss()
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.mp_online_title)
            .setView(view)
            .setPositiveButton(
                if (hostMode) R.string.mp_online_create else R.string.mp_online_join_button,
                null // Listener kommt nach dem Show, damit der Dialog bei Fehleingabe offen bleibt
            )
            .setNegativeButton(R.string.update_close, null)
            .setCancelable(false)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val server = OnlineSettings.parseServerAddress(serverInput.text.toString())
                if (server == null) {
                    serverInput.error = activity.getString(R.string.mp_online_server_invalid)
                    return@setOnClickListener
                }
                val room = MultiplayerProtocol.normalizeRoomCode(roomInput.text.toString())
                if (!MultiplayerProtocol.isValidRoomCode(room)) {
                    roomInput.error = activity.getString(R.string.mp_online_room_invalid)
                    return@setOnClickListener
                }
                val name = nameInput.text.toString().trim().ifEmpty { "Spieler" }
                settings.save(serverInput.text.toString().trim(), name, tlsBox.isChecked)
                dialog.dismiss()
                if (mpDialog === dialog) mpDialog = null
                manager.connectOnline(server.first, server.second, room, name, tlsBox.isChecked)
            }
        }
        mpDialog = dialog
        dialog.show()
    }

    /** Beendet eine laufende Multiplayer-Partie und kehrt in den lokalen Modus zurück. */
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

    /** Dialoge zum Verbindungsfortschritt; Spiel läuft ohne Dialog weiter. */
    fun handleState(state: MultiplayerManager.UiState) {
        mpDialog?.dismiss()
        mpDialog = null
        when (state) {
            is MultiplayerManager.UiState.Idle -> Unit
            is MultiplayerManager.UiState.OnlineWaiting -> {
                // Online-Host wartet: Raumcode groß zum Weitergeben anzeigen
                mpDialog = AlertDialog.Builder(activity)
                    .setTitle(R.string.mp_online_title)
                    .setMessage(activity.getString(R.string.mp_online_waiting, state.room))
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
            is MultiplayerManager.UiState.ReconnectWaiting -> {
                // Gegenpart ist gegangen, der Raum bleibt offen: Hinweis mit
                // Raumcode (der Verbleibende ist ggf. neuer Raum-Host) und
                // Warten auf einen Ersatzspieler. "Warten" schließt nur den
                // Dialog (Sitzung läuft im Hintergrund weiter), "Spiel
                // verlassen" beendet die Sitzung und kehrt in den lokalen
                // Modus zurück.
                mpDialog = AlertDialog.Builder(activity)
                    .setTitle(R.string.mp_title)
                    .setMessage(activity.getString(R.string.mp_reconnect_waiting, state.room))
                    .setPositiveButton(R.string.mp_reconnect_continue) { dialog, _ ->
                        dialog.dismiss()
                    }
                    .setNegativeButton(R.string.mp_reconnect_quit) { dialog, _ ->
                        manager.stop()
                        onSessionEnd()
                        dialog.dismiss()
                    }
                    .setCancelable(false)
                    .create()
                mpDialog?.show()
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

}
