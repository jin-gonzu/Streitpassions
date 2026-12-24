package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests für die "Stopp!"-Regel: Pflichtzüge zum Ass-Stapel gelten in zwei
 * Prioritätsstufen – P1 = Tableau → Ass-Stapel (immer Pflicht und Vorrang
 * vor allem), P2 = beliebiger eigener Stapel (Dreizehner/Waste/Hand) →
 * Ass-Stapel, Pflicht nur wenn P1 nicht möglich; dabei ist egal, von welchem
 * eigenen Stapel die Karte kommt. Überieht der Spieler einen offenen
 * Pflichtzug direkt nach dem Ablegen, darf der Gegner sofort "Stopp!" rufen.
 */
class GameStoppTest {
    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        game.rules = classicRules()
    }

    /**
     * Klassische Regeln (altes Standard-Verhalten): Handkarte frei,
     * Kartenfolgen an, 13er-Auto-Aufdeckung an. Die Stopp-Tests setzen ihren
     * Wert selbst, statt sich auf die Defaults zu verlassen.
     */
    private fun classicRules(wasteCardsPlayable: Boolean = true) = GameRules(
        handCardRule = HandCardRuleOption.FREE,
        sequenceMovesEnabled = true,
        autoRevealReserveTop = true,
        wasteCardsPlayable = wasteCardsPlayable
    )

    /** Räumt alle Stapel, damit die Tests deterministisch sind. */
    private fun clearBoard() {
        for (pile in game.allPiles) pile.cards.clear()
    }

    /** Offenbares Ass auf dem Dreizehner-Stapel von Spieler [p] (darunter eine verdeckte Karte). */
    private fun reserveAce(p: Int) {
        game.reserves[p].cards.add(Card(Suit.KREUZ, 7, p, false))
        game.reserves[p].cards.add(Card(Suit.PIK, 1, p, true))
    }

    @Test
    fun testHasFoundationMove_AceOnHandIsMandatoryP2() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.HERZ, 1, p, true))
        assertTrue("Hand-Ass ist ein Pflichtzug der Stufe P2 (eigener Stapel)", game.hasFoundationMove(p))
        assertFalse("Kein Tableau-Pflichtzug (P1) offen", game.hasFoundationMoveFrom(p, PileType.TABLEAU))
    }

    @Test
    fun testHasFoundationMove_AceOnReserveIsMandatory() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.reserves[p].cards.add(Card(Suit.PIK, 1, p, true))
        assertTrue("Dreizehner-Ass ist ein Pflichtzug", game.hasFoundationMove(p))
    }

    @Test
    fun testHasFoundationMove_NoFittingCard() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertFalse("Fünf passt auf keinen leeren Ass-Stapel", game.hasFoundationMove(p))
    }

    @Test
    fun testHasFoundationMove_DoesNotChangeCurrentPlayer() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.reserves[p].cards.add(Card(Suit.KARO, 1, p, true))
        game.hasFoundationMove(1 - p)
        assertEquals("hasFoundationMove darf currentPlayer nicht verändern", p, game.currentPlayer)
    }

    @Test
    fun testStopp_EndingTurnWithForgottenFoundationMove_IsClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Ass (Pflichtzug) und Fünf auf der Hand; Spieler legt die Fünf auf
        // den eigenen Waste und beendet damit den Zug.
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))

        assertEquals("Übersehener Pflichtzug muss vermerkt werden", p, game.stoppClaimableFor)
        assertEquals(1 - p, game.currentPlayer)
    }

    @Test
    fun testStopp_EndingTurnWithoutFoundationMove_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))

        assertNull("Ohne Pflichtzug gibt es keinen Stopp-Grund", game.stoppClaimableFor)
        assertFalse(game.claimStopp(1 - p))
    }

    @Test
    fun testStopp_ClaimReturnsTurnToCaller() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])

        val caller = 1 - p
        assertTrue("Gegner muss rufen dürfen", game.claimStopp(caller))
        assertEquals("Stopp-Rufer ist direkt am Zug", caller, game.currentPlayer)
        assertTrue("Hinweis muss aktiv sein", game.stoppHint)
        assertNull("Anspruch ist nach dem Ruf verbraucht", game.stoppClaimableFor)
    }

    @Test
    fun testStopp_ClaimUndoesOffendersLastMove() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        val handBefore = game.hands[p].cards.size
        val wasteBefore = game.wastes[p].cards.size

        assertTrue(game.claimStopp(1 - p))
        assertEquals("Handkarte wird zurückgelegt", handBefore + 1, game.hands[p].cards.size)
        assertEquals("Ablage gibt die Karte ab", wasteBefore - 1, game.wastes[p].cards.size)
        assertEquals("Stopp-Rufer ist am Zug", 1 - p, game.currentPlayer)
    }

    @Test
    fun testStopp_OffenderCannotClaimAgainstHimself() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])

        assertFalse("Der säumige Spieler darf sich nicht selbst stoppen", game.claimStopp(p))
    }

    @Test
    fun testStopp_HintClearsAfterNextMove() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])
        game.claimStopp(1 - p)

        // Stopp-Rufer (1-p) macht irgendeinen Zug
        val caller = 1 - p
        game.hands[caller].cards.add(Card(Suit.KREUZ, 9, caller, true))
        assertTrue(game.move(game.hands[caller], game.tableau[0]))
        assertFalse("Hinweis verschwindet nach dem nächsten Zug", game.stoppHint)
    }

    @Test
    fun testStopp_ClaimWindowExpiresAfterNextTurnSwitch() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])

        // Gegner beendet seinen eigenen Zug, ohne etwas übersehen zu haben
        val opp = game.currentPlayer
        game.hands[opp].cards.add(Card(Suit.KREUZ, 9, opp, true))
        assertTrue(game.move(game.hands[opp], game.wastes[opp]))

        assertNull("Alter Anspruch verfällt beim nächsten Zugwechsel", game.stoppClaimableFor)
        assertFalse(game.claimStopp(p))
    }

    @Test
    fun testStopp_TurnPassByTapHand_WithFoundationMove_IsClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Leere Hand und Waste, aber offenes Ass auf dem Dreizehner-Stapel:
        // Zugwechsel über Antippen der Hand muss den Pflichtzug ebenfalls erkennen.
        game.reserves[p].cards.add(Card(Suit.PIK, 1, p, true))
        game.tapHand(game.hands[p])

        assertEquals(p, game.stoppClaimableFor)
        assertEquals(1 - p, game.currentPlayer)
    }

    @Test
    fun testStopp_NewGameClearsStoppState() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        game.move(game.hands[p], game.wastes[p])

        game.newGame()
        assertNull("Neues Spiel löscht offene Stopp-Ansprüche", game.stoppClaimableFor)
        assertFalse(game.stoppHint)
        assertNull("Neues Spiel löscht die Stopp-Details", game.lastStopp)
    }

    @Test
    fun testStopp_ClaimStoresStoppInfoForDialog() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p)
        val five = Card(Suit.HERZ, 5, p, true)
        game.hands[p].cards.add(five)
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        assertEquals(p, info.offender)
        assertEquals(1 - p, info.caller)
        // gemachter Fehler: abgelegte Karte von Hand auf die Ablage
        assertEquals(five, info.playedCard)
        assertEquals(PileType.HAND, info.playedFrom?.type)
        assertEquals(PileType.WASTE, info.playedTo?.type)
        // übersehener Pflichtzug: Ass vom Dreizehner-Stapel auf einen Ass-Stapel
        assertEquals(1, info.missedCard?.rank)
        assertEquals(PileType.RESERVE, info.missedFrom?.type)
        assertEquals(PileType.FOUNDATION, info.missedTo?.type)
    }

    @Test
    fun testStopp_ReserveMoveUncoversAce_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Reserve: unten verdecktes Ass, oben Pik 6 (offen)
        game.reserves[p].cards.add(Card(Suit.PIK, 1, p, false))
        game.reserves[p].cards.add(Card(Suit.PIK, 6, p, true))
        // A legt die Pik 6 vom Stapel aufs leere Tableau; dadurch wird das Ass aufgedeckt
        assertTrue(game.move(game.reserves[p], game.tableau[0]))
        // Das Ass war VOR dem Zug verdeckt und damit nicht spielbar: Ein erst durch
        // den Zug aufgedeckter Pflichtzug kann nicht übersehen worden sein (Issue #19).
        assertNull("Aufgedecktes Ass erzeugt keinen Stopp-Anspruch", game.stoppClaimableFor)
        assertNull(game.stoppClaimableMove)
        assertFalse("Gegner darf nicht stoppen", game.claimStopp(1 - p))
        assertNull("Kein Stopp-Dialog", game.lastStopp)
        // Der Zug bleibt gültig: Pik 6 auf dem Tableau, Ass offen auf dem Stapel
        assertEquals(6, game.tableau[0].top?.rank)
        assertEquals(1, game.reserves[p].top?.rank)
        assertTrue(game.reserves[p].top!!.faceUp)
    }

    @Test
    fun testStopp_ReserveToTableauUncoversFittingCard_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Ass-Stapel Herz trägt bereits ♥A und ♥2 – eine aufgedeckte ♥3 würde passen.
        game.foundations[0].cards.add(Card(Suit.HERZ, 1, p, true))
        game.foundations[0].cards.add(Card(Suit.HERZ, 2, p, true))
        // Reserve: unten verdeckte ♥3, oben offene ♣5 (passt auf keinen Ass-Stapel)
        game.reserves[p].cards.add(Card(Suit.HERZ, 3, p, false))
        game.reserves[p].cards.add(Card(Suit.KREUZ, 5, p, true))
        // ♣5 vom Dreizehner-Stapel aufs leere Tableau legt die ♥3 frei
        assertTrue(game.move(game.reserves[p], game.tableau[0]))
        // Die ♥3 war VOR dem Zug verdeckt: Der erst durch den Zug freigelegte
        // Pflichtzug kann nicht übersehen worden sein (Issue #19).
        assertNull("Freigelegte ♥3 erzeugt keinen Stopp-Anspruch", game.stoppClaimableFor)
        assertNull(game.stoppClaimableMove)
        assertFalse("Gegner darf nicht stoppen", game.claimStopp(1 - p))
        assertNull("Kein Stopp-Dialog", game.lastStopp)
        // Der Zug bleibt gültig: ♣5 auf dem Tableau, ♥3 offen auf dem Stapel
        assertEquals(5, game.tableau[0].top?.rank)
        assertEquals(3, game.reserves[p].top?.rank)
        assertTrue(game.reserves[p].top!!.faceUp)
    }

    @Test
    fun testStopp_ReserveToTableau_WithPreExistingTableauMove_IsClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // ♦A liegt bereits auf dem Ass-Stapel; die Tableau-♦2 ist damit schon VOR
        // dem Zug ein Pflichtzug. Der Spieler legt stattdessen ♥3 vom Stapel
        // (passt auf keinen Ass-Stapel) auf ein leeres Tableau-Feld.
        game.foundations[0].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        game.reserves[p].cards.add(Card(Suit.HERZ, 3, p, true))
        assertTrue(game.move(game.reserves[p], game.tableau[1]))
        assertEquals("Bereits möglicher Tableau-Pflichtzug bleibt Stopp-Grund", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        // gemachter Fehler: ♥3 vom Stapel aufs Tableau
        assertEquals(3, info.playedCard?.rank)
        assertEquals(PileType.RESERVE, info.playedFrom?.type)
        assertEquals(PileType.TABLEAU, info.playedTo?.type)
        // übersehener Pflichtzug: ♦2 vom Tableau auf den Ass-Stapel
        assertEquals(2, info.missedCard?.rank)
        assertEquals(PileType.TABLEAU, info.missedFrom?.type)
        assertEquals(PileType.FOUNDATION, info.missedTo?.type)
        // Reserve wieder im Zustand vor dem Zug: ♥3 oben, ♣9 darunter verdeckt
        assertEquals(3, game.reserves[p].top?.rank)
        assertTrue(game.reserves[p].top!!.faceUp)
        assertFalse(game.reserves[p].cards[0].faceUp)
    }

    @Test
    fun testStopp_UndoClearsStoppState() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertEquals(p, game.stoppClaimableFor)

        assertTrue(game.undo())
        assertNull("Undo entfernt auch den Stopp-Anspruch", game.stoppClaimableFor)
    }

    @Test
    fun testStopp_HandAceToFoundationEnablingTableauTwo_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // ♦2 im Tableau ist erst spielbar, NACHDEM ♦A auf dem Ass-Stapel liegt.
        // Verdeckte Reserve-Karte, damit das Spiel nach dem Zug nicht gewonnen ist.
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        game.hands[p].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))

        assertTrue(game.move(game.hands[p], game.foundations[0]))

        assertNull("♦2 war vor dem ♦A-Zug nicht spielbar – kein Stopp-Anspruch", game.stoppClaimableFor)
        assertNull(game.stoppClaimableMove)
        assertFalse("Gegner darf nicht stoppen", game.claimStopp(1 - p))
        assertEquals("♦A bleibt auf dem Ass-Stapel liegen", 1, game.foundations[0].top?.rank)
        assertTrue("Hand bleibt leer", game.hands[p].cards.isEmpty())
    }

    @Test
    fun testStopp_ReserveAceToFoundationEnablingTableauTwo_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        game.reserves[p].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))

        assertTrue(game.move(game.reserves[p], game.foundations[0]))

        assertNull("Vom Stapel gelegtes ♦A schaltet ♦2 erst frei – kein Stopp", game.stoppClaimableFor)
        assertFalse(game.claimStopp(1 - p))
        assertEquals(1, game.foundations[0].top?.rank)
    }

    @Test
    fun testStopp_HandAceToFoundation_WithPreExistingReserveAce_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Dreizehner-Ass war schon VOR dem Zug ein Pflichtzug der Stufe P2;
        // der Spieler legt stattdessen sein Hand-Ass auf den Ass-Stapel.
        // Da P2 egal ist, von welchem eigenen Stapel die Karte kommt, ist der
        // Pflichtzug damit erfüllt (Screenshot-Fall: ♦6 von Hand statt ♣9 vom 13er).
        game.reserves[p].cards.add(Card(Suit.PIK, 1, p, true))
        game.hands[p].cards.add(Card(Suit.KARO, 1, p, true))

        assertTrue(game.move(game.hands[p], game.foundations[0]))

        assertNull("P2 ist von der Hand erfüllt – kein Stopp-Anspruch", game.stoppClaimableFor)
        assertNull(game.stoppClaimableMove)
        assertFalse("Gegner darf nicht stoppen", game.claimStopp(1 - p))
        assertNull("Kein Stopp-Dialog", game.lastStopp)
        assertEquals("♦A bleibt auf dem Ass-Stapel liegen", 1, game.foundations[0].top?.rank)
    }

    @Test
    fun testStopp_ReserveToFoundation_WithPreExistingTableauMove_IsClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Ass-Stapel 0 trägt bereits ♦A; das Tableau-Deckblatt ♦2 ist dadurch schon
        // VOR dem Zug ein Pflichtzug. Spieler legt stattdessen ♥A vom Stapel
        // auf den leeren Ass-Stapel 1.
        game.foundations[0].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))
        game.reserves[p].cards.add(Card(Suit.KREUZ, 7, p, false))
        game.reserves[p].cards.add(Card(Suit.HERZ, 1, p, true))
        game.hands[p].cards.add(Card(Suit.PIK, 5, p, true))

        assertTrue(game.move(game.reserves[p], game.foundations[1]))

        assertEquals(p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        assertEquals(2, info.missedCard?.rank)
        assertEquals(PileType.TABLEAU, info.missedFrom?.type)
    }

    // ========== Stopp-Eingabe entkoppelt vom Zug-Input (Issue #22) ==========

    /** Legt einen mid-turn-Ablegezug an, der einen schon vorher möglichen
     *  Pflichtzug übersieht: Der Anspruch entsteht, ohne dass der Zug wechselt. */
    private fun midTurnClaimSetup(): Int {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // ♦A liegt auf dem Ass-Stapel; die Tableau-♦2 ist damit schon VOR dem Zug
        // ein Pflichtzug. Der Spieler legt stattdessen ♥3 vom Stapel auf ein
        // leeres Tableau-Feld – ein Zug OHNE Zugwechsel.
        game.foundations[0].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        game.reserves[p].cards.add(Card(Suit.HERZ, 3, p, true))
        assertTrue(game.move(game.reserves[p], game.tableau[1]))
        return p
    }

    @Test
    fun testStopp_ClaimAllowedMidTurn_ForOpponent() {
        val p = midTurnClaimSetup()
        assertEquals("Anspruch zeigt auf den Säumigen", p, game.stoppClaimableFor)
        assertEquals("Zug läuft noch: Der Säumige ist weiterhin am Zug", p, game.currentPlayer)
        // Issue #22: Die Stopp-Eingabe ist vom Zug-Input entkoppelt – die alte
        // View-Bedingung inputAllowed() (currentPlayer == localPlayer) verwehrte
        // dem Gegner den Ruf genau in diesem mid-turn-Fenster.
        assertTrue("Gegner darf mitten im Zug des Säumigen rufen",
            game.stoppClaimAllowedFor(1 - p))
        assertTrue(game.claimStopp(1 - p))
        assertEquals("Stopp-Rufer ist am Zug", 1 - p, game.currentPlayer)
    }

    @Test
    fun testStopp_ClaimNotAllowedForOffenderHisOwnView() {
        val p = midTurnClaimSetup()
        assertFalse("Auf dem Gerät des Säumigen bleibt der Ruf verwehrt",
            game.stoppClaimAllowedFor(p))
        assertFalse(game.claimStopp(p))
    }

    @Test
    fun testStopp_ClaimAllowedOnSharedDevice() {
        midTurnClaimSetup()
        // Lokaler 2-Spieler-Modus (localPlayer == null): Der Gegner des Säumigen
        // ruft am selben Gerät – auch mitten in dessen Zug.
        assertTrue("Am selben Gerät darf der Gegner des Säumigen rufen",
            game.stoppClaimAllowedFor(null))
    }

    @Test
    fun testStopp_ClaimNotAllowedWithoutOpenClaim() {
        game.newGame()
        assertNull("Kein offener Anspruch", game.stoppClaimableFor)
        assertFalse(game.stoppClaimAllowedFor(null))
        assertFalse(game.stoppClaimAllowedFor(0))
        assertFalse(game.stoppClaimAllowedFor(1))
    }

    // ========== Säumiger im Stopp-Hinweis (Issue #27: Statuszeile nennt den Offender) ==========

    /** Legt einen claimbaren Zustand an und ruft "Stopp!": Der Rufende ist
     *  danach am Zug – der Hinweis (stoppHint) muss trotzdem den Säumigen
     *  liefern, damit die Statuszeile ihn nennen kann. */
    private fun claimAndHint(): Int {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p) // Pflichtzug: Ass auf dem Dreizehner-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertTrue(game.claimStopp(1 - p))
        return p
    }

    @Test
    fun testStopp_OffenderNamedWhileHintActive() {
        val p = claimAndHint()
        assertTrue("Hinweis aktiv nach dem Ruf", game.stoppHint)
        assertEquals("Rufender ist am Zug", 1 - p, game.currentPlayer)
        assertEquals(
            "Hinweis nennt den Säumigen, nicht den am Zug befindlichen Rufenden",
            p, game.stoppOffender
        )
    }

    @Test
    fun testStopp_OffenderNullWithoutHint() {
        assertNull("Ohne Stopp-Hinweis gibt es keinen Säumigen", game.stoppOffender)
        claimAndHint()
        // Nächster Zug (des Rufenden) beendet den Hinweis
        val caller = game.currentPlayer
        game.hands[caller].cards.add(Card(Suit.KREUZ, 9, caller, true))
        assertTrue(game.move(game.hands[caller], game.tableau[0]))
        assertFalse(game.stoppHint)
        assertNull("Nach dem Zug ist der Hinweis verbraucht", game.stoppOffender)
    }

    @Test
    fun testStopp_OffenderSurvivesRestore() {
        val p = claimAndHint()
        // lastStopp wird weder serialisiert noch geparcelt – auf dem
        // Multiplayer-Gast bzw. nach Wiederherstellung muss sich der Säumige
        // aus dem Rufenden (currentPlayer) ableiten lassen.
        val restored = Game()
        restored.deserialize(game.serialize())
        assertTrue("Hinweis gehört zum serialisierten Zustand", restored.stoppHint)
        assertEquals("currentPlayer ist der Rufende", 1 - p, restored.currentPlayer)
        assertEquals(
            "Säumiger wird auch ohne lastStopp korrekt abgeleitet",
            p, restored.stoppOffender
        )
    }

    // ========== Hausregel wasteCardsPlayable: Waste als P2-Pflichtzugquelle ==========

    @Test
    fun testWasteRule_WasteToFoundation_FulfillsP2_NotClaimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        // Ohne offenen Tableau-Pflichtzug (P1) ist Waste -> Ass-Stapel der
        // Pflichtzug P2. Der Spieler führt ihn aus: kein Stopp-Anspruch.
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true))
        assertTrue("Hausregel aktiv: Ass vom Waste ist spielbar", game.canMove(game.wastes[p], game.foundations[0]))

        assertTrue(game.move(game.wastes[p], game.foundations[0]))

        assertNull("Waste -> Ass-Stapel erfüllt P2 – kein Stopp-Anspruch", game.stoppClaimableFor)
        assertNull(game.stoppClaimableMove)
        assertFalse(game.claimStopp(1 - p))
        assertEquals("Zug endet nicht", p, game.currentPlayer)
    }

    @Test
    fun testWasteRule_HandToWaste_WithOpenWasteFoundationMove_IsClaimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        // Offener P2-Pflichtzug vom Waste (Karo-Ass); der Spieler legt
        // stattdessen die Hand-Fünf auf die eigene Ablage und beendet den Zug.
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true))
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))

        assertEquals("Übersehener Waste-Pflichtzug (P2) ist Stopp-Grund", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        // übersehener Pflichtzug: Ass vom Waste auf den Ass-Stapel
        assertEquals(1, info.missedCard?.rank)
        assertEquals(PileType.WASTE, info.missedFrom?.type)
        assertEquals(PileType.FOUNDATION, info.missedTo?.type)
        assertEquals("Stopp-Rufer ist direkt am Zug", 1 - p, game.currentPlayer)
    }

    @Test
    fun testWasteRule_Disabled_WasteFoundationMoveNotMandatoryP2() {
        game.newGame()
        clearBoard()
        game.rules = classicRules(wasteCardsPlayable = false)
        // Hausregel AUS (Issue #44): Der Waste ist keine gültige Quelle – weder
        // für Züge noch für die Stopp-Pflichtzug-Prüfung. Eine Waste-Top-Karte,
        // die auf einen Ass-Stapel passen würde, begründet keinen Stopp-Anspruch.
        val p = game.currentPlayer
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true))
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertFalse("Ohne Flag bleibt der Waste als Quelle gesperrt",
            game.canMove(game.wastes[p], game.foundations[0]))
        assertFalse("Ohne Flag ist die Waste-Karte auch kein Pflichtzug (P2)",
            game.hasFoundationMove(p))

        assertTrue(game.move(game.hands[p], game.wastes[p]))

        assertNull("P2 vom Waste ist ohne Flag kein Stopp-Grund", game.stoppClaimableFor)
        assertNull(game.stoppClaimableMove)
        assertFalse(game.claimStopp(1 - p))
    }

    @Test
    fun testWasteRule_Disabled_TapHandFlipWaste_NoClaim() {
        game.newGame()
        clearBoard()
        game.rules = classicRules(wasteCardsPlayable = false)
        // Issue #44: tapHand() bei leerer Hand und belegter Ablage wendet die
        // Ablage – dabei darf die Waste-Top-Karte keinen Stopp-Anspruch erzeugen.
        val p = game.currentPlayer
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true))
        game.tapHand(game.hands[p])
        assertNull("Wenden der Ablage erzeugt keinen Stopp-Anspruch", game.stoppClaimableFor)
        assertNull(game.stoppClaimableMove)
        assertEquals("Spieler bleibt am Zug", p, game.currentPlayer)
    }

    @Test
    fun testWasteRule_Disabled_TapHandPassWithEmptyHandAndWaste_NoClaim() {
        game.newGame()
        clearBoard()
        game.rules = classicRules(wasteCardsPlayable = false)
        // Issue #44: tapHand()-Passen (Hand und Ablage leer) prüft
        // findFoundationMove(currentPlayer) – ohne weitere offene Karten darf
        // daraus kein Stopp-Anspruch entstehen.
        val p = game.currentPlayer
        game.tapHand(game.hands[p])
        assertNull(game.stoppClaimableFor)
        assertNull(game.stoppClaimableMove)
        assertEquals(1 - p, game.currentPlayer)
    }

    @Test
    fun testWasteRule_Enabled_WasteFoundationCardStillMandatoryP2() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        // Hausregel AN: Verhalten unverändert – Waste-Top-Karte auf Ass-Stapel
        // ist Pflichtzug P2 und Stopp-Grund.
        val p = game.currentPlayer
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true))
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue("Mit Flag ist der Waste eine gültige Quelle",
            game.canMove(game.wastes[p], game.foundations[0]))
        assertTrue("Mit Flag gilt P2: Ass vom Waste passt auf den leeren Ass-Stapel",
            game.hasFoundationMove(p))

        assertTrue(game.move(game.hands[p], game.wastes[p]))

        assertEquals("P2 vom Waste ist mit Flag Stopp-Grund", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        assertEquals("Stopp-Dialog nennt die Waste-Karte als übersehenen Pflichtzug",
            PileType.WASTE, info.missedFrom?.type)
    }

    @Test
    fun testWasteRule_TableauMandatoryMoveStaysClaimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        // Offener Tableau-Pflichtzug bleibt auch mit der Hausregel ein
        // Pflichtzug: Das Ablegen der Handkarte löst "Stopp!" aus.
        game.tableau[0].cards.add(Card(Suit.PIK, 1, p, true))
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))

        assertEquals("Tableau-Pflichtzug bleibt bestehen", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        assertEquals("Stopp-Rufer ist direkt am Zug", 1 - p, game.currentPlayer)
    }

    // ========== Issue #38: KI klopft nicht immer trotz möglichem Tableau-Pflichtzug ==========

    @Test
    fun testStopp_TableauToFoundation_WithSecondPendingTableauMove_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Zwei Tableau-Pflichtzüge (P1) gleichzeitig: ♦2 auf Ass-Stapel 0
        // (♦A liegt) und ♥2 auf Ass-Stapel 1 (♥A liegt).
        game.foundations[0].cards.add(Card(Suit.KARO, 1, p, true))
        game.foundations[1].cards.add(Card(Suit.HERZ, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 2, p, true))
        // Verdeckte Reserve-Karte, damit das Spiel nach dem Zug nicht gewonnen ist
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        // Spieler erfüllt EINEN der beiden gleichwertigen Pflichtzüge (♦2 auf Ass-Stapel 0).
        assertTrue(game.move(game.tableau[0], game.foundations[0]))
        // Der zweite P1-Zug (♥2) ist GLEICHWERTIG – kein Stopp-Anspruch: Sonst
        // könnte der Gegner mitten im Zug klopfen und die geplante Folge
        // unterbrechen, obwohl nichts übersehen wurde.
        assertNull("Gleichwertiger zweiter Tableau-Pflichtzug ist kein Stopp-Grund",
            game.stoppClaimableFor)
        assertFalse(game.claimStopp(1 - p))
        // Endet der Zug aber MIT offenem Pflichtzug (hier: Passen), greift der
        // Anspruch am Zugwechsel weiter.
        game.tapHand(game.hands[p])
        assertEquals("Am Zugende mit offenem P1 bleibt der Anspruch bestehen",
            p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        assertEquals("Übersehen ist die ♥2 des anderen Tableau-Stapels", Suit.HERZ, info.missedCard?.suit)
        assertEquals(2, info.missedCard?.rank)
        assertEquals(PileType.TABLEAU, info.missedFrom?.type)
        assertEquals(PileType.FOUNDATION, info.missedTo?.type)
    }

    @Test
    fun testStopp_TableauAceToFoundation_EnablingSecondTableauCard_NotClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // ♦A im Tableau passt auf den leeren Ass-Stapel; die Tableau-♦2 wird
        // erst DURCH diesen Zug spielbar und war vorher nicht übersehbar.
        game.tableau[0].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[1].cards.add(Card(Suit.KARO, 2, p, true))
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        assertTrue(game.move(game.tableau[0], game.foundations[0]))
        assertNull("Er durch den Zug ermöglichter Pflichtzug löst keinen Stopp aus", game.stoppClaimableFor)
        assertFalse(game.claimStopp(1 - p))
    }

    @Test
    fun testStopp_SequenceMove_WithPendingTableauMove_IsClaimable() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Offener Tableau-Pflichtzug (P1): ♦2 auf den Ass-Stapel mit ♦A.
        game.foundations[0].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))
        // Kartenfolge ♠4/♥3 im Tableau wandert auf ein leeres Tableau-Feld –
        // der Pflichtzug wird dadurch übersehen (Issue #38: moveSequence
        // prüfte den Stopp-Anspruch gar nicht).
        game.tableau[1].cards.add(Card(Suit.PIK, 4, p, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 3, p, true))
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        assertTrue(game.moveSequence(game.tableau[1], 0, game.tableau[2]))
        assertEquals("Folgen-Zug übersteht den offenen Tableau-Pflichtzug", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
    }

    @Test
    fun testStopp_UndoOfSequenceMove_PreservesStoppClaim() {
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Offener Tableau-Pflichtzug (P1): ♦2 auf den Ass-Stapel mit ♦A.
        game.foundations[0].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))
        // Mid-turn-Ablegezug erzeugt den Anspruch (♥5 vom Stapel aufs Tableau)
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        game.reserves[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.reserves[p], game.tableau[3]))
        assertEquals(p, game.stoppClaimableFor)
        // Kartenfolge ♠4/♥3 verschieben und wieder zurücknehmen: Der
        // Stopp-Anspruch von vorher darf dabei nicht verloren gehen.
        game.tableau[1].cards.add(Card(Suit.PIK, 4, p, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 3, p, true))
        assertTrue(game.moveSequence(game.tableau[1], 0, game.tableau[2]))
        assertTrue(game.undo())
        assertEquals("Undo des Folgen-Zugs stellt den Stopp-Anspruch wieder her", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
    }

    // ========== QA-Lücken (Issue #45 QA-Review): claimStopp Edge Cases ==========

    @Test
    fun testStopp_ClaimRejectedWhenGameOver() {
        // Lücke 1: claimStopp prüft winner != null – auch mit offenem Anspruch
        // darf nach Spielende nicht mehr geklopft werden.
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p)
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertEquals(p, game.stoppClaimableFor)

        game.isDraw = true // Spiel als beendet markieren
        assertFalse("Nach Spielende darf nicht mehr gestoppt werden", game.claimStopp(1 - p))
        assertEquals("Anspruch bleibt bestehen (aber nicht einlösbar)", p, game.stoppClaimableFor)
        assertEquals("Zug wechselt nicht", 1 - p, game.currentPlayer)
    }

    @Test
    fun testStopp_DoubleClaimRejected() {
        // Lücke 2: Nach erfolgreichem Ruf ist der Anspruch verbraucht –
        // ein zweiter claimStopp (auch vom selben Rufer) muss fehlschlagen.
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p)
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertEquals(p, game.stoppClaimableFor)

        assertTrue("Erster Ruf erfolgreich", game.claimStopp(1 - p))
        assertNull(game.stoppClaimableFor)
        assertFalse("Zweiter Ruf schlägt fehl (Anspruch verbraucht)", game.claimStopp(1 - p))
        assertFalse("Auch der Säumige kann nicht mehr rufen", game.claimStopp(p))
        assertEquals("Zug bleibt beim ersten Rufer", 1 - p, game.currentPlayer)
    }

    @Test
    fun testStopp_ClaimAfterSequenceMove_RevertsSequenceCorrectly() {
        // Lücke 3: claimStopp nach moveSequence – die bewegte Folge muss
        // komplett und in ursprünglicher Reihenfolge zurück auf den Quellstapel.
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Offener P1-Pflichtzug: ♦2 im Tableau, ♦A auf dem Ass-Stapel.
        game.foundations[0].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))
        // Folge ♠4/♥3 auf leeres Tableau-Feld verschieben (übersieht den P1-Zug).
        game.tableau[1].cards.add(Card(Suit.PIK, 4, p, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 3, p, true))
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        assertTrue(game.moveSequence(game.tableau[1], 0, game.tableau[2]))
        assertEquals(2, game.tableau[2].cards.size)
        assertEquals(p, game.stoppClaimableFor)

        assertTrue(game.claimStopp(1 - p))
        assertEquals("Quellstapel hat die Folge wieder komplett", 2, game.tableau[1].cards.size)
        assertEquals("Reihenfolge erhalten: ♠4 unten, ♥3 oben",
            Suit.PIK, game.tableau[1].cards[0].suit)
        assertEquals(4, game.tableau[1].cards[0].rank)
        assertEquals(Suit.HERZ, game.tableau[1].top?.suit)
        assertEquals(3, game.tableau[1].top?.rank)
        assertTrue("Zielfeld ist wieder leer", game.tableau[2].cards.isEmpty())
        assertEquals("Rufer ist am Zug", 1 - p, game.currentPlayer)
        assertNull("Anspruch verbraucht", game.stoppClaimableFor)
        assertNull("Kein Stopp-Dialog-Feld für Anspruch", game.stoppClaimableMove)
    }

    @Test
    fun testStopp_RepeatedClaimsInOneGame() {
        // Lücke 4: Zweimal hintereinander klopfen in derselben Partie –
        // nach dem ersten Stopp kann der Rufer selbst säumig werden und
        // der andere darf erneut klopfen.
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        // Erster Säumiger: p legt ab, obwohl Ass auf seinem Dreizehner offen liegt.
        reserveAce(p)
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertEquals(p, game.stoppClaimableFor)
        assertTrue("Erster Stopp-Ruf gelingt", game.claimStopp(1 - p))
        assertEquals(1 - p, game.currentPlayer)

        // Jetzt ist der Rufer (1-p) am Zug und säumt selbst: Ass auf seinem Dreizehner.
        val q = 1 - p
        game.reserves[q].cards.add(Card(Suit.KREUZ, 7, q, false))
        game.reserves[q].cards.add(Card(Suit.PIK, 1, q, true))
        game.hands[q].cards.add(Card(Suit.HERZ, 5, q, true))
        assertTrue(game.move(game.hands[q], game.wastes[q]))
        assertEquals("Zweiter Anspruch gegen den neuen Säumigen", q, game.stoppClaimableFor)
        assertTrue("Zweiter Stopp-Ruf gelingt", game.claimStopp(p))
        assertEquals("Ursprünglicher Säumige ist wieder am Zug", p, game.currentPlayer)
        assertTrue(game.stoppHint)
        assertEquals(q, game.lastStopp?.offender)
        assertEquals(p, game.lastStopp?.caller)
    }

    @Test
    fun testStopp_ClaimAddsNoHistoryEntry() {
        // Lücke 5 (dokumentiert): claimStopp() legt keinen eigenen Historie-Eintrag
        // an – der säumige Zug wird entfernt, nichts hinzugefügt. canUndo()
        // spiegelt das wider (PO-Entscheidung: im fertigen Spiel gibt es ohnehin
        // keinen Undo-Knopf in der View).
        game.newGame()
        clearBoard()
        val p = game.currentPlayer
        reserveAce(p)
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        val sizeBefore = game.moveHistory.size
        assertEquals(1, sizeBefore)

        assertTrue(game.claimStopp(1 - p))
        assertEquals("Historie wird um den säumigen Zug geleert, nicht erweitert",
            sizeBefore - 1, game.moveHistory.size)
        assertFalse("Kein Undo nach Stopp-Ruf möglich (Historie leer)", game.canUndo())
    }

    // ========== QA: Klopfen-Situationen mit Hausregel wasteCardsPlayable ==========
    // classicRules() hat wasteCardsPlayable = true – die Ablage ist Quelle.

    /**
     * Mid-turn: Offener P2-Pflichtzug vom Waste (Karo-Ass, leere Ass-Stapel).
     * Der Säumige spielt stattdessen eine Handkarte aufs leere Tableau –
     * der Gegner darf sofort klopfen (Anspruch entsteht direkt nach dem Zug,
     * ohne Zugwechsel).
     */
    @Test
    fun testWasteRule_MidTurnClaim_WasteP2_OversightDuringTableauMove() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true))   // P2: Waste-Ass auf leeren Ass-Stapel
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        // Hand -> leeres Tableau: kein Zugende, aber P2 übersehen.
        assertTrue(game.move(game.hands[p], game.tableau[0]))
        assertEquals(p, game.currentPlayer)
        assertEquals("Mid-turn-Anspruch wegen Waste-P2", p, game.stoppClaimableFor)
        assertTrue("Gegner klopft mitten im Zug", game.claimStopp(1 - p))
        assertEquals(1 - p, game.currentPlayer)
        // Rückgängig: ♥5 zurück auf die Hand, Tableau[0] leer.
        assertEquals(Suit.HERZ, game.hands[p].top?.suit)
        assertTrue(game.tableau[0].cards.isEmpty())
        // Der übersehene Pflichtzug nennt die Waste-Quelle.
        assertEquals(PileType.WASTE, game.lastStopp?.missedFrom?.type)
        assertEquals(PileType.FOUNDATION, game.lastStopp?.missedTo?.type)
    }

    /**
     * Der Säumige erfüllt P2 (Waste-Ass -> Ass-Stapel), übersieht dabei aber
     * den offenen P1-Pflichtzug (Tableau-♦2 auf ♦A-Ass-Stapel). Der Anspruch
     * entsteht wegen des verbleibenden P1 – analog zum Reserve-Fall aus #38.
     */
    @Test
    fun testWasteRule_WasteToFoundation_WithOpenTableauP1_Claimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.foundations[0].cards.add(Card(Suit.KARO, 1, p, true))  // ♦A -> P1 für Tableau-♦2
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))
        game.wastes[p].cards.add(Card(Suit.HERZ, 1, p, true))       // P2: Waste-Ass
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))   // verhindert Soforstsieg
        // P2 erfüllen: Waste-Ass auf leeren Ass-Stapel 1.
        assertTrue(game.move(game.wastes[p], game.foundations[1]))
        assertEquals("P1 (Tableau-♦2) bleibt nach P2-Erfüllung offen -> Anspruch",
            p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        val info = game.lastStopp!!
        assertEquals("Übersehen ist die Tableau-♦2 (P1)", Suit.KARO, info.missedCard?.suit)
        assertEquals(2, info.missedCard?.rank)
        assertEquals(PileType.TABLEAU, info.missedFrom?.type)
        // Der P2-Zug wird rückgängig: ♥A zurück auf den Waste.
        assertEquals(Suit.HERZ, game.wastes[p].top?.suit)
        assertTrue(game.foundations[1].cards.isEmpty())
    }

    /**
     * wasteCardsPlayable als Quelle für einen Tempo-Zug: Der Säumige spielt
     * die Waste-Karte aufs Tableau (♥5 auf ♠6), übersieht dabei den offenen
     * P1-Pflichtzug (Tableau-♦2). Klopfen erfolgreich, Waste-Karte zurück.
     */
    @Test
    fun testWasteRule_WasteToTableau_WithOpenTableauP1_Claimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.foundations[0].cards.add(Card(Suit.KARO, 1, p, true))
        game.tableau[0].cards.add(Card(Suit.KARO, 2, p, true))      // P1
        game.wastes[p].cards.add(Card(Suit.HERZ, 5, p, true))       // Waste-Quelle
        game.tableau[1].cards.add(Card(Suit.PIK, 6, p, true))       // ♥5 passt auf ♠6
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        assertTrue("Waste-Karte aufs Tableau spielbar (Hausregel an)",
            game.canMove(game.wastes[p], game.tableau[1]))
        assertTrue(game.move(game.wastes[p], game.tableau[1]))
        assertEquals("P1 übersehen -> Anspruch", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        assertEquals("Waste-Karte zurück auf der Ablage", Suit.HERZ, game.wastes[p].top?.suit)
        assertEquals(5, game.wastes[p].top?.rank)
        assertEquals("Tableau[1] hat nur noch die ♠6", 1, game.tableau[1].cards.size)
    }

    /**
     * Streit-Zug auf die gegnerische Ablage übersieht den eigenen Waste-P2:
     * Hand-Pik-5 auf gegnerischen Waste (Pik-6), obwohl das eigene Waste-Ass
     * auf einen leeren Ass-Stapel spielbar wäre. Klopfen erfolgreich.
     */
    @Test
    fun testWasteRule_HandToOpponentWaste_WithOpenWasteP2_Claimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true))       // eigener P2
        game.hands[p].cards.add(Card(Suit.PIK, 5, p, true))
        game.wastes[1 - p].cards.add(Card(Suit.PIK, 6, 1 - p, true)) // Streit-Ziel
        assertTrue("Streit auf gegnerischen Waste legal", game.canMove(game.hands[p], game.wastes[1 - p]))
        assertTrue(game.move(game.hands[p], game.wastes[1 - p]))
        assertEquals("Kein Zugende (gegnerischer Waste)", p, game.currentPlayer)
        assertEquals("Eigener Waste-P2 übersehen -> Anspruch", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        assertEquals("Streit-Karte zurück auf der Hand", Suit.PIK, game.hands[p].top?.suit)
        assertEquals(1, game.wastes[1 - p].cards.size) // nur die ♠6
        assertEquals(PileType.WASTE, game.lastStopp?.missedFrom?.type)
    }

    /**
     * moveSequence übersieht den offenen Waste-P2: Folge ♠4/♥3 wandert auf
     * ein leeres Tableau-Feld, obwohl das Waste-Ass (Karo) auf einen leeren
     * Ass-Stapel spielbar wäre. Klopfen erfolgreich, Folge zurück.
     */
    @Test
    fun testWasteRule_SequenceMove_WithOpenWasteP2_Claimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules() // sequenceMovesEnabled = true in classicRules
        val p = game.currentPlayer
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true))       // P2
        game.tableau[1].cards.add(Card(Suit.PIK, 4, p, true))
        game.tableau[1].cards.add(Card(Suit.HERZ, 3, p, true))      // Folge ab Index 0
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        assertTrue(game.moveSequence(game.tableau[1], 0, game.tableau[2]))
        assertEquals("Waste-P2 beim Folgen-Zug übersehen -> Anspruch", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        assertEquals("Folge zurück auf Tableau[1]", 2, game.tableau[1].cards.size)
        assertEquals(Suit.PIK, game.tableau[1].cards[0].suit)
        assertEquals(Suit.HERZ, game.tableau[1].top?.suit)
        assertTrue("Zielfeld leer", game.tableau[2].cards.isEmpty())
        assertEquals(PileType.WASTE, game.lastStopp?.missedFrom?.type)
    }

    /**
     * PO-Regel: Ablage wenden (tapHand bei leerer Hand, belegter Ablage) ist
     * bei offenem Pflichtzug eine Pflichtzugverletzung. Hausregel AN
     * (wasteCardsPlayable): Die offene Waste-Top (Karo-Ass) ist selbst P2 –
     * wendet der Spieler stattdessen, entsteht ein Stopp-Anspruch.
     */
    @Test
    fun testWasteRule_Enabled_TapHandFlipWaste_IsClaimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules() // wasteCardsPlayable = true
        val p = game.currentPlayer
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true)) // P2: Waste-Ass auf leeren Ass-Stapel
        game.tapHand(game.hands[p]) // Hand leer -> Ablage wenden
        assertEquals("Wenden trotz offenem Waste-P2 -> Anspruch", p, game.stoppClaimableFor)
        assertEquals(PileType.WASTE, game.stoppClaimableMove?.first?.type)
        assertEquals("Spieler bleibt am Zug (freie Aktion, aber Anspruch offen)", p, game.currentPlayer)
        assertEquals("Karten liegen jetzt verdeckt auf der Hand", 1, game.hands[p].cards.size)

        assertTrue(game.claimStopp(1 - p))
        assertFalse("Ablage wiederhergestellt: Hand leer", game.hands[p].cards.isNotEmpty())
        assertEquals("Karo-Ass liegt wieder oben auf der Ablage", Suit.KARO, game.wastes[p].top?.suit)
        assertEquals(1, game.wastes[p].top?.rank)
        assertTrue("Ablage-Karte wieder offen", game.wastes[p].top!!.faceUp)
        assertEquals(1 - p, game.currentPlayer)
    }

    /**
     * KI-Pfad: Mensch (Spieler 0) beendet seinen Zug mit offenem Waste-P2 –
     * stoppClaimableFor == 0, die KI (Spieler 1) darf klopfen (claimStopp(1)),
     * genau wie GameView.kickAi()/aiStep() es prüfen.
     */
    @Test
    fun testWasteRule_AiClaimsAgainstHumanWasteP2() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        game.currentPlayer = 0
        game.wastes[0].cards.add(Card(Suit.KARO, 1, 0, true)) // P2 des Menschen
        game.hands[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        assertTrue(game.move(game.hands[0], game.wastes[0])) // Ablegen = Zugende
        assertEquals(0, game.stoppClaimableFor)
        assertEquals(1, game.currentPlayer)
        // KI klopft (GameView: stoppClaimableFor == 0 && claimStopp(1)).
        assertTrue("KI darf gegen den menschlichen Waste-P2 klopfen", game.claimStopp(1))
        assertEquals(1, game.currentPlayer)
        assertTrue(game.stoppHint)
        assertEquals(0, game.lastStopp?.offender)
        assertEquals(PileType.WASTE, game.lastStopp?.missedFrom?.type)
    }

    /**
     * Anspruch erlischt, wenn der Säumige den Waste-P2 nachträglich doch
     * ausführt: Mid-turn-Anspruch nach einem Tableau-Zug, dann Waste-Ass auf
     * den Ass-Stapel spielen -> P2 erfüllt, kein Anspruch mehr.
     */
    @Test
    fun testWasteRule_ClaimExpiresWhenP2FulfilledLater() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true))   // P2
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, true))
        assertTrue(game.move(game.hands[p], game.tableau[0]))  // übersieht P2 -> Anspruch
        assertEquals(p, game.stoppClaimableFor)
        // Säumige führt den P2-Pflichtzug nachträglich aus.
        assertTrue(game.move(game.wastes[p], game.foundations[0]))
        assertNull("P2 nachträglich erfüllt -> Anspruch erloschen", game.stoppClaimableFor)
        assertFalse("Gegner kann nicht mehr klopfen", game.claimStopp(1 - p))
        assertEquals("Zug läuft weiter (kein Zugende)", p, game.currentPlayer)
        assertEquals("Karo-Ass liegt auf dem Ass-Stapel", 1, game.foundations[0].top?.rank)
    }

    // ========== PO-Regel: Handkarte aufdecken trotz offenem Pflichtzug = Fehler ==========

    /**
     * Reveal-Fehler mit P1: Tableau-Ass (auf leeren Ass-Stapel spielbar) ist
     * offen, der Säumige deckt stattdessen seine verdeckte Handkarte auf.
     * -> Stopp-Anspruch; claimStopp deckt die Karte wieder zu.
     */
    @Test
    fun testStopp_RevealHand_WithOpenTableauP1_IsClaimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.tableau[0].cards.add(Card(Suit.PIK, 1, p, true))       // P1: Ass auf leeren Ass-Stapel
        val hidden = Card(Suit.HERZ, 5, p, false)
        game.hands[p].cards.add(hidden)
        game.tapHand(game.hands[p]) // deckt ♥5 auf trotz offenem P1
        assertTrue("Aufgedeckt", hidden.faceUp)
        assertEquals("Reveal trotz P1 -> Anspruch", p, game.stoppClaimableFor)
        assertEquals(PileType.TABLEAU, game.stoppClaimableMove?.first?.type)
        assertEquals("Kein Zugwechsel (freie Aktion)", p, game.currentPlayer)

        assertTrue(game.claimStopp(1 - p))
        assertFalse("Karte wieder zugedeckt nach Stopp", hidden.faceUp)
        assertEquals(1 - p, game.currentPlayer)
        assertTrue(game.stoppHint)
        assertEquals("Stopp-Dialog nennt die aufgedeckte Karte als Fehler",
            hidden, game.lastStopp?.playedCard)
        assertEquals(PileType.HAND, game.lastStopp?.playedFrom?.type)
        assertEquals(PileType.TABLEAU, game.lastStopp?.missedFrom?.type)
    }

    /**
     * Reveal-Fehler mit P2 vom Waste (wasteCardsPlayable an): Offenes
     * Waste-Ass, der Säumige deckt die Handkarte auf statt es zu spielen.
     */
    @Test
    fun testStopp_RevealHand_WithOpenWasteP2_IsClaimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules() // wasteCardsPlayable = true
        val p = game.currentPlayer
        game.wastes[p].cards.add(Card(Suit.KARO, 1, p, true))       // P2
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, false))
        game.tapHand(game.hands[p])
        assertEquals(p, game.stoppClaimableFor)
        assertEquals(PileType.WASTE, game.stoppClaimableMove?.first?.type)
        assertTrue(game.claimStopp(1 - p))
        assertFalse(game.hands[p].top!!.faceUp)
    }

    /**
     * Gegenprobe: Reveal OHNE offenen Pflichtzug ist kein Fehler.
     */
    @Test
    fun testStopp_RevealHand_WithoutFoundationMove_NotClaimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.HERZ, 5, p, false))
        game.tapHand(game.hands[p])
        assertTrue(game.hands[p].top!!.faceUp)
        assertNull("Kein Pflichtzug offen -> kein Anspruch", game.stoppClaimableFor)
        assertFalse(game.claimStopp(1 - p))
    }

    /**
     * Gegenprobe: Deckt der Spieler ein Hand-Ass auf, ist das KEIN Fehler –
     * die Prüfung läuft vor dem Aufdecken, die verdeckte Hand-Top ist noch
     * keine P2-Quelle. Aufdecken ist der legale Weg, das Ass zu spielen.
     */
    @Test
    fun testStopp_RevealHand_WhenHandCardItselfIsP2_NotClaimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.PIK, 1, p, false)) // Hand-Ass, verdeckt
        game.tapHand(game.hands[p])
        assertTrue(game.hands[p].top!!.faceUp)
        assertNull("Hand-Ass aufdecken ist kein Fehler (war vor Reveal keine Quelle)",
            game.stoppClaimableFor)
        assertFalse(game.claimStopp(1 - p))
    }

    /**
     * PO-Regel: Auch das Wenden der Ablage ist bei offenem P1 eine
     * Pflichtzugverletzung (Tableau-Ass offen, Spieler wendet stattdessen).
     */
    @Test
    fun testStopp_WasteFlip_WithOpenTableauP1_IsClaimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.tableau[0].cards.add(Card(Suit.PIK, 1, p, true)) // P1 offen
        game.wastes[p].cards.add(Card(Suit.KARO, 7, p, true))
        game.wastes[p].cards.add(Card(Suit.HERZ, 9, p, true))  // zwei Ablage-Karten
        game.tapHand(game.hands[p]) // Hand leer -> Ablage wenden
        assertEquals("Wenden trotz offenem P1 -> Anspruch", p, game.stoppClaimableFor)
        assertEquals(PileType.TABLEAU, game.stoppClaimableMove?.first?.type)
        assertEquals(p, game.currentPlayer)
        assertEquals(2, game.hands[p].cards.size)

        assertTrue(game.claimStopp(1 - p))
        // Ablage vollständig wiederhergestellt: Reihenfolge und faceUp.
        assertTrue("Hand nach Stopp leer", game.hands[p].cards.isEmpty())
        assertEquals(2, game.wastes[p].cards.size)
        assertEquals(Suit.KARO, game.wastes[p].cards[0].suit)
        assertEquals(7, game.wastes[p].cards[0].rank)
        assertEquals(Suit.HERZ, game.wastes[p].top?.suit)
        assertEquals(9, game.wastes[p].top?.rank)
        assertTrue(game.wastes[p].cards.all { it.faceUp })
        assertEquals(1 - p, game.currentPlayer)
        assertEquals(PileType.WASTE, game.lastStopp?.playedFrom?.type)
    }

    // ========== Fehler-Erkennung: weitere P1/P2-Szenarien ==========

    /** Szenario 1: P1 mit höherem Rang – ♦5 im Tableau auf ♦4 im Ass-Stapel. */
    @Test
    fun testStopp_TableauFiveOnFoundationFour_IsClaimableP1() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.foundations[0].cards.add(Card(Suit.KARO, 4, p, true))  // ♦4
        game.tableau[0].cards.add(Card(Suit.KARO, 5, p, true))       // ♦5 -> P1
        game.hands[p].cards.add(Card(Suit.HERZ, 9, p, true))
        game.reserves[p].cards.add(Card(Suit.KREUZ, 8, p, false))
        assertTrue(game.move(game.hands[p], game.wastes[p])) // Ablegen statt ♦5 zu spielen
        assertEquals("♦5-auf-♦4 übersehen -> Anspruch", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        assertEquals(5, game.lastStopp?.missedCard?.rank)
        assertEquals(Suit.KARO, game.lastStopp?.missedCard?.suit)
    }

    /** Szenario 2: König auf Dame im Ass-Stapel ist P2 (Issue #16-Regression). */
    @Test
    fun testStopp_KingOnQueenInFoundation_IsClaimableP2() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.foundations[0].cards.add(Card(Suit.PIK, 12, p, true))  // ♠D
        game.wastes[p].cards.add(Card(Suit.PIK, 13, p, true))       // ♠K -> P2 (kein P1 offen)
        game.hands[p].cards.add(Card(Suit.HERZ, 9, p, true))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertEquals("König-auf-Dame übersehen -> Anspruch", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        assertEquals(13, game.lastStopp?.missedCard?.rank)
        assertEquals(PileType.WASTE, game.lastStopp?.missedFrom?.type)
    }

    /** Szenario 4: Passen (tapHand, Hand+Ablage leer) mit offenem P1 (Tableau-Ass). */
    @Test
    fun testStopp_PassWithOpenTableauP1_IsClaimable() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.tableau[0].cards.add(Card(Suit.PIK, 1, p, true)) // P1
        // Hand und Ablage leer -> tapHand = Pass
        game.tapHand(game.hands[p])
        assertEquals(1 - p, game.currentPlayer)
        assertEquals("Pass mit offenem P1 -> Anspruch", p, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1 - p))
        assertEquals(PileType.TABLEAU, game.lastStopp?.missedFrom?.type)
        assertEquals(1, game.lastStopp?.missedCard?.rank)
    }

    /**
     * Szenario 5: P2 auf zwei eigenen Stapeln gleichzeitig (Hand-♦A UND
     * Waste-♥A, beide auf leere Ass-Stapel spielbar). Erfüllt der Spieler
     * einen davon, ist P2 erfüllt (egal welcher Stapel) -> kein Anspruch.
     */
    @Test
    fun testStopp_P2OnHandAndWaste_FulfillingOneIsEnough() {
        game.newGame()
        clearBoard()
        game.rules = classicRules() // wasteCardsPlayable = true
        val p = game.currentPlayer
        game.hands[p].cards.add(Card(Suit.KARO, 1, p, true))  // P2 von der Hand
        game.wastes[p].cards.add(Card(Suit.HERZ, 1, p, true)) // P2 vom Waste
        game.reserves[p].cards.add(Card(Suit.KREUZ, 9, p, false))
        // Spieler erfüllt P2 von der Hand (♦A -> Ass-Stapel 0).
        assertTrue(game.move(game.hands[p], game.foundations[0]))
        assertNull("P2 ist erfüllt (egal welcher eigene Stapel) – ♥A bleibt liegen, kein Anspruch",
            game.stoppClaimableFor)
        assertFalse(game.claimStopp(1 - p))
    }

    /**
     * Szenario 6 (negativ): Verdeckte oberste Tableau-Karte ist kein P1 –
     * isSource() verlangt faceUp. Ablegen ohne Anspruch ist korrekt.
     */
    @Test
    fun testStopp_FaceDownTableauTop_IsNotP1() {
        game.newGame()
        clearBoard()
        game.rules = classicRules()
        val p = game.currentPlayer
        game.tableau[0].cards.add(Card(Suit.PIK, 1, p, false)) // verdecktes Ass: keine Quelle
        game.hands[p].cards.add(Card(Suit.HERZ, 9, p, true))
        assertFalse("Verdeckte Tableau-Top ist keine Quelle", game.isSource(game.tableau[0]))
        assertFalse("Kein P1/P2 offen", game.hasFoundationMove(p))
        assertTrue(game.move(game.hands[p], game.wastes[p]))
        assertNull("Ablegen ohne offenen Pflichtzug -> kein Anspruch", game.stoppClaimableFor)
        assertFalse(game.claimStopp(1 - p))
    }

    /**
     * Bug-Report: Mensch (Spieler 0) deckt Handkarte auf, obwohl 3♥ auf der
     * eigenen Ablage auf 2♥ im Ass-Stapel spielbar waere (P2). MUST_PLAY aktiv.
     * Nach dem Reveal muss stoppClaimableFor == 0 sein, damit die KI (Spieler 1)
     * klopfen kann – GameView.kickAi() prueft genau das (claimStopp(1)).
     */
    @Test
    fun testStopp_AiClaimsWhenHumanRevealsHandDespiteWasteP2() {
        game.newGame()
        clearBoard()
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.MUST_PLAY,
            wasteCardsPlayable = true
        )
        game.currentPlayer = 0
        game.foundations[0].cards.add(Card(Suit.HERZ, 2, 0, true))   // 2♥ im Ass-Stapel
        game.wastes[0].cards.add(Card(Suit.HERZ, 3, 0, true))        // 3♥ auf Ablage -> P2
        game.hands[0].cards.add(Card(Suit.PIK, 9, 0, false))         // verdeckte Handkarte
        game.tapHand(game.hands[0]) // Mensch deckt auf statt 3♥ zu spielen
        assertTrue(game.hands[0].top!!.faceUp)
        assertEquals("Reveal trotz P2 -> Anspruch gegen Spieler 0", 0, game.stoppClaimableFor)
        assertEquals(0, game.currentPlayer) // kein Zugwechsel
        // KI-Pfad (GameView.kickAi / aiStep): stoppClaimableFor == 0 && claimStopp(1)
        assertTrue("KI darf klopfen", game.claimStopp(1))
        assertEquals(1, game.currentPlayer)
        assertTrue(game.stoppHint)
        assertFalse("Aufgedeckte Handkarte wieder zugedeckt", game.hands[0].top!!.faceUp)
        assertEquals("Übersehen war die 3♥ von der Ablage", Suit.HERZ, game.lastStopp?.missedCard?.suit)
        assertEquals(3, game.lastStopp?.missedCard?.rank)
        assertEquals(PileType.WASTE, game.lastStopp?.missedFrom?.type)
        assertEquals(PileType.FOUNDATION, game.lastStopp?.missedTo?.type)
    }

    @Test
    fun testLastStopp_UeberstehtSerializeDeserialize() {
        // Spieler 0 legt seine Handkarte auf die Ablage, obwohl das offene Ass
        // auf seinem Dreizehner ein Pflichtzug (P2) wäre -> Spieler 1 stoppt.
        game.newGame()
        clearBoard()
        game.currentPlayer = 0
        reserveAce(0)                                            // PIK-Ass offen auf 13er (P2)
        game.hands[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals("Anspruch gegen Spieler 0", 0, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1))
        val info = game.lastStopp
        assertNotNull(info)

        // Roundtrip: serialisieren und in ein frisches Spiel laden (Online-Sync)
        val restored = Game()
        restored.deserialize(game.serialize())
        val r = restored.lastStopp
        assertNotNull(r)
        assertEquals(info!!.offender, r!!.offender)
        assertEquals(info.caller, r.caller)
        assertEquals(info.playedCard?.suit, r.playedCard?.suit)
        assertEquals(info.playedCard?.rank, r.playedCard?.rank)
        assertEquals(info.playedCard?.owner, r.playedCard?.owner)
        assertEquals(info.missedCard?.suit, r.missedCard?.suit)
        assertEquals(info.missedCard?.rank, r.missedCard?.rank)
        // Stapel über ihre Position in allPiles vergleichen (Objektidentität
        // gilt nur innerhalb desselben Spiels)
        assertEquals(game.allPiles.indexOf(info.playedFrom), restored.allPiles.indexOf(r.playedFrom))
        assertEquals(game.allPiles.indexOf(info.playedTo), restored.allPiles.indexOf(r.playedTo))
        assertEquals(game.allPiles.indexOf(info.missedFrom), restored.allPiles.indexOf(r.missedFrom))
        assertEquals(game.allPiles.indexOf(info.missedTo), restored.allPiles.indexOf(r.missedTo))
    }
}
