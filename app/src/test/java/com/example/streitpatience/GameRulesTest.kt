package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests für die Hausregeln (GameRules) und ihre Anwendung im Spiel:
 * "Stopp!"-Regel, Zugpriorisierung und Handkarten-Regel.
 */
class GameRulesTest {

    private lateinit var game: Game

    /** Deterministisches Brett: Spieler 0 am Zug, Hand HERZ 5 offen,
     *  Ass KARO auf Tableau 0 (Ass-Stapel-Zug möglich), Tableau 1 leer. */
    private fun board(): Game {
        val g = Game()
        g.allPiles.forEach { it.cards.clear() }
        g.winner = null
        g.isDraw = false
        g.currentPlayer = 0
        g.hands[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        g.tableau[0].cards.add(Card(Suit.KARO, 1, 0, true))
        return g
    }

    @Before
    fun setUp() {
        game = board()
    }

    // ========== Standardregeln (Defaults des Product Owners) ==========

    @Test
    fun testDefaultRules_MustPlayBlocksOtherSources() {
        // Standardregel (Default): Handkarte sofort spielen – die offene,
        // spielbare Handkarte (5♥, Tableau 1 ist leer) blockiert andere Quellen
        // und die Ablage auf den eigenen Waste.
        assertTrue(game.canMove(game.hands[0], game.tableau[1]))
        assertFalse(game.canMove(game.tableau[0], game.foundations[0]))
        assertFalse(game.canMove(game.hands[0], game.wastes[0]))
    }

    @Test
    fun testDefaults_StoppRuleIsOn() {
        assertTrue(GameRules().stoppRuleEnabled)
    }

    @Test
    fun testDefaults_MovePriorityIsOff() {
        assertFalse(GameRules().movePriorityEnforced)
    }

    @Test
    fun testDefaults_HandCardMustPlay() {
        assertEquals(HandCardRuleOption.MUST_PLAY, GameRules().handCardRule)
    }

    @Test
    fun testDefaults_SequenceMovesOff() {
        assertFalse(GameRules().sequenceMovesEnabled)
    }

    @Test
    fun testDefaults_WastePlayableOn() {
        assertTrue(GameRules().wasteCardsPlayable)
    }

    @Test
    fun testHandCardRule_MustPlay_BlocksStreitMoveFromTableau() {
        // Repro „Trotz aufgedeckter Handkarte Tableau -> gegnerische Ablage
        // gelegt“: Der Streit-Zug wäre nach Basis-Regeln gültig (5♥ auf 4♥ des
        // Gegners), aber die offene, spielbare Handkarte sperrt ihn.
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        game.tableau[1].cards.add(Card(Suit.HERZ, 5, 0, true))
        game.wastes[1].cards.add(Card(Suit.HERZ, 4, 1, true))
        assertTrue(game.baseCanMove(game.tableau[1], game.wastes[1]))
        assertTrue(game.mustPlayHandCard())
        assertFalse(game.canMove(game.tableau[1], game.wastes[1]))
        assertFalse(game.move(game.tableau[1], game.wastes[1]))
        assertEquals("Karte liegt unverändert auf dem Tableau", 1, game.tableau[1].cards.size)
    }

    @Test
    fun testHandCardRule_MustPlay_BlocksReserveSource() {
        // Repro „13er-Stapel trotz aufgedeckter Handkarte gespielt“: Die
        // offene Handkarte (5♥) ist auf das leere Tableau 1 spielbar – dann
        // ist der 13er-Stapel als Quelle gesperrt.
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        game.reserves[0].cards.add(Card(Suit.PIK, 13, 0, true))
        assertTrue(game.isSource(game.reserves[0]))
        assertFalse(game.canMove(game.reserves[0], game.tableau[1]))
        assertFalse(game.move(game.reserves[0], game.tableau[1]))
    }

    @Test
    fun testHandCardRule_MustPlay_UnplayableHandCard_BlocksAllOtherSources() {
        // Strikte Regel: Ist die offene Handkarte nirgendwo spielbar, ist die
        // Ablage (Zugende) der EINZIG erlaubte Zug – 13er und Tableau bleiben
        // gesperrt, bis die Handkarte abgelegt ist.
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        // 5♥ passt auf keinen Stapel: Tableau 1 (PIK 5), Tableau 0 (KARO Ass,
        // rot auf rot) und Tableau 2-7 (PIK 5) belegt, Ass-Stapel leer.
        game.tableau[1].cards.add(Card(Suit.PIK, 5, 0, true))
        for (i in 2..7) game.tableau[i].cards.add(Card(Suit.PIK, 5, 0, true))
        assertFalse(game.mustPlayHandCard())
        game.reserves[0].cards.add(Card(Suit.KARO, 1, 0, true))
        assertFalse("13er gesperrt, solange die unspielbare Handkarte offen liegt",
            game.canMove(game.reserves[0], game.foundations[0]))
        assertFalse(game.canMove(game.tableau[0], game.foundations[0]))
        // Einziger erlaubter Zug: Handkarte auf die eigene Ablage (Zugende)
        assertTrue(game.canMove(game.hands[0], game.wastes[0]))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals("Ablage beendet den Zug", 1, game.currentPlayer)
    }

    // ========== "Stopp!"-Regel ==========

    @Test
    fun testStoppRule_Enabled_SetsClaimableOnTurnEnd() {
        game.rules = GameRules(stoppRuleEnabled = true, handCardRule = HandCardRuleOption.FREE)
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(1, game.currentPlayer)
        // Spieler 0 hatte noch den Ass-Stapel-Zug auf Tableau 0
        assertEquals(0, game.stoppClaimableFor)
        assertTrue(game.claimStopp(1))
        assertEquals("Stopp-Rufer ist direkt am Zug", 1, game.currentPlayer)
        assertTrue(game.stoppHint)
    }

    @Test
    fun testStoppRule_Disabled_NoClaimPossible() {
        game.rules = GameRules(stoppRuleEnabled = false, handCardRule = HandCardRuleOption.FREE)
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(1, game.currentPlayer)
        assertNull(game.stoppClaimableFor)
        assertFalse(game.claimStopp(1))
        assertEquals(1, game.currentPlayer)
    }

    // ========== Zugpriorisierung ==========

    @Test
    fun testMovePriority_Enforced_BlocksLowerPriorityWhileFoundationAvailable() {
        game.rules = GameRules(movePriorityEnforced = true, handCardRule = HandCardRuleOption.FREE)
        // Ass-Stapel-Zug (Priorität 1) vorhanden → Tableau-Zug (2) gesperrt
        assertFalse(game.canMove(game.hands[0], game.tableau[1]))
        // Der Ass-Stapel-Zug selbst bleibt erlaubt
        assertTrue(game.move(game.tableau[0], game.foundations[0]))
        // Ohne höheren Zug ist der Tableau-Zug wieder frei
        assertTrue(game.canMove(game.hands[0], game.tableau[1]))
        // Waste (niedrigste Priorität) bleibt gesperrt, solange der
        // Tableau-Zug als höherer Zug existiert
        assertFalse(game.canMove(game.hands[0], game.wastes[0]))
    }

    @Test
    fun testMovePriority_Enforced_AllowsWasteWhenItIsTheOnlyMove() {
        for (t in game.tableau) t.cards.add(Card(Suit.KARO, 9, 0, true))
        game.rules = GameRules(movePriorityEnforced = true)
        // Rote Handkarte passt auf keinen roten Tableau-Top und nicht auf
        // den leeren Ass-Stapel → Waste ist der einzig mögliche Zug
        assertTrue(game.canMove(game.hands[0], game.wastes[0]))
    }

    @Test
    fun testMovePriority_Free_AllowsAllMoves() {
        game.rules = GameRules(movePriorityEnforced = false, handCardRule = HandCardRuleOption.FREE)
        assertTrue(game.canMove(game.hands[0], game.tableau[1]))
        assertTrue(game.canMove(game.tableau[0], game.foundations[0]))
    }

    // ========== Handkarten-Regel ==========
    // Strikte Regel (Streitpatience/Crapette): Eine aufgedeckte Handkarte MUSS
    // sofort gespielt werden, wenn sie einen gültigen Zug hat; ist sie
    // nirgendwo spielbar, geht sie sofort auf den eigenen Waste (Zugende).
    // Solange sie offen liegt, ist keine andere Karte spielbar.

    @Test
    fun testHandCardRule_MustPlay_BlocksOtherSources() {
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        // Offene Handkarte (5♥) ist spielbar (Tableau 1 ist leer) → nur Züge
        // mit der Handkarte erlaubt
        assertFalse(game.canMove(game.tableau[0], game.foundations[0]))
        // Die spielbare Karte darf NICHT auf den eigenen Waste gelegt werden
        assertFalse(game.canMove(game.hands[0], game.wastes[0]))
        // Stattdessen muss sie gespielt werden, z. B. auf das leere Tableau
        assertTrue(game.canMove(game.hands[0], game.tableau[1]))
        assertTrue(game.move(game.hands[0], game.tableau[1]))
        assertEquals(1, game.tableau[1].cards.size)
        assertEquals(0, game.wastes[0].cards.size)
    }

    @Test
    fun testHandCardRule_MustPlay_MoveToWasteRejectedWhilePlayable() {
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        assertFalse(game.move(game.hands[0], game.wastes[0]))
        // Zustand unverändert: Karte liegt noch auf der Hand, kein Zugwechsel
        assertEquals(1, game.hands[0].cards.size)
        assertEquals(0, game.wastes[0].cards.size)
        assertEquals(0, game.currentPlayer)
    }

    @Test
    fun testHandCardRule_MustPlay_UnplayableCardMayBeDumpedToWaste() {
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        // Brett so aufbauen, dass der offene König ♥ nirgendwo spielbar ist:
        // alle Tableaus belegt mit roter Karte (König braucht schwarz + Rang 14),
        // keine Ass-Stapel-Karte, gegnerische Stapel leer.
        game.allPiles.forEach { it.cards.clear() }
        game.currentPlayer = 0
        game.hands[0].cards.add(Card(Suit.HERZ, 13, 0, true))
        game.tableau.forEach { it.cards.add(Card(Suit.KARO, 2, 0, true)) }

        assertFalse(game.mustPlayHandCard())
        assertTrue("Unspielbare Handkarte darf auf den eigenen Waste", game.canMove(game.hands[0], game.wastes[0]))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(1, game.wastes[0].cards.size)
        assertEquals("Ablage beendet den Zug", 1, game.currentPlayer)
    }

    @Test
    fun testHandCardRule_MustPlay_OtherSourcesFreeAgainAfterHandCardPlayed() {
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        // Reserve nicht leer halten, damit das Leeren der Hand nicht als Sieg zählt
        game.reserves[0].cards.add(Card(Suit.PIK, 7, 0, false))
        assertTrue(game.move(game.hands[0], game.tableau[1]))
        // Hand ist jetzt leer → keine offene Handkarte → Tableau-Zug wieder erlaubt
        assertTrue(game.canMove(game.tableau[0], game.foundations[0]))
    }

    @Test
    fun testHandCardRule_MustPlay_IgnoresFaceDownHand() {
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        game.hands[0].cards.clear()
        game.hands[0].cards.add(Card(Suit.PIK, 9, 0, false))
        // Verdeckte Handkarte erzwingt nichts → Tableau-Zug bleibt erlaubt
        assertTrue(game.canMove(game.tableau[0], game.foundations[0]))
    }

    @Test
    fun testHandCardRule_Free_AllowsOtherSources() {
        game.rules = GameRules(handCardRule = HandCardRuleOption.FREE)
        assertTrue(game.canMove(game.tableau[0], game.foundations[0]))
    }

    @Test
    fun testHandCardRule_Free_AllowsDumpingPlayableHandCard() {
        game.rules = GameRules(handCardRule = HandCardRuleOption.FREE)
        // 5♥ ist spielbar (Tableau 1 leer), darf im FREE-Modus aber trotzdem
        // auf den eigenen Waste gelegt werden
        assertTrue(game.mustPlayHandCard())
        assertTrue(game.canMove(game.hands[0], game.wastes[0]))
    }

    // ========== mustPlayHandCard() ==========

    @Test
    fun testMustPlayHandCard_TrueWhenPlayable() {
        // board(): 5♥ offen, Tableau 1 leer → spielbar
        assertTrue(game.mustPlayHandCard())
    }

    @Test
    fun testMustPlayHandCard_FalseWhenFaceDown() {
        game.hands[0].cards.clear()
        game.hands[0].cards.add(Card(Suit.HERZ, 1, 0, false))
        assertFalse(game.mustPlayHandCard())
    }

    @Test
    fun testMustPlayHandCard_FalseWhenUnplayable() {
        game.allPiles.forEach { it.cards.clear() }
        game.currentPlayer = 0
        game.hands[0].cards.add(Card(Suit.HERZ, 13, 0, true))
        game.tableau.forEach { it.cards.add(Card(Suit.KARO, 2, 0, true)) }
        assertFalse(game.mustPlayHandCard())
    }

    @Test
    fun testMustPlayHandCard_FalseWhenOnlyOpponentWasteFits() {
        // Bug-Repro: Offene Handkarte (5♥) passt per Streit-Zug auf die
        // gegnerische Ablage (4♥) – das ist KEIN Pflichtzug. Die eigene
        // Ablage darf nicht gesperrt sein.
        game.allPiles.forEach { it.cards.clear() }
        game.currentPlayer = 0
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        game.hands[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        game.wastes[1].cards.add(Card(Suit.HERZ, 4, 1, true))
        game.tableau.forEach { it.cards.add(Card(Suit.KARO, 6, 0, true)) } // rot auf rot: 5♥ passt auf kein Tableau

        assertTrue(game.baseCanMove(game.hands[0], game.wastes[1]))
        assertFalse("Streit-Zug auf gegnerische Ablage ist kein Pflichtzug", game.mustPlayHandCard())
        assertTrue("Streit-Zug selbst bleibt erlaubt", game.canMove(game.hands[0], game.wastes[1]))
        assertTrue("Eigene Ablage darf nicht gesperrt sein", game.canMove(game.hands[0], game.wastes[0]))
        assertTrue(game.move(game.hands[0], game.wastes[0]))
        assertEquals(1, game.wastes[0].cards.size)
        assertEquals("Ablage beendet den Zug", 1, game.currentPlayer)
    }

    @Test
    fun testMustPlayHandCard_FalseWhenOnlyOpponentReserveFits() {
        // Gleicher Fall mit dem gegnerischen 13er-Stapel als einzigem Ziel.
        game.allPiles.forEach { it.cards.clear() }
        game.currentPlayer = 0
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        game.hands[0].cards.add(Card(Suit.HERZ, 5, 0, true))
        game.reserves[1].cards.add(Card(Suit.HERZ, 6, 1, true))
        game.tableau.forEach { it.cards.add(Card(Suit.KARO, 6, 0, true)) }

        assertTrue(game.canMove(game.hands[0], game.reserves[1]))
        assertFalse(game.mustPlayHandCard())
        assertTrue(game.canMove(game.hands[0], game.wastes[0]))
    }

    @Test
    fun testMustPlayHandCard_StillTrueWhenTableauAlsoFits() {
        // Passt die Handkarte zusätzlich auf ein echtes Ziel (Tableau),
        // bleibt die eigene Ablage gesperrt – auch wenn ein Streit-Zug möglich wäre.
        game.rules = GameRules(handCardRule = HandCardRuleOption.MUST_PLAY)
        game.wastes[1].cards.add(Card(Suit.HERZ, 4, 1, true)) // 5♥ (board) passt auch auf gegnerische Ablage
        // board(): Tableau 1 ist leer → 5♥ spielbar
        assertTrue(game.mustPlayHandCard())
        assertTrue(game.canMove(game.hands[0], game.wastes[1]))
        assertFalse(game.canMove(game.hands[0], game.wastes[0]))
    }

    // ========== JSON-Serialisierung (Issue #24: Hausregeln im Spielzustand) ==========

    @Test
    fun testToJsonFromJson_RoundtripPreservesRules() {
        val rules = GameRules(
            stoppRuleEnabled = false,
            movePriorityEnforced = true,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false,
            wasteCardsPlayable = true,
            autoRevealReserveTop = false
        )
        assertEquals(rules, GameRules.fromJson(rules.toJson()))
    }

    @Test
    fun testWasteRule_RoundtripPreservesFlag() {
        val rules = GameRules(wasteCardsPlayable = true)
        assertEquals(rules, GameRules.fromJson(rules.toJson()))
        // Default true bleibt true
        assertEquals(GameRules(), GameRules.fromJson(GameRules().toJson()))
    }

    // ========== Hausregel autoRevealReserveTop (13er-Karte automatisch umdrehen) ==========

    @Test
    fun testDefaults_StandardregelnDesProductOwners() {
        // Standardregeln: Stopp AN, Handkarte sofort spielen AN, Kartenfolgen
        // AUS, Ablage spielbar AN, 13er-Auto-Aufdeckung AUS, Zugpriorität AUS.
        val d = GameRules()
        assertTrue(d.stoppRuleEnabled)
        assertEquals(HandCardRuleOption.MUST_PLAY, d.handCardRule)
        assertFalse(d.sequenceMovesEnabled)
        assertTrue(d.wasteCardsPlayable)
        assertFalse(d.autoRevealReserveTop)
        assertFalse(d.movePriorityEnforced)
        // fromJson(null) liefert dieselben Standardregeln
        assertEquals(d, GameRules.fromJson(null))
    }

    @Test
    fun testDefaults_AutoRevealReserveTopIsFalse() {
        // Standardregel (aus): Die neue Top-Karte des 13er-Stapels bleibt
        // nach einem Zug verdeckt und muss per Tap aufgedeckt werden.
        assertFalse(GameRules().autoRevealReserveTop)
    }

    @Test
    fun testAutoRevealRule_RoundtripPreservesFlag() {
        val rules = GameRules(autoRevealReserveTop = false)
        assertEquals(rules, GameRules.fromJson(rules.toJson()))
        // Default false bleibt false
        assertFalse(GameRules().autoRevealReserveTop)
        assertFalse(GameRules.fromJson(GameRules().toJson()).autoRevealReserveTop)
    }

    @Test
    fun testFromJson_V2WithoutAutoRevealFlag_ReadsDefaultFalse() {
        // Version-2-Format (App-Versionen vor der Hausregel): kein
        // "autoRevealReserveTop" -> opt-Default false = Standardregel (aus).
        val json = GameRules(
            stoppRuleEnabled = false,
            movePriorityEnforced = true,
            handCardRule = HandCardRuleOption.MUST_PLAY
        ).toJson()
        json.put("v", 2)
        json.remove("autoRevealReserveTop")
        val rules = GameRules.fromJson(json)
        assertFalse(rules.autoRevealReserveTop)
        // Die übrigen v2-Felder werden weiter korrekt gelesen
        assertFalse(rules.stoppRuleEnabled)
        assertTrue(rules.movePriorityEnforced)
        assertEquals(HandCardRuleOption.MUST_PLAY, rules.handCardRule)
    }

    @Test
    fun testFromJson_V1WithoutWasteFlag_ReadsDefaultTrue() {
        // Version-1-Format (App-Versionen vor der Hausregel): kein
        // "wasteCardsPlayable" -> opt-Default true = Standard-Hausregel.
        val json = GameRules(
            stoppRuleEnabled = false,
            movePriorityEnforced = true,
            handCardRule = HandCardRuleOption.MUST_PLAY
        ).toJson()
        json.put("v", 1)
        json.remove("wasteCardsPlayable")
        val rules = GameRules.fromJson(json)
        assertTrue(rules.wasteCardsPlayable)
        // Die übrigen v1-Felder werden weiter korrekt gelesen
        assertFalse(rules.stoppRuleEnabled)
        assertTrue(rules.movePriorityEnforced)
        assertEquals(HandCardRuleOption.MUST_PLAY, rules.handCardRule)
    }

    @Test
    fun testFromJson_NullFallsBackToDefaultRules() {
        // Serialisierungen vor Issue #24 enthalten kein rules-Objekt
        assertEquals(GameRules(), GameRules.fromJson(null))
    }

    @Test
    fun testFromJson_UnknownVersionFallsBackToDefaultRules() {
        val json = GameRules(
            stoppRuleEnabled = false,
            movePriorityEnforced = true,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false
        ).toJson()
        json.put("v", GameRules.RULES_JSON_VERSION + 1)
        // Zukünftiges/unbekanntes Format: Standardregeln statt Fehlinterpretation
        assertEquals(GameRules(), GameRules.fromJson(json))
    }
}
