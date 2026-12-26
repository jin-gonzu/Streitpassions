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
 * - Der Raum-Host erstellt einen Raum, erzeugt das Spiel und sendet nach
 *   jeder eigenen Aktion den vollständigen Zustand.
 * - Der zweite Spieler tritt dem Raum mit dem Raumcode bei und übernimmt
 *   den freien Spieler-Slot (0 = Rot, 1 = Schwarz); eigene Züge werden
 *   genauso gesendet.
 *
 * Der Spielzustand wird nach jeder Aktion vollständig synchronisiert
 * (`Game.serialize()` / `Game.deserialize()`); der Zugwechsel steckt als
 * `currentPlayer` im Zustand.
 *
 * Raum-Host-Rolle und Spieler-Index sind entkoppelt: Verliert ein Spieler
 * die Verbindung, bleibt der Raum mit dem Verbleibenden offen
 * ([UiState.ReconnectWaiting]) – dieser wird ggf. neuer Raum-Host (Code
 * sehen, Neustart-Recht), behält aber seinen Spieler-Index. Ein neuer
 * Beitritt mit demselben Code übernimmt den freien Slot; nach dem
 * hello-Handshake sendet der Verbleibende seinen aktuellen Spielstand an
 * den Neuankömmling, die Partie wird an der aktuellen Stellung fortgesetzt.
 *
 * Sitzungsgenauigkeit: Alle Callbacks werden über [MultiplayerSessionGuard]
 * anhand der Verbindungs-Identität (`===`) geprüft – Callbacks einer alten
 * Verbindung (z. B. spätes error/disconnect von einem bösartigen Server,
 * der das alte Socket offen hält) dürfen eine neuere Sitzung weder
 * schließen noch deren State verändern.
 *
 * Transport: TCP mit TLS zum Online-Relay-Server ([TcpGameConnection],
 * [connectOnline] mit Raumcode – immer verschlüsselt, kein Klartext mehr).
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
        /** Spiel läuft; localPlayer = 0 (Rot) oder 1 (Schwarz). */
        data class Playing(val peerName: String, val localPlayer: Int) : UiState
        /**
         * Gegenpart hat den Raum verlassen – der Raum bleibt offen, wir
         * warten auf einen Ersatzspieler, der mit dem Raumcode beitritt.
         * Der lokale Spieler behält seinen Index und seinen Spielstand.
         */
        data class ReconnectWaiting(val room: String) : UiState
        data class Error(val message: String) : UiState
    }

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state

    /** Null = lokaler 2-Spieler-Modus; sonst 0 (Rot) oder 1 (Schwarz). */
    var localPlayer: Int? = null
        private set

    /**
     * Raum-Host-Rolle (Raumcode sehen, Neustart-Recht) – bewusst entkoppelt
     * vom Spieler-Index [localPlayer]: Nach einem Host-Wechsel kann der
     * Schwarz-Spieler Raum-Host sein.
     */
    var isRoomHost: Boolean = false
        private set

    /** Feuert einmal pro Sitzung, sobald der Handshake abgeschlossen ist.
     *  [resume] = true bei einem Rejoin: Dann sendet der Verbleibende
     *  (Raum-Host) seinen aktuellen Stand, statt ein neues Spiel zu erzeugen. */
    var onSessionStarted: ((localPlayer: Int, resume: Boolean) -> Unit)? = null

    /** Feuert mit dem serialisierten Zustand, wenn der Gegner gespielt hat. */
    var onRemoteState: ((gameJson: String) -> Unit)? = null

    /** Feuert beim Raum-Host, wenn der Gegner einen Neustart anfordert. */
    var onRestartRequested: (() -> Unit)? = null

    /** Feuert bei unerwartetem Verbindungsabbruch (TCP zum Server). */
    var onConnectionLost: (() -> Unit)? = null

    /** Feuert, wenn der Gegner „Stopp!" gerufen hat (caller = Index des Rufenden).
     *  Ausführung auf dem Gerät des Säumigen – dort existiert die Zug-Historie. */
    var onStoppReceived: ((caller: Int) -> Unit)? = null

    /** Sitzungsguard: einziger Eigentümer der aktuellen Verbindung. Callbacks
     *  alter Verbindungen werden anhand der Identität (`===`) verworfen –
     *  sie dürfen eine neuere Sitzung weder schließen noch deren State
     *  verändern (spätes error/disconnect von A darf Sitzung B nicht treffen). */
    private val session = MultiplayerSessionGuard()

    /** Aktuelle Verbindung (null = keine Sitzung); gepflegt über [session]. */
    private val connection: GameConnection? get() = session.current
    private var peerName: String? = null
    /** Anzeigename für den Online-Modus (aus dem Online-Dialog). */
    private var onlineName: String? = null
    /** Raumcode der laufenden Sitzung (für Reconnect-Warten und Rejoin). */
    private var roomCode: String? = null
    /** true, wenn nach einem peer_joined der Handshake als Rejoin gilt
     *  (Verbleibender sendet danach seinen aktuellen Stand statt neu zu starten). */
    private var resumeExpected = false

    /** Anzeigename des Gegners aus dem hello-Handshake (null vor Sitzungsstart). */
    val peerDisplayName: String? get() = peerName

    /** Eigener Anzeigename der laufenden Online-Sitzung (null außerhalb). */
    val localDisplayName: String? get() = onlineName

    // ========== Sitzung starten ==========

    /**
     * Online-Partie über den Relay-Server (server/-Modul): Raum [room] betreten.
     * Den Spieler-Slot und die Raum-Host-Rolle teilt der Server in seiner
     * `joined`-Antwort mit – erst dann stehen [localPlayer] und [isRoomHost].
     * Der Raum-Host sieht danach [UiState.OnlineWaiting] mit dem Raumcode,
     * bis der zweite Spieler dazukommt. Beitritt zu einem halb offnen Raum
     * (Rejoin): Der Beitretende übernimmt den freien Slot und wartet in
     * [UiState.Connecting] auf Handshake + Spielstand des Verbleibenden.
     *
     * @param host Server-Adresse (Domain mit TLS-Zertifikat)
     * @param port Server-Port (TLS, z. B. 8443)
     * @param room Raumcode (4 Zeichen); legt den Raum an, falls nicht vorhanden
     * @param playerName Anzeigename für den hello-Handshake
     *
     * Die Verbindung läuft immer mit TLS (Zertifikats- und Hostname-Prüfung
     * im Transport) – es gibt seit dem Wegfall des TLS-Schalters keinen
     * Klartext-Modus mehr in der App.
     */
    fun connectOnline(host: String, port: Int, room: String, playerName: String) {
        stop(notify = false)
        // Issue #77: Eigener Online-Name ebenfalls bereinigt/kappen – er läuft
        // über localDisplayName sonst UNbereinigt in die Views (der hello-
        // Versand bereinigt nur die Kopie in der Nachricht).
        onlineName = MultiplayerProtocol.sanitizeDisplayName(playerName)
        val code = MultiplayerProtocol.normalizeRoomCode(room)
        roomCode = code
        // Die Callbacks prüfen über [session] die Identität ihrer Verbindung:
        // Callbacks einer alten Verbindung werden verworfen, bevor sie die
        // neue Sitzung schließen oder deren State verändern könnten.
        lateinit var conn: TcpGameConnection
        conn = TcpGameConnection(
            host = host,
            port = port,
            room = code,
            playerName = playerName,
            tls = true,
            onJoined = { slot, peer, roomHost ->
                if (session.isCurrent(conn)) {
                    localPlayer = slot
                    isRoomHost = roomHost
                    peerName = peer
                    _state.value = if (roomHost) {
                        UiState.OnlineWaiting(code)
                    } else {
                        UiState.Connecting(peer ?: "$host:$port")
                    }
                    // hello an den Gegenpart (der Server puffert/relayed es)
                    conn.send(MultiplayerProtocol.hello(playerName))
                }
            },
            onMessage = { msg ->
                if (session.isCurrent(conn)) handleMessage(msg)
            },
            onPeerLeft = { _, roomHost ->
                if (session.isCurrent(conn)) handlePeerGone(roomHost)
            },
            onPeerJoined = {
                if (session.isCurrent(conn)) handlePeerJoined()
            },
            onLobbyError = { msg ->
                // Der Guard schließt die meldende Verbindung vor dem Nullen
                // (closed unterdrückt ein späten onDisconnected an der Quelle)
                // und lässt nur die aktuelle Sitzung den Fehler anzeigen.
                if (session.lobbyError(conn)) {
                    Log.w(TAG, "Lobby-Fehler vom Server: $msg")
                    localPlayer = null
                    isRoomHost = false
                    roomCode = null
                    _state.value = UiState.Error(msg)
                }
            },
            onDisconnected = { reason -> handleDisconnected(conn, reason) }
        )
        session.begin(conn)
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

    /** Raum-Host: sendet ein frisch erzeugtes Spiel. */
    fun sendNewGame(gameJson: String) {
        if (!isConnected) return
        connection?.send(MultiplayerProtocol.newGame(gameJson))
    }

    /** Nicht-Host: bittet den Raum-Host um einen Neustart (Tipp auf dem Spielfeld nach Spielende). */
    fun requestNewGame() {
        if (isRoomHost || !isConnected || _state.value !is UiState.Playing) return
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
        if (connection == null) return // Sitzung bereits beendet – verspätete Zeilen ignorieren
        when (message.type) {
            MultiplayerProtocol.TYPE_HELLO -> handleHello(message)
            MultiplayerProtocol.TYPE_STATE,
            MultiplayerProtocol.TYPE_NEW_GAME -> handleStateMessage(message)
            MultiplayerProtocol.TYPE_BYE -> {
                // Gegner hat sauber beendet: wie ein Verbindungsverlust
                // behandeln – der Raum bleibt offen (der Server bestätigt
                // das Verlassen zusätzlich per peer_left).
                handlePeerGone(roomHost = true)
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
        peerName = MultiplayerProtocol.sanitizeDisplayName(message.payload.optString("name"))
        val wasPlaying = _state.value is UiState.Playing
        _state.value = UiState.Playing(peerName ?: "?", localPlayer ?: 0)
        if (!wasPlaying) {
            val resume = resumeExpected
            resumeExpected = false
            onSessionStarted?.invoke(localPlayer ?: 0, resume)
        }
    }

    private fun handleStateMessage(message: MultiplayerProtocol.Message) {
        val gameJson = MultiplayerProtocol.gameOf(message)
        if (gameJson == null) {
            // Neustart-Anfrage vom Nicht-Host
            if (isRoomHost) onRestartRequested?.invoke()
            return
        }
        onRemoteState?.invoke(gameJson)
    }

    // ========== Raum offen / Rejoin ==========

    /**
     * Gegenpart hat den Raum verlassen (peer_left oder bye): Der Raum bleibt
     * offen, wir werden (neu) Raum-Host und warten auf einen Ersatzspieler.
     * Laufende Partie: [UiState.ReconnectWaiting] (Spielstand bleibt).
     * Noch keine Partie (wartend/verbindend): weiter warten als Raum-Host.
     */
    private fun handlePeerGone(roomHost: Boolean) {
        if (connection == null) return // Sitzung bereits beendet
        if (roomHost) isRoomHost = true
        when (_state.value) {
            is UiState.Playing -> _state.value = UiState.ReconnectWaiting(roomCode ?: "")
            is UiState.Connecting -> _state.value = UiState.OnlineWaiting(roomCode ?: "")
            else -> {} // OnlineWaiting: warten bleibt; Idle/Error: ignorieren
        }
    }

    /**
     * Ein (Ersatz-)Spieler hat den freien Platz übernommen (peer_joined):
     * Handshake neu aufbauen. War eine Partie aktiv (ReconnectWaiting), gilt
     * der folgende Handshake als Rejoin – nach dem hello des Neuankömmlings
     * sendet der Verbleibende seinen aktuellen Spielstand (onSessionStarted
     * mit resume=true). Warteten wir nur (OnlineWaiting), senden wir unser
     * hello erneut, damit der Neue es empfängt.
     */
    private fun handlePeerJoined() {
        if (connection == null) return // Sitzung bereits beendet
        when (_state.value) {
            is UiState.ReconnectWaiting -> {
                resumeExpected = true
                connection?.send(MultiplayerProtocol.hello(onlineName ?: "?"))
            }
            is UiState.OnlineWaiting -> {
                connection?.send(MultiplayerProtocol.hello(onlineName ?: "?"))
            }
            else -> {}
        }
    }

    // ========== Verbindung abbauen ==========

    fun stop(notify: Boolean = true) {
        session.end()?.let {
            if (it.isConnected) runCatching { it.send(MultiplayerProtocol.bye()) }
            it.close()
        }
        localPlayer = null
        isRoomHost = false
        peerName = null
        roomCode = null
        resumeExpected = false
        if (notify) _state.value = UiState.Idle
    }

    private fun handleDisconnected(conn: GameConnection, reason: String?) {
        // Nur die aktuelle Sitzung darf reagieren: Ein spätes onDisconnected
        // einer alten Verbindung darf die neue Sitzung weder schließen noch
        // deren State verändern (der Guard verwirft es anhand der Identität).
        if (!session.disconnected(conn)) return
        Log.w(TAG, "Verbindung verloren: $reason")
        conn.close()
        localPlayer = null
        isRoomHost = false
        roomCode = null
        resumeExpected = false
        onConnectionLost?.invoke()
        _state.value = UiState.Error(context.getString(R.string.mp_error_lost))
    }

    companion object {
        private const val TAG = "MultiplayerManager"
    }
}
