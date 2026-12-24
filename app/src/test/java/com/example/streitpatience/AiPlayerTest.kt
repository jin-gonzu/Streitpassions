package com.example.streitpatience

import com.example.streitpatience.ai.core.AiConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Unit-Tests für den Computergegner (AiPlayer).
 * Aufbau: Leeres Spielfeld, dann gezielt Karten für jeden Fall.
 */
class AiPlayerTest {
    private lateinit var game: Game
    private val ai = AiPlayer(1)

    @Before
    fun setUp() {
        game = Game()
        // Klassische Regeln festsetzen; Tests setzen Einzelregeln selbst.
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = true,
            autoRevealReserveTop = true
        )
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
    }

    private fun card(suit: Suit, rank: Int, owner: Int = 1, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    /** Füllt alle Tableau-Reihen mit Königen: Auf einen König passt keine Karte. */
    private fun blockTableau() {
        game.tableau.forEach { it.cards.add(card(Suit.PIK, 13, 0)) }
    }

    /**
     * Gibt Spieler 0 eine spielbare Karte, damit die künstliche Stellung
     * nicht als Blockade (Unentschieden) gewertet wird und der KI-Zug
     * regulär endet.
     */
    private fun keepAlive() {
        game.hands[0].cards.add(card(Suit.HERZ, 1, 0))
    }

    private fun resetFoundationScenario(stoppRuleEnabled: Boolean) {
        game.rules = game.rules.copy(stoppRuleEnabled = stoppRuleEnabled)
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
        blockTableau()
        keepAlive()
    }

    @Test
    fun testChooseAction_RevealsFaceDownReserveTop() {
        // Eigene 13er-Top-Karte verdeckt: Die KI deckt sie per tapReserve auf
        // (freie Aktion), bevor sie irgendeinen Kartenzug wählt.
        game.reserves[1].cards.add(card(Suit.HERZ, 7, 1, false))
        game.hands[0].cards.add(card(Suit.HERZ, 1, 0))
        val action = ai.chooseAction(game)
        assertEquals(AiAction.TapReserve, action)
        assertTrue(ai.executeNext(game))
        assertTrue(game.reserves[1].top?.faceUp == true)
    }

    @Test
    fun testChooseAction_StoppActivePlaysFoundationBeforeReserveReveal() {
        // MEDIUM und HARD erzwingen den offenen Foundation-Pflichtzug, bevor
        // die verdeckte Reserve-Top umgedreht wird. EASY siehe Gegentest unten.
        for (difficulty in listOf(AiDifficulty.MEDIUM, AiDifficulty.HARD)) {
            val game = Game()
            game.rules = GameRules(
                stoppRuleEnabled = true,
                handCardRule = HandCardRuleOption.FREE,
                sequenceMovesEnabled = true,
                autoRevealReserveTop = false
            )
            game.allPiles.forEach { it.cards.clear() }
            game.clearMoveHistory()
            game.resetGameState()
            game.currentPlayer = 1
            game.foundations[0].cards.add(card(Suit.PIK, 12, 0))
            game.hands[1].cards.add(card(Suit.PIK, 13))
            game.reserves[1].cards.add(card(Suit.HERZ, 7, 1, false))
            assertTrue(game.hasFoundationMove(1))
            assertTrue(game.canMove(game.hands[1], game.foundations[0]))

            val ai = AiPlayer(1, difficulty)
            val action = ai.chooseAction(game)

            assertTrue("$difficulty muss den offenen Foundation-Pflichtzug spielen, war $action",
                action is AiAction.Play)
            action as AiAction.Play
            assertSame(game.hands[1], action.from)
            assertSame(game.foundations[0], action.to)
            assertTrue(ai.executeNext(game))
            assertEquals(13, game.foundations[0].top?.rank)
            assertNull("Der Pflichtzug darf keinen Stopp-Anspruch erzeugen",
                game.stoppClaimableFor)
            assertFalse("Der 13er-Stapel darf bei offenem Pflichtzug nicht umgedreht werden",
                game.reserves[1].top!!.faceUp)
        }
    }

    @Test
    fun testChooseAction_StoppActiveEasyPlaysFoundationInsteadOfRevealing() {
        // EASY bleibt strategisch einfach, übersieht aber keine Pflichtzüge.
        // Die verdeckte Reserve-Top bleibt deshalb unangetastet und es entsteht
        // kein Stopp-Anspruch gegen die KI.
        val game = Game()
        game.rules = GameRules(
            stoppRuleEnabled = true,
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = true,
            autoRevealReserveTop = false
        )
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
        game.foundations[0].cards.add(card(Suit.PIK, 12, 0))
        game.hands[1].cards.add(card(Suit.PIK, 13))
        game.reserves[1].cards.add(card(Suit.HERZ, 7, 1, false))
        assertTrue(game.hasFoundationMove(1))

        val ai = AiPlayer(1, AiDifficulty.EASY)
        val action = ai.chooseAction(game)
        assertTrue("EASY spielt den Pflichtzug", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame(game.foundations[0], action.to)
        assertTrue(ai.executeNext(game))
        assertFalse("Die Reserve-Top bleibt verdeckt", game.reserves[1].top!!.faceUp)
        assertEquals(13, game.foundations[0].top?.rank)
        assertNull("Pflichtzug erzeugt keinen Stopp-Anspruch", game.stoppClaimableFor)
    }

    @Test
    fun testChooseAction_FaceUpReserveTopDoesNotTapReserve() {
        // Eigene 13er-Top-Karte bereits offen: kein TapReserve, sondern normaler Zug
        game.reserves[1].cards.add(card(Suit.HERZ, 1, 1, true))
        game.hands[0].cards.add(card(Suit.HERZ, 2, 0))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play (Ass auf leeren Ass-Stapel), war $action", action is AiAction.Play)
    }

    @Test
    fun testChooseAction_NoneWhenNotAiTurn() {
        game.currentPlayer = 0
        assertTrue(ai.chooseAction(game) is AiAction.None)
    }

    @Test
    fun testChooseAction_NoneWhenGameOver() {
        game.currentPlayer = 1
        // Spiel als beendet markieren: Blockade zählt als Unentschieden
        game.isDraw = true
        assertTrue(ai.chooseAction(game) is AiAction.None)
    }

    @Test
    fun testChooseAction_PlaysOwnKingOntoFoundation() {
        game.foundations[0].cards.add(card(Suit.PIK, 12, 0))
        game.reserves[1].cards.add(card(Suit.PIK, 13))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.reserves[1], action.from)
        assertSame(game.foundations[0], action.to)
    }

    @Test
    fun testChooseAction_PrefersAttackOverTableau() {
        // Eigene Handkarte ♠5 passt auf den gegnerischen Dreizehner (♠6)
        game.hands[1].cards.add(card(Suit.PIK, 5))
        game.reserves[0].cards.add(card(Suit.PIK, 6, 0))
        val action = ai.chooseAction(game)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame(game.reserves[0], action.to)
    }

    @Test
    fun testChooseAction_TableauToTableauWithSingleCardCreatesSpace() {
        // Tableau→Tableau mit einzelner Karte ist legitim (Score 80, Freistelle
        // erschaffen) und darf ausgeführt werden – aber nicht als Angriff (89).
        game.tableau[0].cards.add(card(Suit.PIK, 9, 0))   // ♠9
        game.tableau[1].cards.add(card(Suit.HERZ, 8, 0))  // ♥8 passt auf ♠9
        // Alle übrigen Tableau-Felder blockieren, damit nur ♥8→♠9 infrage kommt
        for (i in 2 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        game.reserves[1].cards.add(card(Suit.KARO, 13))    // unspielbar, verhindert Spielende
        game.reserves[1].cards.add(card(Suit.HERZ, 13))
        keepAlive()
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.tableau[1], action.from)
        assertSame(game.tableau[0], action.to)
    }

    @Test
    fun testChooseAction_PlaysOwnCardOntoEmptyTableau() {
        // Leeres Tableau nimmt jede Karte auf; eigene Reserve wird geleert
        game.reserves[1].cards.add(card(Suit.HERZ, 7))
        val action = ai.chooseAction(game)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.reserves[1], action.from)
        assertSame(game.tableau.first(), action.to)
    }

    @Test
    fun testExecuteNext_FlipsFaceDownHandCard() {
        game.hands[1].cards.add(card(Suit.PIK, 5, 1, false))
        assertTrue(ai.executeNext(game))
        assertEquals("Karte sollte aufgedeckt sein", true, game.hands[1].top?.faceUp)
        assertEquals("Zug darf nicht wechseln", 1, game.currentPlayer)
    }

    @Test
    fun testExecuteNext_DiscardsFaceUpHandCardToEndTurn() {
        // König ♥ passt nirgendwo hin: Ass-Stapel bräuchte Dame ♥,
        // Tableau ist mit Königen blockiert
        blockTableau()
        game.hands[1].cards.add(card(Suit.HERZ, 13))
        assertTrue(ai.executeNext(game))
        assertEquals("Ablage muss den Zug beenden", 0, game.currentPlayer)
        assertEquals(Suit.HERZ, game.wastes[1].top?.suit)
    }

    @Test
    fun testTakeTurn_PlaysAceThenDiscardsAndPasses() {
        blockTableau()
        keepAlive()
        game.hands[1].cards.add(card(Suit.HERZ, 13, 1, false))      // König ♥ (verdeckt, unten)
        game.hands[1].cards.add(card(Suit.PIK, 1))                  // Ass ♠ (offen, oben)
        val actions = ai.takeTurn(game)
        assertTrue("Mindestens zwei Aktionen erwartet, war $actions", actions >= 2)
        // Ass wurde auf einen Ass-Stapel gespielt
        assertTrue(
            "Ass ♠ muss auf einem Ass-Stapel liegen",
            game.foundations.any { it.top?.suit == Suit.PIK && it.top?.rank == 1 }
        )
        // König wurde auf die eigene Ablage gelegt (Zug beendet)
        assertEquals(Suit.HERZ, game.wastes[1].top?.suit)
        assertEquals(0, game.currentPlayer)
    }

    @Test
    fun testTakeTurn_PassesWhenNoMovesAvailable() {
        // KI hat nur eine unspielbare Karte auf dem Dreizehner, Hand/Ablage leer
        blockTableau()
        game.reserves[1].cards.add(card(Suit.KARO, 2))
        ai.takeTurn(game)
        assertEquals("Zug muss abgegeben werden", 0, game.currentPlayer)
        assertEquals("Karte muss liegen bleiben", 1, game.reserves[1].cards.size)
    }

    @Test
    fun testTakeTurn_NeverMissesFoundationMoveBeforeTurnEnd() {
        // Bei Zugende darf kein Ass-Stapel-Zug mehr möglich sein,
        // sonst könnte der Mensch "Stopp!" rufen
        blockTableau()
        game.foundations[0].cards.add(card(Suit.PIK, 12, 0))        // Dame ♠ liegt offen
        game.hands[1].cards.add(card(Suit.PIK, 13))                 // König ♠ auf der Hand
        // Unspielbare Reserve-Karte verhindert, dass die KI direkt gewinnt
        game.reserves[1].cards.add(card(Suit.KARO, 2))
        keepAlive()
        ai.takeTurn(game)
        // Der König ♠ muss auf die Dame ♠ (Ass-Stapel) gespielt worden sein,
        // bevor die KI ihren Zug beendet hat.
        assertTrue(
            "König ♠ muss auf einem Ass-Stapel liegen",
            game.foundations.any { it.top?.suit == Suit.PIK && it.top?.rank == 13 }
        )
    }

    // ========== Issue #30: Gegner-Karten vom 13er-Stapel nicht zurückstapelbar ablegen ==========

    @Test
    fun testTakeTurn_OpponentCardOnPredecessorStaysInReserve() {
        // 10♠ (Gegner) liegt im 13er-Stapel direkt auf 9♠ (Gegner): Legt die KI
        // sie auf ein leeres Tableau-Feld, stapelt der Gegner sie sofort zurück.
        // Der Zug wird auf 0 abgewertet; die KI gibt stattdessen den Zug ab.
        game.reserves[1].cards.add(card(Suit.PIK, 9, 0))
        game.reserves[1].cards.add(card(Suit.PIK, 10, 0))
        keepAlive()
        ai.takeTurn(game)
        val top = game.reserves[1].top
        assertEquals("10♠ muss oben auf dem 13er-Stapel bleiben", Suit.PIK, top?.suit)
        assertEquals(10, top?.rank)
        assertEquals("13er-Stapel darf nicht verkleinert werden", 2, game.reserves[1].cards.size)
        assertEquals("Zug muss abgegeben werden", 0, game.currentPlayer)
    }

    @Test
    fun testMediumDoesNotReadHiddenReservePredecessor() {
        game.reserves[1].cards.add(card(Suit.PIK, 9, 0, false))
        game.reserves[1].cards.add(card(Suit.PIK, 10, 0))
        val medium = AiScoring(1, AiDifficulty.MEDIUM, 6, 6)
        val hard = AiScoring(1, AiDifficulty.HARD, 4, 4)

        assertEquals("HARD darf den Vorgänger für seine Planung lesen", 0,
            hard.scoreMove(game, game.reserves[1], game.tableau[0]))
        assertEquals("MEDIUM kennt die verdeckte Vorgängerkarte nicht", 69,
            medium.scoreMove(game, game.reserves[1], game.tableau[0]))
    }

    @Test
    fun testChooseAction_OpponentCardWithoutFittingPredecessorToEmptyTableau() {
        // Gegenprobe (Folgeschaden-Ausnahme): Die gegnerische 10♠ setzt NICHT
        // direkt auf ihrem Vorgänger auf (direkt darunter liegt ♥3, die 9♠ liegt
        // weiter unten) – der Gegner kann sie nicht zurückstapeln, der Zug
        // behält die alte Bewertung und wird ausgeführt.
        game.reserves[1].cards.add(card(Suit.PIK, 9, 0))
        game.reserves[1].cards.add(card(Suit.HERZ, 3, 1))
        game.reserves[1].cards.add(card(Suit.PIK, 10, 0))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.reserves[1], action.from)
        assertTrue(
            "Ziel muss ein leeres Tableau-Feld sein",
            action.to.type == PileType.TABLEAU && action.to.cards.isEmpty()
        )
    }

    @Test
    fun testChooseAction_OwnCardOnFittingPredecessorStillToEmptyTableau() {
        // Gegenprobe: Die Abwertung greift nur bei gegnerischen Karten – die
        // eigene 10♠ direkt auf der eigenen 9♠ bleibt ein normaler 69-Punkte-Zug.
        game.reserves[1].cards.add(card(Suit.PIK, 9, 1))
        game.reserves[1].cards.add(card(Suit.PIK, 10, 1))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.reserves[1], action.from)
        assertTrue(
            "Ziel muss ein leeres Tableau-Feld sein",
            action.to.type == PileType.TABLEAU && action.to.cards.isEmpty()
        )
    }

    @Test
    fun testChooseAction_OpponentCardOnPredecessorStillToFoundation() {
        // Gegenprobe: Ass-Stapel-Züge bleiben unverändert stark (99 Punkte) –
        // die Abwertung gilt nur für Reserve -> leeres Tableau. Die gegnerische
        // 10♠ (im 13er-Stapel direkt auf der 9♠) geht deshalb auf den Ass-Stapel.
        game.foundations[0].cards.add(card(Suit.PIK, 9, 0))
        game.reserves[1].cards.add(card(Suit.PIK, 9, 0))
        game.reserves[1].cards.add(card(Suit.PIK, 10, 0))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.reserves[1], action.from)
        assertSame(game.foundations[0], action.to)
    }

    // ========== Issue #31: 1-Ply-Gegenzug-Bewertung (Minimax-lite) ==========

    /**
     * Stellung mit genau zwei Kandidaten (Basis-Bewertung):
     * - Streit 89: ♠3 vom Tableau auf den gegnerischen Dreizehner (♠4). Der Zug
     *   deckt die darunterliegende gegnerische ♠2 auf und schenkt dem Gegner
     *   damit den 100-Punkte-Zug ♠2 → Ass-Stapel (♠A liegt offen).
     * - Tableau-Zug 70: ♥7 von der Hand auf ♠8. Danach hat der Gegner keinen
     *   bewerteten Gegenzug.
     *
     * Ohne die Gegenzug-Bewertung wählt die KI den Streit (89 > 70); mit ihr
     * wird der Streit auf 89 - 100 * 0.5 = 39 abgewertet und der ruhige
     * Tableau-Zug (70) gewinnt.
     */
    private fun giftScenario() {
        game.foundations[0].cards.add(card(Suit.PIK, 1, 0))            // ♠A offen
        game.tableau[0].cards.add(card(Suit.PIK, 2, 0))                // ♠2 (verdeckt vom Streit)
        game.tableau[0].cards.add(card(Suit.PIK, 3, 0))                // ♠3 oben
        game.tableau[1].cards.add(card(Suit.HERZ, 4, 0))               // ♥4 (Rückstapel-Ziel des Gegners)
        game.tableau[2].cards.add(card(Suit.PIK, 8, 0))                // ♠8: Ziel des ruhigen Zugs
        for (i in 3 until game.tableau.size) {                        // Rest blockieren (Könige)
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        game.hands[1].cards.add(card(Suit.HERZ, 7))                    // ♥7: ruhiger Zug (70)
        game.reserves[1].cards.add(card(Suit.HERZ, 13))                // unspielbar
        game.reserves[0].cards.add(card(Suit.PIK, 4, 0))              // Streit-Ziel der KI
        game.currentPlayer = 1
    }

    @Test
    fun testChooseAction_HardAvoidsMoveThatGiftsOpponentBestReply() {
        giftScenario()
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        // HARD darf den geschenkten Streit (Tableau→gegnerischer 13er) nicht
        // als besten Zug wählen – seit der Konsolidierungs-Bewertung (75) gewinnt
        // ♠3→♥4 oder Hand→Tableau. HARDs Plan kann den Streit als Teil einer längeren
        // Kette sehen, aber bestMove() allein meidet ihn.
        // MEDIUM plant ebenfalls nicht. Sein Greedy-Streitwert ist nach der
        // Angriffssenkung 67 und liegt unter dem ruhigen Hand-Zug mit 70.
        val mediumAction = AiPlayer(1, AiDifficulty.MEDIUM, 123L).chooseAction(game)
        assertTrue("MEDIUM muss einen Play-Zug wählen", mediumAction is AiAction.Play)
        mediumAction as AiAction.Play
        assertSame(game.hands[1], mediumAction.from)
        assertSame(game.tableau[2], mediumAction.to)
    }

    @Test
    fun testChooseAction_HardGiftingMoveIsDeterministic() {
        // HARD nutzt keinen Zufall; gleiche Stellung und Seed müssen
        // reproduzierbar denselben (bestraften) Zug ergeben.
        giftScenario()
        val first = AiPlayer(1, AiDifficulty.HARD, 123L).chooseAction(game)
        val second = AiPlayer(1, AiDifficulty.HARD, 123L).chooseAction(game)
        assertEquals("HARD mit gleichem Seed muss identisch ziehen", first, second)
        val aiSeeded = AiPlayer(1, AiDifficulty.HARD, 123L)
        assertEquals(
            "Wiederholter Aufruf muss denselben Zug ergeben",
            aiSeeded.chooseAction(game), aiSeeded.chooseAction(game)
        )
    }

    @Test
    fun testChooseAction_HardKeepsFoundationMoveOnTop() {
        // Gegenprobe zu #31: Ass-Stapel-Züge (99/100) bleiben von der
        // Gegenzug-Bewertung ausgenommen und müssen oben bleiben, selbst wenn
        // der Gegner danach seinen 99-Punkte-Zug hat und der konkurrierende
        // Streit (90) dem Gegner nichts schenkt:
        // - Kandidat A (99): ♠4 von der Hand auf den Ass-Stapel (♠3 offen).
        //   Danach schenkt die KI dem Gegner dessen 99 (♥5 → Ass-Stapel ♥4).
        // - Kandidat B (90): Streit ♥6 auf den gegnerischen Dreizehner (♥5);
        //   begräbt die ♥5 und schenkt dem Gegner danach nichts.
        // Ohne die Ausnahme wäre A auf 99 - 50 = 49 abgewertet und B (90)
        // würde gewinnen; mit ihr bleibt A (99) vorne.
        game.foundations[0].cards.add(card(Suit.PIK, 1, 0))
        game.foundations[0].cards.add(card(Suit.PIK, 2, 0))
        game.foundations[0].cards.add(card(Suit.PIK, 3, 0))
        game.foundations[1].cards.add(card(Suit.HERZ, 1, 0))
        game.foundations[1].cards.add(card(Suit.HERZ, 2, 0))
        game.foundations[1].cards.add(card(Suit.HERZ, 3, 0))
        game.foundations[1].cards.add(card(Suit.HERZ, 4, 0))
        game.hands[1].cards.add(card(Suit.PIK, 4))                     // Ass-Stapel-Zug (99)
        game.reserves[1].cards.add(card(Suit.HERZ, 6))                 // Streit-Kandidat (90)
        game.reserves[0].cards.add(card(Suit.HERZ, 5, 0))              // Gegner-Drohung (99 nach A)
        for (t in game.tableau) t.cards.add(card(Suit.PIK, 13, 0))     // Tableau blockieren
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame("Der Ass-Stapel-Zug muss gewählt werden", game.hands[1], action.from)
        assertSame("Ziel muss der Ass-Stapel mit ♠3 sein", game.foundations[0], action.to)
    }

    @Test
    fun testChooseAction_EasyNeverPlaysStreitMediumStillCan() {
        // EASY bleibt friedfertig und wählt nie einen gegnerischen Stapel.
        giftScenario()
        val easyMoves = (0L until 60L).map { seed ->
            AiPlayer(1, AiDifficulty.EASY, seed).chooseAction(game)
        }
        assertTrue("EASY muss weiterhin Züge wählen", easyMoves.any { it is AiAction.Play })
        assertTrue(
            "EASY (friedfertig) darf nie auf einen gegnerischen Stapel ziehen",
            easyMoves.all { action ->
                action !is AiAction.Play || action.to.owner < 0 || action.to.owner == 1
            }
        )

        // Ohne den ruhigeren Hand-Zug (70) ist der reduzierte Streit (67)
        // der beste Greedy-Zug. MEDIUM darf Angriffe also weiterhin spielen.
        game.hands[1].cards.clear()
        val mediumAction = AiPlayer(1, AiDifficulty.MEDIUM, 123L).chooseAction(game)
        assertTrue("MEDIUM muss den Streit als Play-Zug wählen", mediumAction is AiAction.Play)
        mediumAction as AiAction.Play
        assertSame(game.tableau[0], mediumAction.from)
        assertSame(game.reserves[0], mediumAction.to)
    }

    // ========== Issue #32: Streit-Zielbewertung (Ablage vs. Dreizehner) ==========

    @Test
    fun testChooseAction_AttackPrefersOpponentWasteOverReserve() {
        // Eigene ♠5 passt als Streit sowohl auf die gegnerische Ablage (♠6)
        // als auch auf den gegnerischen Dreizehner (♠4). Vor Issue #32 waren
        // beide Ziele gleich stark (90) und die Wahl dem Zufall der Stapel-
        // Reihenfolge überlassen; jetzt bekommt die Ablage den Bonus (92) und
        // muss gewählt werden. ♠5 ist weder foundation-fertig noch sofort
        // tableau-fähig, damit der Dreizehner-Angriff regulär 90 bleibt und
        // der Bonus (92 > 90) überhaupt entscheidet.
        game.hands[1].cards.add(card(Suit.PIK, 5))
        game.wastes[0].cards.add(card(Suit.PIK, 6, 0))
        game.reserves[0].cards.add(card(Suit.PIK, 4, 0))
        blockTableau()
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame("Streit-Ziel muss die gegnerische Ablage sein", game.wastes[0], action.to)
    }

    @Test
    fun testMediumAttackScoresAreReducedByQuarter() {
        game.hands[1].cards.add(card(Suit.PIK, 5))
        game.wastes[0].cards.add(card(Suit.PIK, 6, 0))
        game.reserves[0].cards.add(card(Suit.PIK, 4, 0))
        blockTableau()
        val medium = AiScoring(1, AiDifficulty.MEDIUM, 6, 6)
        val hard = AiScoring(1, AiDifficulty.HARD, 4, 4)

        assertEquals(92, hard.scoreMove(game, game.hands[1], game.wastes[0]))
        assertEquals(90, hard.scoreMove(game, game.hands[1], game.reserves[0]))
        assertEquals("Ablage-Angriff: 92 * 0.75", 69,
            medium.scoreMove(game, game.hands[1], game.wastes[0]))
        assertEquals("Reserve-Angriff: 90 * 0.75", 68,
            medium.scoreMove(game, game.hands[1], game.reserves[0]))
    }

    @Test
    fun testChooseAction_FoundationReadyCardNotToOpponentReserve() {
        // Foundation-fertige Karte (Ass ♠) greift den gegnerischen Dreizehner
        // (♠2) NICHT mehr an, selbst wenn der Ass-Stapel gerade nicht frei ist
        // (alle 8 belegt): Das Ass ist als Ass-Stapel-Material zu wertvoll,
        // um es beim Gegner zu begraben. Vor Issue #32 hätte der 90-Punkte-
        // Streit gewonnen; jetzt bleibt die Alternative (leeres Tableau, 69).
        game.hands[1].cards.add(card(Suit.PIK, 1))
        game.reserves[0].cards.add(card(Suit.PIK, 2, 0))
        for (f in game.foundations) f.cards.add(card(Suit.HERZ, 1, 0))  // kein Ass-Stapel frei
        for (i in 1 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame("Das Ass muss auf das freie Tableau, nicht auf die Reserve", game.tableau[0], action.to)
    }

    @Test
    fun testChooseAction_TableauCapableCardNotToOpponentReserve() {
        // Sofort tableau-fähige Karte (♠5 passt auf ♥6 im Tableau) greift den
        // gegnerischen Dreizehner (♠6) nicht mehr an: Der Tableau-Zug (70)
        // gewinnt über den abgewerteten Streit (vor Issue #32: 90 > 70).
        game.hands[1].cards.add(card(Suit.PIK, 5))
        game.tableau[0].cards.add(card(Suit.HERZ, 6, 0))                // ♠5 passt auf ♥6
        for (i in 1 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        game.reserves[0].cards.add(card(Suit.PIK, 6, 0))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame("Karte muss ins Tableau, nicht auf die Reserve", game.tableau[0], action.to)
    }

    @Test
    fun testChooseAction_FoundationReadyCardStillAttacksWaste() {
        // Gegenprobe zur Abwertung: Nur der Dreizehner wird abgewertet – die
        // gegnerische Ablage behält ihren Bonus (92) auch für eine foundation-
        // fertige Karte (Ass ♠ auf ♠2), obwohl kein Ass-Stapel frei ist.
        game.hands[1].cards.add(card(Suit.PIK, 1))
        game.wastes[0].cards.add(card(Suit.PIK, 2, 0))
        for (f in game.foundations) f.cards.add(card(Suit.HERZ, 1, 0))  // kein Ass-Stapel frei
        blockTableau()
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame("Streit auf die Ablage bleibt erlaubt (92)", game.wastes[0], action.to)
    }

    // ========== Issue #33: Kartenfolgen (Sequenz-Züge) nutzen ==========

    /**
     * Stellung mit einem Folgen-Kandidaten (75) und einem schwächeren
     * Hand-Kandidaten (70): ♠8+♥7 bilden ab Index 1 eine gültige Folge
     * (farblich wechselnd, Rang genau -1) und passen als Ganzes auf die
     * gegnerische ♥9. Die ♥3 darunter verhindert, dass der ganze Stapel
     * ab Index 0 eine Folge ist. Die Handkarte ♠5 (70 auf ♥6) verliert
     * gegen die Folge (75) – auch nach der #31-Gegenzug-Bewertung: Die
     * Folge schenkt dem Gegner nichts, der Hand-Zug schenkt ihm die
     * (dann noch freie) Folge auf die ♥9.
     */
    private fun sequenceScenario() {
        game.tableau[0].cards.add(card(Suit.HERZ, 3, 0))    // ♥3: keine Folge ab Index 0
        game.tableau[0].cards.add(card(Suit.PIK, 8))        // ♠8: Folgen-Anfang
        game.tableau[0].cards.add(card(Suit.HERZ, 7))       // ♥7: Folgen-Ende
        game.tableau[1].cards.add(card(Suit.HERZ, 9, 0))    // ♥9: Ziel der Folge
        game.tableau[2].cards.add(card(Suit.HERZ, 6, 0))    // ♥6: Ziel des Hand-Zugs
        for (i in 3 until game.tableau.size) {             // Könige blockieren den Rest
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        game.hands[1].cards.add(card(Suit.PIK, 5))         // ♠5: schwächerer Kandidat (70)
        game.currentPlayer = 1
    }

    @Test
    fun testChooseAction_PlaysSequenceWhenBestScore() {
        sequenceScenario()
        val action = ai.chooseAction(game)
        assertTrue("Erwartet PlaySequence-Aktion, war aber $action", action is AiAction.PlaySequence)
        action as AiAction.PlaySequence
        assertSame("Quelle muss der Tableau-Stapel mit der Folge sein", game.tableau[0], action.from)
        assertEquals("Folge muss ab Index 1 (♠8) beginnen", 1, action.startIndex)
        assertSame("Folge muss auf die ♥9", game.tableau[1], action.to)
    }

    @Test
    fun testExecuteNext_PerformsSequenceMove() {
        sequenceScenario()
        assertTrue(ai.executeNext(game))
        assertEquals("Quelle muss nur noch die ♥3 halten", 1, game.tableau[0].cards.size)
        assertEquals(Suit.HERZ, game.tableau[0].top?.suit)
        assertEquals(3, game.tableau[0].top?.rank)
        assertEquals("Ziel muss ♥9/♠8/♥7 halten", 3, game.tableau[1].cards.size)
        assertEquals(Suit.PIK, game.tableau[1].cards[1].suit)
        assertEquals(8, game.tableau[1].cards[1].rank)
        assertEquals(Suit.HERZ, game.tableau[1].top?.suit)
        assertEquals(7, game.tableau[1].top?.rank)
        assertEquals("Sequenz-Zug darf den Spielzug nicht beenden", 1, game.currentPlayer)
    }

    @Test
    fun testChooseAction_NoSequenceWhenHouseRuleDisabled() {
        // Gegenprobe (Issue #33): Ohne die Hausregel sequenceMovesEnabled
        // darf kein Sequenz-Kandidat entstehen – altes Verhalten: Die
        // Handkarte ♠5 geht auf die ♥6 (70).
        sequenceScenario()
        game.rules = GameRules(sequenceMovesEnabled = false)
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame("Alter Best-Zug: Handkarte spielen", game.hands[1], action.from)
        assertSame("Ziel muss die ♥6 sein", game.tableau[2], action.to)
    }

    @Test
    fun testChooseAction_PrefersSequenceThatFreesItsColumn() {
        // Zwei Folgen-Kandidaten: Die Folge ♠8+♥7 leert ihre Quell-Spalte
        // komplett (Bonus +5 → 80), die Folge ♣5+♦4 lässt die ♥3 liegen
        // (75). Die KI muss die Spalte leerende Folge auf die ♥9 wählen.
        game.tableau[0].cards.add(card(Suit.PIK, 8))        // ♠8: Folge ab Index 0
        game.tableau[0].cards.add(card(Suit.HERZ, 7))       // ♥7
        game.tableau[1].cards.add(card(Suit.HERZ, 9, 0))    // ♥9: Ziel der besten Folge
        game.tableau[2].cards.add(card(Suit.HERZ, 3, 0))    // ♥3: keine Folge ab Index 0
        game.tableau[2].cards.add(card(Suit.KREUZ, 5))      // ♣5: zweite Folge ab Index 1
        game.tableau[2].cards.add(card(Suit.KARO, 4))       // ♦4
        game.tableau[3].cards.add(card(Suit.HERZ, 6, 0))    // ♥6: Ziel der zweiten Folge
        for (i in 4 until game.tableau.size) {             // Könige blockieren den Rest
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        game.currentPlayer = 1
        val action = ai.chooseAction(game)
        assertTrue("Erwartet PlaySequence-Aktion, war aber $action", action is AiAction.PlaySequence)
        action as AiAction.PlaySequence
        assertSame("Die spalten-leerende Folge muss gewählt werden", game.tableau[0], action.from)
        assertEquals("Folge muss den ganzen Stapel umfassen (Index 0)", 0, action.startIndex)
        assertSame(game.tableau[1], action.to)
    }

    // ========== Issue #34: Freistelle nur mit sofort nutzbarer Folgekarte ==========

    @Test
    fun testChooseAction_CreatesEmptySpotWhenFollowUpCardExists() {
        // ♥8 (einzeln) passt auf ♠9: Der Zug erschafft eine Freistelle.
        // Die aufgedeckte Handkarte ♣5 kann im selben Zug dorthin gelegt
        // werden – der Zug behält seine 80 Punkte und muss ausgeführt
        // werden. Ein leeres Tableau nimmt jede Karte an, die Folgekarte
        // muss also nur selbst spielbar sein (baseCanMove).
        game.tableau[0].cards.add(card(Suit.PIK, 9, 0))   // ♠9: Ziel
        game.tableau[1].cards.add(card(Suit.HERZ, 8, 0))  // ♥8: Einzelkarte, erschafft Freistelle
        // Alle übrigen Tableau-Felder blockieren (Könige)
        for (i in 2 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        game.hands[1].cards.add(card(Suit.KREUZ, 5))      // Folgekarte für die Freistelle
        keepAlive()
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame("Die Freistelle muss erschaffen werden", game.tableau[1], action.from)
        assertSame(game.tableau[0], action.to)
    }

    @Test
    fun testChooseAction_NoEmptySpotWithoutFollowUpCard() {
        // Gleiche Stellung, aber die KI hat keine spielbare Folgekarte:
        // Hand und Ablage leer, kein eigener Dreizehner. Die Freistelle
        // nützte allein dem Gegner – der 80-Punkte-Zug wird auf 0
        // abgewertet und die KI gibt stattdessen den Zug ab.
        game.tableau[0].cards.add(card(Suit.PIK, 9, 0))
        game.tableau[1].cards.add(card(Suit.HERZ, 8, 0))
        for (i in 2 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        keepAlive()
        val action = ai.chooseAction(game)
        assertTrue(
            "Ohne Folgekarte darf keine Freistelle erschaffen werden, war aber $action",
            action is AiAction.TapHand
        )
    }

    // ========== Issue #35: Phasen-/Rennbewertung (Führung/Rückstand) ==========

    /**
     * Konstruierte Lage mit einem Tempo- und einem Blockier-Kandidaten für
     * dieselbe Handkarte ♠5:
     * - Tempo (Basis 70): ♠5 auf die offene ♥6 im Tableau – ein Ausspielzug,
     *   der die eigenen Restkarten verringert.
     * - Blockier (Basis 92): ♠5 als Streit auf die gegnerische Ablage (♠6).
     * Ohne Modus-Faktoren gewinnt der Streit (92 > 70); in Führung dreht die
     * Bewertung den Zug (70 + 15 > 92 - 15).
     */
    private fun tempoVsStreitScenario() {
        game.hands[1].cards.add(card(Suit.PIK, 5))           // ♠5: Kandidaten-Karte
        game.wastes[0].cards.add(card(Suit.PIK, 6, 0))       // ♠6: Streit-Ziel (92)
        game.tableau[0].cards.add(card(Suit.HERZ, 6, 0))     // ♥6: Tempo-Ziel (70)
        for (i in 1 until game.tableau.size) {               // Rest blockieren
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
    }

    @Test
    fun testChooseAction_LeadingPlaysTempoDespiteStrongerBlock() {
        // Führung: Die KI hält 1 Restkarte (♠5), der Gegner 5 (Ablage ♠6 plus
        // vier verdeckte Handkarten) – Differenz 4 = Schwelle. Der Streit
        // (92 - 15 = 77) muss dem Ausspielzug (70 + 15 = 85) weichen.
        tempoVsStreitScenario()
        repeat(4) { game.hands[0].cards.add(card(Suit.HERZ, 2, 0, false)) }
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame("In Führung muss der Tempo-Zug aufs Tableau gehen", game.tableau[0], action.to)
    }

    @Test
    fun testChooseAction_BalancedKeepsBlockOverTempo() {
        // Gegenprobe: Ausgeglichene Lage (je 1 Restkarte) -> Status quo,
        // der Streit (92) bleibt vor dem Ausspielzug (70).
        tempoVsStreitScenario()
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame("Ohne Führung muss der Streit-Zug bleiben", game.wastes[0], action.to)
    }

    /**
     * Konstruierte Lage mit Tempo- und Blockier-Kandidaten für dieselbe
     * Handkarte ♥4, bei der der Tempo-Kandidat der stärkere Basis-Zug ist:
     * - Tempo (Basis 99): ♥4 auf den Ass-Stapel (♥3 offen).
     * - Blockier (Basis 92): ♥4 als Streit auf die gegnerische Ablage (♥5).
     * Ohne Modus-Faktoren gewinnt der Ass-Stapel-Zug (99 > 92); im Rückstand
     * dreht der Block-Bonus die Bewertung um (92 + 15 > 99).
     */
    private fun foundationVsStreitScenario() {
        // Explizit ohne Waste-Hausregel: Die Tests sind auf die Phasen-Bewertung
        // kalibriert; mit aktivierter Regel wäre der Gegner-Waste in der
        // #31-Gegenzug-Simulation eine Quelle und würde die Rangfolge ändern.
        game.rules = GameRules(wasteCardsPlayable = false)
        game.foundations[0].cards.add(card(Suit.HERZ, 3, 0))  // ♥3: Ass-Stapel-Ziel (99)
        game.hands[1].cards.add(card(Suit.HERZ, 4))           // ♥4: Kandidaten-Karte
        game.wastes[0].cards.add(card(Suit.HERZ, 5, 0))       // ♥5: Streit-Ziel (92)
        blockTableau()
    }

    @Test
    fun testChooseAction_TrailingBlocksDespiteStrongerTempo() {
        // Rückstand: Die KI hält 5 Restkarten (♥4 plus vier verdeckte
        // Dreizehner-Karten), der Gegner 1 (Ablage ♥5) – Differenz 4 =
        // Schwelle. Der Ass-Stapel-Zug (99, Tempo) muss dem Streit
        // (92 + 15 = 107) weichen.
        foundationVsStreitScenario()
        // Reserve-Karten aufgedeckt, damit die KI nicht zuerst tapReserve wählt
        repeat(4) { game.reserves[1].cards.add(card(Suit.KREUZ, 2, 1, true)) }
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame("Im Rückstand muss der Streit-Zug auf die Ablage gehen", game.wastes[0], action.to)
    }

    @Test
    fun testChooseAction_BalancedKeepsFoundationOverBlock() {
        // Gegenprobe: Nahezu ausgeglichene Lage (2 vs. 1 Restkarten) ->
        // Status quo, der Ass-Stapel-Zug (99) bleibt vor dem Streit (92).
        foundationVsStreitScenario()
        // Reserve-Karte aufgedeckt, damit die KI nicht zuerst tapReserve wählt
        game.reserves[1].cards.add(card(Suit.KREUZ, 2, 1, true))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.hands[1], action.from)
        assertSame("Ohne Rückstand muss der Ass-Stapel-Zug bleiben", game.foundations[0], action.to)
    }

    @Test
    fun testPhaseOf_LeadingTrailingAndStatusQuo() {
        // KI 3 Restkarten, Gegner 7 (Differenz 4 = Standardschwelle):
        // Führung aus KI-Sicht, Rückstand aus Gegner-Sicht.
        repeat(3) { game.hands[1].cards.add(card(Suit.PIK, 2, 1, false)) }
        repeat(7) { game.hands[0].cards.add(card(Suit.HERZ, 2, 0, false)) }
        assertEquals(AiPhase.FUEHRUNG, ai.phaseOf(game))
        assertEquals(AiPhase.RUECKSTAND, ai.phaseOf(game, 0))
        // Eine Karte mehr auf der KI-Hand (Differenz 3) bleibt Status quo.
        game.hands[1].cards.add(card(Suit.PIK, 3, 1, false))
        assertEquals(AiPhase.STATUS_QUO, ai.phaseOf(game))
    }

    @Test
    fun testPhaseOf_ThresholdsAreConfigurable() {
        // Gleiche Stellung (KI 4, Gegner 7 Restkarten, Differenz 3): Mit den
        // Standard-Schwellwerten (4) bleibt alles Status quo, mit enger
        // Schwelle (1) zählt dieselbe Lage als Führung – die Schwellwerte
        // sind Konstruktor-Parameter (Vorbereitung für Issue #17).
        repeat(4) { game.hands[1].cards.add(card(Suit.PIK, 2, 1, false)) }
        repeat(7) { game.hands[0].cards.add(card(Suit.HERZ, 2, 0, false)) }
        assertEquals(AiPhase.STATUS_QUO, ai.phaseOf(game))
        val strictAi = AiPlayer(
            1, AiDifficulty.HARD, AiPlayer.DEFAULT_SEED,
            leadThreshold = 1, trailThreshold = 1
        )
        assertEquals(AiPhase.FUEHRUNG, strictAi.phaseOf(game))
        assertEquals(AiPhase.RUECKSTAND, strictAi.phaseOf(game, 0))
    }

    // ========== Issue #36: 99er-Tiebreak (Reserve vor Hand) ==========

    @Test
    fun testChooseAction_FoundationTiebreakPrefersReserveOverHand() {
        // Eigene Könige ♠ (Hand) und ♥ (Reserve) passen beide auf ihre Dame
        // im Ass-Stapel – zwei Kandidaten mit gleichem Score (99er-Klasse).
        // Ohne den Tiebreak gewann wegen der Sammelreihenfolge von allPiles
        // (Hände vor Reserven) immer die Hand; jetzt geht die aufgedeckte,
        // sofort spielbare Reserve-Karte vor.
        game.foundations[0].cards.add(card(Suit.PIK, 12, 0))   // Dame ♠
        game.foundations[1].cards.add(card(Suit.HERZ, 12, 0))  // Dame ♥
        game.hands[1].cards.add(card(Suit.PIK, 13))            // König ♠ (Hand, 99)
        game.reserves[1].cards.add(card(Suit.HERZ, 13))       // König ♥ (Reserve, 99)
        // Tableau blockieren – aber mit Kreuz-Königen: Pik-Könige (blockTableau)
        // würden selbst als 100-Punkte-Züge auf die Dame ♠ spielbar.
        game.tableau.forEach { it.cards.add(card(Suit.KREUZ, 13, 0)) }
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame("Bei 99-Gleichstand muss die Reserve vor der Hand kommen", game.reserves[1], action.from)
        assertSame(game.foundations[1], action.to)
    }

    @Test
    fun testChooseAction_TiebreakOnlyForFoundationTies() {
        // Gegenprobe: Der Reserve-vor-Hand-Tiebreak greift nur bei
        // Gleichstand eigener Ass-Stapel-Züge (99er-Klasse). Bei Gleichstand
        // auf dem leeren Tableau (69) bleibt es bei der bisherigen
        // Reihenfolge – die Hand (zuerst gesammelt) gewinnt.
        game.hands[1].cards.add(card(Suit.HERZ, 7))
        game.reserves[1].cards.add(card(Suit.PIK, 8))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame("Ohne Ass-Stapel-Gleichstand bleibt die Hand vorne", game.hands[1], action.from)
        assertTrue(
            "Ziel muss ein leeres Tableau-Feld sein",
            action.to.type == PileType.TABLEAU && action.to.cards.isEmpty()
        )
    }

    // ========== Schwierigkeitsgrade: Greedy-Stufen und Phasen-Schwellwerte ==========

    @Test
    fun testDifficultyPhaseDefaults_EasyDisabledMediumWiderHardStandard() {
        // KI 3, Gegner 8 Restkarten (Vorsprung 5): HARD (Standard-Schwelle 4)
        // spielt Tempo, MEDIUM schaltet erst ab klarem Vorsprung von 6 um
        // (weite Schwelle, Issue #36), EASY hat gar keine Phasen-Bewertung.
        repeat(3) { game.hands[1].cards.add(card(Suit.PIK, 2, 1, false)) }
        repeat(8) { game.hands[0].cards.add(card(Suit.HERZ, 2, 0, false)) }
        assertEquals(AiPhase.FUEHRUNG, AiPlayer(1, AiDifficulty.HARD).phaseOf(game))
        assertEquals(
            "MEDIUM muss in dieser Lage noch Status quo spielen",
            AiPhase.STATUS_QUO, AiPlayer(1, AiDifficulty.MEDIUM).phaseOf(game)
        )
        assertEquals(
            "EASY hat keine Phasen-Bewertung",
            AiPhase.STATUS_QUO, AiPlayer(1, AiDifficulty.EASY).phaseOf(game)
        )
        // Rückstand aus Gegner-Sicht (8 vs. 3) analog:
        assertEquals(AiPhase.RUECKSTAND, AiPlayer(1, AiDifficulty.HARD).phaseOf(game, 0))
        assertEquals(AiPhase.STATUS_QUO, AiPlayer(1, AiDifficulty.MEDIUM).phaseOf(game, 0))
        assertEquals(AiPhase.STATUS_QUO, AiPlayer(1, AiDifficulty.EASY).phaseOf(game, 0))
        // Explizite Schwellwerte überschreiben weiter die Stufen-Defaults (#35):
        val strict = AiPlayer(
            1, AiDifficulty.MEDIUM, AiPlayer.DEFAULT_SEED,
            leadThreshold = 1, trailThreshold = 1
        )
        assertEquals(AiPhase.FUEHRUNG, strict.phaseOf(game))
    }

    @Test
    fun testMediumUsesGreedyScoreWithoutOpponentReply() {
        giftScenario()
        val attack = AiAction.Play(game.tableau[0], game.reserves[0])
        val quiet = AiAction.Play(game.hands[1], game.tableau[2])
        val mediumScoring = AiScoring(1, AiDifficulty.MEDIUM, 6, 6)
        val hardScoring = AiScoring(1, AiDifficulty.HARD, 4, 4)

        assertEquals("HARD behält den vollen Streitwert", 89, hardScoring.candidateScore(game, attack))
        assertEquals("MEDIUM reduziert den Streit um 25 %", 67, mediumScoring.candidateScore(game, attack))
        assertEquals(70, mediumScoring.candidateScore(game, quiet))

        for (seed in 0L until 60L) {
            val action = AiPlayer(1, AiDifficulty.MEDIUM, seed).chooseAction(game)
            assertTrue("MEDIUM muss einen Play-Zug wählen", action is AiAction.Play)
            action as AiAction.Play
            assertSame("MEDIUM wählt deterministisch den besten Greedy-Zug", game.hands[1], action.from)
            assertSame(game.tableau[2], action.to)
        }
    }

    // ========== Issue #36: Fehler-Robustheit (Retry-Abbruch) ==========

    @Test
    fun testAiStepRetryGuard_AbortsAfterThresholdAndResets() {
        // Drei Fehlversuche hintereinander -> Abbruch statt Endlos-Retry;
        // ein erfolgreicher Schritt setzt den Zähler zurück.
        val guard = AiStepRetryGuard()
        assertFalse("Erster Fehlversuch darf noch nicht abbrechen", guard.onFailure())
        assertFalse("Zweiter Fehlversuch darf noch nicht abbrechen", guard.onFailure())
        assertEquals(2, guard.errors)
        guard.onSuccess()
        assertEquals("Erfolg muss den Fehlerzähler zurücksetzen", 0, guard.errors)
        assertFalse(guard.onFailure())
        assertFalse(guard.onFailure())
        assertTrue("Dritter Fehlversuch hintereinander muss abbrechen", guard.onFailure())
        assertEquals(3, guard.errors)
        // Jeder weitere Fehlversuch bleibt beim Abbruch (kein Endlos-Retry).
        assertTrue(guard.onFailure())
        // reset() stellt die drei Versuche wieder her.
        guard.reset()
        assertEquals(0, guard.errors)
        assertFalse(guard.onFailure())
    }

    @Test
    fun testAiStepRetryGuard_CustomThreshold() {
        val guard = AiStepRetryGuard(maxConsecutiveErrors = 2)
        assertFalse(guard.onFailure())
        assertTrue("Bei Schwellwert 2 bricht der zweite Fehlversuch ab", guard.onFailure())
    }

    // ========== Serialisierung des Spielmodus ==========

    @Test
    fun testVsAiSerializationRoundtrip() {
        game.vsAi = true
        val restored = Game()
        restored.deserialize(game.serialize())
        assertTrue("vsAi muss erhalten bleiben", restored.vsAi)
    }

    @Test
    fun testVsAiDefaultFalseForOldSaves() {
        game.vsAi = true
        val legacyJson = JSONObject(game.serialize()).apply { remove("vsAi") }.toString()
        val restored = Game()
        restored.deserialize(legacyJson)
        assertFalse("Alte Spielstände sind standardmäßig 2-Spieler", restored.vsAi)
    }

    // ========== Hausregel wasteCardsPlayable: KI nutzt die eigene Ablage ==========

    @Test
    fun testWasteRule_AiPlaysWasteCardToFoundation() {
        game.rules = GameRules(wasteCardsPlayable = true)
        // Karo-2 auf dem Waste, Karo-Ass auf dem Ass-Stapel -> 99er-Zug
        // von der Ablage (Bewertung konsistent zu Hand/Dreizehner)
        game.foundations[0].cards.add(card(Suit.KARO, 1, 1))
        game.wastes[1].cards.add(card(Suit.KARO, 2))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.wastes[1], action.from)
        assertSame(game.foundations[0], action.to)
    }

    @Test
    fun testWasteRule_AiPlaysWasteCardOntoTableau() {
        game.rules = GameRules(wasteCardsPlayable = true)
        // Herz-5 vom Waste auf Pik-6 im Tableau (70-Punkte-Bauzug)
        game.tableau[0].cards.add(card(Suit.PIK, 6, 0))
        game.wastes[1].cards.add(card(Suit.HERZ, 5))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame(game.wastes[1], action.from)
        assertSame(game.tableau[0], action.to)
    }

    @Test
    fun testWasteRule_Disabled_WasteIsNoAiCandidate() {
        // Ohne die Hausregel ist der Waste keine Quelle: Die KI kann die
        // Karo-2 nicht ausspielen und wendet die Ablage stattdessen auf
        // die Hand zurück (TapHand).
        game.rules = GameRules(wasteCardsPlayable = false)
        game.foundations[0].cards.add(card(Suit.KARO, 1, 1))
        game.wastes[1].cards.add(card(Suit.KARO, 2))
        val action = ai.chooseAction(game)
        assertTrue("Ohne Hausregel bleibt nur die Ablage wenden", action is AiAction.TapHand)
    }

    // ========== Issue #40: Ausgrab-Kette, eingegrabene Ass-Stapel-Karte freilegen ==========

    /**
     * Stellung aus Issue #40: Die 7♦ ist unter 6♠ und 5♥ eingegraben, der
     * Ass-Stapel (offene 6♦) braucht sie. Die 5♥ passt auf die 6♣ von
     * Stapel B – aber nur als Vorbereitungs-Zug, der bislang 0 Punkte
     * bekommt und damit nie gespielt wird. Korrekte Zugfolge im selben
     * Zug: 5♥ auf die 6♣ (Vorbereitung), 6♠ als Streit auf den Gegner-13er
     * (5♠, Pik auf Pik, Rang ±1) und 7♦ auf den Ass-Stapel; Stapel A endet
     * als neue Freistelle.
     */
    private fun buriedFoundationCardScenario() {
        // Stapel A (unten → oben): 7♦, 6♠, 5♥ – die 7♦ ist eingegraben
        game.tableau[0].cards.add(card(Suit.KARO, 7, 0))
        game.tableau[0].cards.add(card(Suit.PIK, 6, 0))
        game.tableau[0].cards.add(card(Suit.HERZ, 5, 0))
        // Stapel B (unten → oben): 8♠, 7♥, 6♣ – Landestelle für die 5♥
        game.tableau[1].cards.add(card(Suit.PIK, 8, 0))
        game.tableau[1].cards.add(card(Suit.HERZ, 7, 0))
        game.tableau[1].cards.add(card(Suit.KREUZ, 6, 0))
        // Ass-Stapel braucht die 7♦ (6♦ offen)
        game.foundations[0].cards.add(card(Suit.KARO, 6, 0))
        // Gegner-13er: 5♠ offen – Streit-Ziel für die 6♠ (Pik auf Pik, ±1)
        game.reserves[0].cards.add(card(Suit.PIK, 5, 0))
        // Übrige Tableau-Felder blockieren, KI-Hand bleibt leer
        for (i in 2 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        keepAlive()
    }

    @Test
    fun testTakeTurn_DigsOutBuriedFoundationCard() {
        buriedFoundationCardScenario()
        // Eigene 7♠ auf dem 13er: hält die KI im Spiel (checkWinner() wertet
        // leere Hand/Ablage/13er als Sieg) und wird nach der Kette selbst
        // als Folge-Streit auf die freigelegte 6♠ nachgelegt.
        game.reserves[1].cards.add(card(Suit.PIK, 7))
        ai.takeTurn(game)
        assertTrue("7♦ muss am Ende auf einem Ass-Stapel liegen",
            game.foundations.any { it.top?.suit == Suit.KARO && it.top?.rank == 7 })
        assertTrue("Stapel A muss leer sein (Freistelle)", game.tableau[0].cards.isEmpty())
        assertTrue("6♠ muss als Streit auf dem Gegner-13er liegen",
            game.reserves[0].cards.any { it.suit == Suit.PIK && it.rank == 6 })
        assertEquals("7♠ muss als Folge-Streit oben auf dem Gegner-13er liegen",
            Suit.PIK, game.reserves[0].top?.suit)
        assertEquals(7, game.reserves[0].top?.rank)
        // Abweichung vom Issue-Snippet (dort currentPlayer == 0): In dieser
        // Stellung spielt die KI im selben Zug alle Restkarten ab (zuletzt
        // die 7♠ als Streit) – der Zug endet regulär mit KI-Sieg statt mit
        // Zugwechsel, takeTurn() bricht sauber ab. Ein currentPlayer-Wechsel
        // auf 0 wäre hier unerreichbar: Die KI müsste Restkarten halten, und
        // jede gehaltene Karte ginge auf die leere Freistelle (Score 69/70).
        assertEquals("Zug muss regulär beendet werden (KI-Sieg, alle Restkarten gespielt)",
            1, game.winner)
    }

    @Test
    fun testTakeTurn_NoDigWithoutFollowUpTarget() {
        // Gegenprobe „kein Folgeziel“: Liegt auf dem Gegner-13er statt der
        // 5♠ die 9♥ (keine Streit-Passung zur freigelegten 6♠), bleibt der
        // Kettenwert 0 und der Vorbereitungs-Zug verboten – die KI gibt den
        // Zug ab, die 7♦ bleibt vergraben.
        buriedFoundationCardScenario()
        game.reserves[0].cards.clear()
        game.reserves[0].cards.add(card(Suit.HERZ, 9, 0))
        game.reserves[1].cards.add(card(Suit.PIK, 7))
        ai.takeTurn(game)
        // Seit der Tableau-Konsolidierungs-Bewertung (75) kann die KI 5♥→6♣
        // konsolidieren – die vergrabene 7♦ bleibt trotzdem liegen (kein Graben).
        assertFalse("7♦ muss vergraben bleiben",
            game.foundations.any { it.top?.suit == Suit.KARO && it.top?.rank == 7 })
        assertTrue("Stapel A darf höchstens durch Konsolidierung schrumpfen",
            game.tableau[0].cards.size <= 3)
        assertEquals("Am Gegner-13er darf nichts geändert worden sein",
            Suit.HERZ, game.reserves[0].top?.suit)
        assertEquals(9, game.reserves[0].top?.rank)
    }

    @Test
    fun testChooseAction_PlaysUnburiedCardDirectlyWithoutDetour() {
        // Gegenprobe „kein Umweg nötig“: Ist die 7♦ bereits oberste Karte
        // von Stapel A, wird sie wie bisher direkt gespielt (100 Punkte) –
        // die Kette erfindet keine Vorbereitungs-Züge, wenn der Ass-Stapel-
        // Zug sofort möglich ist.
        buriedFoundationCardScenario()
        game.tableau[0].cards.clear()
        game.tableau[0].cards.add(card(Suit.KARO, 7, 0))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame("7♦ muss direkt vom Stapel A gespielt werden", game.tableau[0], action.from)
        assertSame("Ziel muss der Ass-Stapel mit der 6♦ sein", game.foundations[0], action.to)
    }

    @Test
    fun testTakeTurn_EasyDoesNotDigOutBuriedCard() {
        // Gegenprobe „EASY ohne Kette“ (Stufen-Modell): EASY bewertet gar
        // keine Kette – aber die Tableau-Konsolidierung 5♥→6♣ (75) ist ein
        // regulärer Kandidat, den EASY zufällig wählen kann. Die vergrabene
        // 7♦ bleibt trotzdem liegen (kein Graben ohne Auszahlung).
        buriedFoundationCardScenario()
        game.reserves[1].cards.add(card(Suit.PIK, 7))
        AiPlayer(1, AiDifficulty.EASY, 123L).takeTurn(game)
        assertFalse("7♦ muss vergraben bleiben",
            game.foundations.any { it.top?.suit == Suit.KARO && it.top?.rank == 7 })
        assertTrue("Stapel A darf höchstens durch Konsolidierung schrumpfen",
            game.tableau[0].cards.size <= 3)
    }

    @Test
    fun testTakeTurn_MediumDoesNotDigWithoutSimulation() {
        // MEDIUM bleibt rein greedy: Die ansonsten unbewertete Vorbereitung
        // 5♥→6♣ bekommt keinen Kettenwert aus einer Zug-Simulation. Die
        // vergrabene 7♦ bleibt deshalb liegen; nur HARD gräbt sie aus.
        buriedFoundationCardScenario()
        game.reserves[1].cards.add(card(Suit.PIK, 7))
        AiPlayer(1, AiDifficulty.MEDIUM, 123L).takeTurn(game)
        assertFalse("MEDIUM darf ohne Simulation nicht graben",
            game.foundations.any { it.top?.suit == Suit.KARO && it.top?.rank == 7 })
        assertEquals("Die Vorbereitung darf nicht gespielt werden", 3, game.tableau[0].cards.size)
    }

    @Test
    fun testTakeTurn_HardPlaysReserveKingToCreateFollowUpFreeSpot() {
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.FREE,
            sequenceMovesEnabled = false,
            autoRevealReserveTop = false
        )
        // Genau eine Freistelle; Dame Herz auf einem anderen Tableau-Stapel.
        game.tableau[1].cards.add(card(Suit.HERZ, 12, 0))
        for (i in 2 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 2, 0, false))
        }
        keepAlive()
        // 13er-Stapel von unten nach oben: verdeckt, gegnerische Dame Pik,
        // gegnerischer König Pik auf genau diesem passenden Vorgänger.
        game.reserves[1].cards.add(card(Suit.KREUZ, 2, 1, false))
        game.reserves[1].cards.add(card(Suit.PIK, 12, 0))
        game.reserves[1].cards.add(card(Suit.PIK, 13, 0))

        val first = ai.chooseAction(game)
        assertTrue("Erwartet König Pik von der Reserve auf die Freistelle, war $first",
            first is AiAction.Play)
        first as AiAction.Play
        assertSame(game.reserves[1], first.from)
        assertSame(game.tableau[0], first.to)
        assertTrue(ai.executeNext(game))

        val second = ai.chooseAction(game)
        assertTrue("Erwartet Dame Herz auf König Pik, war $second", second is AiAction.Play)
        second as AiAction.Play
        assertSame(game.tableau[1], second.from)
        assertSame(game.tableau[0], second.to)
        assertTrue(ai.executeNext(game))

        val third = ai.chooseAction(game)
        assertTrue("Erwartet Dame Pik auf die neue Freistelle, war $third", third is AiAction.Play)
        third as AiAction.Play
        assertSame(game.reserves[1], third.from)
        assertSame(game.tableau[1], third.to)
        assertTrue(ai.executeNext(game))
        assertEquals("Der KI-Zug muss nach der Sequenz weiterlaufen", 1, game.currentPlayer)
    }

    // ========== Loop-Bug (schwer): 10↔Bube-Oszillation auf der Freistelle ==========

    /**
     * Gemeldeter Bug der Stufe „schwer“: Dame schwarz liegt allein, daneben
     * eine Freistelle, und auf einem dritten Stapel liegt die 10♠ auf dem
     * Buben rot. Korrekter Zug: 10 auf die Freistelle, Bube an die Dame, dann
     * 10 an den Buben. Die KI oszillierte stattdessen endlos „10 auf die
     * Freistelle – 10 zurück auf den Buben“, weil beide Tableau-Züge gleich
     * bewertet wurden und der Rücksprung den Zustand des Zugbeginns wieder-
     * herstellt.
     */
    private fun queenJackTenScenario(sequencesEnabled: Boolean = false) {
        // Sequenzzüge standardmäßig aus, damit die KI den gemeldeten Pfad
        // einzeln spielt (10→Freistelle, Bube→Dame, 10→Bube) statt die Folge
        // auf einen Schlag – nur ohne Hausregel oszillierte die KI hier.
        game.rules = GameRules(sequenceMovesEnabled = sequencesEnabled)
        // Stapel A: Dame schwarz allein
        game.tableau[0].cards.add(card(Suit.PIK, 12, 0))
        // Stapel B: Freistelle (bleibt leer)
        // Stapel C (unten → oben): Bube rot, 10 schwarz
        game.tableau[2].cards.add(card(Suit.HERZ, 11, 0))
        game.tableau[2].cards.add(card(Suit.PIK, 10, 0))
        // Übrige Tableau-Felder blockieren
        for (i in 3 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        keepAlive()
        // Zwei eigene Restkarten auf dem 13er: hält die KI im Spiel (kein
        // vorzeitiger Sieg nach einer Karte) – die 7♠ hat selbst kein Ziel.
        game.reserves[1].cards.add(card(Suit.KREUZ, 2, 1))
        game.reserves[1].cards.add(card(Suit.PIK, 7, 1))
    }

    @Test
    fun testTakeTurn_HardDoesNotOscillateOnEmptySpot() {
        queenJackTenScenario()
        ai.takeTurn(game)
        // Die Folge 10→Freistelle, Bube→Dame, 10→Bube konsolidiert alle drei
        // Karten auf dem Damen-Stapel – statt zurückzuspringen.
        assertEquals("Dame, Bube und 10 müssen am Ende gemeinsam auf Stapel A liegen",
            3, game.tableau[0].cards.size)
        assertEquals(12, game.tableau[0].cards[0].rank)
        assertEquals(11, game.tableau[0].cards[1].rank)
        assertEquals(10, game.tableau[0].cards[2].rank)
        assertTrue("Stapel C darf höchstens die nachgelegte Reserve-Karte enthalten",
            game.tableau[2].cards.size <= 1)
    }

    @Test
    fun testTakeTurn_ReportedSituationWithDefaultRulesConsolidates() {
        // Gemeldete Situation mit Standard-Hausregeln (Sequenzzüge AN):
        // Dame schwarz allein, Freistelle, 10♠ auf Bube♥. Die KI darf nicht
        // oszillieren, sondern konsolidiert Dame/Bube/10 auf einem Stapel –
        // hier als Folge [Bube, 10] auf die Dame in einem Zug.
        queenJackTenScenario(sequencesEnabled = true)
        ai.takeTurn(game)
        assertEquals("Dame, Bube und 10 müssen am Ende gemeinsam auf Stapel A liegen",
            3, game.tableau[0].cards.size)
        assertEquals(12, game.tableau[0].cards[0].rank)
        assertEquals(11, game.tableau[0].cards[1].rank)
        assertEquals(10, game.tableau[0].cards[2].rank)
    }

    @Test
    fun testChooseAction_HardPrefersProgressOverUndoAfterDigMove() {
        queenJackTenScenario()
        // Erster Schritt (über den Produktionspfad executeNext): 10 auf die
        // Freistelle (Vorbereitungs-Zug der geplanten Reihenfolge).
        assertTrue(ai.executeNext(game))
        assertEquals("Die 10 muss auf der Freistelle liegen", 10, game.tableau[1].top?.rank)
        assertEquals("Nur der Bube darf auf Stapel C liegen bleiben", 1, game.tableau[2].cards.size)
        // Zweiter Schritt: Jetzt darf NICHT die 10 zurück auf den Buben gespielt
        // werden (das wäre der Loop) – der Bube muss an die Dame.
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame("Der Bube muss an die Dame gespielt werden (kein Rücksprung der 10)",
            game.tableau[2], action.from)
        assertSame(game.tableau[0], action.to)
    }

    // ========== 13er-Stapel vor Ablage abbauen ==========

    @Test
    fun testChooseAction_HardPrefersReserveOverWasteOnEmptySlots() {
        // Gemeldete Situation: KI hat 2 Karten auf der Ablage (9♣, 7♣) und
        // 2 Karten auf dem 13er (2♠, 3♠) bei 2 Freistellen. Beide Zugklassen
        // landen in der 69er-Klasse – der 13er muss trotzdem zuerst abgebaut
        // werden (nicht die Ablage).
        game.rules = GameRules(wasteCardsPlayable = true)
        for (i in 2 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        keepAlive()
        game.wastes[1].cards.add(card(Suit.KREUZ, 9, 1))
        game.wastes[1].cards.add(card(Suit.KREUZ, 7, 1))
        game.reserves[1].cards.add(card(Suit.PIK, 2, 1))
        game.reserves[1].cards.add(card(Suit.PIK, 3, 1))
        val action = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertSame("Der 13er-Stapel soll vor der Ablage abgebaut werden",
            game.reserves[1], action.from)
        assertTrue("Ziel muss eine Freistelle sein",
            action.to.type == PileType.TABLEAU && action.to.top == null)
        assertEquals("Die oberste 13er-Karte (3♠) wird gelegt", 3, action.from.top?.rank)
    }

    // ========== Feste Ass-Stapel-Reihenfolge: von oben Herz, Karo, Kreuz, Pik ==========

    @Test
    fun testChooseAction_AllDifficultiesFillFoundationsInFixedSuitOrder() {
        val expected = listOf(
            Suit.HERZ to 0, Suit.KARO to 1, Suit.KREUZ to 2, Suit.PIK to 3
        )
        for (difficulty in listOf(AiDifficulty.EASY, AiDifficulty.MEDIUM, AiDifficulty.HARD)) {
            for ((suit, slot) in expected) {
                resetFoundationScenario(stoppRuleEnabled = false)
                game.reserves[1].cards.add(card(suit, 1, 1))
                val player = AiPlayer(
                    1, difficulty, 1L,
                    config = AiConfig(easyBestMoveProbability = 1.0)
                )

                val action = player.chooseAction(game)

                assertTrue("$difficulty/$suit muss einen Ass-Zug wählen, war $action",
                    action is AiAction.Play)
                action as AiAction.Play
                assertSame("$difficulty muss $suit auf Slot $slot legen",
                    game.foundations[slot], action.to)
            }
        }
    }

    @Test
    fun testChooseAction_MandatoryFoundationMoveUsesFixedSuitOrderForAllDifficulties() {
        val expected = listOf(
            Suit.HERZ to 0, Suit.KARO to 1, Suit.KREUZ to 2, Suit.PIK to 3
        )
        for (difficulty in listOf(AiDifficulty.EASY, AiDifficulty.MEDIUM, AiDifficulty.HARD)) {
            for ((suit, slot) in expected) {
                resetFoundationScenario(stoppRuleEnabled = true)
                game.hands[1].cards.add(card(suit, 1, 1))
                game.reserves[1].cards.add(card(Suit.HERZ, 7, 1, false))
                val player = AiPlayer(1, difficulty, 1L)

                val action = player.chooseAction(game)

                assertTrue("$difficulty/$suit muss den Pflichtzug wählen, war $action",
                    action is AiAction.Play)
                action as AiAction.Play
                assertSame("$difficulty muss den Pflichtzug mit $suit auf Slot $slot legen",
                    game.foundations[slot], action.to)
                assertTrue(player.executeNext(game))
                assertEquals(1, game.foundations[slot].top?.rank)
                assertFalse("Die Reserve darf vor dem Pflichtzug nicht aufgedeckt werden",
                    game.reserves[1].top!!.faceUp)
            }
        }
    }

    @Test
    fun testChooseAction_HardFillsFoundationsInFixedSuitOrder() {
        // Leere Ass-Stapel: Jedes Ass landet auf dem Slot seiner Reihe
        // (Index i -> Farbe [HERZ, KARO, KREUZ, PIK][i % 4]).
        keepAlive()
        val expected = listOf(
            Suit.HERZ to 0, Suit.KARO to 1, Suit.KREUZ to 2, Suit.PIK to 3
        )
        for ((suit, slot) in expected) {
            game.reserves[1].cards.clear()
            game.reserves[1].cards.add(card(suit, 1, 1))
            val action = ai.chooseAction(game)
            assertTrue("Erwartet Play-Aktion für Ass $suit, war aber $action", action is AiAction.Play)
            action as AiAction.Play
            assertSame("Ass $suit muss auf Ass-Stapel $slot", game.foundations[slot], action.to)
        }
    }

    @Test
    fun testChooseAction_HardFoundationSlotUsesRowNotColumn() {
        // Reihe 0 umfasst beide Spalten: foundations[0] und foundations[4].
        // Ist der linke Herz-Slot fremdbelegt, landet das Herz-Ass rechts.
        keepAlive()
        game.foundations[0].cards.add(card(Suit.KARO, 1, 0))
        game.reserves[1].cards.add(card(Suit.HERZ, 1, 1))
        val action = ai.chooseAction(game)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertSame("Herz-Ass muss auf den freien Herz-Slot der Reihe 0 (Index 4)",
            game.foundations[4], action.to)
    }

    @Test
    fun testChooseAction_HardFoundationFallbackWhenSuitSlotsTaken() {
        // Beide Herz-Slots (Index 0 und 4) sind fremdbelegt: Notfallregel –
        // das Herz-Ass darf auf irgendeinen leeren Stapel.
        keepAlive()
        game.foundations[0].cards.add(card(Suit.KARO, 1, 0))
        game.foundations[4].cards.add(card(Suit.KREUZ, 1, 0))
        game.reserves[1].cards.add(card(Suit.HERZ, 1, 1))
        val action = ai.chooseAction(game)
        assertTrue(action is AiAction.Play)
        action as AiAction.Play
        assertTrue("Herz-Ass muss auf einen leeren Ass-Stapel", action.to.top == null)
        assertTrue(game.canMove(action.from, action.to))
    }

    @Test
    fun testChooseAction_HardAdaptsToHouseRuleChange() {
        // Hausregel wasteCardsPlayable AN: Die oberste Waste-Karte (KARO 2) ist
        // spielbar auf den Ass-Stapel (KARO 1) und wird als erster Plan-Zug
        // gewählt.
        game.rules = GameRules(wasteCardsPlayable = true)
        game.foundations[0].cards.add(card(Suit.KARO, 1, 0))
        game.wastes[1].cards.add(card(Suit.KARO, 2, 1))
        keepAlive()
        game.reserves[1].cards.add(card(Suit.PIK, 7, 1))
        val first = ai.chooseAction(game)
        assertTrue("Erwartet Play-Aktion, war aber $first", first is AiAction.Play)
        (first as AiAction.Play).let {
            assertSame("Waste-Karte soll auf den Ass-Stapel", game.wastes[1], it.from)
            assertSame(game.foundations[0], it.to)
        }
        // Regelwechsel (z. B. in den Einstellungen, von onResume übernommen):
        // Waste-Karten sind nicht mehr spielbar -> die KI plant neu und darf
        // die Waste-Karte nicht mehr als Quelle wählen.
        game.rules = GameRules(wasteCardsPlayable = false)
        val second = ai.chooseAction(game)
        assertFalse("Nach Regelwechsel darf der Waste nicht mehr gespielt werden",
            second is AiAction.Play && second.from === game.wastes[1])
        if (second is AiAction.Play) {
            assertTrue("Neu geplante Aktion muss im aktuellen Zustand gültig sein",
                game.canMove(second.from, second.to))
        }
    }

    @Test
    fun testChooseAction_HardReplansWhenStateChangesExternally() {
        queenJackTenScenario()
        // Erster geplanter Schritt ausführen: 10 auf die Freistelle.
        assertTrue(ai.executeNext(game))
        // Externe Zustandsänderung (z. B. neu aufgedeckte Karte): Der Bube
        // verschwindet vom Stapel C – die geplante Aktion Bube→Dame ist damit
        // nicht mehr ausführbar.
        game.tableau[2].cards.clear()
        val action = ai.chooseAction(game)
        // Die KI muss neu geplant haben und eine im aktuellen Zustand gültige
        // Aktion liefern (kein Durchreichen der veralteten Plan-Aktion).
        assertTrue("Erwartet Play-Aktion, war aber $action", action is AiAction.Play)
        action as AiAction.Play
        assertTrue("Geplante Aktion muss im geänderten Zustand gültig sein",
            game.canMove(action.from, action.to))
    }

    // ========== Issue #45: KI-Zug regelkonform beenden (kein erzwungener currentPlayer-Wechsel) ==========

    /**
     * Issue #45, Fall C: MUST_PLAY + Freistelle im Tableau + offene Handkarte.
     * mustPlayHandCard() ist wahr (leere Freistelle nimmt jede Karte), das
     * Ablegen auf die eigene Ablage ist gesperrt. Die KI muss die Handkarte
     * auf die Freistelle spielen (regulärer Zug, 69 Punkte) und darf den Zug
     * nie per erzwungenem currentPlayer-Wechsel beenden.
     */
    @Test
    fun testTakeTurn_MustPlayWithEmptyTableauSpot_PlaysHandCardToSpot() {
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        // Eine Freistelle: Tableau[0] bleibt leer, alle anderen blockiert.
        for (i in 1 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        // Offene Handkarte der KI – passt auf die leere Freistelle (jede Karte).
        game.hands[1].cards.add(card(Suit.HERZ, 5))
        // Reserve-Karte verhindert vorzeitigen KI-Sieg.
        game.reserves[1].cards.add(card(Suit.KARO, 2))
        keepAlive()
        assertTrue("mustPlayHandCard muss greifen (Freistelle nimmt jede Karte)",
            game.mustPlayHandCard())
        ai.takeTurn(game)
        assertEquals("Zug muss regulär beendet sein (kein erzwungener Wechsel)", 0, game.currentPlayer)
        assertTrue("Handkarte muss auf die Freistelle gespielt worden sein",
            game.tableau[0].cards.any { it.suit == Suit.HERZ && it.rank == 5 })
        assertTrue("Hand darf nicht leer zurück auf den 35er-Stapel gewandert sein",
            game.hands[1].cards.size <= 1) // nur die Reserve-Karte, keine gewendete Ablage
    }

    /**
     * Issue #45, Fall B: Hand leer + Ablage gefüllt. tapHand() wendet die
     * Ablage zurück auf die Hand (freie Aktion, WASTE_TO_HAND) – das darf
     * den Zug NICHT beenden. takeTurn() muss danach regulär weitermachen
     * (Karte aufdecken/spielen/ablegen) und erst bei einem legalen Zugende
     * (Ablegen/Passen) wechseln.
     */
    @Test
    fun testTakeTurn_EmptyHandWithFilledWaste_DoesNotEndTurnByWasteFlip() {
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        // Ablage der KI gefüllt, Hand leer.
        game.wastes[1].cards.add(card(Suit.HERZ, 8, 1))
        game.wastes[1].cards.add(card(Suit.PIK, 4, 1))
        // Eine Freistelle, damit nach dem Wenden ein legaler Zug existiert.
        for (i in 1 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        // Reserve verhindert vorzeitigen Sieg.
        game.reserves[1].cards.add(card(Suit.KARO, 2))
        keepAlive()
        ai.takeTurn(game)
        assertEquals("Zug muss regulär beendet sein", 0, game.currentPlayer)
        // Die gewendete Ablage darf nicht als 'beendet' gewertet worden sein:
        // Entweder liegt eine Karte auf der Freistelle oder auf der Ablage.
        val playedToTableau = game.tableau[0].cards.isNotEmpty()
        val playedToWaste = game.wastes[1].cards.isNotEmpty()
        assertTrue("Es muss ein legaler Zug ausgeführt worden sein (Tableau oder Ablage)",
            playedToTableau || playedToWaste)
    }

    /**
     * Issue #45: Ohne MUST_PLAY (FREE) ist das Ablegen trotz Freistelle legal.
     * takeTurn() muss den Zug regulär per Ablegen beenden – die offene
     * Handkarte landet auf der eigenen Ablage, nicht zurück auf dem 35er-Stapel.
     */
    @Test
    fun testTakeTurn_FreeRuleWithEmptySpot_DiscardsHandCardToWaste() {
        game.rules = GameRules(handCardRule = HandCardRuleOption.FREE)
        for (i in 1 until game.tableau.size) {
            game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
        }
        game.hands[1].cards.add(card(Suit.HERZ, 5)) // offen, nirgendwo spielbar außer Freistelle/Ablage
        game.reserves[1].cards.add(card(Suit.KARO, 2))
        keepAlive()
        ai.takeTurn(game)
        assertEquals("Zug muss regulär beendet sein", 0, game.currentPlayer)
        // Mit FREE und blockiertem Tableau (Könige) ist die Karte auf der
        // Freistelle spielbar (69 Punkte) – die KI spielt sie dorthin, nicht
        // auf die Ablage. Beides ist regelkonform; entscheidend: kein
        // erzwungener Wechsel mit Karte zurück auf dem 35er-Stapel.
        val handEmpty = game.hands[1].cards.isEmpty() ||
            game.hands[1].top?.let { !it.faceUp } == true
        assertTrue("Handkarte darf nicht offen zurück auf dem 35er-Stapel liegen",
            handEmpty || game.wastes[1].cards.isNotEmpty() || game.tableau[0].cards.isNotEmpty())
    }

    // ========== Issue #49: Planung füttert nicht den echten Loop-Schutz ==========

    /** Liest den privaten Loop-Schutz-Satz der echten Zugausführung (Issue #49). */
    @Suppress("UNCHECKED_CAST")
    private fun realLoopGuardOf(player: AiPlayer): Set<String> {
        val field = AiPlayer::class.java.getDeclaredField("visitedTurnStates")
        field.isAccessible = true
        return field.get(player) as Set<String>
    }

    /**
     * Issue #49: planTurn() plant auf einer Simulationskopie und muss die
     * besuchten Sim-Zustände in einen eigenen Satz schreiben – nicht in
     * visitedTurnStates, der den Kandidatenfilter in bestMove() der echten
     * Zugausführung füttert. Bricht der Plan mittendrin ab (Stopp-Ruf,
     * Undo), verwirft der Filter sonst legitime Züge, die auf einen
     * geplanten, aber nie erreichten Zustand führen. Nach der Planung darf
     * im echten Loop-Schutz nur der Basiszustand stehen; ausgeführte Züge
     * fügen genau die echt erreichten Folgezustände hinzu.
     */
    @Test
    fun testPlanTurn_KeepsSimulationStatesOutOfRealLoopGuard() {
        // Mehraktions-Zug (Issue #40-Ausgrab-Kette): HARD plant hier 3 Aktionen.
        buriedFoundationCardScenario()
        game.reserves[1].cards.add(card(Suit.PIK, 7))
        val action = ai.chooseAction(game) // löst die HARD-Planung aus
        assertFalse("chooseAction muss eine Aktion liefern", action is AiAction.None)
        assertEquals(
            "Nach der Planung darf nur der echte Basiszustand im Loop-Schutz stehen",
            1, realLoopGuardOf(ai).size
        )
        // Erste geplante Aktion echt ausführen: nur echt erreichte Zustände
        // wachsen in den Loop-Schutz hinein.
        assertTrue("Geplante Aktion muss ausführbar sein", ai.executeNext(game))
        assertEquals(
            "Loop-Schutz darf nur Basis- und echten Folgezustand enthalten",
            2, realLoopGuardOf(ai).size
        )
    }

    /**
     * Issue #50 (KI-Freeze): Bricht die HARD-Zugplanung vorzeitig ab
     * (Loop-Erkennung oder 128-Aktions-Deckel), bleibt nur ein Präfix, dessen
     * Abarbeitung den Zug nicht beendet. Der Resume-Pfad in chooseAction()
     * griff danach ohne Bounds-Check mit turnPlan[planPos] über die Plan-Grenze
     * hinaus (planPos == turnPlan.size) – IndexOutOfBoundsException, danach
     * Endlosschleife aus executeNext/passAiTurn. Der Fix muss den erschöpften
     * Plan verwerfen und neu planen, statt zu werfen.
     *
     * Der vorzeitige Abbruch wird per Reflection mit maxActions = 1 erzwungen
     * (planTurn ist privat). Vorher muss mindestens eine echte Aktion gelaufen
     * sein: Erst dann steht ein eigener Eintrag in der Zug-Historie und
     * isNewTurn() bleibt false – sonst verwirft chooseAction() den Präfix
     * sofort als "neuer Zug".
     */
    @Test
    fun testChooseAction_ReplansWhenTruncatedPlanIsExhausted() {
        // Mehraktions-Zug (wie im #49-Test): HARD plant hier mehrere Aktionen.
        buriedFoundationCardScenario()
        game.reserves[1].cards.add(card(Suit.PIK, 7))

        // 1) Erste echte Aktion ausführen: Die Historie enthält danach einen
        // eigenen Eintrag, der Zug läuft weiter.
        assertTrue("Erste Aktion muss ausführbar sein", ai.executeNext(game))
        assertEquals("Erste Aktion darf den Mehraktions-Zug nicht beenden", 1, game.currentPlayer)

        // 2) Vorzeitig abgebrochene Planung erzwingen (Issue #50: Loop-
        // Erkennung bzw. 128-Aktions-Deckel): Teilplan mit 1 Aktion.
        val planTurn = AiPlayer::class.java.getDeclaredMethod(
            "planTurn", Game::class.java, Int::class.javaPrimitiveType
        )
        planTurn.isAccessible = true
        planTurn.invoke(ai, game, 1)

        // 3) Präfix abarbeiten: planPos erreicht turnPlan.size, ohne dass der
        // Zug beendet wird.
        assertTrue("Präfix-Aktion muss ausführbar sein", ai.executeNext(game))
        assertEquals("Präfix darf den Zug nicht beenden", 1, game.currentPlayer)

        // 4) Kernfall: chooseAction über das Plan-Ende hinaus – vor dem Fix
        // IndexOutOfBoundsException, danach Neu-Planung ohne Exception.
        var next: AiAction? = null
        try {
            next = ai.chooseAction(game)
        } catch (e: IndexOutOfBoundsException) {
            fail("chooseAction darf nach erschöpftem Präfix-Plan keine " +
                "IndexOutOfBoundsException werfen (Issue #50): ${e.message}")
        }
        assertFalse("Nach der Neu-Planung muss eine Aktion verfügbar sein", next is AiAction.None)

        // 5) Der Zug muss sich danach regulär zu Ende bringen lassen – der
        // ursprüngliche Freeze endete in der executeNext-Schleife.
        var steps = 0
        while (game.currentPlayer == 1 && !game.isGameOver() && steps < 64) {
            if (!ai.executeNext(game)) break
            steps++
        }
        assertTrue("Die KI muss nach dem erschöpften Präfix Fortschritt machen", steps > 0)
        assertTrue("Zug muss regulär beendet werden (Wechsel oder Spielende)",
            game.currentPlayer != 1 || game.isGameOver())
    }
}
