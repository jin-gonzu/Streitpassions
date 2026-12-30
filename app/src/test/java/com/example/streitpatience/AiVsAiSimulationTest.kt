package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque

private const val MAX_AI_SIM_ACTIONS = 150

private fun cappedActionLimit(value: Int): Int = value.coerceAtMost(MAX_AI_SIM_ACTIONS)

private fun actionLimit(value: Int, allowLong: Boolean): Int =
    if (allowLong) value else cappedActionLimit(value)

/** Liest eine Seed-Liste: ein Seed pro Zeile, `#`-Kommentare und Leerzeilen werden übersprungen. */
private fun readSeedFile(file: File): List<Long> =
    file.readLines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { line ->
            line.toLongOrNull()
                ?: throw IllegalArgumentException("Ungültiger Seed in ${file.path}: $line")
        }

/**
 * Headless KI-gegen-KI-Simulation. Start über simulate-ai.sh oder mit
 * AI_SIM_GAMES>0 und --tests "com.example.streitpatience.AiVsAiSimulationTest".
 * Alternativ definiert AI_SIM_SEED_FILE eine Datei mit einem Seed pro Zeile
 * (Benchmark-Pools, siehe simulations/benchmark-baseline.sh).
 * Ohne AI_SIM_GAMES wird der konfigurierbare Lauf in der normalen Suite übersprungen.
 * Standard sind höchstens 150 Aktionen pro Partie; nur AI_SIM_ALLOW_LONG=true
 * erlaubt ein größeres Fenster für ausdrückliche Langzeit-Diagnosen. LIMIT ist kein Fehler und
 * erhält wie REMIS einen Zustandsbericht (`limit-<seed>.txt`).
 *
 * Diagnose (AiDiagnosisRecorder via AiPlayer.onActionChosen): Vor jeder Aktion
 * werden gewählte Aktion, legale Alternativen und Fortschrittsalternativen
 * protokolliert und in Fortschritt / vermeidbare Wiederholung / Sackgasse
 * klassifiziert. Die Zähler stehen getrennt pro Spieler in summary.txt
 * (DIAGNOSE-Zeile), results.txt (diag0/diag1 = F/V/VF/S) und in jedem
 * draw-/limit-/failure-Bericht (diagnose=p0[..] p1[..] gesamt[..]).
 */
class AiVsAiSimulationTest {

    @Test
    fun configuredAiVsAiSimulation() {
        val config = Config.fromEnvironment()
        val seeds = config.seedFile?.let { readSeedFile(File(it)) }
            ?: (config.firstSeed until config.firstSeed + config.games).toList()
        assumeTrue(
            "Keine Seeds konfiguriert (AI_SIM_GAMES=0 ohne AI_SIM_SEED_FILE); " +
                "Simulation nur auf ausdrücklichen Aufruf",
            seeds.isNotEmpty()
        )
        val reportDir = File(config.reportDir)
        check(reportDir.isDirectory || reportDir.mkdirs()) {
            "Berichtverzeichnis konnte nicht erstellt werden: ${config.reportDir}"
        }

        val previousMuted = GameLog.muted
        val results = mutableListOf<GameResult>()
        try {
            GameLog.muted = true
            for (seed in seeds) {
                results.add(runGame(seed, config, reportDir))
            }
        } finally {
            GameLog.muted = previousMuted
        }

        val seedLabel = config.seedFile?.let { "Datei $it (${seeds.size} Seeds)" }
            ?: "${config.firstSeed}..${config.firstSeed + results.size - 1}"
        val summary = summary(results, config, reportDir, seedLabel)
        File(reportDir, "summary.txt").writeText(summary)
        File(reportDir, "results.txt").writeText(
            results.joinToString("\n", postfix = "\n") { it.line() }
        )
        println(summary)
        assertTrue(summary, results.all { it.failure == null })
    }

    @Test
    fun cardInvariantAcceptsCompleteGame() {
        assertNull(cardError(Game()))
    }

