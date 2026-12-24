package com.example.streitpatience

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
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
    private var mpDialog: Dialog? = null

    /** Online-Dialog im Host-Modus: Raumcode wird vorbelegt/erzeugt. */
    fun startOnlineHost() = showOnlineDialog(hostMode = true)

    /** Online-Dialog im Gast-Modus: Raumcode wird abgefragt. */
    fun startOnlineJoin() = showOnlineDialog(hostMode = false)

    /**
     * Online-Dialog im Onboarding-Design (runde CardWhite-Karte wie im
     * [OnboardingDialogController]): Kopf mit Icon-Kasten (Host ♥ / Gast ♦,
     * Spiegelung der Startmenü-Buttons) und modusabhängigem Titel, beige
     * Eingabefelder, TLS-Switch, Terrakotta-Primärbutton. Abbrechbar per
     * Tippen neben den Dialog oder Zurück-Taste.
     * Host-Modus: Raumcode wird zufällig vorbelegt („Raum erstellen“).
     * Eingaben werden in [OnlineSettings] persistiert; bei Fehleingabe bleibt
     * der Dialog offen und das Feld zeigt den Fehler.
     */
    private fun showOnlineDialog(hostMode: Boolean) {
        val settings = OnlineSettings(activity)
        val dialog = Dialog(activity)
        dialog.setContentView(R.layout.dialog_online)
        // Usability: Tippen neben den Dialog oder die Zurück-Taste schließen
        // ihn (Abbrechen). Die Warte-/Fehlerdialoge in [handleState] bleiben
        // bewusst nicht abbrechbar, damit eine laufende Sitzung nicht
        // unsichtbar im Hintergrund weiterläuft.
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        // Runde Karte: Dialog-Fenster transparent, Ecken macht das Layout
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val serverInput = dialog.findViewById<EditText>(R.id.online_server)
        val nameInput = dialog.findViewById<EditText>(R.id.online_name)
        val roomInput = dialog.findViewById<EditText>(R.id.online_room)
        val tlsBox = dialog.findViewById<CompoundButton>(R.id.online_tls)
        serverInput.setText(settings.loadServer())
        nameInput.setText(settings.loadName())
        tlsBox.isChecked = settings.loadTls()
        if (hostMode) roomInput.setText(MultiplayerProtocol.randomRoomCode())

        // Kopf und Primärbutton spiegeln den Modus (Host ♥ / Gast ♦)
        dialog.findViewById<TextView>(R.id.online_icon).text = activity.getString(
            if (hostMode) R.string.menu_symbol_heart else R.string.menu_symbol_diamond
        )
        dialog.findViewById<TextView>(R.id.online_title).text = activity.getString(
            if (hostMode) R.string.mp_online_title_host else R.string.mp_online_title_join
        )
        val confirmButton = dialog.findViewById<Button>(R.id.online_confirm)
        confirmButton.text = activity.getString(
            if (hostMode) R.string.mp_online_create else R.string.mp_online_join_button
        )
        dialog.findViewById<Button>(R.id.online_close).setOnClickListener {
            dialog.dismiss()
            if (mpDialog === dialog) mpDialog = null
        }
        confirmButton.setOnClickListener {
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

        // Referenz aufräumen, auch wenn der Dialog abgebrochen wird
        // (neben dem Dialog getippt oder Zurück-Taste); der Identitätscheck
        // schützt einen zwischenzeitlich geöffneten Folge-Dialog
        dialog.setOnDismissListener {
            if (mpDialog === dialog) mpDialog = null
        }

        mpDialog?.dismiss()
        mpDialog = dialog
        dialog.show()
        // Karte fast über die volle Breite; Höhe passt sich dem Inhalt an
        val width = (activity.resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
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
