package com.example.streitpatience

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.streitpatience.multiplayer.MultiplayerManager
import com.example.streitpatience.multiplayer.MultiplayerProtocol

/**
 * Multiplayer-Koordination der MainActivity (ausgelagert): zeigt den
 * Online-Dialog (Server-Adresse, Name, Raumcode) über den
 * Relay-Server (server/-Modul) – [startOnlineHost]/[startOnlineJoin] –,
 * die Verbindungs-/Fehler-Dialoge und beendet Sitzungen sauber.
 * Die Verbindung läuft immer mit TLS (Zertifikats- und Hostname-Prüfung
 * im Transport); es gibt keinen Klartext-Modus mehr in der App.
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

    private companion object {
        /** Ab dieser Systemschrift-Vergrößerung (font_scale) ist die kompakte
         *  Name-/Raumcode-Zeile zu eng (der Raumcode-Hinweis „z. B. K7XQ“
         *  wird im 110dp-Container abgeschnitten); der Dialog legt die Felder
         *  dann untereinander (1.3 ≙ Android-Stufe „Groß“ und darüber). */
        const val LARGE_FONT_SCALE = 1.3f

        /** Layout-Werte der Name-/Raumcode-Zeile in dp (Spiegel der XML-Werte),
         *  siehe [applyFieldsRowLayout]. */
        const val FIELDS_GAP_DP = 6
        const val ROOM_CODE_WIDTH_DP = 110
        const val STACKED_GAP_DP = 8
    }

    /** Online-Dialog im Host-Modus: Raumcode-Feld entfällt (Issue #83),
     *  der Code wird erst beim Bestätigen erzeugt. */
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
     * Eingabefelder, Terrakotta-Primärbutton. Abbrechbar per
     * Tippen neben den Dialog oder Zurück-Taste.
     * Host-Modus (Issue #83): kein Raumcode-Feld – der Code wird erst beim
     * Bestätigen („Raum erstellen“) zufällig erzeugt und erscheint im
     * Warte-Dialog. Das Server-Feld liegt in der aufklappbaren Sektion
     * „Erweiterte Einstellungen“ (default zugeklappt).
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
        val roomError = dialog.findViewById<TextView>(R.id.online_room_error)
        val advancedToggle = dialog.findViewById<TextView>(R.id.online_advanced_toggle)
        val serverSection = dialog.findViewById<View>(R.id.online_server_section)
        val roomContainer = dialog.findViewById<View>(R.id.online_room_container)
        val nameContainer = dialog.findViewById<View>(R.id.online_name_container)
        val hostHint = dialog.findViewById<TextView>(R.id.online_host_hint)
        serverInput.setText(settings.loadServer())
        nameInput.setText(settings.loadName())

        // Issue #83: Aufklappbare Sektion „Erweiterte Einstellungen“
        // (Server-Feld), default zugeklappt. Die Validierung des Servers
        // gilt auch bei zugeklappter Sektion – bei einem Fehler klappt
        // [setAdvancedExpanded] sie auf, damit die Meldung am Feld sichtbar ist.
        var advancedExpanded = false
        fun setAdvancedExpanded(expanded: Boolean) {
            advancedExpanded = expanded
            serverSection.visibility = if (expanded) View.VISIBLE else View.GONE
            advancedToggle.setText(
                if (expanded) R.string.mp_online_advanced_expanded
                else R.string.mp_online_advanced_collapsed
            )
        }
        advancedToggle.setOnClickListener { setAdvancedExpanded(!advancedExpanded) }

        // Große Systemschrift (font_scale ≥ LARGE_FONT_SCALE): Name und
        // Raumcode untereinander statt nebeneinander, damit der Raumcode die
        // volle Breite erhält. Bei normaler Schrift bleibt die kompakte
        // horizontale Anordnung aus dem XML unverändert.
        applyFieldsRowLayout(
            dialog.findViewById(R.id.online_fields_row),
            nameContainer,
            roomContainer,
            activity.resources.configuration.fontScale >= LARGE_FONT_SCALE
        )

        // Issue #83: Host-Modus ohne Raumcode-Feld – der Container wird
        // ausgeblendet, das Namensfeld bekommt die volle Breite, und der
        // Code wird erst beim Bestätigen erzeugt (siehe Confirm-Listener).
        if (hostMode) {
            roomContainer.visibility = View.GONE
            (nameContainer.layoutParams as ViewGroup.MarginLayoutParams).marginEnd = 0
            hostHint.visibility = View.VISIBLE
        }
        // Join-Link („Partie teilen“): Server und Raumcode aus dem Link
        // vorbelegen – überschreibt die gespeicherten Einstellungen nur in
        // den Feldern, persistiert wird erst beim Bestätigen. Die Sektion
        // klappt auf, damit der Server aus dem Link sichtbar ist.
        if (prefill != null) {
            serverInput.setText("${prefill.host}:${prefill.port}")
            roomInput.setText(prefill.room)
            setAdvancedExpanded(true)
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

        // Raumcode-Fehler als sichtbaren Inline-Text statt nur als
        // EditText-Icon anzeigen; beim Tippen wieder ausblenden.
        fun clearRoomError() {
            roomInput.error = null
            roomError.visibility = View.GONE
        }
        roomInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = clearRoomError()
        })

        confirmButton.setOnClickListener {
            clearRoomError()
            val server = OnlineSettings.parseServerAddress(serverInput.text.toString())
            if (server == null) {
                // Issue #83: Sektion aufklappen, damit der Fehler am Feld
                // sichtbar ist (Validierung gilt auch bei zugeklappter Sektion)
                setAdvancedExpanded(true)
                serverInput.error = activity.getString(R.string.mp_online_server_invalid)
                return@setOnClickListener
            }
            // Issue #83: Host-Modus ohne Raumcode-Feld – der Code wird erst
            // beim Bestätigen („Raum erstellen“) erzeugt und erscheint im
            // Warte-Dialog (UiState.OnlineWaiting). Join-Modus: bestehendes
            // Pflichtfeld mit unveränderter Validierung.
            val room = if (hostMode) {
                MultiplayerProtocol.randomRoomCode()
            } else {
                val entered = MultiplayerProtocol.normalizeRoomCode(roomInput.text.toString())
                if (!MultiplayerProtocol.isValidRoomCode(entered)) {
                    roomError.setText(R.string.mp_online_room_invalid)
                    roomError.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                entered
            }
            val name = nameInput.text.toString().trim().ifEmpty { "Spieler" }
            settings.save(serverInput.text.toString().trim(), name)
            dialog.dismiss()
            if (mpDialog === dialog) mpDialog = null
            // Parameter merken, damit die Warte-Dialoge einen Join-Link
            // zum Teilen bauen können
            onlineHost = server.first
            onlinePort = server.second
            manager.connectOnline(server.first, server.second, room, name)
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
        // Issue #75: Eingabebereich auf kleinen Screens / bei geöffneter
        // Tastatur scrollbar deckeln, Kopf und Button-Row bleiben sichtbar
        DialogScrollFix.apply(dialog, R.id.online_scroll)
    }

    /**
     * Passt die Name-/Raumcode-Zeile des Online-Dialogs an die Schriftgröße an.
     * [stacked] = true (große Systemschrift, font_scale ≥ [LARGE_FONT_SCALE])
     * stellt die Zeile vertikal: Name und Raumcode untereinander, beide über
     * die volle Breite (der Raumcode-Hinweis wird sonst abgeschnitten).
     * [stacked] = false stellt die kompakte Anordnung aus dem XML wieder her:
     * Name mit 0dp/Gewicht, Raumcode fest [ROOM_CODE_WIDTH_DP] breit, 6dp Lücke
     * dazwischen. Alle LayoutParams (Breite, Gewicht, Margins) werden mit
     * umgestellt, damit kein Feld verschwindet oder die falsche Breite behält.
     */
    private fun applyFieldsRowLayout(
        fieldsRow: LinearLayout,
        nameContainer: View,
        roomContainer: View,
        stacked: Boolean
    ) {
        fun dp(valueDp: Int): Int =
            (valueDp * activity.resources.displayMetrics.density + 0.5f).toInt()

        fieldsRow.orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        nameContainer.layoutParams = (nameContainer.layoutParams as LinearLayout.LayoutParams).apply {
            width = if (stacked) ViewGroup.LayoutParams.MATCH_PARENT else 0
            weight = if (stacked) 0f else 1f
            marginStart = 0
            marginEnd = if (stacked) 0 else dp(FIELDS_GAP_DP)
        }
        roomContainer.layoutParams = (roomContainer.layoutParams as LinearLayout.LayoutParams).apply {
            width = if (stacked) ViewGroup.LayoutParams.MATCH_PARENT else dp(ROOM_CODE_WIDTH_DP)
            marginStart = if (stacked) 0 else dp(FIELDS_GAP_DP)
            topMargin = if (stacked) dp(STACKED_GAP_DP) else 0
        }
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
        return JoinLink.build(BuildConfig.JOIN_LINK_HOST, host, onlinePort, room)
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
                    mainTextRes = R.string.mp_online_close_room,
                    onMain = { manager.stop() }
                )
            }
            is MultiplayerManager.UiState.Connecting -> {
                showInfoDialog(
                    iconRes = R.string.menu_symbol_spade,
                    titleRes = R.string.mp_connecting_title,
                    message = activity.getString(R.string.mp_connecting, state.deviceName),
                    mainTextRes = R.string.mp_online_cancel_connection,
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
                    mainTextRes = R.string.mp_reconnect_quit,
                    onMain = { manager.stop() }
                )
            }
        }
    }

}
