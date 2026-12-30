package com.example.streitpatience

import com.example.streitpatience.ai.core.AiActionExecutor
import com.example.streitpatience.ai.core.AiConfig
import com.example.streitpatience.ai.core.AiTurnContext
import com.example.streitpatience.ai.core.GameAiView
import com.example.streitpatience.ai.core.GameLegalMoveGenerator
import com.example.streitpatience.ai.core.StateSnapshot
import com.example.streitpatience.ai.policy.ExpertPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File

/**
 * Diagnose-Reproduktion der Live-Partie vom 2026-12-30 (Seed 1850650686109623150).
 *
 * Ausgangsdaten: der vom Gerät gezogene Spielstand (prefs_savedgame.json, Zustand
 * direkt nach dem KI-Zug um 14:12:10). Da [Game.undo] nicht ins GameLog schreibt,
 * ist das Log keine vollständige Aktionshistorie – der Spielstand wird deshalb
 * direkt verwendet und der bekannte KI-Zug (♦A aufdecken+Ass-Stapel, ♣3 aufdecken+
 * Tableau, ♠Dame aufdecken+ablegen) exakt zurückgerechnet. Ergebnis: die Stellung
 * bei KI-Zugbeginn (14:12:04), in der die ♥9 des Menschen allein auf einem
 * Tableau-Feld lag und die ♥8 offen auf dessen Reserve.
 *
 * Untersucht wird, warum die KI den Streit-Zug „♥9 vom Tableau zurück auf die
 * gegnerische Reserve (auf die ♥8)" nicht gespielt hat:
 * D1 Kandidatenliste + Vorfilter-Scores, D2 echte chooseAction,
 * D3 Zyklus-Bewertungen (Reflection auf private ExpertPolicy-Methoden) gegen den
 * Fallback, D4 Verhalten des HARD-Gegnermodells nach dem Streit.
 *
 * diagnoseCycleBranches (D8) zerlegt zusätzlich die kompletten Zugzyklen an den
 * Entscheidungspunkten 1/3/5/6: manuelle, protokollierte Nachimplementation von
 * ExpertPolicy (Fallback-Aktion, Greedy-Restzug, Gegnerzug, statische Eval mit
 * Term-Zerlegung), abgeglichen gegen die Reflection-Werte (MATCH/MISMATCH).
 * Dazu die Nutzer-Variante „Streit + ♠Dame auf die Freistelle“ an Schritt 5 und
 * die Kandidaten-Bewertung an Schritt 6 (Warum Ablage statt Freistelle?).
 *
 * Diagnose-Test mit lokaler Datei-Abhängigkeit, kein Regressions-Test.
 */
class StreitReproTest {

    private val out = StringBuilder()

    private fun log(line: String) {
        out.append(line).append('\n')
        println(line)
    }

    // ---------- Rückrechnung des KI-Zugs ----------

    /** Karte auf dem Stapel [pile] oben entfernen und auf [target] legen (faceUp wie angegeben). */
    private fun popTop(pile: Pile): Card {
        assertTrue("Stapel leer beim Zurückrechnen", pile.cards.isNotEmpty())
        return pile.cards.removeAt(pile.cards.lastIndex)
    }

    /**
     * Rechnet den KI-Zug zurück: ♠Dame, ♣3 und ♦A wandern von Ablage/Tableau/Ass-Stapel
     * zurück auf die KI-Hand (verdeckt), currentPlayer wird auf 1 gesetzt.
     * Liefert die ehemaligen Zielstapel für den Round-Trip-Check.
     */
    private data class ReversedMove(val card: Card, val toIndex: Int)

    private fun reverseAiTurn(game: Game): List<ReversedMove> {
        val hand = game.hands[1]
        val reversed = mutableListOf<ReversedMove>()

        // ♠Dame von der KI-Ablage zurück auf die Hand
        val waste = game.wastes[1]
        assertCard(waste.top, Suit.PIK, 12, 1, true, "KI-Ablage-Top (♠Dame)")
        val queen = popTop(waste)
        queen.faceUp = false
        hand.cards.add(queen)
        reversed.add(ReversedMove(queen, game.allPiles.indexOf(waste)))

        // ♣3 vom Tableau zurück auf die Hand
        val tableauPile = game.tableau.firstOrNull {
            it.top?.let { c -> c.suit == Suit.KREUZ && c.rank == 3 && c.owner == 1 } == true
        } ?: error("♣3 der KI nicht auf dem Tableau gefunden")
        val club3 = popTop(tableauPile)
        club3.faceUp = false
        hand.cards.add(club3)
        reversed.add(ReversedMove(club3, game.allPiles.indexOf(tableauPile)))

        // ♦A vom Ass-Stapel zurück auf die Hand
        val foundation = game.foundations.firstOrNull {
            it.top?.let { c -> c.suit == Suit.KARO && c.rank == 1 && c.owner == 1 } == true
        } ?: error("♦A der KI nicht auf einem Ass-Stapel gefunden")
        val ace = popTop(foundation)
        ace.faceUp = false
        hand.cards.add(ace)
        reversed.add(ReversedMove(ace, game.allPiles.indexOf(foundation)))

        game.currentPlayer = 1
        return reversed
    }

