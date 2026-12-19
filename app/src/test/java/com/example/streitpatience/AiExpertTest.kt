package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Unit-Tests für die EXPERTE-KI ([AiDifficulty.EXPERTE] / [ExpertAiEngine]).
 *
 * Abgedeckt (Akzeptanzkriterien):
 * - EXPERTE ist als Stufe auswählbar/parsebar; EASY/MEDIUM/HARD unverändert.
 * - EXPERTE erzeugt nur legale Aktionen und übersieht nie einen Pflichtzug
 *   (kein Stopp-Anspruch gegen die KI nach deren Aktionen).
 * - Erzwungener Sieg und unvermeidbare Niederlage.
 * - "Stopp!"-Ruf bei menschlichem Pflichtverstoß.
 * - Permutationsinvarianz: Permutiert man die verdeckten gegnerischen Karten,
 *   ohne die sichtbaren Informationen zu ändern, ändert sich die Entscheidung nicht.
 * - Cache nur bei identischem Zustand (TT-Treffer), Neuberechnung nach
 *   Zustandsänderung.
 * - Freiwilliges Beenden ([Game.resign]) = Aufgabe = Sieg für den Gegner.
 */
class AiExpertTest {

    private val limits = ExpertAiEngine.ExpertLimits(
        maxTimeMs = 1500,
        maxNodes = 6000,
        maxTranspositions = 20000,
        maxDepth = 40,
        determinizations = 8,
        fullPermutationLimit = 5
    )

    /** Kleine Limits für das Partie-Smoke-Test (schnell, Legalität zählt). */
    private val fastLimits = ExpertAiEngine.ExpertLimits(
        maxTimeMs = 20,
        maxNodes = 200,
        maxTranspositions = 2000,
        maxDepth = 14,
        determinizations = 3,
        fullPermutationLimit = 4
    )

    private fun freshGame(): Game {
        val game = Game()
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        return game
    }

