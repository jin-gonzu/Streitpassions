package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Issue #53: Streit zerstört einzigen Pflichtzug-Ziel der nächsten Handkarte.
 *
 * Die harte KI (HARD) spielte einen Streit-Zug (Tableau-Karte auf die
 * gegnerische Ablage, 89 Punkte) greedy VOR dem Aufdecken der Handkarte.
 * Verliert dadurch die bekannte nächste Handkarte (MUST_PLAY) ihren einzigen
 * Tableau/Foundation-Landeplatz, stirbt sie nach dem Aufdecken auf der
 * eigenen Ablage – Zugende mit Tempo-Verlust.
 *
 * Reproduktions-Szenario: Tableau-Spalte mit 8♣, oben 7♥ (Streit-Kandidat
 * auf die gegnerische Ablage mit 8♥ oben); nächste Handkarte (verdeckt): 6♣.
 *
 * Soll-Verhalten: Vor dem Streit prüft die KI auf einer Zustandskopie
 * (+ tapHand in der Simulation, analog followUpScoreAfterReveals() aus #34),
 * ob die betroffene Tableau-Karte der EINZIGE Foundation-/Tableau-Zielplatz
 * der bekannten nächsten Handkarte ist – dann wird der Streit auf 0
 * abgewertet (auch im Rückstand, sonst überholte der Block-Bonus 89+15=104
 * die Abschaltung) und 6♣ regulär auf 7♥ gelegt (70 Punkte); der Streit
 * erlischt danach (7♥ ist begraben).
 *
 * Regelwerk wie im echten Spiel: MUST_PLAY an, Kartenfolgen aus,
 * 13er-Auto-Aufdeckung aus (Default-GameRules).
 */
class AiStreitHandTest {

    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
        game.rules = GameRules(
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false,
            autoRevealReserveTop = false
        )
        game.allPiles.forEach { it.cards.clear() }
        game.clearMoveHistory()
        game.resetGameState()
        game.currentPlayer = 1
    }

    private fun card(suit: Suit, rank: Int, owner: Int = 1, faceUp: Boolean = true) =
        Card(suit, rank, owner, faceUp)

    /** Spalte 0: 8♣ mit 7♥ oben – der Streit-Kandidat (7♥ passt auf die gegnerische 8♥). */
    private fun streitSpalte() {
        game.tableau[0].cards.add(card(Suit.KREUZ, 8, 0))
        game.tableau[0].cards.add(card(Suit.HERZ, 7, 0))
    }

    /** Übrige Spalten mit Pik-Königen blockieren: kein Ziel für 6♣, keine leere Freistelle. */
    private fun restSpaltenBlocken() {
        for (i in 1..7) game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
    }

    /** Zweiter Landeplatz für 6♣: einzelne rote 7 (Karo) auf Spalte 1. */
    private fun zweiterLandeplatz() {
        game.tableau[1].cards.clear()
        game.tableau[1].cards.add(card(Suit.KARO, 7, 0))
    }

    /** Gegner-Ablage mit 8♥ oben: Streit-Ziel für 7♥. */
    private fun gegnerAblageAchtHerz() {
        game.wastes[0].cards.add(card(Suit.HERZ, 8, 0))
    }

    /** Verdeckte KI-Hand: 5♠ unter 6♣ (6♣ ist die nächste Handkarte). */
    private fun kiHandVerdeckt() {
        game.hands[1].cards.add(card(Suit.PIK, 5, 1, false))
        game.hands[1].cards.add(card(Suit.KREUZ, 6, 1, false))
    }

    /** Gegner hält eine verdeckte Karte, damit die künstliche Stellung nicht als Blockade gilt. */
    private fun gegnerAlive() {
        game.hands[0].cards.add(card(Suit.KARO, 2, 0, false))
    }

    private fun kreuzSechsAufHerzSieben(): Boolean =
        game.tableau[0].cards.any { it.suit == Suit.KREUZ && it.rank == 6 }

    private fun streitAusgefuehrt(): Boolean =
        game.wastes[0].cards.any { it.suit == Suit.HERZ && it.rank == 7 }

    /**
     * Akzeptanzkriterium 1 – Basisszenario: 7♥ ist der EINZIGE Landeplatz der
     * bekannten nächsten Handkarte 6♣. HARD darf den Streit 7♥→8♥ NICHT vor
     * der Handkarte spielen: Es deckt zuerst die Hand auf und legt 6♣ auf 7♥;
     * der Streit erlischt (7♥ begraben).
     */
    @Test
    fun testStreitNichtVorEinzigerHandkarte() {
        streitSpalte()
        restSpaltenBlocken()
        gegnerAblageAchtHerz()
        kiHandVerdeckt()
        gegnerAlive()

        // Erste Aktion: Hand aufdecken (kein Streit, keine andere Karte)
        val ersteAktion = AiPlayer(1, AiDifficulty.HARD, seed = 42).chooseAction(game)
        assertEquals("HARD muss zuerst die Handkarte aufdecken", AiAction.TapHand, ersteAktion)

        AiPlayer(1, AiDifficulty.HARD, seed = 42).takeTurn(game)

        assertTrue("6♣ muss regulär auf 7♥ gelegt werden", kreuzSechsAufHerzSieben())
        assertFalse("Streit 7♥→8♥ darf nicht gespielt werden (7♥ ist begraben)", streitAusgefuehrt())
        assertEquals("Zug muss regulär an den Gegner übergehen", 0, game.currentPlayer)
    }

    /**
     * Akzeptanzkriterium 2 – Variante mit zweitem Landeplatz: 6♣ kann auch
     * auf die Karo 7 (Spalte 1). Der Streit darf zuerst gespielt werden –
     * er zerstört dann nichts Unersetzliches.
     */
    @Test
    fun testStreitErlaubtBeiZweitemLandeplatz() {
        streitSpalte()
        restSpaltenBlocken()
        zweiterLandeplatz()
        gegnerAblageAchtHerz()
        kiHandVerdeckt()
        gegnerAlive()

        AiPlayer(1, AiDifficulty.HARD, seed = 42).takeTurn(game)

        assertTrue("Streit 7♥→8♥ darf zuerst gespielt werden", streitAusgefuehrt())
        val sechsKreuzImTableau = game.tableau.any { pile ->
            pile.cards.any { it.suit == Suit.KREUZ && it.rank == 6 }
        }
        val sechsKreuzAufEigenerAblage =
            game.wastes[1].cards.any { it.suit == Suit.KREUZ && it.rank == 6 }
        assertTrue(
            "6♣ muss nach dem Streit einen Landeplatz finden (zweiter Landeplatz, " +
                "ggf. auch nach Umsortierung) und darf nicht auf der eigenen Ablage sterben",
            sechsKreuzImTableau && !sechsKreuzAufEigenerAblage
        )
        assertFalse("7♥ ist im Streit gewandert – nicht mehr auf Spalte 0",
            game.tableau[0].cards.any { it.suit == Suit.HERZ && it.rank == 7 })
    }

    /**
     * Akzeptanzkriterium 3 – Variante mit leerer Hand: Keine Handkarten mehr
     * vorhanden, der Streit bleibt erlaubt (Ausnahme aus dem Issue).
     */
    @Test
    fun testStreitErlaubtBeiLeererHand() {
        streitSpalte()
        restSpaltenBlocken()
        gegnerAblageAchtHerz()
        // Hand leer, dafür eine verdeckte Karte auf dem eigenen 13er
        // (kein sofortiger Gewinn und keine zusätzlichen Kandidaten)
        game.reserves[1].cards.add(card(Suit.PIK, 13, 1, false))
        gegnerAlive()

        AiPlayer(1, AiDifficulty.HARD, seed = 42).takeTurn(game)

        assertTrue("Bei leerer Hand muss der Streit erlaubt bleiben", streitAusgefuehrt())
    }

    /**
     * Akzeptanzkriterium 4 – Variante Rückstand: Die KI hat mindestens 4
     * Restkarten mehr als der Gegner (RUECKSTAND, Block-Bonus +15). Die
     * Abschaltung des Streits muss trotzdem greifen – ohne Fix wäre der
     * Streit 89+15=104 Punkte und würde die Handkarte 6♣ begraben.
     */
    @Test
    fun testStreitAbgeschaltetAuchImRueckstand() {
        streitSpalte()
        restSpaltenBlocken()
        gegnerAblageAchtHerz()
        // Rückstand aufbauen: KI 6 Restkarten (nur Hand) gegen 2 des Gegners
        // (6 >= 2 + trailThreshold 4) -> RUECKSTAND. Füller zuerst, damit
        // 6♣ die nächste Handkarte (Top) bleibt.
        game.hands[1].cards.add(card(Suit.PIK, 9, 1, false))
        game.hands[1].cards.add(card(Suit.PIK, 10, 1, false))
        game.hands[1].cards.add(card(Suit.PIK, 11, 1, false))
        game.hands[1].cards.add(card(Suit.PIK, 2, 1, false))
        kiHandVerdeckt()
        gegnerAlive()

        val ai = AiPlayer(1, AiDifficulty.HARD, seed = 42)
        assertEquals("Stellung muss als RUECKSTAND gewertet werden", AiPhase.RUECKSTAND, ai.phaseOf(game))

        ai.takeTurn(game)

        assertTrue("6♣ muss auch im Rückstand auf 7♥ gelegt werden", kreuzSechsAufHerzSieben())
        assertFalse("Kein 104er-Streit im Rückstand: 7♥ muss auf Spalte 0 bleiben",
            streitAusgefuehrt())
    }

    @Test
    fun testMediumStreitOhneVerdeckteHandSimulation() {
        streitSpalte()
        restSpaltenBlocken()
        gegnerAblageAchtHerz()
        kiHandVerdeckt()
        gegnerAlive()
        val medium = AiScoring(1, AiDifficulty.MEDIUM, 6, 6)
        val hard = AiScoring(1, AiDifficulty.HARD, 4, 4)

        assertEquals("HARD simuliert die nächste Handkarte und sperrt den Streit", 0,
            hard.scoreMove(game, game.tableau[0], game.wastes[0]))
        assertEquals("MEDIUM kennt die verdeckte Handkarte nicht: 89 * 0.75", 67,
            medium.scoreMove(game, game.tableau[0], game.wastes[0]))
    }
}