    /** Spielt den zurückgerechneten KI-Zug auf [game] wieder vor (Round-Trip-Check). */
    private fun reapplyAiTurn(game: Game, reversed: List<ReversedMove>) {
        // Reihenfolge wie im Original: ♦A zuerst (liegt nach Rückrechnung oben), dann ♣3, dann ♠Dame
        for (rm in reversed.asReversed()) {
            game.tapHand(game.hands[1])
            assertTrue("Round-Trip: Zug abgelehnt (${GameLog.card(rm.card)})",
                game.move(game.hands[1], game.allPiles[rm.toIndex]))
        }
    }

    // ---------- Zustands-Prüfung ----------

    private fun assertCard(card: Card?, suit: Suit, rank: Int, owner: Int, faceUp: Boolean, what: String) {
        assertNotNull("$what: Karte fehlt", card)
        assertEquals("$what: Farbe", suit, card!!.suit)
        assertEquals("$what: Rang", rank, card.rank)
        assertEquals("$what: Owner", owner, card.owner)
        assertEquals("$what: faceUp", faceUp, card.faceUp)
    }

    private fun verifyTargetState(game: Game) {
        assertEquals("currentPlayer", 1, game.currentPlayer)
        assertEquals("Seed", SEED, game.gameSeed)
        assertEquals("KI-Hand", 33, game.hands[1].cards.size)
        assertCard(game.hands[1].top, Suit.KARO, 1, 1, false, "KI-Hand-Top (♦A verdeckt)")
        assertEquals("KI-Ablage", 1, game.wastes[1].cards.size)
        assertCard(game.wastes[1].top, Suit.KARO, 6, 1, true, "KI-Ablage-Top (♦6)")
        assertEquals("KI-Reserve", 13, game.reserves[1].cards.size)
        assertCard(game.reserves[1].top, Suit.KARO, 5, 1, true, "KI-Reserve-Top (♦5)")
        assertEquals("Menschen-Hand", 22, game.hands[0].cards.size)
        assertEquals("Menschen-Ablage", 2, game.wastes[0].cards.size)
        assertCard(game.wastes[0].top, Suit.KARO, 11, 0, true, "Menschen-Ablage-Top (♦B)")
        assertEquals("Menschen-Reserve", 6, game.reserves[0].cards.size)
        assertCard(game.reserves[0].top, Suit.HERZ, 8, 0, true, "Menschen-Reserve-Top (♥8 offen)")
        assertEquals("Tableau-Anzahl", 8, game.tableau.size)
        val heartNinePiles = game.tableau.filter {
            it.cards.size == 1 && it.top?.let { c ->
                c.suit == Suit.HERZ && c.rank == 9 && c.owner == 0 && c.faceUp
            } == true
        }
        assertEquals("Tableau-Felder mit alleiniger ♥9 des Menschen", 1, heartNinePiles.size)
        val occupiedFoundations = game.foundations.filter { it.top != null }
        assertEquals("Belegte Ass-Stapel", 2, occupiedFoundations.size)
        log("Zielzustand verifiziert: KI am Zug, ♥9 allein auf Tableau, ♥8 offen auf Menschen-Reserve.")
    }

    /** Vergleicht zwei Spielzustände stapelweise; liefert null bei Gleichheit, sonst Differenztext. */
    private fun compareStates(a: Game, b: Game): String? {
        if (a.currentPlayer != b.currentPlayer) return "currentPlayer ${a.currentPlayer} != ${b.currentPlayer}"
        if (a.allPiles.size != b.allPiles.size) return "Pile-Anzahl ${a.allPiles.size} != ${b.allPiles.size}"
        for (i in a.allPiles.indices) {
            val pa = a.allPiles[i]
            val pb = b.allPiles[i]
            if (pa.type != pb.type || pa.owner != pb.owner) return "Pile $i Typ/Owner unterschiedlich"
            if (pa.cards.size != pb.cards.size) {
                return "Pile $i (${pa.type}[owner=${pa.owner}]) Kartenanzahl ${pa.cards.size} != ${pb.cards.size}"
            }
            for (j in pa.cards.indices) {
                val ca = pa.cards[j]
                val cb = pb.cards[j]
                if (ca.suit != cb.suit || ca.rank != cb.rank || ca.owner != cb.owner || ca.faceUp != cb.faceUp) {
                    return "Pile $i Karte $j: ${GameLog.card(ca)}(own=${ca.owner}) != ${GameLog.card(cb)}(own=${cb.owner})"
                }
            }
        }
        return null
    }

    // ---------- Diagnose ----------

    private fun describe(move: AiAction.CardMove): String = when (move) {
        is AiAction.Play -> "${GameLog.pile(move.from)} -> ${GameLog.pile(move.to)}"
        is AiAction.PlaySequence -> "Folge ${GameLog.pile(move.from)} ab ${move.startIndex} -> ${GameLog.pile(move.to)}"
    }

    private fun describeAction(a: AiAction): String = when (a) {
        is AiAction.Play -> "Play ${GameLog.pile(a.from)} -> ${GameLog.pile(a.to)}"
        is AiAction.PlaySequence -> "PlaySequence ${GameLog.pile(a.from)} -> ${GameLog.pile(a.to)}"
        AiAction.TapHand -> "TapHand"
        AiAction.TapReserve -> "TapReserve"
        AiAction.None -> "None"
    }

    /** Der untersuchte Streit-Zug: ♥9 des Menschen (Tableau) -> Reserve des Menschen. */
    private fun isStreitMove(game: Game, m: AiAction.CardMove): Boolean =
        m is AiAction.Play &&
            m.from.type == PileType.TABLEAU &&
            m.from.top?.let { it.suit == Suit.HERZ && it.rank == 9 && it.owner == 0 } == true &&
            m.to === game.reserves[0]

