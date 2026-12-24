package com.example.streitpatience.ai.core

import java.util.Random

/** Laufzeitkontext einer Policy-Entscheidung innerhalb des aktuellen KI-Zugs. */
internal data class AiTurnContext(
    val player: Int,
    val loopGuard: Set<String>,
    val random: Random,
    val config: AiConfig,
    /** Bereits ausgeführte Tableau→Tableau-Aktionen im aktuellen Zug. */
    val tableauShuffles: Int = 0
)
