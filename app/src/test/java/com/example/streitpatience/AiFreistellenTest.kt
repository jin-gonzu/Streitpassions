package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Bug-Report 18.12. (Freistellen übersehen): Die harte KI hat die Kreuz 7,
 * die ALLEIN auf ihrer Tableau-Spalte lag, nicht auf die Herz 8 gelegt,
 * obwohl genau das die Freistelle erschafft. Der Zug endete stattdessen
 * über Aufdecken + Ablage.
 *
 * Die Ausgangskonstellation (lag die 7 auf dem 13er? Auf der Hand? War
 * eine offene Handkarte im Spiel?) ist nicht mehr rekonstruierbar.
 * Deshalb deckt diese Testklasse alle in Frage kommenden Varianten
 * deterministisch ab – auch als Diagnose: Welche Tests rot sind, zeigt,
 * in welchem Pfad der Bug liegt.
 *
 * Regelwerk wie im echten Spiel: MUST_PLAY an, Kartenfolgen aus,
 * 13er-Auto-Aufdeckung aus (Default-GameRules seit 71537e4).
 */
class AiFreistellenTest {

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

    /** Herz 8 als Spitze von Spalte 0 – das Ziel aus dem Bug-Report. */
    private fun achtHerzSpalte() {
        game.tableau[0].cards.add(card(Suit.HERZ, 8, 0))
    }

    /** Kreuz 7 allein auf Spalte 1 – der gemeldete Kandidat für eine Freistelle. */
    private fun siebenKreuzAllein() {
        game.tableau[1].cards.add(card(Suit.KREUZ, 7, 0))
    }

    /** Füllt die übrigen Spalten mit Pik-Königen: kein Ziel für irgendeine Karte. */
    private fun restSpaltenBlocken() {
        for (i in 2..7) game.tableau[i].cards.add(card(Suit.PIK, 13, 0))
    }

    /** Verdeckte KI-Handkarten (Pik Dame, Herz 5, Kreuz 9). */
    private fun kiHandVerdeckt() {
        game.hands[1].cards.add(card(Suit.PIK, 12, 1, false))
        game.hands[1].cards.add(card(Suit.HERZ, 5, 1, false))
        game.hands[1].cards.add(card(Suit.KREUZ, 9, 1, false))
    }

    /** Gegner hält eine verdeckte Karte, damit die künstliche Stellung nicht als Blockade gilt. */
    private fun gegnerAlive() {
        game.hands[0].cards.add(card(Suit.KREUZ, 13, 0, false))
    }

    private fun siebenAufHerzAcht(): Boolean =
        game.tableau[0].cards.any { it.suit == Suit.KREUZ && it.rank == 7 }

    @Test
    fun testFreistellen_ReserveGefuelltTopOffen() {
        achtHerzSpalte()
        siebenKreuzAllein()
        restSpaltenBlocken()
        // KI-13er gefüllt, Spitze bereits offen (in einem früheren Zug aufgedeckt)
        repeat(4) { game.reserves[1].cards.add(card(Suit.PIK, it + 2, 1, false)) }
        game.reserves[1].cards.add(card(Suit.KARO, 10, 1, true))
        kiHandVerdeckt()
        gegnerAlive()

        AiPlayer(1, AiDifficulty.HARD, seed = 42).takeTurn(game)

        assertTrue(
            "Kreuz 7 allein muss im selben Zug auf die Herz 8 (Freistelle erschaffen)",
            siebenAufHerzAcht()
        )
    }

    @Test
    fun testFreistellen_ReserveGefuelltTopVerdeckt() {
        achtHerzSpalte()
        siebenKreuzAllein()
        restSpaltenBlocken()
        // Gleiche Stellung, aber 13er-Spitze verdeckt (autoRevealReserveTop aus)
        repeat(4) { game.reserves[1].cards.add(card(Suit.PIK, it + 2, 1, false)) }
        game.reserves[1].cards.add(card(Suit.KARO, 10, 1, false))
        kiHandVerdeckt()
        gegnerAlive()

        AiPlayer(1, AiDifficulty.HARD, seed = 42).takeTurn(game)

        assertTrue(
            "Nach dem Aufdecken des 13er-Tops muss die Kreuz 7 auf die Herz 8",
            siebenAufHerzAcht()
        )
    }