    private fun diagnose(game: Game) {
        val generator = GameLegalMoveGenerator()
        val scoring = AiScoring(
            1, AiDifficulty.HARD,
            AiPlayer.DEFAULT_LEAD_THRESHOLD, AiPlayer.DEFAULT_TRAIL_THRESHOLD
        )
        val candidates = generator.cardMoves(game)
        val ranked = candidates
            .map { it to scoring.candidateScore(game, it) }
            .sortedByDescending { it.second }

        // D1: Kandidatenliste mit Vorfilter-Scores
        log("D1: ${candidates.size} legale Karten-Züge, nach HARD-Vorfilter-Score sortiert:")
        ranked.forEachIndexed { i, (move, score) ->
            log("  #${i + 1} Score=$score ${if (isStreitMove(game, move)) ">>> STREIT <<< " else ""}${describe(move)}")
        }
        val streitEntry = ranked.firstOrNull { isStreitMove(game, it.first) }
        if (streitEntry != null) {
            log("D1: Streit-Kandidat auf Rang ${ranked.indexOf(streitEntry) + 1} mit Score ${streitEntry.second}")
        } else {
            log("D1: Streit-Kandidat NICHT in der Zuggenerierung enthalten!")
        }

        // D2: Echte Entscheidung der EXPERT-KI in dieser Stellung
        val ai = AiPlayer(1, AiDifficulty.EXPERT)
        val action = ai.chooseAction(game)
        log("D2: AiPlayer(EXPERT).chooseAction -> ${describeAction(action)}")

        // D3: Zyklus-Bewertungen pro Kandidat (Reflection auf private ExpertPolicy-Methoden)
        val policy = ExpertPolicy(player = 1)
        val policyClass = ExpertPolicy::class.java
        val cardMoveClass = Class.forName("com.example.streitpatience.AiAction\$CardMove")
        val budgetClass = Class.forName("com.example.streitpatience.ai.policy.ExpertPolicy\$WorkBudget")
        val budgetCtor = budgetClass.getDeclaredConstructor(Integer.TYPE).apply { isAccessible = true }
        val evalMove = policyClass.getDeclaredMethod(
            "evaluateMove", Game::class.java, cardMoveClass, budgetClass
        ).apply { isAccessible = true }
        val evalFallback = policyClass.getDeclaredMethod("evaluateFallback", Game::class.java)
            .apply { isAccessible = true }
        val fallbackValue = evalFallback.invoke(policy, game) as Long
        log("D3: Fallback-Zykluswert = $fallbackValue")
        log("D3: Zykluswerte der Top-12-Kandidaten (jeweils mit frischem Budget 100):")
        ranked.take(12).forEachIndexed { i, (move, score) ->
            val value = evalMove.invoke(policy, game, move, budgetCtor.newInstance(100)) as Long
            log("  #${i + 1} Score=$score Zykluswert=$value ${if (isStreitMove(game, move)) ">>> STREIT <<< " else ""}${describe(move)}")
        }

        // D4: Verhalten des HARD-Gegnermodells nach dem Streit (indicativ)
        if (streitEntry != null) {
            val streitMove = streitEntry.first
            val sim = StateSnapshot.of(game).game
            val fromIdx = game.allPiles.indexOf(streitMove.from)
            val toIdx = game.allPiles.indexOf(streitMove.to)
            val simMove = AiAction.Play(sim.allPiles[fromIdx], sim.allPiles[toIdx])
            val ok = AiActionExecutor().execute(sim, simMove, 1).success
            log("D4: Streit auf Snapshot ausgeführt: $ok – Reserve[0] n=${sim.reserves[0].cards.size} " +
                "top=${GameLog.card(sim.reserves[0].top)} remainingCards(0)=${remainingCards(sim, 0)} " +
                "remainingCards(1)=${remainingCards(sim, 1)}")
            sim.currentPlayer = 0 // indicativ: Gegnerzug direkt auf den Streit folgen lassen
            val opp = AiPlayer(0, AiDifficulty.HARD)
            val actions = mutableListOf<String>()
            opp.onActionChosen = { g, a ->
                actions.add("${describeAction(a)}  [Reserve0 n=${g.reserves[0].cards.size} top=${GameLog.card(g.reserves[0].top)}]")
            }
            opp.takeTurn(sim, 16)
            log("D4: HARD-Gegnermodell nach dem Streit (indicativ, ohne KI-Restzug dazwischen):")
            actions.forEach { log("   $it") }
            log("D4: danach: remainingCards(0)=${remainingCards(sim, 0)} remainingCards(1)=${remainingCards(sim, 1)} " +
                "Reserve[0] n=${sim.reserves[0].cards.size} top=${GameLog.card(sim.reserves[0].top)}")
        }
    }

    // ---------- Test ----------

