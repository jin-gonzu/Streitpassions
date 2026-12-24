package com.example.streitpatience.multiplayer

import android.content.Context
import android.util.Log
import com.example.streitpatience.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Orchestriert ein Online-Spiel zwischen zwei Geräten über den Relay-Server
 * (server/-Modul):
 *
 * - Host (Spieler 0 / Rot) erstellt einen Raum, erzeugt das Spiel
 *   und sendet nach jedem eigenen Zug den vollständigen Zustand.
 * - Gast (Spieler 1 / Schwarz) tritt dem Raum mit dem Raumcode bei
 *   und empfängt den Zustand des Hosts; eigene Züge werden genauso gesendet.
 *
 * Der Spielzustand wird nach jeder Aktion vollständig synchronisiert
 * (`Game.serialize()` / `Game.deserialize()`); der Zugwechsel steckt als
 * `currentPlayer` im Zustand.
 *
 * Transport: TCP zum Online-Relay-Server ([TcpGameConnection],
 * [connectOnline] mit Raumcode – LAN und später TLS übers Internet).
 */
class MultiplayerManager(
    private val context: Context
) {
    sealed interface UiState {
        data object Idle : UiState
        /** Online-Host hat den Raum betreten und wartet auf den zweiten Spieler. */
        data class OnlineWaiting(val room: String) : UiState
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

    /** Feuert, wenn der Gegner „Stopp!“ gerufen hat (caller = Index des Rufenden).
     *  Ausführung auf dem Gerät des Säumigen – dort existiert die Zug-Historie. */
    var onStoppReceived: ((caller: Int) -> Unit)? = null

    private var connection: GameConnection? = null
    private var peerName: String? = null
    /** Anzeigename für den Online-Modus (aus dem Online-Dialog). */
    private var onlineName: String? = null

    /** Anzeigename des Gegners aus dem hello-Handshake (null vor Sitzungsstart). */
    val peerDisplayName: String? get() = peerName

    /** Eigener Anzeigename der laufenden Online-Sitzung (null außerhalb). */
    val localDisplayName: String? get() = onlineName

    // ========== Sitzung starten ==========

    /**
     * Online-Partie über den Relay-Server (server/-Modul): Raum [room] betreten.
     * Die Rolle (host=0 / guest=1) teilt der Server in seiner `joined`-Antwort
     * mit – erst dann steht [localPlayer]. Der Host sieht danach
     * [UiState.OnlineWaiting] mit dem Raumcode, bis der Gast dazukommt.
     *
     * @param host Server-Adresse (LAN-IP oder Domain)
     * @param port Server-Port (LAN z. B. 8080, TLS z. B. 8443)
     * @param room Raumcode (4 Zeichen); legt den Raum an, falls nicht vorhanden
     * @param playerName Anzeigename für den hello-Handshake
     * @param tls true = TLS mit Zertifikats- und Hostname-Prüfung (Internet-Phase)
     */
    fun connectOnline(host: String, port: Int, room: String, playerName: String, tls: Boolean) {
        stop(notify = false)
        onlineName = playerName
        val conn = TcpGameConnection(
            host = host,
            port = port,
            room = room,
            playerName = playerName,
            tls = tls,
            onJoined = { role, peer ->
                localPlayer = role
                peerName = peer
                _state.value = if (role == 0) {
                    UiState.OnlineWaiting(room)
                } else {
                    UiState.Connecting(peer ?: "$host:$port")
                }
                // hello an den Gegenpart (der Server puffert/relayed es)
                connection?.send(MultiplayerProtocol.hello(playerName))
            },
            onMessage = { handleMessage(it) },
            onLobbyError = { msg ->
                Log.w(TAG, "Lobby-Fehler vom Server: $msg")
                connection = null
                localPlayer = null
                _state.value = UiState.Error(msg)
            },
            onDisconnected = { handleDisconnected(it) }
        )
        connection = conn
        _state.value = UiState.Connecting("$host:$port")
        conn.connect()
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

    /** Online: „Stopp!“-Ruf an den Gegner senden (Ausführung auf dessen Gerät). */
    fun sendStopp(caller: Int) {
        if (!isConnected) return
        connection?.send(MultiplayerProtocol.stopp(caller))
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
            MultiplayerProtocol.TYPE_STOPP -> {
                val caller = MultiplayerProtocol.stoppCallerOf(message)
                if (caller != null) onStoppReceived?.invoke(caller)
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

    companion object {
        private const val TAG = "MultiplayerManager"
    }
}
