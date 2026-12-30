package com.example.streitpatience

import com.example.streitpatience.ai.policy.EasyPolicy

/**
 * Schwierigkeitsgrade des Computergegners (Issue #17) – steuern nur, wie
 * unter den regelkonformen Zügen ausgewählt wird:
 *
 * - [EASY]: lernfreundliche Zugauswahl in [EasyPolicy] mit einfachen eigenen
 *   Abbau-Zügen, niemals auf gegnerische Stapel. Standardmässig wählen 65 %
 *   direkt den besten Kandidaten, sonst kommt ein zufälliger Kandidat aus den
 *   besten wenigen. Pflichtzüge werden regelkonform ausgeführt, "Stopp!" nie gerufen.
 * - [MEDIUM]: wählt deterministisch den besten aktuellen Greedy-Score, ohne
 *   Zufallsauswahl, Zug-Simulation oder Wissen über verdeckte Folgekarten.
 *   Angriffe werden um 25 % reduziert; Phasen-Modi greifen erst ab 6 Karten
 *   Unterschied.
 * - [HARD]: bisherige Logik mit bester Zugauswahl, Gegenzug-Bewertung,
 *   Ausgrab-Ketten und Zugplanung mit Simulation.
 * - [EXPERT]: suchbasierte 2-Ply-Minimax-Auswahl in [ExpertPolicy] über der
 *   HARD-Heuristik; bisher nur in Simulationen und Tests verwendet, nicht
 *   im Startmenü angeboten.
 *
 * Die Karten-Zugauswahlimplementierungen liegen hinter [KiStrategy]:
 * [EasyPolicy] für EASY, [GreedyAi] für MEDIUM/HARD und [ExpertPolicy]
 * für EXPERT.
 *
 * Nur EASY zieht seine Zufälligkeit aus einem seeded Random ([AiPlayer]
 * Konstruktor-Parameter `seed`), damit Unit-Tests deterministisch sind.
 * Reine Kotlin-Logik ohne Android-Abhängigkeiten.
 */
enum class AiDifficulty {
    EASY, MEDIUM, HARD, EXPERT;

    /**
     * Issue #36 (#17/#35): Standard-Restkartenschwelle, ab der die Stufe die
     * Spiellage als Führung wertet und auf Tempo umschaltet. Kann im
     * AiPlayer-Konstruktor individuell überschrieben werden.
     * - EASY: Phasen-/Rennbewertung deaktiviert (nie FUEHRUNG, nur Status quo),
     * - MEDIUM: erst bei klarem Vorsprung (6 Karten) Tempo spielen,
     * - HARD: bisheriger Standard aus Issue #35 (4 Karten),
     * - EXPERT: wie HARD (4 Karten).
     */
    internal val defaultLeadThreshold: Int
        get() = when (this) {
            EASY -> PHASE_DISABLED_THRESHOLD
            MEDIUM -> MEDIUM_PHASE_THRESHOLD
            HARD, EXPERT -> AiPlayer.DEFAULT_LEAD_THRESHOLD
        }

    /**
     * Issue #36 (#17/#35): Standard-Restkartenschwelle für den Rückstand
     * (Blockieren statt Tempo), analog [defaultLeadThreshold].
     */
    internal val defaultTrailThreshold: Int
        get() = when (this) {
            EASY -> PHASE_DISABLED_THRESHOLD
            MEDIUM -> MEDIUM_PHASE_THRESHOLD
            HARD, EXPERT -> AiPlayer.DEFAULT_TRAIL_THRESHOLD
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