    /**
     * Diagnostizierter Endspiel-Fall (Diskussion 18.12.): Reserve leer,
     * Hand-Spitze verdeckt. Die Kreuz 7 allein würde eine Freistelle
     * erschaffen, auf die sofort die aufgedeckte Handkarte muss
     * (MUST_PLAY: ein leeres Tableau nimmt jede Karte als Pflichtzug).
     *
     * Die übrigen Spalten sind blockiert, damit nicht bereits Freistellen
     * vorhanden sind. Die HARD-Planung simuliert die Freistelle und das
     * anschließende Aufdecken der Hand, bevor sie den Zug ausführt.
     */
    @Test
    fun testFreistellen_ReserveLeerHandVerdeckt() {
        achtHerzSpalte()
        siebenKreuzAllein()
        restSpaltenBlocken()
        kiHandVerdeckt()
        gegnerAlive()

        AiPlayer(1, AiDifficulty.HARD, seed = 42).takeTurn(game)

        assertTrue(
            "Auch ohne Reserve muss die KI die Kreuz 7 auf die Herz 8 legen",
            siebenAufHerzAcht()
        )
    }

    /**
     * Kandidat A des Bug-Reports: Liegt zu Zugbeginn bereits eine offene,
     * unspielbare Handkarte, blockiert MUST_PLAY jeden Nicht-Hand-Zug –
     * das Freistellen ist den ganzen Zug über illegal, die Karte muss auf
     * die Ablage (Zugende). Dokumentiert das regelkonforme Verhalten.
     * Offene Frage im Bug-Report: Wie kann eine offene Handkarte über
     * den Zugbeginn hinaus überleben (vermuteter Fehler-/Abbruchpfad)?
     */
    @Test
    fun testOffeneUnspielbareHandkarteBlockiertFreistellen() {
        achtHerzSpalte()
        siebenKreuzAllein()
        restSpaltenBlocken()
        // Offene Pik Dame auf der Hand (unspielbar: keine rote König-Spalte frei)
        game.hands[1].cards.add(card(Suit.PIK, 12, 1, false))
        game.hands[1].cards.add(card(Suit.PIK, 12, 1, true))
        gegnerAlive()

        AiPlayer(1, AiDifficulty.HARD, seed = 42).takeTurn(game)

        assertFalse(
            "MUST_PLAY: Kreuz 7 darf bei offener Handkarte nicht gezogen werden",
            siebenAufHerzAcht()
        )
        assertTrue(
            "Die unspielbare Dame muss auf die eigene Ablage",
            game.wastes[1].top?.suit == Suit.PIK && game.wastes[1].top?.rank == 12
        )
        assertEquals("Der Zug muss enden", 0, game.currentPlayer)
    }

    /** Hypothese 1 des Reports: Die Kreuz 7 lag als 13er-Spitze (verdeckt). */
    @Test
    fun testKreuzSiebenAlsDreizehnerTop() {
        achtHerzSpalte()
        restSpaltenBlocken()
        repeat(3) { game.reserves[1].cards.add(card(Suit.HERZ, it + 4, 1, false)) }
        game.reserves[1].cards.add(card(Suit.KREUZ, 7, 1, false))
        kiHandVerdeckt()
        gegnerAlive()

        AiPlayer(1, AiDifficulty.HARD, seed = 42).takeTurn(game)

        assertTrue(
            "Aufgedeckte Kreuz 7 vom 13er muss auf die Herz 8",
            siebenAufHerzAcht()
        )
    }

    /** Hypothese 2 des Reports: Die Kreuz 7 lag als verdeckte Handkarte oben. */
    @Test
    fun testKreuzSiebenAlsVerdeckteHandkarte() {
        achtHerzSpalte()
        restSpaltenBlocken()
        // Hand: Kreuz 7 oben (verdeckt), darunter unspielbare Karten
        game.hands[1].cards.add(card(Suit.PIK, 12, 1, false))
        game.hands[1].cards.add(card(Suit.HERZ, 5, 1, false))
        game.hands[1].cards.add(card(Suit.KREUZ, 7, 1, false))
        repeat(3) { game.reserves[1].cards.add(card(Suit.KARO, it + 2, 1, false)) }
        gegnerAlive()

        AiPlayer(1, AiDifficulty.HARD, seed = 42).takeTurn(game)

        assertTrue(
            "Aufgedeckte Kreuz 7 von der Hand muss als Pflichtzug auf die Herz 8",
            siebenAufHerzAcht()
        )
    }