    @Test
    fun reproduceAndDiagnose() {
        Assume.assumeTrue(
            "Diagnose-Test benötigt die lokale Datei prefs_savedgame.json (nur auf dem Entwicklungsrechner)",
            File(PREFS_PATH).exists()
        )
        GameLog.muted = true
        val prefsJson = File(PREFS_PATH).readText()
        val game = Game()
        game.deserialize(prefsJson)
        val prefsGame = Game()
        prefsGame.deserialize(prefsJson)

        val reversed = reverseAiTurn(game)
        verifyTargetState(game)
        log("TARGET_SERIALIZE=" + game.serialize())

        // Round-Trip: Zurückgerechneter Zustand + bekannter KI-Zug muss exakt den
        // Geräte-Spielstand ergeben
        val roundTrip = Game()
        roundTrip.deserialize(game.serialize())
        reapplyAiTurn(roundTrip, reversed)
        val diff = compareStates(roundTrip, prefsGame)
        log("ROUND-TRIP: " + (diff ?: "KI-Zug-Rekonstruktion stimmt exakt mit dem Geräte-Spielstand überein."))
        assertEquals("Round-Trip muss den Geräte-Spielstand reproduzieren", null, diff)

        diagnose(game)

        // D5: Fallback-Zyklus manuell nachgespielt (Greedy-Restzug wie
        // ExpertPolicy.simulateGreedyTurn nachimplementiert): Spielt die
        // Fallback-Simulation den Streit selbst?
        run {
            val sim = StateSnapshot.of(game).game
            sim.tapHand(sim.hands[1]) // Fallback-Aktion: Handkarte aufdecken
            log("D5: Fallback-Aktion: TapHand – danach Greedy-Restzug (Score-Schwelle 30):")
            val greedyScoring = AiScoring(1, AiDifficulty.HARD, 4, 4)
            val gen = GameLegalMoveGenerator()
            val visited = HashSet<String>()
            var actions = 0
            while (actions < 16 && !sim.isGameOver() && sim.currentPlayer == 1) {
                if (!visited.add(boardKey(sim))) { log("D5:   Loop-Abbruch"); break }
                val best = gen.cardMoves(sim)
                    .map { it to greedyScoring.candidateScore(sim, it) }
                    .filter { it.second > 30 }
                    .maxByOrNull { it.second }
                if (best != null) {
                    val (move, score) = best
                    val fromIdx = sim.allPiles.indexOf(move.from)
                    val toIdx = sim.allPiles.indexOf(move.to)
                    val ok = AiActionExecutor().execute(sim, AiAction.Play(sim.allPiles[fromIdx], sim.allPiles[toIdx]), 1).success
                    log("D5:   Greedy: ${describe(move)} (Score $score) ok=$ok" +
                        if (isStreitMove(sim, move)) "  <<< STREIT wird hier gespielt!" else "")
                    if (!ok) break
                } else {
                    // Fallback wie ExpertPolicy.simulateFallback
                    val reserveTop = sim.reserves[1].top
                    val handTop = sim.hands[1].top
                    when {
                        reserveTop != null && !reserveTop.faceUp -> { sim.tapReserve(sim.reserves[1]); log("D5:   Fallback: TapReserve") }
                        handTop != null && !handTop.faceUp -> { sim.tapHand(sim.hands[1]); log("D5:   Fallback: TapHand (aufdecken)") }
                        handTop != null -> { sim.move(sim.hands[1], sim.wastes[1]); log("D5:   Fallback: Handkarte ablegen (Zugende)") }
                        else -> { sim.tapHand(sim.hands[1]); log("D5:   Fallback: Pass/Wenden") }
                    }
                }
                actions++
            }
            log("D5: nach Greedy-Restzug: Reserve[0] n=${sim.reserves[0].cards.size} top=${GameLog.card(sim.reserves[0].top)} currentPlayer=${sim.currentPlayer}")
        }

        // D6: Macht eine aufgedeckte Handkarte den Streit unlegal? (MUST_PLAY)
        run {
            val sim = StateSnapshot.of(game).game
            sim.tapHand(sim.hands[1]) // ♦A aufdecken -> Hand-Top offen
            val from = sim.tableau.first { it.top?.let { c -> c.suit == Suit.HERZ && c.rank == 9 && c.owner == 0 } == true }
            val legal = sim.canMove(from, sim.reserves[0])
            log("D6: Streit bei offener Handkarte legal? $legal – Grund: ${sim.moveRejectionReason(from, sim.reserves[0])}")
        }

        
        // D7: Komplettdurchlauf des realen KI-Zugs – an jedem Entscheidungspunkt
        // Streit-Legalität und chooseAction gegen die Live-Entscheidung prüfen
        run {
            val sim = StateSnapshot.of(game).game
            val ai = AiPlayer(1, AiDifficulty.EXPERT)
            val foundationIdx = reversed.first { it.card.suit == Suit.KARO }.toIndex
            val tableauIdx = reversed.first { it.card.suit == Suit.KREUZ }.toIndex
            val wasteIdx = reversed.first { it.card.suit == Suit.PIK }.toIndex
            val liveActions = listOf<() -> Unit>(
                { sim.tapHand(sim.hands[1]) },
                { sim.move(sim.hands[1], sim.allPiles[foundationIdx]) },
                { sim.tapHand(sim.hands[1]) },
                { sim.move(sim.hands[1], sim.allPiles[tableauIdx]) },
                { sim.tapHand(sim.hands[1]) },
                { sim.move(sim.hands[1], sim.allPiles[wasteIdx]) }
            )
            val liveExpected = listOf("TapHand", "Play ♦A->Ass-Stapel", "TapHand", "Play ♣3->Tableau", "TapHand", "Play ♠Dame->Ablage")
            log("D7: Realer Zugverlauf (Rekonstruktion vs. Live-Log):")
            val policy = ExpertPolicy(player = 1)
            val policyClass = ExpertPolicy::class.java
            val cardMoveClass = Class.forName("com.example.streitpatience.AiAction\$CardMove")
            val budgetClass = Class.forName("com.example.streitpatience.ai.policy.ExpertPolicy\$WorkBudget")
            val budgetCtor = budgetClass.getDeclaredConstructor(Integer.TYPE).apply { isAccessible = true }
            val evalMove = policyClass.getDeclaredMethod(
                "evaluateMove", Game::class.java, cardMoveClass, budgetClass
            ).apply { isAccessible = true }
            val evalFallback = policyClass.getDeclaredMethod("evaluateFallback", Game::class.java)
                .apply { isAccessible = true }
            for (step in 1..6) {
                val streitFrom = sim.tableau.firstOrNull {
                    it.top?.let { c -> c.suit == Suit.HERZ && c.rank == 9 && c.owner == 0 } == true
                }
                val streitLegal = streitFrom != null && sim.canMove(streitFrom, sim.reserves[0])
                val action = ai.chooseAction(sim)
                val values = if (streitLegal && streitFrom != null) {
                    val streitMove = AiAction.Play(streitFrom, sim.reserves[0])
                    val fb = evalFallback.invoke(policy, sim) as Long
                    val st = evalMove.invoke(policy, sim, streitMove, budgetCtor.newInstance(100)) as Long
                    " | Zykluswerte: Fallback=$fb Streit=$st"
                } else ""
                log("D7:   Schritt $step: Streit legal=$streitLegal | chooseAction=${describeAction(action)} | live=${liveExpected[step - 1]}$values")
                liveActions[step - 1].invoke()
            }
        }

        File(OUT_PATH).writeText(out.toString())
    }

