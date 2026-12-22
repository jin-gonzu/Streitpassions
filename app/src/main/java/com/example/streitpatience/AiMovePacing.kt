package com.example.streitpatience

/**
 * Sichtbares Tempo der KI-Einzelschritte (TODO „KI baut in einem Zug eine
 * Folge auf eine Spalte auf – wirkt wie 2 Karten auf einmal“): Die KI spielt
 * regelkonform einzelne Züge (Sequenz-Züge bleiben Hausregel AUS), aber bei
 * schnellem Tempo verschmelzen zwei aufeinanderfolgende Einzelzüge auf
 * derselben Spalte optisch zu einem scheinbaren Sequenz-Zug. Zwei Maßnahmen
 * machen die Einzelzüge sichtbar (GameView/GameViewRenderer):
 *
 * 1. Mindest-Sichtzeit: Jeder KI-Kartenzug bleibt [MOVE_MIN_VISIBLE_MS] auf
 *    dem Brett, bevor der nächste KI-Schritt folgt – unabhängig vom
 *    eingestellten Tempo ([AiSpeed]). Nicht-Kartenzüge (Aufdecken, Wenden,
 *    Passen) behalten das eingestellte Tempo.
 * 2. Ziel-Puls: Genau über dieses Fenster blendet eine kurze, abklingende
 *    Hervorhebung des Zielfelds ein – bei einem Folgeaufbau auf derselben
 *    Spalte landen damit zwei deutlich getrennte Pulse.
 *
 * Reine Berechnung ohne Android-Abhängigkeiten, damit sie in Unit-Tests
 * geprüft werden kann.
 */
internal object AiMovePacing {

    /** Mindest-Sichtzeit eines KI-Kartenzugs in Millisekunden. */
    const val MOVE_MIN_VISIBLE_MS = 600L

    /**
     * Effektive Verzögerung bis zum nächsten KI-Schritt: mindestens das
     * eingestellte Tempo [configuredDelayMs], aber so, dass ein Kartenzug
     * zum Zeitpunkt [lastMoveAtMs] zum Zeitpunkt [nowMs] mindestens noch die
     * Restzeit seiner Mindest-Sichtzeit sichtbar bleibt. Ohne Kartenzug seit
     * Zugbeginn ([lastMoveAtMs] == null) gilt unverändert das eingestellte
     * Tempo.
     */
    fun nextStepDelayMs(configuredDelayMs: Long, nowMs: Long, lastMoveAtMs: Long?): Long {
        if (lastMoveAtMs == null) return configuredDelayMs
        val remainingVisibleMs = MOVE_MIN_VISIBLE_MS - (nowMs - lastMoveAtMs)
        return maxOf(configuredDelayMs, remainingVisibleMs.coerceAtLeast(0L))
    }

    /**
     * Abklingender Verlauf (1f → 0f) des Ziel-Pulses eines Kartenzugs zum
     * Zeitpunkt [nowMs]; null, wenn kein Kartenzug vorliegt oder das
     * Sichtbarkeitsfenster abgelaufen ist. Negative Werte (Uhr in der
     * Vergangenheit) liefern ebenfalls null.
     */
    fun flashProgress(nowMs: Long, moveAtMs: Long?): Float? {
        if (moveAtMs == null) return null
        val elapsedMs = nowMs - moveAtMs
        if (elapsedMs < 0 || elapsedMs >= MOVE_MIN_VISIBLE_MS) return null
        return 1f - elapsedMs.toFloat() / MOVE_MIN_VISIBLE_MS
    }
}
