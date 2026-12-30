package com.example.streitpatience

import com.example.streitpatience.ai.core.AiConfig
import com.example.streitpatience.ai.core.AiTurnContext
import com.example.streitpatience.ai.core.GameAiView
import com.example.streitpatience.ai.core.GameLegalMoveGenerator
import com.example.streitpatience.ai.policy.ExpertPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Unit-Tests für [ExpertPolicy] (AiDifficulty.EXPERT): Legalität,
 * Determinismus, Loop-Schutz, Terminalerkennung und ein Integrations-Smoke-Test
 * EXPERT gegen HARD über einen kompletten Partieverlauf.
 */
class ExpertPolicyTest {

    private val moveGenerator = GameLegalMoveGenerator()

    private fun context(player: Int, loopGuard: Set<String> = emptySet()): AiTurnContext =
        AiTurnContext(
            player = player,
            loopGuard = loopGuard,
            random = Random(42),
            config = AiConfig()
        )

    /** Spielzustand wie in der KI-Simulation (Regeln + Modus-Flags). */
    private fun simGame(seed: Long): Game {
        val game = Game()
        game.newGame(seed)
        game.rules = GameRules(
            stoppRuleEnabled = true,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false,
            wasteCardsPlayable = true,
            autoRevealReserveTop = false
        )
        game.aiVsAi = true
        game.vsAi = false
        return game
    }

    @Test
    fun returnsNullWithoutLegalMoves() {
        val game = Game.emptyState()
        game.currentPlayer = 0
        val policy = ExpertPolicy(player = 0)
        assertNull(policy.chooseMove(GameAiView(game), context(0)))
    }

    @Test
    fun returnsLegalMoveOnFreshGame() {
        val game = simGame(seed = 1L)
        val player = game.currentPlayer
        val policy = ExpertPolicy(player)
        val legalMoves = moveGenerator.cardMoves(game)
        assertTrue("Frisches Spiel muss legale Züge haben", legalMoves.isNotEmpty())

        val chosen = policy.chooseMove(GameAiView(game), context(player))
        assertNotNull(chosen)
        assertTrue("Gewählter Zug muss legal sein", legalMoves.contains(chosen))
    }

    @Test
    fun isDeterministic() {
        val game = simGame(seed = 7L)
        val player = game.currentPlayer
        val policy = ExpertPolicy(player)
        val first = policy.chooseMove(GameAiView(game), context(player))
        val second = policy.chooseMove(GameAiView(game), context(player))
        assertEquals(first, second)
    }

    @Test
    fun respectsLoopGuardWhenFreshAlternativeExists() {
        // Seed suchen, dessen Startzustand mindestens zwei bewertete Züge
        // (Score über der Kandidaten-Mindestpunktzahl) hat.
        var state: Game? = null
        var top: AiAction.CardMove? = null
        for (seed in 1L..20L) {
            val candidate = simGame(seed)
            val player = candidate.currentPlayer
            val scoring = AiScoring(
                player, AiDifficulty.HARD,
                AiPlayer.DEFAULT_LEAD_THRESHOLD, AiPlayer.DEFAULT_TRAIL_THRESHOLD
            )
            val scored = moveGenerator.cardMoves(candidate)
                .map { it to scoring.candidateScore(candidate, it) }
                .filter { it.second > 30 }
            if (scored.size >= 2) {
                state = candidate
                top = scored.maxByOrNull { it.second }!!.first
                break
            }
        }
        assertNotNull("Kein Seed mit >= 2 bewerteten Zügen gefunden", state)
        val game = state!!
        val player = game.currentPlayer
        val guarded = top!!
        val loopGuard = setOf(boardKeyAfterMove(game, guarded))

        val chosen = ExpertPolicy(player)
            .chooseMove(GameAiView(game), context(player, loopGuard))

        assertTrue(
            "Besuchter Folgezustand muss gemieden werden, chosen=$chosen guarded=$guarded",
            chosen == null || chosen != guarded
        )
    }

    @Test
    fun findsWinningMove() {
        // Spieler 0 hat genau eine Handkarte (Ass), Ablage und Dreizehner sind
        // leer: Jeder legale Zug der letzten Karte gewinnt sofort.
        val game = Game.emptyState()
        game.currentPlayer = 0
        game.hands[0].cards.add(Card(Suit.HERZ, rank = 1, owner = 0, faceUp = true))
        val policy = ExpertPolicy(player = 0)

        val chosen = policy.chooseMove(GameAiView(game), context(0))
        assertNotNull(chosen)
        val move = chosen!!
        val executed = when (move) {
            is AiAction.Play -> game.move(move.from, move.to)
            is AiAction.PlaySequence -> game.moveSequence(move.from, move.startIndex, move.to)
        }
        assertTrue(executed)
        assertEquals("Letzte Karte gespielt muss den Sieg auslösen", 0, game.winner)
    }

