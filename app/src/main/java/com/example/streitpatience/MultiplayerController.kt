package com.example.streitpatience

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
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

    // Verbindungsparameter der letzten Online-Sitzung: nötig, um in den
    // Warte-Dialogen einen teilbaren Join-Link zu bauen (Feature „Partie
    // teilen“). Der Raumcode kommt aus dem UiState, nicht von hier.
    private var onlineHost: String? = null
    private var onlinePort: Int = OnlineSettings.DEFAULT_PORT
    private var onlineTls: Boolean = false

    /** Online-Dialog im Host-Modus: Raumcode wird vorbelegt/erzeugt. */
    fun startOnlineHost() = showOnlineDialog(hostMode = true)

    /** Online-Dialog im Gast-Modus: Raumcode wird abgefragt. */
    fun startOnlineJoin() = showOnlineDialog(hostMode = false)

    /**
     * Online-Dialog im Gast-Modus mit vorbefüllten Daten aus einem Join-Link
     * (App Link „Partie teilen“): Server und Raumcode sind bereits gesetzt,
     * der Nutzer bestätigt nur noch mit seinem Namen.
     */
    fun startOnlineJoin(prefill: JoinLinkData) = showOnlineDialog(hostMode = false, prefill = prefill)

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
    private fun showOnlineDialog(hostMode: Boolean, prefill: JoinLinkData? = null) {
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
        // Join-Link („Partie teilen“): Server, Raumcode und TLS aus dem Link
        // vorbelegen – überschreibt die gespeicherten Einstellungen nur in
        // den Feldern, persistiert wird erst beim Bestätigen.
        if (prefill != null) {
            serverInput.setText("${prefill.host}:${prefill.port}")
            roomInput.setText(prefill.room)
            tlsBox.isChecked = prefill.tls
        }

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
            // Parameter merken, damit die Warte-Dialoge einen Join-Link
            // zum Teilen bauen können
            onlineHost = server.first
            onlinePort = server.second
            onlineTls = tlsBox.isChecked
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

    /**
     * Gemeinschaftlicher Info-Dialog im Onboarding-Design (runde CardWhite-Karte,
     * Icon-Kasten + Titel, optionaler Raumcode-Kasten, Botschaft in ScrollView,
     * bis zu zwei Buttons) für die Multiplayer-Zustände in [handleState].
     * Ersetzt die früheren Stock-AlertDialogs. Wie bisher nicht abbrechbar:
     * eine laufende Sitzung darf nicht unsichtbar im Hintergrund weiterlaufen.
     * [onMain]/[onSub] laufen nach dem Schließen des Dialogs.
     * [shareLink] zeigt zusätzlich einen dezenten „Teilen“-Button, der den
     * Link über das Android-Share-Sheet (WhatsApp, Signal, SMS …) verschickt;
     * der Dialog bleibt dabei geöffnet.
     */
    private fun showInfoDialog(
        iconRes: Int,
        titleRes: Int,
        message: String,
        roomCode: String? = null,
        shareLink: String? = null,
        mainTextRes: Int,
        onMain: () -> Unit,
        subTextRes: Int? = null,
        onSub: (() -> Unit)? = null
    ) {
        val dialog = Dialog(activity)
        dialog.setContentView(R.layout.dialog_mp_info)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        // Runde Karte: Dialog-Fenster transparent, Ecken macht das Layout
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        dialog.findViewById<TextView>(R.id.mp_info_icon).text = activity.getString(iconRes)
        dialog.findViewById<TextView>(R.id.mp_info_title).setText(titleRes)
        dialog.findViewById<TextView>(R.id.mp_info_message).text = message

        if (roomCode != null) {
            dialog.findViewById<LinearLayout>(R.id.mp_info_code_box).visibility = View.VISIBLE
            dialog.findViewById<TextView>(R.id.mp_info_code).text = roomCode
        }

        // Optionaler Teilen-Button (Join-Link über das Share-Sheet verschicken)
        val shareButton = dialog.findViewById<Button>(R.id.mp_info_btn_share)
        if (shareLink != null) {
            shareButton.visibility = View.VISIBLE
            shareButton.setText(R.string.mp_share_button)
            shareButton.setOnClickListener { shareText(shareLink) }
        }

        val mainButton = dialog.findViewById<Button>(R.id.mp_info_btn_main)
        mainButton.setText(mainTextRes)
        mainButton.setOnClickListener {
            dialog.dismiss()
            if (mpDialog === dialog) mpDialog = null
            onMain()
        }
        if (subTextRes != null && onSub != null) {
            val subButton = dialog.findViewById<Button>(R.id.mp_info_btn_sub)
            subButton.visibility = View.VISIBLE
            subButton.setText(subTextRes)
            subButton.setOnClickListener {
                dialog.dismiss()
                if (mpDialog === dialog) mpDialog = null
                onSub()
            }
        }

        // Referenz aufräumen, auch wenn der Dialog von außen geschlossen wird
        dialog.setOnDismissListener {
            if (mpDialog === dialog) mpDialog = null
        }

        mpDialog?.dismiss()
        mpDialog = dialog
        dialog.show()
        // Karte fast über die volle Breite; Höhe passt sich dem Inhalt an
        val width = (activity.resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Issue #43: Höhe deckeln, damit die Buttons nie abgeschnitten werden
        DialogScrollFix.apply(dialog, R.id.mp_info_scroll)
    }

    /** Baut den teilbaren Join-Link für den gegebenen Raumcode, sofern die
     * Verbindungsparameter einer laufenden Online-Sitzung bekannt sind. */
    private fun buildShareLink(room: String): String? {
        val host = onlineHost ?: return null
        return JoinLink.build(BuildConfig.JOIN_LINK_HOST, host, onlinePort, room, onlineTls)
    }

    /** Öffnet das Android-Share-Sheet, um einen Text (Join-Link) zu verschicken. */
    private fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        activity.startActivity(
            Intent.createChooser(send, activity.getString(R.string.mp_share_chooser_title))
        )
    }

    /** Dialoge zum Verbindungsfortschritt; Spiel läuft ohne Dialog weiter. */
    fun handleState(state: MultiplayerManager.UiState) {
        mpDialog?.dismiss()
        mpDialog = null
        when (state) {
            is MultiplayerManager.UiState.Idle -> Unit
            is MultiplayerManager.UiState.OnlineWaiting -> {
                // Online-Host wartet: Raumcode groß zum Weitergeben anzeigen,
                // dazu ein teilbarer Join-Link („Partie teilen“)
                showInfoDialog(
                    iconRes = R.string.menu_symbol_heart,
                    titleRes = R.string.mp_online_waiting_title,
                    message = activity.getString(R.string.mp_online_waiting_hint),
                    roomCode = state.room,
                    shareLink = buildShareLink(state.room),
                    mainTextRes = R.string.update_close,
                    onMain = { manager.stop() }
                )
            }
            is MultiplayerManager.UiState.Connecting -> {
                showInfoDialog(
                    iconRes = R.string.menu_symbol_spade,
                    titleRes = R.string.mp_connecting_title,
                    message = activity.getString(R.string.mp_connecting, state.deviceName),
                    mainTextRes = R.string.update_close,
                    onMain = { manager.stop() }
                )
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
                showInfoDialog(
                    iconRes = R.string.menu_symbol_spade,
                    titleRes = R.string.mp_reconnect_title,
                    message = activity.getString(R.string.mp_reconnect_hint),
                    roomCode = state.room,
                    shareLink = buildShareLink(state.room),
                    mainTextRes = R.string.mp_reconnect_continue,
                    onMain = { }, // nur Dialog schließen, Sitzung läuft weiter
                    subTextRes = R.string.mp_reconnect_quit,
                    onSub = {
                        manager.stop()
                        onSessionEnd()
                    }
                )
            }
            is MultiplayerManager.UiState.Error -> {
                onError()
                showInfoDialog(
                    iconRes = R.string.mp_error_icon,
                    titleRes = R.string.mp_error_title,
                    message = state.message,
                    mainTextRes = R.string.update_close,
                    onMain = { manager.stop() }
                )
            }
        }
    }

}