    private fun card(suit: Suit, rank: Int, owner: Int, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    private fun experte(seed: Long = 42L, lim: ExpertAiEngine.ExpertLimits = limits) =
        AiPlayer(1, AiDifficulty.EXPERTE, seed, expertLimits = lim)

    /** Eindeutiger Schlüssel einer Aktion (Stapel-Indizes + Typ), zustandsunabhängig vergleichbar. */
    private fun actionKey(game: Game, action: AiAction): String = when (action) {
        is AiAction.Play ->
            "Play:${game.allPiles.indexOf(action.from)}:${game.allPiles.indexOf(action.to)}"
        is AiAction.PlaySequence ->
            "Seq:${game.allPiles.indexOf(action.from)}:${action.startIndex}:${game.allPiles.indexOf(action.to)}"
        AiAction.TapHand -> "TapHand"
        AiAction.TapReserve -> "TapReserve"
        AiAction.None -> "None"
    }

    // ========== Stufe auswählbar / Parsing ==========

    @Test
    fun testExperteIsSelectableAndParsable() {
        assertEquals(AiDifficulty.EXPERTE, AiDifficulty.parse("EXPERTE"))
        assertEquals(AiDifficulty.EXPERTE, AiDifficulty.valueOf("EXPERTE"))
        assertTrue(AiDifficulty.values().contains(AiDifficulty.EXPERTE))
        // EASY/MEDIUM/HARD bleiben unverändert parsebar
        assertEquals(AiDifficulty.EASY, AiDifficulty.parse("EASY"))
        assertEquals(AiDifficulty.MEDIUM, AiDifficulty.parse("MEDIUM"))
        assertEquals(AiDifficulty.HARD, AiDifficulty.parse("HARD"))
        assertEquals(AiDifficulty.MEDIUM, AiDifficulty.parse(null))
    }

    // ========== Erzwungener Sieg ==========

    @Test
    fun testExperteTakesForcedWin() {
        val game = freshGame()
        // KI (Spieler 1) hat nur noch ein Ass auf dem Dreizehner – sofortiger Sieg.
        game.reserves[1].cards.add(card(Suit.HERZ, 1, 1))
        // Gegner hält eine verdeckte Karte ( Partie läuft noch).
        game.hands[0].cards.add(card(Suit.PIK, 5, 0, faceUp = false))
        game.currentPlayer = 1

        val ai = experte(seed = 42L)
        val action = ai.chooseAction(game)
        assertTrue("EXPERTE muss einen Zug wählen, got $action", action is AiAction.Play)
        action as AiAction.Play
        // Die letzte Restkarte (Reserve) gewinnt sofort – wohin sie gespielt wird,
        // ist egal; entscheidend ist, dass die KI sie jetzt spielt.
        assertEquals(game.reserves[1], action.from)

        ai.takeTurn(game)
        assertEquals("Erzwungener Sieg: KI muss gewonnen haben", 1, game.winner)
        assertTrue(game.isGameOver())
        assertFalse(game.isDraw)
    }

    // ========== Unvermeidbare Niederlage ==========

    @Test
    fun testExperteUnavoidableLoss() {
        val game = freshGame()
        // Gegner (Spieler 0) hat keine Restkarten mehr – sobald der KI-Zug endet,
        // hat der Gegner gewonnen. Die KI hat nur eine ♥5 (offen) auf der Hand, die
        // nirgendwo hin kann: alle Tableau-Felder sind mit schwarzen Königen
        // blockiert (♥5 ist rot, Rang 5 – passt auf keinen), die Ass-Stapel sind
        // leer (kein Ass), gegnerische Stapel sind leer (kein Streit-Ziel).
        // Einziger legaler Zug: ♥5 auf die eigene Ablage (Zugende) -> Gegner gewinnt.
        repeat(8) { game.tableau[it].cards.add(card(Suit.PIK, 13, 0)) }
        game.hands[1].cards.add(card(Suit.HERZ, 5, 1, faceUp = true))
        game.currentPlayer = 1

        val ai = experte(seed = 7L)
        // Alle Wurzelaktionen müssen Gewinnwahrscheinlichkeit 0 haben.
        val roots = ai.expert.rootValues(game)
        assertTrue("Es muss legale Wurzelaktionen geben", roots.isNotEmpty())
        for ((action, value) in roots) {
            assertEquals(
                "Unvermeidbare Niederlage: Wert von ${actionKey(game, action)} muss 0 sein",
                0.0, value, 1e-9
            )
        }
        // Die KI spielt trotzdem einen legalen Zug; danach gewinnt der Gegner.
        ai.takeTurn(game)
        assertEquals(0, game.currentPlayer)
        game.checkWinner() // Realer Meldepunkt: checkWinner() bei leerem Rest des Zugspielers
        assertEquals(0, game.winner)
    }

    // ========== Legalität + kein übersehener Pflichtzug (ganze Partie) ==========

    @Test
    fun testExpertePlaysOnlyLegalMovesAndNeverMissesMandatoryMove() {
        val game = Game()
        game.newGame(Random(7L))
        game.vsAi = true
        val ai = experte(seed = 1L, lim = fastLimits)
        val humanRng = Random(123L)

        var steps = 0
        while (!game.isGameOver() && steps < 400) {
            steps++
            if (game.currentPlayer == 1) {
                // Hat der Mensch einen Pflichtzug übersehen, ruft die KI sofort Stopp.
                if (game.stoppClaimableFor == 0) {
                    assertTrue(
                        "EXPERTE muss bei menschlichem Pflichtverstoß Stopp rufen",
                        ai.claimStoppIfClaimable(game)
                    )
                    assertEquals(1, game.currentPlayer)
                    continue
                }
                val action = ai.chooseAction(game)
                when (action) {
                    is AiAction.Play -> {
                        assertTrue(
                            "EXPERTE-Aktion muss legal sein: ${actionKey(game, action)}",
                            game.canMove(action.from, action.to)
                        )
                        assertTrue(game.move(action.from, action.to))
                    }
                    is AiAction.PlaySequence -> {
                        assertTrue(
                            "EXPERTE-Aktion muss legal sein: ${actionKey(game, action)}",
                            game.canMoveSequence(action.from, action.startIndex, action.to)
                        )
                        assertTrue(game.moveSequence(action.from, action.startIndex, action.to))
                    }
                    is AiAction.TapHand -> game.tapHand(game.hands[1])
                    is AiAction.TapReserve -> assertTrue(game.tapReserve(game.reserves[1]))
                    AiAction.None -> throw AssertionError("EXPERTE gab None im laufenden Spiel")
                }
                // Nach keiner EXPERTE-Aktion darf ein Stopp-Anspruch gegen die KI offen sein.
                assertNotEquals(
                    "EXPERTE darf keinen Pflichtzug übersehen (Stopp-Anspruch gegen KI)",
                    1, game.stoppClaimableFor
                )
            } else {
                // Menschlicher Spieler: gelegentlich Zug beenden / Hand aufdecken,
                // sonst zufälliger legaler Zug.
                val hand = game.hands[0]
                val waste = game.wastes[0]
                if (hand.top?.faceUp == true && game.canMove(hand, waste) && humanRng.nextBoolean()) {
                    game.move(hand, waste)
                } else if (hand.top?.faceUp == false && humanRng.nextBoolean()) {
                    game.tapHand(hand)
                } else {
                    val moves = mutableListOf<Pair<Pile, Pile>>()
                    for (from in game.allPiles) {
                        if (!game.isSource(from)) continue
                        for (to in game.allPiles) {
                            if (to !== from && game.canMove(from, to)) moves.add(from to to)
                        }
                    }
                    if (moves.isNotEmpty()) {
                        val (f, t) = moves[humanRng.nextInt(moves.size)]
                        game.move(f, t)
                    } else {
                        game.tapHand(game.hands[0])
                    }
                }
            }
        }
        assertTrue("Partie muss nach spätestens 400 Aktionen entschieden oder blockiert sein", game.isGameOver() || steps >= 400)
    }

    // ========== Stopp-Ruf bei menschlichem Pflichtverstoß ==========

    @Test
    fun testExperteCallsStoppOnHumanViolation() {
        val game = freshGame()
        // Mensch (Spieler 0) hat einen offenen Tableau-Pflichtzug (♥A auf leeren
        // Ass-Stapel) liegen lassen – Stopp-Anspruch gegen Spieler 0.
        game.tableau[0].cards.add(card(Suit.HERZ, 1, 0))
        game.hands[0].cards.add(card(Suit.PIK, 9, 0))
        game.hands[1].cards.add(card(Suit.KARO, 4, 1, faceUp = false))
        game.currentPlayer = 1
        game.stoppClaimableFor = 0

        val ai = experte()
        assertTrue("EXPERTE muss Stopp rufen", ai.claimStoppIfClaimable(game))
        assertNull(game.stoppClaimableFor)
        assertTrue(game.stoppHint)
        assertEquals("Nach dem Stopp-Ruf ist die KI am Zug", 1, game.currentPlayer)
        assertEquals(0, game.lastStopp?.offender)
        assertEquals(1, game.lastStopp?.caller)
    }

    @Test
    fun testClaimStoppIfClaimableRefusesSelfClaimAndNoClaim() {
        val game = freshGame()
        game.hands[1].cards.add(card(Suit.KARO, 4, 1))
        game.currentPlayer = 1
        val ai = experte()
        // Kein Anspruch offen
        assertFalse(ai.claimStoppIfClaimable(game))
        // Anspruch gegen die KI selbst: Selbst-Ruf verweigert
        game.stoppClaimableFor = 1
        assertFalse(ai.claimStoppIfClaimable(game))
        // Auch die anderen Stufen rufen über dasselbe Hilfsmittel (Verhalten unverändert)
        game.stoppClaimableFor = 0
        assertTrue(AiPlayer(1, AiDifficulty.EASY, 1L).claimStoppIfClaimable(game))
    }

    // ========== Permutationsinvarianz der verdeckten gegnerischen Karten ==========

    /**
     * Baut eine Stellung mit mehreren verdeckten gegnerischen Karten und einer
     * echten Entscheidung für die KI (♥3 auf ♥2-Foundation vs. andere Züge).
     */
    private fun permutationBaseGame(): Game {
        val game = freshGame()
        game.foundations[0].cards.add(card(Suit.HERZ, 2, 1))
        game.hands[1].cards.add(card(Suit.PIK, 7, 1, faceUp = false))
        game.hands[1].cards.add(card(Suit.HERZ, 3, 1))
        game.reserves[1].cards.add(card(Suit.KREUZ, 9, 1))
        game.tableau[0].cards.add(card(Suit.KARO, 8, 0))
        // Verdeckte gegnerische Karten (Reihenfolge unbekannt)
        game.reserves[0].cards.add(card(Suit.KARO, 5, 0, faceUp = false))
        game.reserves[0].cards.add(card(Suit.PIK, 11, 0, faceUp = false))
        game.reserves[0].cards.add(card(Suit.HERZ, 8, 0, faceUp = false))
        game.reserves[0].cards.add(card(Suit.PIK, 2, 0))
        game.hands[0].cards.add(card(Suit.KREUZ, 4, 0, faceUp = false))
        game.hands[0].cards.add(card(Suit.KARO, 12, 0, faceUp = false))
        game.currentPlayer = 1
        return game
    }

    /** Permutiert die verdeckten gegnerischen Karten (faceDown, owner==0) untereinander. */
    private fun permuteHiddenOpponentCards(game: Game, rng: Random) {
        val hidden = mutableListOf<Pair<Pile, Int>>()
        for (pile in game.allPiles) {
            for ((i, c) in pile.cards.withIndex()) {
                if (!c.faceUp && c.owner == 0) hidden.add(pile to i)
            }
        }
        val identities = hidden.map { pos -> val c = pos.first.cards[pos.second]; c.suit to c.rank }.shuffled(rng)
        for (entry in hidden.zip(identities)) {
            val pos = entry.first
            val id = entry.second
            pos.first.cards[pos.second] = Card(id.first, id.second, 0, faceUp = false)
        }
    }

    @Test
    fun testExperteDecisionInvariantUnderHiddenCardPermutation() {
        val game1 = permutationBaseGame()
        val game2 = permutationBaseGame()
        permuteHiddenOpponentCards(game2, Random(99L))

        // Sichtbare Informationen müssen identisch sein
        assertEquals(visibleSignature(game1), visibleSignature(game2))

        val ai1 = experte(seed = 77L)
        val ai2 = experte(seed = 77L)
        val action1 = ai1.chooseAction(game1)
        val action2 = ai2.chooseAction(game2)
        assertEquals(
            "Permutation der verdeckten gegnerischen Karten darf die EXPERTE-Entscheidung nicht ändern",
            actionKey(game1, action1), actionKey(game2, action2)
        )
    }

    /** Signatur nur der sichtbaren Informationen (verdeckte gegn. Karten als "?"). */
    private fun visibleSignature(game: Game): String = buildString {
        append("p=").append(game.currentPlayer).append(";s=").append(game.stoppClaimableFor)
        for (pile in game.allPiles) {
            append('|').append(pile.type.ordinal).append(':').append(pile.owner).append('[')
            for (c in pile.cards) {
                if (c.faceUp || c.owner == 1) append("${c.suit.name}${c.rank}${c.owner}+,")
                else append("?,")
            }
            append(']')
        }
    }

    // ========== Cache / Neuberechnung ==========

    @Test
    fun testExperteCacheHitOnIdenticalStateAndRecomputeOnChange() {
        val game = permutationBaseGame()
        val ai = experte(seed = 5L)

        val before = ai.expert.searchCount
        val a1 = ai.chooseAction(game)
        assertEquals(before + 1, ai.expert.searchCount)
        val hitsAfterFirst = ai.expert.ttHits

        // Identischer Zustand: gleiche Entscheidung, Cache wird genutzt (TT-Treffer)
        val a2 = ai.chooseAction(game)
        assertEquals("Gleicher Zustand muss dieselbe Aktion liefern", actionKey(game, a1), actionKey(game, a2))
        assertEquals(before + 2, ai.expert.searchCount)
        assertTrue(
            "Zweite Neuberechnung auf identischem Zustand muss Cache-Treffer liefern",
            ai.expert.ttHits > hitsAfterFirst
        )

        // Zustandsänderung: Neuberechnung (searchCount steigt weiter)
        assertTrue(ai.executeNext(game))
        val a3 = ai.chooseAction(game)
        assertEquals(before + 4, ai.expert.searchCount)
        assertTrue("Nach Zustandsänderung muss eine legale Aktion kommen", a3 !is AiAction.None)
        if (a3 is AiAction.Play) assertTrue(game.canMove(a3.from, a3.to))
    }

    // ========== Freiwilliges Beenden = Aufgabe ==========

    @Test
    fun testResignCountsAsLossForQuittingPlayer() {
        val g = Game()
        g.newGame(Random(3L))
        assertFalse(g.isGameOver())
        g.resign(0)
        assertEquals("Aufgabe von Spieler 0 ist Sieg für Spieler 1", 1, g.winner)
        assertTrue(g.isGameOver())
        assertFalse(g.isDraw)
        // Erneutes Beenden ändert das Ergebnis nicht
        g.resign(1)
        assertEquals(1, g.winner)

        val g2 = Game()
        g2.newGame(Random(4L))
        g2.resign(1)
        assertEquals(0, g2.winner)
        assertTrue(g2.isGameOver())
    }
}