    // ---------- D8: Zugzyklus-Zerlegung (protokollierte Nachimplementation) ----------

    private val progressPolicy = ExpertPolicy(player = 1)
    private val mismatches = mutableListOf<String>()

    private fun cardStr(c: Card?): String = c?.let { GameLog.card(it) } ?: "--"

    /** Spiegel von ExpertPolicy.simulateFallback – Beschreibung oder null bei Fehlschlag. */
    private fun manualFallbackAction(sim: Game, mover: Int): String? {
        val reserveTop = sim.reserves[mover].top
        if (reserveTop != null && !reserveTop.faceUp) {
            return if (sim.tapReserve(sim.reserves[mover])) "TapReserve (${cardStr(reserveTop)} aufgedeckt)" else null
        }
        val hand = sim.hands[mover]
        val top = hand.top
        if (top != null && !top.faceUp) {
            sim.tapHand(hand)
            return "TapHand (${cardStr(top)} aufgedeckt)"
        }
        if (top != null) {
            return if (sim.move(hand, sim.wastes[mover])) "Hand->Ablage (${cardStr(top)}) [Zugende]" else null
        }
        sim.tapHand(hand)
        return "TapHand (Ablage wenden/Pass)"
    }

    /** Spiegel von ExpertPolicy.executeOn (Stapel-Mapping über allPiles-Indizes). */
    private fun executeMapped(sim: Game, source: Game, move: AiAction.CardMove, mover: Int): Boolean {
        val fromIndex = source.allPiles.indexOf(move.from)
        val toIndex = source.allPiles.indexOf(move.to)
        if (fromIndex < 0 || toIndex < 0) return false
        val simMove = when (move) {
            is AiAction.Play -> AiAction.Play(sim.allPiles[fromIndex], sim.allPiles[toIndex])
            is AiAction.PlaySequence -> AiAction.PlaySequence(
                sim.allPiles[fromIndex], move.startIndex, sim.allPiles[toIndex]
            )
        }
        return AiActionExecutor().execute(sim, simMove, mover).success
    }

    /** Spiegel von ExpertPolicy.simulateGreedyTurn (16 Aktionen, Score-Schwelle 30), mit Protokoll. */
    private fun manualGreedyRest(sim: Game, mover: Int, scoring: AiScoring, gen: GameLegalMoveGenerator, tag: String) {
        val visited = HashSet<String>()
        var actions = 0
        while (actions < 16 && !sim.isGameOver() && sim.currentPlayer == mover) {
            if (!visited.add(boardKey(sim))) {
                log("  $tag Greedy: Loop-Abbruch (Brettzustand wiederholt)")
                break
            }
            val best = gen.cardMoves(sim)
                .map { it to scoring.candidateScore(sim, it) }
                .filter { it.second > 30 }
                .maxByOrNull { it.second }
            if (best != null) {
                val (move, score) = best
                val ok = AiActionExecutor().execute(sim, move, mover).success
                log("  $tag Greedy[${actions + 1}]: ${describe(move)} (Score $score) ok=$ok" +
                    if (isStreitMove(sim, move)) "  <<< STREIT wird hier gespielt!" else "")
                if (!ok) break
            } else {
                val fb = manualFallbackAction(sim, mover)
                log("  $tag Greedy[${actions + 1}] Fallback: $fb")
                if (fb == null) break
            }
            actions++
        }
        log("  $tag Greedy-Rest Ende: actions=$actions currentPlayer=${sim.currentPlayer} " +
            "KI-Hand top=${cardStr(sim.hands[1].top)} faceUp=${sim.hands[1].top?.faceUp}")
    }

