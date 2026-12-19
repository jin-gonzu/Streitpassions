package com.example.streitpatience

/**
 * Geschwindigkeit des Computergegners: Verzögerung zwischen zwei
 * KI-Aktionen in Millisekunden. Einstellung im Settings-Dialog.
 */
enum class AiSpeed(val value: String, val delayMs: Long) {
    FAST("fast", 200L),
    NORMAL("normal", 1000L),
    SLOW("slow", 2000L);

    companion object {
        /** Parst den gespeicherten Wert; unbekannte/fehlende Werte ergeben NORMAL. */
        fun fromValue(value: String?): AiSpeed =
            entries.firstOrNull { it.value == value } ?: NORMAL
    }
}
