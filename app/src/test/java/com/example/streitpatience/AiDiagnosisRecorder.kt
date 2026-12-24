package com.example.streitpatience

import com.example.streitpatience.ai.core.ProgressClassifier
import com.example.streitpatience.ai.core.ProgressKind

/**
 * Diagnose-Zähler einer Partie (pro Spieler oder gesamt).
 * Kompaktformat F/V/VF/S = Fortschritt / vermeidbar / vermeidbarFriedlich / Sackgasse.
 */
internal data class DiagCounts(
    val fortschritt: Int = 0,
    val vermeidbar: Int = 0,
    val vermeidbarFriedlich: Int = 0,
    val sackgasse: Int = 0
) {
    fun compact(): String = "$fortschritt/$vermeidbar/$vermeidbarFriedlich/$sackgasse"

    operator fun plus(other: DiagCounts): DiagCounts = DiagCounts(
        fortschritt + other.fortschritt,
        vermeidbar + other.vermeidbar,
        vermeidbarFriedlich + other.vermeidbarFriedlich,
        sackgasse + other.sackgasse
    )
}

/** Mutable Zähler während einer laufenden Partie. */
internal class DiagCounter {
    var fortschritt = 0
    var vermeidbar = 0
    var vermeidbarFriedlich = 0
    var sackgasse = 0

    fun snapshot(): DiagCounts = DiagCounts(fortschritt, vermeidbar, vermeidbarFriedlich, sackgasse)
}

/**
 * Diagnose-Protokollierung für die KI-gegen-KI-Simulation
 * ([AiVsAiSimulationTest]): klassifiziert jede gewählte Aktion vor ihrer
 * Ausführung und zählt – getrennt pro Spieler – Fortschritt, vermeidbare
 * Nicht-Fortschritte und echte Sackgassen. Rein beobachtend – verändert
 * das Spiel nicht.
 *
 * Klassifikation je Aktion (Details in [ProgressClassifier]):
 * - gewählte Aktion mit Fortschritt -> fortschritt
 * - gewählte Aktion ohne Fortschritt, aber legale Fortschrittsalternative
 *   vorhanden -> vermeidbar (bzw. vermeidbarFriedlich, wenn die
 *   Alternative im friedlichen EASY-Wertebereich liegt, also kein Streit)
 * - gewählte Aktion ohne Fortschritt und ohne jede Fortschrittsalternative
 *   -> sackgasse (echte Sackgasse, kein vermeidbarer Fehler)
 */
internal class AiDiagnosisRecorder(private val maxRecent: Int = 32) {

    private val counters = arrayOf(DiagCounter(), DiagCounter())
    private val recent = ArrayDeque<String>()

    /** Protokolliert eine gewählte Aktion auf dem noch unveränderten Spielstand. */
    fun record(game: Game, player: Int, action: AiAction, step: Int) {
        val counter = counters[player]
        val kind = ProgressClassifier.classifyAction(game, player, action)
        val alternatives = ProgressClassifier.legalAlternatives(game, player)
        val progressAlts = alternatives.filter {
            ProgressClassifier.classifyAction(game, player, it) != ProgressKind.NONE
        }
        val peacefulProgress = progressAlts.filter {
            ProgressClassifier.isPeacefulTarget(player, it)
        }
        when {
            kind != ProgressKind.NONE -> counter.fortschritt++
            progressAlts.isNotEmpty() -> {
                counter.vermeidbar++
                if (peacefulProgress.isNotEmpty()) counter.vermeidbarFriedlich++
            }
            else -> counter.sackgasse++
        }

        val line = buildString {
            append('#').append(step).append(" p").append(player)
            append(" wahl=").append(describe(action))
            append(" klasse=").append(kind.name)
            append(" legale=").append(alternatives.size)
            append(" fortschrittAlts=").append(progressAlts.size)
            append(" friedlich=").append(peacefulProgress.size)
            if (kind == ProgressKind.NONE && progressAlts.isNotEmpty()) {
                append(" alts=[")
                append(progressAlts.take(3).joinToString("; ") { describe(it) })
                if (progressAlts.size > 3) append("; ...")
                append(']')
            }
        }
        recent.addLast(line)
        while (recent.size > maxRecent) recent.removeFirst()
    }

    /** Zählerstand eines Spielers (0 oder 1). */
    fun counts(player: Int): DiagCounts = counters[player].snapshot()

    /** Zählerstand beider Spieler zusammen. */
    fun total(): DiagCounts = counters[0].snapshot() + counters[1].snapshot()

    /** Kompakte Zusammenfassung für Berichtszeilen: p0[..] p1[..] gesamt[..]. */
    fun summaryLine(): String =
        "p0[${counts(0).compact()}] p1[${counts(1).compact()}] gesamt[${total().compact()}]"

    /** Die letzten Diagnose-Zeilen (begrenzt auf [maxRecent]). */
    fun recentLines(): List<String> = recent.toList()

    private fun describe(action: AiAction): String = when (action) {
        is AiAction.Play -> "${pileLabel(action.from)}->${pileLabel(action.to)}"
        is AiAction.PlaySequence ->
            "${pileLabel(action.from)}#${action.startIndex}->${pileLabel(action.to)}"
        AiAction.TapHand -> "TapHand"
        AiAction.TapReserve -> "TapReserve"
        AiAction.None -> "None"
    }

    private fun pileLabel(pile: Pile): String {
        val top = pile.top
        val card = top?.let { "${it.suit.symbol}${it.rankText}" } ?: "--"
        return "${pile.type}[o${pile.owner}]{$card}"
    }
}
