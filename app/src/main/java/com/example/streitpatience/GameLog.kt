package com.example.streitpatience

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Einfacher In-Memory-Ringbuffer für Debug-Logs.
 * Nur in Debug-Builds befüllt (Aufrufer prüft BuildConfig.DEBUG).
 * Exportierbar als Text (z. B. per Share-Intent).
 */
object GameLog {

    private const val MAX_ENTRIES = 2000

    private val entries = ArrayDeque<String>()
    private val timestampFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun add(message: String) {
        val ts = timestampFormat.format(Date())
        entries.addLast("$ts $message")
        while (entries.size > MAX_ENTRIES) entries.removeFirst()
    }

    @Synchronized
    fun dump(): String = entries.joinToString("\n")

    @Synchronized
    fun clear() = entries.clear()

    /** Kurze Beschreibung einer Karte für Log-Ausgaben. */
    fun card(c: Card?): String =
        if (c == null) "--"
        else "${c.suit.symbol}${c.rank}${if (c.faceUp) "" else "?"}"

    /** Kurze Beschreibung eines Stapels: Typ, Owner, oberste Karte. */
    fun pile(p: Pile): String =
        "${p.type}[owner=${p.owner}]:${card(p.top)}(n=${p.cards.size})"
}
