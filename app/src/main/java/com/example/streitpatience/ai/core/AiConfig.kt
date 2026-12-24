package com.example.streitpatience.ai.core

/** Konfigurationswerte der KI-Policies; Defaults entsprechen dem lernfreundlichen EASY. */
data class AiConfig(
    val easyBestMoveProbability: Double = 0.65,
    val easyRandomCandidateCount: Int = 3,
    val easyMaxTableauShuffles: Int = 4
) {
    init {
        require(easyBestMoveProbability in 0.0..1.0) {
            "easyBestMoveProbability muss in 0.0..1.0 liegen"
        }
        require(easyRandomCandidateCount > 0) { "easyRandomCandidateCount muss > 0 sein" }
        require(easyMaxTableauShuffles >= 0) { "easyMaxTableauShuffles muss >= 0 sein" }
    }
}
