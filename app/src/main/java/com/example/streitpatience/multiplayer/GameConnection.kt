package com.example.streitpatience.multiplayer

/**
 * Transport-Abstraktion für den Multiplayer. [BluetoothGameConnection]
 * (lokal) und [TcpGameConnection] (Online-Relay-Server) implementieren
 * dieses Interface; der [MultiplayerManager] arbeitet transport-unabhängig
 * darüber und tauscht ausschließlich [MultiplayerProtocol]-Nachrichten aus.
 */
interface GameConnection {
    val isConnected: Boolean

    /**
     * Reiht eine Nachricht zum Versand ein; blockiert nicht (der eigentliche
     * Write läuft im Sender-Thread der jeweiligen Implementierung).
     * @return false, wenn die Verbindung nicht (mehr) steht.
     */
    fun send(message: MultiplayerProtocol.Message): Boolean

    /** Trennt die Verbindung; vor close() eingereihte Nachrichten (z. B. bye) gehen noch raus. */
    fun close()
}
