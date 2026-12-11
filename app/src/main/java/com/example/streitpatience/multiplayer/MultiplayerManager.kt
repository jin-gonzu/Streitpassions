package com.example.streitpatience.multiplayer

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.streitpatience.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Orchestriert ein Bluetooth-Spiel zwischen zwei Geräten:
 *
 * - Host (Spieler 0 / Rot) öffnet einen Server-Socket, erzeugt das Spiel
 *   und sendet nach jedem eigenen Zug den vollständigen Zustand.
 * - Gast (Spieler 1 / Schwarz) verbindet sich mit einem gekoppelten Gerät
 *   und empfängt den Zustand des Hosts; eigene Züge werden genauso gesendet.
 *
 * Der Spielzustand wird nach jeder Aktion vollständig synchronisiert
 * (`Game.serialize()` / `Game.deserialize()`); der Zugwechsel steckt als
 * `currentPlayer` im Zustand. Ein Firebase-Transport könnte später über das
 * gleiche `MultiplayerProtocol` ergänzt werden.
 */
@SuppressLint("MissingPermission") // Berechtigung wird über hasConnectPermission() geprüft
class MultiplayerManager(
    private val context: Context
) {
    sealed interface UiState {
        data object Idle : UiState
        /** Host wartet auf einen Gast. */
        data object Hosting : UiState
        /** Gast baut die Verbindung auf. */
        data class Connecting(val deviceName: String) : UiState
        /** Spiel läuft; localPlayer = 0 (Host/Rot) oder 1 (Gast/Schwarz). */
        data class Playing(val peerName: String, val localPlayer: Int) : UiState
        data class Error(val message: String) : UiState
    }

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state

    /** Null = lokaler 2-Spieler-Modus; sonst 0 (Host) oder 1 (Gast). */
    var localPlayer: Int? = null
        private set

    /** Feuert einmal pro Sitzung, sobald der Handshake abgeschlossen ist. */
    var onSessionStarted: ((localPlayer: Int) -> Unit)? = null

    /** Feuert mit dem serialisierten Zustand, wenn der Gegner gespielt hat. */
    var onRemoteState: ((gameJson: String) -> Unit)? = null

    /** Feuert beim Host, wenn der Gast einen Neustart anfordert. */
    var onRestartRequested: (() -> Unit)? = null

    /** Feuert bei unerwartetem Verbindungsabbruch. */
    var onConnectionLost: (() -> Unit)? = null

    private val adapter: BluetoothAdapter? = BluetoothAdapter.getDefaultAdapter()
    private var connection: BluetoothGameConnection? = null
    private var peerName: String? = null

    val hasBluetooth: Boolean get() = adapter != null
    val isBluetoothEnabled: Boolean get() = adapter?.isEnabled == true

    /** BLUETOOTH_CONNECT ist erst ab Android 12 (API 31) eine Runtime-Berechtigung. */
    fun hasConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED

    fun connectPermission(): String = Manifest.permission.BLUETOOTH_CONNECT

    /** Gekoppelte Geräte für die Auswahl im Gast-Dialog (benötigt BLUETOOTH_CONNECT). */
    @Suppress("MissingPermission")
    fun bondedDevices(): List<BluetoothDevice> =
        if (!hasConnectPermission()) emptyList()
        else adapter?.bondedDevices?.sortedBy { it.name?.lowercase() } ?: emptyList()

    // ========== Sitzung starten ==========

    /** Als Host auf einen Gast warten. */
    fun startHosting() {
        if (!preconditionsOk()) return
        stop(notify = false)
        val conn = newConnection()
        if (!conn.startServer()) {
            _state.value = UiState.Error(context.getString(R.string.mp_error_server))
            return
        }
        connection = conn
        localPlayer = 0
        _state.value = UiState.Hosting
    }

    /** Als Gast mit einem gekoppelten Gerät verbinden. */
    @Suppress("MissingPermission")
    fun join(device: BluetoothDevice) {
        if (!preconditionsOk()) return
        stop(notify = false)
        val conn = newConnection()
        connection = conn
        localPlayer = 1
        _state.value = UiState.Connecting(device.name ?: device.address)
        conn.connect(device)
    }

    private fun preconditionsOk(): Boolean {
        if (adapter == null) {
            _state.value = UiState.Error(context.getString(R.string.mp_error_no_bluetooth))
            return false
        }
        if (!isBluetoothEnabled) {
            _state.value = UiState.Error(context.getString(R.string.mp_error_bt_off))
            return false
        }
        if (!hasConnectPermission()) {
            _state.value = UiState.Error(context.getString(R.string.mp_error_permission))
            return false
        }
        return true
    }

    // ========== Zustand senden ==========

    /** Sendet den lokalen Spielzustand nach einer eigenen Aktion. */
    fun sendState(gameJson: String) {
        if (!isConnected) return
        if (connection?.send(MultiplayerProtocol.state(gameJson)) != true) {
            Log.w(TAG, "Zustand konnte nicht gesendet werden")
        }
    }

    /** Host: sendet ein frisch erzeugtes Spiel. */
    fun sendNewGame(gameJson: String) {
        if (!isConnected) return
        connection?.send(MultiplayerProtocol.newGame(gameJson))
    }

    /** Gast: bittet den Host um einen Neustart (Tipp auf dem Spielfeld nach Spielende). */
    fun requestNewGame() {
        if (localPlayer != 1 || !isConnected) return
        connection?.send(MultiplayerProtocol.newGameRequest())
    }

    val isConnected: Boolean get() = connection?.isConnected == true

    // ========== Empfangene Nachrichten ==========

    private fun handleMessage(message: MultiplayerProtocol.Message) {
        when (message.type) {
            MultiplayerProtocol.TYPE_HELLO -> handleHello(message)
            MultiplayerProtocol.TYPE_STATE,
            MultiplayerProtocol.TYPE_NEW_GAME -> handleStateMessage(message)
            MultiplayerProtocol.TYPE_BYE -> {
                // Gegner hat sauber beendet: ohne Fehlermeldung in den lokalen Modus wechseln
                stop(notify = true)
            }
        }
    }

    private fun handleHello(message: MultiplayerProtocol.Message) {
        val version = message.payload.optInt("version", -1)
        if (version != MultiplayerProtocol.VERSION) {
            _state.value = UiState.Error(context.getString(R.string.mp_error_version))
            stop(notify = false)
            return
        }
        peerName = message.payload.optString("name").ifBlank { "?" }
        val wasPlaying = _state.value is UiState.Playing
        _state.value = UiState.Playing(peerName ?: "?", localPlayer ?: 0)
        if (!wasPlaying) onSessionStarted?.invoke(localPlayer ?: 0)
    }

    private fun handleStateMessage(message: MultiplayerProtocol.Message) {
        val gameJson = MultiplayerProtocol.gameOf(message)
        if (gameJson == null) {
            // Neustart-Anfrage vom Gast
            if (localPlayer == 0) onRestartRequested?.invoke()
            return
        }
        onRemoteState?.invoke(gameJson)
    }

    // ========== Verbindung abbauen ==========

    fun stop(notify: Boolean = true) {
        connection?.let {
            if (it.isConnected) runCatching { it.send(MultiplayerProtocol.bye()) }
            it.close()
        }
        connection = null
        localPlayer = null
        peerName = null
        if (notify) _state.value = UiState.Idle
    }

    private fun handleDisconnected(reason: String?) {
        if (localPlayer == null && connection == null) return // bereits gestoppt
        Log.w(TAG, "Verbindung verloren: $reason")
        connection?.close()
        connection = null
        localPlayer = null
        onConnectionLost?.invoke()
        _state.value = UiState.Error(context.getString(R.string.mp_error_lost))
    }

    private fun newConnection() = BluetoothGameConnection(
        adapter = adapter,
        onConnected = { connection?.send(MultiplayerProtocol.hello(deviceName())) },
        onMessage = { handleMessage(it) },
        onDisconnected = { handleDisconnected(it) }
    )

    @Suppress("MissingPermission")
    private fun deviceName(): String =
        if (hasConnectPermission()) adapter?.name ?: "?" else "?"

    companion object {
        private const val TAG = "MultiplayerManager"
    }
}