    /** Gegner-Stoppanspruch wie in ExpertPolicy.evaluateAfterOwnMove; Terminalwert oder null. */
    private fun opponentStoppCheck(sim: Game, player: Int, tag: String): Long? {
        if (sim.stoppClaimableFor == player) {
            val claimed = sim.claimStopp(1 - player)
            log("  $tag Gegner-Stoppanspruch auf eigenen Zug (claimStopp(${1 - player})=$claimed)")
            if (sim.isGameOver()) return logTerminal(sim, player, tag)
        }
        return null
    }

    /** Spiegel von ExpertPolicy.evaluateAfterOwnMove (Arbeitsbudget beeinflusst keine Werte). */
    private fun manualAfterOwnMove(
        sim: Game, player: Int, tag: String, gen: GameLegalMoveGenerator, scoring: AiScoring
    ): Long {
        if (sim.isGameOver()) return logTerminal(sim, player, tag)
        opponentStoppCheck(sim, player, tag)?.let { return it }
        if (sim.currentPlayer == player) {
            manualGreedyRest(sim, player, scoring, gen, tag)
            if (sim.isGameOver()) return logTerminal(sim, player, tag)
            opponentStoppCheck(sim, player, tag)?.let { return it }
        }
        if (sim.currentPlayer == player) {
            log("  $tag Aktions-Cap erreicht – statische Eval ohne Gegnerzug")
            return logEvalBreakdown(sim, player, tag, gen)
        }
        val opp = AiPlayer(1 - player, AiDifficulty.HARD)
        opp.onActionChosen = { _, a -> log("  $tag Gegner-Aktion: ${describeAction(a)}") }
        val n = opp.takeTurn(sim, 16)
        log("  $tag Gegnerzug: $n Aktionen, danach currentPlayer=${sim.currentPlayer}")
        if (sim.stoppClaimableFor == 1 - player && !sim.isGameOver()) {
            val claimed = sim.claimStopp(player)
            log("  $tag Eigener Stoppanspruch auf Gegnerzug (claimStopp($player)=$claimed)")
        }
        if (sim.isGameOver()) return logTerminal(sim, player, tag)
        return logEvalBreakdown(sim, player, tag, gen)
    }

    private fun logTerminal(sim: Game, player: Int, tag: String): Long {
        val value = when (sim.winner) {
            player -> 1_000_000_000L
            null -> 0L
            else -> -1_000_000_000L
        }
        log("  $tag TERMINAL: winner=${sim.winner} -> Wert $value")
        return value
    }

    /** Spiegel von ExpertPolicy.staticEval mit Term-Zerlegung (1000/300/100/400, Schwelle 8). */
    private fun logEvalBreakdown(sim: Game, player: Int, tag: String, gen: GameLegalMoveGenerator): Long {
        val own = remainingCards(sim, player)
        val opp = remainingCards(sim, 1 - player)
        val restTerm = (opp - own) * 1_000L
        val ownReserve = sim.reserves[player].cards.size
        val oppReserve = sim.reserves[1 - player].cards.size
        val reserveTerm = (oppReserve - ownReserve) * 300L
        val ownProgress = progressCount(sim, player, gen)
        val oppProgress = progressCount(sim, 1 - player, gen)
        val mobilityTerm = (ownProgress - oppProgress) * 100L
        val ownClose = maxOf(0, 8 - own)
        val oppClose = maxOf(0, 8 - opp)
        val endgameTerm = (ownClose * ownClose - oppClose * oppClose) * 400L
        val total = restTerm + reserveTerm + mobilityTerm + endgameTerm
        log("  $tag EVAL: Rest own=$own opp=$opp -> ($opp-$own)*1000=$restTerm | " +
            "Reserve ($oppReserve-$ownReserve)*300=$reserveTerm | " +
            "Mobilitaet ($ownProgress-$oppProgress)*100=$mobilityTerm | " +
            "Endgame ($ownClose^2-$oppClose^2)*400=$endgameTerm | TOTAL=$total")
        return total
    }

    /** Spiegel von ExpertPolicy.progressMoves. */
    private fun progressCount(state: Game, p: Int, gen: GameLegalMoveGenerator): Int {
        val saved = state.currentPlayer
        state.currentPlayer = p
        return try {
            gen.cardMoves(state).count { progressPolicy.isProgressMove(it, p) }
        } finally {
            state.currentPlayer = saved
        }
    }

    // ---------- Reflection auf private ExpertPolicy-Bewertungen ----------

    private fun reflectFallback(policy: ExpertPolicy, game: Game): Long {
        val m = ExpertPolicy::class.java.getDeclaredMethod("evaluateFallback", Game::class.java)
            .apply { isAccessible = true }
        return m.invoke(policy, game) as Long
    }

    private fun reflectMove(policy: ExpertPolicy, game: Game, move: AiAction.CardMove): Long {
        val cardMoveClass = Class.forName("com.example.streitpatience.AiAction\$CardMove")
        val budgetClass = Class.forName("com.example.streitpatience.ai.policy.ExpertPolicy\$WorkBudget")
        val budgetCtor = budgetClass.getDeclaredConstructor(Integer.TYPE).apply { isAccessible = true }
        val m = ExpertPolicy::class.java.getDeclaredMethod(
            "evaluateMove", Game::class.java, cardMoveClass, budgetClass
        ).apply { isAccessible = true }
        return m.invoke(policy, game, move, budgetCtor.newInstance(100)) as Long
    }