    @Test
    fun cardInvariantDetectsMissingCard() {
        val game = Game()
        game.hands[0].cards.removeAt(game.hands[0].cards.lastIndex)
        assertNotNull(cardError(game))
    }

    @Test
    fun actionWindowNeverExceeds150ActionsByDefault() {
        assertEquals(150, cappedActionLimit(20_000))
        assertEquals(150, cappedActionLimit(150))
        assertEquals(75, cappedActionLimit(75))
        assertEquals(150, actionLimit(20_000, allowLong = false))
        assertEquals(20_000, actionLimit(20_000, allowLong = true))
    }

    @Test
    fun seedFileParsingReadsSeedsAndSkipsComments() {
        val file = Files.createTempFile("streitpassions-seeds", ".txt").toFile()
        try {
            file.writeText("# Kommentar\n\n42\n-7\n  13  \n")
            assertEquals(listOf(42L, -7L, 13L), readSeedFile(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun seedFileParsingRejectsInvalidLines() {
        val file = Files.createTempFile("streitpassions-seeds", ".txt").toFile()
        try {
            file.writeText("42\nabc\n")
            val error = assertThrows(IllegalArgumentException::class.java) { readSeedFile(file) }
            assertTrue(error.message!!.contains("abc"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun reachedActionWindowIsNeutralLimit() {
        val result = GameResult(
            seed = 1L,
            winner = null,
            draw = false,
            steps = 150,
            stoppAgainst0 = 0,
            stoppAgainst1 = 0,
            rest0 = 1,
            rest1 = 1,
            limitReached = true,
            failure = null
        )
        assertEquals("LIMIT", result.outcome())
    }

    @Test
    fun reachedActionWindowWritesLimitReport() {
        val reportDir = Files.createTempDirectory("streitpassions-limit-report").toFile()
        try {
            val config = Config(
                games = 1,
                firstSeed = 53L,
                player0 = AiDifficulty.HARD,
                player1 = AiDifficulty.HARD,
                maxActions = 1,
                maxTurnActions = 1000,
                reportDir = reportDir.absolutePath,
                rules = GameRules()
            )

            val result = runGame(53L, config, reportDir)

            assertNull(result.failure)
            assertTrue(result.limitReached)
            val report = File(reportDir, "limit-53.txt")
            assertTrue(report.isFile)
            val text = report.readText()
            assertTrue(text.contains("ergebnis=LIMIT"))
            assertTrue(text.contains("rest=${result.rest0}/${result.rest1}"))
            assertTrue(text.contains("diagnose=p0["))
            assertTrue(text.contains("gesamt["))
            assertTrue(text.contains("letzte Ereignisse:"))
            assertTrue(text.contains("letzte Diagnosen:"))
            assertTrue(text.contains("zustand="))
            assertTrue(!File(reportDir, "draw-53.txt").exists())
        } finally {
            reportDir.deleteRecursively()
        }
    }

    private fun runGame(seed: Long, config: Config, reportDir: File): GameResult {
        val game = Game()
        game.newGame(seed)
        game.rules = config.rules
        game.aiVsAi = true
        game.vsAi = false
        val ais = arrayOf(
            AiPlayer(0, config.player0, seed = seed + 1009L),
            AiPlayer(1, config.player1, seed = seed + 2017L)
        )

        var steps = 0
        var turnSteps = 0
        var turnPlayer = game.currentPlayer
        var stoppAgainst0 = 0
        var stoppAgainst1 = 0
        var failure: Failure? = null
        val recent = ArrayDeque<String>()
        val turnStates = mutableMapOf<String, Int>()
        val loopVisitLimit = 3

        // Diagnose: protokolliert jede gewählte Aktion vor der Ausführung
        // (gewählte Aktion, legale Alternativen, Fortschrittsalternativen).
        // Rein beobachtend – das Spielverhalten bleibt unverändert.
        val recorder = AiDiagnosisRecorder()
        for (p in 0..1) {
            ais[p].onActionChosen = { g, action ->
                recorder.record(g, g.currentPlayer, action, steps)
            }
        }

        try {
            cardError(game)?.let {
                failure = Failure("KARTEN", 0, game.currentPlayer, it)
            }
            while (failure == null && !game.isGameOver() && steps < config.maxActions) {
                val current = game.currentPlayer
                if (current != turnPlayer) {
                    turnPlayer = current
                    turnSteps = 0
                    turnStates.clear()
                }

                val offender = game.stoppClaimableFor
                if (offender != null) {
                    if (offender !in 0..1) {
                        failure = Failure("STOPP_STATUS", steps, current, "Ungültiger Säumiger: $offender")
                        break
                    }
                    val claimer = 1 - offender
                    if (ais[claimer].claimStoppIfClaimable(game)) {
                        steps++
                        if (offender == 0) stoppAgainst0++ else stoppAgainst1++
                        addRecent(recent, "#$steps p$claimer STOPP gegen p$offender")
                        cardError(game)?.let {
                            failure = Failure("KARTEN", steps, claimer, it)
                        }
                        turnPlayer = game.currentPlayer
                        turnSteps = 0
                        turnStates.clear()
                        continue
                    }
                }

                val player = game.currentPlayer
                val beforeBoard = boardKey(game)
                val stateKey = "$player|${game.stoppClaimableFor}|${game.stoppHint}|$beforeBoard"
                val visits = (turnStates[stateKey] ?: 0) + 1
                turnStates[stateKey] = visits
                if (visits >= loopVisitLimit) {
                    failure = Failure(
                        "LOOP", steps, player,
                        "Brettzustand vor Schritt ${steps + 1} zum $visits. Mal im selben Zug"
                    )
                    break
                }
                val beforeHistory = game.moveHistory.size
                steps++
                turnSteps++
                val executed = ais[player].executeNext(game)
                if (!executed) {
                    failure = Failure("EXECUTE_FALSE", steps, player, "executeNext lieferte false")
                    break
                }

                if (game.moveHistory.size > beforeHistory) {
                    val entry = game.moveHistory.last()
                    addRecent(
                        recent,
                        "#$steps p$player ${entry.kind} ${pileLabel(game, entry.from)}" +
                            " -> ${pileLabel(game, entry.to)} ${cardLabel(entry.card)}"
                    )
                } else {
                    addRecent(recent, "#$steps p$player ohne Historie-Eintrag")
                }

                if (game.currentPlayer == player && boardKey(game) == beforeBoard) {
                    failure = Failure("NO_PROGRESS", steps, player, "Aktion ohne Zustandsänderung")
                    break
                }
                val cardFailure = cardError(game)
                if (cardFailure != null) {
                    failure = Failure("KARTEN", steps, player, cardFailure)
                    break
                }

                if (game.currentPlayer != player) {
                    turnPlayer = game.currentPlayer
                    turnSteps = 0
                    turnStates.clear()
                } else if (turnSteps >= config.maxTurnActions && steps < config.maxActions && !game.isGameOver()) {
                    failure = Failure(
                        "TURN_LIMIT", steps, player,
                        "maxTurnActions=${config.maxTurnActions} ohne Zugwechsel erreicht"
                    )
                    break
                }
            }
        } catch (e: Exception) {
            failure = Failure(
                "EXCEPTION", steps, game.currentPlayer,
                "${e.javaClass.simpleName}: ${e.message}", e.stackTraceToString()
            )
        }

        val finalFailure = failure
        val limitReached = finalFailure == null && !game.isGameOver() && steps >= config.maxActions
        if (finalFailure != null) {
            writeFailure(reportDir, seed, config, game, finalFailure, recent, recorder)
        } else if (game.isDraw) {
            writeStateReport(reportDir, seed, config, game, recent, recorder, outcome = "REMIS", filePrefix = "draw")
        } else if (limitReached) {
            writeStateReport(reportDir, seed, config, game, recent, recorder, outcome = "LIMIT", filePrefix = "limit")
        }
        return GameResult(
            seed = seed,
            winner = game.winner,
            draw = game.isDraw,
            steps = steps,
            stoppAgainst0 = stoppAgainst0,
            stoppAgainst1 = stoppAgainst1,
            rest0 = remainingCards(game, 0),
            rest1 = remainingCards(game, 1),
            limitReached = limitReached,
            failure = finalFailure,
            diag0 = recorder.counts(0),
            diag1 = recorder.counts(1)
        )
    }

    private fun writeFailure(
        reportDir: File,
        seed: Long,
        config: Config,
        game: Game,
        failure: Failure,
        recent: ArrayDeque<String>,
        recorder: AiDiagnosisRecorder
    ) {
        val state = runCatching { game.serialize() }
            .getOrElse { "Serialisierung fehlgeschlagen: $it" }
        val text = buildString {
            appendLine("seed=$seed")
            appendLine("matchup=${config.player0} vs ${config.player1}")
            appendLine("rules=${config.ruleLabel()}")
            appendLine("failure=${failure.kind} step=${failure.step} player=${failure.player}")
            appendLine("detail=${failure.detail}")
            failure.stacktrace?.let {
                appendLine("stacktrace:")
                appendLine(it)
            }
            appendLine("diagnose=${recorder.summaryLine()}")
            appendLine("letzte Ereignisse:")
            recent.forEach(::appendLine)
            appendLine("letzte Diagnosen:")
            recorder.recentLines().forEach(::appendLine)
            appendLine("zustand=$state")
        }
        File(reportDir, "failure-$seed.txt").writeText(text)
    }

    private fun writeStateReport(
        reportDir: File,
        seed: Long,
        config: Config,
        game: Game,
        recent: ArrayDeque<String>,
        recorder: AiDiagnosisRecorder,
        outcome: String,
        filePrefix: String
    ) {
        val state = runCatching { game.serialize() }
            .getOrElse { "Serialisierung fehlgeschlagen: $it" }
        val text = buildString {
            appendLine("seed=$seed")
            appendLine("matchup=${config.player0} vs ${config.player1}")
            appendLine("rules=${config.ruleLabel()}")
            appendLine("ergebnis=$outcome")
            appendLine("rest=${remainingCards(game, 0)}/${remainingCards(game, 1)}")
            appendLine("diagnose=${recorder.summaryLine()}")
            appendLine("letzte Ereignisse:")
            recent.forEach(::appendLine)
            appendLine("letzte Diagnosen:")
            recorder.recentLines().forEach(::appendLine)
            appendLine("zustand=$state")
        }
        File(reportDir, "$filePrefix-$seed.txt").writeText(text)
    }

    private fun summary(results: List<GameResult>, config: Config, reportDir: File, seedLabel: String): String {
        val failures = results.filter { it.failure != null }
        val completed = results.count { it.failure == null && (it.winner != null || it.draw) }
        val limits = results.count { it.limitReached }
        return buildString {
            appendLine(
                "AI-Simulation: ${results.size}x ${config.player0} (p0) vs ${config.player1} (p1), " +
                    "Seeds $seedLabel, " +
                    "Fenster=${config.maxActions} Aktionen"
            )
            appendLine("Regeln: ${config.ruleLabel()}")
            appendLine(
                "BEENDET=$completed LIMIT=$limits " +
                    "SIEG_0=${results.count { it.failure == null && it.winner == 0 }} " +
                    "SIEG_1=${results.count { it.failure == null && it.winner == 1 }} " +
                    "REMIS=${results.count { it.failure == null && it.draw }} " +
                    "FEHLER=${failures.size} " +
                    "STOPP=${results.sumOf { it.stoppAgainst0 + it.stoppAgainst1 }} " +
                    "SCHRITTE=${results.sumOf { it.steps.toLong() }}"
            )
            appendLine(
                "DIAGNOSE p0 F/V/VF/S=${results.sumOf { it.diag0.fortschritt }}/" +
                    "${results.sumOf { it.diag0.vermeidbar }}/" +
                    "${results.sumOf { it.diag0.vermeidbarFriedlich }}/" +
                    "${results.sumOf { it.diag0.sackgasse }} " +
                    "p1 F/V/VF/S=${results.sumOf { it.diag1.fortschritt }}/" +
                    "${results.sumOf { it.diag1.vermeidbar }}/" +
                    "${results.sumOf { it.diag1.vermeidbarFriedlich }}/" +
                    "${results.sumOf { it.diag1.sackgasse }} " +
                    "(F=Fortschritt V=vermeidbar VF=vermeidbar friedlich S=Sackgasse;" +
                    " pro Partie diag0/diag1 in results.txt, Details in den Berichten)"
            )
            failures.take(10).forEach { result ->
                val failure = result.failure!!
                appendLine(
                    "FEHLER seed=${result.seed} ${failure.kind} schritt=${failure.step} " +
                        "p=${failure.player} ${failure.detail.oneLine()} datei=failure-${result.seed}.txt"
                )
            }
            if (failures.size > 10) appendLine("... ${failures.size - 10} weitere Fehler in results.txt")
            appendLine("Berichte: ${reportDir.absolutePath}")
        }
    }

    private data class Config(
        val games: Int,
        val firstSeed: Long,
        val seedFile: String? = null,
        val player0: AiDifficulty,
        val player1: AiDifficulty,
        val maxActions: Int,
        val maxTurnActions: Int,
        val reportDir: String,
        val rules: GameRules
    ) {
        init {
            require(games >= 0) { "AI_SIM_GAMES muss >= 0 sein" }
            require(maxActions > 0) { "AI_SIM_MAX_ACTIONS muss > 0 sein" }
            require(maxTurnActions > 0) { "AI_SIM_MAX_TURN_ACTIONS muss > 0 sein" }
            require(reportDir.isNotBlank()) { "AI_SIM_REPORT_DIR darf nicht leer sein" }
        }

        fun ruleLabel(): String =
            "stopp=${rules.stoppRuleEnabled},hand=${rules.handCardRule}," +
                "folgen=${rules.sequenceMovesEnabled},waste=${rules.wasteCardsPlayable}," +
                "autoReserve=${rules.autoRevealReserveTop}"

        companion object {
            fun fromEnvironment() = Config(
                games = envInt("AI_SIM_GAMES", 0),
                firstSeed = envLong("AI_SIM_SEED", 1L),
                seedFile = System.getenv("AI_SIM_SEED_FILE")?.takeIf { it.isNotBlank() },
                player0 = envDifficulty("AI_SIM_P0"),
                player1 = envDifficulty("AI_SIM_P1"),
                maxActions = actionLimit(
                    envInt("AI_SIM_MAX_ACTIONS", MAX_AI_SIM_ACTIONS),
                    envBoolean("AI_SIM_ALLOW_LONG", false)
                ),
                maxTurnActions = actionLimit(
                    envInt("AI_SIM_MAX_TURN_ACTIONS", MAX_AI_SIM_ACTIONS),
                    envBoolean("AI_SIM_ALLOW_LONG", false)
                ),
                reportDir = System.getenv("AI_SIM_REPORT_DIR") ?: "build/reports/ai-vs-ai",
                rules = GameRules(
                    stoppRuleEnabled = envBoolean("AI_SIM_STOPP", true),
                    handCardRule = if (envBoolean("AI_SIM_MUST_PLAY", true)) {
                        HandCardRuleOption.MUST_PLAY
                    } else {
                        HandCardRuleOption.FREE
                    },
                    sequenceMovesEnabled = envBoolean("AI_SIM_SEQUENCES", false),
                    wasteCardsPlayable = envBoolean("AI_SIM_WASTE_PLAYABLE", true),
                    autoRevealReserveTop = envBoolean("AI_SIM_AUTO_REVEAL", false)
                )
            )

            private fun envInt(name: String, default: Int): Int =
                System.getenv(name)?.toIntOrNull()
                    ?: throwIfPresent(name) ?: default

            private fun envLong(name: String, default: Long): Long =
                System.getenv(name)?.toLongOrNull()
                    ?: throwIfPresent(name) ?: default

            private fun throwIfPresent(name: String): Nothing? {
                val raw = System.getenv(name) ?: return null
                throw IllegalArgumentException("$name ist keine gültige Zahl: $raw")
            }

            private fun envBoolean(name: String, default: Boolean): Boolean {
                val raw = System.getenv(name) ?: return default
                return when {
                    raw.equals("true", true) || raw == "1" -> true
                    raw.equals("false", true) || raw == "0" -> false
                    else -> throw IllegalArgumentException("$name erwartet true/false oder 1/0: $raw")
                }
            }

            private fun envDifficulty(name: String): AiDifficulty {
                val raw = System.getenv(name) ?: return AiDifficulty.HARD
                return AiDifficulty.values().firstOrNull { it.name.equals(raw.trim(), true) }
                    ?: throw IllegalArgumentException("$name ist unbekannt: $raw")
            }
        }
    }

    private data class Failure(
        val kind: String,
        val step: Int,
        val player: Int,
        val detail: String,
        val stacktrace: String? = null
    )

    private data class GameResult(
        val seed: Long,
        val winner: Int?,
        val draw: Boolean,
        val steps: Int,
        val stoppAgainst0: Int,
        val stoppAgainst1: Int,
        val rest0: Int,
        val rest1: Int,
        val limitReached: Boolean,
        val failure: Failure?,
        val diag0: DiagCounts = DiagCounts(),
        val diag1: DiagCounts = DiagCounts()
    ) {
        fun outcome(): String = when {
            failure != null -> "FEHLER"
            winner == 0 -> "SIEG_0"
            winner == 1 -> "SIEG_1"
            draw -> "REMIS"
            limitReached -> "LIMIT"
            else -> "OFFEN"
        }

        fun line(): String =
            "seed=$seed ergebnis=${outcome()} schritte=$steps " +
                "stopp0=$stoppAgainst0 stopp1=$stoppAgainst1 rest=$rest0/$rest1 " +
                "diag0=${diag0.compact()} diag1=${diag1.compact()}" +
                (failure?.let { " fehler=${it.kind}: ${it.detail.oneLine()}" } ?: "")
    }

    companion object {
        private const val MAX_RECENT_EVENTS = 32

        private fun addRecent(recent: ArrayDeque<String>, line: String) {
            recent.addLast(line)
            while (recent.size > MAX_RECENT_EVENTS) recent.removeFirst()
        }

        private fun pileLabel(game: Game, pile: Pile): String =
            "${pile.type}[${game.allPiles.indexOf(pile)}]/o${pile.owner}"

        private fun cardLabel(card: Card?): String =
            card?.let { "${it.suit.symbol}${it.rankText}" } ?: "--"

        private fun remainingCards(game: Game, player: Int): Int =
            game.hands[player].cards.size + game.wastes[player].cards.size +
                game.reserves[player].cards.size

        /** Prüft Verlust, Duplikate und ungültige Karten über alle Stapel hinweg. */
        private fun cardError(game: Game): String? {
            val seen = Array(2) { BooleanArray(52) }
            val counts = IntArray(2)
            var total = 0
            for (pile in game.allPiles) {
                for (card in pile.cards) {
                    total++
                    if (card.owner !in 0..1) return "Ungültiger Kartenbesitzer ${card.owner}"
                    if (card.rank !in 1..13) return "Ungültiger Rang ${card.rank}"
                    val index = card.suit.ordinal * 13 + card.rank - 1
                    if (seen[card.owner][index]) {
                        return "Duplikat ${card.suit}${card.rank} owner=${card.owner}"
                    }
                    seen[card.owner][index] = true
                    counts[card.owner]++
                }
            }
            if (total != 104 || counts[0] != 52 || counts[1] != 52) {
                return "Kartenanzahl=$total statt 104 (p0=${counts[0]}, p1=${counts[1]}; je 52)"
            }
            return null
        }

        private fun String.oneLine(): String =
            replace('\n', ' ').replace('\r', ' ').take(160)
    }
}
