package com.example.streitpatience

/**
 * Schwierigkeitsgrade des Computergegners (Issue #17) – steuern nur, wie
 * unter den regelkonformen Zügen ausgewählt wird ([AiPlayer.bestMove]):
 *
 * - [EASY]: leichte, friedfertige KI mit eigener Zugauswahl in [EasyAi]:
 *   nur eigene Abbau-Züge, niemals auf gegnerische Stapel; mit Fehlerquote
 *   zufälliger statt bester Zug; übersieht Pflichtzüge und ruft nie "Stopp!".
 * - [MEDIUM]: wählt zur Hälfte den besten Zug, zur Hälfte zufällig; legt
 *   eingegrabene Karten nur als Notausgang frei, wenn kein regulärer Zug bleibt.
 * - [HARD]: wählt immer den besten Zug (bisherige Logik).
 *
 * Issue #36 füllt die Stufen mit den Heuristiken aus #31–#35 (Mapping siehe
 * [defaultLeadThreshold]/[defaultTrailThreshold] und die Stufen-Parameter in
 * [AiPlayer.bestMove]): HARD nutzt alles im vollen Umfang (Minimax-lite aus
 * #31 mit Faktor 0.5/Top-4, Phasen-Bewertung aus #35 ab den Standard-
 * Schwellwerten), MEDIUM bewertet Gegenzüge nur abgeschwächt (#31-light:
 * Faktor 0.25, Top-2) und schaltet die Phasen-Bewertung erst bei klarer
 * Führung bzw. klarem Rückstand um (weite Schwellwerte). Gegen vermeidbare
 * Blockaden darf MEDIUM eine Ausgrab-Kette mit Faktor 0.25 als Notausgang
 * spielen, aber nur ohne regulären bewerteten Kandidaten. EASY verzichtet ganz
 * auf Phasen-Modi; die Zugauswahl liegt vollständig in [EasyAi] (friedfertig
 * mit Fehlerquote).
 *
 * EASY und MEDIUM ziehen ihre Zufälligkeit aus einem seeded Random
 * ([AiPlayer] Konstruktor-Parameter `seed`), damit Unit-Tests deterministisch
 * sind. Reine Kotlin-Logik ohne Android-Abhängigkeiten.
 */
enum class AiDifficulty {
    EASY, MEDIUM, HARD;

    /**
     * Issue #36 (#17/#35): Standard-Restkartenschwelle, ab der die Stufe die
     * Spiellage als Führung wertet und auf Tempo umschaltet. Kann im
     * AiPlayer-Konstruktor individuell überschrieben werden.
     * - EASY: Phasen-/Rennbewertung deaktiviert (nie FUEHRUNG, nur Status quo),
     * - MEDIUM: erst bei klarem Vorsprung (6 Karten) Tempo spielen,
     * - HARD: bisheriger Standard aus Issue #35 (4 Karten).
     */
    internal val defaultLeadThreshold: Int
        get() = when (this) {
            EASY -> PHASE_DISABLED_THRESHOLD
            MEDIUM -> MEDIUM_PHASE_THRESHOLD
            HARD -> AiPlayer.DEFAULT_LEAD_THRESHOLD
        }

    /**
     * Issue #36 (#17/#35): Standard-Restkartenschwelle für den Rückstand
     * (Blockieren statt Tempo), analog [defaultLeadThreshold].
     */
    internal val defaultTrailThreshold: Int
        get() = when (this) {
            EASY -> PHASE_DISABLED_THRESHOLD
            MEDIUM -> MEDIUM_PHASE_THRESHOLD
            HARD -> AiPlayer.DEFAULT_TRAIL_THRESHOLD
        }

    companion object {
        /** Liest einen gespeicherten Namen; unlesbare Werte ergeben [default]. */
        fun parse(name: String?, default: AiDifficulty = MEDIUM): AiDifficulty =
            if (name == null) default
            else runCatching { valueOf(name) }.getOrDefault(default)

        /**
         * Issue #36: Deaktiviert die Phasen-Bewertung – mehr Karten als die
         * 52 des Decks kann keiner der beiden Spieler als Vorsprung haben.
         */
        private const val PHASE_DISABLED_THRESHOLD = 100

        /** Issue #36: MEDIUM schaltet erst bei klaren Lagen (6 Karten) um. */
        private const val MEDIUM_PHASE_THRESHOLD = 6
    }
}

/**
 * Spiellage im Rennen um die wenigsten Restkarten (Issue #35): Wer zuerst
 * Hand, Ablage und Dreizehner leer hat, gewinnt – das Verhältnis der
 * Restkarten beider Spieler bestimmt, welche Zugart scoreMove() bevorzugt:
 *
 * - [FUEHRUNG]: Die KI hat deutlich weniger Restkarten als der Gegner –
 *   Tempo-Züge (Ass-Stapel-Züge, eigene Ausspielzüge aufs Tableau) werden
 *   bevorzugt, Blockier-Züge gedämpft.
 * - [RUECKSTAND]: Die KI hat deutlich mehr Restkarten – Blockier-Züge
 *   (Streit auf gegnerische Stapel) werden bevorzugt, um den Gegner zu
 *   bremsen, statt die gemeinsamen Ass-Stapel mitzufüttern.
 * - [STATUS_QUO]: Ausgeglichene Lage – bisherige Basis-Bewertung.
 *
 * Die Schwellwerte sind Konstruktor-Parameter des AiPlayer (für die
 * Schwierigkeitsgrade aus Issue #17 konfigurierbar; null = Stufen-Default
 * der Schwierigkeit, Issue #36: EASY aus, MEDIUM weite Schwellwerte,
 * HARD Standard).
 */
enum class AiPhase {
    FUEHRUNG,
    RUECKSTAND,
    STATUS_QUO
}