    private fun checkMatch(what: String, manual: Long, reflection: Long) {
        val ok = manual == reflection
        if (!ok) mismatches.add("$what: manuell=$manual reflection=$reflection")
        log("ABGLEICH $what: manuell=$manual reflection=$reflection -> ${if (ok) "MATCH" else "MISMATCH"}")
    }

    // ---------- D8: Diagnose pro Entscheidungspunkt ----------

    private fun diagnoseStep(state: Game, step: Int, policy: ExpertPolicy, gen: GameLegalMoveGenerator, scoring: AiScoring) {
        log("========== Schritt $step ==========")
        log("Zustand: currentPlayer=${state.currentPlayer} | KI-Hand n=${state.hands[1].cards.size} " +
            "top=${cardStr(state.hands[1].top)} faceUp=${state.hands[1].top?.faceUp} | " +
            "Menschen-Reserve n=${state.reserves[0].cards.size} top=${cardStr(state.reserves[0].top)} | " +
            "Freistellen=${state.tableau.count { it.cards.isEmpty() }} | " +
            "Rest own=${remainingCards(state, 1)} opp=${remainingCards(state, 0)}")
        val moves = gen.cardMoves(state)
        log("Legale Karten-Zuege: ${moves.size}")
        moves.map { it to scoring.candidateScore(state, it) }
            .sortedByDescending { it.second }
            .forEachIndexed { i, (m, s) ->
                log("  #${i + 1} Score=$s ${if (isStreitMove(state, m)) ">>> STREIT <<< " else ""}${describe(m)}")
            }

        // Fallback-Zweig: Reflection gegen manuelle, protokollierte Nachimplementation
        val fbRef = reflectFallback(policy, state)
        val fbSim = StateSnapshot.of(state).game
        val fbAction = manualFallbackAction(fbSim, 1)
        log("Fallback-Zweig: Aktion=$fbAction | Reflection-Wert=$fbRef")
        val fbManual = if (fbAction == null) logEvalBreakdown(fbSim, 1, "FB", gen)
        else manualAfterOwnMove(fbSim, 1, "FB", gen, scoring)
        checkMatch("Fallback Schritt $step", fbManual, fbRef)

        // Streit-Zweig (falls legal)
        val streitMove = moves.firstOrNull { isStreitMove(state, it) }
        if (streitMove != null) {
            val stRef = reflectMove(policy, state, streitMove)
            val stSim = StateSnapshot.of(state).game
            val ok = executeMapped(stSim, state, streitMove, 1)
            log("Streit-Zweig: Zug ausgefuehrt=$ok | Reflection-Wert=$stRef")
            val stManual = if (!ok) Long.MIN_VALUE + 1 else manualAfterOwnMove(stSim, 1, "ST", gen, scoring)
            checkMatch("Streit Schritt $step", stManual, stRef)
            log("Endzustaende FB vs ST: ${compareStates(fbSim, stSim) ?: "IDENTISCH"}")
        } else {
            log("Streit-Zug in dieser Stellung nicht legal (nicht in der Zuggenerierung).")
        }

        when (step) {
            5 -> diagnoseStep5UserLine(state, policy, gen, scoring)
            6 -> diagnoseStep6(state, policy, gen, scoring)
        }
    }

    /** Nutzer-Variante an Schritt 5: Streit ♥9->Reserve, dann ♠Dame auf die Freistelle. */
    private fun diagnoseStep5UserLine(state: Game, policy: ExpertPolicy, gen: GameLegalMoveGenerator, scoring: AiScoring) {
        log("---- Schritt 5: Nutzer-Variante (Streit + Dame auf die Freistelle) ----")
        val fbRef = reflectFallback(policy, state)
        val streitMove = gen.cardMoves(state).firstOrNull { isStreitMove(state, it) }
        val stRef = streitMove?.let { reflectMove(policy, state, it) }
        log("Vergleichswerte Schritt 5: Fallback=$fbRef Streit=$stRef")

        val sim = StateSnapshot.of(state).game
        val streitFrom = sim.tableau.firstOrNull {
            it.top?.let { c -> c.suit == Suit.HERZ && c.rank == 9 && c.owner == 0 } == true
        }
        if (streitFrom == null) { log("Kein ♥9-Tableau-Stapel gefunden – Abbruch"); return }
        val okStreit = AiActionExecutor().execute(sim, AiAction.Play(streitFrom, sim.reserves[0]), 1).success
        log("1) Streit ♥9->Reserve[0]: ok=$okStreit | Reserve[0] n=${sim.reserves[0].cards.size} " +
            "top=${cardStr(sim.reserves[0].top)} | Rest own=${remainingCards(sim, 1)} opp=${remainingCards(sim, 0)}")
        opponentStoppCheck(sim, 1, "NUTZER")?.let { log("   -> Terminalwert $it"); return }

        val revealed = sim.hands[1].top
        sim.tapHand(sim.hands[1])
        log("2) TapHand erzwungen: aufgedeckt=${cardStr(revealed)} faceUp=${sim.hands[1].top?.faceUp}")
        opponentStoppCheck(sim, 1, "NUTZER")?.let { log("   -> Terminalwert $it"); return }

        val empty = sim.tableau.firstOrNull { it.cards.isEmpty() }
        if (empty == null) {
            log("3) Keine Freistelle vorhanden – Dame kann nicht aufs leere Feld")
        } else {
            val legal = sim.canMove(sim.hands[1], empty)
            val reason = sim.moveRejectionReason(sim.hands[1], empty)
            val score = scoring.candidateScore(sim, AiAction.Play(sim.hands[1], empty))
            log("3) Hand(${cardStr(sim.hands[1].top)})->Freistelle: legal=$legal Grund=$reason HARD-Score=$score")
            if (legal) {
                val ok = sim.move(sim.hands[1], empty)
                log("   ausgefuehrt=$ok | Rest own=${remainingCards(sim, 1)} opp=${remainingCards(sim, 0)}")
            }
        }
        log("Sofort-Eval nach den erzwungenen Zuegen (vor Fortsetzung):")
        logEvalBreakdown(sim, 1, "NUTZER-Sofort", gen)
        val total = manualAfterOwnMove(sim, 1, "NUTZER", gen, scoring)
        log("Nutzer-Variante Zykluswert=$total (Fallback=$fbRef, Streit=$stRef)")
    }

