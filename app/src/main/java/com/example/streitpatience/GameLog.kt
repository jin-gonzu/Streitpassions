package com.example.streitpatience

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Einfacher In-Memory-Ringbuffer für Debug-Logs.
 * Nur in Debug-Builds befüllt (Aufrufer prüft BuildConfig.DEBUG).
 * Exportierbar als Text (z. B. per Share-Intent).
 * Spiegelt in Debug-Builds zusätzlich nach logcat (Tag „GameLog"),
 * damit `adb logcat -s GameLog` das komplette Log live liefert.
 */
object GameLog {

    private const val TAG = "GameLog"
    private const val MAX_ENTRIES = 2000

    /** Markiert den Beginn einer Partie im Logcat für den aktuellen Spiel-Export. */
    const val GAME_START_MARKER = "=== NEUES SPIEL ==="

    private val entries = ArrayDeque<String>()
    private val timestampFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun add(message: String) {
        if (muted) return
        val ts = timestampFormat.format(Date())
        val line = "$ts $message"
        entries.addLast(line)
        while (entries.size > MAX_ENTRIES) entries.removeFirst()
        if (BuildConfig.DEBUG) Log.d(TAG, message)
    }

    /**
     * Stummschaltung für KI-Simulationen (planTurn, rankByOpponentReply):
     * Aufrufe von [add] während [muted] == true werden verworfen, damit
     * simulierte Züge (sim.move auf einer Kopie) nicht das Log verpesten.
     * Verschachtelte Aufrufer müssen den vorherigen Wert speichern und in `finally`
     * wiederherstellen, damit ein innerer Simulation-Scope den äußeren nicht aufhebt.
     */
    @Volatile
    var muted: Boolean = false

    @Synchronized
    fun dump(): String = entries.joinToString("\n")

    @Synchronized
    fun clear() {
        entries.clear()
        if (BuildConfig.DEBUG) Log.d(TAG, GAME_START_MARKER)
    }

    /** Kurze Beschreibung einer Karte für Log-Ausgaben. */
    fun card(c: Card?): String =
        if (c == null) "--"
        else "${c.suit.symbol}${c.rank}${if (c.faceUp) "" else "?"}"

    /** Kurze Beschreibung eines Stapels: Typ, Owner, oberste Karte. */
    fun pile(p: Pile): String =
        "${p.type}[owner=${p.owner}]:${card(p.top)}(n=${p.cards.size})"
}