    @Test
    fun expertVsHardCompleteGameWithoutError() {
        val game = simGame(seed = 1L)
        val ais = arrayOf(
            AiPlayer(0, AiDifficulty.EXPERT, seed = 1001L),
            AiPlayer(1, AiDifficulty.HARD, seed = 2001L)
        )

        var steps = 0
        while (!game.isGameOver() && steps < 400) {
            val offender = game.stoppClaimableFor
            if (offender != null && offender in 0..1) {
                ais[1 - offender].claimStoppIfClaimable(game)
            }
            val current = game.currentPlayer
            assertTrue(
                "executeNext muss Erfolg liefern (Schritt $steps, Spieler $current)",
                ais[current].executeNext(game)
            )
            steps++
        }

        assertEquals(104, game.allPiles.sumOf { it.cards.size })
        assertEquals(52, game.allPiles.sumOf { pile -> pile.cards.count { it.owner == 0 } })
        assertEquals(52, game.allPiles.sumOf { pile -> pile.cards.count { it.owner == 1 } })
    }

    @Test
    fun progressMoveClassification() {
        val policy = ExpertPolicy(player = 0)
        val hand0 = Pile(PileType.HAND, owner = 0)
        val waste0 = Pile(PileType.WASTE, owner = 0)
        val reserve0 = Pile(PileType.RESERVE, owner = 0)
        val waste1 = Pile(PileType.WASTE, owner = 1)
        val reserve1 = Pile(PileType.RESERVE, owner = 1)
        val tableau = Pile(PileType.TABLEAU, owner = -1)
        val foundation = Pile(PileType.FOUNDATION, owner = -1)

        // Eigene gezählte Stapel verlassen = sofortiger Rest-Fortschritt …
        assertTrue(policy.isProgressMove(AiAction.Play(hand0, foundation), 0))
        assertTrue(policy.isProgressMove(AiAction.Play(hand0, tableau), 0))
        assertTrue(policy.isProgressMove(AiAction.Play(reserve0, tableau), 0))
        assertTrue(policy.isProgressMove(AiAction.Play(waste0, foundation), 0))
        // … außer auf den eigenen gezählten Stapel (Hand→eigene Ablage = Zugende) …
        assertFalse(policy.isProgressMove(AiAction.Play(hand0, waste0), 0))
        assertFalse(policy.isProgressMove(AiAction.Play(waste0, reserve0), 0))
        // … oder der Zug belastet einen gegnerischen gezählten Stapel (Streit) …
        assertTrue(policy.isProgressMove(AiAction.Play(hand0, waste1), 0))
        assertTrue(policy.isProgressMove(AiAction.Play(tableau, reserve1), 0))
        // Reine Umsortierung ist restneutral und zählt nicht …
        assertFalse(policy.isProgressMove(AiAction.Play(tableau, tableau), 0))
        assertFalse(policy.isProgressMove(AiAction.Play(tableau, foundation), 0))
        // Perspektivwechsel: für Spieler 1 ist hand0 ein Gegnerstapel.
        assertTrue(policy.isProgressMove(AiAction.Play(tableau, hand0), 1))
        assertFalse(policy.isProgressMove(AiAction.Play(hand0, foundation), 1))
    }

    @Test
    fun workBudgetLimitsCandidateEvaluations() {
        val game = simGame(seed = 1L)
        val player = game.currentPlayer
        // Minimales Budget: genau ein Kandidat wird bewertet.
        val tiny = ExpertPolicy(player, candidateWorkBudget = 1)
        tiny.chooseMove(GameAiView(game), context(player))
        assertEquals(1, tiny.lastCandidateEvaluations)
        // Standard-Budget: mindestens ein, höchstens maxOwnCandidates Kandidaten.
        val standard = ExpertPolicy(player)
        standard.chooseMove(GameAiView(game), context(player))
        assertTrue(standard.lastCandidateEvaluations >= 1)
        assertTrue(standard.lastCandidateEvaluations <= 12)
        // Auch mit Mini-Budget bleibt die Entscheidung deterministisch.
        val first = tiny.chooseMove(GameAiView(game), context(player))
        val second = ExpertPolicy(player, candidateWorkBudget = 1)
            .chooseMove(GameAiView(game), context(player))
        assertEquals(first, second)
    }
}
