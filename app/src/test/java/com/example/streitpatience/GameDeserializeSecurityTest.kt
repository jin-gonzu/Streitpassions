package com.example.streitpatience

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Security-Tests für [Game.deserialize] (Online-Multiplayer):
 * Der Spielzustand kommt ungeprüft vom Gegenpart – bei Klartext-Übertragung
 * sogar von einem MITM. Ungültige oder feindliche Zustände müssen VOR jeder
 * Mutation abgelehnt werden (IllegalArgumentException); das Spiel darf dabei
 * nicht halb deserialisiert/korrumpiert zurückbleiben.
 *
 * Gelten tun die Invarianten aus newGame(): Ränge 1..13, Owner 0..1,
 * Spieler-Indizes 0..1, Stapel-Anzahlen (2/2/2/8/8), jede Karte
 * (Suit/Rang/Owner) höchstens einmal im Spiel.
 */
class GameDeserializeSecurityTest {

    private lateinit var game: Game
    private lateinit var validJson: String

    @Before
    fun setUp() {
        game = Game()
        game.newGame(42L) // deterministisch
        validJson = game.serialize()
    }

    /** Valide Serialisierung mit einer gezielten Manipulation. */
    private fun tampered(mutate: (JSONObject) -> Unit): String {
        val root = JSONObject(validJson)
        mutate(root)
        return root.toString()
    }

    /**
     * Erwartet: Ablehnung per IllegalArgumentException UND unveränderter
     * Spielzustand (kein halb übernimmtener Stand).
     */
    private fun assertRejectedWithoutMutation(json: String) {
        val before = game.serialize()
        try {
            game.deserialize(json)
            fail("Ungültiger Zustand wurde nicht abgelehnt: $json")
        } catch (expected: IllegalArgumentException) {
            // erwartet
        }
        assertEquals(
            "Spielzustand muss bei Ablehnung unverändert bleiben",
            before, game.serialize()
        )
    }

    // ========== Spieler-Indizes ==========

    @Test
    fun `currentPlayer ausserhalb des Spielerbereichs wird abgelehnt`() {
        assertRejectedWithoutMutation(tampered { it.put("currentPlayer", 5) })
    }

    @Test
    fun `winner ausserhalb des Spielerbereichs wird abgelehnt`() {
        assertRejectedWithoutMutation(tampered { it.put("winner", 99) })
    }

    @Test
    fun `stoppClaimableFor ausserhalb des Spielerbereichs wird abgelehnt`() {
        assertRejectedWithoutMutation(tampered { it.put("stoppClaimableFor", 7) })
    }

    // ========== lastStopp ==========

    @Test
    fun `lastStopp mit Stapel-Index ausserhalb allPiles wird abgelehnt`() {
        assertRejectedWithoutMutation(tampered {
            it.put("lastStopp", JSONObject()
                .put("offender", 0)
                .put("caller", 1)
                .put("playedFrom", 999))
        })
    }

    @Test
    fun `lastStopp mit offender ausserhalb des Spielerbereichs wird abgelehnt`() {
        assertRejectedWithoutMutation(tampered {
            it.put("lastStopp", JSONObject()
                .put("offender", 5)
                .put("caller", 1))
        })
    }

    // ========== Karten ==========

    @Test
    fun `Karte mit ungueltigem Rang wird abgelehnt`() {
        assertRejectedWithoutMutation(tampered {
            it.getJSONArray("hands").getJSONArray(0).getJSONObject(0).put("rank", 99)
        })
    }

    @Test
    fun `Karte mit ungueltigem Owner wird abgelehnt`() {
        assertRejectedWithoutMutation(tampered {
            it.getJSONArray("hands").getJSONArray(0).getJSONObject(0).put("owner", 5)
        })
    }

