package com.example.streitpatience.multiplayer

/**
 * Sitzungsguard für den Online-Multiplayer ([MultiplayerManager]):
 * Callbacks einer alten Verbindung dürfen eine neuere Sitzung weder
 * schließen noch deren State verändern.
 *
 * Hintergrund: Ein bösartiger Server kann das Socket einer beendeten
 * Sitzung offen halten. Kommen dann späte Callbacks (error/disconnect)
 * dieser alten Verbindung an, dürfen sie nicht die neue Sitzung treffen –
 * der Guard prüft deshalb die Identität (`===`) der aufrufenden Verbindung
 * gegen die aktuelle Sitzung.
 *
 * Bewusst ohne Android-Abhängigkeiten (reines Kotlin), damit das
 * Guard-Verhalten in Unit-Tests deterministisch prüfbar ist; der
 * [MultiplayerManager] delegiert alle Sitzungs-Callbacks hierher und
 * bezieht seine aktuelle Verbindung ausschließlich von hier.
 */
class MultiplayerSessionGuard {

    /** Aktuelle Verbindung; null = keine laufende Sitzung. */
    var current: GameConnection? = null
        private set

    /** Beginnt eine neue Sitzung mit [conn] als aktueller Verbindung. */
    fun begin(conn: GameConnection) {
        current = conn
    }

    /** True, genau wenn Callbacks von [conn] noch wirken dürfen. */
    fun isCurrent(conn: GameConnection?): Boolean = conn != null && current === conn

    /**
     * Lobby-Fehler von [conn]: Die meldende Verbindung wird immer
     * geschlossen – ihr `closed`-Flag unterdrückt ein späten onDisconnected
     * in [TcpGameConnection] an der Quelle. Beendet wird die Sitzung aber
     * nur, wenn [conn] die aktuelle Verbindung war.
     *
     * @return true, wenn [conn] die aktuelle Sitzung war (der Fehler darf
     *         angezeigt werden); false = veraltete Sitzung, ignorieren.
     */
    fun lobbyError(conn: GameConnection?): Boolean {
        if (conn == null) return false
        val wasCurrent = isCurrent(conn)
        conn.close()
        if (wasCurrent) current = null
        return wasCurrent
    }

    /**
     * Verbindungsabbruch von [conn]: Nur die aktuelle Sitzung darf
     * reagieren und wird beendet; späte Abbrüche alter Verbindungen
     * werden verworfen.
     *
     * @return true, wenn [conn] die aktuelle Sitzung war.
     */
    fun disconnected(conn: GameConnection?): Boolean {
        if (!isCurrent(conn)) return false
        current = null
        return true
    }

    /**
     * Beendet die aktuelle Sitzung (stop()) und gibt die Verbindung zurück,
     * die der Aufrufer noch sauber schließen soll (bye senden, close()).
     */
    fun end(): GameConnection? {
        val conn = current
        current = null
        return conn
    }
}