    /**
     * Fix-Richtung des Bug-Reports: Auch eine VERDECKTE Hand-Spitze ist für
     * HARD eine Folgekarte – tapHand() deckt sie im selben Zug kostenlos auf,
     * und das neu entstandene leere Tableau nimmt jede Karte an. Die direkte
     * Score-Prüfung testet die Heuristik ohne HARD-Planung. MEDIUM darf diesen
     * Look-ahead auf verdeckte Karten nicht verwenden.
     */
    @Test
    fun testVerdeckteHandFolgekarte_NurHardBewertetSie() {
        achtHerzSpalte()
        siebenKreuzAllein()
        restSpaltenBlocken()
        kiHandVerdeckt()
        gegnerAlive()
        val hard = AiScoring(1, AiDifficulty.HARD, 4, 4)
        val medium = AiScoring(1, AiDifficulty.MEDIUM, 6, 6)

        assertEquals("HARD bewertet die verdeckte Folgekarte", 80,
            hard.scoreMove(game, game.tableau[1], game.tableau[0]))
        assertEquals("MEDIUM kennt die verdeckte Folgekarte nicht", 0,
            medium.scoreMove(game, game.tableau[1], game.tableau[0]))

        AiPlayer(1, AiDifficulty.MEDIUM, seed = 42).takeTurn(game)
        assertFalse("MEDIUM darf nicht aufgrund der verdeckten Karte freistellen",
            siebenAufHerzAcht())
    }

    @Test
    fun testOffeneReserveFolgekarte_GiltAuchFuerMedium() {
        achtHerzSpalte()
        siebenKreuzAllein()
        restSpaltenBlocken()
        // MUST_PLAY sperrt bei einer offenen Handkarte jeden Nicht-Hand-Zug.
        // Die offene Folgekarte kommt deshalb vom Dreizehner, die Hand bleibt leer.
        game.reserves[1].cards.add(card(Suit.KARO, 10, 1, true))
        gegnerAlive()
        val medium = AiScoring(1, AiDifficulty.MEDIUM, 6, 6)

        assertEquals("MEDIUM darf eine bereits offene Reserve-Folgekarte bewerten", 80,
            medium.scoreMove(game, game.tableau[1], game.tableau[0]))
    }

    /**
     * Grenzfall zur Abgrenzung: Liegt UNTER der Kreuz 7 eine Karte ohne
     * sofortiges Ziel (hier Herz 9 ohne schwarze 10), ist der Zug nach
     * der #40-Philosophie („Ausgraben nur mit Auszahlung") 0 Punkte wert
     * und wird nicht gespielt – die KI verbrennt lieber eine Handkarte.
     * Dokumentiert das aktuelle Verhalten; ein späterer Fix (Fortschritt
     * vor Aufdecken / Teil-Ketten) darf diese Assertion bewusst drehen.
     */
    @Test
    fun testKreuzSiebenMitKarteDarunterOhneAuszahlung() {
        achtHerzSpalte()
        restSpaltenBlocken()
        // Spalte 1: Herz 9 (unten), Kreuz 7 (oben) – die 9 hat kein Ziel
        game.tableau[1].cards.add(card(Suit.HERZ, 9, 0))
        game.tableau[1].cards.add(card(Suit.KREUZ, 7, 0))
        repeat(3) { game.reserves[1].cards.add(card(Suit.KARO, it + 2, 1, false)) }
        kiHandVerdeckt()
        gegnerAlive()

        AiPlayer(1, AiDifficulty.HARD, seed = 42).takeTurn(game)

        assertFalse(
            "Ohne Auszahlung wird derzeit nicht gegraben (#40-Philosophie)",
            siebenAufHerzAcht()
        )
    }
}