    @Test
    fun `doppelte Karten werden toleriert (Bestandsvertrag)`() {
        // Bewusster Vertrags-Test: Bestehende Tests (z. B. GameRepetitionTest,
        // LastMoveHighlightTest) deserialisieren künstliche Zustände mit
        // Doppelkarten. Eine Eindeutigkeitsprüfung wäre ein Vertragsbruch und
        // müsste als eigene Entscheidung mit Test-Migration eingeführt werden.
        val json = tampered {
            val card = it.getJSONArray("hands").getJSONArray(0).getJSONObject(0)
            it.getJSONArray("wastes").getJSONArray(0).put(JSONObject(card.toString()))
        }
        game.deserialize(json)
        assertEquals(1, game.wastes[0].cards.size)
    }

    // ========== Struktur ==========

    @Test
    fun `ungueltige Suit wird abgelehnt ohne das Spiel zu korrumpieren`() {
        // Schlägt aktuell mittendrin fehl: Hände/Ablagen/Reserven sind dann
        // schon mit fremden Karten ersetzt, das Tableau geleert.
        assertRejectedWithoutMutation(tampered {
            it.getJSONArray("tableau").getJSONArray(0).getJSONObject(0).put("suit", "XYZ")
        })
    }

    @Test
    fun `zu kurzes Stapel-Array wird abgelehnt ohne das Spiel zu korrumpieren`() {
        assertRejectedWithoutMutation(tampered {
            val foundations = it.getJSONArray("foundations")
            foundations.remove(foundations.length() - 1)
        })
    }

    @Test
    fun `zu langes Stapel-Array wird abgelehnt`() {
        assertRejectedWithoutMutation(tampered {
            it.getJSONArray("hands").put(JSONArray())
        })
    }

    @Test
    fun `kaputtes JSON wird als IllegalArgumentException abgelehnt`() {
        assertRejectedWithoutMutation("das ist kein JSON")
    }

    // ========== Guards: Valide Zustände müssen weiter laden ==========

    @Test
    fun `valider Roundtrip bleibt unveraendert`() {
        val restored = Game()
        restored.deserialize(validJson)
        assertEquals(validJson, restored.serialize())
    }

    @Test
    fun `alter Zustand ohne positionRepetitions bleibt ladbar`() {
        val root = JSONObject(validJson)
        root.remove("positionRepetitions")
        val restored = Game()
        restored.deserialize(root.toString())
        assertEquals(game.currentPlayer, restored.currentPlayer)
        assertEquals(game.hands[0].cards.size, restored.hands[0].cards.size)
    }

    @Test
    fun `Zustand nach legalen Zuegen bleibt ladbar`() {
        // Ein paar legale Züge ausführen, dann Roundtrip über serialize/deserialize.
        val target = Game()
        target.newGame(42L)
        var moves = 0
        for (from in target.allPiles) {
            for (to in target.allPiles) {
                if (moves >= 5) break
                if (target.canMove(from, to)) {
                    target.move(from, to)
                    moves++
                }
            }
        }
        val restored = Game()
        restored.deserialize(target.serialize())
        assertEquals(target.serialize(), restored.serialize())
    }

    // ========== Strikter Modus am Multiplayer-Rand ==========

    @Test
    fun `strikte Pruefung lehnt doppelte Karten ab (Remote-Rand)`() {
        // Nur im strikten Modus (empfangene Remote-Zustaende): Karten-Eindeutigkeit.
        // Der lenienten Modus bleibt der Bestandsvertrag fuer künstliche Test-Zustaende.
        val json = tampered {
            val card = it.getJSONArray("hands").getJSONArray(0).getJSONObject(0)
            it.getJSONArray("wastes").getJSONArray(0).put(JSONObject(card.toString()))
        }
        val before = game.serialize()
        try {
            game.deserialize(json, strict = true)
            fail("Strikter Modus haette die Doppelkarte ablehnen muessen")
        } catch (expected: IllegalArgumentException) {
            // erwartet
        }
        assertEquals("Spielzustand muss bei Ablehnung unveraendert bleiben", before, game.serialize())
    }

    @Test
    fun `strikte Pruefung akzeptiert validen Zustand`() {
        val restored = Game()
        restored.deserialize(validJson, strict = true)
        assertEquals(validJson, restored.serialize())
    }
}