    /** Schritt 6: Warum landet die ♠Dame auf der Ablage statt auf der Freistelle? */
    private fun diagnoseStep6(state: Game, policy: ExpertPolicy, gen: GameLegalMoveGenerator, scoring: AiScoring) {
        log("---- Schritt 6: Ablage statt Freistelle? ----")
        val moves = gen.cardMoves(state)
        val fbRef = reflectFallback(policy, state)
        log("Legale Zuege bei offener Handkarte: ${moves.size} | Fallback-Zykluswert=$fbRef")
        moves.map { it to scoring.candidateScore(state, it) }
            .sortedByDescending { it.second }
            .forEach { (m, s) ->
                val v = reflectMove(policy, state, m)
                log("  Kandidat Score=$s Zyklus=$v ${describe(m)} -> " +
                    if (v > fbRef) "SCHLAEGT Fallback" else "schlaegt Fallback NICHT")
            }
        val empty = state.tableau.firstOrNull { it.cards.isEmpty() }
        val legal = empty != null && state.canMove(state.hands[1], empty)
        log("Freistelle vorhanden=${empty != null} | Hand->Freistelle legal=$legal" +
            if (empty != null) " Grund=${state.moveRejectionReason(state.hands[1], empty)}" else "")
        if (empty != null && legal) {
            log("Manueller Zweig Hand->Freistelle (protokolliert):")
            val sim = StateSnapshot.of(state).game
            val ok = executeMapped(sim, state, AiAction.Play(state.hands[1], empty), 1)
            log("  ausgefuehrt=$ok")
            if (ok) {
                val total = manualAfterOwnMove(sim, 1, "FREISTELLE", gen, scoring)
                log("  Zykluswert manuell=$total")
            }
        }
    }

    @Test
    fun diagnoseCycleBranches() {
        Assume.assumeTrue(
            "Diagnose-Test benötigt die lokale Datei prefs_savedgame.json (nur auf dem Entwicklungsrechner)",
            File(PREFS_PATH).exists()
        )
        GameLog.muted = true
        val target = Game()
        target.deserialize(File(PREFS_PATH).readText())
        val reversed = reverseAiTurn(target)
        verifyTargetState(target)

        val policy = ExpertPolicy(player = 1)
        val gen = GameLegalMoveGenerator()
        val scoring = AiScoring(
            1, AiDifficulty.HARD,
            AiPlayer.DEFAULT_LEAD_THRESHOLD, AiPlayer.DEFAULT_TRAIL_THRESHOLD
        )
        val foundationIdx = reversed.first { it.card.suit == Suit.KARO }.toIndex
        val tableauIdx = reversed.first { it.card.suit == Suit.KREUZ }.toIndex
        val wasteIdx = reversed.first { it.card.suit == Suit.PIK }.toIndex

        // Wie D7: ein AiPlayer begleitet den ganzen Zug (Loop-Guard-Kontext wie live)
        val ai = AiPlayer(1, AiDifficulty.EXPERT)
        val sim = StateSnapshot.of(target).game
        val liveActions = listOf<() -> Unit>(
            { sim.tapHand(sim.hands[1]) },
            { sim.move(sim.hands[1], sim.allPiles[foundationIdx]) },
            { sim.tapHand(sim.hands[1]) },
            { sim.move(sim.hands[1], sim.allPiles[tableauIdx]) },
            { sim.tapHand(sim.hands[1]) },
            { sim.move(sim.hands[1], sim.allPiles[wasteIdx]) }
        )
        for (step in 1..6) {
            log("Schritt $step: echte chooseAction=${describeAction(ai.chooseAction(sim))}")
            if (step == 1 || step == 3 || step == 5 || step == 6) {
                diagnoseStep(sim, step, policy, gen, scoring)
            }
            liveActions[step - 1].invoke()
        }

        File(OUT_PATH2).writeText(out.toString())
        assertTrue("ABGLEICH-Mismatches: $mismatches", mismatches.isEmpty())
    }

    companion object {
        private const val SEED = 1850650686109623150L
        private const val PREFS_PATH =
            "G:/Software Development/Streitpassions/app/build/reports/spielverlauf/prefs_savedgame.json"
        private const val OUT_PATH =
            "G:/Software Development/Streitpassions/app/build/reports/spielverlauf/streit_repro_output.txt"
        private const val OUT_PATH2 =
            "G:/Software Development/Streitpassions/app/build/reports/spielverlauf/cycle_diagnose_output.txt"
    }
}
