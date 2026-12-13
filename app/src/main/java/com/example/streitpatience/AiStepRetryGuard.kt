package com.example.streitpatience

/**
 * Fehler-Robustheit des KI-Schritts (Issue #36, GameView.aiStep()).
 *
 * Zählt aufeinanderfolgende Fehlversuche eines KI-Schritts: Gelingt ein
 * Schritt ([onSuccess]), wird der Zähler zurückgesetzt; schlägt er
 * wiederholt fehl ([onFailure]), gibt der Aufrufer den Endlos-Retry nach
 * dem Schwellwert [maxConsecutiveErrors] auf und behandelt den KI-Zug als
 * 'passen' (siehe GameView.aiStep).
 *
 * Reine Kotlin-Logik ohne Android-Abhängigkeiten, damit die Abbruchlogik
 * in Unit-Tests prüfbar ist (AiPlayerTest).
 */
class AiStepRetryGuard(
    private val maxConsecutiveErrors: Int = MAX_CONSECUTIVE_ERRORS
) {

    private var consecutiveErrors = 0

    /** Aktuelle Zahl aufeinanderfolgender Fehler (lesbar für Logs und Tests). */
    val errors: Int
        get() = consecutiveErrors

    /** Meldet einen erfolgreichen KI-Schritt und setzt den Fehlerzähler zurück. */
    fun onSuccess() {
        consecutiveErrors = 0
    }

    /**
     * Meldet einen fehlgeschlagenen KI-Schritt (Exception).
     * @return true, sobald der Schwellwert erreicht oder überschritten ist –
     *   der Aufrufer soll den Retry dann abbrechen.
     */
    fun onFailure(): Boolean {
        consecutiveErrors++
        return consecutiveErrors >= maxConsecutiveErrors
    }

    /** Setzt den Fehlerzähler zurück (z. B. zu Beginn eines neuen KI-Zugs). */
    fun reset() {
        consecutiveErrors = 0
    }

    companion object {
        /** Issue #36: Nach dieser Zahl aufeinanderfolgender Fehler wird abgebrochen. */
        const val MAX_CONSECUTIVE_ERRORS = 3
    }
}
